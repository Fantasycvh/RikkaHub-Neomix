package app.androidrik.rikkahub.ui.pages.backup.tabs

import app.androidrik.rikkahub.ui.pages.backup.components.RestoreConfirmDialog
import app.androidrik.rikkahub.ui.pages.backup.components.BackupItemsSelector
import app.androidrik.rikkahub.ui.pages.backup.components.BackupProgressRow
import app.androidrik.rikkahub.data.sync.BackupItem
import app.androidrik.rikkahub.data.sync.RestoreMode
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.hugeicons.stroke.Upload02
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppCircularProgressIndicator as CircularWavyProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.SheetValue
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dokar.sonner.ToastType
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.sync.S3BackupItem
import app.androidrik.rikkahub.data.sync.BackupRunKind
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.hooks.HiddenTextTransformation
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.pages.backup.BackupVM
import app.androidrik.rikkahub.utils.UiState
import app.androidrik.rikkahub.utils.fileSizeToString
import app.androidrik.rikkahub.utils.onError
import app.androidrik.rikkahub.utils.onLoading
import app.androidrik.rikkahub.utils.onSuccess
import app.androidrik.rikkahub.utils.toLocalDateTime
import java.time.Instant

@Composable
fun S3Tab(
    vm: BackupVM,
    onShowRestartDialog: () -> Unit
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s3Config = settings.s3Config
    val pathState = rememberPersistedTextFieldState(
        externalValue = s3Config.path,
        resetKey = settings.init,
        onCommit = { text -> vm.updateS3Config { it.copy(path = text.trim()) } },
    )
    // 写入有去抖，立即点上传或恢复时不能仍使用上一台设备的目录。
    val pathReady = !settings.init && pathState.text.toString().trim() == s3Config.path.trim()
    val backupItemsState by vm.s3BackupItems.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var showBackupFiles by remember { mutableStateOf(false) }
    var restoringItemId by remember { mutableStateOf<String?>(null) }
    // 长任务跑在进程级 coordinator：离开页面也继续，按钮/进度按全局任务状态渲染。
    val task by vm.taskState.collectAsStateWithLifecycle()
    val busy = task != null
    val isBackingUp = task?.kind == BackupRunKind.FULL_BACKUP
    // 恢复前确认：恢复是覆盖且不可逆，避免用户误以为「恢复=补数据」
    var pendingRestoreItem by remember { mutableStateOf<S3BackupItem?>(null) }
    // 任务结束（无论成功/失败/取消）后刷新远端文件列表，兜住「离开页面期间完成」的情况。
    var hadTask by remember { mutableStateOf(false) }
    LaunchedEffect(task) {
        if (hadTask && task == null) vm.loadS3BackupFileItems()
        hadTask = task != null
    }

    /** 实际执行恢复（经确认后调用） */
    fun performRestore(restoreItem: S3BackupItem, mode: RestoreMode) {
        if (busy) return
        scope.launch {
            restoringItemId = restoreItem.displayName
            runCatching {
                val outcome = vm.restoreFromS3(item = restoreItem, mode = mode)
                toaster.show(
                    resources.getString(R.string.backup_page_restore_success),
                    type = ToastType.Success
                )
                if (outcome.mergedConversations > 0 || outcome.skippedConversations > 0) {
                    toaster.show(
                        resources.getString(
                            R.string.backup_page_restore_merge_result,
                            outcome.mergedConversations.toString(),
                            outcome.skippedConversations.toString(),
                        ),
                        type = ToastType.Info,
                    )
                }
                if (outcome.draftsRestored > 0) {
                    toaster.show(
                        resources.getString(
                            R.string.backup_page_restore_drafts_restored,
                            outcome.draftsRestored,
                        ),
                        type = ToastType.Info,
                    )
                }
                if (outcome.settingsWarnings.isNotEmpty()) {
                    toaster.show(
                        resources.getString(
                            R.string.backup_page_restore_settings_dropped,
                            outcome.settingsWarnings.joinToString(", "),
                        ),
                        type = ToastType.Warning,
                    )
                }
                showBackupFiles = false
                onShowRestartDialog()
            }.onFailure { err ->
                err.printStackTrace()
                toaster.show(
                    resources.getString(R.string.backup_page_restore_failed, err.message ?: ""),
                    type = ToastType.Error
                )
            }
            restoringItemId = null
        }
    }

    val lastBackupText = if (settings.backupReminderConfig.lastBackupTime == 0L) {
        stringResource(R.string.backup_page_reminder_no_record)
    } else {
        stringResource(
            R.string.backup_page_reminder_last_time,
            Instant.ofEpochMilli(settings.backupReminderConfig.lastBackupTime).toLocalDateTime()
        )
    }
    val backupFileSummary = when (val state = backupItemsState) {
        is UiState.Success -> "${stringResource(R.string.backup_page_files)}: ${state.data.size}"
        UiState.Loading -> "${stringResource(R.string.backup_page_files)}: ..."
        UiState.Idle -> "${stringResource(R.string.backup_page_files)}: -"
        is UiState.Error -> "${stringResource(R.string.backup_page_files)}: -"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BackupStatusCard(
                title = stringResource(R.string.backup_page_status),
                lastBackupText = lastBackupText,
                fileSummaryText = backupFileSummary
            )

            CardGroup {
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_endpoint)) },
                    supportingContent = {
                        // AGENTS「TextField Host Rules」第 4 条：本地权威编辑态 + 去抖单向
                        // 写出。旧写法 value = s3Config.x 是 settingsFlow 异步投影：每键整份
                        // Settings 落盘后旧值回灌活跃编辑框 ⇒ 逐字符抖动/吞字/光标跳。
                        // resetKey = settings.init：首帧是 Settings.dummy() 占位（init = true），
                        // 真实设置加载后翻一次 false，本地态按真实值重建，不把占位值钉死。
                        val endpointState = rememberPersistedTextFieldState(
                            externalValue = s3Config.endpoint,
                            resetKey = settings.init,
                            onCommit = { text ->
                                vm.updateS3Config { it.copy(endpoint = text.trim()) }
                            },
                        )
                        OutlinedTextField(
                            state = endpointState,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("https://s3.amazonaws.com") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_access_key_id)) },
                    supportingContent = {
                        val accessKeyIdState = rememberPersistedTextFieldState(
                            externalValue = s3Config.accessKeyId,
                            resetKey = settings.init,
                            onCommit = { text ->
                                vm.updateS3Config { it.copy(accessKeyId = text.trim()) }
                            },
                        )
                        OutlinedTextField(
                            state = accessKeyIdState,
                            modifier = Modifier.fillMaxWidth(),
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_secret_access_key)) },
                    supportingContent = {
                        var passwordVisible by remember { mutableStateOf(false) }
                        val secretAccessKeyState = rememberPersistedTextFieldState(
                            externalValue = s3Config.secretAccessKey,
                            resetKey = settings.init,
                            onCommit = { text ->
                                vm.updateS3Config { it.copy(secretAccessKey = text.trim()) }
                            },
                        )
                        OutlinedTextField(
                            state = secretAccessKeyState,
                            modifier = Modifier.fillMaxWidth(),
                            // 状态版 OutlinedTextField 没有 visualTransformation：用等长掩码
                            // 替代（长度不变 ⇒ 光标/选择映射不变）。
                            outputTransformation = if (passwordVisible) null else HiddenTextTransformation,
                            trailingIcon = {
                                val image = if (passwordVisible) {
                                    HugeIcons.ViewOff
                                } else {
                                    HugeIcons.View
                                }
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(imageVector = image, contentDescription = null)
                                }
                            },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_bucket)) },
                    supportingContent = {
                        val bucketState = rememberPersistedTextFieldState(
                            externalValue = s3Config.bucket,
                            resetKey = settings.init,
                            onCommit = { text ->
                                vm.updateS3Config { it.copy(bucket = text.trim()) }
                            },
                        )
                        OutlinedTextField(
                            state = bucketState,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("my-bucket") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_path)) },
                    supportingContent = {
                        OutlinedTextField(
                            state = pathState,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("/") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_path_style)) },
                    supportingContent = { Text(stringResource(R.string.backup_page_s3_path_style_desc)) },
                    trailingContent = {
                        Switch(
                            checked = s3Config.pathStyle,
                            onCheckedChange = { checked ->
                                vm.updateS3Config { it.copy(pathStyle = checked) }
                            },
                        )
                    },
                )
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_s3_region)) },
                    supportingContent = {
                        val regionState = rememberPersistedTextFieldState(
                            externalValue = s3Config.region,
                            resetKey = settings.init,
                            onCommit = { text ->
                                vm.updateS3Config { it.copy(region = text.trim()) }
                            },
                        )
                        OutlinedTextField(
                            state = regionState,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("auto") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    },
                )
            }

            CardGroup {
                item(
                    headlineContent = { Text(stringResource(R.string.backup_page_backup_items)) },
                    supportingContent = {
                        BackupItemsSelector(
                            items = settings.backupItems,
                            onItemsChange = { items ->
                                vm.updateSettings { it.copy(backupItems = items) }
                            },
                            scope = settings.backupScope,
                            onScopeChange = { scope ->
                                vm.updateSettings { it.copy(backupScope = scope) }
                            },
                        )
                    },
                )
            }
        }

        HorizontalDivider()
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
        ) {
            OutlinedButton(
                enabled = pathReady,
                onClick = {
                    scope.launch {
                        try {
                            vm.testS3()
                            toaster.show(
                                resources.getString(R.string.backup_page_connection_success),
                                type = ToastType.Success
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                            toaster.show(
                                resources.getString(
                                    R.string.backup_page_connection_failed,
                                    e.message ?: ""
                                ),
                                type = ToastType.Error
                            )
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.backup_page_test_connection))
            }
            OutlinedButton(
                enabled = pathReady,
                onClick = {
                    vm.loadS3BackupFileItems()
                    showBackupFiles = true
                }
            ) {
                Text(stringResource(R.string.backup_page_restore))
            }

            Button(
                onClick = {
                    scope.launch {
                        runCatching {
                            vm.backupToS3()
                            toaster.show(
                                resources.getString(R.string.backup_page_backup_success),
                                type = ToastType.Success
                            )
                        }.onFailure {
                            it.printStackTrace()
                            toaster.show(
                                it.message ?: resources.getString(R.string.backup_page_unknown_error),
                                type = ToastType.Error
                            )
                        }
                    }
                },
                enabled = !busy && pathReady
            ) {
                if (isBackingUp) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(HugeIcons.Upload02, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isBackingUp) {
                        stringResource(R.string.backup_page_backing_up)
                    } else {
                        stringResource(R.string.backup_page_backup_now)
                    }
                )
            }
        }

        BackupProgressRow(
            progress = progress,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    if (showBackupFiles) {
        ModalBottomSheet(
            onDismissRequest = {
                showBackupFiles = false
            },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    stringResource(R.string.backup_page_s3_backup_files),
                    modifier = Modifier.fillMaxWidth()
                )
                backupItemsState.onSuccess {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(it) { item ->
                            S3BackupItemCard(
                                item = item,
                                isRestoring = restoringItemId == item.displayName,
                                buttonsEnabled = !busy,
                                onDelete = {
                                    scope.launch {
                                        runCatching {
                                            vm.deleteS3BackupFile(item)
                                            toaster.show(
                                                resources.getString(R.string.backup_page_delete_success),
                                                type = ToastType.Success
                                            )
                                            vm.loadS3BackupFileItems()
                                        }.onFailure { err ->
                                            err.printStackTrace()
                                            toaster.show(
                                                resources.getString(
                                                    R.string.backup_page_delete_failed,
                                                    err.message ?: ""
                                                ),
                                                type = ToastType.Error
                                            )
                                        }
                                    }
                                },
                                onRestore = { restoreItem ->
                                    pendingRestoreItem = restoreItem
                                },
                            )
                        }
                    }
                }.onError {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.backup_page_loading_failed, it.message ?: ""),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }.onLoading {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularWavyProgressIndicator()
                    }
                }
            }
        }
    }

    pendingRestoreItem?.let { item ->
        RestoreConfirmDialog(
            items = settings.backupItems,
            onConfirm = { mode, _ ->
                pendingRestoreItem = null
                performRestore(item, mode)
            },
            onDismissRequest = { pendingRestoreItem = null },
        )
    }
}

