package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import kotlin.uuid.Uuid

class ChatFollowUpDraftTest {
    private val assistant = Assistant(enableMemory = true)
    private val user = UIMessage.user("下周三我要参加面试")
    private val node = MessageNode.of(user)
    private val chat = Conversation(assistantId = assistant.id, messageNodes = listOf(node))
    private val now = ZonedDateTime.parse("2027-01-02T14:00:00+08:00")

    @Test fun capturesOnlyVisibleTextAndOrigin() {
        val draft = checkNotNull(chat.followUpDraft(assistant, user, now))
        assertEquals("下周三我要参加面试", draft.topic)
        assertEquals(assistant.id.toString(), draft.storeId)
        assertEquals(user.id, draft.source.messageId)
        assertTrue(draft.stillValid(chat, assistant))
        assertFalse(draft.stillValid(chat.copy(id = Uuid.random()), assistant))
        assertFalse(draft.stillValid(chat.copy(memoryDisabled = true), assistant))
        assertFalse(draft.stillValid(chat, assistant.copy(useGlobalMemory = true)))
        assertFalse(draft.stillValid(chat, assistant.copy(enableMemory = false)))
        val edited = UIMessage.user("改期").copy(id = user.id)
        assertFalse(draft.stillValid(chat.copy(messageNodes = listOf(node.copy(messages = listOf(edited)))), assistant))
    }

    @Test fun neverDerivesWritePermissionFromReadAccessOrHiddenMessages() {
        assertNull(chat.followUpDraft(Assistant(enableMemory = true), user, now))
        assertNull(chat.followUpDraft(assistant.copy(enableMemory = false), user, now))
        assertNull(chat.followUpDraft(assistant, user.copy(isSynthetic = true), now))
        assertNull(chat.followUpDraft(assistant, UIMessage.user("other"), now))
        assertNull(chat.copy(memoryDisabled = true).followUpDraft(assistant, user, now))
    }
}
