package app.androidrik.rikkahub.data.ai

import android.content.ContextWrapper
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.GroupDiscussionBudget
import app.androidrik.rikkahub.data.model.GroupDiscussionLedger
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.service.GroupDiscussionBudgetExceeded
import app.androidrik.rikkahub.service.GroupDiscussionRequestObserver
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.estimateTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class GroupProviderBudgetTest {
    private val model = Model(modelId = "budget-test", abilities = listOf(ModelAbility.TOOL))
    private val setting = ProviderSetting.OpenAI(models = listOf(model), apiKey = "fixture-key")
    private val params = TextGenerationParams(model)

    private class FakeProvider : Provider<ProviderSetting.OpenAI> {
        var calls = 0
        var result = TextGenerationResult(message = UIMessage.assistant("answer"))
        var stream: suspend () -> Flow<StreamChunk> = { flowOf(StreamChunk.Finish("stop")) }
        override suspend fun generateText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams): TextGenerationResult {
            calls++
            return result
        }
        override suspend fun streamText(providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams): Flow<StreamChunk> {
            calls++
            return stream()
        }
    }

    private fun handler(provider: Provider<ProviderSetting.OpenAI>): GenerationHandler {
        val context = ContextWrapper(null)
        val manager = ProviderManager(OkHttpClient(), context, accountCredentials = { _, _ -> error("unused") })
        manager.registerProvider("openai", provider)
        return GenerationHandler(context, manager, JsonInstant, usageRecorder = noopUsageRecorder())
    }

    @Test
    fun eachMissingUsageRequestIsEstimatedEvenWhenOtherRequestsReportUsage() = runTest {
        val ledger = GroupDiscussionLedger(GroupDiscussionBudget(maxRequests = 6))
        val fake = FakeProvider()
        val provider = observeProviderRequests(fake, GroupDiscussionRequestObserver(ledger))
        val input = "input ".repeat(100)
        val output = "answer ".repeat(80)
        fake.result = TextGenerationResult(message = UIMessage.assistant(output), usage = TokenUsage(promptTokens = 100, completionTokens = 20))
        provider.generateText(setting, listOf(UIMessage.user(input)), params)
        fake.result = fake.result.copy(usage = null)
        repeat(2) { provider.generateText(setting, listOf(UIMessage.user(input)), params) }
        assertEquals(3, ledger.requestsUsed)
        assertEquals(120 + 2 * (estimateTokens(input) + estimateTokens(output)), ledger.tokensUsed)

        fake.stream = { flowOf(StreamChunk.TextDelta("text", output), StreamChunk.ReasoningDelta("reason", output), StreamChunk.Finish("stop")) }
        val cold = provider.streamText(setting, listOf(UIMessage.user(input)), params)
        assertEquals(3, fake.calls)
        cold.collect {}
        assertEquals(4, ledger.requestsUsed)
        assertEquals(120 + 2 * (estimateTokens(input) + estimateTokens(output)) + estimateTokens(input) + estimateTokens(output + output), ledger.tokensUsed)
    }

    @Test
    fun synchronousStreamFailureAndPartialCancellationAreAccounted() = runTest {
        val ledger = GroupDiscussionLedger(GroupDiscussionBudget())
        val fake = FakeProvider()
        val provider = observeProviderRequests(fake, GroupDiscussionRequestObserver(ledger))
        fake.stream = { error("failure before flow exists") }
        assertTrue(runCatching { provider.streamText(setting, emptyList(), params).collect {} }.isFailure)
        assertEquals(1, ledger.requestsUsed)
        assertEquals(0, ledger.tokensUsed)
        fake.stream = { flow { emit(StreamChunk.TextDelta("text", "partial response")); throw CancellationException("cancel") } }
        runCatching { provider.streamText(setting, listOf(UIMessage.user("prompt")), params).collect {} }
        assertEquals(2, ledger.requestsUsed)
        assertEquals(estimateTokens("prompt") + estimateTokens("partial response"), ledger.tokensUsed)
    }

    @Test
    fun retryAndFallbackCannotSendBeyondActualRequestLimit() = runTest {
        for (retry in listOf(true, false)) {
            val ledger = GroupDiscussionLedger(GroupDiscussionBudget(maxRequests = 1))
            val fake = FakeProvider().apply { stream = { error("HTTP 503") } }
            val fallback = model.copy(id = kotlin.uuid.Uuid.random(), modelId = "fallback")
            val error = runCatching {
                handler(fake).generateText(
                    settings = Settings(providers = listOf(setting.copy(models = listOf(model, fallback))),
                        retrySetting = RetrySetting(enabled = retry, delaysSeconds = listOf(0))),
                    model = model, messages = listOf(UIMessage.user("hello")),
                    assistant = Assistant(chatModelId = model.id, fallbackChatModelId = fallback.id),
                    requestObserver = GroupDiscussionRequestObserver(ledger),
                ).collect {}
            }.exceptionOrNull()
            assertTrue("retry=$retry error=$error", error is GroupDiscussionBudgetExceeded)
            assertEquals(GroupDiscussionStopReason.REQUEST_LIMIT_REACHED, (error as GroupDiscussionBudgetExceeded).reason)
            assertEquals(1, fake.calls)
            assertEquals(1, ledger.requestsUsed)
        }
    }

    @Test
    fun toolLoopStopsBeforeNextRequestOnceTokensAreExhausted() = runTest {
        val ledger = GroupDiscussionLedger(GroupDiscussionBudget(maxTotalTokens = 4_000))
        val fake = FakeProvider().apply {
            stream = { flowOf(
                StreamChunk.ToolCallStart("call", "test_tool"), StreamChunk.ToolCallDelta("call", inputDelta = "{}"),
                StreamChunk.ToolCallEnd("call"), StreamChunk.Usage(TokenUsage(promptTokens = 3_900, completionTokens = 200)),
                StreamChunk.Finish("tool_calls"),
            ) }
        }
        val tool = Tool(name = "test_tool", description = "fixture", parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            execute = { listOf(UIMessagePart.Text("tool output")) })
        val error = runCatching {
            handler(fake).generateText(Settings(providers = listOf(setting)), model, listOf(UIMessage.user("hi")),
                assistant = Assistant(chatModelId = model.id), tools = listOf(tool), maxSteps = 8,
                requestObserver = GroupDiscussionRequestObserver(ledger)).collect {}
        }.exceptionOrNull()
        assertTrue("error=$error", error is GroupDiscussionBudgetExceeded)
        assertEquals(GroupDiscussionStopReason.TOKEN_LIMIT_REACHED, (error as GroupDiscussionBudgetExceeded).reason)
        assertEquals(1, fake.calls)
        assertEquals(4_100, ledger.tokensUsed)
    }

    @Test
    fun approvedToolResumeExecutesToolThenUsesTheLastRequestForText() = runTest {
        val ledger = GroupDiscussionLedger(GroupDiscussionBudget(maxRequests = 2))
        val observer = GroupDiscussionRequestObserver(ledger)
        val fake = FakeProvider().apply {
            stream = { flowOf(StreamChunk.ToolCallStart("call", "test_tool"), StreamChunk.ToolCallDelta("call", inputDelta = "{}"),
                StreamChunk.ToolCallEnd("call"), StreamChunk.Finish("tool_calls")) }
        }
        var executions = 0
        val tool = Tool(name = "test_tool", description = "fixture", parameters = { InputSchema.Obj(JsonObject(emptyMap())) },
            needsApproval = { true }, execute = { executions++; listOf(UIMessagePart.Text("tool output")) })
        var messages = listOf(UIMessage.user("hi"))
        val generator = handler(fake)
        generator.generateText(Settings(providers = listOf(setting)), model, messages, assistant = Assistant(chatModelId = model.id),
            tools = listOf(tool), maxSteps = 2, requestObserver = observer).collect { if (it is GenerationChunk.Messages) messages = it.messages }
        assertEquals(1, ledger.remainingRequests)
        messages = messages.map { message -> message.copy(parts = message.parts.map { part ->
            if (part is UIMessagePart.Tool) part.copy(approvalState = ToolApprovalState.Approved) else part
        }) }
        fake.stream = { flowOf(StreamChunk.TextDelta("text", "finished after approval"), StreamChunk.Finish("stop")) }
        generator.generateText(Settings(providers = listOf(setting)), model, messages, assistant = Assistant(chatModelId = model.id),
            tools = listOf(tool), maxSteps = ledger.remainingRequests + 1, requestObserver = observer)
            .collect { if (it is GenerationChunk.Messages) messages = it.messages }
        assertEquals(1, executions)
        assertEquals(2, fake.calls)
        assertEquals(2, ledger.requestsUsed)
        assertEquals("finished after approval", (messages.last().parts.last() as UIMessagePart.Text).text)
    }
}
