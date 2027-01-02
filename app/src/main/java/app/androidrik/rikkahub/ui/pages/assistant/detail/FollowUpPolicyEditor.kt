package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.pages.setting.scheduled.FollowUpPolicyPlan
import app.androidrik.rikkahub.ui.pages.setting.scheduled.formatDateTime

internal class FollowUpPolicyEditor(private val task: ScheduledTaskEntity?, binding: MemoryFollowUp?) {
    private val previous = binding?.policy
    var recurring by mutableStateOf(previous != null)
    val count = PolicyNumber(previous?.maxAttempts ?: 3, FollowUpPolicyPlan.counts)
    val hours = PolicyNumber(previous?.intervalHours ?: 24, FollowUpPolicyPlan.hours)
    val days = PolicyNumber(
        if (task != null && binding != null && previous != null) {
            // The original first date is not retained after rearming. Do not silently grant another 90 days.
            val remaining = (binding.expiresAt - task.nextRunAt) / 86_400_000L
            remaining.toInt().coerceIn(previous.intervalHours / 24 + 1, FollowUpPolicyPlan.days.last)
        } else 7,
        FollowUpPolicyPlan.days,
    )

    fun plan(at: Long) = if (recurring) {
        FollowUpPolicyPlan.recurring(task, at, count.parsed, hours.parsed, days.parsed)
    } else FollowUpPolicyPlan(expectedTask = task)
}

@Composable
internal fun FollowUpPolicyFields(editor: FollowUpPolicyEditor, at: Long, enabled: Boolean) {
    Text(stringResource(R.string.follow_up_policy_mode_title), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            !editor.recurring,
            { editor.recurring = false },
            label = { Text(stringResource(R.string.follow_up_policy_mode_once)) },
            modifier = Modifier.testTag("follow_up_once"),
            enabled = enabled,
        )
        FilterChip(
            editor.recurring,
            { editor.recurring = true },
            label = { Text(stringResource(R.string.follow_up_policy_mode_recurring)) },
            modifier = Modifier.testTag("follow_up_recurring"),
            enabled = enabled,
        )
    }
    if (!editor.recurring) return
    PolicyNumberField(
        editor.count,
        stringResource(R.string.follow_up_policy_count_title),
        stringResource(R.string.follow_up_policy_count_unit),
        "follow_up_count",
        stringResource(R.string.follow_up_policy_count_hint),
        enabled,
    )
    PolicyNumberField(
        editor.hours,
        stringResource(R.string.follow_up_policy_interval_title),
        stringResource(R.string.follow_up_policy_interval_unit),
        "follow_up_interval",
        stringResource(R.string.follow_up_policy_interval_hint),
        enabled,
    )
    PolicyNumberField(
        editor.days,
        stringResource(R.string.follow_up_policy_days_title),
        stringResource(R.string.follow_up_policy_days_unit),
        "follow_up_days",
        stringResource(R.string.follow_up_policy_days_hint),
        enabled,
    )
    val deadline = editor.plan(at)?.expiresAt
    if (deadline != null) {
        Text(
            stringResource(R.string.follow_up_policy_valid_until_hint, formatDateTime(deadline)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else if (editor.days.parsed != null && editor.hours.parsed != null && editor.count.parsed != null) {
        Text(
            stringResource(R.string.follow_up_policy_validity_too_short),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun ReplaceFollowUpDialog(
    plan: FollowUpPolicyPlan,
    at: Long,
    conversation: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val description = plan.policy?.let {
        stringResource(
            R.string.follow_up_policy_replace_desc_recurring,
            it.maxAttempts,
            it.intervalHours,
            formatDateTime(requireNotNull(plan.expiresAt)),
        )
    } ?: stringResource(R.string.follow_up_policy_replace_desc_once)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.follow_up_policy_replace_title)) },
        text = {
            Text(
                stringResource(
                    R.string.follow_up_policy_replace_message,
                    formatDateTime(at),
                    conversation,
                    description,
                )
            )
        },
        confirmButton = {
            AppTextButton(modifier = Modifier.testTag("follow_up_replace_confirm"), onClick = onConfirm) {
                Text(stringResource(R.string.follow_up_policy_replace_confirm))
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) { Text(stringResource(R.string.follow_up_policy_back_to_edit)) }
        },
    )
}
