package app.androidrik.ai.streaming

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.providers.ClaudeProvider
import app.androidrik.ai.provider.providers.GoogleProvider
import app.androidrik.ai.provider.providers.google.InteractionsAPI
import app.androidrik.ai.provider.providers.google.InteractionsRequestException
import app.androidrik.ai.provider.providers.openai.ChatCompletionsAPI
import app.androidrik.ai.provider.providers.openai.ResponseAPI
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.util.HttpException
import app.androidrik.common.android.LogEntry
import app.androidrik.common.android.Logging
import app.androidrik.common.http.KeyRoulette
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * commit-refactor-audit-2027-01-01 §3 第一批 A：用真实适配器、事件源和解码器，只替换 HTTP 传输。
 * Chat Completions 的重发连接另由 ChatCompletionsStreamRetryTest 覆盖。
 */
@RunWith(Parameterized::class)
class ProviderStreamContractTest(private val api: Api) {
    enum class Api { CHAT, RESPONSES, CLAUDE, GEMINI, INTERACTIONS }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun protocols() = Api.entries.map { arrayOf(it) }
    }

    private val calls = CopyOnWriteArrayList<Call>()

    private fun enableTrace() {
        Logging.clear()
        Logging.setRequestLoggingEnabled(true)
    }

    @After
    fun resetTrace() {
        Logging.setRequestLoggingEnabled(false)
        Logging.clear()
    }

    private fun assertTrace(reason: String) {
        val trace = Logging.getRecentLogs().filterIsInstance<LogEntry.SseTraceLog>().single()
        assertEquals(reason, trace.endReason)
    }

    private suspend fun stream(
        body: String,
        status: Int = 200,
        onRequest: () -> Unit = {},
    ): Flow<StreamChunk> {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls += chain.call()
            onRequest()
            val type = if (status == 200) "text/event-stream" else "application/json"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").body(body.toResponseBody(type.toMediaType())).build()
        }.build()
        val messages = listOf(UIMessage.user("hi"))
        fun params(id: String) = TextGenerationParams(model = Model(modelId = id))
        val openAI = ProviderSetting.OpenAI(apiKey = "test", useResponseApi = api == Api.RESPONSES)
        return when (api) {
            Api.CHAT -> ChatCompletionsAPI(client, KeyRoulette.default())
                .streamText(openAI, messages, params("gpt-4o"))
            Api.RESPONSES -> ResponseAPI(client).streamText(openAI, messages, params("gpt-5"))
            Api.CLAUDE -> ClaudeProvider(client).streamText(
                ProviderSetting.Claude(apiKey = "test"), messages, params("claude-sonnet-4-5"),
            )
            Api.GEMINI -> GoogleProvider(client).streamText(
                ProviderSetting.Google(apiKey = "test", useInteractionsApi = false),
                messages, params("gemini-2.5-flash"),
            )
            Api.INTERACTIONS -> InteractionsAPI(client) { _, request -> request }.streamText(
                ProviderSetting.Google(
                    vertexAI = true, useServiceAccount = true, projectId = "test", location = "global",
                    serviceAccountEmail = "test@example.invalid",
                ),
                messages, params("gemini-4-hydrogen"),
            )
        }
    }

    private fun events(complete: Boolean): String = buildString {
        fun emit(data: String) { append("data: $data\n\n") }
        if (api == Api.CLAUDE) {
            emit("""{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""")
        }
        for (text in listOf("A", "B")) {
            emit(when (api) {
                Api.CHAT -> """{"id":"m","model":"m","choices":[{"index":0,"delta":{"content":"$text"}}]}"""
                Api.RESPONSES -> """{"type":"response.output_text.delta","item_id":"m","delta":"$text"}"""
                Api.CLAUDE ->
                    """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"$text"}}"""
                Api.GEMINI -> """{"candidates":[{"content":{"role":"model","parts":[{"text":"$text"}]}}]}"""
                Api.INTERACTIONS -> """{"event_type":"step.delta","index":0,"delta":{"type":"text","text":"$text"}}"""
            })
        }
        if (complete) {
            emit(when (api) {
                Api.CHAT -> "[DONE]"
                Api.RESPONSES -> """{"type":"response.completed","response":{"id":"r","status":"completed"}}"""
                Api.CLAUDE -> """{"type":"message_stop"}"""
                Api.GEMINI -> """{"candidates":[{"finishReason":"STOP"}]}"""
                Api.INTERACTIONS -> """{"event_type":"interaction.completed","interaction":{"status":"completed"}}"""
            })
        }
    }

    private fun assertTranscript(complete: Boolean) = runBlocking {
        val chunks = withTimeout(10_000) { stream(events(complete)).toList() }
        val transcript = chunks.mapNotNull { chunk ->
            when (chunk) {
                is StreamChunk.TextDelta -> chunk.text
                is StreamChunk.Finish -> "<finish>"
                else -> null
            }
        }
        val expected = if (complete) listOf("A", "B", "<finish>") else listOf("A", "B")
        assertEquals(expected, transcript)
        assertEquals(1, calls.size)
    }

    @Test fun explicitEndFollowsBothDeltasExactlyOnce() = assertTranscript(complete = true)

    @Test
    fun bareCloseDoesNotInventFinish() {
        enableTrace()
        assertTranscript(complete = false)
        assertTrace("closed")
    }

    @Test
    fun httpFailureKeepsStatusAndDoesNotReplay() = runBlocking {
        enableTrace()
        val chunks = mutableListOf<StreamChunk>()
        val error = runCatching {
            withTimeout(10_000) { stream("""{"error":{"message":"busy"}}""", 429).toList(chunks) }
        }.exceptionOrNull()
        if (api == Api.INTERACTIONS) {
            assertEquals(429, (error as InteractionsRequestException).code)
        } else {
            assertEquals(429, (error as HttpException).statusCode)
        }
        assertTrue(error.message.orEmpty().contains("busy"))
        assertTrue(chunks.isEmpty())
        assertTrace("failed")
        assertEquals(1, calls.size)
    }

    @Test
    fun cancellingCollectorCancelsOutstandingRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        try {
            withTimeout(10_000) {
                val collector = launch {
                    stream("") {
                        started.complete(Unit)
                        release.await(15, TimeUnit.SECONDS)
                    }.collect()
                }
                started.await()
                collector.cancelAndJoin()
                assertTrue(calls.single().isCanceled())
            }
        } finally {
            release.countDown()
        }
    }
}
