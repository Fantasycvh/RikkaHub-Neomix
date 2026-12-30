package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.mcp.McpStatus
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.ai.provider.Model
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.ConfigValueSource
import app.androidrik.rikkahub.ui.components.ai.ExtensionTab
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.material3.Surface
import app.androidrik.rikkahub.ui.components.ai.ChatExtensionsContent
import app.androidrik.rikkahub.ui.components.ai.ExtensionPickerNavigation
import app.androidrik.rikkahub.ui.components.ai.McpPickerContent
import app.androidrik.rikkahub.ui.components.ai.SearchPickerContent
import app.androidrik.rikkahub.ui.components.ai.WorkspaceCwdPickerContent
import app.androidrik.rikkahub.ui.components.ai.WorkspaceSelectContent
import app.androidrik.rikkahub.ui.context.LocalNavController
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01

internal sealed interface ChatConfigSubPage {
    data object Root : ChatConfigSubPage
    data object Search : ChatConfigSubPage
    data object Mcp : ChatConfigSubPage
    data object Extensions : ChatConfigSubPage
    data object Workspace : ChatConfigSubPage
    data object WorkspaceCwd : ChatConfigSubPage
    data object SystemPrompt : ChatConfigSubPage
    data object Goal : ChatConfigSubPage
}

internal enum class ChatConfigBackAction {
    DISMISS_SHEET,
    EXIT_EXTENSION_DETAIL,
    RETURN_TO_ROOT,
}

internal fun resolveChatConfigBack(
    current: ChatConfigSubPage,
    extensionInDetail: Boolean,
): ChatConfigBackAction = when {
    current is ChatConfigSubPage.Root -> ChatConfigBackAction.DISMISS_SHEET
    current is ChatConfigSubPage.Extensions && extensionInDetail -> ChatConfigBackAction.EXIT_EXTENSION_DETAIL
    else -> ChatConfigBackAction.RETURN_TO_ROOT
}

@Composable
internal fun ChatConfigSubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = HugeIcons.ArrowLeft01,
                contentDescription = stringResource(R.string.back),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** SPEC IA-RoundA §4.1：Extensions 子页按当前 Tab 计算徽标；null 表示模式注入在会话注入开启时走混合说明文案。 */
internal fun resolveExtensionTabScopeBadge(
    tab: ExtensionTab,
    allowConversationInjection: Boolean,
    enabledSkillsSource: ConfigValueSource,
): SettingScopeKind? = when (tab) {
    ExtensionTab.QUICK_MESSAGES -> SettingScopeKind.ASSISTANT
    ExtensionTab.MODE_INJECTIONS -> if (allowConversationInjection) null else SettingScopeKind.ASSISTANT
    ExtensionTab.LOREBOOKS -> if (allowConversationInjection) SettingScopeKind.SESSION_LOCAL else SettingScopeKind.ASSISTANT
    ExtensionTab.SKILLS -> if (enabledSkillsSource == ConfigValueSource.OVERRIDE) {
        SettingScopeKind.SESSION_OVERRIDE
    } else {
        SettingScopeKind.INHERITED
    }
}

