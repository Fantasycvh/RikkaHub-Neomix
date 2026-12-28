package app.androidrik.common.http.sse

import app.androidrik.common.http.SseEvent
import app.androidrik.common.http.sseFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SseFlowRegressionTest {
    private val request = Request.Builder().url("https://example.test/stream").build()

    private fun stream(text: String, fail: Boolean = false, closed: CountDownLatch? = null) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val input = object : ForwardingSource(Buffer().writeUtf8(text)) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val count = super.read(sink, minOf(1L, byteCount))
                    if (count == -1L && fail) throw IOException("disconnected")
                    return count
                }
                override fun close() {
                    super.close()
                    closed?.countDown()
                }
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_2).code(200).message("")
                .body(input.buffer().asResponseBody()).build()
        }.build().sseFlow(request)

    private val burst = (1..1024).joinToString("") { "data: $it\n\n" }

    @Test fun seededLineEndingMatrixFromReview() {
        val random = java.util.Random(20261228)
        val endings = listOf("\n", "\r\n", "\r")
        val prefixes = listOf("", "id: i", "event: t", "retry: 5", ": ok")
        repeat(12_000) { index ->
            val end = endings[random.nextInt(endings.size)]
            val prefix = prefixes[random.nextInt(prefixes.size)]
            val input = Buffer()
            if (prefix.isNotEmpty()) input.writeUtf8(prefix + end)
            input.writeUtf8("data: $index$end$end")
            val events = mutableListOf<SseEvent.Event>()
            val reader = ServerSentEventReader(input, object : ServerSentEventReader.Callback {
                override fun onRetryChange(timeMs: Long) { assertEquals(5L, timeMs) }
                override fun onEvent(id: String?, type: String?, data: String) {
                    events += SseEvent.Event(id, type, data)
                }
            })
            while (reader.processNextEvent()) Unit
            assertEquals(SseEvent.Event("i".takeIf { prefix == "id: i" },
                "t".takeIf { prefix == "event: t" }, index.toString()), events.single())
        }
    }

    @Test fun slowCollectorGetsEveryEventAndExactlyOneClose() = runBlocking {
        val events = withTimeout(10_000L) {
            stream(burst).onEach { if (it == SseEvent.Open) delay(200) }.toList()
        }
        assertEquals(SseEvent.Open, events.first())
        assertEquals((1..1024).map { it.toString() }, events.filterIsInstance<SseEvent.Event>().map { it.data })
        assertEquals(SseEvent.Closed, events.last())
        assertEquals(1026, events.size)
    }

    @Test fun cancellationUnblocksReaderAndClosesBody() = runBlocking {
        val closed = CountDownLatch(1)
        withTimeout(5000) { stream(burst, closed = closed).onEach { delay(100) }.take(1).toList() }
        assertTrue(closed.await(3, TimeUnit.SECONDS))
    }

    @Test fun disconnectDeliversBufferedEventsThenFailure() = runBlocking {
        val events = mutableListOf<SseEvent>()
        val failure = runCatching {
            withTimeout(5000) {
                stream(burst, fail = true).onEach { if (it == SseEvent.Open) delay(150) }.toList(events)
            }
        }.exceptionOrNull()
        assertEquals("disconnected", failure?.message)
        assertEquals(1024, events.filterIsInstance<SseEvent.Event>().size)
        assertTrue(events.last() is SseEvent.Failure)
        assertFalse(SseEvent.Closed in events)
    }

    @Test fun byteChunksBomIdOnlyBlockAndAllLineEndings() = runBlocking {
        for (end in listOf("\r", "\n", "\r\n")) {
            val body = "\uFEFFid: i\n\nretry: 50\nevent: t\ndata: 中\ndata: 文\n\nid:\ndata: z\n\ndata: hi"
                .replace("\n", end)
            assertEquals(listOf(SseEvent.Open, SseEvent.Event("i", "t", "中\n文"),
                SseEvent.Event(null, null, "z"), SseEvent.Closed), stream(body).toList())
        }
        assertEquals(listOf(SseEvent.Open, SseEvent.Closed), stream("data: hi").toList())
    }
}
