package app.androidrik.rikkahub.ui.pages.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.SettingVM
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Robot01
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.Zap
import org.koin.androidx.compose.koinViewModel

@Composable
fun ExtensionsPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    // P0 回滚开关：关 = 隐藏任务中心入口，旧 Agent 运行列表保留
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

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.extensions_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors)
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        CompositionLocalProvider(
            LocalSettingAnchorRegistry provides handle.registry,
            LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
        ) {
            // Column + verticalScroll（非 Lazy）：折叠内锚点在手风琴展开后全部常驻组合，可精准定位
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding + appSkinPagePadding()),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                CardGroup(
                    modifier = Modifier.settingAnchor(extensionsPageSpec.pageTopAnchorId).padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.extensions_page_section_extensions)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.QuickMessages) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Zap, null) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_quick_messages)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_quick_messages_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Prompts) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Book03, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_prompts)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_prompts_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Skills) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Puzzle, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_agent_skills)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_agent_skills_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Workspaces) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Folder01, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_workspace)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_workspace_desc)) },
                    )
                    if (!settings.taskCenterEnabled) {
                        // 任务中心开启后由首页单一入口承载；旧列表仅回滚态在扩展页可见
                        item(
                            onClick = { navController.navigate(Screen.AgentRuns) },
                            leadingContent = { AppSkinListItemIcon(HugeIcons.Rocket01, null) },
                            headlineContent = { Text(stringResource(R.string.agent_runs_title)) },
                            supportingContent = { Text(stringResource(R.string.agent_runs_desc)) },
                        )
                    }
                    item(
                        onClick = { navController.navigate(Screen.SubagentPresets) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Robot01, null) },
                        headlineContent = { Text(stringResource(R.string.subagent_page_title)) },
                        supportingContent = { Text(stringResource(R.string.subagent_page_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Plugins) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Package, null) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_plugins)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_plugins_desc)) },
                    )
                }

                val approvalTitle = stringResource(R.string.setting_model_page_tool_auto_approval_title)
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
                                        vm.updateSettings(settings.copy(enableToolAutoApproval = enabled))
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 工具审批策略所有权页 spec（3B-2 先承接工具自动审批；3D 扩充工具加载/预算护栏/后台运行区）。 */
val extensionsPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.Extensions,
        pageTitleRes = R.string.extensions_page_title,
        folds = setOf("tools.approval"),
        pageTopAnchorId = "Extensions.top",
        anchorIds = setOf("Extensions.top", "tools.enable_auto_approval"),
        items = listOf(
            SettingItemSpec(
                id = "tools.enable_auto_approval",
                title = R.string.setting_model_page_tool_auto_approval_title,
                target = SettingDestination(
                    route = Screen.Extensions,
                    foldId = "tools.approval",
                    anchorId = "tools.enable_auto_approval",
                    fallbackAnchorId = "Extensions.top",
                ),
                keywords = app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData.KW_TOOLS_ENABLE_AUTO_APPROVAL,
                backingFields = setOf("Settings.enableToolAutoApproval"),
                ownershipKey = "tools.enable_auto_approval",
            ),
        ),
        ownershipKeys = setOf("tools.enable_auto_approval"),
    )
}
