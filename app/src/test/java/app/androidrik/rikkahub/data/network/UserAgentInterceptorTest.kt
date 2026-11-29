package app.androidrik.rikkahub.data.network

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserAgentInterceptorTest {
    private var configured = ""
    private val requests = mutableListOf<Request>()
    private val client = OkHttpClient.Builder()
        .addInterceptor(UserAgentInterceptor("RikkaHub-Android/test") { configured })
        .addInterceptor { chain ->
            requests += chain.request()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody())
                .build()
        }
        .build()

    private fun send(userAgent: String? = null): List<String> {
        val request = Request.Builder().url("https://example.com/")
            .apply { userAgent?.let { header("user-agent", it) } }.build()
        client.newCall(request).execute().close()
        return requests.last().headers.values("User-Agent")
    }

    @Test
    fun `updates take effect without rebuilding the client and clearing restores default`() {
        assertEquals(listOf("RikkaHub-Android/test"), send())
        configured = "  CustomClient/1.0 (Android)  "
        assertEquals(listOf("CustomClient/1.0 (Android)"), send())
        configured = "AnotherClient/2.0"
        assertEquals(listOf(configured), send())
        configured = " \t "
        assertEquals(listOf("RikkaHub-Android/test"), send())
    }

    @Test
    fun `explicit request header takes priority without duplication`() {
        configured = "GlobalClient/1.0"
        assertEquals(listOf("ProviderClient/2.0"), send("ProviderClient/2.0"))
    }

    @Test
    fun `invalid imported values fall back without failing requests`() {
        listOf("Client\r\nX-Injected: value", "Client\u0000", "客户端", "Client\u007f").forEach {
            configured = it
            assertFalse(isValidUserAgent(it))
            assertEquals(listOf("RikkaHub-Android/test"), send())
        }
        assertTrue(isValidUserAgent("Mozilla/5.0 (Linux; Android 16)\tClient/1.0"))
        assertTrue(isValidUserAgent(""))
    }
}
