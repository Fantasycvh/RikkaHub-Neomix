package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.data.scheduled.NaturalContact
import app.androidrik.rikkahub.data.scheduled.NaturalStyle
import java.time.LocalDate
import kotlin.uuid.Uuid

internal data class NaturalEditorRequest(val original: ScheduledTaskEntity? = null)

@Composable
internal fun NaturalStyle.label(): String = stringResource(
    when (this) {
        NaturalStyle.GREETING -> R.string.natural_style_greeting
        NaturalStyle.ENCOURAGEMENT -> R.string.natural_style_encouragement
        NaturalStyle.CONVERSATION -> R.string.natural_style_conversation
    }
)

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

@StringRes
internal fun contactError(
    topic: String, at: Long, start: Int, end: Int, plan: FollowUpPolicyPlan?, now: Long,
): Int? = when {
    topic.trim().length !in 1..200 -> R.string.natural_contact_error_topic
    at <= now || at > now + 90 * 86_400_000L -> R.string.natural_contact_error_time
    start !in 0..23 || end !in 0..24 || start == end -> R.string.natural_contact_error_window
    plan == null -> R.string.natural_contact_error_policy
    else -> null
}
