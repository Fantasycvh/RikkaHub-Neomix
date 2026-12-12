package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `applyToolOutput` 的回填契约：结果只落到它所属的那一条调用上。
 *
 * 部分中转每一轮都从 `call_0` 重新编号，同一条助手消息里会有同 id 的多次调用；
 * 按 id 替换全部同名分片会把上一轮已执行的结果一并改掉（L3Hub `341e077c5` 同族）。
 */
class ToolCallIdReuseTest {

    private fun tool(input: String, vararg outputs: String) = UIMessagePart.Tool(
        toolCallId = "call_0",
        toolName = "workspace_read_file",
        input = input,
        output = outputs.map { UIMessagePart.Text(it) },
    )

    private fun messages(vararg tools: UIMessagePart.Tool) = listOf(
        UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("继续"))),
        UIMessage(role = MessageRole.ASSISTANT, parts = tools.toList()),
    )

    @Test
    fun `回填结果只替换所属的那一条调用`() {
        val old = tool("""{"path":"a"}""", "A 的结果")
        val open = tool("""{"path":"b"}""")
        val result = open.copy(output = listOf(UIMessagePart.Text("B 的结果")))

        val updated = applyToolOutput(messages(old, open), result).last().parts

        assertEquals(listOf(old, result), updated)
    }

    @Test
    fun `调用已经执行过时结果补写到最近一条同 id 调用上`() {
        val old = tool("""{"path":"a"}""", "A 的结果")
        val latest = tool("""{"path":"b"}""", "B 的结果")
        val result = latest.copy(output = listOf(UIMessagePart.Text("B 的更正结果")))

        val updated = applyToolOutput(messages(old, latest), result).last().parts

        assertEquals(listOf(old, result), updated)
    }

    @Test
    fun `id 对不上时分片不变`() {
        val old = tool("""{"path":"a"}""", "A 的结果")
        val stray = old.copy(toolCallId = "call_other")

        val updated = applyToolOutput(messages(old), stray).last().parts

        assertEquals(listOf(old), updated)
    }
}
