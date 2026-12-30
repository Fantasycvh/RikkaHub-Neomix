package app.androidrik.ai.provider.providers.openai

import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.accumulateRound
import app.androidrik.ai.core.merge
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.withdrawDeepSeekStreamRefusal
import app.androidrik.ai.provider.providers.ClaudeProvider
import app.androidrik.ai.provider.providers.claude.ClaudeStreamDecoder
import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.common.http.KeyRoulette
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class DeepSeekSafetyTest {
    private val client = OkHttpClient()
    private val chat = ChatCompletionsAPI(client, KeyRoulette.default())
    private val responses = ResponseAPI(client)
    private val claude = ClaudeProvider(client)
    private val messages = listOf(UIMessage.user("test"))
    private val params = TextGenerationParams(model = Model(modelId = "deepseek-flash"), temperature = 0.4f)

    @Test fun onlyOfficialHighSendsTheOverrideAcrossProtocols() {
        for (host in listOf("api.deepseek.com", "api.deepseek.com.example.org")) {
            for (high in listOf(false, true)) {
                val oa = ProviderSetting.OpenAI(baseUrl = "https://$host/v1", deepseekSafetyCheck = high)
                val anthropic = ProviderSetting.Claude(baseUrl = "https://$host/anthropic/v1", deepseekSafetyCheck = high)
                val endpoint = oa.toResponsesEndpoint(params, OpenAIRequestAuthenticator(KeyRoulette.default()))
                val bodies = listOf(
                    chat.buildChatCompletionRequestBodyForTest(messages = messages, params = params, providerSetting = oa),
                    responses.buildRequestBody(oa, messages, params, false),
                    responses.buildRequestBody(endpoint, messages, params, true),
                    claude.buildClaudeRequestBody(anthropic, messages, params, true),
                )
                bodies.forEach {
                    if (high && host == "api.deepseek.com") {
                        assertEquals("high", it["safety_check"]!!.jsonObject["level"]!!.jsonPrimitive.content)
                    } else assertFalse(it.containsKey("safety_check"))
                }
                assertEquals("0.4", bodies.first()["temperature"]!!.jsonPrimitive.content)
            }
        }
    }

    @Test fun chatWithdrawsBeforeDoneAndStillAcceptsFinalAccounting() {
        val decoder = ChatCompletionsStreamDecoder(deepSeek = true)
        fun event(data: String) = decoder.accept(SseEvent(data = data)).chunks
        event("""{"choices":[{"delta":{"content":"partial"}}]}""")
        val terminal = event("""{"choices":[{"delta":{"content":"ignored"},"finish_reason":"content_filter"}]}""")
        assertEquals("content_filter", (terminal.single() as StreamChunk.Finish).finishReason)
        assertTrue(event("""{"choices":[{"delta":{"content":"late"},"finish_reason":"stop"}]}""").isEmpty())
        val tail = event("""{"choices":[],"usage":{"completion_tokens":11,"completion_tokens_details":{"safety_tokens":3}}}""")
        val usage = (tail.single() as StreamChunk.Usage).usage
        assertEquals(3, usage.safetyTokens)
        assertEquals(11, usage.completionTokens)
        assertTrue(event("[DONE]").isEmpty())
        assertTrue(decoder.onClosed().isEmpty())
    }

    @Test fun messagesRefusalCanEndAtMessageDelta() {
        val result = ClaudeStreamDecoder(deepSeek = true).accept(SseEvent(
            event = "message_delta",
            data = """{"type":"message_delta","delta":{"stop_reason":"refusal","stop_details":{"type":"refusal"}},"usage":{"output_tokens":7,"output_tokens_details":{"safety_tokens":0}}}""",
        ))
        assertTrue(result.completed)
        assertEquals("refusal", (result.chunks.last() as StreamChunk.Finish).finishReason)
        assertEquals(0, result.chunks.filterIsInstance<StreamChunk.Usage>().single().usage.safetyTokens)
    }

    @Test fun responsesKeepsTheSpecificRefusalAndUsage() {
        val payload = """{"status":"incomplete","incomplete_details":{"reason":"content_filter"},"output":[],"usage":{"output_tokens":8,"output_tokens_details":{"safety_tokens":2}}}"""
        val result = responses.parseResponseOutput(Json.parseToJsonElement(payload).jsonObject, deepSeek = true)
        assertEquals("incomplete:content_filter", result.finishReason)
        assertEquals(2, result.usage?.safetyTokens)
        assertEquals("incomplete", responses.parseResponseOutput(Json.parseToJsonElement(payload).jsonObject).finishReason)
        val chunks = ResponseApiStreamDecoder().accept(SseEvent(
            event = "response.incomplete", data = """{"type":"response.incomplete","response":$payload}""",
        )).chunks
        assertEquals("incomplete:content_filter", (chunks.last() as StreamChunk.Finish).finishReason)
        assertEquals(2, chunks.filterIsInstance<StreamChunk.Usage>().single().usage.safetyTokens)
    }

    @Test fun nonStreamingRefusalsDropReturnedPartsWithoutChangingOutputBilling() = runBlocking {
        val http = client.newBuilder().addInterceptor { chain ->
            val body = if (chain.request().url.encodedPath.endsWith("/messages")) {
                """{"stop_reason":"refusal","content":[{"type":"text","text":"discard"}],"usage":{"output_tokens":9,"output_tokens_details":{"safety_tokens":3}}}"""
            } else {
                """{"choices":[{"finish_reason":"content_filter","message":{"role":"assistant","content":"discard"}}],"usage":{"completion_tokens":9,"completion_tokens_details":{"safety_tokens":3}}}"""
            }
            Response.Builder().request(chain.request()).code(200).protocol(Protocol.HTTP_1_1).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val oa = ProviderSetting.OpenAI(baseUrl = "https://api.deepseek.com/v1", apiKey = "test")
        val anthropic = ProviderSetting.Claude(baseUrl = "https://api.deepseek.com/anthropic/v1", apiKey = "test")
        val results = listOf(
            ChatCompletionsAPI(http, KeyRoulette.default()).generateText(oa, messages, params),
            ClaudeProvider(http).generateText(anthropic, messages, params),
        )
        for (result in results) {
            assertTrue(result.message.parts.isEmpty())
            assertEquals(3, result.usage?.safetyTokens)
            assertEquals(9, result.usage?.completionTokens)
        }
    }

    @Test fun missingZeroRepeatedAndMultiStepUsageStayDistinct() {
        val old = Json.decodeFromString<TokenUsage>("""{"completionTokens":10}""")
        assertNull(old.safetyTokens)
        val step = TokenUsage(completionTokens = 10, safetyTokens = 2)
        assertEquals(2, step.merge(step).merge(old).safetyTokens)
        assertEquals(0, old.merge(TokenUsage(safetyTokens = 0)).safetyTokens)
        val round = step.accumulateRound(step)
        assertEquals(4, round.safetyTokens)
        assertEquals(20, round.totalTokens)
    }

    @Test fun streamRefusalWithdrawalDefaultsOffAndAppliesOnlyToOfficialEndpoint() {
        val defaultOpenAI = ProviderSetting.OpenAI(baseUrl = "https://api.deepseek.com/v1")
        val defaultClaude = ProviderSetting.Claude(baseUrl = "https://api.deepseek.com/anthropic/v1")
        assertFalse(defaultOpenAI.deepseekWithdrawStreamRefusal)
        assertFalse(defaultClaude.deepseekWithdrawStreamRefusal)
        assertFalse(defaultOpenAI.withdrawDeepSeekStreamRefusal)
        assertFalse(defaultClaude.withdrawDeepSeekStreamRefusal)

        val decodedOpenAI = Json.decodeFromString<ProviderSetting.OpenAI>("""{"baseUrl":"https://api.deepseek.com/v1"}""")
        val decodedClaude = Json.decodeFromString<ProviderSetting.Claude>("""{"baseUrl":"https://api.deepseek.com/anthropic/v1"}""")
        assertFalse(decodedOpenAI.withdrawDeepSeekStreamRefusal)
        assertFalse(decodedClaude.withdrawDeepSeekStreamRefusal)

        assertTrue(defaultOpenAI.copy(deepseekWithdrawStreamRefusal = true).withdrawDeepSeekStreamRefusal)
        assertTrue(defaultClaude.copy(deepseekWithdrawStreamRefusal = true).withdrawDeepSeekStreamRefusal)
        assertFalse(
            ProviderSetting.OpenAI(
                baseUrl = "https://api.deepseek.com.example.org/v1",
                deepseekWithdrawStreamRefusal = true,
            ).withdrawDeepSeekStreamRefusal,
        )
        assertFalse(
            ProviderSetting.Claude(
                baseUrl = "https://api.deepseek.com.example.org/anthropic/v1",
                deepseekWithdrawStreamRefusal = true,
            ).withdrawDeepSeekStreamRefusal,
        )
    }
}
