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
import androidx.compose.ui.unit.dp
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
    Text("跟进方式", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!editor.recurring, { editor.recurring = false }, label = { Text("一次性（默认）") },
            modifier = Modifier.testTag("follow_up_once"), enabled = enabled)
        FilterChip(editor.recurring, { editor.recurring = true }, label = { Text("持续跟进") },
            modifier = Modifier.testTag("follow_up_recurring"), enabled = enabled)
    }
    if (!editor.recurring) return
    PolicyNumberField(editor.count, "最多询问", "次", "follow_up_count", "包含首次询问，按住可连续调整。", enabled)
    PolicyNumberField(editor.hours, "基础间隔", "小时", "follow_up_interval", "未回复时后续间隔翻倍，最多 4 倍；回复后重置。", enabled)
    PolicyNumberField(editor.days, "有效期", "天", "follow_up_days", "从首次预定时间起算，暂停不会延长有效期。", enabled)
    val deadline = editor.plan(at)?.expiresAt
    if (deadline != null) {
        Text("有效至 ${formatDateTime(deadline)}。达到次数上限或到期即停止。时窗、忙碌和每日额度可能减少实际次数。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (editor.days.parsed != null && editor.hours.parsed != null && editor.count.parsed != null) {
        Text("有效期必须长于基础间隔，才能安排第二次询问。", color = MaterialTheme.colorScheme.error)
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
        "最多 ${it.maxAttempts} 次，基础间隔 ${it.intervalHours} 小时，有效至 ${formatDateTime(requireNotNull(plan.expiresAt))}。"
    } ?: "仅询问一次。"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("替换原跟进安排？") },
        text = { Text("原授权将失效，次数重新计算。\n新安排：${formatDateTime(at)} · $conversation\n$description") },
        confirmButton = {
            AppTextButton(modifier = Modifier.testTag("follow_up_replace_confirm"), onClick = onConfirm) {
                Text("确认替换")
            }
        },
        dismissButton = { AppTextButton(onClick = onDismiss) { Text("返回修改") } },
    )
}
