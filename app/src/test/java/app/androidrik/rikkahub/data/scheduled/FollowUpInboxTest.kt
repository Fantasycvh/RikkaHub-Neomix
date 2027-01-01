package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import kotlin.uuid.Uuid

class FollowUpInboxTest {
    private val at = ZonedDateTime.parse("2027-01-02T14:00:00+08:00")
    private val now = at.toInstant().toEpochMilli()
    private val time = LocalDateTime.parse("2027-01-02T14:00:00")
    private val assistant = Assistant(enableMemory = true, suggestFollowUps = true)
    private val text = "下周三我要参加面试，希望这次能顺利一点。"
    private val user = UIMessage.user(text).copy(createdAt = time)
    private val reply = UIMessage.assistant("祝你顺利！").copy(finishedAt = time)
    private val first = MessageNode.of(user)
    private val second = MessageNode.of(reply)
    private val chat = Conversation(assistantId = assistant.id, messageNodes = listOf(first, second))
    private val suggestion = checkNotNull(chat.suggestFollowUp(assistant, at))
    private val ref = suggestion.reference()

    @Test fun onlyVersionedReferencesAndDeliveryTimeSurviveRestart() {
        val encoded = Json.encodeToString(listOf(ref))
        assertFalse(encoded.contains(text))
        assertFalse(encoded.contains("祝你顺利"))
        assertFalse(encoded.contains("topic"))
        val restored = Json.decodeFromString<List<PendingFollowUpRef>>(encoded).single()
        assertEquals(suggestion, restored.resolve(chat, assistant, now))
        val later = chat.copy(messageNodes = chat.messageNodes + MessageNode.of(UIMessage.user("谢谢")))
        assertEquals(suggestion, restored.resolve(later, assistant, now))
        assertNull(restored.resolve(chat, assistant, ref.runAt))
    }

    @Test fun noDisplayOrConfirmationAfterAssistantOrStoreChanges() {
        assertNull(ref.resolve(chat, null, now))
        for (changed in listOf(
            assistant.copy(id = Uuid.random()), assistant.copy(suggestFollowUps = false),
            assistant.copy(enableMemory = false), assistant.copy(pureRequest = true),
            assistant.copy(enabled = false), assistant.copy(useGlobalMemory = true),
        )) {
            assertNull(ref.resolve(chat, changed, now))
            assertFalse(suggestion.draft.stillValid(chat, changed))
        }
        val manual = checkNotNull(chat.followUpDraft(assistant, user, at))
        assertTrue(manual.stillValid(chat, assistant.copy(suggestFollowUps = false)))
    }

    @Test fun sourceMustBeVisibleAndBothTurnVersionsMustStillMatch() {
        val edited = UIMessage.user("改期了").copy(id = user.id)
        val revised = UIMessage.assistant("新回复").copy(id = reply.id, finishedAt = time)
        val other = UIMessage.assistant("切换版本").copy(finishedAt = time)
        val members = listOf(GroupChatMember(assistant.id, "A"), GroupChatMember(Uuid.random(), "B"))
        assertNull(ref.resolve(null, assistant, now))
        for (changed in listOf(
            chat.copy(id = Uuid.random()), chat.copy(assistantId = Uuid.random()),
            chat.copy(memoryDisabled = true), chat.copy(hidden = true),
            chat.copy(upstreamConfig = UpstreamConversationConfig(groupChat = GroupChatConfig(members))),
            chat.copy(messageNodes = listOf(second)),
            chat.copy(messageNodes = listOf(first)),
            chat.copy(messageNodes = listOf(first.copy(messages = listOf(edited)), second)),
            chat.copy(messageNodes = listOf(first, second.copy(messages = listOf(revised)))),
            chat.copy(messageNodes = listOf(first, second.copy(messages = listOf(reply, other), selectIndex = 1))),
        )) {
            assertNull(ref.resolve(changed, assistant, now))
            assertFalse(suggestion.draft.stillValid(changed, assistant))
        }
    }

    @Test fun regenerationsReplaceTheSameTurnWithoutOverwritingAnotherConversation() {
        val elsewhere = ref.copy(source = ref.source.copy(conversationId = Uuid.random()))
        val newer = ref.copy(reply = ref.reply.copy(messageId = Uuid.random()))
        val current = newer.prependTo(ref.prependTo(listOf(elsewhere)))
        assertEquals(listOf(newer, elsewhere), current)
        assertEquals(current, newer.prependTo(current))
        assertEquals(current, current - ref) // stale ignore cannot remove a newer suggestion
        val many = List(32) { ref.copy(source = ref.source.copy(nodeId = Uuid.random())) }
        assertEquals(listOf(ref) + many.take(31), ref.prependTo(many))
    }
}
