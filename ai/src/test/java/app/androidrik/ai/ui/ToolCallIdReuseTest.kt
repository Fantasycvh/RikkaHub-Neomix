package app.androidrik.ai.ui

import app.androidrik.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 同 id 多次调用的隔离契约（L3Hub `341e077c5` 同族）。
 *
 * 协议 ID 不是本地地址：部分中转与本地推理服务每一轮都从 `call_0` 重新编号，同一条助手消息里
 * 会出现同 id 的多次调用。已执行（带结果）的分片是定稿，新调用的参数片段与结果不能落到它上面。
 */
class ToolCallIdReuseTest {

    private fun executed(id: String, name: String, input: String, result: String) = UIMessagePart.Tool(
        toolCallId = id,
        toolName = name,
        input = input,
        output = listOf(UIMessagePart.Text(result)),
    )

    private fun assistant(vararg parts: UIMessagePart) =
        UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList())

    private fun List<UIMessage>.tools() = last().parts.filterIsInstance<UIMessagePart.Tool>()

    @Test
    fun `非流式合并：同 id 的新调用另起一条，旧调用原样保留`() {
        val old = executed("call_0", "workspace_read_file", """{"path":"a"}""", "A 的结果")
        val merged = assistant(old).mergeDelta(
            assistant(UIMessagePart.Tool("call_0", "workspace_shell", """{"command":"ls"}""")),
        )

        val tools = merged.parts.filterIsInstance<UIMessagePart.Tool>()
        assertEquals(2, tools.size)
        assertEquals(old, tools[0])
        assertEquals("workspace_shell", tools[1].toolName)
        assertEquals("""{"command":"ls"}""", tools[1].input)
        assertTrue(tools[1].output.isEmpty())
    }

    @Test
    fun `非流式合并：未执行的调用照常拼接片段`() {
        val open = UIMessagePart.Tool("call_1", "workspace_read_", """{"pa""")
        val merged = assistant(open).mergeDelta(
            assistant(UIMessagePart.Tool("call_1", "file", """th":"a"}""")),
        )

        val tool = merged.parts.filterIsInstance<UIMessagePart.Tool>().single()
        assertEquals("workspace_read_file", tool.toolName)
        assertEquals("""{"path":"a"}""", tool.input)
    }

    @Test
    fun `非流式合并：已执行分片收到相同结果仍然幂等去重`() {
        // Responses API 在 output_item.added / done 各带一份完整结果，这条去重路径不能被防御逻辑挡掉
        val old = executed("call_1", "workspace_read_file", "{}", "R")
        val again = UIMessagePart.Tool("call_1", "", "", output = listOf(UIMessagePart.Text("R")))
        val merged = assistant(old).mergeDelta(assistant(again))

        val tool = merged.parts.filterIsInstance<UIMessagePart.Tool>().single()
        assertEquals(1, tool.output.size)
    }

    @Test
    fun `非流式合并：无 id 的片段跟在已执行的工具后面时另起一条`() {
        val old = executed("", "workspace_read_file", "{}", "R")
        val merged = assistant(old).mergeDelta(
            assistant(UIMessagePart.Tool("", "workspace_shell", """{"x":1}""")),
        )

        assertEquals(2, merged.parts.size)
        assertEquals(old, merged.parts[0])
    }

    @Test
    fun `流式：上一轮已执行的同 id 调用不被新一轮的参数与结果改写`() {
        val old = executed("call_0", "workspace_read_file", """{"path":"a"}""", "A 的结果")
        val handler = StreamChunkHandler()
        var messages = listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("继续"))),
            assistant(old),
        )

        messages = handler.handle(messages, StreamChunk.ToolCallStart("call_0", "workspace_shell"))
        messages = handler.handle(messages, StreamChunk.ToolCallDelta("call_0", inputDelta = """{"command":"ls"}"""))
        messages = handler.handle(messages, StreamChunk.ToolCallEnd("call_0"))
        messages = handler.handle(messages, StreamChunk.ToolCallOutput("call_0", "B 的结果"))

        val tools = messages.tools()
        assertEquals(2, tools.size)
        assertEquals(old, tools[0])
        assertEquals("workspace_shell", tools[1].toolName)
        assertEquals("""{"command":"ls"}""", tools[1].input)
        assertEquals("B 的结果", (tools[1].output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `流式：进行中的同 id 调用不会因为重复的 Start 再起一条`() {
        val open = UIMessagePart.Tool("call_0", "workspace_shell", """{"comma""")
        val handler = StreamChunkHandler()
        var messages = listOf(assistant(open))

        messages = handler.handle(messages, StreamChunk.ToolCallStart("call_0", "workspace_shell"))
        assertEquals(1, messages.last().parts.size)

        messages = handler.handle(messages, StreamChunk.ToolCallDelta("call_0", inputDelta = """nd":"ls"}"""))
        val tool = messages.tools().single()
        assertEquals("workspace_shell", tool.toolName)
        assertEquals("""{"command":"ls"}""", tool.input)
    }

    @Test
    fun `改写目标优先进行中的调用，其次最近一条已执行的`() {
        val parts = listOf(
            executed("c", "a", "{}", "1"),
            UIMessagePart.Tool("c", "b", "{}"),
            executed("c", "x", "{}", "2"),
        )
        assertEquals(1, parts.indexOfToolCallUpdateTarget("c"))

        val allDone = listOf(executed("c", "a", "{}", "1"), executed("c", "x", "{}", "2"))
        assertEquals(1, allDone.indexOfToolCallUpdateTarget("c"))

        assertEquals(-1, listOf(executed("d", "a", "{}", "1")).indexOfToolCallUpdateTarget("c"))
    }
}
