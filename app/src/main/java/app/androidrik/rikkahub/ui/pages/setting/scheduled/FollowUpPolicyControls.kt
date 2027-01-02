package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
            policy == null -> "自然消息 · 仅发送一次"
            binding.natural != null -> "自然消息 · 已发送 ${policy.attempts}/${policy.maxAttempts} 次 · " +
                "基础间隔 ${policy.intervalHours} 小时"
            else -> "持续跟进 · 已询问 ${policy.attempts}/${policy.maxAttempts} 次 · 基础间隔 ${policy.intervalHours} 小时"
        },
        modifier = Modifier.testTag("follow_up_progress_${task.id}"),
        style = MaterialTheme.typography.bodySmall,
    )
    Text(buildString {
        if (policy != null && policy.unanswered > 0) append("连续未回复 ${policy.unanswered} 次 · ")
        append(if (expired) "已过期" else "有效至 ${formatDateTime(binding.expiresAt)}")
    }, style = MaterialTheme.typography.bodySmall)
    if (!canManage) return
    if (stopping) Text("终止后不能恢复，执行记录会保留。", color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stopping) {
            AppTextButton(enabled = !busy, onClick = { stopping = false }) { Text("返回") }
            AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_stop_confirm_${task.id}"),
                onClick = { stopping = false; onAction(FollowUpAction.STOP) }) {
                Text("确认终止", color = MaterialTheme.colorScheme.error)
            }
        } else {
            if (!expired) {
                val pause = status == FollowUpStatus.PENDING
                val verb = if (pause) "pause" else "resume"
                AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_${verb}_${task.id}"),
                    onClick = { onAction(if (pause) FollowUpAction.PAUSE else FollowUpAction.RESUME) }) {
                    Text(if (pause) "暂停" else "恢复")
                }
            }
            AppTextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_stop_${task.id}"),
                onClick = { stopping = true }) { Text("终止") }
        }
    }
}
