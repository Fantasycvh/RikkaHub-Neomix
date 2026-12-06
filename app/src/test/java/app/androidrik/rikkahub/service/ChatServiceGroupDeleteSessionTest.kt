package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.ui.pages.chat.resolveGroupDeleteConfirmTitle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatServiceGroupDeleteSessionTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `drain and reset session releases queued local attachments and clears zombie group state`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val memberA = Uuid.random()
        val memberB = Uuid.random()
        val groupConfig = GroupChatConfig(
            members = listOf(GroupChatMember(memberA, "A"), GroupChatMember(memberB, "B")),
        )
        val sharedFileUrl = "file:///data/user/0/app/files/upload/in-history-and-queue.png"
        val queuedOnlyUrl = "file:///data/user/0/app/files/upload/queued-only.png"
        val initial = Conversation.ofId(Uuid.random(), memberA).copy(
            title = "Group to delete",
            upstreamConfig = UpstreamConversationConfig(groupChat = groupConfig),
            messageNodes = listOf(
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Image(sharedFileUrl)),
                ).toMessageNode()
            ),
        )
        val session = ConversationSession(
            id = initial.id,
            initial = initial,
            scope = scope,
            onIdle = {},
        )
        val waiter = CompletableDeferred<String?>()
        session.messageQueue.enqueue(
            parts = listOf(
                UIMessagePart.Image(sharedFileUrl),
                UIMessagePart.Image(queuedOnlyUrl),
            ),
            reply = waiter,
        )

        val drained = drainSessionForDeletion(session)
        assertEquals(1, drained.size)
        assertTrue(session.messageQueue.state.value.paused)
        assertTrue(session.messageQueue.state.value.messages.isEmpty())
        assertTrue(waiter.isCompleted)
        assertNull(waiter.getCompleted())

        // Resetting in-memory session state removes stale groupChat and messageNodes so queued attachment
        // GC no longer treats the deleted session's history as an active reference.
        resetDeletedSessionState(session, memberA)
        assertNull(session.state.value.groupChat)
        assertTrue(session.state.value.messageNodes.isEmpty())
        assertTrue(session.state.value.newConversation)

        val unused = unreferencedQueuedAttachmentUrls(
            previous = drained.single(),
            conversations = listOf(session.state.value),
            pendingMessages = session.messageQueue.state.value.messages,
        )
        assertEquals(setOf(sharedFileUrl, queuedOnlyUrl), unused)
    }

    @Test
    fun `resolveGroupDeleteConfirmTitle prefers edited non-blank title then initialTitle then fallback`() {
        assertEquals(
            "新群名",
            resolveGroupDeleteConfirmTitle(editedTitle = "  新群名 ", initialTitle = "旧群名", fallbackUnnamed = "未命名群聊"),
        )
        assertEquals(
            "旧群名",
            resolveGroupDeleteConfirmTitle(editedTitle = "   ", initialTitle = " 旧群名 ", fallbackUnnamed = "未命名群聊"),
        )
        assertEquals(
            "未命名群聊",
            resolveGroupDeleteConfirmTitle(editedTitle = "", initialTitle = "  ", fallbackUnnamed = "未命名群聊"),
        )
    }
}
