package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.TokenUsage
import android.content.ContextWrapper
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.core.ToolResourceAccess
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.ai.util.HttpException
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.data.ai.tools.pureToolSegments
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.service.withRestoredToolOutputs
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 多步工具循环的同源回归用例（上游 `e10e1043` 修掉、本仓 `GenerationHandler` 同源存在的三条）：
 *
 * 1. **空输出工具会被之后每一步重复执行** —— `UIMessagePart.Tool.isExecuted` 的定义是
 *    `output.isNotEmpty()`，工具返回 `emptyList()` 时回填后仍算「未执行」，下一轮又把它选出来。
 *    修法：回填前补 `EMPTY_TOOL_OUTPUT` 占位。
 * 2. **同批「需审批 + 自动」时自动工具被整批跳过** —— 审批阶段提前 `break`，且续跑筛
 *    `canResumeExecution`（`Auto → false`）。修法：审批阶段只标 `Pending`，执行阶段跑所有未执行的。
 * 3. **停止生成时已执行完的工具结果丢失** —— 结果攒在局部列表、只在整批之后统一回填，
 *    取消直接 rethrow。修法：每完成一个就回填并 emit。
 *
 * 为什么这里是**真跑循环**而不是纯逻辑单测：这三条都关乎「执行阶段怎么选、什么时候回填」，
 * 只有把 `GenerationHandler.generateText` 整条流跑起来才能证伪。循环唯一的 Android 依赖是
 * `Context`，只在两处用到（`Log`、超长输出的 `filesDir` 落盘），故用 `ContextWrapper(null)`
 * + `unitTests.returnDefaultValues` 兜住；provider 侧用脚本化的假实现（本仓无 Robolectric，
 * 也不需要真的发请求）。
 *
 * 用例互相独立：三处修复各自回滚一次都能让对应用例变红（见类尾注释里的实测记录）。
 */
class GenerationToolLoopTest {
    @Test
    fun gatewayTimeoutDoesNotResubmitToAnotherKeyOrFallback() = runBlocking {
        val fallback = model.copy(id = Uuid.random(), modelId = "fallback")
        val settings = Settings(
            providers = listOf(providerSetting.copy(
                models = listOf(model, fallback),
                apiKeys = listOf(ApiKeyEntry("a"), ApiKeyEntry("b")),
            )),
            chatModelId = model.id, fallbackChatModelId = fallback.id,
            retrySetting = RetrySetting(enabled = true, delaysSeconds = listOf(0, 0)),
        )
        val provider = ScriptedProvider { _, _ -> throw HttpException("HTTP 524: rate limit", 524) }
        val failure = runCatching {
            handler(provider).generateText(
                settings = settings, model = model, assistant = Assistant(chatModelId = model.id),
                messages = listOf(UIMessage.user("hi")), tools = emptyList(),
            ).collect {}
        }.exceptionOrNull()
        assertTrue(failure?.isAmbiguousGenerationTimeout() == true)
        assertEquals(listOf(model.id), provider.requests.map { it.model.id })
    }

    @Test
    fun cleanRequestRebuildsToolsOnFallbackAndReplaysOnlyTheAllowedResult() = runBlocking {
        val fallback = model.copy(id = Uuid.random(), tools = setOf(BuiltInTools.ImageGeneration, BuiltInTools.Search))
        val settings = Settings(
            pureRequestEnabled = true, pureRequestKeepTools = true,
            providers = listOf(providerSetting.copy(models = listOf(model, fallback))),
            chatModelId = model.id, fallbackChatModelId = fallback.id,
        )
        val assistant = Assistant(systemPrompt = "persona", enableWebSearch = true).forChatRequest(settings, false)
        val provider = ScriptedProvider { step, messages ->
            assertEquals(listOf(UIMessagePart.Text("persona")), messages.first().parts)
            when (step) {
                0 -> error("primary unavailable")
                1 -> toolCallStep(toolCall("time", "get_time_info"))
                2 -> {
                    val result = messages.last().getTools().single()
                    assertEquals("time", result.toolCallId)
                    assertTrue(result.isExecuted)
                    textStep("done")
                }
                else -> error("unexpected extra request")
            }
        }
        handler(provider).generateText(
            settings = settings, model = model.forChatRequest(assistant, settings), assistant = assistant,
            messages = listOf(UIMessage.user("time?")),
            tools = pureToolSegments(settings, assistant, model).flatMap { it.tools },
        ).collect {}
        assertEquals(3, provider.requests.size)
        assertTrue(provider.requests.first().tools.any { it.name == "search_web" })
        for (request in provider.requests.drop(1)) {
            assertEquals(setOf(BuiltInTools.Search), request.model.tools)
            assertEquals(listOf("get_time_info"), request.tools.map { it.name })
        }
    }

    @Test
    fun `group unavailable batch is denied and committed without invoking any tool`() {
        val a = app.androidrik.rikkahub.data.model.GroupChatMember(Uuid.random(), "A")
        val b = app.androidrik.rikkahub.data.model.GroupChatMember(Uuid.random(), "B")
        val assistant = Assistant(chatModelId = model.id).copy(groupChatContext =
            app.androidrik.rikkahub.data.model.GroupChatContext(a, listOf(a, b)))
        var executions = 0
        val safe = tool("safe") { executions++; listOf(UIMessagePart.Text("must not execute")) }
        val provider = ScriptedProvider { _, _ -> toolCallStep(toolCall("private", "private_tool"), toolCall("safe", "safe")) }
        val result = runGeneration(provider, listOf(safe), assistant = assistant).last().last()
        assertEquals(0, executions)
        assertEquals(1, provider.calls.get())
        assertTrue(result.getTools().all { it.isExecuted && it.approvalState is ToolApprovalState.Denied })

        val mixedProvider = ScriptedProvider { _, _ -> toolCallStep(toolCall("private", "private_tool"), toolCall("pending", "safe")) }
        val mixed = runGeneration(mixedProvider, listOf(tool("safe", needsApproval = true) { executions++; emptyList() }),
            assistant = assistant).last().last()
        assertEquals(0, executions)
        assertEquals(1, mixedProvider.calls.get())
        assertTrue(mixed.getTools().all { it.isExecuted && it.approvalState is ToolApprovalState.Denied })

        val neverCalled = ScriptedProvider { _, _ -> error("Revoked approval must not make a model request") }
        val resumed = runGeneration(neverCalled, emptyList(), messages = listOf(UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(toolCall("old", "group_linux").copy(approvalState = ToolApprovalState.Approved)))),
            assistant = assistant).last().last()
        assertEquals(0, neverCalled.calls.get())
        assertTrue(resumed.getTools().single().isExecuted)
        assertTrue(resumed.getTools().single().approvalState is ToolApprovalState.Denied)

