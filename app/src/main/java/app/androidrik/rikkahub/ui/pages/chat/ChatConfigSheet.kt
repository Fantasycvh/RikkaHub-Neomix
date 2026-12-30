package app.androidrik.rikkahub.ui.pages.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.reasoningPresets
import app.androidrik.ai.provider.hasBuiltInSearch
import app.androidrik.ai.util.reasoningOverrideKeys
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.boundWorkspaces
import app.androidrik.rikkahub.data.model.ConfigValueSource
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.resolveEffectiveSessionConfig
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.components.ai.ConfigTile
import app.androidrik.rikkahub.ui.components.ai.ConfigTileGrid
import app.androidrik.rikkahub.ui.components.ai.ConfigTileSpec
import app.androidrik.rikkahub.ui.components.ai.ChatExtensionsTile
import app.androidrik.rikkahub.ui.components.ai.chatExtensionsActiveCount
import app.androidrik.rikkahub.ui.components.ai.builtInSearchScopeKind
import app.androidrik.rikkahub.ui.components.ai.ExtensionPickerNavigation
import app.androidrik.rikkahub.ui.components.ai.McpTile
import app.androidrik.rikkahub.ui.components.ai.ReasoningInlinePicker
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AutoAIIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.rikkahub.ui.components.ai.BuiltInSearchSwitch
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import androidx.compose.ui.text.style.TextOverflow
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.AiSearch02
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Setting07
import me.rerere.hugeicons.stroke.Time02
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.seconds

