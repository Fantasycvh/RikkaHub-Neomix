package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import kotlin.uuid.Uuid
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.entity.ManagedFileEntity
import app.androidrik.rikkahub.data.files.*
import app.androidrik.rikkahub.ui.components.files.BatchRenameDialog
import app.androidrik.rikkahub.ui.components.files.RenameItem
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.fileSizeToString
import app.androidrik.rikkahub.utils.prepareShareUri
import app.androidrik.rikkahub.utils.shareFile
import app.androidrik.rikkahub.utils.toLocalDateTime
import coil3.compose.AsyncImage
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.File
import com.composables.icons.lucide.Import
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.io.File as JavaFile
import java.time.Instant
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

internal fun openConversationFromFiles(navigator: Navigator, conversationId: String): Boolean {
    val parsed = runCatching { Uuid.parse(conversationId) }.getOrNull() ?: return false
    navigateToChatPage(navigator, parsed)
    return true
}

@Composable
fun SettingFilesPage(
    embedded: Boolean = false,
    filesManager: FilesManager = koinInject(),
    vm: SettingFilesVM = koinViewModel(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val settingsStore: SettingsStore = koinInject()
    val settings = LocalSettings.current
    val navController = LocalNavController.current
    val refsState by vm.refs.collectAsState()
    val folders = remember { listOf(FileFolders.UPLOAD, FileFolders.EXPORTS) }
    var selectedFolder by remember { mutableStateOf(FileFolders.UPLOAD) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    val busy = vm.busy
    var picking by remember { mutableStateOf(false) }
    var importFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var showRetentionDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<ManagedFileEntity>?>(null) }
    var pendingRename by remember { mutableStateOf<List<ManagedFileEntity>?>(null) }
    val report = vm.report
    var pendingConversationFile by remember { mutableStateOf<ManagedFileEntity?>(null) }
    val files by remember(selectedFolder) { filesManager.observe(selectedFolder) }.collectAsState(initial = emptyList())
    val selectedFiles = files.filter { it.id in selectedIds }
    val enabled = !busy && !picking


    fun clearSelection() { selectedIds = emptySet(); selectionMode = false }
    fun toggle(file: ManagedFileEntity) {
        selectionMode = true
        selectedIds = if (file.id in selectedIds) selectedIds - file.id else selectedIds + file.id
    }
    LaunchedEffect(report, vm.failure) {
        report?.let { (title, results) ->
            clearSelection()
            if (results.none { it.error != null }) {
                toaster.show(context.getString(R.string.setting_files_page_operate_success_toast, title, results.size))
                vm.dismissResult()
            }
        }
        vm.failure?.let { (title, message) ->
            toaster.show(context.getString(R.string.setting_files_page_operate_failed_toast, title, message))
            vm.dismissResult()
        }
    }
    BackHandler(selectionMode && enabled) { clearSelection() }
    LaunchedEffect(files) { selectedIds = selectedIds.intersect(files.map { it.id }.toSet()) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        picking = false
        val folder = importFolder.also { importFolder = null }
        if (uris.isNotEmpty() && folder != null) {
            vm.operate(context.getString(R.string.common_import)) { filesManager.importMany(folder, uris) }
        }
    }

    pendingDelete?.let { targets ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.setting_files_page_delete_files_title, targets.size)) },
            text = { Text(stringResource(R.string.setting_files_page_delete_files_message, targets.sumOf { it.sizeBytes }.fileSizeToString())) },
            confirmButton = { TextButton(enabled = enabled, onClick = {
                pendingDelete = null
                vm.operate(context.getString(R.string.common_delete)) { filesManager.deleteMany(targets) }
            }) { Text(stringResource(R.string.setting_files_page_delete_selected_button, targets.size)) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    pendingRename?.let { targets ->
        BatchRenameDialog(
            items = targets.map { RenameItem(it.id.toString(), it.displayName) },
            onDismiss = { pendingRename = null },
            onConfirm = { names ->
                pendingRename = null
                vm.operate(context.getString(R.string.common_rename)) { filesManager.renameMany(targets, names) }
            },
        )
    }
    report?.takeIf { (_, results) -> results.any { it.error != null } }?.let { (title, results) ->
        AlertDialog(
            onDismissRequest = vm::dismissResult,
            title = { Text(stringResource(R.string.setting_files_page_report_title, title, results.count { it.error == null }, results.count { it.error != null })) },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                results.filter { it.error != null }.forEach { Text("${it.name}\n${it.error}", modifier = Modifier.padding(bottom = 12.dp)) }
            } },
            confirmButton = { TextButton(onClick = vm::dismissResult) { Text(stringResource(R.string.common_got_it)) } },
        )
    }
    if (showRetentionDialog) {
        // 本地输入是唯一权威（AGENTS.md IME 规则 4）：对话框每次打开重新装配，不用外部值做 remember key，
        // 否则异步回流会在活跃输入中重置光标
        var daysText by remember { mutableStateOf(settings.exportRetentionDays.toString()) }
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            title = { Text(stringResource(R.string.setting_page_export_retention)) },
            text = { Column {
                Text(stringResource(R.string.setting_page_export_retention_desc))
                OutlinedTextField(value = daysText, onValueChange = { daysText = it.filter(Char::isDigit).take(4) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { TextButton(onClick = {
                val days = daysText.toIntOrNull() ?: DEFAULT_EXPORT_RETENTION_DAYS
                scope.launch { settingsStore.update { it.copy(exportRetentionDays = days.coerceIn(0, EXPORT_RETENTION_DAYS_MAX)) } }
                showRetentionDialog = false
            }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { TextButton(onClick = { showRetentionDialog = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    pendingConversationFile?.let { target ->
        val rows = refsState.refs[target.relativePath].orEmpty()
            .mapNotNull { refsState.titles[it] }
            .sortedByDescending { it.updateAt }
        ModalBottomSheet(onDismissRequest = { pendingConversationFile = null }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(stringResource(R.string.setting_files_conversations_sheet_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                rows.forEach { row ->
                    ListItem(
                        headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(remember(row.updateAt) { Instant.ofEpochMilli(row.updateAt).toLocalDateTime() }) },
                        modifier = Modifier.clickable(enabled = enabled) {
                            pendingConversationFile = null
                            openConversationFromFiles(navController, row.id)
                        },
                    )
                }
            }
        }
    }

    // 页面内容只装配一次，独立壳（旧路由）与「存储与缓存」内嵌 Tab 共用，零复制
    val filesBody: @Composable (Modifier) -> Unit = { outerModifier ->
        Column(modifier = outerModifier.settingAnchor("storage.files_content")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                folders.forEach { folder ->
                    FilterChip(selected = folder == selectedFolder, enabled = enabled, modifier = Modifier.settingAnchor(if (folder == FileFolders.UPLOAD) "storage.folder_upload" else "storage.folder_exports"),
                        onClick = { if (selectedFolder != folder) { clearSelection(); selectedFolder = folder } },
                        label = { Text(if (folder == FileFolders.UPLOAD) stringResource(R.string.setting_files_page_folder_upload) else stringResource(R.string.setting_files_page_folder_exports)) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    TextButton(enabled = enabled && selectedFiles.isNotEmpty(), onClick = { pendingRename = selectedFiles.toList() }) { Icon(Lucide.Pencil, null); Text(stringResource(R.string.common_rename)) }
                    TextButton(enabled = enabled && selectedFiles.isNotEmpty(), onClick = { pendingDelete = selectedFiles.toList() }) { Icon(Lucide.Trash2, null); Text(stringResource(R.string.setting_files_page_delete_count_button, selectedFiles.size)) }
                } else {
                    TextButton(enabled = enabled, onClick = {
                        importFolder = selectedFolder
                        picking = true
                        try { importLauncher.launch(arrayOf("*/*")) }
                        catch (failure: Exception) {
                            picking = false
                            importFolder = null
                            toaster.show(context.getString(R.string.setting_files_page_file_picker_error_toast, failure.message))
                        }
                    }) { Icon(Lucide.Import, null); Text(stringResource(R.string.setting_files_page_batch_import)) }
                    TextButton(enabled = enabled && files.isNotEmpty(), onClick = { pendingDelete = files.toList() }) { Icon(Lucide.Trash2, null); Text(stringResource(R.string.setting_files_page_clear_folder)) }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (files.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(if (selectedFolder == FileFolders.EXPORTS) R.string.setting_files_page_exports_empty_hint else R.string.setting_files_page_no_files))
                }
            } else {
                LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp), verticalItemSpacing = 8.dp, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(files, key = { it.id }) { file ->
                        val conversationIds = refsState.refs[file.relativePath].orEmpty()
                        val firstConversationId = conversationIds.firstOrNull()
                        val conversationLabel = when {
                            !refsState.ready || conversationIds.isEmpty() -> null
                            conversationIds.size == 1 && firstConversationId != null ->
                                refsState.titles[firstConversationId]?.title
                            else -> stringResource(R.string.setting_files_conversations_count, conversationIds.size)
                        }
                        val onOpenConversation: (() -> Unit)? = when {
                            conversationLabel == null || firstConversationId == null -> null
                            conversationIds.size == 1 -> {
                                { openConversationFromFiles(navController, firstConversationId) }
                            }
                            else -> {
                                { pendingConversationFile = file }
                            }
                        }
                        FileItem(file, filesManager.getFile(file), selectionMode, file.id in selectedIds, enabled,
                            conversationLabel = conversationLabel, onOpenConversation = onOpenConversation,
                            onToggle = { toggle(file) }, onRename = { pendingRename = listOf(file) },
                            onDelete = { pendingDelete = listOf(file) }, onShare = {
                                scope.launch {
                                    try {
                                        val uri = context.prepareShareUri(filesManager.getFile(file), file.displayName)
                                        context.shareFile(uri, file.mimeType, title = file.displayName)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        toaster.show(context.getString(R.string.setting_files_page_share_failed_toast, failure.message))
                                    }
                                }
                            })
                    }
                }
            }
        }
    }

    if (embedded) {
        // 内嵌（「存储与缓存」Tab 0）：外壳由 SettingStorageHubPage 提供，这里只补一条内容级工具条，
        // 保留原 TopAppBar 的全部动作（保留天数 / 多选 / 全选 / 退出选择），不丢能力。
        Column(Modifier.fillMaxSize()) {
            FilesEmbeddedToolbar(
                selectionMode = selectionMode,
                selectedCount = selectedFiles.size,
                allSelected = selectedFiles.size == files.size && files.isNotEmpty(),
                enabled = enabled,
                hasFiles = files.isNotEmpty(),
                onClearSelection = { clearSelection() },
                onToggleSelectAll = {
                    selectedIds = if (selectedFiles.size == files.size) emptySet() else files.map { it.id }.toSet()
                },
                onRetention = { showRetentionDialog = true },
                onEnterSelection = { selectionMode = true },
            )
            filesBody(Modifier.fillMaxWidth().weight(1f))
        }
    } else {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(if (selectionMode) stringResource(R.string.setting_files_page_selected_count, selectedFiles.size) else stringResource(R.string.setting_files_page_title)) },
                    navigationIcon = {
                        if (selectionMode) IconButton(enabled = enabled, onClick = { clearSelection() }) { Icon(Lucide.X, stringResource(R.string.media_creation_page_exit_selection)) }
                        else BackButton()
                    },
                    actions = {
                        if (selectionMode) {
                            TextButton(enabled = enabled && files.isNotEmpty(), onClick = {
                                selectedIds = if (selectedFiles.size == files.size) emptySet() else files.map { it.id }.toSet()
                            }) { Text(if (selectedFiles.size == files.size && files.isNotEmpty()) stringResource(R.string.media_creation_page_deselect_all) else stringResource(R.string.imggen_page_select_all)) }
                        } else {
                            IconButton(enabled = enabled, onClick = { showRetentionDialog = true }) { Icon(Lucide.Timer, stringResource(R.string.setting_files_page_export_retention_content_description)) }
                            IconButton(enabled = enabled && files.isNotEmpty(), onClick = { selectionMode = true }) { Icon(Lucide.ListChecks, stringResource(R.string.setting_files_page_select_files_content_description)) }
                        }
                    }, scrollBehavior = scrollBehavior, colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            filesBody(Modifier.fillMaxSize().padding(innerPadding))
        }
    }
}

/** 内嵌模式的内容级工具条：等价于独立页 TopAppBar 的动作集合（多选态切换为「已选/全选」）。 */
@Composable
private fun FilesEmbeddedToolbar(
    selectionMode: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    enabled: Boolean,
    hasFiles: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onRetention: () -> Unit,
    onEnterSelection: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            IconButton(enabled = enabled, onClick = onClearSelection) {
                Icon(Lucide.X, stringResource(R.string.media_creation_page_exit_selection))
            }
            Text(
                text = stringResource(R.string.setting_files_page_selected_count, selectedCount),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = enabled && hasFiles, onClick = onToggleSelectAll) {
                Text(
                    if (allSelected) stringResource(R.string.media_creation_page_deselect_all)
                    else stringResource(R.string.imggen_page_select_all)
                )
            }
        } else {
            Spacer(Modifier.weight(1f))
            IconButton(enabled = enabled, onClick = onRetention, modifier = Modifier.settingAnchor("storage.export_retention")) {
                Icon(Lucide.Timer, stringResource(R.string.setting_files_page_export_retention_content_description))
            }
            IconButton(enabled = enabled && hasFiles, onClick = onEnterSelection) {
                Icon(Lucide.ListChecks, stringResource(R.string.setting_files_page_select_files_content_description))
            }
        }
    }
}

@Composable
private fun FileItem(
    file: ManagedFileEntity, fileOnDisk: JavaFile, selectionMode: Boolean, selected: Boolean, enabled: Boolean,
    conversationLabel: String?, onOpenConversation: (() -> Unit)?,
    onToggle: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onShare: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(enabled = enabled,
            onClick = { if (selectionMode) onToggle() else onShare() }, onLongClick = onToggle),
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else CustomColors.listItemColors.containerColor),
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (file.mimeType.startsWith("image/")) AsyncImage(model = fileOnDisk, contentDescription = file.displayName,
                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentAlignment = Alignment.Center) { Icon(Lucide.File, null) }
            if (selectionMode) Checkbox(checked = selected, enabled = enabled, onCheckedChange = { onToggle() }, modifier = Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(file.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(file.mimeType, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(file.sizeBytes.fileSizeToString(), style = MaterialTheme.typography.bodySmall)
            // 会话行独立可点（卡片点击=分享），不是分享语义的一部分
            if (!selectionMode && conversationLabel != null && onOpenConversation != null) {
                Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onOpenConversation),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Lucide.MessageCircle, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(conversationLabel, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!selectionMode) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(enabled = enabled, onClick = onRename) { Icon(Lucide.Pencil, stringResource(R.string.common_rename)) }
            IconButton(enabled = enabled, onClick = onShare) { Icon(Lucide.Share2, stringResource(R.string.setting_files_page_share_content_description)) }
            IconButton(enabled = enabled, onClick = onDelete) { Icon(Lucide.Trash2, stringResource(R.string.common_delete)) }
        }
    }
}
