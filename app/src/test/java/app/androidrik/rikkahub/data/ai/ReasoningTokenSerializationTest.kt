package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.TokenUsage
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 思考 token 明细落库（消息 usage JSON blob）的往返与旧数据兼容。 */
class ReasoningTokenSerializationTest {

    @Test
    fun `reasoning tokens survive usage json roundtrip`() {
        val original = TokenUsage(
            promptTokens = 10,
            completionTokens = 20,
            cachedTokens = 4,
            totalTokens = 30,
            toolSearch = 2,
            reasoningTokens = 7,
        )
        val encoded = JsonInstant.encodeToString(original)
        assertTrue(encoded, encoded.contains("\"reasoningTokens\":7"))
        assertEquals(original, JsonInstant.decodeFromString<TokenUsage>(encoded))
    }

    @Test
    fun `legacy usage json without reasoning tokens defaults to zero`() {
        val decoded = JsonInstant.decodeFromString<TokenUsage>(
            """{"promptTokens":10,"completionTokens":20,"cachedTokens":4,"totalTokens":30,"toolSearch":0,"toolFetch":0,"toolImageSearch":0}"""
        )
        assertEquals(0, decoded.reasoningTokens)
        assertEquals(10, decoded.promptTokens)
        assertEquals(20, decoded.completionTokens)
    }
}
