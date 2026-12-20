package app.androidrik.rikkahub.data.ai.compression

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ClaudeReasoningMetadata
import app.androidrik.ai.ui.GoogleInteractionsMetadata
import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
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
