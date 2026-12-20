package app.androidrik.rikkahub.ui.pages.extensions.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.androidrik.rikkahub.ui.components.ui.AppFloatingActionButton as FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Puzzle
import app.androidrik.rikkahub.data.files.InvalidSkillDir
import app.androidrik.rikkahub.data.files.InvalidSkillReason
import app.androidrik.rikkahub.data.files.SkillCategoryFilter
import app.androidrik.rikkahub.data.files.SkillUpdatePlan
import app.androidrik.rikkahub.data.files.SkillMetadata
import app.androidrik.rikkahub.data.files.SkillValidationException
import app.androidrik.rikkahub.data.files.SkillValidator
import app.androidrik.rikkahub.data.files.filterSkills
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.components.ai.SkillCategoryFilterSaver
import app.androidrik.rikkahub.ui.components.ai.SkillFilterBar
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.RikkaConfirmDialog
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import app.androidrik.rikkahub.utils.rememberSaveableText
import org.koin.androidx.compose.koinViewModel

@Composable
fun SkillsPage() {
    val navController = LocalNavController.current
    val vm = koinViewModel<SkillsVM>()
    val skills by vm.skills.collectAsStateWithLifecycle()
    val invalidSkillDirs by vm.invalidSkillDirs.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val updates by vm.updates.collectAsStateWithLifecycle()
    val updateErrors by vm.updateErrors.collectAsStateWithLifecycle()
    val backups by vm.backups.collectAsStateWithLifecycle()
    val backgroundChecks by vm.backgroundChecks.collectAsStateWithLifecycle()
    val autoCheckSettings by vm.autoCheckSettings.collectAsStateWithLifecycle()
    val cachedChecks = remember(backgroundChecks, skills) { backgroundChecks.validRecords(skills) }
    var showAutoCheckSettings by rememberSaveable { mutableStateOf(false) }
    var sourceTarget by remember { mutableStateOf<SkillMetadata?>(null) }
    var updateTarget by remember { mutableStateOf<SkillUpdatePlan?>(null) }
    var confirmBatch by remember { mutableStateOf(false) }
    var showBackups by remember { mutableStateOf(false) }
    var exportPath by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val resources = LocalResources.current
    var showImportSheet by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<SkillMetadata?>(null) }
    var invalidDeleteTarget by remember { mutableStateOf<InvalidSkillDir?>(null) }
    // #1901：搜索 + 单分类（纯前端过滤，不改数据）
    var query by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable(stateSaver = SkillCategoryFilterSaver) {
        mutableStateOf<SkillCategoryFilter>(SkillCategoryFilter.All)
    }
    val filteredSkills = remember(skills, query, categoryFilter) {
        skills.filterSkills(query = query, category = categoryFilter)
    }
    // 无效目录不是技能，没有分类可筛；只在搜索时按目录名过滤，避免用户搜不到自己的垃圾目录
    val filteredInvalidSkillDirs = remember(invalidSkillDirs, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) invalidSkillDirs
        else invalidSkillDirs.filter { it.dirName.contains(keyword, ignoreCase = true) }
    }
    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val path = exportPath
        if (uri != null && path != null) vm.exportBackup(path, uri) { toaster.show(it) }
    }
    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.importSkillFromFile(context, uri) { success, message ->
            if (success) {
                toaster.show(resources.getString(R.string.skills_page_import_success, message))
            } else {
                toaster.show(resources.getString(R.string.skills_page_import_failed, message))
            }
        }
    }

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.skills_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { if (!busy) showImportSheet = true }) {
                Icon(HugeIcons.Add01, contentDescription = stringResource(R.string.skills_page_add_title))
            }
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = 16.dp + 72.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "skill-updates") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.checkUpdates() }, enabled = !busy && skills.any { it.source != null }) { Text(stringResource(R.string.skills_check_all_updates)) }
                        TextButton(onClick = { confirmBatch = true }, enabled = !busy && updates.values.any { it.changes.any }) { Text(stringResource(R.string.skills_update_all)) }
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    TextButton(onClick = { showAutoCheckSettings = true }) {
                        Text(stringResource(if (autoCheckSettings.enabled) R.string.skills_auto_check_on else R.string.skills_auto_check_off))
                    }
                    if (cachedChecks.isNotEmpty()) {
                        Text(stringResource(R.string.skills_cached_checks_summary, cachedChecks.values.count { it.available }, cachedChecks.values.count { it.error != null }),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (backups.isNotEmpty()) {
                        TextButton(onClick = { showBackups = true }, enabled = !busy) { Text(stringResource(R.string.skills_export_pre_update_backups, backups.size)) }
                    }
                }
            }
            if (skills.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Puzzle,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.skills_page_empty_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.skills_page_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item {
                    SkillFilterBar(
                        skills = skills,
                        query = query,
                        onQueryChange = { query = it },
                        category = categoryFilter,
                        onCategoryChange = { categoryFilter = it },
                    )
                }
                if (filteredSkills.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.skills_filter_no_result),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                        )
                    }
                }
                items(filteredSkills, key = { it.skillDir.absolutePath }) { skill ->
                    SkillCard(
                        skill = skill,
                        onClick = { navController.navigate(Screen.SkillDetail(skill.name)) },
                        onDelete = { if (!busy) deleteTarget = skill },
                        enabled = !busy,
                        status = updateErrors[skill.name] ?: updates[skill.name]?.let {
                            (if (it.changes.any) it.changes.toString() else stringResource(R.string.skills_status_no_remote_changes)) +
                                (if (it.localChanges.any) stringResource(R.string.skills_status_local_changes_suffix) else "")
                        } ?: cachedChecks[skill.name]?.let { cached ->
                            val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(cached.checkedAt))
                            (cached.error?.let { stringResource(R.string.skills_status_check_failed, it) }
                                ?: stringResource(if (cached.available) R.string.skills_status_update_available else R.string.skills_status_last_check_up_to_date)) + " · $time"
                        },
                        canUpdate = updates[skill.name]?.let { it.changes.any || it.localChanges.any } == true,
                        onCheck = { vm.checkUpdates(skill.name) },
                        onUpdate = { updateTarget = updates[skill.name] },
                        onSource = { sourceTarget = skill },
                    )
                }
            }

            // 空目录、缺少 SKILL.md 等无法识别的目录不会出现在技能列表里，单独列出供清理
            if (filteredInvalidSkillDirs.isNotEmpty()) {
                item(key = "invalid_skill_dirs") {
                    InvalidSkillDirsCard(
                        dirs = filteredInvalidSkillDirs,
                        enabled = !busy,
                        onDelete = { invalidDeleteTarget = it },
                    )
                }
            }
        }
    }

    if (showAutoCheckSettings) {
        ModalBottomSheet(onDismissRequest = { showAutoCheckSettings = false }) {
            val permission = app.androidrik.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState()
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.skills_auto_check_sheet_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.skills_auto_check_sheet_desc))
                SkillAutoCheckToggle(stringResource(R.string.skills_auto_check_enable), autoCheckSettings.enabled) { enabled ->
                    vm.configureAutoCheck { it.copy(enabled = enabled) }
                }
                SkillAutoCheckToggle(stringResource(R.string.skills_auto_check_unmetered), autoCheckSettings.unmeteredOnly) { enabled ->
                    vm.configureAutoCheck { it.copy(unmeteredOnly = enabled) }
                }
                SkillAutoCheckToggle(stringResource(R.string.skills_auto_check_notify), autoCheckSettings.notifications) { enabled ->
                    vm.configureAutoCheck { it.copy(notifications = enabled) }
                }
                if (autoCheckSettings.enabled && autoCheckSettings.notifications && permission != null && !permission.allPermissionsGranted) {
                    app.androidrik.rikkahub.ui.components.ui.permission.NotificationPermissionCard(permission)
                }
                Text(stringResource(R.string.skills_auto_check_notify_hint), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text(stringResource(R.string.skills_auto_check_system_notif)) }
                TextButton(onClick = { showAutoCheckSettings = false }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.conversation_order_done)) }
            }
        }
    }

    if (showImportSheet) {
        SkillImportSheet(
            onDismiss = { showImportSheet = false },
            onAddManually = {
                showImportSheet = false
                showAddDialog = true
            },
            onImportFromFile = {
                showImportSheet = false
                fileImportLauncher.launch(
                    arrayOf(
                        "text/*",
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                    )
                )
            },
            onImportFromGitHub = {
                showImportSheet = false
                showImportDialog = true
            },
        )
    }

    if (showAddDialog) {
        AddSkillDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, content ->
                vm.saveSkill(name, content) { success ->
                    showAddDialog = false
                    if (!success) {
                        toaster.show(resources.getString(R.string.skills_page_save_failed))
                    }
                }
            },
        )
    }

    if (showImportDialog) {
        ImportSkillDialog(
            onDismiss = { showImportDialog = false },
            onConfirm = { repoUrl ->
                vm.importSkillFromGitHub(repoUrl) { success, message ->
                    showImportDialog = false
                    if (success) {
                        toaster.show(resources.getString(R.string.skills_page_import_success, message))
                    } else {
                        toaster.show(resources.getString(R.string.skills_page_import_failed, message))
                    }
                }
            },
        )
    }

    sourceTarget?.let { target ->
        ImportSkillDialog(
            title = stringResource(R.string.skills_bind_source_title, target.name),
            description = stringResource(R.string.skills_bind_source_desc),
            confirmLabel = stringResource(R.string.skills_bind_source_confirm),
            initialUrl = target.source?.url.orEmpty(),
            onDismiss = { sourceTarget = null },
            onConfirm = { url ->
                vm.attachSource(target.name, url) { _, message -> sourceTarget = null; toaster.show(message) }
            },
        )
    }
    updateTarget?.let { plan ->
        AlertDialog(
            onDismissRequest = { updateTarget = null },
            title = { Text(stringResource(R.string.skills_update_single_title, plan.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(plan.changes.toString())
                    Text(stringResource(R.string.skills_update_single_commit, plan.remote.commit.take(12)))
                    if (plan.localChanges.any) Text(stringResource(R.string.skills_update_single_local_warning, plan.localChanges.toString()))
                }
            },
            confirmButton = { TextButton(onClick = {
                updateTarget = null
                vm.updateSkills(listOf(plan), overwriteLocal = true) { toaster.show(it) }
            }) { Text(stringResource(if (plan.localChanges.any) R.string.skills_update_backup_and_overwrite else R.string.skills_update_confirm)) } },
            dismissButton = { TextButton(onClick = { updateTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmBatch) {
        AlertDialog(
            onDismissRequest = { confirmBatch = false },
            title = { Text(stringResource(R.string.skills_update_all_title)) },
            text = { Text(stringResource(R.string.skills_update_all_desc, updates.values.count { it.changes.any && !it.localChanges.any }, updates.values.count { it.changes.any && it.localChanges.any })) },
            confirmButton = { TextButton(onClick = {
                confirmBatch = false
                vm.updateSkills(updates.values.filter { it.changes.any }, overwriteLocal = false) { toaster.show(it) }
            }) { Text(stringResource(R.string.skills_update_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmBatch = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showBackups) {
        ModalBottomSheet(onDismissRequest = { showBackups = false }) {
            LazyColumn(Modifier.fillMaxWidth().padding(16.dp)) {
                item { Text(stringResource(R.string.skills_pre_update_backups_title), style = MaterialTheme.typography.titleLarge) }
                items(backups, key = { it }) { path ->
                    TextButton(onClick = {
                        exportPath = path
                        showBackups = false
                        backupExportLauncher.launch(java.io.File(path).name)
                    }) { Text(java.io.File(path).name) }
                }
            }
        }
    }

    RikkaConfirmDialog(
        show = deleteTarget != null,
        title = stringResource(R.string.skills_page_delete_title),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            deleteTarget?.let { vm.deleteSkill(it) }
            deleteTarget = null
        },
        onDismiss = { deleteTarget = null },
    ) {
        Text(stringResource(R.string.skills_page_delete_message, deleteTarget?.name ?: ""))
    }

    RikkaConfirmDialog(
        show = invalidDeleteTarget != null,
        title = stringResource(R.string.skills_page_delete_dir_title),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            invalidDeleteTarget?.let { vm.deleteInvalidSkillDir(it.dirName) }
            invalidDeleteTarget = null
        },
        onDismiss = { invalidDeleteTarget = null },
    ) {
        Text(stringResource(R.string.skills_page_delete_dir_message, invalidDeleteTarget?.dirName.orEmpty()))
    }
}

@Composable
private fun invalidSkillReasonText(reason: InvalidSkillReason): String = stringResource(
    when (reason) {
        InvalidSkillReason.MissingSkillMd -> R.string.skills_page_invalid_reason_missing_skill_md
        InvalidSkillReason.MissingName -> R.string.skills_page_invalid_reason_missing_name
        InvalidSkillReason.MissingDescription -> R.string.skills_page_invalid_reason_missing_description
        InvalidSkillReason.ReadFailed -> R.string.skills_page_invalid_reason_read_failed
    }
)

/**
 * 「无法识别的文件夹」分组。
 *
 * 这些目录是用户在 App 外往 /skills/ 放东西留下的（空目录、写了一半的 SKILL.md），
 * 进不了技能列表也删不掉，必须给一个明确的出口；删除按钮只删目录，不动任何有效技能。
 */
@Composable
private fun InvalidSkillDirsCard(
    dirs: List<InvalidSkillDir>,
    enabled: Boolean,
    onDelete: (InvalidSkillDir) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.skills_page_invalid_dirs_title),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            dirs.forEach { dir ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert01,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = dir.dirName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = invalidSkillReasonText(dir.reason),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDelete(dir) }, enabled = enabled) {
                        Icon(
                            imageVector = HugeIcons.Delete01,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillCard(
    skill: SkillMetadata,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
    status: String?,
    canUpdate: Boolean,
    onCheck: () -> Unit,
    onUpdate: () -> Unit,
    onSource: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = if (skill.builtin) 16.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = HugeIcons.Puzzle,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = skill.name,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Text(
                    text = skill.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (skill.builtin) {
                    Text(
                        text = stringResource(R.string.skills_page_builtin_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                if (!skill.builtin) {
                    Text(skill.source?.let { "${it.repo.owner}/${it.repo.repo} · ${it.repo.branch}" } ?: stringResource(R.string.skills_source_unbound), style = MaterialTheme.typography.labelSmall)
                    if (status != null) Text(status, style = MaterialTheme.typography.bodySmall)
                    FlowRow {
                        TextButton(onClick = onSource, enabled = enabled) { Text(stringResource(R.string.skills_action_source)) }
                        if (skill.source != null) {
                            TextButton(onClick = onCheck, enabled = enabled) { Text(stringResource(R.string.skills_action_check)) }
                            if (canUpdate) TextButton(onClick = onUpdate, enabled = enabled) { Text(stringResource(R.string.skills_update_confirm)) }
                        }
                    }
                }
                if (!skill.category.isNullOrBlank()) {
                    Text(
                        text = skill.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!skill.compatibility.isNullOrBlank()) {
                    Text(
                        text = skill.compatibility,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            // 内置技能只读，不提供删除
            if (!skill.builtin) {
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(
                        imageVector = HugeIcons.Delete01,
                        contentDescription = stringResource(R.string.delete),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun SkillImportSheet(
    onDismiss: () -> Unit,
    onAddManually: () -> Unit,
    onImportFromFile: () -> Unit,
    onImportFromGitHub: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.skills_page_add_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SkillImportSheetItem(
                icon = { Icon(HugeIcons.Add01, contentDescription = null) },
                text = stringResource(R.string.skills_page_add_manually),
                onClick = onAddManually,
            )
            SkillImportSheetItem(
                icon = { Icon(HugeIcons.FileImport, contentDescription = null) },
                text = stringResource(R.string.skills_page_import_from_file),
                onClick = onImportFromFile,
            )
            SkillImportSheetItem(
                icon = { Icon(HugeIcons.Download01, contentDescription = null) },
                text = stringResource(R.string.skills_page_import_from_github),
                onClick = onImportFromGitHub,
            )
        }
    }
}

@Composable
private fun SkillImportSheetItem(
    icon: @Composable () -> Unit,
    text: String,
    onClick: () -> Unit,
) {
    ListItem(
        leadingContent = icon,
        headlineContent = { Text(text) },
        modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
    )
}

@Composable
private fun AddSkillDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, content: String) -> Unit,
) {
    var content by rememberSaveableText()

    // 与导入/AI 保存共用同一套校验：这里提前把「装进去也看不到」的名字挡在对话框里
    val validation = remember(content) { SkillValidator.validate(content) }
    val name = validation.getOrNull()
    val validationError = (validation.exceptionOrNull() as? SkillValidationException)?.error
    val nameError = content.isNotBlank() && name == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.skills_page_add_title)) },
        text = {
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text(stringResource(R.string.skills_page_skill_content_label)) },
                placeholder = {
                    Text(
                        stringResource(R.string.skills_page_content_placeholder),
                        fontFamily = FontFamily.Monospace,
                    )
                },
                supportingText = {
                    if (nameError) Text(
                        validationError?.localizedText().orEmpty(),
                        color = MaterialTheme.colorScheme.error
                    )
                    else if (name != null) Text(stringResource(R.string.skills_page_skill_name, name))
                    else Text(stringResource(R.string.skills_page_paste_hint))
                },
                isError = nameError,
                minLines = 8,
                maxLines = 14,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { name?.let { onConfirm(it, content) } },
                enabled = name != null,
            ) {
                Text(stringResource(R.string.skills_page_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ImportSkillDialog(
    title: String? = null,
    description: String? = null,
    confirmLabel: String? = null,
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onConfirm: (repoUrl: String) -> Unit,
) {
    var url by rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    var loading by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(title ?: stringResource(R.string.skills_page_import_from_github)) },
        text = {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = description ?: stringResource(R.string.skills_page_import_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.skills_page_repo_url_label)) },
                    placeholder = { Text("https://github.com/owner/repo", fontFamily = FontFamily.Monospace) },
                    supportingText = { Text(stringResource(R.string.skills_page_repo_url_hint)) },
                    singleLine = true,
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (loading) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.skills_page_downloading),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    loading = true
                    onConfirm(url)
                },
                enabled = url.isNotBlank() && !loading,
            ) {
                Text(confirmLabel ?: stringResource(R.string.skills_page_import_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !loading) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun SkillAutoCheckToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
