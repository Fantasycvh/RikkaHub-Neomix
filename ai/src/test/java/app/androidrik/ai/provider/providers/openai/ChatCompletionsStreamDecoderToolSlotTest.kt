package app.androidrik.ai.provider.providers.openai

import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 并行工具调用共享 stream `index`（或迟到/轮换 vendor id）时的槽位隔离回归。
 * 借鉴 Kelivo `59739c507`，并覆盖 `[DONE]` 无 `finish_reason` 的结束原因补全。
 */
class ChatCompletionsStreamDecoderToolSlotTest {

    private data class ToolCallView(
        val id: String,
        val names: List<String>,
        val arguments: String,
    )

    private fun decodeToToolCalls(chunks: List<StreamChunk>): Map<String, ToolCallView> {
        val names = linkedMapOf<String, MutableList<String>>()
        val args = linkedMapOf<String, StringBuilder>()
        chunks.forEach { chunk ->
            when (chunk) {
                is StreamChunk.ToolCallStart -> {
                    names.getOrPut(chunk.id) { mutableListOf() }.add(chunk.toolName)
                    args.getOrPut(chunk.id) { StringBuilder() }
                }
                is StreamChunk.ToolCallDelta -> {
                    names.getOrPut(chunk.id) { mutableListOf() }
                    if (chunk.toolNameDelta.isNotEmpty()) {
                        names[chunk.id]!!.add(chunk.toolNameDelta)
                    }
                    args.getOrPut(chunk.id) { StringBuilder() }.append(chunk.inputDelta)
                }
                else -> Unit
            }
        }
        return names.mapValues { (id, nameList) ->
            ToolCallView(id = id, names = nameList, arguments = args[id].toString())
        }
    }

    private fun feed(decoder: ChatCompletionsStreamDecoder, lines: List<String>): List<StreamChunk> {
        val out = mutableListOf<StreamChunk>()
        lines.forEach { line ->
            out += decoder.accept(SseEvent(data = """{"id":"resp1","choices":[{"delta":{"tool_calls":[$line]}}]}""")).chunks
        }
        out += decoder.accept(SseEvent(data = "[DONE]")).chunks
        return out
    }

    @Test
    fun `consecutive anonymous calls and vendor ids resembling local ids stay distinct`() {
        val calls = decodeToToolCalls(feed(ChatCompletionsStreamDecoder(), listOf(
            """{"index":0,"function":{"name":"first","arguments":"{}"}}""",
            """{"index":0,"function":{"name":"second","arguments":"{}"}}""",
            """{"index":1,"id":"resp1:tool-0","function":{"name":"third","arguments":"{}"}}""",
        )))
        assertEquals(3, calls.size)
        assertEquals(listOf("first", "second", "third"), calls.values.flatMap { it.names })
        assertTrue(calls.values.all { it.arguments == "{}" })
    }

    @Test
    fun `complete anonymous call followed by a named call gets a fresh slot`() {
        val calls = decodeToToolCalls(feed(ChatCompletionsStreamDecoder(), listOf(
            """{"index":0,"function":{"name":"first","arguments":"{}"}}""",
            """{"index":0,"id":"next","function":{"name":"second","arguments":"{}"}}""",
        )))
        assertEquals(listOf("first", "second"), calls.values.flatMap { it.names })
        assertEquals(listOf("{}", "{}"), calls.values.map { it.arguments })
    }

    @Test
    fun `rotating vendor aliases stay bound even when index is reused`() {
        val calls = decodeToToolCalls(feed(ChatCompletionsStreamDecoder(), listOf(
            """{"index":0,"id":"a","function":{"name":"first","arguments":"{"}}""",
            """{"index":0,"id":"b","function":{"arguments":"\"x\":"}}""",
            """{"index":0,"id":"c","function":{"arguments":"1"}}""",
            """{"index":0,"id":"d","function":{"name":"second","arguments":"{}"}}""",
            """{"index":0,"id":"b","function":{"arguments":"}"}}""",
        )))
        assertEquals("""{"x":1}""", calls.getValue("a").arguments)
        assertEquals("{}", calls.getValue("d").arguments)
    }

