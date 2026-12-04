package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryEvidenceSheet(storeId: String, memory: AssistantMemory, onDismiss: () -> Unit,
    load: suspend () -> List<MemoryHistoryRecord>) {
    var history by remember(storeId, memory.id) { mutableStateOf<List<MemoryHistoryRecord>?>(null) }
    var failure by remember(storeId, memory.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(storeId, memory.id, memory.revision) {
        try { history = load() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { failure = error.message ?: "证据加载失败" }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("memory_evidence_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("来源与变化", style = MaterialTheme.typography.titleLarge)
            Text(memory.description.ifBlank { memory.content }, style = MaterialTheme.typography.titleMedium)
            Text("适用范围：当前记忆库 $storeId；条目 ${memory.id} · 查看时版本 ${memory.revision}")
            Text("此库可能被多个助手共享；这里的记录不自动公开到群聊。", style = MaterialTheme.typography.bodySmall)
            Text("原聊天来源：未记录。现有审计记录不能还原可靠的原会话或消息链接。")
            Text("聊天工具读取 ${memory.chatReadCount} 次；整理读取 ${memory.consolidationReadCount} 次；历史未归因 ${memory.legacyReadCount} 次。读取不代表某次回答实际采用，重要度不代表可信度。",
                style = MaterialTheme.typography.bodySmall)
            Text("按需查询本条目的留存历史，最多 20 个版本；不是完整永久事件档案。", style = MaterialTheme.typography.bodySmall)
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (history == null && failure == null) CircularProgressIndicator()
            if (history?.isEmpty() == true) Text("没有留存的审计记录；来源与历史仍为未知。")
            history.orEmpty().forEach { record ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val initial = record.event.operation in setOf("CREATE", "RESTORE_TRASH")
                        Text("${record.event.operation} · ${record.event.actor} · 版本 ${record.event.revision}", style = MaterialTheme.typography.titleSmall)
                        Text(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(record.event.recordedAt).atZone(ZoneId.systemDefault())),
                            style = MaterialTheme.typography.labelSmall)
                        Text(if (initial) "初始 / 恢复后的快照" else "此次变更前的快照", style = MaterialTheme.typography.labelMedium)
                        Text(record.snapshot.content)
                        Text("变更理由：${record.event.reason.ifBlank { "未记录" }}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
