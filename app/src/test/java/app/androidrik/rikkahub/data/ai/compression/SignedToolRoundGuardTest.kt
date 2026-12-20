package app.androidrik.rikkahub.data.ai.compression

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.ClaudeReasoningMetadata
import app.androidrik.ai.ui.GoogleInteractionsMetadata
import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.StreamChunkHandler
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.handleTextGenerationResult
import app.androidrik.ai.ui.toMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 签名工具回合锁定压缩（Eta `SignedToolContext` 移植）的纯逻辑守卫：
 * 只锁「最新 assistant 消息带工具调用且带签名」，纯文本收尾/已收尾的旧工具消息一律放行。
 */
class SignedToolRoundGuardTest {

    private fun toolPart(metadata: kotlinx.serialization.json.JsonObject? = null, executed: Boolean = false) =
        UIMessagePart.Tool(
            toolCallId = "toolu_1",
            toolName = "device_info",
            input = "{}",
            output = if (executed) listOf(UIMessagePart.Text("ok")) else emptyList(),
            metadata = metadata,
        )

    private fun assistant(vararg parts: UIMessagePart) =
        UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList())

    private fun user(text: String) = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text(text)))

    @Test
    fun `anthropic signed thinking with tool call is locked`() {
        val messages = listOf(
            user("查一下设备"),
            assistant(
                UIMessagePart.Reasoning(
                    "think",
                    metadata = ClaudeReasoningMetadata(signature = "SIG").toMetadata(),
                ),
                toolPart(),
            ),
        )

        assertEquals(SignedToolKind.ANTHROPIC, pendingSignedToolKind(messages))
        assertEquals("ANTHROPIC_THINKING_CONTEXT_LOCKED", SignedToolKind.ANTHROPIC.code)
    }

    @Test
    fun `anthropic redacted thinking with tool call is locked`() {
        val messages = listOf(
            assistant(
                UIMessagePart.Reasoning(
                    "",
                    metadata = ClaudeReasoningMetadata(redactedData = "ENCRYPTED").toMetadata(),
                ),
                toolPart(),
            ),
        )

        assertEquals(SignedToolKind.ANTHROPIC, pendingSignedToolKind(messages))
    }

    @Test
    fun `gemini thought signature on tool text or reasoning part is locked`() {
        val meta = GoogleThoughtMetadata(thoughtSignature = "GSIG").toMetadata()
        val onTool = listOf(assistant(toolPart(metadata = meta)))
        val onText = listOf(assistant(UIMessagePart.Text("hi", metadata = meta), toolPart()))
        val onReasoning = listOf(
            assistant(UIMessagePart.Reasoning("t", metadata = meta), toolPart()),
        )

        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(onTool))
        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(onText))
        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(onReasoning))
    }

    @Test
    fun `gemini interactions signature on tool part is locked`() {
        val messages = listOf(
            assistant(toolPart(metadata = GoogleInteractionsMetadata(signature = "ISIG").toMetadata())),
        )

        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(messages))
        assertEquals("GEMINI_THINKING_CONTEXT_LOCKED", SignedToolKind.GEMINI.code)
    }

    @Test
    fun `unsigned tool round is not locked`() {
        val messages = listOf(
            assistant(
                UIMessagePart.Reasoning("plain thinking"),
                toolPart(),
            ),
        )

        assertNull(pendingSignedToolKind(messages))
    }

    @Test
    fun `signed final answer without tool call is not locked`() {
        val messages = listOf(
            assistant(
                UIMessagePart.Reasoning(
                    "think",
                    metadata = ClaudeReasoningMetadata(signature = "SIG").toMetadata(),
                ),
                UIMessagePart.Text("answer"),
            ),
        )

        assertNull(pendingSignedToolKind(messages))
    }

    @Test
    fun `older signed tool round followed by a new assistant answer is not locked`() {
        val messages = listOf(
            user("first"),
            assistant(
                UIMessagePart.Reasoning(
                    "think",
                    metadata = ClaudeReasoningMetadata(signature = "OLD").toMetadata(),
                ),
                toolPart(executed = true),
            ),
            user("second"),
            assistant(UIMessagePart.Text("plain follow-up answer")),
        )

        assertNull(pendingSignedToolKind(messages))
    }

    @Test
    fun `executed signed tool round remains locked until next assistant response`() {
        val messages = listOf(
            user("run tool"),
            assistant(
                UIMessagePart.Reasoning(
                    "think",
                    metadata = ClaudeReasoningMetadata(signature = "SIG").toMetadata(),
                ),
                toolPart(executed = true),
            ),
        )

        assertEquals(SignedToolKind.ANTHROPIC, pendingSignedToolKind(messages))
    }

    @Test
    fun `streamed answer merged into the signed tool message unlocks compression`() {
        val prior = assistant(
            UIMessagePart.Reasoning("think", metadata = ClaudeReasoningMetadata(signature = "SIG").toMetadata()),
            toolPart(executed = true),
        )
        val stream = StreamChunkHandler()
        val messages = listOf(
            StreamChunk.TextStart("final"),
            StreamChunk.TextDelta("final", "Done"),
            StreamChunk.TextEnd("final"),
            StreamChunk.Finish("stop"),
        ).fold(listOf(prior), stream::handle)

        assertEquals(prior.id, messages.single().id)
        assertNull(pendingSignedToolKind(messages))
    }

    @Test
    fun `non-streamed media after the last executed Gemini tool unlocks compression`() {
        val meta = GoogleThoughtMetadata(thoughtSignature = "GSIG").toMetadata()
        val prior = assistant(toolPart(metadata = meta, executed = true))
        val messages = listOf(prior).handleTextGenerationResult(
            TextGenerationResult(message = assistant(UIMessagePart.Image(url = "https://example.org/image.png"))),
        )

        assertEquals(prior.id, messages.single().id)
        assertNull(pendingSignedToolKind(messages))
    }

    @Test
    fun `intermediate text and non-answer parts do not unlock a later tool round`() {
        val meta = GoogleInteractionsMetadata(signature = "ISIG").toMetadata()
        val first = toolPart(metadata = meta, executed = true)
        val second = toolPart(executed = true).copy(toolCallId = "toolu_2")
        val message = assistant(
            first, UIMessagePart.Text("Checking again"), second,
            UIMessagePart.Reasoning("thinking"), UIMessagePart.Text("  "), UIMessagePart.Notice("n", "done"),
        )

        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(listOf(message)))
    }

    @Test
    fun `trailing text does not unlock pending tools or an explicit tool stop`() {
        val meta = GoogleThoughtMetadata(thoughtSignature = "GSIG").toMetadata()
        val pending = toolPart(metadata = meta)
        val executed = toolPart(executed = true).copy(toolCallId = "toolu_2")
        val text = UIMessagePart.Text("Checking")
        val toolStop = assistant(pending.copy(output = executed.output), text).copy(finishReason = "tool_use")

        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(listOf(assistant(pending, executed, text))))
        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(listOf(toolStop)))
    }

    @Test
    fun `trailing user message still scans the latest assistant turn`() {
        val messages = listOf(
            assistant(
                UIMessagePart.Reasoning(
                    "think",
                    metadata = ClaudeReasoningMetadata(signature = "SIG").toMetadata(),
                ),
                toolPart(),
            ),
            user("补充一句"),
        )

        assertEquals(SignedToolKind.ANTHROPIC, pendingSignedToolKind(messages))
    }
}
