package app.androidrik.ai.provider.providers

import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.accumulateRound
import app.androidrik.ai.core.merge
import app.androidrik.ai.provider.providers.google.GoogleStreamDecoder
import app.androidrik.ai.provider.providers.google.parseInteractionsUsage
import app.androidrik.ai.provider.providers.openai.ChatCompletionsAPI
import app.androidrik.ai.provider.providers.openai.ChatCompletionsStreamDecoder
import app.androidrik.ai.provider.providers.openai.ResponseAPI
import app.androidrik.ai.provider.providers.openai.ResponseApiStreamDecoder
import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.util.json
import app.androidrik.common.http.KeyRoulette
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 思考 token 明细解析守卫（对齐 NMoi `ba0f922` / D584）：
 * 各协议 usage 明细字段必须落到 [TokenUsage.reasoningTokens]，且不改变 completionTokens 口径。
 */
class ReasoningTokenUsageTest {

    private val okHttp = OkHttpClient()

    private fun invokeParser(target: Any, name: String, raw: String): TokenUsage {
        val method = target.javaClass.getDeclaredMethod(name, JsonObject::class.java)
        method.isAccessible = true
        return method.invoke(target, json.parseToJsonElement(raw).jsonObject) as TokenUsage
    }

    @Test
    fun `chat completions parses reasoning tokens from nested details and top level fallback`() {
        val api = ChatCompletionsAPI(okHttp, KeyRoulette.default())
        val nested = invokeParser(
            api,
            "parseTokenUsage",
            """{"prompt_tokens":10,"completion_tokens":20,"total_tokens":30,"completion_tokens_details":{"reasoning_tokens":15}}""",
        )
        assertEquals(15, nested.reasoningTokens)
        assertEquals(20, nested.completionTokens)

        val flat = invokeParser(
            api,
            "parseTokenUsage",
            """{"prompt_tokens":10,"completion_tokens":20,"total_tokens":30,"reasoning_tokens":7}""",
        )
        assertEquals(7, flat.reasoningTokens)

        val none = invokeParser(
            api,
            "parseTokenUsage",
            """{"prompt_tokens":10,"completion_tokens":20,"total_tokens":30}""",
        )
        assertEquals(0, none.reasoningTokens)
    }

    @Test
    fun `chat completions stream parses reasoning tokens`() {
        val result = ChatCompletionsStreamDecoder().accept(
            SseEvent(
                data = """{"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":20,"total_tokens":30,"completion_tokens_details":{"reasoning_tokens":12}}}""",
            )
        )
        val usage = result.chunks.filterIsInstance<StreamChunk.Usage>().single().usage
        assertEquals(12, usage.reasoningTokens)
    }

    @Test
    fun `responses parses reasoning tokens from output details and top level fallback`() {
        val api = ResponseAPI(okHttp)
        val nested = invokeParser(
            api,
            "parseTokenUsage",
            """{"input_tokens":10,"output_tokens":20,"total_tokens":30,"output_tokens_details":{"reasoning_tokens":14}}""",
        )
        assertEquals(14, nested.reasoningTokens)
        assertEquals(20, nested.completionTokens)

        val flat = invokeParser(
            api,
            "parseTokenUsage",
            """{"input_tokens":10,"output_tokens":20,"total_tokens":30,"reasoning_tokens":6}""",
        )
        assertEquals(6, flat.reasoningTokens)
    }

    @Test
    fun `responses stream parses reasoning tokens`() {
        val result = ResponseApiStreamDecoder().accept(
            SseEvent(
                event = "response.completed",
                data = """{"type":"response.completed","response":{"id":"resp_1","status":"completed","usage":{"input_tokens":10,"output_tokens":20,"total_tokens":30,"output_tokens_details":{"reasoning_tokens":14}}}}""",
            )
        )
        val usage = result.chunks.filterIsInstance<StreamChunk.Usage>().single().usage
        assertEquals(14, usage.reasoningTokens)
    }

    @Test
    fun `gemini non stream and stream parse thoughts token count`() {
        val provider = GoogleProvider(okHttp)
        val parsed = invokeParser(
            provider,
            "parseUsageMeta",
            """{"promptTokenCount":10,"candidatesTokenCount":5,"thoughtsTokenCount":7,"totalTokenCount":22}""",
        )
        assertEquals(7, parsed.reasoningTokens)
        assertEquals(12, parsed.completionTokens)

        val result = GoogleStreamDecoder(responseId = "resp_1", model = "gemini-2.5-pro").accept(
            SseEvent(
                data = """{"candidates":[{"content":{"parts":[{"text":"hi"}]}}],"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"thoughtsTokenCount":7,"totalTokenCount":22}}""",
            )
        )
        val usage = result.chunks.filterIsInstance<StreamChunk.Usage>().single().usage
        assertEquals(7, usage.reasoningTokens)
        assertEquals(12, usage.completionTokens)
    }

    @Test
    fun `interactions parses total thought tokens`() {
        val usage = parseInteractionsUsage(
            json.parseToJsonElement(
                """{"total_input_tokens":10,"total_output_tokens":5,"total_thought_tokens":7,"total_tokens":22}"""
            ).jsonObject
        )!!
        assertEquals(7, usage.reasoningTokens)
        assertEquals(12, usage.completionTokens)
    }

    @Test
    fun `stream merge takes max and round accumulation sums reasoning tokens`() {
        val merged = TokenUsage(completionTokens = 20, reasoningTokens = 5)
            .merge(TokenUsage(completionTokens = 20, reasoningTokens = 15))
        assertEquals(15, merged.reasoningTokens)
        // 后一快照缺 reasoning 明细时保留已有值
        assertEquals(15, merged.merge(TokenUsage(completionTokens = 20)).reasoningTokens)

        val acc = TokenUsage(completionTokens = 20, reasoningTokens = 5)
            .accumulateRound(TokenUsage(completionTokens = 10, reasoningTokens = 3))
        assertEquals(8, acc.reasoningTokens)
        assertEquals(30, acc.completionTokens)
    }
}
