package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupMemorySheet(
    conversation: Conversation, onDismiss: () -> Unit,
    onChange: suspend (GroupMemoryChange) -> Unit, onRestore: suspend (Uuid, Long?) -> Unit,
) {
    val bank = requireNotNull(conversation.groupChat).memory
    val query = rememberTextFieldState()
    var history by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var editingJson by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = remember(editingJson) { editingJson?.let { JsonInstant.decodeFromString<GroupMemoryEntry>(it) } }
    var deleting by remember { mutableStateOf<GroupMemoryEntry?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun change(action: suspend () -> Unit) {
        saving = true; error = null
        scope.launch {
            try { action(); creating = false; editingJson = null; deleting = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "群记忆操作失败" }
            finally { saving = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_memory_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本群公开记忆 · ${bank.entries.size}/$GROUP_MEMORY_MAX_ENTRIES", style = MaterialTheme.typography.titleLarge)
            Text(if (bank.enabled && !conversation.memoryDisabled) "当前成员及后来加入的成员均可读取。本群记录与私聊、全局记忆分开。"
                else "当前不向模型提供群记忆；已有记录仍可管理，关闭不会删除。", style = MaterialTheme.typography.bodySmall)
            if (creating || editing != null) key(editing?.id ?: "new-group-memory") {
                GroupMemoryEditor(editing, conversation.groupPublicSources(), saving,
                    onCancel = { creating = false; editingJson = null; error = null },
                    onSave = { mutation -> change { onChange(mutation) } })
            } else {
                OutlinedTextField(state = query, label = { Text("搜索本群记忆") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !history, onClick = { history = false }, label = { Text("记忆") })
                    FilterChip(selected = history, onClick = { history = true }, label = { Text("修改记录") }, modifier = Modifier.testTag("group_memory_history"))
                    TextButton(enabled = !saving && bank.entries.size < GROUP_MEMORY_MAX_ENTRIES,
                        modifier = Modifier.testTag("group_memory_add"), onClick = { creating = true; error = null }) { Text("新增 / 摘录") }
                }
                if (!history) {
                    val visible = bank.entries.filter { it.content.contains(query.text.toString(), ignoreCase = true) }
                    if (visible.isEmpty()) Text("没有匹配的群记忆")
                    visible.sortedByDescending { it.updatedAt }.forEach { entry -> key(entry.id) {
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(entry.content, maxLines = 5)
                            Text(if (entry.manuallyEdited) "用户手动整理" else "由成员引用公开消息整理", style = MaterialTheme.typography.labelSmall)
                            entry.sources.forEach { Text("来源 · ${it.speakerName}：${it.quote}", maxLines = 3, style = MaterialTheme.typography.bodySmall) }
                            Row {
                                TextButton(enabled = !saving, onClick = { editingJson = JsonInstant.encodeToString(entry); error = null },
                                    modifier = Modifier.testTag("group_memory_edit_${entry.id}")) { Text("查看 / 编辑") }
                                TextButton(enabled = !saving, onClick = { deleting = entry }) { Text("删除") }
                            }
                        } }
                    } }
                } else {
                    Text("保留最近 64 次修改。来源被删或不在当前分支时，仍显示当时的公开摘录。", style = MaterialTheme.typography.bodySmall)
                    bank.history.asReversed().filter { (it.before?.content.orEmpty() + it.after?.content.orEmpty()).contains(query.text.toString(), ignoreCase = true) }.forEach { event ->
                        val target = event.before ?: event.after
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                            Text("${event.actorName} · ${when (event.action) { "CREATE" -> "新增"; "EDIT" -> "修改"; "DELETE" -> "删除"; else -> "恢复" }}")
                            Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.at)), style = MaterialTheme.typography.labelSmall)
                            Text(target?.content.orEmpty(), maxLines = 4)
                            TextButton(enabled = !saving && target != null, onClick = {
                                change { onRestore(event.id, bank.entries.find { it.id == target?.id }?.revision) }
                            }) { Text("恢复此版本") }
                        } }
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    deleting?.let { entry -> AlertDialog(onDismissRequest = { if (!saving) deleting = null },
        title = { Text("删除本群记忆？") }, text = { Text(entry.content.take(300)) },
        confirmButton = { TextButton(enabled = !saving, onClick = {
            change { onChange(GroupMemoryChange(entry.id, expectedRevision = entry.revision)) }
        }) { Text("删除") } }, dismissButton = { TextButton(enabled = !saving, onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
private fun GroupMemoryEditor(
    entry: GroupMemoryEntry?, currentSources: List<GroupMemorySource>, saving: Boolean,
    onCancel: () -> Unit, onSave: (GroupMemoryChange) -> Unit,
) {
    val text = rememberTextFieldState(entry?.content.orEmpty())
    var sourceIds by rememberSaveable { mutableStateOf(entry?.sources?.map { it.messageId.toString() }.orEmpty()) }
    val sources = (currentSources + entry?.sources.orEmpty()).distinctBy { it.messageId }
    OutlinedTextField(state = text, label = { Text("公开记录内容") }, enabled = !saving,
        modifier = Modifier.fillMaxWidth().testTag("group_memory_content"),
        supportingText = { Text("${text.text.length}/$GROUP_MEMORY_MAX_CONTENT · 手动编辑仅保存到本群") })
    Text("来源（可选，最多 8 条）", style = MaterialTheme.typography.titleSmall)
    sources.forEach { source ->
        val raw = source.messageId.toString()
        Row(Modifier.fillMaxWidth()) {
            Checkbox(checked = raw in sourceIds, enabled = !saving && (sourceIds.size < 8 || raw in sourceIds),
                modifier = Modifier.testTag("group_memory_source_$raw"), onCheckedChange = { checked ->
                    sourceIds = if (checked) sourceIds + raw else sourceIds - raw
                })
            Column(Modifier.weight(1f)) {
                Text("${source.speakerName}：${source.quote}", maxLines = 4)
                if (entry == null) TextButton(enabled = !saving && (sourceIds.size < 8 || raw in sourceIds), onClick = {
                    val quote = "${source.speakerName}：${source.quote}"
                    if (text.text.toString() != quote) text.setTextAndPlaceCursorAtEnd(quote)
                    if (raw !in sourceIds) sourceIds = sourceIds + raw
                }) { Text("使用此摘录") }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !saving, onClick = onCancel) { Text("返回列表") }
        Button(enabled = !saving && text.text.isNotBlank() && text.text.length <= GROUP_MEMORY_MAX_CONTENT,
            modifier = Modifier.testTag("group_memory_save"), onClick = {
                onSave(GroupMemoryChange(entry?.id, text.text.toString(), entry?.revision, sourceIds.map { Uuid.parse(it) }))
            }) { Text(if (saving) "正在保存" else "保存群记忆") }
    }
}
