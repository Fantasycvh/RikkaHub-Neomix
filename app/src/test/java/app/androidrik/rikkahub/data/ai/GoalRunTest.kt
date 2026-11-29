package app.androidrik.rikkahub.data.ai

import android.content.ContextWrapper
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.ai.tools.local.buildGoalCompleteTool
import app.androidrik.rikkahub.data.ai.tools.local.buildGoalSetTool
import app.androidrik.rikkahub.utils.JsonInstant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * goal 连跑（design-minechat-round2-adoption.md 批次 1）的同源回归：
 *
 * 1. [GoalRunController] 状态机：推进 / 达上限挂起 / goal_complete 与 clear 归零 / maxRounds 钳制。
 * 2. 全链路（真跑 generateText）：goal_set → 自然出口注入续跑 → 达上限发 Notice 停；
 *    goal_complete 后自然收束不续跑；LoopGuard 优雅停止走**更早的出口**、不触发续跑。
 *
 * provider 侧用脚本化假实现（同 `GenerationToolLoopTest` 的定式）。
 */
class GoalRunTest {

    // ---- 控制器状态机（纯单测）----

    @Test
    fun `controller advances rounds then suspends at limit`() {
        val controller = GoalRunController()
        controller.start("ship it", maxRounds = 2)
        assertEquals(0, controller.state.value?.round)
        assertTrue(controller.onTurnEnd() is GoalRunController.Verdict.Continue)
        val second = controller.onTurnEnd() as GoalRunController.Verdict.Continue
        assertEquals(2, second.round)
        // 第 3 个自然轮：round(2) == maxRounds(2) ⇒ 挂起并清运行态
        val third = controller.onTurnEnd()
        assertTrue(third is GoalRunController.Verdict.LimitReached)
        assertEquals(2, (third as GoalRunController.Verdict.LimitReached).rounds)
        assertNull(controller.state.value)
        // 挂起后再问恒 Idle（除非重设目标）
        assertTrue(controller.onTurnEnd() is GoalRunController.Verdict.Idle)
    }

    @Test
    fun `complete and clear return to idle`() {
        val controller = GoalRunController()
        controller.start("g", maxRounds = null)
        assertEquals(GoalRunController.DEFAULT_MAX_ROUNDS, controller.state.value?.maxRounds)
        controller.complete()
        assertTrue(controller.onTurnEnd() is GoalRunController.Verdict.Idle)
        controller.start("g", maxRounds = null)
        controller.clear()
        assertTrue(controller.onTurnEnd() is GoalRunController.Verdict.Idle)
        assertFalse(controller.isRunning)
    }

    @Test
    fun `maxRounds is clamped`() {
        val controller = GoalRunController()
        controller.start("g", maxRounds = 10_000)
        assertEquals(GoalRunController.MAX_ROUNDS, controller.state.value?.maxRounds)
        controller.start("g", maxRounds = 0)
        assertEquals(GoalRunController.MIN_ROUNDS, controller.state.value?.maxRounds)
    }

    // ---- 全链路夹具（照 GenerationToolLoopTest 定式）----

