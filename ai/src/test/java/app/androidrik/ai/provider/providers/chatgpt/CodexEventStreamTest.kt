package app.androidrik.ai.provider.providers.chatgpt

import app.androidrik.ai.provider.AccountCredentialProvider
import app.androidrik.ai.provider.ChatGPTLoginMode
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.OAuthCredential
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.providers.configureAccountAuth
import app.androidrik.ai.provider.providers.openai.CODEX_ORIGINATOR
import app.androidrik.ai.provider.providers.openai.ResponseApiStreamDecoder
import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.util.HttpException
import app.androidrik.common.http.CustomHeader
import app.androidrik.common.http.sse.newEventSource
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ChatGPT SIWC / Codex 流式响应缺失 `Content-Type` 兼容及请求头行为测试
 * （与上游 `common/http/sse/RealEventSource` 方案对齐）。
 */
class CodexEventStreamTest {
    // 摘自真实的 /backend-api/codex/responses 响应（省略了 response 对象里的 tools）
    private val codexStream = """
        event: response.created
        data: {"type":"response.created","sequence_number":0,"response":{"id":"resp_1","object":"response","status":"in_progress","model":"gpt-6.1-sol","output":[]}}

        event: response.output_item.added
        data: {"type":"response.output_item.added","sequence_number":2,"output_index":0,"item":{"type":"message","id":"msg_1","role":"assistant","status":"in_progress","content":[],"phase":"final_answer"}}

        event: response.content_part.added
        data: {"type":"response.content_part.added","sequence_number":3,"item_id":"msg_1","output_index":0,"content_index":0,"part":{"type":"output_text","text":"","annotations":[],"logprobs":[]}}

        event: response.output_text.delta
        data: {"type":"response.output_text.delta","sequence_number":4,"item_id":"msg_1","output_index":0,"content_index":0,"delta":"Hey","logprobs":[],"obfuscation":"vuYFpIPYC1HLb"}

        event: response.output_text.delta
        data: {"type":"response.output_text.delta","sequence_number":5,"item_id":"msg_1","output_index":0,"content_index":0,"delta":"！有什么我可以帮你的？","logprobs":[],"obfuscation":"8RxaghPw9oUjku0"}

        event: response.metadata
        data: {"type":"response.metadata","sequence_number":12,"response_id":"resp_1","metadata":{}}

        event: response.output_text.done
        data: {"type":"response.output_text.done","sequence_number":13,"item_id":"msg_1","output_index":0,"content_index":0,"text":"Hey！有什么我可以帮你的？","logprobs":[]}

        event: response.content_part.done
        data: {"type":"response.content_part.done","sequence_number":14,"item_id":"msg_1","output_index":0,"content_index":0,"part":{"type":"output_text","text":"Hey！有什么我可以帮你的？","annotations":[],"logprobs":[]}}

        event: response.output_item.done
        data: {"type":"response.output_item.done","sequence_number":15,"output_index":0,"item":{"type":"message","id":"msg_1","role":"assistant","status":"completed","content":[{"type":"output_text","text":"Hey！有什么我可以帮你的？","annotations":[],"logprobs":[]}],"phase":"final_answer"}}

        event: response.completed
        data: {"type":"response.completed","sequence_number":16,"response":{"id":"resp_1","object":"response","status":"completed","model":"gpt-6.1-sol","output":[{"type":"message","id":"msg_1","role":"assistant","status":"completed","content":[{"type":"output_text","text":"Hey！有什么我可以帮你的？","annotations":[],"logprobs":[]}],"phase":"final_answer"}],"usage":{"input_tokens":10,"output_tokens":8,"total_tokens":18}}}


    """.trimIndent()

