package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** design-longfile-architecture-2026-12-13 P4 · ui/pages/chat/ChatPage.kt */
class ChatSlashCommandPolicyTest {
    @Test
    fun retryChecksGenerationBeforeMissingTargetAndOnlyAsksScopeForDownstreamMessages() {
        val empty = Conversation.ofId(Uuid.random())
        assertEquals(RetryTarget.Generating, empty.retryTarget(true))
        assertEquals(RetryTarget.Missing, empty.retryTarget(false))
        val root = UIMessage.user("first").toMessageNode()
        val leaf = UIMessage.assistant("last").toMessageNode().copy(parentId = root.id)
        val chat = empty.copy(messageNodes = listOf(root, leaf), activeLeafNodeId = leaf.id)
        assertEquals(RetryTarget.Ready(leaf.currentMessage), chat.retryTarget(false))
        assertTrue(chat.requiresRegenerateScope(root.currentMessage))
        assertFalse(chat.requiresRegenerateScope(leaf.currentMessage))
    }

    @Test
    fun onlyIdleAssistantWithoutServerToolsCanContinue() {
        val reply = UIMessage.assistant("answer")
        assertTrue(reply.canContinueReply(false))
        assertFalse(reply.canContinueReply(true))
        assertFalse(UIMessage.user("question").canContinueReply(false))
        assertFalse(null.canContinueReply(false))
        assertFalse(reply.copy(parts = reply.parts + UIMessagePart.ServerTool("id", "name")).canContinueReply(false))
    }

    @Test
    fun stopPrefersRunningGenerationOverCompression() {
        assertEquals(StopTarget.GENERATION, stopTarget(true, true))
        assertEquals(StopTarget.GENERATION, stopTarget(true, false))
        assertEquals(StopTarget.COMPRESSION, stopTarget(false, true))
        assertEquals(StopTarget.NONE, stopTarget(false, false))
    }
}