    @Test
    fun `parallel tool calls sharing wire index keep separate argument streams`() {
        val decoder = ChatCompletionsStreamDecoder()
        val chunks = feed(
            decoder,
            listOf(
                """{"index":0,"id":"call_A","type":"function","function":{"name":"alpha","arguments":"{\"a\":"}}""",
                """{"index":0,"id":"call_B","type":"function","function":{"name":"beta","arguments":"{\"b\":"}}""",
                """{"index":0,"id":"call_A","function":{"arguments":"1}"}}""",
                """{"index":0,"id":"call_B","function":{"arguments":"2}"}}""",
            ),
        )
        val calls = decodeToToolCalls(chunks)
        assertEquals(setOf("call_A", "call_B"), calls.keys)
        assertEquals("{\"a\":1}", calls.getValue("call_A").arguments)
        assertEquals("{\"b\":2}", calls.getValue("call_B").arguments)
        assertEquals(listOf("alpha"), calls.getValue("call_A").names)
        assertEquals(listOf("beta"), calls.getValue("call_B").names)
    }

    @Test
    fun `sequential shared wire index with idless fragments stays in current slot`() {
        val decoder = ChatCompletionsStreamDecoder()
        val chunks = feed(
            decoder,
            listOf(
                """{"index":0,"id":"call_A","function":{"name":"alpha","arguments":"{\"x\":1}"}}""",
                """{"index":0,"id":"call_B","function":{"name":"beta","arguments":"{\"y\":"}}""",
                """{"index":0,"function":{"arguments":"2}"}}""",
            ),
        )
        val calls = decodeToToolCalls(chunks)
        assertEquals(2, calls.size)
        assertEquals("{\"x\":1}", calls.getValue("call_A").arguments)
        assertEquals("{\"y\":2}", calls.getValue("call_B").arguments)
    }

    @Test
    fun `late arriving vendor id keeps single start event and stable id`() {
        val decoder = ChatCompletionsStreamDecoder()
        val chunks = feed(
            decoder,
            listOf(
                """{"index":0,"function":{"name":"alpha","arguments":"{\"k\":"}}""",
                """{"index":0,"id":"call_LATE","function":{"arguments":"9}"}}""",
            ),
        )
        val starts = chunks.filterIsInstance<StreamChunk.ToolCallStart>()
        assertEquals(1, starts.size)
        val id = starts.single().id
        val calls = decodeToToolCalls(chunks)
        assertEquals("{\"k\":9}", calls.getValue(id).arguments)
        assertTrue(chunks.filterIsInstance<StreamChunk.ToolCallEnd>().single().id == id)
    }

    @Test
    fun `standard distinct wire indices remain independent`() {
        val decoder = ChatCompletionsStreamDecoder()
        val chunks = feed(
            decoder,
            listOf(
                """{"index":0,"id":"call_0","function":{"name":"f0","arguments":"{\"a\":"}}""",
                """{"index":1,"id":"call_1","function":{"name":"f1","arguments":"{\"b\":"}}""",
                """{"index":0,"function":{"arguments":"1}"}}""",
                """{"index":1,"function":{"arguments":"2}"}}""",
            ),
        )
        val calls = decodeToToolCalls(chunks)
        assertEquals("{\"a\":1}", calls.getValue("call_0").arguments)
        assertEquals("{\"b\":2}", calls.getValue("call_1").arguments)
    }

    @Test
    fun `done without finish reason reports stop while bare close stays null`() {
        val doneDecoder = ChatCompletionsStreamDecoder()
        doneDecoder.accept(
            SseEvent(
                data = """{"id":"r","choices":[{"delta":{"content":"hi"}}]}""",
            ),
        )
        val doneChunks = doneDecoder.accept(SseEvent(data = "[DONE]")).chunks
        assertEquals("stop", doneChunks.filterIsInstance<StreamChunk.Finish>().single().finishReason)

        val openDecoder = ChatCompletionsStreamDecoder()
        val finishChunks = openDecoder.onClosed()
        assertEquals(null, finishChunks.filterIsInstance<StreamChunk.Finish>().single().finishReason)
    }
}
