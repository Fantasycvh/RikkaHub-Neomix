package app.androidrik.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.androidrik.workspace.IsolatedWorkspaceTask

@Composable
internal fun WorkspaceIsolationCard(
    tasks: List<IsolatedWorkspaceTask>, busy: Boolean, message: String?, preview: String?,
    canCreate: Boolean, onCreate: () -> Unit, onPreview: (String) -> Unit,
    onMerge: (String) -> Unit, onRecover: (String) -> Unit, onDiscard: (String) -> Unit,
    onTerminal: (String) -> Unit, onDismissPreview: () -> Unit,
) {
    var confirmation by remember { mutableStateOf<Pair<IsolatedWorkspaceTask, String>?>(null) }
    Card(modifier = Modifier.fillMaxWidth(), colors = app.androidrik.rikkahub.ui.theme.CustomColors.cardColorsOnSurfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("隔离任务", style = MaterialTheme.typography.titleMedium)
            Text("每个任务使用独立副本，可并行运行。副本包含运行环境和挂载，占用额外存储；合并仅回写工作文件。", style = MaterialTheme.typography.bodySmall)
            Text("任务副本不携带 Git 元数据。", style = MaterialTheme.typography.bodySmall)
            Text("临时副本不参与备份和设备同步；需要保留的产物请先合并或导出。", style = MaterialTheme.typography.bodySmall)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onCreate, enabled = canCreate && !busy) { Text("创建独立任务") }
            if (!canCreate) Text("安装 Rootfs 后可创建任务。", style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            for (task in tasks) {
                HorizontalDivider()
                val active = task.state == IsolatedWorkspaceTask.ACTIVE
                val recovery = task.state == IsolatedWorkspaceTask.RECOVERY_REQUIRED
                val state = when (task.state) {
                    IsolatedWorkspaceTask.ACTIVE -> "待合并"
                    IsolatedWorkspaceTask.MERGED -> "已合并"
                    IsolatedWorkspaceTask.RECOVERY_REQUIRED -> "合并中断，需恢复"
                    else -> "未完成"
                }
                Text("${task.name} · $state", style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(task.id, style = MaterialTheme.typography.labelSmall) }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onPreview(task.id) }, enabled = !busy && task.state != IsolatedWorkspaceTask.INITIALIZING) { Text("查看差异") }
                    TextButton(onClick = { onTerminal(task.id) }, enabled = active && !busy) { Text("任务终端") }
                    TextButton(onClick = { confirmation = task to "merge" }, enabled = active && !busy) { Text("合并") }
                    if (recovery) TextButton(onClick = { confirmation = task to "recover" }, enabled = !busy) { Text("恢复主工作区") }
                    TextButton(onClick = { confirmation = task to "discard" }, enabled = !busy && !recovery) { Text("丢弃副本") }
                }
            }
        }
    }
    confirmation?.let { (task, action) ->
        val title = when (action) { "merge" -> "合并任务变更？"; "recover" -> "恢复中断前的工作文件？"; else -> "丢弃任务副本？" }
        AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(title) },
            text = { Text(when (action) {
                "merge" -> "将「${task.name}」的工作文件变更合并到主工作区。冲突时保留原文件；请先关闭两边终端并结束任务进程。"
                "recover" -> "根据保留的基线撤销未完成的合并。发现后来修改过的文件时会停止恢复并报告冲突。"
                else -> "将删除「${task.name}」的全部副本，包括尚未合并的修改和产物。主工作区不受影响。"
            }) },
            confirmButton = { TextButton(onClick = {
                confirmation = null
                when (action) { "merge" -> onMerge(task.id); "recover" -> onRecover(task.id); else -> onDiscard(task.id) }
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } })
    }
    preview?.let {
        AlertDialog(onDismissRequest = onDismissPreview, title = { Text("工作文件差异") },
            text = { SelectionContainer {
                Text(it, modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = onDismissPreview) { Text("关闭") } })
    }
}
