package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.data.scheduled.NaturalContact
import app.androidrik.rikkahub.data.scheduled.NaturalStyle
import java.time.LocalDate
import kotlin.uuid.Uuid

internal data class NaturalEditorRequest(val original: ScheduledTaskEntity? = null)

internal fun NaturalStyle.label(): String = when (this) {
    NaturalStyle.GREETING -> "问候"
    NaturalStyle.ENCOURAGEMENT -> "鼓励"
    NaturalStyle.CONVERSATION -> "闲聊"
}

internal fun List<FollowUpTaskEntry>.existingContact(assistantId: Uuid, chatId: Uuid): ScheduledTaskEntity? =
    firstOrNull { entry ->
        entry.binding?.natural != null && entry.task.assistantId == assistantId.toString() &&
            entry.task.conversationId == chatId.toString()
    }?.task

internal fun defaultContactTime(): Long = LocalDate.now().plusDays(1).atTime(19, 0)
    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Captured at preview, never changed by a later flow emission. */
internal data class ContactPreview(
    val contact: NaturalContact,
    val at: Long,
    val startHour: Int,
    val endHour: Int,
    val plan: FollowUpPolicyPlan,
) {
    val expiresAt: Long get() = plan.expiresAt ?: (at + 48 * 3_600_000L)
}

internal fun contactError(
    topic: String, at: Long, start: Int, end: Int, plan: FollowUpPolicyPlan?, now: Long,
): String? = when {
    topic.trim().length !in 1..200 -> "请填写 1 至 200 字的主题"
    at <= now || at > now + 90 * 86_400_000L -> "首次发送须在未来 90 天内"
    start !in 0..23 || end !in 0..24 || start == end -> "请检查允许时段"
    plan == null -> "请检查次数、间隔和有效期"
    else -> null
}
