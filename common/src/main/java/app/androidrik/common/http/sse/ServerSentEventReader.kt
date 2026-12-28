/*
 * Copyright (C) 2018 Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// Adapted from okhttp-sse 5.5.0. Handle all SSE line endings, BOM and persistent event IDs.
package app.androidrik.common.http.sse

import okio.BufferedSource
import okio.ByteString.Companion.encodeUtf8
import okio.Options
import java.io.IOException
import java.net.ProtocolException

internal class ServerSentEventReader(
    private val source: BufferedSource,
    private val callback: Callback,
    private val maxLineBytes: Long = 16L * 1024 * 1024,
    private val maxEventBytes: Long = 32L * 1024 * 1024,
    private val maxEvents: Int = 1_000_000,
) {
    private var lastId: String? = null

    interface Callback {
        fun onEvent(
            id: String?,
            type: String?,
            data: String,
        )

        fun onRetryChange(timeMs: Long)
    }

    private var eventCount = 0
    private var firstLine = true
    private var skipLf = false

    // Search only bytes already buffered, requesting one more chunk at a time. An unbounded
    // BufferedSource.indexOfElement would retain the whole response if no delimiter arrived.
    private fun nextLineLength(): Long {
        var scanned = 0L
        while (source.request(scanned + 1)) {
            val length = source.buffer.indexOfElement(CRLF, scanned)
            if (length in 0..maxLineBytes) return length
            scanned = source.buffer.size
            if (scanned > maxLineBytes) throw ProtocolException("SSE line exceeds byte limit")
        }
        return -1L
    }

    /** Only a blank line dispatches an event. Discard an unterminated final block at EOF. */
    @Throws(IOException::class)
    fun processNextEvent(): Boolean {
        if (firstLine) {
            firstLine = false
            source.skipBom()
        }
        var type: String? = null
        val data = StringBuilder()
        var dataBytes = 0L
        while (true) {
            // CR terminates the line immediately, even if the peer pauses before sending LF.
            if (skipLf && source.request(1) && source.buffer[0] == LF) source.skip(1)
            val length = nextLineLength()
            if (length < 0) return false
            val line = source.readUtf8(length)
            skipLf = source.readByte() == CR
            if (line.isEmpty()) {
                if (data.isNotEmpty()) {
                    if (eventCount++ >= maxEvents) throw ProtocolException("SSE event count exceeds limit")
                    data.setLength(data.length - 1)
                    callback.onEvent(lastId, type, data.toString())
                }
                return true
            }
            if (line.startsWith(':')) continue
            val field = line.substringBefore(':')
            val value = line.substringAfter(':', "").removePrefix(" ")
            when (field) {
                "data" -> {
                    // Field prefix is ASCII. Count original bytes and the newlines between values.
                    val prefixBytes = if (line.startsWith("data: ")) 6 else if (line.startsWith("data:")) 5 else 4
                    val added = length - prefixBytes + if (data.isEmpty()) 0 else 1
                    if (added > maxEventBytes - dataBytes) throw ProtocolException("SSE event exceeds byte limit")
                    dataBytes += added
                    data.append(value).append('\n')
                }
                "id" -> if ('\u0000' !in value) lastId = value.ifEmpty { null }
                "event" -> type = value.ifEmpty { null }
                "retry" -> if (value.all { it in '0'..'9' }) value.toLongOrNull()?.let(callback::onRetryChange)
            }
        }
    }

    companion object {
        private val CR = '\r'.code.toByte()
        private val LF = '\n'.code.toByte()
        private val CRLF = "\r\n".encodeUtf8()
        private val BOM = "\uFEFF".encodeUtf8()
        private val prefixes = Options.of(
            *(listOf(":") + listOf("data", "id", "event", "retry").flatMap { field ->
                listOf("$field:", "$field\r", "$field\n")
            }).map { it.encodeUtf8() }.toTypedArray(),
        )

        private fun BufferedSource.skipBom() {
            if (rangeEquals(0L, BOM)) skip(BOM.size.toLong())
        }

        /** Probe a bounded prefix without consuming the first event or an error body. */
        fun looksLikeEventStream(source: BufferedSource): Boolean = source.peek().use { preview ->
            preview.skipBom()
            // Count bytes, including both bytes of CRLF, independent of the number of blank lines.
            repeat(8 * 1024) {
                if (!preview.request(1)) return false
                when (preview.buffer[0]) {
                    CR, LF -> preview.skip(1)
                    else -> return preview.select(prefixes) != -1
                }
            }
            false
        }
    }
}
