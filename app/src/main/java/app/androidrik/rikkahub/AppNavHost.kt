package app.androidrik.rikkahub

// 导航路由表（批次 3）：~80 个 entry 整块迁移，metadata/popTransitionSpec 原样保留，
// 与 Activity 字段零耦合。调用点：RouteActivity.AppRoutes 的 NavDisplay 参数。

import android.util.Log
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.core.net.toUri
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import app.androidrik.rikkahub.ui.pages.agentrun.AgentRunDetailPage
import app.androidrik.rikkahub.ui.pages.agentrun.AgentRunsPage
import app.androidrik.rikkahub.ui.pages.assistant.AssistantPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantBasicPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantDetailPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantExtensionsPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantImagePage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantKnowledgeBasePage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantLocalToolPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantMcpPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantMemoryPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantPromptPage
import app.androidrik.rikkahub.ui.pages.assistant.detail.AssistantRequestPage
import app.androidrik.rikkahub.ui.pages.backup.BackupImportExportPage
import app.androidrik.rikkahub.ui.pages.backup.BackupPage
import app.androidrik.rikkahub.ui.pages.backup.BackupReminderPage
import app.androidrik.rikkahub.ui.pages.backup.BackupS3Page
import app.androidrik.rikkahub.ui.pages.backup.BackupSnapshotPage
import app.androidrik.rikkahub.ui.pages.backup.LocalSnapshotsPage
import app.androidrik.rikkahub.ui.pages.backup.LanPairingPage
import app.androidrik.rikkahub.ui.pages.backup.LanPairingJoinPage
import app.androidrik.rikkahub.ui.pages.backup.LanSyncPeerPage
import app.androidrik.rikkahub.ui.pages.backup.BackupWebDavPage
import app.androidrik.rikkahub.ui.pages.chat.ChatPage
import app.androidrik.rikkahub.ui.pages.debug.DebugPage
import app.androidrik.rikkahub.ui.pages.extensions.ExtensionsPage
import app.androidrik.rikkahub.ui.pages.extensions.PromptPage
import app.androidrik.rikkahub.ui.pages.extensions.QuickMessagesPage
import app.androidrik.rikkahub.ui.pages.extensions.skills.SkillDetailPage
import app.androidrik.rikkahub.ui.pages.extensions.skills.SkillsPage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceDetailPage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceFileEditorPage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspacePage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceSshEditorPage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceSandboxEditorPage
import app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceTerminalPage
import app.androidrik.rikkahub.ui.pages.favorite.FavoritePage
import app.androidrik.rikkahub.ui.pages.history.HistoryPage
import app.androidrik.rikkahub.ui.pages.home.HomeDetailPlaceholder
import app.androidrik.rikkahub.ui.pages.home.HomePage
import app.androidrik.rikkahub.ui.pages.home.ProfilePage
import app.androidrik.rikkahub.ui.pages.imggen.ImageGenPage
import app.androidrik.rikkahub.ui.pages.log.LogPage
import app.androidrik.rikkahub.ui.pages.mediacreation.MediaCreationPage
import app.androidrik.rikkahub.ui.pages.mediacreation.MediaCreationSessionsPage
import app.androidrik.rikkahub.ui.pages.plugins.PluginDetailPage
import app.androidrik.rikkahub.ui.pages.plugins.PluginEditorPage
import app.androidrik.rikkahub.ui.pages.plugins.PluginsPage
import app.androidrik.rikkahub.ui.pages.promptinspect.PromptInspectPage
import app.androidrik.rikkahub.ui.pages.search.SearchPage
import app.androidrik.rikkahub.ui.pages.setting.SettingAboutPage
import app.androidrik.rikkahub.ui.pages.setting.SettingAppearanceInteractionPage
import app.androidrik.rikkahub.ui.pages.setting.SettingAppearanceMessagePage
import app.androidrik.rikkahub.ui.pages.setting.SettingAppearancePage
import app.androidrik.rikkahub.ui.pages.setting.SettingAppearanceTypographyPage
import app.androidrik.rikkahub.ui.pages.setting.SettingStorageHubPage
import app.androidrik.rikkahub.ui.pages.setting.SettingKnowledgeBaseDetailPage
import app.androidrik.rikkahub.ui.pages.setting.SettingKnowledgeBasePage
import app.androidrik.rikkahub.ui.pages.setting.memory.SharedMemoryPage
import app.androidrik.rikkahub.ui.pages.setting.SettingMcpPage
import app.androidrik.rikkahub.ui.pages.setting.SettingMediaPage
import app.androidrik.rikkahub.ui.pages.setting.SettingModelPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesAppIdentityPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesGeneralPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesLanguagePage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesNetworkPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesPage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesThemePage
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesUIPage
import app.androidrik.rikkahub.ui.pages.setting.SettingProviderDetailPage
import app.androidrik.rikkahub.ui.pages.setting.SettingProviderPage
import app.androidrik.rikkahub.ui.pages.setting.SettingSearchDetailPage
import app.androidrik.rikkahub.ui.pages.setting.SettingSearchPage
import app.androidrik.rikkahub.ui.pages.setting.SettingMemoryPage
import app.androidrik.rikkahub.ui.pages.setting.SettingThemePage
import app.androidrik.rikkahub.ui.pages.setting.SettingWebPage
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ScheduledTaskCreatePage
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ScheduledTaskDetailPage
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ProactiveCenterPage
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ScheduledTaskRunsPage
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ScheduledTasksPage
import app.androidrik.rikkahub.ui.pages.setting.search.SettingGlobalSearchPage
import app.androidrik.rikkahub.ui.pages.share.handler.ShareHandlerPage
import app.androidrik.rikkahub.ui.pages.stats.StatsPage
import app.androidrik.rikkahub.ui.pages.subagent.SubagentPresetsPage
import app.androidrik.rikkahub.ui.pages.taskcenter.TaskCenterPage
import app.androidrik.rikkahub.ui.pages.translator.TranslatorPage
import app.androidrik.rikkahub.ui.pages.webview.WebViewPage
import app.androidrik.workspace.WorkspaceStorageArea
import kotlin.uuid.Uuid
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavEntry

