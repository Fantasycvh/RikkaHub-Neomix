package app.androidrik.rikkahub.ui.pages.setting

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextFieldDefaults
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppSkinHeroCard
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.AppTextField
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book02
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Bookshelf01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Clapping01
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Megaphone01
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Time02
import app.androidrik.rikkahub.BuildConfig
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.isNotConfigured
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.permission.LocalNetworkPermissionCard
import app.androidrik.rikkahub.ui.components.ui.permission.NotificationPermissionCard
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.rememberLocalNetworkPermissionState
import app.androidrik.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.UserProfileEditSheet
import app.androidrik.rikkahub.ui.components.ui.UserProfileLeadingAvatar
import app.androidrik.rikkahub.ui.components.ui.compactModelChipLabel
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchCatalog
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchMatcher
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchPreparer
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import app.androidrik.rikkahub.ui.pages.setting.search.formatSettingSearchBreadcrumb
import app.androidrik.rikkahub.ui.pages.setting.search.openSettingSearchResult
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.AppSkinRegistry
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.utils.openUrl
import app.androidrik.rikkahub.utils.plus
import app.androidrik.rikkahub.web.WebServerManager
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SettingPage(vm: SettingVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val showFeatureShortcut = LocalAppSkin.current.skin.hero.gradientFor(LocalDarkMode.current) != null
    val filesManager: FilesManager = koinInject()
    val webServerManager: WebServerManager = koinInject()
    val webServerState by webServerManager.state.collectAsStateWithLifecycle()
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    val activeSkinName = skins.firstOrNull { it.id == settings.displaySetting.appSkinId }?.localizedName()
    val summaries = remember(settings, webServerState, activeSkinName) {
        resolveSettingHomeSummaries(
            settings = settings,
            webServerState = webServerState,
            skinName = activeSkinName,
        )
    }
    val localNetworkPermission = rememberLocalNetworkPermissionState()
    localNetworkPermission?.let { PermissionManager(it) }
    val notificationPermission = rememberNotificationPermissionState()
    notificationPermission?.let { PermissionManager(it) }
    val layoutDirection = LocalLayoutDirection.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val searchState = rememberTextFieldState()
    val query = searchState.text.toString()
    val searchPreparer = remember { SettingSearchPreparer() }
    val preparedEntries = remember(configuration, resources, settings.taskCenterEnabled, settings.activeLanguagePackId, searchPreparer) {
        searchPreparer.prepare(
            cacheKey = "${settings.activeLanguagePackId}|${settings.taskCenterEnabled}|${configuration.hashCode()}",
            entries = SettingSearchCatalog.entriesFor(settings.taskCenterEnabled),
            titleOf = { resources.getString(it) },
            descriptionOf = { resources.getString(it) },
        )
    }
    val searchHits = remember(query, preparedEntries) {
        if (query.isBlank()) emptyList()
        else SettingSearchMatcher.searchPrepared(query = query, prepared = preparedEntries)
    }
    BackHandler(enabled = query.isNotBlank()) { searchState.clearText() }
    var showUserProfileSheet by remember { mutableStateOf(false) }
    val pendingReveal by SettingSearchReveal.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingReveal?.token) {
        val req = pendingReveal ?: return@LaunchedEffect
        if (req.target.route == Screen.Setting && req.target.foldId == SettingAdvancedSection.USER_PROFILE) {
            showUserProfileSheet = true
            SettingSearchReveal.complete(req.token)
        }
    }

    GlassTopBarScaffold(
        displaySetting = settings.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(text = stringResource(R.string.settings))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors)
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                ),
        ) {
            InlineSettingSearchField(
                state = searchState,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (query.isNotBlank()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .imePadding(),
                    contentPadding = PaddingValues(
                        start = 8.dp,
                        end = 8.dp,
                        top = 4.dp,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (searchHits.isEmpty()) {
                        item("noResult") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.setting_global_search_no_result, query),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(R.string.setting_global_search_no_result_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        item("resultCount") {
                            Text(
                                text = stringResource(R.string.setting_global_search_result_count, searchHits.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                        items(searchHits, key = { it.entry.id }) { hit ->
                            CardGroup(modifier = Modifier.fillMaxWidth()) {
                                item(
                                    onClick = {
                                        openSettingSearchResult(
                                            navController = navController,
                                            currentRoute = Screen.Setting,
                                            entry = hit.entry,
                                            clearInlineQuery = { searchState.clearText() },
                                        )
                                    },
                                    headlineContent = { Text(stringResource(hit.entry.title)) },
                                    supportingContent = {
                                        val titleText = stringResource(hit.entry.title)
                                        val pageText = stringResource(hit.entry.pageTitle)
                                        val sectionText = hit.entry.section?.let { stringResource(it) }
                                        val breadcrumb = formatSettingSearchBreadcrumb(pageText, titleText, sectionText)
                                        if (breadcrumb.isNotEmpty() || hit.matchedInDescription) {
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                if (breadcrumb.isNotEmpty()) {
                                                    Text(
                                                        breadcrumb,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                if (hit.matchedInDescription) {
                                                    hit.entry.description?.let { desc ->
                                                        Text(
                                                            stringResource(desc),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        Icon(
                                            HugeIcons.ArrowRight01,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding()) + appSkinPagePadding(),
                    verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
                ) {
                    if (showFeatureShortcut) {
                item("featureShortcut") {
                    SettingFeatureShortcut(
                        taskCenterEnabled = settings.taskCenterEnabled,
                        onNavigate = { navController.navigate(it) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            if (settings.isNotConfigured()) {
                item {
                    ProviderConfigWarningCard(navController)
                }
            }

            if (localNetworkPermission?.allRequiredPermissionsGranted == false) {
                item("localNetworkPermission") {
                    LocalNetworkPermissionCard(
                        permissionState = localNetworkPermission,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            if (notificationPermission?.allRequiredPermissionsGranted == false) {
                item("notificationPermission") {
                    NotificationPermissionCard(
                        permissionState = notificationPermission,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            item("generalSettings") {
                val displayUserNickname = summaries.userNickname ?: stringResource(R.string.user_default_name)
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_general_settings)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingAppearance) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.PaintBoard, null) },
                        supportingContent = { Text(stringResource(R.string.setting_appearance_entry_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_appearance_title)) },
                        trailingValue = {
                            CardGroupValueChip(
                                summaries.skinName ?: stringResource(R.string.setting_page_summary_default_skin),
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferences) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Settings03, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences)) },
                    )
                    item(
                        onClick = { showUserProfileSheet = true },
                        leadingContent = {
                            UserProfileLeadingAvatar(
                                name = displayUserNickname,
                                avatar = settings.displaySetting.userAvatar,
                                onClick = { showUserProfileSheet = true },
                            )
                        },
                        supportingContent = { Text(stringResource(R.string.setting_page_user_profile_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_user_profile)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = displayUserNickname,
                                emphasized = summaries.userNickname != null,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Assistant) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.LookTop, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_assistant_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_assistant)) },
                        trailingValue = {
                            CardGroupValueChip(
                                stringResource(R.string.setting_page_summary_count, summaries.assistantCount),
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Extensions) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Package, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_extensions_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_extensions)) },
                    )
                }
            }

            item("aiAndGeneration") {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_ai_and_generation)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingModels) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.AiMagic, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_default_model_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_default_model)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = summaries.defaultModelName?.let(::compactModelChipLabel)
                                    ?: stringResource(R.string.setting_page_summary_unset),
                                emphasized = summaries.defaultModelName != null,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingProvider) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Brain02, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_providers_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_providers)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.enabledProviderCount > 0) {
                                    stringResource(
                                        R.string.setting_page_summary_enabled_count,
                                        summaries.enabledProviderCount,
                                    )
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.enabledProviderCount > 0,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingMedia) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Image02, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_media_and_speech_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_media_and_speech)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.mediaSpeechProviderCount > 0) {
                                    stringResource(
                                        R.string.setting_page_summary_count,
                                        summaries.mediaSpeechProviderCount,
                                    )
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingSearch) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.GlobalSearch, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_search_service_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_search_service)) },
                        trailingValue = summaries.selectedSearchServiceName?.let { serviceName ->
                            { CardGroupValueChip(serviceName) }
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingKnowledgeBase) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Book02, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_kb_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_kb)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SharedMemories()) },
                        leadingContent = { AppSkinListItemIcon(Lucide.Share2, null) },
                        supportingContent = { Text(stringResource(R.string.shared_memory_subtitle)) },
                        headlineContent = { Text(stringResource(R.string.shared_memory_title)) },
                    )
                    // 当顶部没有皮肤 Hero 卡时在设置首页提供唯一入口；有 Hero 卡的皮肤由 Hero 卡承载，避免重复
                    if (!showFeatureShortcut) {
                        if (settings.taskCenterEnabled) {
                            item(
                                onClick = { navController.navigate(Screen.TaskCenter) },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Rocket01, null) },
                                supportingContent = { Text(stringResource(R.string.task_center_desc)) },
                                headlineContent = { Text(stringResource(R.string.task_center_title)) },
                            )
                        } else {
                            item(
                                onClick = { navController.navigate(Screen.SettingScheduledTasks) },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Time02, null) },
                                supportingContent = { Text(stringResource(R.string.setting_page_scheduled_tasks_desc)) },
                                headlineContent = { Text(stringResource(R.string.setting_page_scheduled_tasks)) },
                            )
                        }
                    }
                }
            }

            item("connectionAndData") {
                val scope = rememberCoroutineScope()
                var storageState by remember { mutableStateOf(-1 to 0L) }
                // 每次回到设置页重算：从文件管理/缓存管理返回后数字不会停留在旧值
                LifecycleResumeEffect(filesManager) {
                    scope.launch { storageState = filesManager.countChatFiles() }
                    onPauseOrDispose { }
                }
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_connection_and_data)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingMcp) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.McpServer, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_mcp_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_mcp)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.enabledMcpCount > 0) {
                                    stringResource(
                                        R.string.setting_page_summary_enabled_count,
                                        summaries.enabledMcpCount,
                                    )
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.enabledMcpCount > 0,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingWeb) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.ServerStack01, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_web_server_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_web_server)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.webServerRunning) {
                                    stringResource(
                                        R.string.setting_page_summary_web_running,
                                        summaries.webServerPort,
                                    )
                                } else {
                                    stringResource(R.string.setting_page_summary_web_stopped)
                                },
                                emphasized = summaries.webServerRunning,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Backup) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Database02, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_data_backup_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_data_backup)) },
                        trailingValue = {
                            val (labelRes, active) = when (summaries.backupMode) {
                                SettingBackupSummaryMode.AUTO_SNAPSHOT ->
                                    R.string.setting_page_summary_backup_auto_snapshot to true
                                SettingBackupSummaryMode.REMINDER ->
                                    R.string.setting_page_summary_backup_reminder to true
                                SettingBackupSummaryMode.MANUAL ->
                                    R.string.setting_page_summary_backup_manual to false
                            }
                            CardGroupValueChip(stringResource(labelRes), emphasized = active)
                        },
                    )
                    // 合并「聊天文件」+「缓存管理」为单一入口（设计稿 C3.3）：跳「存储与缓存」双 Tab 页，
                    // 副标题保留文件数/体积摘要；与 A.3 新增的「任务中心」常驻行相抵，首页维持 16 行。
                    item(
                        onClick = { navController.navigate(Screen.SettingFiles) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Folder01, null) },
                        supportingContent = {
                            if (storageState.first == -1) {
                                Text(stringResource(R.string.calculating))
                            } else {
                                Text(
                                    stringResource(
                                        R.string.setting_page_chat_storage_desc,
                                        storageState.first,
                                        storageState.second / 1024 / 1024.0
                                    )
                                )
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.setting_page_storage_hub)) },
                    )
                }
            }

            item("aboutSettings") {
                val context = LocalContext.current
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_page_about)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingAbout) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Clapping01, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_about_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_about)) },
                        trailingValue = { CardGroupValueChip(BuildConfig.VERSION_NAME) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Log) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Bookshelf01, null) },
                        supportingContent = { Text(stringResource(R.string.setting_page_request_logs_desc)) },
                        headlineContent = { Text(stringResource(R.string.setting_page_request_logs)) },
                    )
                }
            }
        }
            }
        }
    }

    UserProfileEditSheet(
        visible = showUserProfileSheet,
        currentNickname = settings.displaySetting.userNickname,
        currentAvatar = settings.displaySetting.userAvatar,
        onDismiss = { showUserProfileSheet = false },
        onSaveNickname = { vm.updateUserProfile(nickname = it) },
        onUpdateAvatar = { vm.updateUserProfile(avatar = it) },
    )
}