    private class ScriptedProvider(
        private val script: (callIndex: Int, messages: List<UIMessage>) -> List<StreamChunk>,
    ) : Provider<ProviderSetting.OpenAI> {
        val calls = AtomicInteger(0)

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
            script(calls.getAndIncrement(), messages).forEach { emit(it) }
        }
    }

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

    private fun handler(provider: Provider<ProviderSetting.OpenAI>): GenerationHandler {
        val context = ContextWrapper(null)
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("no account provider in tests") })
        manager.registerProvider("openai", provider)
        return GenerationHandler(
            context = context,
            providerManager = manager,
            json = JsonInstant,
            usageRecorder = noopUsageRecorder(),
        )
    }

    private fun toolCall(id: String, name: String, input: String = "{}") = UIMessagePart.Tool(
        toolCallId = id,
        toolName = name,
        input = input,
    )

    private fun toolCallStep(vararg calls: UIMessagePart.Tool): List<StreamChunk> = buildList {
        calls.forEach { call ->
            add(StreamChunk.ToolCallStart(id = call.toolCallId, toolName = call.toolName))
            if (call.input.isNotEmpty()) add(StreamChunk.ToolCallDelta(id = call.toolCallId, inputDelta = call.input))
            add(StreamChunk.ToolCallEnd(id = call.toolCallId))
        }
        add(StreamChunk.Finish(finishReason = "tool_calls"))
    }

    private fun textStep(text: String): List<StreamChunk> = listOf(
        StreamChunk.TextStart("text"),
        StreamChunk.TextDelta("text", text),
        StreamChunk.TextEnd("text"),
        StreamChunk.Finish(finishReason = "stop"),
    )

    private data class RunResult(
        val messages: List<List<UIMessage>>,
        val notices: List<GenerationNotice>,
    )

    private fun runGeneration(
        provider: ScriptedProvider,
        tools: List<Tool>,
        goalRun: GoalRunController,
    ): RunResult {
        val messages = mutableListOf<List<UIMessage>>()
        val notices = mutableListOf<GenerationNotice>()
        runBlocking {
            withTimeout(20_000) {
                handler(provider).generateText(
                    settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                    model = model,
                    messages = listOf(UIMessage.user("please work on the goal")),
                    assistant = Assistant(chatModelId = model.id),
                    tools = tools,
                    goalRun = goalRun,
                ).collect { chunk ->
                    when (chunk) {
                        is GenerationChunk.Messages -> messages += chunk.messages
                        is GenerationChunk.Notice -> notices += chunk.notice
                    }
                }
            }
        }
        return RunResult(messages, notices)
    }

    private fun goalTools(
        controller: GoalRunController,
        persistLog: MutableList<String?>,
    ): List<Tool> = listOf(
        buildGoalSetTool(controller) { persistLog.add(it) },
        buildGoalCompleteTool(controller) { persistLog.add(it) },
    )

    // ---- 全链路 ----

    @Test
    fun `goal_set triggers continuations until the round limit`() {
        val controller = GoalRunController()
        val persistLog = mutableListOf<String?>()
        val provider = ScriptedProvider { index, messages ->
            when (index) {
                0 -> toolCallStep(toolCall("g1", "goal_set", """{"goal":"ship it","max_rounds":2}"""))
                // 三个自然轮：轮末依次注入 第 1/2、第 2/2 轮；第三轮末达上限挂起
                1, 2, 3 -> textStep("round report #$index")
                else -> error("达上限后不应再发起请求，实际第 $index 次调用")
            }.also {
                // 每次请求的输入里应能看到已注入的续跑消息
                if (index >= 2) {
                    assertTrue(
                        "第 $index 次请求应包含续跑消息",
                        messages.last().role == app.androidrik.ai.core.MessageRole.USER &&
                            messages.last().parts.filterIsInstance<UIMessagePart.Text>()
                                .any { "继续当前目标" in it.text },
                    )
                }
            }
        }
        val result = runGeneration(provider, goalTools(controller, persistLog), controller)

        assertEquals(4, provider.calls.get())
        val limit = result.notices.filterIsInstance<GenerationNotice.GoalRoundLimitReached>().single()
        assertEquals(2, limit.rounds)
        assertEquals(2, limit.maxRounds)
        assertEquals("ship it", limit.goal)
        assertNull("挂起后运行态应清空", controller.state.value)
        // 注入的续跑消息已随消息历史可见（合成用户消息，照 scheduled 注入先例）
        val allText = result.messages.flatten()
            .filter { it.role == app.androidrik.ai.core.MessageRole.USER }
            .flatMap { it.parts }.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        assertTrue(allText.contains("第 1/2 轮"))
        assertTrue(allText.contains("第 2/2 轮"))
        // goal_set 的持久化只发生一次（目标文本），goal_complete 未被调用 ⇒ 没有清空写入
        assertEquals(listOf<String?>("ship it"), persistLog)
    }

    @Test
    fun `goal_complete ends the run without further continuation`() {
        val controller = GoalRunController()
        val persistLog = mutableListOf<String?>()
        val provider = ScriptedProvider { index, _ ->
            when (index) {
                0 -> toolCallStep(toolCall("g1", "goal_set", """{"goal":"ship it","max_rounds":5}"""))
                1 -> textStep("progress report")
                2 -> toolCallStep(toolCall("g2", "goal_complete", """{"result":"done"}"""))
                3 -> textStep("final summary")
                else -> error("goal_complete 后不应再续跑")
            }
        }
        val result = runGeneration(provider, goalTools(controller, persistLog), controller)

        assertEquals(4, provider.calls.get())
        assertTrue("不应有上限通知", result.notices.none { it is GenerationNotice.GoalRoundLimitReached })
        assertNull(controller.state.value)
        // 最后一次持久化是 goal_complete 的清空写入
        assertEquals(null, persistLog.last())
        val allText = result.messages.flatten()
            .flatMap { it.parts }.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        assertTrue("只注入第 1/5 轮一次续跑", allText.contains("第 1/5 轮"))
        assertFalse("goal_complete 后不应再注入续跑", allText.contains("第 2/5 轮"))
    }

    @Test
    fun `loop guard graceful stop does not trigger goal continuation`() {
        val controller = GoalRunController()
        controller.start("ship it", maxRounds = 5)
        val repeatTool = Tool(
            name = "read_file",
            description = "",
            parameters = { InputSchema.Obj(properties = kotlinx.serialization.json.JsonObject(emptyMap())) },
            executionTimeoutMillis = null,
            execute = { listOf(UIMessagePart.Text("ok")) },
        )
        val provider = ScriptedProvider { index, _ ->
            // STANDARD 档成功阈值 = 3：同参数第 3 次请求时护栏优雅停止本轮
            toolCallStep(toolCall("t$index", "read_file", "{}"))
        }
        val result = runGeneration(provider, listOf(repeatTool), controller)

        assertTrue(
            "护栏停止应发 ToolLoopStopped",
            result.notices.any { it is GenerationNotice.ToolLoopStopped },
        )
        val allText = result.messages.flatten()
            .flatMap { it.parts }.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        assertFalse("护栏停止不应触发 goal 续跑", allText.contains("继续当前目标"))
        // 运行态保留（不自动失败，留用户接管；新一轮用户消息的 beginNewTurn 才清）
        assertTrue(controller.isRunning)
    }
}
