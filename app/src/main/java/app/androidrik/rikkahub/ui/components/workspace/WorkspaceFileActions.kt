package app.androidrik.rikkahub.ui.components.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.provider.OpenableColumns
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.components.files.BatchRenameDialog
import app.androidrik.rikkahub.ui.components.files.RenameItem
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspacePathExistsException
import app.androidrik.workspace.WorkspaceStorageArea
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every launcher/dialog captures its own location; subsequent navigation cannot retarget an operation. */
data class WorkspaceFileLocation(val id: String, val area: WorkspaceStorageArea, val path: String)

/** SAF 结果到达前 Activity/进程可能重建：目标三元组必须能从 saved state 恢复，否则所选文件被静默丢弃。 */
private val WorkspaceFileLocationSaver = Saver<WorkspaceFileLocation?, List<String>>(
    save = { it?.let { listOf(it.id, it.area.name, it.path) } ?: emptyList() },
    restore = {
        if (it.size < 3) null
        else WorkspaceFileLocation(it[0], WorkspaceStorageArea.valueOf(it[1]), it[2])
    },
)

class WorkspaceFileActions(
    val importFiles: () -> Unit,
    val rename: (List<WorkspaceFileEntry>) -> Unit,
    val createFolder: () -> Unit,
    val busy: Boolean,
)

@Composable
fun rememberWorkspaceFileActions(
    location: WorkspaceFileLocation,
    repository: WorkspaceRepository,
    onChanged: () -> Unit,
): WorkspaceFileActions {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val changed by rememberUpdatedState(onChanged)
    var busy by remember { mutableStateOf(false) }
    // key = 标题，value = 逐项失败（路径: 原因）；toast 装不下也翻不回去，操作完必须有可回看的明细
    var report by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var importLocation by rememberSaveable(stateSaver = WorkspaceFileLocationSaver) { mutableStateOf(null) }
    var renameLocation by rememberSaveable(stateSaver = WorkspaceFileLocationSaver) { mutableStateOf(null) }
    var renameEntries by remember { mutableStateOf<List<WorkspaceFileEntry>>(emptyList()) }
    var createFolderLocation by rememberSaveable(stateSaver = WorkspaceFileLocationSaver) { mutableStateOf(null) }
    val folderNameState = rememberTextFieldState()
    var folderError by remember { mutableStateOf<String?>(null) }
    var creatingFolder by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = importLocation.also { importLocation = null } ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                var succeeded = 0
                val failures = mutableListOf<String>()
                for (uri in uris) {
                    try {
                        withContext(Dispatchers.IO) {
                            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                if (it.moveToFirst()) it.getString(0) else null
                            } ?: "imported_file"
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                repository.importFile(target.id, target.area, target.path, name, input)
                            } ?: error(context.getString(R.string.workspace_file_actions_cannot_read_file))
                        }
                        succeeded++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failures += "${uri.lastPathSegment}: ${error.message}"
                    }
                }
                changed()
                if (failures.isEmpty()) toaster.show(context.getString(R.string.workspace_file_actions_imported_count, succeeded))
                else report = context.getString(R.string.common_import) to failures
            } finally { busy = false }
        }
    }
    if (renameEntries.isNotEmpty()) {
        BatchRenameDialog(
            items = renameEntries.map { RenameItem(it.path, it.name, it.isDirectory) },
            onDismiss = { renameEntries = emptyList(); renameLocation = null },
            onConfirm = { names ->
                val target = renameLocation
                val allowed = renameEntries.map { it.path }.toSet()
                renameEntries = emptyList()
                renameLocation = null
                if (target != null) {
                    busy = true
                    scope.launch {
                        try {
                            val requested = names.filterKeys { it in allowed }
                            val failures = repository.renameFiles(target.id, target.area, requested)
                            changed()
                            if (failures.isEmpty()) toaster.show(context.getString(R.string.workspace_file_actions_renamed_count, requested.size))
                            else report = context.getString(R.string.common_rename) to failures
                        } finally { busy = false }
                    }
                }
            },
        )
    }
    report?.let { (title, failures) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { report = null },
            title = { androidx.compose.material3.Text(stringResource(R.string.workspace_file_actions_report_title, title, failures.size)) },
            text = {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    failures.forEach { androidx.compose.material3.Text(it) }
                }
            },
            confirmButton = {
                app.androidrik.rikkahub.ui.components.ui.AppTextButton(onClick = { report = null }) { androidx.compose.material3.Text(stringResource(R.string.common_got_it)) }
            },
        )
    }
    createFolderLocation?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!creatingFolder) {
                    createFolderLocation = null
                    folderError = null
                }
            },
            title = { Text(stringResource(R.string.workspace_create_folder)) },
            text = {
                Column {
                    AppOutlinedTextField(
                        state = folderNameState,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        enabled = !creatingFolder,
                        isError = folderError != null,
                        label = { Text(stringResource(R.string.workspace_create_folder_hint)) },
                        supportingText = folderError?.let { msg -> { Text(msg, color = MaterialTheme.colorScheme.error) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = {
                AppTextButton(
                    enabled = !creatingFolder,
                    onClick = {
                        createFolderLocation = null
                        folderError = null
                    },
                ) { Text(stringResource(R.string.common_cancel)) }
            },
            confirmButton = {
                AppTextButton(
                    enabled = !creatingFolder && folderNameState.text.toString().isNotBlank(),
                    onClick = {
                        val name = folderNameState.text.toString().trim()
                        creatingFolder = true
                        busy = true
                        folderError = null
                        scope.launch {
                            try {
                                val created = repository.createDirectory(target.id, target.area, target.path, name)
                                createFolderLocation = null
                                folderError = null
                                changed()
                                toaster.show(context.getString(R.string.workspace_create_folder_created, created.name))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: WorkspacePathExistsException) {
                                folderError = context.getString(R.string.workspace_create_folder_exists)
                            } catch (invalid: IllegalArgumentException) {
                                folderError = invalid.message ?: context.getString(R.string.workspace_create_folder_invalid_name)
                            } catch (error: Exception) {
                                folderError = context.getString(
                                    R.string.workspace_create_folder_failed,
                                    error.message ?: error.javaClass.simpleName,
                                )
                            } finally {
                                creatingFolder = false
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.workspace_create_folder)) }
            },
        )
    }
    return WorkspaceFileActions(
        importFiles = { if (!busy) { importLocation = location; picker.launch(arrayOf("*/*")) } },
        rename = { entries ->
            when {
                busy -> Unit
                location.area == WorkspaceStorageArea.LINUX ->
                    toaster.show(context.getString(R.string.workspace_file_actions_rename_linux_unavailable))
                else -> { renameLocation = location; renameEntries = entries.toList() }
            }
        },
        createFolder = {
            if (!busy) {
                folderNameState.setTextAndPlaceCursorAtEnd("")
                folderError = null
                createFolderLocation = location
            }
        },
        busy = busy,
    )
}
