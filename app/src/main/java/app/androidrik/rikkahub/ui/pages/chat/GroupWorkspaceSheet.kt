package app.androidrik.rikkahub.ui.pages.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.*
import java.io.OutputStream
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupWorkspaceSheet(conversation: Conversation, assistants: List<Assistant>, onDismiss: () -> Unit,
    onPermissions: suspend (Boolean, Set<GroupWorkspacePermission>, Map<Uuid, Set<GroupWorkspacePermission>>) -> Unit,
    onList: suspend () -> List<GroupFileEntry>, onRead: suspend (String) -> GroupFileSnapshot,
    onWrite: suspend (String, String?, String?) -> Unit, onExport: suspend (OutputStream) -> Unit,
    onLinuxImages: () -> Unit,
) {
    val group = requireNotNull(conversation.groupChat); val context = LocalContext.current
    var enabled by remember { mutableStateOf(group.workspaceEnabled) }
    var permissions by remember { mutableStateOf(group.workspacePermissions) }
    var members by remember { mutableStateOf(group.members.associate { it.assistantId to it.workspacePermissions }) }
    var files by remember { mutableStateOf(emptyList<GroupFileEntry>()) }
    var editing by remember { mutableStateOf<GroupFileSnapshot?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<GroupFileEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run(action: suspend () -> Unit) {
        busy = true; notice = null
        scope.launch { try { action() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = e.message ?: "群文件操作失败" } finally { busy = false } }
    }
    LaunchedEffect(conversation.id) { try { files = onList() } catch (e: Exception) { if (e is CancellationException) throw e; notice = e.message } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run { withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri)).use { onExport(it) } }; notice = "已导出本群文件" }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_workspace_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("独立群工作区", style = MaterialTheme.typography.titleLarge)
            Text("文件属于本群，所有成员使用同一群文件空间，但需分别授权。不会连接成员私聊工作区，也不挂载应用目录；Shell 另行授权，在独立系统进程中执行，通过标准输入/输出对接群文件，无工作目录挂载、终端或后台任务。")
            if (creating || editing != null) key(editing?.path ?: "new-group-file") {
                GroupFileEditor(editing, busy, onCancel = { editing = null; creating = false }, onSave = { path, content, hash ->
                    run { onWrite(path, content, hash); files = onList(); editing = null; creating = false; notice = "文件已保存" }
                })
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("允许 AI 访问本群文件", Modifier.weight(1f))
                    Switch(checked = enabled, enabled = !busy, onCheckedChange = { enabled = it }, modifier = Modifier.testTag("group_workspace_enabled"))
                }
                Text("关闭 AI 访问保留已有文件，用户仍可管理。模型写入/编辑/删除逐次审批，并检查文件 sha256 版本。", style = MaterialTheme.typography.bodySmall)
                GroupWorkspacePermission.entries.forEach { permission ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(when (permission) { GroupWorkspacePermission.READ -> "读取、浏览与检索"; GroupWorkspacePermission.WRITE -> "写入、编辑与删除"; GroupWorkspacePermission.SHELL -> "隔离系统 Shell（逐次审批）"; GroupWorkspacePermission.LINUX -> "Linux / Python（逐次审批）" }, Modifier.weight(1f))
                        Switch(checked = permission in permissions, enabled = !busy && (permission != GroupWorkspacePermission.SHELL || android.os.Build.VERSION.SDK_INT >= 29), modifier = Modifier.testTag("group_workspace_allow_${permission.name}"),
                            onCheckedChange = { permissions = if (it) permissions + permission else permissions - permission })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.members.forEach { member ->
                            val actual = assistants.find { it.id == member.assistantId }; val selected = members[member.assistantId].orEmpty()
                            FilterChip(selected = permission in selected, enabled = !busy && actual != null,
                                modifier = Modifier.testTag("group_workspace_member_${member.assistantId}_${permission.name}"),
                                onClick = { members = members + (member.assistantId to if (permission in selected) selected - permission else selected + permission) },
                                label = { Text(actual?.name?.ifBlank { member.name } ?: "${member.name}（已删除）") })
                        }
                    }
                }
                Text("系统 Shell 需要 Android 10+，最长 60 秒。Linux / Python 使用另行安装的镜像与独立沙箱，需群及成员分别授权；临时文件不保留，默认不联网。文件输入/输出还需读写授权，成功且完整才按版本写回。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onLinuxImages, enabled = !busy, modifier = Modifier.testTag("group_linux_images_open")) { Text("管理 Linux 镜像") }
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("group_workspace_save_permissions"), onClick = {
                    run { onPermissions(enabled, permissions, members); notice = "工作区授权已保存" }
                }) { Text("保存工作区授权") }
                HorizontalDivider()
                Text("本群文件 · ${files.size}/128", style = MaterialTheme.typography.titleMedium)
                Text("每个 UTF-8 文件最多 256 KiB，总计 16 MiB。数据库备份需同时包含工作区文件；聊天归档导入获得空工作区，LAN 暂不传文件。删除群时一并清理，可撤销删除期间保留。", style = MaterialTheme.typography.bodySmall)
                FlowRow {
                    TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_new"), onClick = { creating = true; notice = null }) { Text("新建文本文件") }
                    TextButton(enabled = !busy, onClick = { run { files = onList() } }) { Text("刷新") }
                    TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_export"), onClick = { export.launch("group-files-${conversation.id}.zip") }) { Text("导出 ZIP") }
                }
                if (files.isEmpty()) Text("本群还没有文件")
                files.forEach { file -> key(file.path) {
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text(file.path); Text("${file.bytes} bytes", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_edit_${file.path}"), onClick = { run { editing = onRead(file.path) } }) { Text("查看 / 编辑") }
                            TextButton(enabled = !busy, onClick = { deleting = file }) { Text("删除") }
                        }
                    } }
                } }
            }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
    deleting?.let { file -> AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text("删除群文件？") },
        text = { Text(file.path) }, confirmButton = { TextButton(enabled = !busy, onClick = {
            run { onWrite(file.path, null, file.sha256); files = onList(); deleting = null }
        }) { Text("删除") } }, dismissButton = { TextButton(enabled = !busy, onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
private fun GroupFileEditor(file: GroupFileSnapshot?, busy: Boolean, onCancel: () -> Unit,
    onSave: (String, String, String?) -> Unit,
) {
    val path = rememberTextFieldState(file?.path.orEmpty()); val text = rememberTextFieldState(file?.content.orEmpty())
    OutlinedTextField(state = path, enabled = !busy && file == null, label = { Text("相对路径，如 notes/plan.md") }, modifier = Modifier.fillMaxWidth().testTag("group_workspace_path"))
    OutlinedTextField(state = text, enabled = !busy, label = { Text("UTF-8 文本内容") }, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("group_workspace_content"))
    Text("保存时检查原文件版本；内容变化会提示重新读取。", style = MaterialTheme.typography.bodySmall)
    Row {
        TextButton(enabled = !busy, onClick = onCancel) { Text("返回列表") }
        Button(enabled = !busy && path.text.isNotBlank(), modifier = Modifier.testTag("group_workspace_save_file"), onClick = {
            onSave(path.text.toString(), text.text.toString(), file?.sha256)
        }) { Text("保存文件") }
    }
}
