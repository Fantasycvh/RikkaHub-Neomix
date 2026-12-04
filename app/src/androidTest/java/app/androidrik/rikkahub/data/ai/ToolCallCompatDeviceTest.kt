package app.androidrik.rikkahub.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.perf.BaselineTts
import app.androidrik.rikkahub.perf.BaselineAsr
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.components.message.tools.localizedToolDisplayName
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.pages.agentrun.SubagentApprovalDialog
import app.androidrik.rikkahub.utils.JsonInstant
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Production generation/rendering on ART with deterministic provider and app-private file fixtures. */
@RunWith(AndroidJUnit4::class)
class ToolCallCompatDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private lateinit var activity: SketchTestHostActivity
    private val current = mutableStateOf<UIMessage?>(null)
    private val loading = mutableStateOf(false)
    private val output get() = File(context.filesDir, "tool-call-compat-acceptance").apply { mkdirs() }
    private val model = Model(modelId = "device-fixture", displayName = "Controlled device fixture", abilities = listOf(ModelAbility.TOOL))
    private val setting = ProviderSetting.OpenAI(name = "Device fixture", apiKey = "local-fixture", models = listOf(model))
    private val assistant = Assistant(name = "DSML acceptance", chatModelId = model.id)
    private val settings get() = Settings(providers = listOf(setting), assistants = listOf(assistant), chatModelId = model.id)

    @Before fun start() = runBlocking {
        check(context.packageName == "app.androidrik.rikkahub.toolcompatverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(45_000))
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
            "am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
        )).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>().single()
            activity.setContent {
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalNavController provides Navigator(mutableListOf()),
                    LocalToaster provides rememberToasterState(),
                    LocalTTSState provides BaselineTts,
                    LocalASRState provides BaselineAsr,
                ) {
                    MaterialTheme {
                        Surface(Modifier.fillMaxSize()) {
                            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                                current.value?.let { message ->
                                    ChatMessage(
                                        node = MessageNode(messages = listOf(message)),
                                        loading = loading.value,
                                        model = model, assistant = assistant, lastMessage = true,
                                        onFork = {}, onRegenerate = {}, onEdit = {}, onShare = {},
                                        onDelete = {}, onUpdate = {},
                                    )
                                }
                            }
                            SubagentApprovalDialog()
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @After fun close() {
        SubagentApprovalQueue.requests.value.toList().forEach { SubagentApprovalQueue.forget(it.tool.toolCallId) }
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.finish() }
    }

    private fun screenshot(name: String) {
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        File(output, "$name.png").outputStream().use {
            requireNotNull(instrumentation.uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    private fun passed(name: String, details: JsonObject) {
        File(output, "$name.json").writeText(details.toString())
    }
    private class Fixture(private val payload: String) : Provider<ProviderSetting.OpenAI> {
        val calls = AtomicInteger()
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()
        override suspend fun generateText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams): TextGenerationResult = error("stream only")
        override suspend fun streamText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams): Flow<StreamChunk> = flow {
            val index = calls.getAndIncrement()
            val text = if (index == 0) payload else "Device fixture finished."
            emit(StreamChunk.TextStart("t$index"))
            text.chunked(7).forEach { emit(StreamChunk.TextDelta("t$index", it)); delay(4) }
            emit(StreamChunk.TextEnd("t$index"))
            emit(StreamChunk.Finish("stop"))
        }
    }
    private suspend fun generate(fixture: Fixture, tools: List<Tool>, noRawDsml: Boolean): List<UIMessage> {
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("fixture has no accounts") })
        manager.registerProvider("openai", fixture)
        val handler = GenerationHandler(context, manager, JsonInstant, GlobalContext.get().get<UsageRecorder>())
        var final = emptyList<UIMessage>()
        var frames = 0
        withContext(Dispatchers.Main) { loading.value = true }
        handler.generateText(
            settings = settings, model = model, messages = listOf(UIMessage.user("Device regression fixture")),
            assistant = assistant, tools = tools, emitIncrementalUpdates = true,
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) {
                if (noRawDsml) assertFalse("DSML leaked in frame $frames", chunk.messages.any { m ->
                    m.parts.filterIsInstance<UIMessagePart.Text>().any { it.text.contains("DSML") }
                })
                final = chunk.messages
                chunk.messages.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.let { message ->
                    withContext(Dispatchers.Main) { current.value = message }
                    compose.mainClock.advanceTimeBy(16)
                    frames++
                }
            }
        }
        withContext(Dispatchers.Main) { loading.value = false }
        assertTrue("No stream frames rendered", frames > 1)
        compose.waitForIdle()
        return final
    }

    @Test fun codeExamplesStayVisibleAndNeverExecute() = runBlocking {
        val call = """<｜DSML｜invoke name="clipboard_tool"><｜DSML｜parameter name="action" string="true">write</｜DSML｜parameter></｜DSML｜invoke>"""
        val examples = listOf("Example: `$call`", "Example: ``$call``", "    $call", "\t$call", "> $call", "```xml\n$call\n```", "- ```xml\n$call\n```")
        examples.forEach { text ->
            assertTrue(parseDsmlToolCalls(text, setOf("clipboard_tool")).isEmpty())
            assertEquals(text, stripDsmlBlocks(text))
            assertEquals(text, maskStreamingDsmlText(text))
        }
        var executed = 0
        val fixture = Fixture(examples.first())
        val tool = Tool("clipboard_tool", "Fixture write", parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { executed++; listOf(UIMessagePart.Text("written")) })
        val final = generate(fixture, listOf(tool), noRawDsml = false)
        assertEquals(0, executed)
        assertEquals(1, fixture.calls.get())
        assertEquals(examples.first(), final.last().toText())
        assertTrue(final.last().getTools().isEmpty())
        screenshot("01-code-example")
        passed("01-code-example", buildJsonObject { put("examples", examples.size); put("executions", executed); put("requests", fixture.calls.get()) })
    }

    @Test fun markdownParameterWritesExactFileWithoutStreamingMarkup() = runBlocking {
        val contents = "# README\n```kotlin\nprintln(1)\n```\n\n> quote\n    indented\n~~~xml\n<tag/>\n~~~\n"
        val invoke = """<｜DSML｜invoke name="write_file">
<｜DSML｜parameter name="path" string="true">/workspace/README.md</｜DSML｜parameter>
<｜DSML｜parameter name="text" string="true">$contents</｜DSML｜parameter>
</｜DSML｜invoke>"""
        for (payload in listOf(invoke, "<｜DSML｜function_calls>\n$invoke\n</｜DSML｜function_calls>")) {
            val parsed = parseDsmlToolCalls(payload, setOf("workspace_write_file")).single()
            assertEquals(contents, JsonInstant.parseToJsonElement(parsed.input).jsonObject.getValue("text").jsonPrimitive.content)
            for (end in 1..payload.length) assertFalse(maskStreamingDsmlText(payload.take(end)).contains("DSML"))
        }
        val file = File(output, "README.md")
        var executions = 0
        val tool = Tool("workspace_write_file", "Fixture writes app-private file", parameters = { InputSchema.Obj(JsonObject(emptyMap())) }, execute = { args ->
            executions++
            file.writeText(args.jsonObject.getValue("text").jsonPrimitive.content)
            listOf(UIMessagePart.Text("written to isolated fixture file"))
        })
        val fixture = Fixture("<｜DSML｜function_calls>\n$invoke\n</｜DSML｜function_calls>")
        val final = generate(fixture, listOf(tool), noRawDsml = true)
        assertEquals(1, executions)
        assertEquals(contents, file.readText())
        assertEquals(2, fixture.calls.get())
        assertTrue(final.last().getTools().single().isExecuted)
        assertEquals("workspace_write_file", final.last().getTools().single().toolName)
        screenshot("02-markdown-write")
        passed("02-markdown-write", buildJsonObject { put("executions", executions); put("requests", fixture.calls.get()); put("exactFileMatch", true) })
    }

    @Test fun dsmlAliasRequiresApprovalAndCanBeDeniedOnScreen() = runBlocking {
        var executions = 0
        val tool = Tool("workspace_shell", "Approval fixture", parameters = { InputSchema.Obj(JsonObject(emptyMap())) }, needsApproval = { true },
            execute = { executions++; listOf(UIMessagePart.Text("executed")) })
        val fixture = Fixture("""<｜DSML｜invoke name="bash"><｜DSML｜parameter name="command" string="true">echo DSML_ACCEPTANCE</｜DSML｜parameter></｜DSML｜invoke>""")
        val final = generate(fixture, listOf(tool), noRawDsml = true)
        val pending = final.last().getTools().single()
        assertEquals("workspace_shell", pending.toolName)
        assertEquals(ToolApprovalState.Pending, pending.approvalState)
        assertFalse(pending.isExecuted)
        assertEquals(0, executions)
        val waiters = SubagentApprovalQueue.registerBatch("fixture", "DSML approval", listOf(pending))
        compose.waitForIdle()
        val label = context.localizedToolDisplayName(pending.toolName)
        compose.onNodeWithText(label).assertIsDisplayed()
        screenshot("03-dsml-approval")
        compose.onNodeWithText(context.getString(R.string.subagent_approval_deny)).performClick()
        assertFalse(withTimeout(5_000) { waiters.getValue(pending.toolCallId).await() })
        assertEquals(0, executions)
        SubagentApprovalQueue.forget(pending.toolCallId)
        passed("03-dsml-approval", buildJsonObject { put("pendingBeforeDecision", true); put("deniedViaUi", true); put("executions", executions) })
    }

    @Test fun mcpApprovalDialogsKeepEverySourceDistinct() = runBlocking {
        val names = listOf("mcp__x75325de55177__delete_file", "mcp__x4e595de55177__delete_file",
            "gmcp_delete_file_11111111111111111111111111111111", "gmcp_delete_file_11111111111111111111111111111112")
        val labels = names.map { context.localizedToolDisplayName(it) }
        assertEquals(4, labels.toSet().size)
        names.forEachIndexed { index, name ->
            val tool = UIMessagePart.Tool("mcp-$index", name, "{\"path\":\"/fixture/item\"}", approvalState = ToolApprovalState.Pending)
            val waiters = SubagentApprovalQueue.registerBatch("mcp", "MCP source verification", listOf(tool))
            compose.waitForIdle()
            compose.onNodeWithText(labels[index]).assertIsDisplayed()
            screenshot("04-mcp-source-$index")
            compose.onNodeWithText(context.getString(R.string.subagent_approval_deny)).performClick()
            assertFalse(withTimeout(5_000) { waiters.getValue(tool.toolCallId).await() })
            SubagentApprovalQueue.forget(tool.toolCallId)
        }
        passed("04-mcp-sources", buildJsonObject { put("distinctLabels", labels.size); putJsonArray("labels") { labels.forEach { add(it) } }; put("deniedViaUi", true) })
    }
}
