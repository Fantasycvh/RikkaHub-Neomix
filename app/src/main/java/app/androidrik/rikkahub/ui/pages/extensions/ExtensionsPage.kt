package app.androidrik.rikkahub.ui.pages.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.SettingVM
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.pages.setting.toolBackgroundAutomationFoldItems
import app.androidrik.rikkahub.ui.pages.setting.toolBudgetGuardrailsFoldItems
import app.androidrik.rikkahub.ui.pages.setting.toolLoadingSchemaFoldItems
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Robot01
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.Time02
import me.rerere.hugeicons.stroke.Zap
import org.koin.androidx.compose.koinViewModel

/**
 * SPEC IA-RoundA §2.6：「工具与自动化」（复用并扩充 `Screen.Extensions`）。
 * 未折叠「能力目录」为带值摘要链接行；下方 4 个同级折叠收纳工具加载、预算护栏、审批与后台自动化开关。
 */
@Composable
fun ExtensionsPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val vm: SettingVM = koinViewModel()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var activeFold by rememberSaveable { mutableStateOf<String?>(null) }
    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)

    val handle = rememberSettingRevealHost(
        spec = extensionsPageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = extensionsPageSpec.pageTopAnchorId,
    )

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.extensions_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        CompositionLocalProvider(
            LocalSettingAnchorRegistry provides handle.registry,
            LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding + appSkinPagePadding()),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                CardGroup(
                    modifier = Modifier.settingAnchor("Extensions.top").padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.extensions_page_catalog_title)) },
                ) {
                    item(anchorId = "tools.catalog.mcp", 
                        onClick = { navController.navigate(Screen.SettingMcp) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.ServerStack01, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_mcp_servers_title)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_mcp_servers_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = stringResource(
                                    R.string.setting_page_summary_enabled_count,
                                    settings.mcpServers.count { it.commonOptions.enable },
                                )
                            )
                        },
                    )
                    item(anchorId = "tools.catalog.skills", 
                        onClick = { navController.navigate(Screen.Skills) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Puzzle, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_agent_skills)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_agent_skills_desc)) },
                    )
                    item(anchorId = "tools.catalog.workspace", 
                        onClick = { navController.navigate(Screen.Workspaces) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Folder01, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_workspace)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_workspace_desc)) },
                    )
                    item(anchorId = "tools.catalog.prompts", 
                        onClick = { navController.navigate(Screen.Prompts) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Book03, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_prompts)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_prompts_desc)) },
                    )
                    item(anchorId = "tools.catalog.lorebooks", 
                        onClick = { navController.navigate(Screen.Worldbooks) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Layers01, null) },
                        headlineContent = { Text(stringResource(R.string.extension_selector_tab_lorebooks)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_worldbooks_desc)) },
                    )
                    item(anchorId = "tools.catalog.quick_messages", 
                        onClick = { navController.navigate(Screen.QuickMessages) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Zap, null) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_quick_messages)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_quick_messages_desc)) },
                    )
                    item(anchorId = "tools.catalog.subagent_presets", 
                        onClick = { navController.navigate(Screen.SubagentPresets) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Robot01, null) },
                        headlineContent = { Text(stringResource(R.string.subagent_page_title)) },
                        supportingContent = { Text(stringResource(R.string.subagent_page_desc)) },
                    )
                    item(anchorId = "tools.catalog.plugins", 
                        onClick = { navController.navigate(Screen.Plugins) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Package, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_plugins)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_plugins_desc)) },
                    )
                    if (!settings.taskCenterEnabled) {
                        // 任务中心开启后由首页单一入口承载；旧列表仅回滚态在扩展页可见（逻辑原样保留）
                        item(
                            onClick = { navController.navigate(Screen.AgentRuns) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.Rocket01, null) },
                            headlineContent = { Text(stringResource(R.string.agent_runs_title)) },
                            supportingContent = { Text(stringResource(R.string.agent_runs_desc)) },
                        )
                    }
                }

                val loadingTitle = stringResource(R.string.setting_tools_loading_schema_title)
                val loadingHint = buildFoldHint(
                    listOf(
                        if (settings.mcpDynamicSchemaLoading) enabledChip else disabledChip,
                        if (settings.nativeDeferredToolLoading) enabledChip else disabledChip,
                    )
                )
                CardGroup {
                    settingAdvancedGroup(
                        title = loadingTitle,
                        hint = loadingHint,
                        foldId = "tools.loading_schema",
                        expanded = activeFold == "tools.loading_schema",
                        onToggle = { open -> activeFold = if (open) "tools.loading_schema" else null },
                        highlighted = handle.highlightedAnchor.value == "tools.loading_schema",
                    ) {
                        toolLoadingSchemaFoldItems(settings, vm)
                    }
                }

                val budgetTitle = stringResource(R.string.setting_tools_budget_guardrails_title)
                val budgetHint = buildFoldHint(
                    listOf(
                        if (settings.loopGuardEnabled) enabledChip else disabledChip,
                        if (settings.ruleReminderEnabled) enabledChip else disabledChip,
                    )
                )
                CardGroup {
                    settingAdvancedGroup(
                        title = budgetTitle,
                        hint = budgetHint,
                        foldId = "tools.budget_guardrails",
                        expanded = activeFold == "tools.budget_guardrails",
                        onToggle = { open -> activeFold = if (open) "tools.budget_guardrails" else null },
                        highlighted = handle.highlightedAnchor.value == "tools.budget_guardrails",
                    ) {
                        toolBudgetGuardrailsFoldItems(settings, vm)
                    }
                }

                val approvalTitle = stringResource(R.string.setting_tools_approval_fold_title)
                val approvalHint = buildFoldHint(listOf(if (settings.enableToolAutoApproval) enabledChip else disabledChip))
                CardGroup {
                    settingAdvancedGroup(
                        title = approvalTitle,
                        hint = approvalHint,
                        foldId = "tools.approval",
                        expanded = activeFold == "tools.approval",
                        onToggle = { open -> activeFold = if (open) "tools.approval" else null },
                        highlighted = handle.highlightedAnchor.value == "tools.approval",
                    ) {
                        item(
                            anchorId = "tools.enable_auto_approval",
                            headlineContent = { Text(stringResource(R.string.setting_model_page_tool_auto_approval_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_model_page_tool_auto_approval_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = settings.enableToolAutoApproval,
                                    onCheckedChange = { enabled ->
                                        vm.updateSettings { current -> current.copy(enableToolAutoApproval = enabled) }
                                    },
                                )
                            },
                        )
                    }
                }

                val backgroundTitle = stringResource(R.string.setting_tools_background_automation_title)
                val backgroundHint = buildFoldHint(
                    listOf(
                        if (settings.taskCenterEnabled) enabledChip else disabledChip,
                        stringResource(R.string.setting_page_guardrails_subagent_concurrency) + " " + settings.subagentMaxConcurrentRuns,
                    )
                )
                CardGroup {
                    settingAdvancedGroup(
                        title = backgroundTitle,
                        hint = backgroundHint,
                        foldId = "tools.background_automation",
                        expanded = activeFold == "tools.background_automation",
                        onToggle = { open -> activeFold = if (open) "tools.background_automation" else null },
                        highlighted = handle.highlightedAnchor.value == "tools.background_automation",
                    ) {
                        toolBackgroundAutomationFoldItems(settings, vm)
                        // 任务中心/定时任务交叉链接行：主入口仍归首页与任务中心，这里只做上下文跳转
                        item(
                            onClick = {
                                navController.navigate(
                                    if (settings.taskCenterEnabled) Screen.TaskCenter else Screen.SettingScheduledTasks
                                )
                            },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.Time02, null) },
                            headlineContent = {
                                Text(
                                    stringResource(
                                        if (settings.taskCenterEnabled) R.string.task_center_title else R.string.setting_page_scheduled_tasks
                                    )
                                )
                            },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        if (settings.taskCenterEnabled) R.string.task_center_desc else R.string.setting_page_scheduled_tasks_desc
                                    )
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