/**
 * IM 模式 `Screen.Chat` 统一空间转场契约（第五轮 §3.3）：
 * 保留 `ListDetailSceneStrategy.detailPane()` 支持宽屏双栏，单栏下用纯 `graphicsLayer`
 * scale/alpha 合成进退场与预测性返回；`reduceMotion == true` 时退化为无动画瞬切。
 */
internal fun spaceReturnChatMetadata(reduceMotion: Boolean): Map<String, Any> =
    ListDetailSceneStrategy.detailPane() + if (reduceMotion) {
        NavDisplay.transitionSpec { EnterTransition.None togetherWith ExitTransition.None } +
            NavDisplay.popTransitionSpec { EnterTransition.None togetherWith ExitTransition.None } +
            NavDisplay.predictivePopTransitionSpec { EnterTransition.None togetherWith ExitTransition.None }
    } else {
        NavDisplay.transitionSpec {
            (scaleIn(initialScale = 0.94f, animationSpec = tween(220)) + fadeIn(tween(180))) togetherWith
                (scaleOut(targetScale = 0.96f, animationSpec = tween(220)) + fadeOut(tween(160)))
        } + NavDisplay.popTransitionSpec {
            (scaleIn(initialScale = 0.96f, animationSpec = tween(220)) + fadeIn(tween(180))) togetherWith
                (scaleOut(targetScale = 0.92f, animationSpec = tween(200)) + fadeOut(tween(160)))
        } + NavDisplay.predictivePopTransitionSpec {
            (scaleIn(initialScale = 0.96f, animationSpec = tween(220)) + fadeIn(tween(180))) togetherWith
                (scaleOut(targetScale = 0.92f, animationSpec = tween(200)) + fadeOut(tween(160)))
        }
    }