@Composable
private fun InlineSettingSearchField(
    state: androidx.compose.foundation.text.input.TextFieldState,
    modifier: Modifier = Modifier,
) {
    val chrome = LocalComponentStyle.current.chrome
    val shape: Shape = when (chrome) {
        ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC -> CircleShape
        ChromeStyle.HYPER_OS -> SmoothCornerShape(16.dp)
        ChromeStyle.IOS -> SmoothCornerShape(12.dp)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
    }
    val containerColor = when (chrome) {
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
        ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.HYPER_OS, ChromeStyle.IOS ->
            MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val border = when (chrome) {
        ChromeStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> null
    }
    val minHeight = when (chrome) {
        ChromeStyle.EXPRESSIVE -> 52.dp
        ChromeStyle.CLASSIC -> 48.dp
        ChromeStyle.HYPER_OS -> 46.dp
        ChromeStyle.MINIMAL -> 44.dp
        ChromeStyle.ENGINEERING -> 42.dp
        ChromeStyle.IOS -> 40.dp
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight),
        shape = shape,
        color = containerColor,
        border = border,
    ) {
        AppTextField(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = stringResource(R.string.setting_global_search_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = HugeIcons.Search01,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            trailingIcon = {
                if (state.text.isNotEmpty()) {
                    IconButton(onClick = { state.clearText() }) {
                        Icon(
                            imageVector = HugeIcons.Cancel01,
                            contentDescription = stringResource(R.string.setting_global_search_clear),
                        )
                    }
                }
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

@Composable
internal fun SettingFeatureShortcut(
    taskCenterEnabled: Boolean,
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier,
) {
    AppSkinHeroCard(
        title = stringResource(R.string.setting_page_feature_shortcut_title),
        description = stringResource(R.string.setting_page_feature_shortcut_desc),
        icon = HugeIcons.Time02,
        onClick = { onNavigate(if (taskCenterEnabled) Screen.TaskCenter else Screen.SettingScheduledTasks) },
        modifier = modifier,
    )
}

@Composable
private fun ProviderConfigWarningCard(navController: Navigator) {
    Card(
        modifier = Modifier.padding(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.setting_page_config_api_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.setting_page_config_api_desc))
                },
                leadingContent = {
                    Icon(HugeIcons.Alert01, null)
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent
                )
            )

            TextButton(
                onClick = {
                    navController.navigate(Screen.SettingProvider)
                }
            ) {
                Text(stringResource(R.string.setting_page_config))
            }
        }
    }
}

