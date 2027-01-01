package app.androidrik.rikkahub.data.scheduled

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.datetime.toJavaLocalDate
import kotlin.uuid.Uuid

internal data class FollowUpSuggestion(val replyId: Uuid, val draft: ChatFollowUpDraft)

/** No second model call. Consider only one unambiguous commitment in the immediately preceding user turn. */
internal fun Conversation.suggestFollowUp(
    assistant: Assistant,
    now: ZonedDateTime = ZonedDateTime.now(),
): FollowUpSuggestion? {
    if (!assistant.suggestFollowUps || assistant.pureRequest || !canDraftFollowUp(assistant)) return null
    val path = currentMessages
    val reply = path.lastOrNull() ?: return null
    if (reply.role != MessageRole.ASSISTANT || reply.followUpText().isBlank() || reply.finishIncomplete ||
        reply.isExternalNotice || isContentFilterTruncation(reply.finishReason) ||
        isOutputLimitTruncation(reply.finishReason) || reply.finishedAt == null
    ) return null
    val userIndex = path.indexOfLast { it.role == MessageRole.USER }
    if (userIndex < 0 || path.subList(userIndex, path.size).any { message ->
            message.isExternalNotice || message.isSynthetic ||
                message.annotations.any { it is UIMessageAnnotation.ScheduledTrigger }
        }
    ) return null
    val message = path[userIndex]
    val text = message.followUpText()
    if (text.length !in 4..240 || refusal.containsMatchIn(text) || !commitment.containsMatchIn(text)) return null
    val date = proposedDate(text, message.createdAt.date.toJavaLocalDate()) ?: return null
    val at = date.atTime(18, 0).atZone(now.zone)
    if (!at.isAfter(now)) return null
    val draft = followUpDraft(assistant, message, now) ?: return null
    return FollowUpSuggestion(reply.id, draft.copy(runAt = at.toInstant().toEpochMilli()))
}

private val refusal = Regex(
    "不想|不要|不必|不用|无需|無需|取消|不去|不再|不会|不會|不打算|不参加|不參加|改期|已經|已经|如果|假如|[?？]|" +
        "not |never |cancel|don['’]t|won['’]t|already|if ", RegexOption.IGNORE_CASE,
)
private val commitment = Regex(
    "我(们|們)?(准备|準備|打算|计划|計劃|将|將|有|要|得|会|會)|我要|约好|約好|" +
        "\\bI(?:['’]ll| will| have| plan to|['’]m going to)\\b", RegexOption.IGNORE_CASE,
)
private val dates = Regex("明天|明晚|后天|後天|(?:下|本|这|這)?[周週][一二三四五六日天]|\\btomorrow\\b", RegexOption.IGNORE_CASE)

private fun proposedDate(text: String, today: LocalDate): LocalDate? {
    val label = dates.findAll(text).singleOrNull()?.value ?: return null
    return when (label.lowercase()) {
        "明天", "tomorrow" -> today.plusDays(1)
        "明晚", "后天", "後天" -> today.plusDays(2)
        else -> {
            val day = DayOfWeek.of(1 + "一二三四五六日".indexOf(label.last()).let { if (it < 0) 6 else it })
            when (label.first()) {
                '下' -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1).with(day)
                '周', '週' -> today.with(TemporalAdjusters.nextOrSame(day))
                else -> today.with(day)
            }
        }
    }
}
