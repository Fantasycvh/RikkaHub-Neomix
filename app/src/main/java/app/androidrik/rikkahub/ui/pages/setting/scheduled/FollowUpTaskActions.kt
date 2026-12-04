package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.ui.context.*
import kotlinx.coroutines.*

@Composable
internal fun FollowUpTaskActions(entry: FollowUpTaskEntry, vm: ScheduledTasksVM) {
    val binding = entry.binding ?: return
    val settings = LocalSettings.current
    val nav = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var busy by remember(entry.task.id) { mutableStateOf(false) }
    val assistant = settings.assistants.firstOrNull { it.id.toString() == binding.assistantId }
    val sourceAvailable = assistant?.memoryMode == MemoryMode.ENTRIES && assistant.memoryId() == binding.storeId
    fun run(action: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { toaster.show(error.message ?: "跟进操作失败") }
            finally { busy = false }
        }
    }
    Text(followUpStatusText(app.androidrik.rikkahub.data.scheduled.followUpStatus(entry.task)),
        style = MaterialTheme.typography.labelMedium)
    if (!sourceAvailable) Text("助手已删除或已切换记忆库，可查看运行记录或取消此任务。", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !busy, modifier = Modifier.testTag("follow_up_target_${entry.task.id}"), onClick = { run {
            val target = requireNotNull(vm.conversationById(entry.task.conversationId)) { "接收会话已删除" }
            require(target.assistantId.toString() == binding.assistantId && target.upstreamConfig?.groupChat == null) { "接收会话归属已变化" }
            nav.navigate(Screen.Chat(entry.task.conversationId))
        } }) { Text("接收会话") }
        TextButton(enabled = !busy && sourceAvailable, modifier = Modifier.testTag("follow_up_source_${entry.task.id}"),
            onClick = { nav.navigate(Screen.AssistantMemory(binding.assistantId, binding.memoryId, binding.storeId)) }) { Text("事项与安排") }
        TextButton(onClick = { nav.navigate(Screen.SettingScheduledTaskRuns(entry.task.id)) }) { Text("运行记录") }
        if (entry.task.enabled && entry.task.lastRunAt == null) TextButton(enabled = !busy,
            modifier = Modifier.testTag("follow_up_postpone_${entry.task.id}"), onClick = { run {
                vm.postponeFollowUp(entry.task.id); toaster.show("已将原计划推后一小时")
            } }) { Text("稍后再问（+1 小时）") }
    }
}

internal fun followUpStatusText(status: app.androidrik.rikkahub.data.scheduled.FollowUpStatus): String = when (status) {
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PENDING -> "待发问"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PAUSED -> "已暂停 / 已取消"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.ASKED -> "已发问"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.SKIPPED -> "已跳过"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.DEFERRED -> "已延后"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.RUNNING -> "已触发"
    app.androidrik.rikkahub.data.scheduled.FollowUpStatus.FAILED -> "未完成"
}