/**
 * 会话配置盒（design-chat-config-consolidation.md）。
 *
 * 宿主呈现条件为 `chatInputConfigBox || HUB_RING`：标准输入模式下随 `DisplaySetting.chatInputConfigBox` 开关
 * （关盒回到输入栏与「+」面板经典位置）；圆环输入模式下走 `ChatHubRingBar` 入口，不受该开关隐藏（SPEC IA-RoundA §2.2 / §4.2）。
 *
 * 分组：生成 / 会话 / 环境（默认收起）/ 工具（默认收起）。环境与工具折起来是因为它们低频
 * 且行多——全展开会立刻顶到高度上限。
 *
 * 高度：内容视口 `heightIn(max = 窗口高 60%)` + `verticalScroll`。heightIn **必须写在
 * verticalScroll 之前**：前者约束视口，后者才在视口内滚动；写反等于不封顶。
 *
 * 写回一律走既有通道（与输入栏 /「+」面板同一方法）：助手级 = `updateAssistantControls`，
 * 会话级 = `setMemoryDisabled` / `setWorkspaceCwd`。盒内不持本地副本，所以生成中、别处改
 * 设置时这里都会自更新。
 *
 * IME 规范（AGENTS.md 规则 2）：`Column + verticalScroll`、子项常驻，无文本框；`CardGroup`
 * 是 Column 实现，天然免疫 LazyList 视口裁剪。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun ChatConfigSheet(
    assistant: Assistant,
    conversation: Conversation,
    vm: ChatVM,
    settings: Settings,
    searchModel: Model?,
    onFreezeMemory: () -> Unit,
    reasoningSupported: Boolean,
    /** 联网搜索开关（助手级）：开盒时这是**唯一**入口，输入栏的搜索图标已收起 */
    enableSearch: Boolean,
    onToggleSearch: (Boolean) -> Unit,
    onUpdateSearchService: (Int) -> Unit,
    onUpdateBuiltInSearch: ((Boolean) -> Unit)? = null,
    onRequestCompress: () -> Unit,
    onCreateScheduledTask: () -> Unit,
    onEditSystemPrompt: (() -> Unit)? = null,
    onEditGoal: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    // stringResource 不能在回调/协程里调用：先取好
    val memoryOffNotice = stringResource(R.string.chat_memory_disabled_toast_on)
    val memoryOnNotice = stringResource(R.string.chat_memory_disabled_toast_off)
    val freezeLabel = stringResource(R.string.chat_memory_freeze_action)
    val compressLabel = stringResource(R.string.chat_page_compress_context)
    val compressSupporting = conversation.messageNodes.size
        .takeIf { it > 0 }
        ?.let { stringResource(R.string.chat_page_message_count, it) }
    val inspectLabel = stringResource(R.string.prompt_inspect_title)
    val scheduledLabel = stringResource(R.string.chat_config_sheet_tile_scheduled)
    val systemPromptLabel = stringResource(R.string.chat_page_conversation_system_prompt)
    val goalLabel = stringResource(R.string.chat_page_conversation_goal)
    val configuredLabel = stringResource(R.string.setting_preferences_chip_configured)
    val workspaceRepository: WorkspaceRepository = koinInject()
    val workspaces by workspaceRepository.listFlow().collectAsState(initial = emptyList())

    // 单层子视图状态机：消除盒内二层叠 Sheet（Search / MCP / Extensions / Workspace / 元数据编辑同盒切换）
    var subPage by remember { mutableStateOf<ChatConfigSubPage>(ChatConfigSubPage.Root) }
    val extNavigation = remember { ExtensionPickerNavigation() }
    val handleBack: () -> Unit = {
        when (resolveChatConfigBack(subPage, extNavigation.isDetail)) {
            ChatConfigBackAction.EXIT_EXTENSION_DETAIL -> extNavigation.back()
            ChatConfigBackAction.RETURN_TO_ROOT -> {
                extNavigation.back()
                subPage = ChatConfigSubPage.Root
            }
            ChatConfigBackAction.DISMISS_SHEET -> onDismiss()
        }
    }
    val searchEnabledLabel = stringResource(R.string.web_search_enabled)
    val searchDisabledLabel = stringResource(R.string.web_search_disabled)
    // 搜索行要能看出「现在用的是哪种搜索」——内置搜索 / 某个服务 / 未选服务。
    // 以前只有开/关一句，关着时看不出点开会用哪个，等于把「灵活切换」藏进了开关背后。
    val reasoningPresetsList = searchModel?.let {
        reasoningPresets(it, it.findProvider(settings.providers))
    }.orEmpty()
    val validMcpIds = remember(settings.mcpServers) { settings.mcpServers.mapTo(linkedSetOf()) { it.id } }
    val validPresetIds = remember(reasoningPresetsList) {
        reasoningPresetsList.takeIf { it.isNotEmpty() }?.mapTo(linkedSetOf()) { it.id }
    }
    val effectiveConfig = remember(assistant, conversation, validMcpIds, validPresetIds) {
        resolveEffectiveSessionConfig(
            assistant = assistant,
            conversation = conversation,
            validMcpServerIds = validMcpIds,
            validReasoningPresetIds = validPresetIds,
        )
    }
    val effectiveAssistant = effectiveConfig.effectiveAssistant
    val overrideResetToast = stringResource(R.string.session_control_reset_done)
    val overrideSyncToast = stringResource(R.string.session_control_sync_done)
    val sourceOverrideLabel = stringResource(R.string.session_control_source_override)
    val sourceInheritedLabel = stringResource(R.string.session_control_source_inherited)
    val reasoningOverrideKeys = (effectiveAssistant.customBodies + searchModel?.customBodies.orEmpty())
        .reasoningOverrideKeys()
    val builtInSearchOn = searchModel?.hasBuiltInSearch(searchModel.findProvider(settings.providers)) == true
    val searchServiceName = settings.searchServices.getOrNull(settings.searchServiceSelected)?.displayName
    val effectiveSearchOn = effectiveAssistant.enableWebSearch
    val searchSubtitle = when {
        builtInSearchOn -> stringResource(R.string.chat_config_sheet_search_builtin_on)
        effectiveSearchOn && searchServiceName != null ->
            stringResource(R.string.chat_config_sheet_search_on_service, searchServiceName)
        effectiveSearchOn -> searchEnabledLabel
        searchServiceName != null -> stringResource(R.string.chat_config_sheet_search_off_service, searchServiceName)
        else -> searchDisabledLabel
    }

    // 折叠态在同一次配置过程里保持；默认收起，避免一进来就把视口顶满
    var environmentExpanded by rememberSaveable { mutableStateOf(false) }
    var toolsExpanded by rememberSaveable { mutableStateOf(false) }

    val onUpdateAssistant: (Assistant) -> Unit = { vm.updateAssistantControls(assistant, it) }
    // 折叠动效时长走全局动效档位（系统关动画时 token 为 0，等于瞬开）
    val motion = LocalMotionTokens.current

    val rootScrollState = rememberScrollState()
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = subPage is ChatConfigSubPage.Root),
    ) { _ ->
        BackHandler(enabled = subPage !is ChatConfigSubPage.Root, onBack = handleBack)
        if (subPage !is ChatConfigSubPage.Root) {
            ChatConfigSubPageBody(
                subPage = subPage,
                model = searchModel,
                assistant = effectiveAssistant,
                conversation = conversation,
                settings = settings,
                workspaces = workspaces,
                enabledSkillsSource = effectiveConfig.enabledSkillsSource,
                vm = vm,
                enableSearch = effectiveSearchOn,
                extNavigation = extNavigation,
                onUpdateAssistant = { updated ->
                    vm.updateAssistantControls(assistant, updated.copy(
                        enableWebSearch = assistant.enableWebSearch,
                        reasoningLevel = assistant.reasoningLevel,
                        reasoningPresetId = assistant.reasoningPresetId,
                        localTools = assistant.localTools,
                        mcpServers = assistant.mcpServers,
                        enabledSkills = assistant.enabledSkills,
                    ))
                },
                onUpdateMcpServers = { servers ->
                    vm.updateSessionOverrides(conversation) { it.copy(mcpServers = servers) }
                },
                onUpdateEnabledSkills = { skills ->
                    vm.updateSessionOverrides(conversation) { it.copy(enabledSkills = skills) }
                },
                onToggleSearch = { enabled ->
                    vm.updateSessionOverrides(conversation) { it.copy(enableWebSearch = enabled) }
                },
                onUpdateSearchService = onUpdateSearchService,
                onUpdateBuiltInSearch = onUpdateBuiltInSearch,
                onBack = handleBack,
                onDismissSheet = onDismiss,
            )
            return@AppModalBottomSheet
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = chatConfigSheetMaxHeight())
                .verticalScroll(rootScrollState)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_config_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            if (effectiveConfig.hasAnyOverride) {
                SessionOverrideActionBanner(
                    overrideCount = effectiveConfig.overrideCount,
                    assistantName = assistant.name,
                    onResetToAssistant = {
                        vm.clearSessionOverrides(conversation)
                        toaster.show(overrideResetToast, duration = 1.seconds)
                    },
                    onSyncToAssistant = {
                        vm.syncSessionOverridesToAssistant(
                            assistant = assistant,
                            conversation = conversation,
                            validMcpServerIds = validMcpIds,
                            validReasoningPresetIds = validPresetIds,
                        )
                        toaster.show(overrideSyncToast, duration = 1.seconds)
                    },
                )
            }

            // ── 生成 ────────────────────────────────────────────────────────────
            SectionHeader(stringResource(R.string.chat_config_sheet_group_generation))
            CardGroup {
                // 联网搜索：整行可点 = 切换至搜索子视图；右侧 Switch = 直接开关。
                // 开盒后输入栏不再有搜索图标，这一行是唯一入口（§四 行 2）。
                item(
                    onClick = { subPage = ChatConfigSubPage.Search },
                    leadingContent = {
                        // 与输入栏搜索图标同一套形态：内置 = AI 搜索图标；选服务 = 服务图标；
                        // 未选 = 放大镜。关着也照样显示，否则「会用哪个」只能点开才知道
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            when {
                                builtInSearchOn -> Icon(
                                    imageVector = HugeIcons.AiSearch02,
                                    contentDescription = null,
                                )
                                searchServiceName != null && effectiveSearchOn -> AutoAIIcon(
                                    name = searchServiceName,
                                    color = Color.Transparent,
                                )
                                else -> Icon(
                                    imageVector = HugeIcons.Search01,
                                    contentDescription = null,
                                )
                            }
                        }
                    },
                    headlineContent = {
                        Text(stringResource(if (builtInSearchOn) R.string.built_in_search_title else R.string.use_web_search))
                    },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = searchSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (builtInSearchOn && onUpdateBuiltInSearch == null) {
                                Text(
                                    text = stringResource(R.string.search_builtin_model_global_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SettingScopeBadge(
                                kind = resolveSheetSearchScopeKind(
                                    builtInSearchOn = builtInSearchOn,
                                    hasSessionBuiltInCallback = onUpdateBuiltInSearch != null,
                                    webSearchSource = effectiveConfig.webSearchSource,
                                ),
                            )
                        }
                    },
                    trailingContent = {
                        if (builtInSearchOn) {
                            val tool = if (BuiltInTools.Search in searchModel.tools) BuiltInTools.Search else BuiltInTools.DeepSeekWebSearch
                            BuiltInSearchSwitch(searchModel, tool, onUpdateBuiltInSearch)
                        } else {
                            Switch(
                                checked = effectiveSearchOn,
                                onCheckedChange = { enabled ->
                                    vm.updateSessionOverrides(conversation) { it.copy(enableWebSearch = enabled) }
                                },
                            )
                        }
                    },
                )
                // 思考档位：默认仅覆写当前会话，不污染全局助手
                item(
                    headlineContent = { Text(stringResource(R.string.setting_provider_page_reasoning)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (reasoningSupported) {
                                ReasoningInlinePicker(
                                    selectedLevel = effectiveAssistant.reasoningLevel,
                                    onSelect = { level ->
                                        vm.updateSessionOverrides(conversation) { it.withReasoning(level, null) }
                                    },
                                    presets = reasoningPresetsList,
                                    selectedPresetId = effectiveAssistant.reasoningPresetId,
                                    onSelectPreset = { preset ->
                                        vm.updateSessionOverrides(conversation) {
                                            it.withReasoning(preset?.level, preset?.id)
                                        }
                                    },
                                    overrideKeys = reasoningOverrideKeys,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.chat_config_sheet_reasoning_unsupported),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SettingScopeBadge(
                                kind = SettingScopeKind.fromConfigSource(effectiveConfig.reasoningSource),
                            )
                        }
                    },
                )
            }

            // ── 会话 ────────────────────────────────────────────────────────────
            SectionHeader(stringResource(R.string.chat_config_sheet_group_conversation))
            SessionPermissionModeCard(
                mode = conversation.permissionMode,
                isEmptySession = conversation.messageNodes.isEmpty(),
                onSelectMode = { mode -> vm.setPermissionMode(conversation, mode) },
            )
            if (assistant.enableMemory) {
                CardGroup {
                    item(
                        headlineContent = { Text(stringResource(R.string.chat_memory_disabled_toggle)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SettingScopeBadge(kind = SettingScopeKind.SESSION_LOCAL)
                                Text(
                                    text = stringResource(R.string.chat_memory_session_only_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        trailingContent = {
                            Switch(
                                checked = conversation.memoryDisabled,
                                onCheckedChange = { disabled ->
                                    vm.setMemoryDisabled(conversation, disabled)
                                    toaster.show(
                                        message = if (disabled) memoryOffNotice else memoryOnNotice,
                                        duration = 1.seconds,
                                    )
                                },
                            )
                        },
                    )
                }
            }

            // 动作类条目并排（两列 tile）；开关类（记忆）留整行——Switch + 长标签挤进半屏会点错
            ConfigTileGrid(
                listOfNotNull(
                    if (assistant.allowConversationSystemPrompt) ConfigTileSpec(
                        icon = HugeIcons.Setting07,
                        label = systemPromptLabel,
                        supporting = conversation.customSystemPrompt?.takeIf { it.isNotBlank() }?.let { configuredLabel },
                        onClick = { subPage = ChatConfigSubPage.SystemPrompt },
                    ) else null,
                    ConfigTileSpec(
                        icon = HugeIcons.CheckList,
                        label = goalLabel,
                        supporting = conversation.goal?.takeIf { it.isNotBlank() }?.let { configuredLabel },
                        onClick = { subPage = ChatConfigSubPage.Goal },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Time02,
                        label = scheduledLabel,
                        onClick = {
                            onDismiss()
                            onCreateScheduledTask()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Package01,
                        label = compressLabel,
                        supporting = compressSupporting,
                        onClick = {
                            onDismiss()
                            onRequestCompress()
                        },
                    ),
                    if (assistant.enableMemory) ConfigTileSpec(
                        icon = HugeIcons.Brain02,
                        label = freezeLabel,
                        onClick = onFreezeMemory,
                    ) else null,
                    ConfigTileSpec(
                        icon = HugeIcons.Search01,
                        label = inspectLabel,
                        onClick = {
                            onDismiss()
                            navController.navigate(Screen.PromptInspect(conversation.id.toString()))
                        },
                    ),
                )
            )

            // ── 环境（默认收起）────────────────────────────────────────────────
            val envWorkspaceToken = stringResource(
                R.string.assistant_detail_workspace_inline,
                assistant.boundWorkspaces(workspaces).joinToString { it.name }
                    .ifBlank { stringResource(R.string.assistant_page_workspace_unbound) },
            )
            val envMcpToken = stringResource(R.string.chat_config_env_mcp_token, effectiveAssistant.mcpServers.size)
            val envExtToken = stringResource(
                R.string.chat_config_env_ext_token,
                chatExtensionsActiveCount(effectiveAssistant, conversation),
            )
            val envOverriddenToken = if (
                effectiveConfig.mcpServersSource == ConfigValueSource.OVERRIDE ||
                effectiveConfig.enabledSkillsSource == ConfigValueSource.OVERRIDE
            ) {
                stringResource(R.string.chat_config_overridden_short)
            } else ""
            CollapsibleHeader(
                title = stringResource(R.string.chat_config_sheet_group_environment),
                expanded = environmentExpanded,
                hint = buildFoldHint(listOf(envWorkspaceToken, envMcpToken, envExtToken, envOverriddenToken)),
                onToggle = { environmentExpanded = !environmentExpanded },
            )
            // 折叠用 AnimatedVisibility 而不是 if：展开时高度渐变，内容不会「蹦」一下；
            // 外层 Column 的 12dp 间距进不来，故自带一个 Column 管间距。
            AnimatedVisibility(
                visible = environmentExpanded,
                enter = expandVertically(animationSpec = tween(motion.standardMs)) + fadeIn(animationSpec = tween(motion.quickMs)),
                exit = shrinkVertically(animationSpec = tween(motion.standardMs)) + fadeOut(animationSpec = tween(motion.quickMs)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (workspaces.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            ChatWorkspaceTile(
                                assistant = assistant,
                                conversation = conversation,
                                workspaces = workspaces,
                                onUpdateAssistant = onUpdateAssistant,
                                onUpdateConversation = { vm.setWorkspaceCwd(it.workspaceCwd) },
                                onNavigateToManage = {
                                    onDismiss()
                                    navController.navigate(Screen.Workspaces)
                                },
                                onClick = { subPage = ChatConfigSubPage.Workspace },
                            )
                        }
                        if (chatWorkspaceCwdAvailable(assistant, workspaces)) {
                            Box(Modifier.weight(1f)) {
                                ChatWorkspaceCwdTile(
                                    assistant = assistant,
                                    conversation = conversation,
                                    workspaces = workspaces,
                                    onUpdateConversation = { vm.setWorkspaceCwd(it.workspaceCwd) },
                                    onClick = { subPage = ChatConfigSubPage.WorkspaceCwd },
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                // MCP 与扩展同样并排：状态（同步中 / 启用数 / 生效项数）落在副标题上，
                // 点选在同一 BottomSheet 内切换子视图，消除二层叠 Sheet。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (settings.mcpServers.isNotEmpty()) {
                        Box(Modifier.weight(1f)) {
                            McpTile(
                                assistant = effectiveAssistant,
                                servers = settings.mcpServers,
                                mcpManager = vm.mcpManager,
                                onUpdateAssistant = { updated ->
                                    vm.updateSessionOverrides(conversation) { it.copy(mcpServers = updated.mcpServers) }
                                },
                                onClick = { subPage = ChatConfigSubPage.Mcp },
                            )
                        }
                        Box(Modifier.weight(1f)) {
                            ChatExtensionsTile(
                                assistant = effectiveAssistant,
                                conversation = conversation,
                                settings = settings,
                                onUpdateAssistant = { updated ->
                                    if (updated.enabledSkills != effectiveAssistant.enabledSkills) {
                                        vm.updateSessionOverrides(conversation) { it.copy(enabledSkills = updated.enabledSkills) }
                                    } else {
                                        onUpdateAssistant(updated)
                                    }
                                },
                                onUpdateConversationInjections = { modeIds, loreIds ->
                                    vm.setConversationInjections(modeIds, loreIds)
                                },
                                onDismissHost = onDismiss,
                                onClick = {
                                    extNavigation.back()
                                    subPage = ChatConfigSubPage.Extensions
                                },
                            )
                        }
                    } else {
                        // 没配 MCP 时扩展左对齐占半屏，尾部留空保持两列等宽节奏
                        Box(Modifier.weight(1f)) {
                            ChatExtensionsTile(
                                assistant = effectiveAssistant,
                                conversation = conversation,
                                settings = settings,
                                onUpdateAssistant = { updated ->
                                    if (updated.enabledSkills != effectiveAssistant.enabledSkills) {
                                        vm.updateSessionOverrides(conversation) { it.copy(enabledSkills = updated.enabledSkills) }
                                    } else {
                                        onUpdateAssistant(updated)
                                    }
                                },
                                onUpdateConversationInjections = { modeIds, loreIds ->
                                    vm.setConversationInjections(modeIds, loreIds)
                                },
                                onDismissHost = onDismiss,
                                onClick = {
                                    extNavigation.back()
                                    subPage = ChatConfigSubPage.Extensions
                                },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                }
            }

            // ── 工具（默认收起）────────────────────────────────────────────────
            CollapsibleHeader(
                title = stringResource(R.string.chat_config_sheet_tools),
                expanded = toolsExpanded,
                hint = stringResource(
                    R.string.chat_config_sheet_tools_count,
                    effectiveAssistant.localTools.count { it in thinConfigurableTools },
                    thinConfigurableTools.size,
                ) + " · " + if (effectiveConfig.localToolsSource == ConfigValueSource.OVERRIDE) {
                    sourceOverrideLabel
                } else {
                    sourceInheritedLabel
                },
                onToggle = { toolsExpanded = !toolsExpanded },
            )
            AnimatedVisibility(
                visible = toolsExpanded,
                enter = expandVertically(animationSpec = tween(motion.standardMs)) + fadeIn(animationSpec = tween(motion.quickMs)),
                exit = shrinkVertically(animationSpec = tween(motion.standardMs)) + fadeOut(animationSpec = tween(motion.quickMs)),
            ) {
                CardGroup {
                    thinConfigurableTools.forEach { option ->
                        item(
                            headlineContent = { Text(localToolLabel(option)) },
                            trailingContent = {
                                Switch(
                                    checked = effectiveAssistant.localTools.contains(option),
                                    onCheckedChange = { enabled ->
                                        vm.updateSessionOverrides(conversation) {
                                            val current = it.localTools ?: assistant.localTools
                                            val tools = when {
                                                !enabled -> current - option
                                                option !in current -> current + option
                                                else -> current
                                            }
                                            it.copy(localTools = tools)
                                        }
                                    },
                                )
                            },
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.session_control_scope_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

/** 可折叠分组头：整行可点，箭头随状态翻转。 */
@Composable
private fun CollapsibleHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    hint: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** SPEC §4.1：生成组搜索行作用域徽标（按真实写入通道而非模型标签）。 */
internal fun resolveSheetSearchScopeKind(
    builtInSearchOn: Boolean,
    hasSessionBuiltInCallback: Boolean,
    webSearchSource: ConfigValueSource,
): SettingScopeKind = when {
    builtInSearchOn -> builtInSearchScopeKind(hasSessionBuiltInCallback)
    else -> SettingScopeKind.fromConfigSource(webSearchSource)
}

/** 会话配置盒内容视口上限：窗口高 60%（折叠段展开只推高内容，不把 sheet 顶到全屏）。 */
private const val CHAT_CONFIG_SHEET_MAX_HEIGHT_RATIO = 0.6f

/**
 * 盒内容最大高度。取窗口容器高度而非 `Configuration.screenHeightDp`：分屏/自由窗口下
 * 后者仍是整块屏幕的高度，前者才是当前窗口真正可用的高度。
 */
@Composable
private fun chatConfigSheetMaxHeight(): Dp {
    val containerHeightPx = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { (containerHeightPx * CHAT_CONFIG_SHEET_MAX_HEIGHT_RATIO).toDp() }
}

/** 薄版收编的工具子集：无系统权限门槛、开关即生效的 8 件。 */
private val thinConfigurableTools = listOf(
    LocalToolOption.JavascriptEngine,
    LocalToolOption.TimeInfo,
    LocalToolOption.Clipboard,
    LocalToolOption.Tts,
    LocalToolOption.AskUser,
    LocalToolOption.ChartDisplay,
    LocalToolOption.TodoPlan,
    LocalToolOption.Goal,
)

/** 与助手设置页同一套标题文案（不重复造词）。sealed 全枚举，缺分支编译不过。 */
@Composable
private fun localToolLabel(option: LocalToolOption): String = when (option) {
    LocalToolOption.JavascriptEngine -> stringResource(R.string.assistant_page_local_tools_javascript_engine_title)
    LocalToolOption.TimeInfo -> stringResource(R.string.assistant_page_local_tools_time_info_title)
    LocalToolOption.Clipboard -> stringResource(R.string.assistant_page_local_tools_clipboard_title)
    LocalToolOption.Tts -> stringResource(R.string.assistant_page_local_tools_tts_title)
    LocalToolOption.AskUser -> stringResource(R.string.assistant_page_local_tools_ask_user_title)
    LocalToolOption.ScreenTime -> stringResource(R.string.assistant_page_local_tools_screen_time_title)
    LocalToolOption.Calendar -> stringResource(R.string.assistant_page_local_tools_calendar_title)
    LocalToolOption.ChartDisplay -> stringResource(R.string.assistant_page_local_tools_chart_display_title)
    LocalToolOption.TodoPlan -> stringResource(R.string.assistant_page_local_tools_todo_plan_title)
    LocalToolOption.Goal -> stringResource(R.string.assistant_page_local_tools_goal_title)
    LocalToolOption.PhoneUse -> stringResource(R.string.assistant_page_local_tools_phone_use_title)
}