/** 全部导航 entry（NavDisplay 的 entryProvider 参数）。 */
internal fun appEntryProvider(
    imMode: Boolean = false,
    reduceMotion: Boolean = false,
): (NavKey) -> NavEntry<NavKey> = entryProvider {
                    entry<Screen.Home>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = { HomeDetailPlaceholder() },
                        ),
                    ) {
                        HomePage()
                    }

                    entry<Screen.Profile> {
                        ProfilePage()
                    }

                    entry<Screen.Chat>(
                        metadata = if (imMode) {
                            spaceReturnChatMetadata(reduceMotion = reduceMotion)
                        } else if (reduceMotion) {
                            NavDisplay.transitionSpec { EnterTransition.None togetherWith ExitTransition.None } +
                                NavDisplay.popTransitionSpec { EnterTransition.None togetherWith ExitTransition.None }
                        } else {
                            NavDisplay.transitionSpec { fadeIn() togetherWith fadeOut() } +
                                NavDisplay.popTransitionSpec { fadeIn() togetherWith fadeOut() }
                        }
                    ) { key ->
    ChatPage(
        id = Uuid.parse(key.id),
        text = key.text,
        files = key.files.map { it.toUri() },
        nodeId = key.nodeId?.let { Uuid.parse(it) },
        assistantId = key.assistantId?.let { runCatching { Uuid.parse(it) }.getOrNull() },
    )
                    }

                    entry<Screen.ShareHandler> { key ->
    ShareHandlerPage(
        text = key.text,
        files = (listOfNotNull(key.streamUri) + key.streamUris).distinct()
    )
                    }

                    entry<Screen.GroupChats> {
                        app.androidrik.rikkahub.ui.pages.chat.GroupChatsPage()
                    }

                    entry<Screen.History> {
    HistoryPage()
                    }

                    entry<Screen.Favorite> {
    FavoritePage()
                    }

                    entry<Screen.Assistant> {
    AssistantPage()
                    }

                    entry<Screen.AssistantDetail> { key ->
    AssistantDetailPage(key.id)
                    }

                    entry<Screen.AssistantBasic> { key ->
    AssistantBasicPage(key.id)
                    }

                    entry<Screen.AssistantPrompt> { key ->
    AssistantPromptPage(key.id)
                    }

                    entry<Screen.AssistantMemory> { key ->
    AssistantMemoryPage(key.id, key.memoryId, key.storeId)
                    }

                    entry<Screen.SettingMemory> {
    SettingMemoryPage()
                    }

                    entry<Screen.SettingMemoryTrigger> {
    SettingMemoryPage(initialFoldId = "memory.trigger")
                    }

                    entry<Screen.AssistantRequest> { key ->
    AssistantRequestPage(key.id)
                    }

                    entry<Screen.AssistantMcp> { key ->
    AssistantMcpPage(key.id)
                    }

                    entry<Screen.AssistantLocalTool> { key ->
    AssistantLocalToolPage(key.id)
                    }
                    entry<Screen.AssistantImage> { key ->
    AssistantImagePage(key.id)
                    }

                    entry<Screen.AssistantInjections> { key ->
    AssistantExtensionsPage(key.id)
                    }

                    entry<Screen.Translator> {
    TranslatorPage()
                    }

                    entry<Screen.Setting> {
    SettingPage()
                    }

                    entry<Screen.Backup> {
    BackupPage()
                    }

                    // 备份二级入口页里的具体功能页（三级）：原来的顶栏 tab 拆成独立路由。
                    entry<Screen.BackupImportExport> {
    BackupImportExportPage()
                    }

                    entry<Screen.BackupWebDav> {
    BackupWebDavPage()
                    }

                    entry<Screen.BackupS3> {
    BackupS3Page()
                    }

                    entry<Screen.BackupReminder> {
    BackupReminderPage()
                    }

                    entry<Screen.BackupSnapshot> {
    BackupSnapshotPage()
                    }

                    entry<Screen.LocalSnapshots> {
    LocalSnapshotsPage()
                    }

                    entry<Screen.LanSync> {
    LanPairingPage()
                    }

                    entry<Screen.LanPairJoin> {
    LanPairingJoinPage()
                    }

                    entry<Screen.LanSyncPeer> { peer ->
                        LanSyncPeerPage(peer.fingerprint)
                    }

                    entry<Screen.ImageGen> {
    ImageGenPage()
                    }

                    entry<Screen.MediaCreationSessions> {
    MediaCreationSessionsPage()
                    }

                    entry<Screen.MediaCreation> { key ->
    MediaCreationPage(key.sessionId)
                    }

                    entry<Screen.WebView> { key ->
    WebViewPage(key.url, key.contentId)
                    }

                    entry<Screen.SettingTheme> {
    SettingThemePage()
                    }

                    entry<Screen.SettingAppearance> {
    SettingAppearancePage()
                    }

                    entry<Screen.SettingAppearanceMessage> {
    SettingAppearanceMessagePage()
                    }

                    entry<Screen.SettingAppearanceTypography> {
    SettingAppearanceTypographyPage()
                    }

                    entry<Screen.SettingAppearanceInteraction> {
    SettingAppearanceInteractionPage()
                    }

                    entry<Screen.SettingPreferences> {
    SettingPreferencesPage()
                    }

                    entry<Screen.SettingPreferencesTheme> {
    SettingThemePage()
                    }

                    entry<Screen.SettingPreferencesNotification> {
    SettingPreferencesPage(
        initialFoldId = "system.notification_keepalive",
        initialAnchorId = "system.notification_message_generated",
    )
                    }

                    entry<Screen.SettingPreferencesGeneral> {
    SettingPreferencesGeneralPage()
                    }

                    entry<Screen.SettingPreferencesUI> {
    SettingPreferencesUIPage()
                    }

                    entry<Screen.SettingPreferencesAppIdentity> {
    SettingPreferencesAppIdentityPage()
                    }

                    entry<Screen.SettingPreferencesNetwork> {
    SettingPreferencesNetworkPage()
                    }

                    entry<Screen.SettingPreferencesLanguage> {
    SettingPreferencesLanguagePage()
                    }
                    entry<Screen.SettingProvider> {
    SettingProviderPage()
                    }

                    entry<Screen.SettingProviderDetail> { key ->
    val id = Uuid.parse(key.providerId)
    SettingProviderDetailPage(id = id)
                    }

                    entry<Screen.SettingModels> {
    SettingModelPage()
                    }

                    entry<Screen.SettingAbout> {
    SettingAboutPage()
                    }

                    entry<Screen.SettingSearch> {
    SettingSearchPage()
                    }

                    entry<Screen.SettingGlobalSearch> {
    SettingGlobalSearchPage()
                    }

                    entry<Screen.SettingSearchDetail> { key ->
    val id = Uuid.parse(key.serviceId)
    SettingSearchDetailPage(id)
                    }

                    entry<Screen.SettingKnowledgeBase> {
    SettingKnowledgeBasePage()
                    }

                    entry<Screen.SharedMemories> { key ->
                        SharedMemoryPage(key)
                    }

                    entry<Screen.SettingKnowledgeBaseDetail> { key ->
    SettingKnowledgeBaseDetailPage(key.kbId)
                    }

                    entry<Screen.AssistantKnowledgeBase> { key ->
    val id = Uuid.parse(key.assistantId)
    AssistantKnowledgeBasePage(id)
                    }

                    entry<Screen.SettingSpeech> {
    SettingMediaPage(initialTab = 2)
                    }

                    entry<Screen.ProactiveCenter> { ProactiveCenterPage() }

                    entry<Screen.SettingScheduledTasks> {
    ScheduledTasksPage()
                    }

                    entry<Screen.SettingScheduledTaskDetail> { key ->
    ScheduledTaskDetailPage(taskId = key.taskId)
                    }
                    entry<Screen.SettingScheduledTaskRuns> { key ->
    ScheduledTaskRunsPage(taskId = key.taskId)
                    }
                    entry<Screen.SettingScheduledTaskCreate> { key ->
    ScheduledTaskCreatePage(prefillConversationId = key.conversationId)
                    }

                    entry<Screen.SettingMedia> {
    SettingMediaPage()
                    }

                    entry<Screen.SettingMcp> {
    SettingMcpPage()
                    }

                    // 路由兼容：两条旧路由都落「存储与缓存」双 Tab 页（设计稿 §5.3 C3-3）
                    entry<Screen.SettingFiles> {
    SettingStorageHubPage(initialTab = 0)
                    }

                    entry<Screen.SettingStorage> {
    SettingStorageHubPage(initialTab = 1)
                    }

                    entry<Screen.SettingWeb> {
    SettingWebPage()
                    }

                    entry<Screen.Debug> {
    DebugPage()
                    }

                    entry<Screen.Log> {
    LogPage()
                    }

                    entry<Screen.PromptInspect> { key ->
    PromptInspectPage(conversationId = key.conversationId)
                    }

                    entry<Screen.Extensions> {
    ExtensionsPage()
                    }

                    entry<Screen.Plugins> {
    PluginsPage()
                    }

                    entry<Screen.PluginDetail> { key ->
    PluginDetailPage(pluginId = key.pluginId)
                    }

                    entry<Screen.PluginEditor> { key ->
    PluginEditorPage(pluginId = key.pluginId)
                    }

                    entry<Screen.QuickMessages> {
    QuickMessagesPage()
                    }

                    entry<Screen.Prompts> {
    PromptPage()
                    }

                    entry<Screen.Worldbooks> {
    PromptPage(initialWorldbooks = true)
                    }

                    entry<Screen.PromptEntryTarget> { key ->
    PromptPage(
        initialWorldbooks = key.lorebook,
        initialContainerId = key.containerId,
        initialEntryId = key.entryId,
    )
                    }

                    entry<Screen.Skills> {
    SkillsPage()
                    }

                    entry<Screen.AgentRuns> {
    AgentRunsPage()
                    }

                    // 任务中心（P0）：三段合一的只读聚合 + 取消/批准入口
                    entry<Screen.TaskCenter> {
    TaskCenterPage()
                    }

                    entry<Screen.AgentRunDetail> { key ->
    AgentRunDetailPage(runId = key.runId)
                    }

                    // 子代理预设（「按名称调度的模型 + 提示词」组合，设计 §十）——
                    // 与账本列表分开：那是"跑过的记录"，这是"可派的组合"
                    entry<Screen.SubagentPresets> {
    SubagentPresetsPage()
                    }

                    entry<Screen.Workspaces> {
    WorkspacePage()
                    }

                    entry<Screen.WorkspaceDetail> { key ->
    WorkspaceDetailPage(key.id)
                    }

                    entry<Screen.WorkspaceTerminal> { key ->
    WorkspaceTerminalPage(key.id)
                    }

                    entry<Screen.WorkspaceSandboxEditor> { key ->
                        WorkspaceSandboxEditorPage(key.id)
                    }
                    entry<Screen.WorkspaceSshEditor> { key ->
    WorkspaceSshEditorPage(key.id)
                    }

                    entry<Screen.WorkspaceFileEditor> { key ->
    WorkspaceFileEditorPage(
        id = key.id,
        area = WorkspaceStorageArea.valueOf(key.area),
        path = key.path,
    )
                    }

                    entry<Screen.SkillDetail> { key ->
    SkillDetailPage(skillName = key.skillName)
                    }

                    entry<Screen.MessageSearch> {
    SearchPage()
                    }

                    entry<Screen.Stats> {
    StatsPage()
                    }
                }
