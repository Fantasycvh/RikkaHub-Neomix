package app.androidrik.rikkahub.data.ai

import android.content.ContextWrapper
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ToolCallCompatTest {

    // ── 工具别名映射 ──

    @Test
    fun `exact tool name always takes precedence over aliases`() {
        val available = setOf("web_search", "search_web")
        assertEquals("web_search", resolveToolNameAlias("web_search", available))
        assertEquals("search_web", resolveToolNameAlias("search_web", available))
    }

    @Test
    fun `known aliases map only to enabled tools`() {
        val available = setOf("search_web", "scrape_web", "workspace_read_file", "workspace_shell")
        assertEquals("search_web", resolveToolNameAlias("web_search", available))
        assertEquals("search_web", resolveToolNameAlias("internet_search", available))
        assertEquals("scrape_web", resolveToolNameAlias("web_fetch", available))
        assertEquals("scrape_web", resolveToolNameAlias("fetch_url", available))
        assertEquals("workspace_read_file", resolveToolNameAlias("read_file", available))
        assertEquals("workspace_shell", resolveToolNameAlias("bash", available))

        // 目标未启用时不越权映射
        assertEquals("web_search", resolveToolNameAlias("web_search", setOf("scrape_web")))
        assertEquals("write_file", resolveToolNameAlias("write_file", available))
    }

    @Test
    fun `two-word snake case swap resolves inverted pairs but never targets group tools`() {
        assertEquals("file_memory", resolveToolNameAlias("memory_file", setOf("file_memory")))
        assertEquals("memory_group", resolveToolNameAlias("memory_group", setOf("group_memory")))
    }

    @Test
    fun `normalizeToolCallAliases rewrites unexecuted calls only`() {
        val executed = UIMessagePart.Tool(
            toolCallId = "old",
            toolName = "web_search",
            input = "{}",
            output = listOf(UIMessagePart.Text("done")),
        )
        val pending = UIMessagePart.Tool(
            toolCallId = "new",
            toolName = "web_search",
            input = """{"query":"kotlin"}""",
        )
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(executed, pending))
        val normalized = normalizeToolCallAliases(message, setOf("search_web"))
        val tools = normalized.getTools()
        assertEquals("web_search", tools[0].toolName)
        assertEquals("search_web", tools[1].toolName)

        // 无变更时复用原实例
        val unchanged = normalizeToolCallAliases(normalized, setOf("search_web"))
        assertSame(normalized, unchanged)
    }

    // ── DSML 解析与清理 ──

    @Test
    fun `parses fullwidth double-fullwidth and ascii DSML variants with typed parameters`() {
        val singleFullwidth = """
            我先帮你查一下。
            <｜DSML｜function_calls>
            <｜DSML｜invoke name="web_search">
            <｜DSML｜parameter name="query" string="true">DeepSeek DSML</｜DSML｜parameter>
            <｜DSML｜parameter name="limit" string="false">5</｜DSML｜parameter>
            <｜DSML｜parameter string="false" name="include_raw">true</｜DSML｜parameter>
            <｜DSML｜parameter name="domains" string="false">["example.com","kotlinlang.org"]</｜DSML｜parameter>
            <｜DSML｜parameter name="code_str" string="true">12345</｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜function_calls>
        """.trimIndent()

        val calls = parseDsmlToolCalls(singleFullwidth, setOf("search_web"))
        assertEquals(1, calls.size)
        assertEquals("search_web", calls.single().toolName)
        val parsedArgs = JsonInstant.parseToJsonElement(calls.single().input).jsonObject
        assertEquals("DeepSeek DSML", parsedArgs.getValue("query").jsonPrimitive.content)
        assertEquals(5, parsedArgs.getValue("limit").jsonPrimitive.int)
        assertEquals(true, parsedArgs.getValue("include_raw").jsonPrimitive.boolean)
        assertEquals(
            listOf("example.com", "kotlinlang.org"),
            parsedArgs.getValue("domains").jsonArray.map { it.jsonPrimitive.content },
        )
        // string="true" 时纯数字仍保持字符串而非整数
        val codeStr = parsedArgs.getValue("code_str") as JsonPrimitive
        assertTrue(codeStr.isString)
        assertEquals("12345", codeStr.content)

        val doubleFullwidth = """
            <｜｜DSML｜｜ calls>
            <｜｜DSML｜｜ invoke name="web_fetch">
            <｜｜DSML｜｜ parameter name="url" string="true">https://example.com</｜｜DSML｜｜ parameter>
            </｜｜DSML｜｜ invoke>
            </｜｜DSML｜｜ calls>
        """.trimIndent()
        val calls2 = parseDsmlToolCalls(doubleFullwidth, setOf("scrape_web"))
        assertEquals(1, calls2.size)
        assertEquals("scrape_web", calls2.single().toolName)

        val asciiSelfClosing = """<|DSML|function_calls><|DSML|invoke name="get_time" /></|DSML|function_calls>"""
        val calls3 = parseDsmlToolCalls(asciiSelfClosing, setOf("get_time_info"))
        assertEquals(1, calls3.size)
        assertEquals("get_time_info", calls3.single().toolName)
        assertEquals("{}", calls3.single().input)
    }

    @Test
    fun `invalid json in string=false parameter falls back to plain string`() {
        val raw = """
            <｜DSML｜invoke name="search_web">
            <｜DSML｜parameter name="query" string="false">not-valid-json[</｜DSML｜parameter>
            </｜DSML｜invoke>
        """.trimIndent()
        val calls = parseDsmlToolCalls(raw, setOf("search_web"))
        val args = JsonInstant.parseToJsonElement(calls.single().input).jsonObject
        assertEquals("not-valid-json[", args.getValue("query").jsonPrimitive.content)
    }

    @Test
    fun `ignores and preserves DSML quoted inside markdown fenced code blocks`() {
        val text = """
            下面是一个 DSML 示例：
            ```xml
            <｜DSML｜function_calls>
            <｜DSML｜invoke name="web_search">
            <｜DSML｜parameter name="query" string="true">test</｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜function_calls>
            ```
            结束说明。
        """.trimIndent()

        val msg = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(text)))
        assertNull(extractDsmlToolCallsFromMessage(msg, setOf("search_web")))
        assertEquals(text, stripDsmlBlocks(text))
        assertEquals(text, maskStreamingDsmlText(text))
    }

    @Test
    fun `multi text parts strip only the DSML part without duplicating siblings`() {
        val rawDsml = """
            先查资料：
            <｜DSML｜function_calls>
            <｜DSML｜invoke name="web_search">
            <｜DSML｜parameter name="query" string="true">RikkaHub</｜DSML｜parameter>
            </｜DSML｜invoke>
        """.trimIndent() // 故意缺少闭合 </｜DSML｜function_calls> 模拟 stop sequence 截断

        val msg = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Text("第一段正文"),
                UIMessagePart.Text(rawDsml),
            ),
        )
        val result = extractDsmlToolCallsFromMessage(msg, setOf("search_web"))
        assertNotNull(result)
        val texts = result!!.message.parts.filterIsInstance<UIMessagePart.Text>().map { it.text }
        assertEquals(listOf("第一段正文", "先查资料："), texts)
        assertEquals(1, result.extractedTools.size)
        assertEquals("search_web", result.extractedTools.single().toolName)
    }

    @Test
    fun `multiple DSML calls generate distinct toolCallIds across extractions`() {
        val text = """
            <｜DSML｜invoke name="search_web"><｜DSML｜parameter name="query" string="true">a</｜DSML｜parameter></｜DSML｜invoke>
            <｜DSML｜invoke name="search_web"><｜DSML｜parameter name="query" string="true">b</｜DSML｜parameter></｜DSML｜invoke>
        """.trimIndent()
        val first = parseDsmlToolCalls(text, setOf("search_web"))
        val second = parseDsmlToolCalls(text, setOf("search_web"))
        assertEquals(2, first.size)
        assertNotEquals(first[0].toolCallId, first[1].toolCallId)
        assertNotEquals(first[0].toolCallId, second[0].toolCallId)
    }

    @Test
    fun `preserves DSML examples in inline indented and quoted code`() {
        val call = """<｜DSML｜invoke name="clipboard_tool"><｜DSML｜parameter name="action" string="true">write</｜DSML｜parameter><｜DSML｜parameter name="text" string="true">example</｜DSML｜parameter></｜DSML｜invoke>"""
        val examples = listOf(
            "Example: `$call`",
            "Example: ``$call``",
            "    $call",
            "\t$call",
            "> $call",
            "- ```xml\n$call\n```",
            "\\$call",
        )
        for (example in examples) {
            assertTrue(example, parseDsmlToolCalls(example, setOf("clipboard_tool")).isEmpty())
            assertEquals(example, stripDsmlBlocks(example))
            assertEquals(example, maskStreamingDsmlText(example))
            val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(example)))
            assertNull(extractDsmlToolCallsFromMessage(message, setOf("clipboard_tool")))
        }
        val inline = "Example: ``$call``"
        for (end in 1..inline.length) {
            val prefix = inline.take(end)
            assertEquals("stream prefix $end", prefix, maskStreamingDsmlText(prefix))
        }
    }

    @Test
    fun `DSML parameters containing markdown remain opaque to code detection`() {
        val contents = "# README\n```kotlin\nprintln(`value`)\n```\n\n    indented text\n> quote\n~~~xml\n<tag/>\n~~~"
        val invoke = """<｜DSML｜invoke name="workspace_write_file">
<｜DSML｜parameter name="path" string="true">/workspace/README.md</｜DSML｜parameter>
<｜DSML｜parameter name="text" string="true">$contents</｜DSML｜parameter>
</｜DSML｜invoke>"""
        for (payload in listOf(invoke, "<｜DSML｜function_calls>\n$invoke\n</｜DSML｜function_calls>")) {
            val calls = parseDsmlToolCalls(payload, setOf("workspace_write_file"))
            assertEquals(1, calls.size)
            assertEquals(contents, JsonInstant.parseToJsonElement(calls.single().input).jsonObject.getValue("text").jsonPrimitive.content)
            assertEquals("", stripDsmlBlocks(payload))
            // 参数内的围栏未闭合时也不能把协议标记泄漏到 UI。
            for (end in 1..payload.length) {
                val masked = maskStreamingDsmlText(payload.take(end))
                assertFalse("stream prefix $end: $masked", masked.contains("DSML"))
            }
        }
        val example = "Example: `$invoke`"
        val mixed = "$example\n\n$invoke\nDone."
        val calls = parseDsmlToolCalls(mixed, setOf("workspace_write_file"))
        assertEquals(1, calls.size)
        assertEquals("$example\n\n\nDone.", stripDsmlBlocks(mixed))
        assertEquals(stripDsmlBlocks(mixed), maskStreamingDsmlText(mixed))
    }

    @Test
    fun `generation never executes a DSML inline code example`() = runBlocking {
        var executions = 0
        val tool = Tool(
            name = "clipboard_tool",
            description = "Write clipboard",
            parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { executions++; listOf(UIMessagePart.Text("written")) },
        )
        val example = """Example: `<｜DSML｜invoke name="clipboard_tool"><｜DSML｜parameter name="action" string="true">write</｜DSML｜parameter></｜DSML｜invoke>`"""
        val provider = ScriptedProvider { index, _ ->
            val text = if (index == 0) example else "Done"
            listOf(StreamChunk.TextStart("t$index"), StreamChunk.TextDelta("t$index", text), StreamChunk.TextEnd("t$index"), StreamChunk.Finish("stop"))
        }
        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("Explain the syntax without running it")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(tool),
        ).collect { if (it is GenerationChunk.Messages) emitted += it.messages }
        assertEquals(0, executions)
        assertEquals(1, provider.calls.get())
        assertEquals(example, emitted.last().last().toText())
        assertTrue(emitted.last().last().getTools().isEmpty())
    }

    @Test
    fun `generation writes exact markdown from a DSML parameter`() = runBlocking {
        val contents = "# README\n```kotlin\nprintln(1)\n```\n"
        var written: String? = null
        val tool = Tool(
            name = "workspace_write_file",
            description = "Write a file",
            parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { args ->
                written = args.jsonObject.getValue("text").jsonPrimitive.content
                listOf(UIMessagePart.Text("written"))
            },
        )
        val payload = """<｜DSML｜function_calls>
<｜DSML｜invoke name="workspace_write_file">
<｜DSML｜parameter name="path" string="true">/workspace/README.md</｜DSML｜parameter>
<｜DSML｜parameter name="text" string="true">$contents</｜DSML｜parameter>
</｜DSML｜invoke>
</｜DSML｜function_calls>"""
        val provider = ScriptedProvider { index, _ ->
            val text = if (index == 0) payload else "Done"
            buildList {
                add(StreamChunk.TextStart("t$index"))
                text.chunked(7).forEach { add(StreamChunk.TextDelta("t$index", it)) }
                add(StreamChunk.TextEnd("t$index"))
                add(StreamChunk.Finish("stop"))
            }
        }
        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("Write a README with a code example")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(tool),
        ).collect { if (it is GenerationChunk.Messages) emitted += it.messages }
        assertEquals(contents, written)
        assertEquals(2, provider.calls.get())
        assertTrue(emitted.last().last().getTools().single().isExecuted)
        assertTrue(emitted.none { snapshot -> snapshot.any { msg -> msg.parts.filterIsInstance<UIMessagePart.Text>().any { it.text.contains("DSML") } } })
    }

    // ── 流式遮蔽 ──

    @Test
    fun `streaming mask hides partial and unclosed DSML while preserving normal markup`() {
        assertEquals("正在查询", maskStreamingDsmlText("正在查询<｜DSML"))
        assertEquals("正在查询", maskStreamingDsmlText("正在查询<｜DSML｜function_calls><｜DSML｜invoke name=\"web_search\">"))
        assertEquals("正在查询", maskStreamingDsmlText("正在查询 <|DSML| "))
        // 普通尖括号与 HTML 标签不被误隐藏
        assertEquals("a < b and <div>ok</div>", maskStreamingDsmlText("a < b and <div>ok</div>"))
    }

    // ── GenerationHandler 端到端集成 ──

    @Test
    fun `generation loop executes DSML text tool call with alias and masks raw markup while streaming`() = runBlocking {
        var receivedQuery: String? = null
        val searchTool = Tool(
            name = "search_web",
            description = "Search the web",
            parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { args ->
                receivedQuery = args.jsonObject["query"]?.jsonPrimitive?.content
                listOf(UIMessagePart.Text("""{"result":"ok"}"""))
            },
        )
        val dsmlPayload = """
            好的，我来搜索。
            <｜DSML｜function_calls>
            <｜DSML｜invoke name="web_search">
            <｜DSML｜parameter name="query" string="true">Compose 1.8</｜DSML｜parameter>
            </｜DSML｜invoke>
            </｜DSML｜function_calls>
        """.trimIndent()

        val provider = ScriptedProvider { callIndex, _ ->
            if (callIndex == 0) {
                buildList {
                    add(StreamChunk.TextStart("t0"))
                    dsmlPayload.chunked(9).forEach { add(StreamChunk.TextDelta("t0", it)) }
                    add(StreamChunk.TextEnd("t0"))
                    add(StreamChunk.Finish("stop"))
                }
            } else {
                listOf(
                    StreamChunk.TextStart("t1"),
                    StreamChunk.TextDelta("t1", "已找到结果。"),
                    StreamChunk.TextEnd("t1"),
                    StreamChunk.Finish("stop"),
                )
            }
        }

        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("查一下 Compose 1.8")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(searchTool),
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) emitted += chunk.messages
        }

        assertEquals(2, provider.calls.get())
        assertEquals("Compose 1.8", receivedQuery)
        // 流式和最终发出的文本中都不应泄漏 DSML 标签
        assertTrue(
            "DSML raw markup leaked to UI stream",
            emitted.none { snapshot ->
                snapshot.any { msg ->
                    msg.parts.filterIsInstance<UIMessagePart.Text>().any { it.text.contains("DSML") }
                }
            },
        )
        val finalAssistant = emitted.last().last()
        assertEquals(1, finalAssistant.getTools().size)
        assertEquals("search_web", finalAssistant.getTools().single().toolName)
        assertTrue(finalAssistant.getTools().single().isExecuted)
        assertTrue(finalAssistant.toText().contains("已找到结果。"))
    }

    @Test
    fun `DSML tool call still honors approval gate and never bypasses Pending state`() = runBlocking {
        var executed = 0
        val shellTool = Tool(
            name = "workspace_shell",
            description = "Run shell command",
            parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            needsApproval = { true },
            execute = {
                executed++
                listOf(UIMessagePart.Text("ran"))
            },
        )
        val provider = ScriptedProvider { _, _ ->
            listOf(
                StreamChunk.TextStart("t0"),
                StreamChunk.TextDelta(
                    "t0",
                    """<｜DSML｜invoke name="bash"><｜DSML｜parameter name="command" string="true">ls</｜DSML｜parameter></｜DSML｜invoke>""",
                ),
                StreamChunk.TextEnd("t0"),
                StreamChunk.Finish("stop"),
            )
        }

        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("列一下目录")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(shellTool),
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) emitted += chunk.messages
        }

        assertEquals(0, executed)
        assertEquals(1, provider.calls.get())
        val tool = emitted.last().last().getTools().single()
        assertEquals("workspace_shell", tool.toolName)
        assertEquals(ToolApprovalState.Pending, tool.approvalState)
        assertFalse(tool.isExecuted)
    }

    @Test
    fun `native function call alias is normalized and executed`() = runBlocking {
        var receivedQuery: String? = null
        val searchTool = Tool(
            name = "search_web",
            description = "Search the web",
            parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { args ->
                receivedQuery = args.jsonObject["query"]?.jsonPrimitive?.content
                listOf(UIMessagePart.Text("""{"ok":true}"""))
            },
        )
        val provider = ScriptedProvider { callIndex, _ ->
            if (callIndex == 0) {
                listOf(
                    StreamChunk.ToolCallStart(id = "call_1", toolName = "web_search"),
                    StreamChunk.ToolCallDelta(id = "call_1", inputDelta = """{"query":"RikkaHub"}"""),
                    StreamChunk.ToolCallEnd(id = "call_1"),
                    StreamChunk.Finish("tool_calls"),
                )
            } else {
                listOf(
                    StreamChunk.TextStart("t1"),
                    StreamChunk.TextDelta("t1", "完成"),
                    StreamChunk.TextEnd("t1"),
                    StreamChunk.Finish("stop"),
                )
            }
        }

        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("搜索 RikkaHub")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(searchTool),
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) emitted += chunk.messages
        }

        assertEquals(2, provider.calls.get())
        assertEquals("RikkaHub", receivedQuery)
        assertEquals("search_web", emitted.last().last().getTools().single().toolName)
    }

    @Test
    fun `DSML text is untouched when no tools are enabled`() = runBlocking {
        val raw = """<｜DSML｜invoke name="web_search"><｜DSML｜parameter name="query" string="true">x</｜DSML｜parameter></｜DSML｜invoke>"""
        val provider = ScriptedProvider { _, _ ->
            listOf(
                StreamChunk.TextStart("t0"),
                StreamChunk.TextDelta("t0", raw),
                StreamChunk.TextEnd("t0"),
                StreamChunk.Finish("stop"),
            )
        }

        val emitted = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("echo")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) emitted += chunk.messages
        }

        assertEquals(1, provider.calls.get())
        assertTrue(emitted.last().last().getTools().isEmpty())
        assertEquals(raw, emitted.last().last().toText())
    }

    // ── 测试夹具 ──

    private class ScriptedProvider(
        private val script: (callIndex: Int, messages: List<UIMessage>) -> List<StreamChunk>,
    ) : Provider<ProviderSetting.OpenAI> {
        val calls = AtomicInteger(0)

        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult = error("stream only")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> = flow {
            script(calls.getAndIncrement(), messages).forEach { emit(it) }
        }
    }

    private val model = Model(
        modelId = "test-model",
        displayName = "Test Model",
        abilities = listOf(ModelAbility.TOOL),
    )

    private val providerSetting = ProviderSetting.OpenAI(
        name = "TestProvider",
        apiKey = "sk-test",
        models = listOf(model),
    )

    private fun handler(provider: Provider<ProviderSetting.OpenAI>): GenerationHandler {
        val context = ContextWrapper(null)
        val manager = ProviderManager(
            OkHttpClient(),
            context,
            accountCredentials = { _, _ -> error("no account provider in tests") },
        )
        manager.registerProvider("openai", provider)
        return GenerationHandler(
            context = context,
            providerManager = manager,
            json = JsonInstant,
            usageRecorder = noopUsageRecorder(),
        )
    }
}
