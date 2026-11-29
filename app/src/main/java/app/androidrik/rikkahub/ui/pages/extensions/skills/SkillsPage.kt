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
import androidx.compose.material3.Switch
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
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
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Puzzle
import app.androidrik.rikkahub.data.files.SkillCategoryFilter
import app.androidrik.rikkahub.data.files.SkillFrontmatterParser
import app.androidrik.rikkahub.data.files.SkillUpdatePlan
import app.androidrik.rikkahub.data.files.SkillMetadata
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
import org.koin.androidx.compose.koinViewModel

@Composable
fun SkillsPage() {
    val navController = LocalNavController.current
    val vm = koinViewModel<SkillsVM>()
    val skills by vm.skills.collectAsStateWithLifecycle()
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
    // #1901：搜索 + 单分类（纯前端过滤，不改数据）
    var query by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable(stateSaver = SkillCategoryFilterSaver) {
        mutableStateOf<SkillCategoryFilter>(SkillCategoryFilter.All)
    }
    val filteredSkills = remember(skills, query, categoryFilter) {
        skills.filterSkills(query = query, category = categoryFilter)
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
                        TextButton(onClick = { vm.checkUpdates() }, enabled = !busy && skills.any { it.source != null }) { Text("检查全部更新") }
                        TextButton(onClick = { confirmBatch = true }, enabled = !busy && updates.values.any { it.changes.any }) { Text("更新全部") }
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    TextButton(onClick = { showAutoCheckSettings = true }) {
                        Text(if (autoCheckSettings.enabled) "自动检查：已开启" else "自动检查：已关闭")
                    }
                    if (cachedChecks.isNotEmpty()) {
                        Text("已记录 ${cachedChecks.values.count { it.available }} 个可用更新 · ${cachedChecks.values.count { it.error != null }} 个检查失败",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (backups.isNotEmpty()) {
                        TextButton(onClick = { showBackups = true }, enabled = !busy) { Text("导出更新前备份（${backups.size}）") }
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
                            (if (it.changes.any) it.changes.toString() else "来源内容无更新") +
                                (if (it.localChanges.any) "；本地有修改" else "")
                        } ?: cachedChecks[skill.name]?.let { cached ->
                            val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(cached.checkedAt))
                            (cached.error?.let { "检查失败：$it" } ?: if (cached.available) "发现可用更新，请检查并确认" else "上次检查无更新") + " · $time"
                        },
                        canUpdate = updates[skill.name]?.let { it.changes.any || it.localChanges.any } == true,
                        onCheck = { vm.checkUpdates(skill.name) },
                        onUpdate = { updateTarget = updates[skill.name] },
                        onSource = { sourceTarget = skill },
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
                Text("自动检查技能更新", style = MaterialTheme.typography.titleLarge)
                Text("每日检查已绑定 GitHub 来源的技能。后台只检查并提醒，点击更新后再确认应用；系统省电策略可能延后执行。")
                SkillAutoCheckToggle("开启每日检查", autoCheckSettings.enabled) { enabled ->
                    vm.configureAutoCheck { it.copy(enabled = enabled) }
                }
                SkillAutoCheckToggle("仅限非计费网络", autoCheckSettings.unmeteredOnly) { enabled ->
                    vm.configureAutoCheck { it.copy(unmeteredOnly = enabled) }
                }
                SkillAutoCheckToggle("有更新时通知", autoCheckSettings.notifications) { enabled ->
                    vm.configureAutoCheck { it.copy(notifications = enabled) }
                }
                if (autoCheckSettings.enabled && autoCheckSettings.notifications && permission != null && !permission.allPermissionsGranted) {
                    app.androidrik.rikkahub.ui.components.ui.permission.NotificationPermissionCard(permission)
                }
                Text("关闭通知不影响检查，结果会保留在本页。", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("系统通知设置") }
                TextButton(onClick = { showAutoCheckSettings = false }, modifier = Modifier.align(Alignment.End)) { Text("完成") }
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
            title = "绑定 ${target.name} 的来源",
            description = "填入包含该技能 SKILL.md 的 GitHub 目录链接。绑定只记录来源，保留现有文件；随后可检查差异并选择更新。",
            confirmLabel = "绑定来源",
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
            title = { Text("更新 ${plan.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(plan.changes.toString())
                    Text("更新到 ${plan.remote.commit.take(12)}，同步替换全部技能文件。")
                    if (plan.localChanges.any) Text("检测到本地修改：${plan.localChanges}。确认后先保存完整 ZIP 备份，再覆盖本地内容；备份可在此页导出并重新导入恢复。")
                }
            },
            confirmButton = { TextButton(onClick = {
                updateTarget = null
                vm.updateSkills(listOf(plan), overwriteLocal = true) { toaster.show(it) }
            }) { Text(if (plan.localChanges.any) "备份后覆盖" else "更新") } },
            dismissButton = { TextButton(onClick = { updateTarget = null }) { Text("取消") } },
        )
    }
    if (confirmBatch) {
        AlertDialog(
            onDismissRequest = { confirmBatch = false },
            title = { Text("更新全部技能") },
            text = { Text("将更新 ${updates.values.count { it.changes.any && !it.localChanges.any }} 个技能，跳过 ${updates.values.count { it.changes.any && it.localChanges.any }} 个有本地修改的技能。失败项目可单独重试。") },
            confirmButton = { TextButton(onClick = {
                confirmBatch = false
                vm.updateSkills(updates.values.filter { it.changes.any }, overwriteLocal = false) { toaster.show(it) }
            }) { Text("更新") } },
            dismissButton = { TextButton(onClick = { confirmBatch = false }) { Text("取消") } },
        )
    }
    if (showBackups) {
        ModalBottomSheet(onDismissRequest = { showBackups = false }) {
            LazyColumn(Modifier.fillMaxWidth().padding(16.dp)) {
                item { Text("更新前备份", style = MaterialTheme.typography.titleLarge) }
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
            deleteTarget?.let { vm.deleteSkill(it.name) }
            deleteTarget = null
        },
        onDismiss = { deleteTarget = null },
    ) {
        Text(stringResource(R.string.skills_page_delete_message, deleteTarget?.name ?: ""))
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
                    Text(skill.source?.let { "${it.repo.owner}/${it.repo.repo} · ${it.repo.branch}" } ?: "未绑定来源", style = MaterialTheme.typography.labelSmall)
                    if (status != null) Text(status, style = MaterialTheme.typography.bodySmall)
                    FlowRow {
                        TextButton(onClick = onSource, enabled = enabled) { Text("来源") }
                        if (skill.source != null) {
                            TextButton(onClick = onCheck, enabled = enabled) { Text("检查") }
                            if (canUpdate) TextButton(onClick = onUpdate, enabled = enabled) { Text("更新") }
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
    var content by rememberSaveable { mutableStateOf("") }

    val name = remember(content) {
        SkillFrontmatterParser.parse(content)["name"]?.trim() ?: ""
    }
    val nameError = content.isNotBlank() && name.isBlank()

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
                        stringResource(R.string.skills_page_name_error),
                        color = MaterialTheme.colorScheme.error
                    )
                    else if (name.isNotBlank()) Text(stringResource(R.string.skills_page_skill_name, name))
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
                onClick = { onConfirm(name, content) },
                enabled = name.isNotBlank() && !nameError,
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
