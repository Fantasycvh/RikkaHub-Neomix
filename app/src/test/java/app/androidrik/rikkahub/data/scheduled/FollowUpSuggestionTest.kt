package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import kotlinx.datetime.LocalDateTime
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class FollowUpSuggestionTest {
    private val now = ZonedDateTime.parse("2027-01-02T14:00:00+08:00")
    private val time = LocalDateTime.parse("2027-01-02T14:00:00")
    private val assistant = Assistant(enableMemory = true, suggestFollowUps = true)
    private val reply = UIMessage.assistant("祝你顺利！").copy(finishedAt = time)
    private val sample = "下周三我要参加面试，希望这次能顺利一点。"

    private fun conversation(text: String = sample, answer: UIMessage = reply) = Conversation(
        assistantId = assistant.id,
        messageNodes = listOf(MessageNode.of(UIMessage.user(text).copy(createdAt = time)), MessageNode.of(answer)),
    )

    @Test fun nextWednesdayMeansNextCalendarWeekAndNeverAddsAMessage() {
        val chat = conversation()
        val proposal = checkNotNull(chat.suggestFollowUp(assistant, now))
        assertEquals(reply.id, proposal.replyId)
        assertEquals(chat.currentMessages.first().id, proposal.draft.source.messageId)
        assertEquals(ZonedDateTime.parse("2027-01-06T18:00:00+08:00").toInstant().toEpochMilli(), proposal.draft.runAt)
        assertEquals(2, chat.currentMessages.size)
        assertNull(chat.suggestFollowUp(assistant, now.plusDays(5)))
    }

    @Test fun requiresOptInAndCompletePrivateReply() {
        assertFalse(Assistant().suggestFollowUps)
        assertNull(conversation().suggestFollowUp(assistant.copy(suggestFollowUps = false), now))
        assertNull(conversation().copy(memoryDisabled = true).suggestFollowUp(assistant, now))
        assertNull(conversation(answer = reply.copy(finishIncomplete = true)).suggestFollowUp(assistant, now))
        assertNull(conversation(answer = reply.copy(finishedAt = null)).suggestFollowUp(assistant, now))
        assertNull(conversation(answer = reply.copy(isSynthetic = true)).suggestFollowUp(assistant, now))
    }

    @Test fun declinesAmbiguousCancelledAndUnrelatedTurns() {
        for (text in listOf("明天我要去，后天我要回", "我明天要面试，不用提醒", "明天天气真好", "我要去吗？",
            "我原本明天要面试，已经取消", "我要写代码")) {
            assertNull(text, conversation(text).suggestFollowUp(assistant, now))
        }
        assertNotNull(conversation("I have an interview tomorrow").suggestFollowUp(assistant, now))
    }
}
