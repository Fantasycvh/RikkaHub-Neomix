package app.androidrik.rikkahub.ui.pages.backup.tabs

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.fts.SearchIndexRebuildSignal
import app.androidrik.rikkahub.data.db.fts.SearchIndexRebuildState
import app.androidrik.rikkahub.data.sync.BackupPhase
import app.androidrik.rikkahub.data.sync.BackupProgress
import app.androidrik.rikkahub.data.sync.BackupRunKind
import app.androidrik.rikkahub.data.sync.repo.BackupDestination
import app.androidrik.rikkahub.data.sync.repo.BackupSnapshotManifest
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.backup.BackupVM
import app.androidrik.rikkahub.ui.pages.backup.components.BackupItemsSelector
import app.androidrik.rikkahub.ui.pages.backup.components.BackupProgressRow
import app.androidrik.rikkahub.ui.pages.backup.components.RestoreConfirmDialog
import app.androidrik.rikkahub.utils.fileSizeToString
import com.dokar.sonner.ToastType

/** Explicit experimental entry; the existing ZIP backup buttons remain available on their tabs. */
@Composable
fun SnapshotBackupTab(vm: BackupVM) {
    val destination by vm.snapshotDestination.collectAsStateWithLifecycle()
    val target by vm.localBackupTarget.collectAsStateWithLifecycle()
    val snapshots by vm.snapshots.collectAsStateWithLifecycle()
    val quickBusy by vm.snapshotBusy.collectAsStateWithLifecycle()
    val task by vm.taskState.collectAsStateWithLifecycle()
    // 长任务（扫描/提交/恢复/回收）跑在进程级 coordinator 上：离开页面也继续，回来仍是「进行中」。
    val busy = quickBusy || task != null
    val plan by vm.snapshotPlan.collectAsStateWithLifecycle()
    val error by vm.snapshotError.collectAsStateWithLifecycle()
    val notice by vm.snapshotNotice.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val retention by vm.snapshotRetention.collectAsStateWithLifecycle()
    val ftsState by SearchIndexRebuildSignal.state.collectAsStateWithLifecycle()
    val schemaVersion = vm.snapshotSchemaVersion
    var restoring by remember { mutableStateOf<BackupSnapshotManifest?>(null) }
    var deleting by remember { mutableStateOf<BackupSnapshotManifest?>(null) }
    var confirmingGc by remember { mutableStateOf(false) }
    val toaster = LocalToaster.current
    LaunchedEffect(Unit) { vm.loadSnapshots() }
    LaunchedEffect(notice) { notice?.let { toaster.show(it, type = ToastType.Success); vm.snapshotNotice.value = null } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.let { data -> data.data?.let { vm.attachBackupFolder(it, data.flags) } }
    }
    var pendingExport by remember { mutableStateOf<BackupSnapshotManifest?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val snapshot = pendingExport
        pendingExport = null
        if (uri != null && snapshot != null) vm.exportSnapshot(snapshot, uri)
    }
    val enabled = !busy && plan == null
    val writable = destination != BackupDestination.LOCAL || target?.canWrite == true
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            // 页面标题由三级详情页顶栏负责，这里只留说明，避免标题重复。
            Text(stringResource(R.string.snapshot_backup_intro))
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupDestination.entries.forEach { item ->
                    OutlinedButton(onClick = { vm.selectSnapshotDestination(item) }, enabled = enabled && destination != item) {
                        Text(when (item) { BackupDestination.LOCAL -> stringResource(R.string.snapshot_backup_dest_local); BackupDestination.WEBDAV -> "WebDAV"; BackupDestination.S3 -> "S3" })
                    }
                }
            }
        }
        item {
            if (destination == BackupDestination.LOCAL) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target?.name ?: stringResource(R.string.snapshot_backup_folder_not_selected))
                    if (target != null && !writable) Text(stringResource(R.string.snapshot_backup_readonly_hint))
                    Text(stringResource(R.string.snapshot_backup_folder_hint), style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = enabled, onClick = {
                            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))
                        }) { Text(stringResource(if (target == null) R.string.snapshot_backup_select_folder else R.string.snapshot_backup_reselect_folder)) }
                        if (target != null) TextButton(enabled = enabled, onClick = vm::detachBackupFolder) { Text(stringResource(R.string.snapshot_backup_detach_folder)) }
                    }
                }
            } else Text(stringResource(R.string.snapshot_backup_remote_config_hint))
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (enabled) BackupItemsSelector(
                    items = settings.backupItems,
                    onItemsChange = { items -> vm.updateSettings { it.copy(backupItems = items) } },
                    scope = settings.backupScope,
                    onScopeChange = { scope -> vm.updateSettings { it.copy(backupScope = scope) } },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = vm::prepareSnapshot, enabled = enabled && writable) { Text(stringResource(R.string.snapshot_backup_scan_estimate)) }
                    OutlinedButton(onClick = vm::loadSnapshots, enabled = enabled) { Text(stringResource(R.string.snapshot_backup_refresh)) }
                }
                if (task != null) {
                    Text(stringResource(R.string.snapshot_backup_task_running_hint))
                    // 进度行刻意只显示数字与百分比；回收/拆包这类阶段较多的任务补一句「在做什么」。
                    if (task?.kind == BackupRunKind.SNAPSHOT_GC) {
                        gcPhaseHint(progress)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    BackupProgressRow(progress)
                    TextButton(onClick = vm::cancelBackupTask) { Text(stringResource(R.string.snapshot_backup_cancel_task)) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val retentionLabel = if (retention == 0) {
                    stringResource(R.string.snapshot_backup_retention_unlimited)
                } else {
                    stringResource(R.string.snapshot_backup_retention_count, retention)
                }
                Text(
                    stringResource(R.string.snapshot_backup_retention_summary, retentionLabel),
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 10, 20).forEach { keep ->
                        OutlinedButton(
                            enabled = enabled && (destination != BackupDestination.LOCAL || target != null),
                            onClick = { vm.selectSnapshotRetention(keep) },
                        ) {
                            Text(if (keep == 0) stringResource(R.string.snapshot_backup_keep_unlimited) else stringResource(R.string.snapshot_backup_keep_n, keep))
                        }
                    }
                    OutlinedButton(enabled = enabled && writable, onClick = { confirmingGc = true }) { Text(stringResource(R.string.snapshot_backup_gc_btn)) }
                }
                when (val current = ftsState) {
                    is SearchIndexRebuildState.Running -> Text(
                        stringResource(R.string.snapshot_backup_fts_running, current.done, current.total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    is SearchIndexRebuildState.Failed -> Text(
                        stringResource(R.string.snapshot_backup_fts_failed, current.message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    is SearchIndexRebuildState.Succeeded -> Text(
                        stringResource(R.string.snapshot_backup_fts_done, current.conversations),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    SearchIndexRebuildState.Idle -> Unit
                }
            }
        }
        items(snapshots, key = { it.snapshotId }) { snapshot ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(java.time.Instant.parse(snapshot.createdAt).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                    val objectsText = stringResource(R.string.snapshot_backup_objects_size, snapshot.files.size + snapshot.dbObjects.size, snapshot.logicalBytes.fileSizeToString())
                    val packsSuffix = if (snapshot.packs.isNotEmpty()) stringResource(R.string.snapshot_backup_packs_suffix, snapshot.packs.size) else ""
                    Text(objectsText + packsSuffix)
                    Text(stringResource(R.string.snapshot_backup_device_db, snapshot.deviceId.take(8), snapshot.dbVersion), style = MaterialTheme.typography.bodySmall)
                    if (snapshot.dbVersion < schemaVersion) {
                        Text(
                            stringResource(R.string.snapshot_backup_old_schema_hint, schemaVersion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    FlowRow {
                        TextButton(enabled = enabled, onClick = { restoring = snapshot }) { Text(stringResource(R.string.backup_page_restore)) }
                        TextButton(enabled = enabled, onClick = {
                            pendingExport = snapshot
                            exporter.launch(exportFileName(snapshot))
                        }) { Text(stringResource(R.string.snapshot_backup_export_zip)) }
                        TextButton(enabled = enabled && writable, onClick = { deleting = snapshot }) { Text(stringResource(R.string.snapshot_backup_delete)) }
                    }
                }
            }
        }
        item { Text(" ") }
    }
    plan?.let { current ->
        AlertDialog(
            onDismissRequest = vm::cancelSnapshotPlan,
            title = { Text(stringResource(R.string.snapshot_backup_confirm_title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.snapshot_backup_plan_bytes, current.uploadBytes.fileSizeToString(), current.reusedBytes.fileSizeToString()))
                val databaseBytes = current.snapshot.files.singleOrNull { it.path == "rikka_hub.db" }?.size
                    ?: current.snapshot.dbObjects.takeIf { it.isNotEmpty() }?.sumOf { it.size }
                Text(stringResource(R.string.snapshot_backup_plan_db, databaseBytes?.fileSizeToString() ?: stringResource(R.string.snapshot_backup_not_included)))
                Text(stringResource(R.string.snapshot_backup_plan_expiry))
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = vm::commitSnapshot) { Text(stringResource(R.string.snapshot_backup_start)) } },
            dismissButton = { TextButton(enabled = !busy, onClick = vm::cancelSnapshotPlan) { Text(stringResource(R.string.cancel)) } },
        )
    }
    restoring?.let { snapshot ->
        val databaseWarning = if (snapshot.dbVersion < schemaVersion) {
            stringResource(R.string.snapshot_backup_restore_schema_warning, snapshot.dbVersion, schemaVersion)
        } else null
        RestoreConfirmDialog(
            items = snapshot.items,
            scope = snapshot.scope,
            allowMerge = false,
            onConfirm = { _, scope ->
                restoring = null
                vm.restoreSnapshot(snapshot, scope)
            },
            onDismissRequest = { restoring = null },
            databaseWarning = databaseWarning,
        )
    }
    if (confirmingGc) {
        AlertDialog(
            onDismissRequest = { confirmingGc = false },
            title = { Text(stringResource(R.string.snapshot_backup_gc_title)) },
            text = { Text(stringResource(R.string.snapshot_backup_gc_desc)) },
            confirmButton = { TextButton(onClick = { confirmingGc = false; vm.garbageCollectSnapshots() }) { Text(stringResource(R.string.snapshot_backup_gc_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmingGc = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { snapshot ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.snapshot_backup_delete_title)) },
            text = { Text(stringResource(R.string.snapshot_backup_delete_desc)) },
            confirmButton = { TextButton(onClick = { deleting = null; vm.deleteSnapshot(snapshot) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** 导出文件名：`snapshot_<本地时间>.zip`，与快照列表显示的时间一致。 */
private fun exportFileName(snapshot: BackupSnapshotManifest): String {
    val stamp = java.time.Instant.parse(snapshot.createdAt)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
    return "snapshot_$stamp.zip"
}

/** 回收/拆包各阶段的提示文案（通知栏已有阶段名，应用内补一行，避免只有进度数字看不出在做什么）。 */
@Composable
private fun gcPhaseHint(progress: BackupProgress?): String? = when (progress?.phase) {
    BackupPhase.SCANNING -> stringResource(R.string.snapshot_backup_gc_phase_scanning)
    BackupPhase.REPACKING -> stringResource(R.string.snapshot_backup_gc_phase_repacking)
    BackupPhase.UPLOADING -> stringResource(R.string.snapshot_backup_gc_phase_uploading)
    BackupPhase.COMMITTING -> stringResource(R.string.snapshot_backup_gc_phase_committing)
    BackupPhase.CLEANUP -> stringResource(R.string.snapshot_backup_gc_phase_cleanup)
    else -> null
}