@Composable
private fun BackupStatusCard(
    title: String,
    lastBackupText: String,
    fileSummaryText: String,
) {
    CardGroup {
        item(
            headlineContent = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            supportingContent = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = lastBackupText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = fileSummaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
        )
    }
}

@Composable
private fun S3BackupItemCard(
    item: S3BackupItem,
    isRestoring: Boolean = false,
    buttonsEnabled: Boolean = true,
    onDelete: (S3BackupItem) -> Unit = {},
    onRestore: (S3BackupItem) -> Unit = {},
) {
    CardGroup {
        item(
            headlineContent = {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            supportingContent = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.lastModified.toLocalDateTime(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = item.size.fileSizeToString(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                onDelete(item)
                            },
                            enabled = buttonsEnabled && !isRestoring
                        ) {
                            Text(stringResource(R.string.backup_page_delete))
                        }
                        Button(
                            onClick = {
                                onRestore(item)
                            },
                            enabled = buttonsEnabled && !isRestoring
                        ) {
                            if (isRestoring) {
                                CircularWavyProgressIndicator(
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                if (isRestoring) {
                                    stringResource(R.string.backup_page_restoring)
                                } else {
                                    stringResource(R.string.backup_page_restore_now)
                                }
                            )
                        }
                    }
                }
            },
        )
    }
}
