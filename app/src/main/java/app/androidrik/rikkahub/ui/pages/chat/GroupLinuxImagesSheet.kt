package app.androidrik.rikkahub.ui.pages.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.runtime.*
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.javascriptengine.JavaScriptSandbox
import app.androidrik.rikkahub.data.files.LinuxImageState
import app.androidrik.rikkahub.data.files.LinuxImageStatus
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import kotlinx.coroutines.*
import java.io.InputStream

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupLinuxImagesSheet(conversation: Conversation, onDismiss: () -> Unit,
    onList: suspend () -> List<LinuxImageState>, onInstall: suspend (InputStream) -> String,
    onRemove: suspend (String) -> Unit, onSelect: suspend (String?) -> Unit,
    onInfo: suspend (String) -> String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var states by remember { mutableStateOf(emptyList<LinuxImageState>()) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var supported by remember { mutableStateOf<Boolean?>(null) }
    var deleting by remember { mutableStateOf<LinuxImageState?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val selected = conversation.groupChat?.linuxImageId
    fun run(action: suspend () -> Unit) {
        busy = true; notice = null
        scope.launch {
            try { action(); states = onList() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice = error.message ?: context.getString(R.string.grp_linux_action_failed) }
            finally { busy = false }
        }
    }
    LaunchedEffect(conversation.id) {
        supported = withContext(Dispatchers.IO) { runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false) }
        try { states = onList() } catch (error: Exception) { if (error is CancellationException) throw error; notice = error.message }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val installed = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).use { onInstall(it) } }
            if (selected == null && supported == true) onSelect(installed)
            notice = context.getString(R.string.grp_linux_installed_toast)
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_linux_images_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (info != null) {
                TextButton(onClick = { info = null }) { Text(stringResource(R.string.grp_linux_back)) }
                Text(stringResource(R.string.grp_linux_source_license), style = MaterialTheme.typography.titleLarge)
                androidx.compose.foundation.text.selection.SelectionContainer { Text(requireNotNull(info), style = MaterialTheme.typography.bodySmall) }
            } else {
            Text(stringResource(R.string.grp_linux_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.grp_linux_intro))
            Text(stringResource(R.string.grp_linux_runtime_note))
            if (supported == false) Text(stringResource(R.string.grp_linux_webview_note), color = MaterialTheme.colorScheme.error)
            Button(enabled = !busy, onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream")) },
                modifier = Modifier.testTag("group_linux_import")) { Text(if (busy) stringResource(R.string.grp_linux_verifying) else stringResource(R.string.grp_linux_import)) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            notice?.let { Text(it, modifier = Modifier.testTag("group_linux_notice")) }
            states.forEach { state ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.entry.manifest.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                R.string.grp_linux_mem_meta,
                                state.entry.manifest.memoryMiB,
                                when (state.status) {
                                    LinuxImageStatus.MISSING -> stringResource(R.string.grp_linux_state_missing)
                                    LinuxImageStatus.READY -> stringResource(R.string.grp_linux_state_ok)
                                    LinuxImageStatus.CORRUPT -> stringResource(R.string.grp_linux_state_corrupt)
                                },
                            ),
                            modifier = Modifier.testTag("group_linux_status_${state.entry.fingerprint}"),
                        )
                        Text(stringResource(R.string.grp_linux_kernel_meta, state.entry.manifest.kernel), style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && state.status == LinuxImageStatus.READY && supported == true,
                                modifier = Modifier.testTag("group_linux_select_${state.entry.fingerprint}"),
                                onClick = { run { onSelect(state.entry.fingerprint); notice = context.getString(R.string.grp_linux_selected_here) } }) {
                                Text(if (selected == state.entry.fingerprint) stringResource(R.string.grp_linux_selected_label) else stringResource(R.string.grp_linux_use_for_group))
                            }
                            if (state.status != LinuxImageStatus.MISSING) TextButton(enabled = !busy && state.activeUses == 0,
                                modifier = Modifier.testTag("group_linux_remove_${state.entry.fingerprint}"), onClick = { deleting = state }) { Text(stringResource(R.string.grp_linux_remove)) }
                            if (state.status == LinuxImageStatus.READY) TextButton(enabled = !busy, onClick = { run { info = onInfo(state.entry.fingerprint) } }) { Text(stringResource(R.string.grp_linux_source_license)) }
                        }
                    }
                }
            }
            if (selected != null) TextButton(enabled = !busy, onClick = { run { onSelect(null); notice = context.getString(R.string.grp_linux_disabled_notice) } }) { Text(stringResource(R.string.grp_linux_disable)) }
            Spacer(Modifier.height(16.dp))
            }
        }
    }
    deleting?.let { state -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.grp_linux_remove_confirm)) },
        text = { Text(stringResource(R.string.grp_linux_remove_warning)) },
        confirmButton = { TextButton(onClick = {
            deleting = null
            run { onRemove(state.entry.fingerprint); if (selected == state.entry.fingerprint) onSelect(null); notice = context.getString(R.string.grp_linux_removed_toast) }
        }) { Text(stringResource(R.string.common_delete)) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } }) }
}
