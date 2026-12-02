package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.*
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch

@Composable
internal fun GroupChatControls(
    group: GroupChatConfig, assistants: List<Assistant>, busy: Boolean,
    onChange: (GroupChatConfig) -> Unit, onReply: (Uuid) -> Unit, onManage: () -> Unit,
    onParameters: () -> Unit = {},
    onCompress: () -> Unit = {},
) {
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.members.forEach { member ->
                    val actual = assistants.find { it.id == member.assistantId }
                    FilterChip(selected = group.selectedSpeakerId == member.assistantId,
                        enabled = !busy && actual != null,
                        onClick = { onChange(group.copy(selectedSpeakerId = member.assistantId)) },
                        label = { Text(actual?.name?.ifBlank { member.name } ?: "${member.name}（已删除）") })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = group.replyMode == GroupReplyMode.SELECTED, enabled = !busy,
                    onClick = { onChange(group.copy(replyMode = GroupReplyMode.SELECTED)) }, label = { Text("点名回复") })
                FilterChip(selected = group.replyMode == GroupReplyMode.IN_ORDER, enabled = !busy,
                    onClick = { onChange(group.copy(replyMode = GroupReplyMode.IN_ORDER)) }, label = { Text("依次回复") })
                TextButton(enabled = !busy, onClick = { onReply(group.selectedSpeakerId) }) { Text("让 TA 发言") }
                TextButton(enabled = !busy, onClick = onManage) { Text("成员") }
                TextButton(onClick = onParameters) { Text("本群参数") }
                TextButton(enabled = !busy, onClick = onCompress, modifier = Modifier.testTag("group_compress_open")) { Text("压缩历史") }
            }
            val overrides = group.members.first { it.assistantId == group.selectedSpeakerId }.overrides
            Text("模型：${when { overrides.model == null -> "沿用助手"; overrides.model.modelId == null -> "全局默认"; else -> "仅本群" }} · 思考：${if (overrides.reasoning == null) "沿用助手" else "仅本群"}",
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupChatSheet(
    assistants: List<Assistant>, initial: GroupChatConfig?,
    onDismiss: () -> Unit, onSave: suspend (String, GroupChatConfig) -> Unit,
    initialTitle: String = "",
) {
    val title = rememberTextFieldState(initialTitle)
    var selected by remember { mutableStateOf(initial?.members?.map { it.assistantId }.orEmpty().filter { id -> assistants.any { it.id == id } }) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (initial == null) "新建多助手群聊" else "群聊成员与顺序", style = MaterialTheme.typography.titleLarge)
            Text("选择 2–8 位助手，共享新的群聊记录。各自沿用模型与设定；首版关闭私聊记忆、工具和自动压缩。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(state = title, label = { Text(if (initial == null) "群聊名称（可选）" else "群聊名称") }, modifier = Modifier.fillMaxWidth().testTag("group_title"))
            selected.forEachIndexed { index, id ->
                val member = assistants.find { it.id == id }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}. ${member?.name?.ifBlank { "未命名助手" } ?: "已删除的助手"}", Modifier.weight(1f).padding(vertical = 12.dp))
                    TextButton(enabled = !saving && index > 0, onClick = {
                        selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) }
                    }) { Text("上移") }
                    TextButton(enabled = !saving, onClick = { selected = selected - id }) { Text("移除") }
                }
            }
            assistants.filter { it.id !in selected }.forEach { assistant ->
                TextButton(enabled = !saving && selected.size < 8, onClick = { selected = selected + assistant.id }) {
                    Text("＋ ${assistant.name.ifBlank { "未命名助手" }}")
                }
            }
            if (assistants.size < 2) Text("请先在助手列表中创建至少两位助手。", color = MaterialTheme.colorScheme.tertiary)
            if (initial?.members?.any { member -> assistants.none { it.id == member.assistantId } } == true)
                Text("已删除的助手将从成员列表移除，历史发言仍会保留。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = !saving && selected.size in 2..8, onClick = {
                saving = true
                scope.launch {
                    try {
                        val members = selected.map { id ->
                            val name = assistants.first { it.id == id }.name.ifBlank { "未命名助手" }
                            initial?.members?.find { it.assistantId == id }?.copy(name = name) ?: GroupChatMember(id, name)
                        }
                        onSave(title.text.toString(), GroupChatConfig(members,
                            initial?.selectedSpeakerId?.takeIf { it in selected } ?: selected.first(), initial?.replyMode ?: GroupReplyMode.SELECTED))
                        onDismiss()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message ?: "保存失败" }
                    finally { saving = false }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "保存中…" else if (initial == null) "创建群聊" else "保存") }
        }
    }
}