    // 假后端：和真实响应一样，200 但没有 Content-Type
    private val codexBackend = Interceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_2)
            .code(200)
            .message("")
            .body(codexStream.toResponseBody(null))
            .build()
    }

    private class Result(val text: String, val failure: Throwable?, val finish: StreamChunk.Finish?)

    private fun stream(client: OkHttpClient): Result {
        val decoder = ResponseApiStreamDecoder()
        val text = StringBuilder()
        var failure: Throwable? = null
        var finish: StreamChunk.Finish? = null
        val done = CountDownLatch(1)

        fun collect(chunks: Iterable<StreamChunk>) = chunks.forEach { chunk ->
            when (chunk) {
                is StreamChunk.TextDelta -> text.append(chunk.text)
                is StreamChunk.Finish -> finish = chunk
                else -> {}
            }
        }

        client.newEventSource(
            Request.Builder().url("https://example.com/responses").build(),
            object : EventSourceListener() {
                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    collect(decoder.accept(SseEvent(id = id, event = type, data = data)).chunks)
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    failure = t ?: IllegalStateException("failed with ${response?.code}")
                    done.countDown()
                }

                override fun onClosed(eventSource: EventSource) {
                    collect(decoder.onClosed())
                    done.countDown()
                }
            },
        )
        assertTrue("stream did not finish", done.await(10, TimeUnit.SECONDS))
        return Result(text.toString(), failure, finish)
    }

    @Test
    fun `stream without content type is parsed`() {
        val client = OkHttpClient.Builder().addInterceptor(codexBackend).build()

        val result = stream(client)

        assertNull(result.failure)
        assertEquals("Hey！有什么我可以帮你的？", result.text)
        assertEquals("resp_1", result.finish?.responseId)
    }

    @Test
    fun `siwc streamText parses response without content type and sends session headers`() = runBlocking {
        var capturedRequest: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                capturedRequest = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("")
                    .body(codexStream.toResponseBody(null))
                    .build()
            }
            .build()
        val provider = ChatGPTProvider(
            client = client,
            credentials = AccountCredentialProvider { _, _ ->
                OAuthCredential(accessToken = "siwc-token", accountId = "acc-ignored")
            },
        )
        val setting = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.SIWC)
        val params = TextGenerationParams(model = Model(modelId = "gpt-5.4"), sessionId = "conv-siwc")

        val chunks = mutableListOf<StreamChunk>()
        provider.streamText(setting, listOf(UIMessage.user("hi")), params).collect { chunks += it }

        val request = requireNotNull(capturedRequest)
        assertEquals("https://api.openai.com/v1/responses", request.url.toString())
        assertEquals("Bearer siwc-token", request.header("Authorization"))
        assertEquals("text/event-stream", request.header("Accept"))
        assertEquals("conv-siwc", request.header("session-id"))
        assertEquals("conv-siwc", request.header("thread-id"))
        assertEquals("conv-siwc", request.header("x-client-request-id"))
        assertNull(request.header("ChatGPT-Account-ID"))
        assertNull(request.header("originator"))

        val text = chunks.filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text }
        val finish = chunks.filterIsInstance<StreamChunk.Finish>().single()
        assertEquals("Hey！有什么我可以帮你的？", text)
        assertEquals("resp_1", finish.responseId)
    }

    @Test
    fun `codex streamText parses response without content type and sends codex headers`() = runBlocking {
        var capturedRequest: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                capturedRequest = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("")
                    .body(codexStream.toResponseBody(null))
                    .build()
            }
            .build()
        val provider = ChatGPTProvider(
            client = client,
            credentials = AccountCredentialProvider { _, _ ->
                OAuthCredential(accessToken = "codex-token", accountId = "acc-1")
            },
        )
        val setting = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.CODEX)
        val params = TextGenerationParams(model = Model(modelId = "gpt-5.4"), sessionId = "conv-codex")

        val chunks = mutableListOf<StreamChunk>()
        provider.streamText(setting, listOf(UIMessage.user("hi")), params).collect { chunks += it }

        val request = requireNotNull(capturedRequest)
        assertEquals("$CODEX_BASE_URL/responses", request.url.toString())
        assertEquals("Bearer codex-token", request.header("Authorization"))
        assertEquals("acc-1", request.header("ChatGPT-Account-ID"))
        assertEquals(CODEX_ORIGINATOR, request.header("originator"))
        assertEquals("text/event-stream", request.header("Accept"))
        assertEquals("conv-codex", request.header("session-id"))

        val text = chunks.filterIsInstance<StreamChunk.TextDelta>().joinToString("") { it.text }
        val finish = chunks.filterIsInstance<StreamChunk.Finish>().single()
        assertEquals("Hey！有什么我可以帮你的？", text)
        assertEquals("resp_1", finish.responseId)
    }

    @Test
    fun `siwc streamText rejects 200 application json error and surfaces parsed error`() {
        assertSiwcJsonError("application/json".toMediaType())
    }

    @Test
    fun `siwc streamText surfaces JSON error even without content type`() {
        assertSiwcJsonError(null)
    }

    private fun assertSiwcJsonError(contentType: okhttp3.MediaType?) = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("")
                    .body("""{"error":{"message":"plan quota exceeded"}}""".toResponseBody(contentType))
                    .build()
            }
            .build()
        val provider = ChatGPTProvider(
            client = client,
            credentials = AccountCredentialProvider { _, _ ->
                OAuthCredential(accessToken = "siwc-token")
            },
        )
        val setting = ProviderSetting.ChatGPT(loginMode = ChatGPTLoginMode.SIWC)
        val params = TextGenerationParams(model = Model(modelId = "gpt-5.4"))

        try {
            provider.streamText(setting, listOf(UIMessage.user("hi")), params).collect {}
            fail("Expected HttpException for 200 JSON response with type $contentType")
        } catch (e: HttpException) {
            assertEquals("plan quota exceeded", e.message)
        }
    }

    @Test
    fun `configureAccountAuth preserves existing headers and overrides custom authorization`() = runBlocking {
        val setting = ProviderSetting.ChatGPT(
            loginMode = ChatGPTLoginMode.SIWC,
            customHeaders = listOf(
                CustomHeader("Authorization", "Bearer user-override"),
                CustomHeader("X-Custom", "from-provider"),
            ),
        )
        val builder = Request.Builder()
            .url("https://api.openai.com/v1/responses")
            .header("Content-Type", "application/json")
            .header("X-Existing", "keep")
        builder.configureAccountAuth(
            credentials = AccountCredentialProvider { _, _ ->
                OAuthCredential(accessToken = "real-token")
            },
            setting = setting,
            customHeaders = listOf(CustomHeader("X-Request", "from-params")),
            applyHeaders = {},
        )
        val request = builder.build()

        assertEquals("application/json", request.header("Content-Type"))
        assertEquals("keep", request.header("X-Existing"))
        assertEquals("from-provider", request.header("X-Custom"))
        assertEquals("from-params", request.header("X-Request"))
        assertEquals("Bearer real-token", request.header("Authorization"))
    }
}