        val notices = mutableListOf<GenerationNotice>()
        runBlocking {
            val noticeProvider = ScriptedProvider { _, _ -> toolCallStep(toolCall("private", "private_tool"), toolCall("safe", "safe")) }
            handler(noticeProvider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = assistant,
                tools = listOf(safe),
            ).collect { chunk ->
                if (chunk is GenerationChunk.Notice) notices += chunk.notice
            }
        }
        val unauthorized = notices.filterIsInstance<GenerationNotice.GroupToolUnauthorized>().single()
        assertEquals(listOf("private_tool"), unauthorized.toolNames)
        assertTrue(unauthorized.isTerminalStop)
    }
    @Test
    fun `provider first-chunk timeout overrides the global value at runtime`() = runBlocking {
        val provider = stallingProvider()
        val settings = Settings(
            providers = listOf(providerSetting.copy(retryOption = RetrySetting(firstChunkTimeoutSeconds = 5))),
            chatModelId = model.id,
            retrySetting = RetrySetting(firstChunkTimeoutSeconds = 300),
        )
        val error = runCatching {
            withTimeout(8000) {
                handler(provider).generateText(settings, model, listOf(UIMessage.user("hi")),
                    assistant = Assistant(chatModelId = model.id), tools = emptyList()).collect {}
            }
        }.exceptionOrNull()
        assertTrue("Expected stream idle timeout, got $error", error is StreamIdleTimeoutException)
        assertEquals(5000L, (error as StreamIdleTimeoutException).timeoutMs)
    }

    @Test
    fun `global mid-stream timeout is used when the provider inherits settings`() = runBlocking {
        val settings = Settings(providers = listOf(providerSetting), chatModelId = model.id,
            retrySetting = RetrySetting(streamIdleTimeoutSeconds = 5))
        val error = runCatching {
            withTimeout(8000) {
                handler(stallingProvider("partial answer ".repeat(5))).generateText(
                    settings, model, listOf(UIMessage.user("hi")),
                    assistant = Assistant(chatModelId = model.id), tools = emptyList()).collect {}
            }
        }.exceptionOrNull()
        assertTrue("Expected partial draft, got $error", error is GenerationPartialFailureException)
        val cause = (error as GenerationPartialFailureException).cause
        assertTrue(cause is StreamIdleTimeoutException)
        assertEquals(5000L, (cause as StreamIdleTimeoutException).timeoutMs)
    }

    private fun stallingProvider(text: String? = null) = object : Provider<ProviderSetting.OpenAI> {
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()
        override suspend fun generateText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>,
            params: TextGenerationParams): TextGenerationResult = error("stream only")
        override suspend fun streamText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>,
            params: TextGenerationParams): Flow<StreamChunk> = flow {
            if (text != null) {
                emit(StreamChunk.TextStart("text"))
                emit(StreamChunk.TextDelta("text", text))
            }
            awaitCancellation()
        }
    }

    @Test
    fun `generation loop honors provider continuation budget over global setting`() = runBlocking {
        val provider = ScriptedProvider { _, _ -> textStep("more").dropLast(1) + StreamChunk.Finish("length") }
        val policy = RetrySetting(autoContinueOnLengthTruncation = true, maxAutoContinuations = 2)
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting.copy(retryOption = policy)),
                chatModelId = model.id,
                retrySetting = policy.copy(maxAutoContinuations = 0),
            ),
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect {}
        assertEquals(3, provider.calls.get())
    }

    @Test
    fun `generation loop can leave incomplete output without automatically continuing`() = runBlocking {
        val provider = ScriptedProvider { _, _ -> textStep("interrupted answer").dropLast(1) }
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id,
                retrySetting = RetrySetting(autoContinueOnIncomplete = false)),
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect {}
        assertEquals(1, provider.calls.get())
    }

    @Test fun `compressed history does not exhaust serial or parallel tool result budgets`() = runBlocking {
        for (parallel in listOf(false, true)) {
            val history = listOf(
                UIMessage.user("historical value 12345 ".repeat(10_000)),
                UIMessage.assistant("old answer"),
                UIMessage.user("current task"),
            )
            assertTrue(app.androidrik.rikkahub.utils.estimateTokenCount(history) > 8_000)
            val tools = (1..if (parallel) 2 else 1).map { index ->
                tool("read_$index", concurrentSafe = parallel) { listOf(UIMessagePart.Text("exact result $index")) }
            }
            val requests = mutableListOf<List<UIMessage>>()
            val provider = ScriptedProvider { index, messages ->
                requests += messages
                if (index == 0) toolCallStep(*tools.mapIndexed { i, tool -> toolCall("call-$i", tool.name) }.toTypedArray())
                else textStep("done")
            }
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id, contextLengthOverride = 8_000),
                model = model,
                messages = history,
                compressionWindow = Conversation.CompressionWindow(UIMessage.user("older turns summarized"), 1),
                contextGuard = ContextBudgetGuard(windowTokens = 8_000),
                assistant = Assistant(chatModelId = model.id),
                tools = tools,
            ).collect {}
            assertEquals(2, requests.size)
            val results = requests.last().flatMap { it.getTools() }.associateBy { it.toolName }
            tools.forEachIndexed { index, tool ->
                assertEquals(listOf(UIMessagePart.Text("exact result ${index + 1}")), results.getValue(tool.name).output)
            }
            assertFalse(requests.last().any { it.toText().orEmpty().contains("historical value") })
        }
    }

    @Test fun `streaming deltas can coalesce while finish boundaries stay immediate`() = runBlocking {
        val provider = ScriptedProvider { _, _ -> textStep("complete text") }
        val chunks = mutableListOf<GenerationChunk.Messages>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect { if (it is GenerationChunk.Messages) chunks += it }
        assertTrue(chunks.any { it.coalescible })
        assertTrue(chunks.filter { it.messages.last().finishReason != null }.all { !it.coalescible })
        assertFalse(chunks.last().coalescible)
        assertEquals("complete text", chunks.last().messages.last().toText())
    }

    @Test fun `waiting for background work commits the complete batch and ends without another model call`() {
        val wait = app.androidrik.rikkahub.data.ai.tools.createAwaitBackgroundTasksTool { listOf("run:pending") }
        val sibling = tool("independent") { listOf(UIMessagePart.Text("saved")) }
        val provider = ScriptedProvider { _, _ -> toolCallStep(
            toolCall("wait", wait.name), toolCall("sibling", sibling.name)) }
        val sent = runGeneration(provider, listOf(wait, sibling))
        assertEquals(1, provider.calls.get())
        assertTrue(sent.last().last().getTools().all { it.isExecuted })
    }

    @Test fun `a wait racing with task completion continues to process results`() {
        val wait = app.androidrik.rikkahub.data.ai.tools.createAwaitBackgroundTasksTool { emptyList() }
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(toolCall("wait", wait.name)) else textStep("completed result")
        }
        val sent = runGeneration(provider, listOf(wait))
        assertEquals(2, provider.calls.get())
        assertTrue(sent.flatten().flatMap { it.getTools() }.any { tool -> tool.output
            .filterIsInstance<UIMessagePart.Text>().any { it.text.contains("\"status\":\"ready\"") } })
    }

    @Test fun `serial tool starts are visible before results and later tools wait for admission`() {
        val first = tool("workspace_shell") { listOf(UIMessagePart.Text("one")) }
        val second = tool("serial_next") { listOf(UIMessagePart.Text("two")) }
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(toolCall("a", first.name), toolCall("b", second.name))
            else textStep("done")
        }
        val states = runGeneration(provider, listOf(first, second)).map { it.last().getTools() }
        assertTrue(states.any { calls ->
            calls.size == 2 && calls.first().runningSinceNanos != null && !calls.first().isExecuted &&
                calls.last().queued && calls.last().startedAt == null
        })
        assertTrue(states.any { calls ->
            calls.size == 2 && calls.first().timing != null && calls.last().runningSinceNanos != null
        })
        assertTrue(states.any { calls ->
            calls.size == 2 && calls.all { it.isExecuted && it.timing != null && !it.queued && it.runningSinceNanos == null }
        })
    }

    @Test fun `concurrent-safe tools in the same batch execute in parallel and all results commit`() {
        // 车道并行（借鉴 NMoi D254）：同批连续 concurrentSafe 工具并发执行。
        // 判据用**在飞计数**钉住：两个各挂 150ms 的只读工具若串行，max in-flight = 1；
        // 并行则 ≥ 2。回填语义不变：每个 toolCallId 都有结果。
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        fun laneTool(name: String) = tool(name, concurrentSafe = true) {
            maxInFlight.updateAndGet { maxOf(it, inFlight.incrementAndGet()) }
            try {
                delay(150)
                listOf(UIMessagePart.Text("done:$name"))
            } finally {
                inFlight.decrementAndGet()
            }
        }
        val read1 = laneTool("read_1")
        val read2 = laneTool("read_2")
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) {
                toolCallStep(toolCall("call-1", read1.name), toolCall("call-2", read2.name))
            } else {
                textStep("final answer")
            }
        }
        val sent = runGeneration(provider, listOf(read1, read2))
        assertTrue(sent.any { snapshot ->
            snapshot.last().getTools().count { it.runningSinceNanos != null && !it.isExecuted } == 2
        })
        assertEquals(2, provider.calls.get())
        assertTrue("expected parallel execution, max in-flight was ${maxInFlight.get()}",
            maxInFlight.get() >= 2)
        assertTrue(sent.last().last().getTools().all { it.isExecuted })
        val outputs = sent.last().last().getTools().map { it.output }
        assertTrue(outputs.any { it.filterIsInstance<UIMessagePart.Text>().any { t -> t.text == "done:read_1" } })
        assertTrue(outputs.any { it.filterIsInstance<UIMessagePart.Text>().any { t -> t.text == "done:read_2" } })
    }

    @Test fun parallelFailuresTriggerOneBudgetNoticeAndAllResultsCommit() = runBlocking {
        val budget = WorkspaceTurnBudget(maxSteps = 1)
        val notices = mutableListOf<GenerationNotice>()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val entered = AtomicInteger()
        val tools = List(3) { i ->
            tool("workspace_fail_$i", concurrentSafe = true) {
                if (entered.incrementAndGet() == 3) gate.complete(Unit)
                kotlinx.coroutines.withTimeout(3000) { gate.await() }
                error("sample failure $i")
            }
        }
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(*tools.map { toolCall(it.name, it.name) }.toTypedArray())
            else textStep("unexpected continuation")
        }
        var committed = emptyList<UIMessagePart.Tool>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = tools,
            workspaceBudget = budget,
        ).collect { chunk ->
            if (chunk is GenerationChunk.Notice) notices += chunk.notice
            if (chunk is GenerationChunk.Messages) committed = chunk.messages.last().getTools()
        }
        assertEquals(1, provider.calls.get())
        assertEquals(3, budget.usedSteps)
        assertEquals(3, committed.count { it.isExecuted })
        assertEquals(2, notices.filterIsInstance<GenerationNotice.WorkspaceBudgetExhausted>().single().steps)
    }

    @Test fun failedDuplicateCallsSettleEveryPartWithoutReplayingTheOperation() {
        for (parallel in listOf(false, true)) {
            val attempts = AtomicInteger()
            val failing = tool("uncertain", concurrentSafe = parallel) {
                attempts.incrementAndGet()
                error("outcome unknown")
            }
            val provider = ScriptedProvider { index, _ ->
                if (index == 0) toolCallStep(toolCall("a", failing.name), toolCall("b", failing.name))
                else textStep("done")
            }
            val snapshots = runGeneration(provider, listOf(failing))
            val calls = snapshots.last { it.last().getTools().size == 2 }.last().getTools()
            assertEquals(1, attempts.get())
            assertTrue(calls.all { it.isExecuted })
            assertEquals(calls.first().output, calls.last().output)
            assertTrue((calls.first().output.single() as UIMessagePart.Text).text.contains("outcome unknown"))
        }
    }

    @Test fun duplicateIdsKeepIndependentRunningPartsAndResults() {
        val slow = tool("slow_read", concurrentSafe = true) {
            delay(250)
            listOf(UIMessagePart.Text("first"))
        }
        val quick = tool("quick_read", concurrentSafe = true) {
            delay(60)
            listOf(UIMessagePart.Text("second"))
        }
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
            toolCall("call_0", slow.name).copy(approvalState = ToolApprovalState.Approved),
            UIMessagePart.Text("between"),
            toolCall("call_0", quick.name).copy(approvalState = ToolApprovalState.Approved),
        ))
        val snapshots = runGeneration(
            ScriptedProvider { _, _ -> textStep("done") }, listOf(slow, quick), listOf(UIMessage.user("hi"), message),
        ).map { it.last().getTools() }
        assertTrue(snapshots.any { calls ->
            calls.size == 2 && calls[0].toolName == slow.name && calls[0].runningSinceNanos != null &&
                calls[1].toolName == quick.name && calls[1].isExecuted
        })
        val finished = snapshots.last { it.size == 2 && it.all { call -> call.isExecuted } }
        assertEquals(listOf("first", "second"), finished.map { (it.output.single() as UIMessagePart.Text).text })
    }

    @Test fun `serial tool between concurrent-safe tools flushes the lane first`() {
        // 车道冲刷语义：只读工具后面跟写类工具时，写类工具等车道全部完成再执行——
        // 顺序语义与串行一致（读先完成，写不与读并发）。
        val events = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val reader = tool("reader", concurrentSafe = true) {
            events.add("reader-start")
            try {
                delay(100)
                listOf(UIMessagePart.Text("read-done"))
            } finally {
                events.add("reader-end")
            }
        }
        val writer = tool("writer") {
            events.add("writer-start")
            listOf(UIMessagePart.Text("write-done"))
        }
        val provider = ScriptedProvider { _, _ -> toolCallStep(
            toolCall("r", reader.name), toolCall("w", writer.name)) }
        val sent = runGeneration(provider, listOf(reader, writer))
        assertTrue(sent.last().last().getTools().all { it.isExecuted })
        val sequence = events.toList()
        assertTrue("expected writer after reader drained, got $sequence",
            sequence.indexOf("writer-start") > sequence.indexOf("reader-end"))
    }

    @Test fun `writes to distinct files execute concurrently`() {
        val entered = AtomicInteger()
        val bothEntered = CompletableDeferred<Unit>()
        fun writer(name: String, path: String) = tool(
            name, resourceAccess = { ToolResourceAccess(writes = setOf(path)) },
        ) {
            if (entered.incrementAndGet() == 2) bothEntered.complete(Unit)
            withTimeout(5_000) { bothEntered.await() }
            listOf(UIMessagePart.Text("done:$name"))
        }
        val tools = listOf(writer("write_a", "file/project/a"), writer("write_b", "file/project/b"))
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(toolCall("a", tools[0].name), toolCall("b", tools[1].name))
            else textStep("done")
        }
        val sent = runGeneration(provider, tools)
        assertEquals(2, entered.get())
        assertTrue(sent.last().last().getTools().all { it.output.single() is UIMessagePart.Text })
        assertTrue(sent.last().last().getTools().all { it.output.single().let { part ->
            (part as UIMessagePart.Text).text.startsWith("done:")
        } })
    }

    @Test fun `conflicting file accesses and directory scans keep input order`() {
        for (readerPath in listOf("file/project/a", "file/project")) {
            val events = mutableListOf<String>()
            val write = tool("write", resourceAccess = { ToolResourceAccess(writes = setOf("file/project/a")) }) {
                delay(25)
                events += "write"
                listOf(UIMessagePart.Text("written"))
            }
            val read = tool("read", concurrentSafe = true,
                resourceAccess = { ToolResourceAccess(reads = setOf(readerPath)) }) {
                events += "read"
                listOf(UIMessagePart.Text("read"))
            }
            val provider = ScriptedProvider { index, _ ->
                if (index == 0) toolCallStep(toolCall("w", "write"), toolCall("r", "read"))
                else textStep("done")
            }
            runGeneration(provider, listOf(write, read))
            assertEquals(listOf("write", "read"), events)
        }
    }

    @Test fun `unknown resource access remains a serial barrier`() {
        val events = mutableListOf<String>()
        val first = tool("first", concurrentSafe = true) {
            delay(25)
            events += "first"
            listOf(UIMessagePart.Text("first"))
        }
        val unknown = tool("unknown", concurrentSafe = true, resourceAccess = { null }) {
            events += "unknown"
            listOf(UIMessagePart.Text("unknown"))
        }
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(toolCall("1", "first"), toolCall("2", "unknown"))
            else textStep("done")
        }
        runGeneration(provider, listOf(first, unknown))
        assertEquals(listOf("first", "unknown"), events)
    }

    /** design-longfile-architecture-2026-12-13 P8 · data/ai/GenerationHandler.kt */
    @Test fun `deferred duplicate commits before the serial barrier and before visible results`() = runBlocking {
        val events = java.util.concurrent.CopyOnWriteArrayList<String>()
        val reader = tool("read_one", concurrentSafe = true) {
            events += "read"
            listOf(UIMessagePart.Text("value"))
        }
        val writer = tool("write_one") {
            events += "write"
            listOf(UIMessagePart.Text("done"))
        }
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(
                toolCall("a", reader.name), toolCall("b", reader.name), toolCall("c", writer.name)
            ) else textStep("finished")
        }
        fun completed(messages: List<UIMessage>) = messages.last().getTools()
            .filter { it.isExecuted }.joinToString("") { it.toolCallId }
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("start")),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(reader, writer),
            onMessagesCommitted = { events += "commit " + completed(it) },
        ).collect { chunk ->
            if (chunk is GenerationChunk.Messages) {
                val ids = completed(chunk.messages)
                if (ids.isNotEmpty()) events += "emit $ids"
            }
        }
        assertEquals(
            listOf("read", "commit a", "commit ab", "write", "commit abc"),
            events.filterNot { it.startsWith("emit ") },
        )
        assertEquals(listOf("emit a", "emit ab", "emit abc"), events.filter { it.startsWith("emit ") }.distinct())
        for (ids in listOf("a", "ab", "abc")) {
            assertTrue(events.indexOf("commit $ids") < events.indexOf("emit $ids"))
        }
        assertEquals(2, provider.calls.get())
    }

    /** design-longfile-architecture-2026-12-13 P8 · data/ai/GenerationHandler.kt */
    @Test fun `parallel limit stays at four and signatures reset between steps`() {
        val inFlight = AtomicInteger()
        val peak = AtomicInteger()
        val total = AtomicInteger()
        val firstFour = CompletableDeferred<Unit>()
        val readers = (1..6).map { index ->
            tool("reader_$index", concurrentSafe = true) {
                total.incrementAndGet()
                val active = inFlight.incrementAndGet()
                peak.updateAndGet { maxOf(it, active) }
                try {
                    if (active == 4) firstFour.complete(Unit)
                    withTimeout(5_000) { firstFour.await() }
                    delay(50)
                    listOf(UIMessagePart.Text("read $index"))
                } finally {
                    inFlight.decrementAndGet()
                }
            }
        }
        val provider = ScriptedProvider { step, _ ->
            when (step) {
                0 -> toolCallStep(*readers.map { toolCall(it.name, it.name) }.toTypedArray())
                1 -> toolCallStep(toolCall("again", readers.first().name))
                else -> textStep("finished")
            }
        }
        runGeneration(provider, readers)
        assertEquals(4, peak.get())
        assertEquals(7, total.get())
        assertEquals(3, provider.calls.get())
    }

    // ---- 假 provider ----

    private class ScriptedProvider(
        private val script: (callIndex: Int, messages: List<UIMessage>) -> List<StreamChunk>,
    ) : Provider<ProviderSetting.OpenAI> {
        val calls = AtomicInteger(0)
        val requests = mutableListOf<TextGenerationParams>()

        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult = error("这些用例只走流式路径")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> = flow {
            requests += params
            script(calls.getAndIncrement(), messages).forEach { emit(it) }
        }
    }

    // ---- 固定夹具 ----

    private val model = Model(
        modelId = "test-model",
        displayName = "Test Model",
        id = Uuid.parse("11111111-1111-4111-8111-111111111111"),
        abilities = listOf(ModelAbility.TOOL),
    )

    private val providerSetting = ProviderSetting.OpenAI(
        id = Uuid.parse("22222222-2222-4222-8222-222222222222"),
        models = listOf(model),
        apiKey = "test-key",
    )

    private fun handler(
        provider: Provider<ProviderSetting.OpenAI>,
        firstChunkIdleTimeoutMs: Long? = null,
        midStreamIdleTimeoutMs: Long? = null,
    ): GenerationHandler {
        // ContextWrapper(null)：循环只把它交给 Log / filesDir，单测里两者都不该被真正用到
        val context = ContextWrapper(null)
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("no account provider in tests") })
        manager.registerProvider("openai", provider)
        return GenerationHandler(
            context = context,
            providerManager = manager,
            json = JsonInstant,
            // 空记录器：这些用例考的是生成循环，不需要真的往 usage_record 写行
            usageRecorder = noopUsageRecorder(),
            firstChunkIdleTimeoutMs = firstChunkIdleTimeoutMs,
            midStreamIdleTimeoutMs = midStreamIdleTimeoutMs,
        )
    }

    private val deepSeekSetting get() = providerSetting.copy(baseUrl = "https://api.deepseek.com/v1")
    private val deepSeekWithdrawSetting get() = deepSeekSetting.copy(deepseekWithdrawStreamRefusal = true)

    @Test fun `DeepSeek preserves streamed output on refusal by default while stopping tools and keeping late usage`() = runBlocking {
        assertFalse(deepSeekSetting.deepseekWithdrawStreamRefusal)
        val executed = AtomicInteger()
        val localTool = tool("local") {
            executed.incrementAndGet()
            listOf(UIMessagePart.Text("approved result"))
        }
        val provider = ScriptedProvider { index, _ ->
            when (index) {
                0 -> listOf(StreamChunk.Usage(TokenUsage(completionTokens = 4))) + toolCallStep(toolCall("old", "local"))
                1 -> listOf(
                    StreamChunk.ReasoningStart("thought"),
                    StreamChunk.ReasoningDelta("thought", "kept reasoning"),
                    StreamChunk.ReasoningEnd("thought"),
                ) + textStep("kept text").dropLast(1) + toolCallStep(toolCall("new", "local")).dropLast(1) + listOf(
                    StreamChunk.Finish("content_filter"),
                    StreamChunk.Usage(TokenUsage(completionTokens = 8, safetyTokens = 2)),
                    StreamChunk.TextDelta("text", "late text"),
                    StreamChunk.Finish("stop"),
                )
                else -> error("refusals must end the turn")
            }
        }
        val snapshots = mutableListOf<UIMessage>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(deepSeekSetting), chatModelId = model.id),
            model = model, messages = listOf(UIMessage.user("hi")), assistant = Assistant(chatModelId = model.id),
            tools = listOf(localTool), emitIncrementalUpdates = true,
        ).collect { if (it is GenerationChunk.Messages) snapshots += it.messages.last() }
        assertEquals(2, provider.calls.get())
        assertEquals(1, executed.get())
        val final = snapshots.last()
        assertEquals("content_filter", final.finishReason)
        assertFalse(final.finishIncomplete)
        assertEquals(listOf("kept text"), final.parts.filterIsInstance<UIMessagePart.Text>().map { it.text })
        assertEquals("kept reasoning", final.reasoningText())
        assertFalse(final.toText().contains("late text"))
        assertEquals(12, final.usage?.completionTokens)
        assertEquals(8, final.lastUsage?.completionTokens)
        assertEquals(2, final.usage?.safetyTokens)
        assertTrue(final.parts.any { it is UIMessagePart.Tool && it.toolCallId == "old" && it.isExecuted })
        assertTrue(final.parts.none { it is UIMessagePart.Tool && it.toolCallId == "new" })
    }

    @Test fun `DeepSeek withdraws a tool step before approval when withdrawal switch is enabled`() = runBlocking {
        val executed = AtomicInteger()
        val localTool = tool("local") {
            executed.incrementAndGet()
            listOf(UIMessagePart.Text("approved result"))
        }
        val provider = ScriptedProvider { index, _ ->
            when (index) {
                0 -> listOf(StreamChunk.Usage(TokenUsage(completionTokens = 4))) + toolCallStep(toolCall("old", "local"))
                1 -> listOf(
                    StreamChunk.ReasoningStart("thought"),
                    StreamChunk.ReasoningDelta("thought", "discard reasoning"),
                    StreamChunk.ReasoningEnd("thought"),
                ) + textStep("discard text").dropLast(1) + toolCallStep(toolCall("new", "local")).dropLast(1) + listOf(
                    StreamChunk.Finish("content_filter"),
                    StreamChunk.Usage(TokenUsage(completionTokens = 8, safetyTokens = 2)),
                    StreamChunk.TextDelta("text", "late text"),
                    StreamChunk.Finish("stop"),
                )
                else -> error("refusals must end the turn")
            }
        }
        val snapshots = mutableListOf<UIMessage>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(deepSeekWithdrawSetting), chatModelId = model.id),
            model = model, messages = listOf(UIMessage.user("hi")), assistant = Assistant(chatModelId = model.id),
            tools = listOf(localTool), emitIncrementalUpdates = true,
        ).collect { if (it is GenerationChunk.Messages) snapshots += it.messages.last() }
        assertEquals(2, provider.calls.get())
        assertEquals(1, executed.get())
        val before = snapshots.first { it.parts.any { part -> part is UIMessagePart.Tool && part.toolCallId == "new" } }
        val final = snapshots.last()
        assertEquals(before.id, final.id)
        assertEquals("content_filter", final.finishReason)
        assertFalse(final.finishIncomplete)
        assertEquals(12, final.usage?.completionTokens)
        assertEquals(8, final.lastUsage?.completionTokens)
        assertEquals(2, final.usage?.safetyTokens)
        assertTrue(snapshots.dropWhile { it.finishReason != "content_filter" }.all { reply ->
            reply.parts.singleOrNull().let { it is UIMessagePart.Tool && it.toolCallId == "old" && it.isExecuted }
        })
    }

    @Test fun `DeepSeek input rejection never rotates keys or retries and other 400s stay errors`() = runBlocking {
        val provider = ScriptedProvider { _, _ -> throw HttpException("HTTP 400: Content Exists Risk", statusCode = 400) }
        var final: UIMessage? = null
        handler(provider).generateText(
            settings = Settings(providers = listOf(deepSeekSetting), chatModelId = model.id),
            model = model, messages = listOf(UIMessage.user("hi")), assistant = Assistant(chatModelId = model.id),
        ).collect { if (it is GenerationChunk.Messages) final = it.messages.last() }
        assertEquals(1, provider.calls.get())
        assertEquals(MessageRole.ASSISTANT, final?.role)
        assertTrue(final!!.parts.isEmpty())
        assertEquals("content_filter", final.finishReason)
        assertFalse(HttpException("bad request", statusCode = 400).isDeepSeekInputRejection())
        assertFalse(HttpException("Content Exists Risk", statusCode = 500).isDeepSeekInputRejection())
    }

    @Test fun `DeepSeek streaming continuation keeps streamed text by default and rolls back when withdrawal is enabled`() = runBlocking {
        val provider = object : Provider<ProviderSetting.OpenAI> {
            override suspend fun listModels(providerSetting: ProviderSetting.OpenAI) = listOf(model)
            override suspend fun generateText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>,
                params: TextGenerationParams) = TextGenerationResult(
                    message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("discard"))),
                    finishReason = "incomplete:content_filter",
                    usage = TokenUsage(completionTokens = 5),
                )
            override suspend fun streamText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>,
                params: TextGenerationParams): Flow<StreamChunk> = flow {
                emit(StreamChunk.TextStart("t"))
                emit(StreamChunk.TextDelta("t", "extra"))
                emit(StreamChunk.Usage(TokenUsage(completionTokens = 5)))
                emit(StreamChunk.Finish("refusal"))
                throw java.io.IOException("closed after refusal")
            }
        }
        val original = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("original")),
            usage = TokenUsage(completionTokens = 6))
        for (withdraw in listOf(false, true)) {
            val activeSetting = if (withdraw) deepSeekWithdrawSetting else deepSeekSetting
            for (stream in listOf(true, false)) {
                var final: UIMessage? = null
                handler(provider).generateText(
                    settings = Settings(providers = listOf(activeSetting), chatModelId = model.id),
                    model = model, messages = listOf(UIMessage.user("hi"), original),
                    assistant = Assistant(chatModelId = model.id, streamOutput = stream),
                ).collect { if (it is GenerationChunk.Messages) final = it.messages.last() }
                assertEquals(original.id, final?.id)
                if (stream && !withdraw) {
                    assertEquals(listOf("original", "extra"), final?.parts?.filterIsInstance<UIMessagePart.Text>()?.map { it.text })
                } else {
                    assertEquals(original.parts, final?.parts)
                }
                assertEquals(11, final?.usage?.completionTokens)
                assertEquals(if (stream) "refusal" else "incomplete:content_filter", final?.finishReason)
            }
        }
    }

    @Test fun `refusal cancellation preserves streamed text by default and stays withdrawn when enabled`() = runBlocking {
        for (withdraw in listOf(false, true)) {
            val prefixDisplayed = CompletableDeferred<UIMessage>()
            val refusedSignal = CompletableDeferred<UIMessage>()
            val interrupted = AtomicReference<List<UIMessage>?>()
            val provider = object : Provider<ProviderSetting.OpenAI> by ScriptedProvider({ _, _ -> emptyList() }) {
                override suspend fun streamText(
                    providerSetting: ProviderSetting.OpenAI,
                    messages: List<UIMessage>,
                    params: TextGenerationParams,
                ): Flow<StreamChunk> = flow {
                    emit(StreamChunk.TextStart("t"))
                    emit(StreamChunk.TextDelta("t", "discard"))
                    prefixDisplayed.await()
                    emit(StreamChunk.Finish("content_filter"))
                    awaitCancellation()
                }
            }
            val activeSetting = if (withdraw) deepSeekWithdrawSetting else deepSeekSetting
            val settings = Settings(providers = listOf(activeSetting), chatModelId = model.id)
            val user = UIMessage.user("hi")
            val job = launch {
                handler(provider).generateText(
                    settings = settings, model = model, messages = listOf(user),
                    assistant = Assistant(chatModelId = model.id),
                    onStreamInterrupted = { interrupted.set(it) },
                ).collect { chunk ->
                    if (chunk is GenerationChunk.Messages) {
                        val tail = chunk.messages.last()
                        if (tail.toText() == "discard") prefixDisplayed.complete(tail)
                        if (tail.finishReason == "content_filter") refusedSignal.complete(tail)
                    }
                }
            }
            val denied = withTimeout(5_000) { refusedSignal.await() }
            job.cancel()
            job.join()
            assertEquals(prefixDisplayed.await().id, denied.id)
            val saved = checkNotNull(interrupted.get()).last()
            assertEquals(denied.id, saved.id)
            assertEquals("content_filter", saved.finishReason)
            if (withdraw) {
                assertTrue(denied.parts.isEmpty())
                assertTrue(saved.parts.isEmpty())
                for (pure in listOf(false, true)) {
                    val followUp = ScriptedProvider { _, request ->
                        assertFalse(request.any { it.id == saved.id })
                        assertTrue(request.any { it.id == user.id })
                        textStep("ok")
                    }
                    handler(followUp).generateText(
                        settings = settings, model = model,
                        messages = listOf(user, saved, UIMessage.user("next")),
                        assistant = Assistant(chatModelId = model.id, pureRequest = pure),
                    ).collect {}
                    assertEquals(1, followUp.calls.get())
                }
            } else {
                assertEquals("discard", denied.toText())
                assertEquals("discard", saved.toText())
            }
        }
    }

    @Test fun `DeepSeek tool-only refusal cannot be replayed as a synthetic tool result`() = runBlocking {
        val provider = ScriptedProvider { _, _ ->
            toolCallStep(toolCall("denied", "local")).dropLast(1) + StreamChunk.Finish("content_filter")
        }
        val settings = Settings(providers = listOf(deepSeekSetting), chatModelId = model.id)
        val user = UIMessage.user("test")
        var final: UIMessage? = null
        handler(provider).generateText(
            settings = settings, model = model, messages = listOf(user),
            assistant = Assistant(chatModelId = model.id),
            tools = listOf(tool("local") { error("refused tools must never run") }),
        ).collect { if (it is GenerationChunk.Messages) final = it.messages.last() }
        val saved = checkNotNull(final)
        assertEquals("content_filter", saved.finishReason)
        assertTrue(saved.parts.isEmpty())
        val next = ScriptedProvider { _, request ->
            assertFalse(request.any { it.id == saved.id || it.getTools().isNotEmpty() })
            textStep("ok")
        }
        handler(next).generateText(
            settings = settings, model = model, messages = listOf(user, saved, UIMessage.user("next")),
            assistant = Assistant(chatModelId = model.id),
        ).collect {}
        assertEquals(1, next.calls.get())
    }

    @Test fun `DeepSeek zero-output streaming refusal still records an empty refusal when withdrawal is off`() = runBlocking {
        val provider = ScriptedProvider { _, _ -> listOf(StreamChunk.Finish("content_filter")) }
        var final: UIMessage? = null
        handler(provider).generateText(
            settings = Settings(providers = listOf(deepSeekSetting), chatModelId = model.id),
            model = model, messages = listOf(UIMessage.user("hi")), assistant = Assistant(chatModelId = model.id),
        ).collect { if (it is GenerationChunk.Messages) final = it.messages.last() }
        assertEquals(MessageRole.ASSISTANT, final?.role)
        assertTrue(final!!.parts.isEmpty())
        assertEquals("content_filter", final.finishReason)
    }

    @Test fun `other compatible endpoints preserve filtered text`() {
        val provider = ScriptedProvider { _, _ -> textStep("keep").dropLast(1) + StreamChunk.Finish("content_filter") }
        val final = runGeneration(provider, emptyList()).last().last()
        assertEquals("keep", final.toText())
        assertEquals("content_filter", final.finishReason)
    }

    private fun tool(
        name: String,
        needsApproval: Boolean = false,
        concurrentSafe: Boolean = false,
        resourceAccess: (suspend (kotlinx.serialization.json.JsonElement) -> ToolResourceAccess?)? = null,
        execute: suspend () -> List<UIMessagePart>,
    ) = Tool(
        name = name,
        description = "",
        parameters = { InputSchema.Obj(properties = JsonObject(emptyMap())) },
        needsApproval = { needsApproval },
        executionTimeoutMillis = null,
        concurrentSafe = concurrentSafe,
        resourceAccess = resourceAccess,
        execute = { execute() },
    )

    private fun toolCall(id: String, name: String, input: String = "{}") = UIMessagePart.Tool(
        toolCallId = id,
        toolName = name,
        input = input,
    )

    /** 一次「模型只下发工具调用」的响应（必须带 [StreamChunk.Finish]，否则会被判裸断流并自动续写）。 */
    private fun toolCallStep(vararg calls: UIMessagePart.Tool): List<StreamChunk> = buildList {
        calls.forEach { call ->
            add(StreamChunk.ToolCallStart(id = call.toolCallId, toolName = call.toolName))
            if (call.input.isNotEmpty()) {
                add(StreamChunk.ToolCallDelta(id = call.toolCallId, inputDelta = call.input))
            }
            add(StreamChunk.ToolCallEnd(id = call.toolCallId))
        }
        // 显式结束：旧 terminalChunk() 的等价物
        add(StreamChunk.Finish(finishReason = "tool_calls"))
    }

    private fun textStep(text: String): List<StreamChunk> = listOf(
        StreamChunk.TextStart("text"),
        StreamChunk.TextDelta("text", text),
        StreamChunk.TextEnd("text"),
        StreamChunk.Finish(finishReason = "stop"),
    )

    /** 跑完一整轮生成，返回每次 `GenerationChunk.Messages` 的快照（末项即内存态）。 */
    private fun runGeneration(
        provider: ScriptedProvider,
        tools: List<Tool>,
        messages: List<UIMessage> = listOf(UIMessage.user("hi")),
        assistant: Assistant = Assistant(chatModelId = model.id),
        memoryToolBinding: String? = null,
    ): List<List<UIMessage>> {
        val sent = mutableListOf<List<UIMessage>>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = messages,
                assistant = assistant,
                tools = tools,
                memoryToolBinding = memoryToolBinding,
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages) sent += chunk.messages
            }
        }
        assertTrue("生成过程应当至少回写过一次消息", sent.isNotEmpty())
        return sent
    }

    @Test
    fun `unregistered tool call degrades to a one-line error and the turn continues`() {
        // 2026-11-23：重生成轮不装配 phone_use，但旧候选历史里的调用被模型模仿重发——
        // 原行为 error("Tool not found") 会把整段堆栈塞进上下文；现在回填单行可读错误、轮次照常。
        val provider = ScriptedProvider { index, _ ->
            if (index == 0) toolCallStep(toolCall("ghost", "ghost_tool")) else textStep("recovered")
        }
        val registered = tool("registered") { listOf(UIMessagePart.Text("ok")) }
        val sent = runGeneration(provider, listOf(registered))
        assertEquals(2, provider.calls.get())
        val ghost = sent.flatten().flatMap { it.getTools() }
            .filter { it.toolCallId == "ghost" && it.isExecuted }
            .last()
        val output = ghost.output.filterIsInstance<UIMessagePart.Text>().single().text
        assertTrue(output.contains("ghost_tool") && output.contains("not available"))
        assertFalse("错误结果不应带堆栈", output.contains("\n\tat "))
    }

    @Test
    fun `streamed file memory calls keep their binding across approval and replay`() {
        val assistant = Assistant(
            chatModelId = model.id,
            enableMemory = true,
            memoryMode = app.androidrik.rikkahub.data.model.MemoryMode.FILES,
        )
        val writes = AtomicInteger(0)
        val memory = tool(FILE_MEMORY_TOOL, needsApproval = true) {
            writes.incrementAndGet()
            listOf(UIMessagePart.Text("saved"))
        }
        val first = ScriptedProvider { _, _ ->
            toolCallStep(toolCall("memory-1", FILE_MEMORY_TOOL, """{"action":"create"}"""))
        }
        val pending = runGeneration(first, listOf(memory), assistant = assistant).last()
        val call = pending.last().getTools().single()
        assertTrue(call.isPending)
        assertEquals(assistant.memoryContext(false), call.memoryContext)
        val approved = pending.dropLast(1) + pending.last().copy(
            parts = listOf(call.copy(approvalState = ToolApprovalState.Approved)),
        )
        val second = ScriptedProvider { _, request ->
            assertTrue(request.any { message -> message.getTools().any { it.toolCallId == call.toolCallId && it.isExecuted } })
            textStep("done")
        }
        val switched = assistant.copy(memoryMode = app.androidrik.rikkahub.data.model.MemoryMode.ENTRIES)
        runGeneration(second, listOf(memory), approved, switched.forMemoryResume(approved.last(), false))
        assertEquals(1, writes.get())
    }

    @Test
    fun `shared read keeps its grant when another tool reuses its id`() {
        val entry = app.androidrik.rikkahub.data.model.AssistantMemory("abc12345", "sample", sharedReadOnly = true)
        val path = app.androidrik.rikkahub.data.db.dao.SharedMemoryPath(5, "source", entry.id, 1, "member", "grant")
        val shared = SharedMemorySession(listOf(entry), listOf(path)) { listOf(path) }
        val assistant = Assistant(chatModelId = model.id, enableMemory = true,
            memoryMode = app.androidrik.rikkahub.data.model.MemoryMode.ENTRIES)
        val provider = ScriptedProvider { index, _ -> when (index) {
            0 -> toolCallStep(toolCall("call_0", ENTRY_MEMORY_TOOL, """{"action":"read","id":"abc12345"}"""))
            1 -> toolCallStep(toolCall("call_0", "other"))
            else -> textStep("done")
        } }
        val receipt = JsonInstant.parseToJsonElement("""{"shared_memory_result_ids":["abc12345"]}""") as JsonObject
        val tools = listOf(
            tool(ENTRY_MEMORY_TOOL) { listOf(UIMessagePart.Text("sample", receipt)) },
            tool("other") { listOf(UIMessagePart.Text("other result")) },
        )
        var history = emptyList<UIMessage>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model, messages = listOf(UIMessage.user("hi")), assistant = assistant,
                tools = tools, sharedMemory = shared,
            ).collect { if (it is GenerationChunk.Messages) history = it.messages }
        }
        assertTrue(shared.used)
        val calls = history.last().getTools()
        assertEquals(mapOf(entry.id to listOf(path.token())), calls.first().sharedMemoryAccess)
        assertTrue(calls.last().sharedMemoryAccess.isEmpty())
        // A later turn after access was revoked must still replay the unrelated tool.
        val later = ScriptedProvider { _, request ->
            assertEquals(listOf("other"), request.flatMap { it.getTools() }.map { it.toolName })
            textStep("ok")
        }
        runGeneration(later, tools, history + UIMessage.user("next"), assistant)
        assertEquals(1, later.calls.get())
    }

    @Test
    fun `entry organizer has a tool binding without injecting chat memory`() {
        val writes = AtomicInteger(0)
        val memory = tool(ENTRY_MEMORY_TOOL) {
            writes.incrementAndGet()
            listOf(UIMessagePart.Text("saved"))
        }
        val provider = ScriptedProvider { index, request ->
            if (index == 0) {
                toolCallStep(toolCall("tidy-1", ENTRY_MEMORY_TOOL))
            } else {
                val call = request.flatMap { it.getTools() }.single()
                assertEquals("entries:library", call.memoryContext)
                assertTrue(call.isExecuted)
                textStep("done")
            }
        }
        runGeneration(provider, listOf(memory), memoryToolBinding = "entries:library")
        assertEquals(1, writes.get())
    }

    // ---- Bug 4：空输出 ⇒ 之后每一步都被重新执行 ----

    @Test
    fun `a tool with empty output is executed once and counts as executed`() {
        val executions = AtomicInteger(0)
        val empty = tool("empty_tool") {
            executions.incrementAndGet()
            emptyList()
        }
        val provider = ScriptedProvider { callIndex, _ ->
            if (callIndex == 0) toolCallStep(toolCall("call-1", "empty_tool")) else textStep("done")
        }

        val sent = runGeneration(provider, listOf(empty))
        val toolPart = sent.last().last().getTools().single()

        // 只执行一次：修复前空输出使 isExecuted 仍为假，同一工具会被反复执行到
        // LoopGuard 拦下的第 3 次（并额外产生一条误导性的「工具循环」提示）
        assertEquals("工具只该执行一次", 1, executions.get())
        // 空输出补了占位 ⇒ isExecuted 为真 ⇒ 下一轮的 filter { !isExecuted } 不会再选出它
        assertTrue("空输出必须变成「已执行」（占位 part）", toolPart.isExecuted)
        assertEquals(
            listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)),
            toolPart.output,
        )
        // 只有两步：出工具调用 → 出文本。修复前会因重复执行而多调多次
        assertEquals(2, provider.calls.get())
    }

    // ---- Bug 1：同批「需审批 + 自动」时自动工具被跳过 ----

    @Test
    fun `auto tools in the same batch run even when a sibling needs approval`() {
        val autoExecutions = AtomicInteger(0)
        val dangerExecutions = AtomicInteger(0)
        val auto = tool("auto_tool") {
            autoExecutions.incrementAndGet()
            listOf(UIMessagePart.Text("auto-ok"))
        }
        val danger = tool("danger_tool", needsApproval = true) {
            dangerExecutions.incrementAndGet()
            listOf(UIMessagePart.Text("danger-ok"))
        }
        val provider = ScriptedProvider { _, _ ->
            toolCallStep(toolCall("call-auto", "auto_tool"), toolCall("call-danger", "danger_tool"))
        }

        val sent = runGeneration(provider, listOf(auto, danger))
        val tools = sent.last().last().getTools()

        // 自动的那个**本轮就执行**了
        assertEquals("自动工具必须在本轮执行", 1, autoExecutions.get())
        val autoPart = tools.single { it.toolCallId == "call-auto" }
        assertTrue(autoPart.isExecuted)
        assertEquals(listOf(UIMessagePart.Text("auto-ok")), autoPart.output)

        // 待审批的仍然挂起等待（未执行、状态 Pending）
        assertEquals("待审批的工具不该被执行", 0, dangerExecutions.get())
        val dangerPart = tools.single { it.toolCallId == "call-danger" }
        assertFalse(dangerPart.isExecuted)
        assertEquals(ToolApprovalState.Pending, dangerPart.approvalState)
        assertTrue("审批闸门要能认出它仍在等", dangerPart.isPending)
    }

    // ---- 快速模型自动审批（上游 4da52bd79 本仓适配）循环级集成 ----

    private fun autoApprovalReviewer(reply: String, callsCounter: AtomicInteger? = null) = ToolApprovalReviewer { _, _, _, _, _ ->
        callsCounter?.incrementAndGet()
        reply
    }

    @Test
    fun `interrupted auto approvals are not durable user consent even if still enabled`() = runBlocking {
        val executions = AtomicInteger()
        val provider = ScriptedProvider { _, _ -> error("pending confirmation") }
        val stale = toolCall("stale", "write").copy(approvalState = ToolApprovalState.AutoApproved("previous"))
        val snapshots = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting), chatModelId = model.id,
                fastModelId = model.id, enableToolAutoApproval = true,
            ),
            model = model,
            assistant = Assistant(chatModelId = model.id),
            messages = listOf(UIMessage.user("continue"), UIMessage(role = MessageRole.ASSISTANT, parts = listOf(stale))),
            tools = listOf(tool("write", needsApproval = true) {
                executions.incrementAndGet()
                listOf(UIMessagePart.Text("ran"))
            }),
            toolApprovalReviewer = autoApprovalReviewer("ALLOW"),
        ).collect { if (it is GenerationChunk.Messages) snapshots += it.messages }
        assertEquals(0, executions.get())
        assertTrue(snapshots.last().last().getTools().single().isPending)
    }

    @Test
    fun `auto approval allow executes guarded tool in same batch and continues turn`() = runBlocking {
        val executions = AtomicInteger(0)
        val reviewCalls = AtomicInteger(0)
        val guarded = tool("guarded_tool", needsApproval = true) {
            executions.incrementAndGet()
            listOf(UIMessagePart.Text("ran-ok"))
        }
        val provider = ScriptedProvider { step, _ ->
            if (step == 0) toolCallStep(toolCall("c-auto-1", "guarded_tool")) else textStep("all done")
        }
        val snapshots = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting),
                chatModelId = model.id,
                fastModelId = model.id,
                enableToolAutoApproval = true,
            ),
            model = model,
            assistant = Assistant(chatModelId = model.id),
            messages = listOf(UIMessage.user("run it")),
            tools = listOf(guarded),
            toolApprovalReviewer = autoApprovalReviewer("Safe operation\nALLOW", reviewCalls),
        ).collect { chunk -> if (chunk is GenerationChunk.Messages) snapshots += chunk.messages }

        assertEquals(1, executions.get())
        assertEquals(1, reviewCalls.get())
        assertEquals(2, provider.calls.get())
        val finalTool = snapshots.last().last().getTools().single()
        assertTrue(finalTool.isExecuted)
        assertTrue(finalTool.approvalState is ToolApprovalState.AutoApproved)
        assertEquals("ran-ok", finalTool.output.filterIsInstance<UIMessagePart.Text>().single().text)
    }

    @Test
    fun `auto approval ask keeps guarded tool pending and stops for user`() = runBlocking {
        val executions = AtomicInteger(0)
        val guarded = tool("guarded_tool", needsApproval = true) {
            executions.incrementAndGet()
            listOf(UIMessagePart.Text("ran-ok"))
        }
        val provider = ScriptedProvider { _, _ -> toolCallStep(toolCall("c-ask-1", "guarded_tool")) }
        val snapshots = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting),
                chatModelId = model.id,
                fastModelId = model.id,
                enableToolAutoApproval = true,
            ),
            model = model,
            assistant = Assistant(chatModelId = model.id),
            messages = listOf(UIMessage.user("run it")),
            tools = listOf(guarded),
            toolApprovalReviewer = autoApprovalReviewer("Touches sensitive config\nASK"),
        ).collect { chunk -> if (chunk is GenerationChunk.Messages) snapshots += chunk.messages }

        assertEquals(0, executions.get())
        assertEquals(1, provider.calls.get())
        val finalTool = snapshots.last().last().getTools().single()
        assertTrue(finalTool.isPending)
        assertEquals(ToolApprovalState.Pending, finalTool.approvalState)
        val note = (finalTool.metadata?.get(AUTO_APPROVAL_REASON_METADATA_KEY) as kotlinx.serialization.json.JsonPrimitive).content
        assertEquals("Touches sensitive config", note)
    }

    @Test
    fun `auto approval switch off never invokes reviewer and keeps tool pending`() = runBlocking {
        val executions = AtomicInteger(0)
        val reviewCalls = AtomicInteger(0)
        val guarded = tool("guarded_tool", needsApproval = true) {
            executions.incrementAndGet()
            listOf(UIMessagePart.Text("ran-ok"))
        }
        val provider = ScriptedProvider { _, _ -> toolCallStep(toolCall("c-off-1", "guarded_tool")) }
        val snapshots = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting),
                chatModelId = model.id,
                fastModelId = model.id,
                enableToolAutoApproval = false,
            ),
            model = model,
            assistant = Assistant(chatModelId = model.id),
            messages = listOf(UIMessage.user("run it")),
            tools = listOf(guarded),
            toolApprovalReviewer = autoApprovalReviewer("Safe\nALLOW", reviewCalls),
        ).collect { chunk -> if (chunk is GenerationChunk.Messages) snapshots += chunk.messages }

        assertEquals(0, reviewCalls.get())
        assertEquals(0, executions.get())
        assertEquals(ToolApprovalState.Pending, snapshots.last().last().getTools().single().approvalState)
    }

    @Test
    fun `resume with switch off reverts stale auto approved tools before executing batch`() = runBlocking {
        val approvedExecutions = AtomicInteger(0)
        val staleExecutions = AtomicInteger(0)
        val reviewCalls = AtomicInteger(0)
        val tApproved = tool("t_approved", needsApproval = true) {
            approvedExecutions.incrementAndGet()
            listOf(UIMessagePart.Text("approved-ok"))
        }
        val tStale = tool("t_stale", needsApproval = true) {
            staleExecutions.incrementAndGet()
            listOf(UIMessagePart.Text("stale-ok"))
        }
        val provider = ScriptedProvider { _, _ -> error("resuming with approved tool must not call model") }
        // 会话恢复：上一轮 t_approved 已被用户批准，t_stale 曾被自动审批放行但尚未执行就中断
        val initial = listOf(
            UIMessage.user("continue"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    toolCall("c-app", "t_approved").copy(approvalState = ToolApprovalState.Approved),
                    toolCall("c-stale", "t_stale").copy(approvalState = ToolApprovalState.AutoApproved("old grant")),
                ),
            ),
        )
        val snapshots = mutableListOf<List<UIMessage>>()
        handler(provider).generateText(
            settings = Settings(
                providers = listOf(providerSetting),
                chatModelId = model.id,
                fastModelId = model.id,
                enableToolAutoApproval = false,
            ),
            model = model,
            assistant = Assistant(chatModelId = model.id),
            messages = initial,
            tools = listOf(tApproved, tStale),
            toolApprovalReviewer = autoApprovalReviewer("Safe\nALLOW", reviewCalls),
        ).collect { chunk -> if (chunk is GenerationChunk.Messages) snapshots += chunk.messages }

        assertEquals(1, approvedExecutions.get())
        assertEquals("开关关闭后，遗留的 AutoApproved 不得绕过撤回直接执行", 0, staleExecutions.get())
        assertEquals(0, reviewCalls.get())
        assertEquals(0, provider.calls.get())
        val finalTools = snapshots.last().last().getTools().associateBy { it.toolCallId }
        assertTrue(finalTools.getValue("c-app").isExecuted)
        val stale = finalTools.getValue("c-stale")
        assertTrue(stale.isPending)
        assertEquals(ToolApprovalState.Pending, stale.approvalState)
    }


    // ---- Bug 2：停止生成时已执行完的工具结果丢失 ----

    @Test
    fun `results of finished tools survive cancellation`() {
        val firstExecuted = AtomicInteger(0)
        val first = tool("first_tool") {
            firstExecuted.incrementAndGet()
            listOf(UIMessagePart.Text("first-ok"))
        }
        // 第二个工具挂住，模拟「用户在这时点了停止」
        val hang = tool("hang_tool") {
            delay(60_000)
            listOf(UIMessagePart.Text("never"))
        }
        val provider = ScriptedProvider { _, _ ->
            toolCallStep(toolCall("call-first", "first_tool"), toolCall("call-hang", "hang_tool"))
        }
        val sent = mutableListOf<List<UIMessage>>()

        runBlocking {
            val job = launch {
                handler(provider).generateText(
                    settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                    model = model,
                    messages = listOf(UIMessage.user("hi")),
                    assistant = Assistant(chatModelId = model.id),
                    tools = listOf(first, hang),
                ).collect { chunk ->
                    if (chunk is GenerationChunk.Messages) {
                        synchronized(sent) { sent += chunk.messages }
                    }
                }
            }
            try {
                // 等第一个工具的结果出现（修复后会在第二个工具开始前就 emit）
                withTimeout(10_000) {
                    while (synchronized(sent) { sent.isEmpty() } ||
                        sent.last().last().getTools().none { it.toolCallId == "call-first" && it.isExecuted }
                    ) {
                        delay(10)
                    }
                }
            } finally {
                job.cancel()
                job.join()
            }
        }

        assertEquals(1, firstExecuted.get())
        // 取消时已完成的结果必须还在（停止生成只读内存态，见 ChatService.persistStoppedGeneration）
        val snapshot = synchronized(sent) { sent.last() }
        val tools = snapshot.last().getTools()
        val firstPart = tools.single { it.toolCallId == "call-first" }
        assertTrue("已完成工具的结果必须已回填", firstPart.isExecuted)
        assertEquals(listOf(UIMessagePart.Text("first-ok")), firstPart.output)
        // 挂住的那个自然没有结果（本轮被取消）
        assertFalse(tools.single { it.toolCallId == "call-hang" }.isExecuted)
    }

    // ---- 核查项 ①：工具**已算完**、还没回填就被取消 ----

    /**
     * 「工具返回结果」与「结果并进消息」之间被取消时，结果不能丢。
     *
     * 现场（本仓 2026-10-18 核查）：每个工具执行完立刻 `applyToolOutput` + `emit`，但**取消请求
     * 可以在两次挂起点之间的任意时刻从别的线程到达**（用户点停止）。那一下如果落在
     * 「execute 已返回、emit 还没发出去」的窗口里，`emit` 会抛取消 ⇒ 这一份结果从来没进过
     * 会话内存态 ⇒ 停止生成落库的是缺了最后一个工具结果的旧内容。
     *
     * 为什么不能只把 emit 包进 `NonCancellable`（本仓实测，两种写法都不行）：
     * 1. `flow {}` 的 SafeCollector 按 Job 校验发射上下文 ⇒ 换 `NonCancellable` 直接抛
     *    `Flow invariant is violated`（coroutines 1.11）；
     * 2. 改 `channelFlow` 让发射合法也只是把值放进缓冲：collect 端已被取消 ⇒ 缓冲值不会被取走
     *    （实测「取消 100ms 后再 send」的结果永远收不到）。
     * 因此回填点在 emit **之前**同步写一份快照（`onMessagesCommitted`），停止路径据此补进内存态。
     *
     * 本用例用「工具在 NonCancellable 里等取消信号、拿到信号后才返回结果」精确复现该窗口：
     * 协程恢复到「返回结果 → 回填」时**已经在取消状态**。
     */
    @Test
    fun `a tool result computed right before cancellation still lands in the messages`() {
        val resultComputed = CompletableDeferred<Unit>()
        val cancellationArrived = CompletableDeferred<Unit>()
        val slow = tool("slow_tool") {
            // 结果早就有了：等「取消已经发生」再返回，确保回填发生在取消之后
            withContext(NonCancellable) {
                resultComputed.complete(Unit)
                cancellationArrived.await()
            }
            listOf(UIMessagePart.Text("computed"))
        }
        val provider = ScriptedProvider { _, _ -> toolCallStep(toolCall("call-slow", "slow_tool")) }
        val committed = AtomicReference<List<UIMessage>?>()
        val emitted = mutableListOf<List<UIMessage>>()

        runBlocking {
            val job = launch {
                handler(provider).generateText(
                    settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                    model = model,
                    messages = listOf(UIMessage.user("hi")),
                    assistant = Assistant(chatModelId = model.id),
                    tools = listOf(slow),
                    // ChatService 就是这么接的：把「已回填」的快照记到会话上
                    onMessagesCommitted = { committed.set(it) },
                ).collect { chunk ->
                    if (chunk is GenerationChunk.Messages) emitted += chunk.messages
                }
            }
            withTimeout(10_000) { resultComputed.await() }
            job.cancel()
            // 让取消先落到生成协程/collector 上——这正是「回填晚了一步」的现场
            delay(100)
            cancellationArrived.complete(Unit)
            job.join()
        }

        val landed = committed.get()
        assertTrue(
            "工具已算完的结果必须落进消息（取消刚好落在回填前）——null 表示" +
                "这条路径只依赖 emit，而 emit 在取消后必然送不到",
            landed != null,
        )
        val toolPart = landed!!.last().getTools().single { it.toolCallId == "call-slow" }
        assertTrue("结果必须已回填（isExecuted）", toolPart.isExecuted)
        assertEquals(listOf(UIMessagePart.Text("computed")), toolPart.output)
        // 报文层面这次回填确实没送出去（collector 已取消）⇒ 上面这条断言不是靠 emit 蒙过的
        val deliveredByEmit = emitted.any { snapshot ->
            snapshot.last().getTools().any { it.toolCallId == "call-slow" && it.isExecuted }
        }
        assertFalse(
            "前置：取消后的 emit 不该送达（否则本用例证明不了落点的作用）",
            deliveredByEmit,
        )
    }

    @Test
    fun `stopping at the second approval cannot restore the previous call over it`() {
        val provider = ScriptedProvider { index, _ ->
            toolCallStep(toolCall("call_0", if (index == 0) "first" else "second"))
        }
        val tools = listOf(
            tool("first") { listOf(UIMessagePart.Text("A")) },
            tool("second", needsApproval = true) { error("waiting for approval") },
        )
        var live = emptyList<UIMessage>()
        var committed = emptyList<UIMessage>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model, messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id), tools = tools,
                onMessagesCommitted = { committed = it },
            ).collect { if (it is GenerationChunk.Messages) live = it.messages }
        }
        assertTrue(live.last().getTools().last().isPending)
        val conversation = Conversation(assistantId = Uuid.random(), messageNodes = live.map { it.toMessageNode() })
        assertTrue(conversation === conversation.withRestoredToolOutputs(committed))
    }

    @Test
    fun `stop recovery separates identical calls by message and ordinal despite newer text`() {
        val call = toolCall("call_0", "read")
        val previous = call.copy(output = listOf(UIMessagePart.Text("old")))
        val result = call.copy(output = listOf(UIMessagePart.Text("new")))
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(previous, call))
        val live = message.copy(parts = listOf(previous, UIMessagePart.Text("new text"), call))
        val conversation = Conversation(assistantId = Uuid.random(), messageNodes = listOf(live.toMessageNode()))
        val differentMessage = message.copy(id = Uuid.random(), parts = listOf(previous, result))
        assertTrue(conversation === conversation.withRestoredToolOutputs(listOf(differentMessage)))
        assertTrue(conversation === conversation.withRestoredToolOutputs(listOf(message.copy(parts = listOf(previous)))))
        val restored = conversation.withRestoredToolOutputs(listOf(message.copy(parts = listOf(previous, result))))
        assertEquals(listOf(previous, UIMessagePart.Text("new text"), result), restored.currentMessages.single().parts)
    }

    /** 停止路径把落点补进内存态的那一步（`ChatService.withRestoredToolOutputs`）。 */
    @Test
    fun `stop path restores a commit that never reached the collector`() {
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = emptyList(),
        ).copy(
            messageNodes = listOf(
                UIMessage.user("hi").toMessageNode(),
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("半截正文"), toolCall("call-slow", "slow_tool")),
                ).toMessageNode(),
            ),
        )
        val baseline = conversation.currentMessages
        // 回填后的快照（落点里存的就是它）
        val committed = applyToolOutput(
            baseline,
            toolCall("call-slow", "slow_tool").copy(
                output = listOf(UIMessagePart.Text("computed")),
            ),
        )

        val restored = conversation.withRestoredToolOutputs(committed)

        val restoredTools = restored.currentMessages.last().getTools().single()
        assertTrue(
            "停止路径必须把落点的结果补进内存态（否则落库的是旧内容）",
            restoredTools.isExecuted,
        )
        assertEquals(listOf(UIMessagePart.Text("computed")), restoredTools.output)
        // 只补工具结果：正文一个字都不能被快照改动
        assertEquals(
            listOf(UIMessagePart.Text("半截正文")),
            restored.currentMessages.last().parts.filterIsInstance<UIMessagePart.Text>(),
        )
    }

    /**
     * 停止路径的补回必须**只增不改**：内存里比快照更新的正文不能被旧快照盖回去。
     *
     * 现场：回填发生在第 N 步，之后模型又流式吐了正文（内存更新），此时用户点停止。
     * 若停止路径整份替换成快照，那几段后来的正文就丢了——那是另一种丢内容。
     */
    @Test
    fun `stop path never rolls back newer streamed text`() {
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = emptyList(),
        ).copy(
            messageNodes = listOf(
                UIMessage.user("hi").toMessageNode(),
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("第 N 步正文"), toolCall("call-slow", "slow_tool")),
                ).toMessageNode(),
            ),
        )
        val committed = applyToolOutput(
            conversation.currentMessages,
            toolCall("call-slow", "slow_tool").copy(output = listOf(UIMessagePart.Text("computed"))),
        )
        // 快照之后又收到的流式正文（内存态比快照新）
        val live = conversation.copy(
            messageNodes = conversation.messageNodes.map { node ->
                node.copy(messages = node.messages.map { message ->
                    message.copy(parts = message.parts + UIMessagePart.Text("之后的正文"))
                })
            },
        )

        val restored = live.withRestoredToolOutputs(committed)

        val texts = restored.currentMessages.last().parts.filterIsInstance<UIMessagePart.Text>().map { it.text }
        assertEquals("较新的正文必须保留", listOf("第 N 步正文", "之后的正文"), texts)
        assertTrue(
            "同时把没送达的工具结果补上",
            restored.currentMessages.last().getTools().single().isExecuted,
        )
    }

    // ---- Bug 1 的另一半：续跑时也不能漏掉同批的 Auto ----

    @Test
    fun `resuming after approval also runs auto siblings left behind`() {
        val approvedRuns = AtomicInteger(0)
        val autoRuns = AtomicInteger(0)
        val approved = tool("approved_tool") {
            approvedRuns.incrementAndGet()
            listOf(UIMessagePart.Text("approved-ok"))
        }
        val auto = tool("auto_tool") {
            autoRuns.incrementAndGet()
            listOf(UIMessagePart.Text("auto-ok"))
        }
        val seenByProvider = mutableListOf<List<UIMessage>>()
        val provider = ScriptedProvider { _, messages ->
            seenByProvider += messages
            textStep("done")
        }
        // 旧数据形态：审批已通过，同批的 Auto 调用被留在「未执行」（历史 bug 的现场）
        val history = listOf(
            UIMessage.user("hi"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    toolCall("call-approved", "approved_tool")
                        .copy(approvalState = ToolApprovalState.Approved),
                    toolCall("call-auto", "auto_tool"),
                ),
            ),
        )

        runGeneration(provider, listOf(approved, auto), messages = history)

        assertEquals(1, approvedRuns.get())
        assertEquals("续跑必须把落下的自动调用一并补上", 1, autoRuns.get())
        val sentTools = seenByProvider.first().last().getTools()
        assertTrue("请求里不能出现没有结果的工具调用", sentTools.all { it.isExecuted })
        // 更关键：请求里的结果必须是**真结果**。漏执行时发送前的 ToolResultBalancingTransformer
        // 会补一条「结果拿不到了 / 别自动重跑」的合成结果（见 SYNTHESIZED_TOOL_RESULT_TEXT）
        // 兜底 —— 兜底在异常路径上是对的，但「同批 Auto 被漏掉」绝不能靠它兜。
        val autoInRequest = sentTools.single { it.toolCallId == "call-auto" }
        assertEquals(listOf(UIMessagePart.Text("auto-ok")), autoInRequest.output)
        assertEquals("续跑不该先空转一次生成", 1, provider.calls.get())
    }

    // ---- 审批判定的纯逻辑（`markPendingApprovals` / `toolsToExecute`）----

    @Test
    fun `approval phase only promotes brand-new unapproved calls`() {
        val approved = toolCall("a", "t_a").copy(approvalState = ToolApprovalState.Approved)
        val pending = toolCall("b", "t_b").copy(approvalState = ToolApprovalState.Pending)
        val auto = toolCall("c", "t_c")
        val executed = toolCall("d", "t_d").copy(output = listOf(UIMessagePart.Text("x")))

        val marked = markPendingApprovals(
            tools = listOf(approved, pending, auto, executed),
            requiresApproval = { it.toolName == "t_c" },
        )

        // 已批准的不能被「退回去重新等审批」——那会让用户在同一个工具上被问第二遍
        assertEquals(ToolApprovalState.Approved, marked[0].approvalState)
        assertEquals(ToolApprovalState.Pending, marked[1].approvalState)
        assertEquals("新出现且需要审批的才置 Pending", ToolApprovalState.Pending, marked[2].approvalState)
        assertTrue(marked[3].isExecuted)
        // 执行集合 = 所有尚未执行的（含 Auto；Pending 也在这里，由执行处的 when 分支跳过）
        assertEquals(
            listOf("a", "b", "c"),
            toolsToExecute(marked).map { it.toolCallId },
        )
    }

    @Test
    fun `headless runs deny instead of waiting for approval`() {
        val marked = markPendingApprovals(
            tools = listOf(toolCall("a", "t_a")),
            requiresApproval = { true },
            autoDeny = true,
        )

        // 无人可批 ⇒ 策略拒绝（走既有 Denied 通路把原因回给模型），不能挂在 Pending 上永远卡死
        assertTrue(marked.single().approvalState is ToolApprovalState.Denied)
        assertFalse(marked.single().isPending)
        assertEquals(1, toolsToExecute(marked).size)
    }

    @Test
    fun `high-frequency text deltas batch before emission without losing characters`() = runBlocking {
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                emit(StreamChunk.TextStart("t1"))
                repeat(60) { idx ->
                    emit(StreamChunk.TextDelta("t1", "w$idx "))
                }
                emit(StreamChunk.TextEnd("t1"))
                emit(StreamChunk.Finish(finishReason = "stop"))
            }
        }
        val chunks = mutableListOf<GenerationChunk.Messages>()
        handler(provider).generateText(
            settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect { if (it is GenerationChunk.Messages) chunks += it }

        val expected = (0 until 60).joinToString("") { "w$it " }
        assertEquals(expected, chunks.last().messages.last().toText())
        assertTrue("60 个同步 delta 应合批发射，实际发射次数=${chunks.size}", chunks.size < 20)
        assertTrue(chunks.any { it.coalescible })
        assertFalse(chunks.last().coalescible)
    }

    @Test
    fun `stream failure after buffered deltas preserves complete partial draft`() = runBlocking {
        val expectedText = "A".repeat(80)
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                emit(StreamChunk.TextStart("t1"))
                expectedText.chunked(4).forEach { part ->
                    emit(StreamChunk.TextDelta("t1", part))
                }
                throw IllegalStateException("upstream cut")
            }
        }
        try {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id),
                tools = emptyList(),
            ).collect {}
            fail("expected GenerationPartialFailureException")
        } catch (partial: GenerationPartialFailureException) {
            assertEquals(expectedText, partial.partialMessages.last().toText())
        }
    }

    @Test
    fun `trailing timer flushes buffered delta when provider pauses mid-stream`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                emit(StreamChunk.TextStart("t1"))
                emit(StreamChunk.TextDelta("t1", "first "))
                emit(StreamChunk.TextDelta("t1", "second"))
                gate.await()
                emit(StreamChunk.TextEnd("t1"))
                emit(StreamChunk.Finish(finishReason = "stop"))
            }
        }
        val flushedSecond = CompletableDeferred<Unit>()
        val collectedTexts = mutableListOf<String>()
        val job = launch {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id),
                tools = emptyList(),
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages) {
                    val text = chunk.messages.last().toText()
                    collectedTexts += text
                    if (text == "first second") flushedSecond.complete(Unit)
                }
            }
        }
        withTimeout(3_000) {
            flushedSecond.await()
        }
        gate.complete(Unit)
        job.join()
        assertTrue(collectedTexts.contains("first second"))
    }

    @Test
    fun `first-chunk idle timeout triggers retry and succeeds on next attempt`() = runBlocking {
        val attempts = AtomicInteger(0)
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                if (attempts.getAndIncrement() == 0) {
                    awaitCancellation()
                }
                emit(StreamChunk.TextStart("t1"))
                emit(StreamChunk.TextDelta("t1", "recovered"))
                emit(StreamChunk.TextEnd("t1"))
                emit(StreamChunk.Finish(finishReason = "stop"))
            }
        }
        val retrySettings = Settings(
            providers = listOf(providerSetting),
            chatModelId = model.id,
            retrySetting = RetrySetting(enabled = true, delaysSeconds = listOf(0)),
        )
        val chunks = mutableListOf<GenerationChunk.Messages>()
        handler(provider, firstChunkIdleTimeoutMs = 80L, midStreamIdleTimeoutMs = 500L).generateText(
            settings = retrySettings,
            model = model,
            messages = listOf(UIMessage.user("hi")),
            assistant = Assistant(chatModelId = model.id),
            tools = emptyList(),
        ).collect { if (it is GenerationChunk.Messages) chunks += it }

        assertEquals(2, attempts.get())
        assertEquals("recovered", chunks.last().messages.last().toText())
    }

    @Test
    fun `mid-stream idle timeout preserves partial draft and emits incremental deltas when enabled`() = runBlocking {
        val partialText = "B".repeat(65)
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                emit(StreamChunk.TextStart("t1"))
                emit(StreamChunk.TextDelta("t1", partialText))
                awaitCancellation()
            }
        }
        val emitted = mutableListOf<GenerationChunk.Messages>()
        try {
            handler(provider, firstChunkIdleTimeoutMs = 500L, midStreamIdleTimeoutMs = 100L).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id),
                tools = emptyList(),
                emitIncrementalUpdates = true,
            ).collect { if (it is GenerationChunk.Messages) emitted += it }
            fail("expected GenerationPartialFailureException")
        } catch (partial: GenerationPartialFailureException) {
            assertTrue(partial.cause is StreamIdleTimeoutException)
            assertEquals(partialText, partial.partialMessages.last().toText())
            assertTrue(emitted.any { it.isDelta && it.messages.size == 1 })
        }
    }

    @Test
    fun `cancellation preserves stream tail outside the cancelled flow`() = runBlocking {
        val prefix = "A".repeat(16_000)
        val tailSent = CompletableDeferred<Unit>()
        val prefixDisplayed = CompletableDeferred<Unit>()
        val interrupted = AtomicReference<List<UIMessage>?>()
        val provider = object : Provider<ProviderSetting.OpenAI> {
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
                emit(StreamChunk.TextStart("t"))
                emit(StreamChunk.TextDelta("t", prefix))
                prefixDisplayed.await()
                emit(StreamChunk.TextDelta("t", " last characters"))
                tailSent.complete(Unit)
                awaitCancellation()
            }
        }
        val job = launch {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id),
                onStreamInterrupted = { interrupted.set(it) },
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages && chunk.messages.last().toText() == prefix) {
                    prefixDisplayed.complete(Unit)
                }
            }
        }
        withTimeout(5_000) { tailSent.await() }
        // Stop immediately: the tail may still be queued or accepted but not flushed.
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(prefix + " last characters", interrupted.get()?.last()?.toText())
    }

    private companion object {
        // ---- 证伪记录（把任一修复改回原样后跑本类，逐条实测）----
        // Bug 4 回滚：`a tool with empty output ...` 红 —— 空输出使 isExecuted 仍为假，
        //   同一工具被执行 3 次（LoopGuard 的阈值）并多出一次请求。
        // Bug 1 回滚：`auto tools in the same batch ...` 红 —— autoExecutions == 0；
        //   `resuming after approval ...` 红 —— 请求里带着没有结果的 tool call / 多一次生成。
        // Bug 2 回滚：`results of finished tools survive cancellation` 红 —— 等不到 call-first 的回填。
    }
}
