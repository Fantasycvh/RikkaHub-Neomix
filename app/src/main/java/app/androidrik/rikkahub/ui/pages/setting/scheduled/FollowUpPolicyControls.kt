package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpStatus
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.followUpStatus
import app.androidrik.rikkahub.ui.components.ui.AppTextButton

@Composable
internal fun FollowUpPolicyControls(
    task: ScheduledTaskEntity,
    binding: MemoryFollowUp,
    busy: Boolean,
    onAction: (FollowUpAction) -> Unit,
) {
    val policy = binding.policy
    if (policy == null && binding.natural == null) return
    val status = followUpStatus(task)
    val canManage = status == FollowUpStatus.PENDING || status == FollowUpStatus.PAUSED
    val expired = System.currentTimeMillis() >= binding.expiresAt
    var stopping by remember(task) { mutableStateOf(false) }
    Text(
        when {
            policy == null -> stringResource(R.string.follow_up_controls_natural_once)
            binding.natural != null -> stringResource(
                R.string.follow_up_controls_natural_recurring,
                policy.attempts,
                policy.maxAttempts,
                policy.intervalHours,
            )
            else -> stringResource(
                R.string.follow_up_controls_recurring_progress,
                policy.attempts,
                policy.maxAttempts,
                policy.intervalHours,
            )
        },
        modifier = Modifier.testTag("follow_up_progress_${task.id}"),
        style = MaterialTheme.typography.bodySmall,
    )
    val unansweredPrefix = if (policy != null && policy.unanswered > 0) {
        stringResource(R.string.follow_up_controls_unanswered, policy.unanswered) + " · "
    } else ""
    val expiryLabel = if (expired) {
        stringResource(R.string.follow_up_controls_expired)
    } else {
        stringResource(R.string.follow_up_controls_valid_until, formatDateTime(binding.expiresAt))
    }
    Text(unansweredPrefix + expiryLabel, style = MaterialTheme.typography.bodySmall)
    if (!canManage) return
    if (stopping) Text(stringResource(R.string.follow_up_controls_stop_warning), color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stopping) {
            AppTextButton(enabled = !busy, onClick = { stopping = false }) { Text(stringResource(R.string.back)) }
            AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_stop_confirm_${task.id}"),
                onClick = { stopping = false; onAction(FollowUpAction.STOP) }) {
                Text(stringResource(R.string.follow_up_controls_confirm_stop), color = MaterialTheme.colorScheme.error)
            }
        } else {
            if (!expired) {
                val pause = status == FollowUpStatus.PENDING
                val verb = if (pause) "pause" else "resume"
                AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_${verb}_${task.id}"),
                    onClick = { onAction(if (pause) FollowUpAction.PAUSE else FollowUpAction.RESUME) }) {
                    Text(
                        stringResource(
                            if (pause) R.string.follow_up_controls_pause else R.string.follow_up_controls_resume,
                        )
                    )
                }
            }
            AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_stop_${task.id}"),
                onClick = { stopping = true }) { Text(stringResource(R.string.follow_up_controls_stop)) }
        }
    }
}
