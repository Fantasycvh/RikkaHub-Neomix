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
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.semanticRole
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantAffectScope
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.service.MessageQueue
import app.androidrik.rikkahub.service.appendMidTurnSteeringMessages
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.uuid.Uuid

/**
 * 轮中引导（P3 Batch B-2）：在安全步骤边界消费引导消息，落为正式（非合成）USER 消息节点，
 * 并立即在下一步继续生成新助手回复，不打断已完成工作且保持树形父链完整。
 */
class MidTurnSteeringTest {

    private class ScriptedProvider(
        private val script: suspend (callIndex: Int, messages: List<UIMessage>, emit: suspend (StreamChunk) -> Unit) -> Unit,
    ) : Provider<ProviderSetting.OpenAI> {
        val calls = AtomicInteger(0)
        val seenRequests = mutableListOf<List<UIMessage>>()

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
            seenRequests += messages
            script(calls.getAndIncrement(), messages) { emit(it) }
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

    private fun handler(provider: ScriptedProvider): GenerationHandler {
        val context = ContextWrapper(null)
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("no account") })
        manager.registerProvider("openai", provider)
        return GenerationHandler(
            context = context,
            providerManager = manager,
            json = JsonInstant,
            usageRecorder = noopUsageRecorder(),
        )
    }

    private fun textStep(text: String): List<StreamChunk> = listOf(
        StreamChunk.TextStart("text"),
        StreamChunk.TextDelta("text", text),
        StreamChunk.TextEnd("text"),
        StreamChunk.Finish(finishReason = "stop"),
    )

    private fun toolCallStep(callId: String, toolName: String): List<StreamChunk> = listOf(
        StreamChunk.ToolCallStart(id = callId, toolName = toolName),
        StreamChunk.ToolCallDelta(id = callId, inputDelta = "{}"),
        StreamChunk.ToolCallEnd(id = callId),
        StreamChunk.Finish(finishReason = "tool_calls"),
    )

    @Test
    fun `steering between tool step and next step lands as formal USER node and continues in new assistant reply`() {
        val queue = MessageQueue()
        val assistant = Assistant(chatModelId = model.id, regexes = listOf(
            AssistantRegex(Uuid.random(), findRegex = "bug", replaceString = "缺陷",
                affectingScope = setOf(AssistantAffectScope.USER)),
        ))
        val echoTool = Tool(
            name = "echo_tool",
            description = "echo",
            parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
            execute = {
                // 模拟用户在工具执行期间发出轮中引导
                queue.enqueue(listOf(UIMessagePart.Text("先别重构，直接修 bug")), steer = true)
                listOf(UIMessagePart.Text("tool-output-ok"))
            },
        )
        val provider = ScriptedProvider { callIndex, _, emit ->
            when (callIndex) {
                0 -> toolCallStep("call-1", "echo_tool").forEach { emit(it) }
                else -> textStep("收到，已直接修复 bug").forEach { emit(it) }
            }
        }
        val initialUser = UIMessage.user("帮我看下代码")
        var conversation = Conversation.ofId(Uuid.random(), Uuid.random())
            .mergeGenerationMessages(listOf(initialUser))

        val snapshots = mutableListOf<List<UIMessage>>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(initialUser),
                assistant = assistant,
                tools = listOf(echoTool),
                consumeMidTurnSteering = { live ->
                    appendMidTurnSteeringMessages(live, queue.takeSteering(), assistant)
                },
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages) {
                    snapshots += chunk.messages
                    conversation = conversation.mergeGenerationMessages(chunk.messages)
                }
            }
        }

        assertEquals(2, provider.calls.get())
        assertTrue("steering queue must be drained", queue.state.value.messages.isEmpty())

        // 第二步模型收到的上下文必须包含正式 USER 引导消息
        assertTrue(
            provider.seenRequests[1].any {
                it.role == MessageRole.USER && it.toText() == "先别重构，直接修 缺陷"
            },
        )

        // 最终消息序列：[U1, A1(tool), U_steer(formal USER), A2(steered answer)]
        val finalMessages = snapshots.last()
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER, MessageRole.ASSISTANT),
            finalMessages.map { it.role },
        )
        val steerMsg = finalMessages[2]
        assertEquals("先别重构，直接修 缺陷", steerMsg.toText())
        assertEquals(MessageRole.USER, steerMsg.semanticRole)
        assertFalse(steerMsg.isContextCheckpoint)
        assertFalse(steerMsg.isExternalNotice)
        assertEquals("USER steering message must never carry stepCount", 0, steerMsg.stepCount)
        assertEquals("收到，已直接修复 bug", finalMessages[3].toText())

        // 树形父链校验：4 个节点顺序串接，无断链或合并覆盖
        val path = conversation.pathNodes()
        assertEquals(4, path.size)
        assertEquals(finalMessages.map { it.id }, path.map { it.currentMessage.id })
        assertNull(path[0].parentId)
        assertEquals(path[0].id, path[1].parentId)
        assertEquals(path[1].id, path[2].parentId)
        assertEquals(path[2].id, path[3].parentId)
    }

    @Test
    fun `steering arriving during a text-only step triggers steered continuation before natural exit`() {
        val queue = MessageQueue()
        val provider = ScriptedProvider { callIndex, _, emit ->
            when (callIndex) {
                0 -> {
                    // 模拟用户在纯文本流式输出期间发出轮中引导
                    queue.enqueue(listOf(UIMessagePart.Text("顺便补一段总结")), steer = true)
                    textStep("第一段回答").forEach { emit(it) }
                }
                else -> textStep("这是补充的总结").forEach { emit(it) }
            }
        }

        val snapshots = mutableListOf<List<UIMessage>>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("介绍一下")),
                assistant = Assistant(chatModelId = model.id),
                consumeMidTurnSteering = { live ->
                    appendMidTurnSteeringMessages(live, queue.takeSteering(), Assistant())
                },
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages) snapshots += chunk.messages
            }
        }

        assertEquals(2, provider.calls.get())
        val finalMessages = snapshots.last()
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER, MessageRole.ASSISTANT),
            finalMessages.map { it.role },
        )
        assertEquals("第一段回答", finalMessages[1].toText())
        assertEquals("顺便补一段总结", finalMessages[2].toText())
        assertEquals("这是补充的总结", finalMessages[3].toText())
    }

    @Test
    fun `steering is retained in queue when maxSteps boundary leaves no next step`() {
        val queue = MessageQueue()
        val provider = ScriptedProvider { _, _, emit ->
            queue.enqueue(listOf(UIMessagePart.Text("留给下一轮")), steer = true)
            textStep("唯一一步").forEach { emit(it) }
        }

        val snapshots = mutableListOf<List<UIMessage>>()
        runBlocking {
            handler(provider).generateText(
                settings = Settings(providers = listOf(providerSetting), chatModelId = model.id),
                model = model,
                messages = listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id),
                maxSteps = 1,
                consumeMidTurnSteering = { live ->
                    appendMidTurnSteeringMessages(live, queue.takeSteering(), Assistant())
                },
            ).collect { chunk ->
                if (chunk is GenerationChunk.Messages) snapshots += chunk.messages
            }
        }

        assertEquals(1, provider.calls.get())
        assertEquals(2, snapshots.last().size)
        assertEquals(
            "steering item must stay in queue for post-turn dispatch instead of being dropped",
            1,
            queue.state.value.messages.size,
        )
    }
}
