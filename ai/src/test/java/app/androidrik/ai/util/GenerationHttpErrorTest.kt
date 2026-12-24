package app.androidrik.ai.util

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class GenerationHttpErrorTest {
    private fun response(code: Int, body: String) = Response.Builder()
        .request(Request.Builder().url("https://example.com").build())
        .protocol(Protocol.HTTP_1_1).code(code).message("response")
        .header("Retry-After", "12").body(body.toResponseBody()).build()

    @Test
    fun admissionMetadataSurvivesBothRequestPaths() {
        val body = """{"error":{"message":"busy","metadata":{"limit_source":"openrouter_admission_control"}}}"""
        val direct = response(429, body).generationHttpError()
        val stream = sseFailure(null, response(429, body)) as HttpException
        for (failure in listOf(direct, stream)) {
            assertEquals(429, failure.statusCode)
            assertEquals("HTTP 429: busy", failure.message)
            assertEquals(12L, failure.retryAfterSeconds)
            assertEquals("openrouter_admission_control", failure.limitSource)
        }
        assertEquals("insufficient_quota", response(429,
            """{"error":{"message":"blocked","code":"insufficient_quota"}}"""
        ).generationHttpError().errorCode)
    }

    @Test
    fun emptyOrMalformedGatewayResponseKeepsStatusAndEstablishedStreamKeepsCause() {
        for (body in listOf("", "<html>502</html>", "{")) {
            val failure = sseFailure(null, response(524, body)) as HttpException
            assertEquals(524, failure.statusCode)
        }
        val interrupted = IOException("disconnected")
        assertSame(interrupted, sseFailure(interrupted, response(200, "")))
    }

    @Test
    fun retryAfterRoundsDatesUpAndRejectsInvalidDelays() {
        assertEquals(12L, parseRetryAfterSeconds(" 12 "))
        assertEquals(2L, parseRetryAfterSeconds("Thu, 01 Jan 1970 00:00:02 GMT", 999))
        assertEquals(0L, parseRetryAfterSeconds("Thu, 01 Jan 1970 00:00:02 GMT", 3000))
        assertNull(parseRetryAfterSeconds("-1"))
        assertNull(parseRetryAfterSeconds("abc"))
    }
}
