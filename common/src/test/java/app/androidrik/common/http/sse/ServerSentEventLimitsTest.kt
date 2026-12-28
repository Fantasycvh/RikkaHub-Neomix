package app.androidrik.common.http.sse

import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ProtocolException

class ServerSentEventLimitsTest : ServerSentEventReader.Callback {
    private val events = mutableListOf<String>()
    override fun onEvent(id: String?, type: String?, data: String) { events += data }
    override fun onRetryChange(timeMs: Long) = Unit

    @Test fun boundedProbeRecognizesBareRetryAndBlankLinesWithoutConsuming() {
        for (newline in listOf("\n", "\r", "\r\n")) for (n in listOf(63, 64, 65)) {
            for (first in listOf("data: ok", "retry")) {
                val text = "\uFEFF" + newline.repeat(n) + first + newline + newline
                val buffer = Buffer().writeUtf8(text)
                assertTrue(ServerSentEventReader.looksLikeEventStream(buffer))
                assertEquals(text, buffer.readUtf8())
            }
        }
        assertFalse(ServerSentEventReader.looksLikeEventStream(Buffer().writeUtf8("\n".repeat(8192) + "data: x")))
    }

    @Test fun utf8LimitsApplyAcrossChunksAndResetAtDispatch() {
        val upstream = Buffer().writeUtf8("data: 中\r\ndata:x\n\ndata: x\n\ndata:y\n\n")
        val source = object : ForwardingSource(upstream) {
            override fun read(sink: Buffer, byteCount: Long) = super.read(sink, minOf(1L, byteCount))
        }.buffer()
        val reader = ServerSentEventReader(source, this, maxLineBytes = 9, maxEventBytes = 5, maxEvents = 2)
        assertTrue(reader.processNextEvent())
        assertTrue(reader.processNextEvent())
        assertEquals(listOf("中\nx", "x"), events)
        assertThrows(ProtocolException::class.java) { reader.processNextEvent() }
        assertEquals(2, events.size)
    }

    @Test fun oversizedLinesAndUnterminatedEventsAreRejected() {
        for (text in listOf("x".repeat(10), "data: 中x\n", "data: 中\ndata:x\n", "data\n".repeat(6))) {
            val reader = ServerSentEventReader(Buffer().writeUtf8(text), this, maxLineBytes = 9, maxEventBytes = 4)
            assertThrows(ProtocolException::class.java) { reader.processNextEvent() }
        }
        assertTrue(events.isEmpty())
    }
}