@Composable
private fun SubPageScopeBanner(kind: SettingScopeKind?, noteText: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (kind != null) SettingScopeBadge(kind = kind)
        if (noteText != null) {
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SubPageNoteCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = appSkinRoundedShape(10f),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun ChatConfigSubPageBody(
    subPage: ChatConfigSubPage,
    assistant: Assistant,
    conversation: Conversation,
    settings: Settings,
    model: Model?,
    workspaces: List<WorkspaceEntity>,
    enabledSkillsSource: ConfigValueSource,
    vm: ChatVM,
    enableSearch: Boolean,
    extNavigation: ExtensionPickerNavigation,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateMcpServers: ((Set<Uuid>) -> Unit)? = null,
    onUpdateEnabledSkills: ((Set<String>) -> Unit)? = null,
    onToggleSearch: (Boolean) -> Unit,
    onUpdateSearchService: (Int) -> Unit,
    onUpdateBuiltInSearch: ((Boolean) -> Unit)?,
    onBack: () -> Unit,
    onDismissSheet: () -> Unit,
) {
    val navController = LocalNavController.current
    when (subPage) {
        ChatConfigSubPage.Root -> Unit

        ChatConfigSubPage.Search -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.7f)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.search_picker_title),
                    onBack = onBack,
                )
                SearchPickerContent(
                    enableSearch = enableSearch,
                    settings = settings,
                    model = model,
                    onToggleSearch = onToggleSearch,
                    onUpdateSearchService = onUpdateSearchService,
                    onUpdateBuiltInSearch = onUpdateBuiltInSearch,
                    onDismissHost = onDismissSheet,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }

        ChatConfigSubPage.Mcp -> {
            val status by vm.mcpManager.syncingStatus.collectAsStateWithLifecycle()
            val loading = status.values.any { it == McpStatus.Connecting }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.7f)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.mcp_picker_title),
                    onBack = onBack,
                )
                SubPageNoteCard(text = stringResource(R.string.chat_config_mcp_session_override_note))
                McpPickerContent(
                    assistant = assistant,
                    servers = settings.mcpServers,
                    loading = loading,
                    onUpdateAssistant = { updated ->
                        if (onUpdateMcpServers != null && updated.mcpServers != assistant.mcpServers) {
                            onUpdateMcpServers(updated.mcpServers)
                        } else {
                            onUpdateAssistant(updated)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }

        ChatConfigSubPage.Extensions -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.75f)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.assistant_page_tab_extensions),
                    onBack = onBack,
                )
                ChatExtensionsContent(
                    conversation = conversation,
                    assistant = assistant,
                    settings = settings,
                    navigation = extNavigation,
                    onUpdateAssistant = { updated ->
                        if (onUpdateEnabledSkills != null && updated.enabledSkills != assistant.enabledSkills) {
                            onUpdateEnabledSkills(updated.enabledSkills)
                        } else {
                            onUpdateAssistant(updated)
                        }
                    },
                    onUpdateConversationInjections = { modeIds, loreIds ->
                        vm.setConversationInjections(modeIds, loreIds)
                    },
                    onDismissHost = onDismissSheet,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    scopeBanner = { tab ->
                        val badgeKind = resolveExtensionTabScopeBadge(
                            tab = tab,
                            allowConversationInjection = assistant.allowConversationPromptInjection,
                            enabledSkillsSource = enabledSkillsSource,
                        )
                        if (badgeKind != null) {
                            SubPageScopeBanner(kind = badgeKind)
                        } else {
                            SubPageScopeBanner(
                                kind = null,
                                noteText = stringResource(R.string.chat_config_ext_injection_mixed_scope),
                            )
                        }
                    },
                )
            }
        }

        ChatConfigSubPage.Workspace -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.workspace_select),
                    onBack = onBack,
                )
                SubPageScopeBanner(kind = SettingScopeKind.ASSISTANT)
                SubPageNoteCard(text = stringResource(R.string.chat_config_workspace_change_warning))
                WorkspaceSelectContent(
                    assistant = assistant,
                    workspaces = workspaces,
                    onSelect = { selection ->
                        applyWorkspaceSelection(
                            assistant = assistant,
                            conversation = conversation,
                            selection = selection,
                            onUpdateAssistant = onUpdateAssistant,
                            onUpdateConversation = { vm.setWorkspaceCwd(it.workspaceCwd) },
                        )
                        onBack()
                    },
                    onManage = {
                        onDismissSheet()
                        navController.navigate(Screen.Workspaces)
                    },
                )
            }
        }

        ChatConfigSubPage.WorkspaceCwd -> {
            val boundWorkspace = workspaces.find { it.id == assistant.workspaceId?.toString() }
            if (boundWorkspace == null) {
                LaunchedEffect(Unit) { onBack() }
                return
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.workspace_cwd_select_directory),
                    onBack = onBack,
                )
                SubPageScopeBanner(kind = SettingScopeKind.SESSION_LOCAL)
                WorkspaceCwdPickerContent(
                    workspaceId = boundWorkspace.id,
                    workspaceDir = boundWorkspace.workspaceDir(),
                    currentCwd = conversation.workspaceCwd,
                    onSelectCwd = { newCwd -> vm.setWorkspaceCwd(newCwd) },
                    onDone = onBack,
                )
            }
        }

        ChatConfigSubPage.SystemPrompt -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.chat_page_conversation_system_prompt),
                    onBack = onBack,
                )
                ConversationMetadataTextContent(
                    label = stringResource(R.string.chat_page_conversation_system_prompt_hint),
                    initialValue = conversation.customSystemPrompt,
                    onSave = { prompt ->
                        vm.setConversationSystemPrompt(prompt)
                        onBack()
                    },
                    onCancel = onBack,
                )
            }
        }

        ChatConfigSubPage.Goal -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatConfigSubPageHeader(
                    title = stringResource(R.string.chat_page_conversation_goal),
                    onBack = onBack,
                )
                ConversationMetadataTextContent(
                    label = stringResource(R.string.chat_page_conversation_goal_hint),
                    initialValue = conversation.goal,
                    onSave = { goal ->
                        vm.updateConversationGoal(goal)
                        onBack()
                    },
                    onCancel = onBack,
                )
            }
        }
    }
}
