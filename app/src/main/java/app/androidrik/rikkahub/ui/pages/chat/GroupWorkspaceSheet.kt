package app.androidrik.rikkahub.ui.pages.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.runtime.*
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.export.buildGroupWorkspaceExportFileName
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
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
            catch (e: Exception) { notice = e.message ?: context.getString(R.string.grp_ws_action_failed) } finally { busy = false } }
    }
    LaunchedEffect(conversation.id) { try { files = onList() } catch (e: Exception) { if (e is CancellationException) throw e; notice = e.message } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run { withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openTruncatingOutputStream(uri)).use { onExport(it) } }; notice = context.getString(R.string.grp_ws_exported) }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_workspace_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.grp_ws_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_ws_intro))
            if (creating || editing != null) key(editing?.path ?: "new-group-file") {
                GroupFileEditor(editing, busy, onCancel = { editing = null; creating = false }, onSave = { path, content, hash ->
                    run { onWrite(path, content, hash); files = onList(); editing = null; creating = false; notice = context.getString(R.string.grp_ws_file_saved) }
                })
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.grp_ws_enable_ai), Modifier.weight(1f))
                    Switch(checked = enabled, enabled = !busy, onCheckedChange = { enabled = it }, modifier = Modifier.testTag("group_workspace_enabled"))
                }
                Text(stringResource(R.string.grp_ws_disable_note), style = MaterialTheme.typography.bodySmall)
                GroupWorkspacePermission.entries.forEach { permission ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(when (permission) {
                            GroupWorkspacePermission.READ -> stringResource(R.string.grp_ws_perm_read)
                            GroupWorkspacePermission.WRITE -> stringResource(R.string.grp_ws_perm_write)
                            GroupWorkspacePermission.SHELL -> stringResource(R.string.grp_ws_perm_shell)
                            GroupWorkspacePermission.LINUX -> stringResource(R.string.grp_ws_perm_linux)
                        }, Modifier.weight(1f))
                        Switch(checked = permission in permissions, enabled = !busy && (permission != GroupWorkspacePermission.SHELL || android.os.Build.VERSION.SDK_INT >= 29), modifier = Modifier.testTag("group_workspace_allow_${permission.name}"),
                            onCheckedChange = { permissions = if (it) permissions + permission else permissions - permission })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.members.forEach { member ->
                            val actual = assistants.find { it.id == member.assistantId }; val selected = members[member.assistantId].orEmpty()
                            FilterChip(selected = permission in selected, enabled = !busy && actual != null,
                                modifier = Modifier.testTag("group_workspace_member_${member.assistantId}_${permission.name}"),
                                onClick = { members = members + (member.assistantId to if (permission in selected) selected - permission else selected + permission) },
                                label = {
                                Text(actual?.name?.ifBlank { member.name } ?: stringResource(R.string.group_member_deleted, member.name))
                            })
                        }
                    }
                }
                Text(stringResource(R.string.grp_ws_shell_note), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onLinuxImages, enabled = !busy, modifier = Modifier.testTag("group_linux_images_open")) { Text(stringResource(R.string.grp_ws_manage_images)) }
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("group_workspace_save_permissions"), onClick = {
                    run { onPermissions(enabled, permissions, members); notice = context.getString(R.string.grp_ws_permissions_saved) }
                }) { Text(stringResource(R.string.grp_ws_save_permissions)) }
                HorizontalDivider()
                Text(stringResource(R.string.grp_ws_file_count, files.size), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.grp_ws_quota_note), style = MaterialTheme.typography.bodySmall)
                FlowRow {
                    TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_new"), onClick = { creating = true; notice = null }) { Text(stringResource(R.string.grp_ws_new_file)) }
                    TextButton(enabled = !busy, onClick = { run { files = onList() } }) { Text(stringResource(R.string.grp_ws_refresh)) }
                    TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_export"), onClick = { export.launch(buildGroupWorkspaceExportFileName(conversation.title)) }) { Text(stringResource(R.string.grp_ws_export_zip)) }
                }
                if (files.isEmpty()) Text(stringResource(R.string.grp_ws_empty))
                files.forEach { file -> key(file.path) {
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text(file.path); Text(stringResource(R.string.grp_ws_file_bytes, file.bytes), style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(enabled = !busy, modifier = Modifier.testTag("group_workspace_edit_${file.path}"), onClick = { run { editing = onRead(file.path) } }) { Text(stringResource(R.string.grp_ws_view_edit)) }
                            TextButton(enabled = !busy, onClick = { deleting = file }) { Text(stringResource(R.string.common_delete)) }
                        }
                    } }
                } }
            }
            notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
    deleting?.let { file -> AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text(stringResource(R.string.grp_ws_delete_confirm)) },
        text = { Text(file.path) }, confirmButton = { TextButton(enabled = !busy, onClick = {
            run { onWrite(file.path, null, file.sha256); files = onList(); deleting = null }
        }) { Text(stringResource(R.string.common_delete)) } }, dismissButton = { TextButton(enabled = !busy, onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } }) }
}

@Composable
private fun GroupFileEditor(file: GroupFileSnapshot?, busy: Boolean, onCancel: () -> Unit,
    onSave: (String, String, String?) -> Unit,
) {
    val path = rememberTextFieldState(file?.path.orEmpty()); val text = rememberTextFieldState(file?.content.orEmpty())
    OutlinedTextField(state = path, enabled = !busy && file == null, label = { Text(stringResource(R.string.grp_ws_path_hint)) }, modifier = Modifier.fillMaxWidth().testTag("group_workspace_path"))
    OutlinedTextField(state = text, enabled = !busy, label = { Text(stringResource(R.string.grp_ws_content_hint)) }, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("group_workspace_content"))
    Text(stringResource(R.string.grp_ws_version_note), style = MaterialTheme.typography.bodySmall)
    Row {
        TextButton(enabled = !busy, onClick = onCancel) { Text(stringResource(R.string.grp_ws_back_to_list)) }
        Button(enabled = !busy && path.text.isNotBlank(), modifier = Modifier.testTag("group_workspace_save_file"), onClick = {
            onSave(path.text.toString(), text.text.toString(), file?.sha256)
        }) { Text(stringResource(R.string.grp_ws_save_file)) }
    }
}
