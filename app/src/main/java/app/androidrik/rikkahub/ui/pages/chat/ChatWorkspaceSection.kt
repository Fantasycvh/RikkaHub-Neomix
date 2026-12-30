package app.androidrik.rikkahub.ui.pages.chat

// P0 平移 + P2 增补：工作区相关入口自 components/ai/FilesPicker.kt 抽出。
// - Row 版：给「+」面板（关盒 / 群聊时的经典形态）用，保留详情 / 终端快捷图标；
// - Tile 版：给配置盒的两列网格用（并排后放不下两个图标按钮，管理入口走选择面板）。
// 两份共用 ChatWorkspaceSheetHost，**换绑清 CWD 的契约只写一次**。

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.boundWorkspaces
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.ai.ConfigTile
import app.androidrik.rikkahub.ui.components.ai.ConfigTileGrid
import app.androidrik.rikkahub.ui.components.ai.ConfigTileSpec
import app.androidrik.rikkahub.ui.components.ai.CompactPickerListItem
import app.androidrik.rikkahub.ui.components.ai.WorkspaceCwdPickerSheet
import app.androidrik.rikkahub.ui.components.ai.WorkspaceSelectSheet
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.workspace.WorkspaceShellStatus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Settings02

/**
 * 工作区行（「+」面板形态）：入口 + 绑定态副标题 + 详情/终端快捷动作 + 选择面板。
 *
 * 详情、终端和工作目录始终跟随主工作区。只增删附加工作区时保留会话当前目录。
 */
@Composable
internal fun ChatWorkspaceRow(
    assistant: Assistant,
    conversation: Conversation,
    workspaces: List<WorkspaceEntity>,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToTerminal: (String) -> Unit,
    onNavigateToManage: () -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    val boundWorkspace = remember(workspaces, assistant.workspaceId) {
        workspaces.find { it.id == assistant.workspaceId?.toString() }
    }

    CompactPickerListItem(
        icon = HugeIcons.Codesandbox,
        text = stringResource(R.string.assistant_page_workspace),
        supportingText = assistant.boundWorkspaces(workspaces).joinToString { it.name }.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.assistant_page_workspace_unbound),
        onClick = { showSheet = true },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (boundWorkspace != null) {
                IconButton(onClick = { onNavigateToDetail(boundWorkspace.id) }) {
                    Icon(
                        imageVector = HugeIcons.Settings02,
                        contentDescription = stringResource(R.string.workspace_detail),
                    )
                }
                if (boundWorkspace.supportsTerminal()) {
                    IconButton(onClick = { onNavigateToTerminal(boundWorkspace.id) }) {
                        Icon(
                            imageVector = HugeIcons.ComputerTerminal01,
                            contentDescription = stringResource(R.string.workspace_terminal),
                        )
                    }
                }
            }
        }
    }

    if (showSheet) {
        ChatWorkspaceSheetHost(
            assistant = assistant,
            conversation = conversation,
            workspaces = workspaces,
            onUpdateAssistant = onUpdateAssistant,
            onUpdateConversation = onUpdateConversation,
            onNavigateToManage = onNavigateToManage,
            onDismiss = { showSheet = false },
        )
    }
}

/** 工作区 tile（配置盒两列网格形态）：副标题就是绑定态，管理入口在选择面板里。 */
@Composable
internal fun ChatWorkspaceTile(
    assistant: Assistant,
    conversation: Conversation,
    workspaces: List<WorkspaceEntity>,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
    onNavigateToManage: () -> Unit,
    onClick: (() -> Unit)? = null,
) {
    var showSheet by remember { mutableStateOf(false) }

    ConfigTile(
        modifier = Modifier.fillMaxWidth(),
        spec = ConfigTileSpec(
            icon = HugeIcons.Codesandbox,
            label = stringResource(R.string.assistant_page_workspace),
            supporting = (assistant.boundWorkspaces(workspaces).joinToString { it.name }.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.assistant_page_workspace_unbound)) +
                " · " + stringResource(R.string.chat_config_sheet_scope_assistant),
            onClick = {
                if (onClick != null) {
                    onClick()
                } else {
                    showSheet = true
                }
            },
        ),
    )

    if (onClick == null && showSheet) {
        ChatWorkspaceSheetHost(
            assistant = assistant,
            conversation = conversation,
            workspaces = workspaces,
            onUpdateAssistant = onUpdateAssistant,
            onUpdateConversation = onUpdateConversation,
            onNavigateToManage = onNavigateToManage,
            onDismiss = { showSheet = false },
        )
    }
}

/**
 * 工作区 CWD 行：只在「已绑定工作区且 shell 就绪」时出现，未绑定则什么都不渲染。
 */
@Composable
internal fun ChatWorkspaceCwdRow(
    assistant: Assistant,
    conversation: Conversation,
    workspaces: List<WorkspaceEntity>,
    onUpdateConversation: (Conversation) -> Unit,
) {
    val boundWorkspace = remember(workspaces, assistant.workspaceId) {
        workspaces.find { it.id == assistant.workspaceId?.toString() }
    }
    if (boundWorkspace == null || boundWorkspace.shellStatus != WorkspaceShellStatus.READY.name) return

    var showCwdSheet by remember { mutableStateOf(false) }
    TextButton(
        onClick = { showCwdSheet = true },
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    ) {
        Icon(
            imageVector = HugeIcons.Folder01,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = conversation.workspaceCwd ?: boundWorkspace.workspaceDir().orEmpty(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (showCwdSheet) {
        ChatWorkspaceCwdSheetHost(
            boundWorkspace = boundWorkspace,
            conversation = conversation,
            onUpdateConversation = onUpdateConversation,
            onDismiss = { showCwdSheet = false },
        )
    }
}

/** 工作区 CWD tile（配置盒两列网格形态）：未绑定或 shell 未就绪时不出现。 */
@Composable
internal fun ChatWorkspaceCwdTile(
    assistant: Assistant,
    conversation: Conversation,
    workspaces: List<WorkspaceEntity>,
    onUpdateConversation: (Conversation) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    val boundWorkspace = remember(workspaces, assistant.workspaceId) {
        workspaces.find { it.id == assistant.workspaceId?.toString() }
    }
    if (boundWorkspace == null || boundWorkspace.shellStatus != WorkspaceShellStatus.READY.name) return

    var showCwdSheet by remember { mutableStateOf(false) }
    val current = conversation.workspaceCwd
    ConfigTile(
        modifier = Modifier.fillMaxWidth(),
        spec = ConfigTileSpec(
            icon = HugeIcons.Folder01,
            label = stringResource(R.string.chat_config_sheet_cwd),
            // 副标题只给末段目录名：tile 宽度放不下完整路径，完整路径在选择面板里
            supporting = current?.substringAfterLast('/')?.ifBlank { current }
                ?: boundWorkspace.workspaceDir().substringAfterLast('/'),
            onClick = {
                if (onClick != null) {
                    onClick()
                } else {
                    showCwdSheet = true
                }
            },
        ),
    )
    if (onClick == null && showCwdSheet) {
        ChatWorkspaceCwdSheetHost(
            boundWorkspace = boundWorkspace,
            conversation = conversation,
            onUpdateConversation = onUpdateConversation,
            onDismiss = { showCwdSheet = false },
        )
    }
}

/** 两列网格里「目录」格是否可用（未绑定时整格留白，不留半截）。 */
internal fun chatWorkspaceCwdAvailable(
    assistant: Assistant,
    workspaces: List<WorkspaceEntity>,
): Boolean {
    val bound = workspaces.find { it.id == assistant.workspaceId?.toString() } ?: return false
    return bound.shellStatus == WorkspaceShellStatus.READY.name
}

internal fun applyWorkspaceSelection(
    assistant: Assistant,
    conversation: Conversation,
    selection: Assistant,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
) {
    if (selection.workspaceId != assistant.workspaceId || selection.extraWorkspaceIds != assistant.extraWorkspaceIds) {
        onUpdateAssistant(selection)
        if (selection.workspaceId != assistant.workspaceId && conversation.workspaceCwd != null) {
            onUpdateConversation(conversation.copy(workspaceCwd = null))
        }
    }
}

/** 工作区选择面板 + 换绑语义（Row / Tile 共用，避免两处各写一遍清 CWD 的契约）。 */
@Composable
private fun ChatWorkspaceSheetHost(
    assistant: Assistant,
    conversation: Conversation,
    workspaces: List<WorkspaceEntity>,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
    onNavigateToManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    WorkspaceSelectSheet(
        assistant = assistant,
        workspaces = workspaces,
        onSelect = { selection ->
            applyWorkspaceSelection(
                assistant = assistant,
                conversation = conversation,
                selection = selection,
                onUpdateAssistant = onUpdateAssistant,
                onUpdateConversation = onUpdateConversation,
            )
            onDismiss()
        },
        onManage = {
            onDismiss()
            onNavigateToManage()
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ChatWorkspaceCwdSheetHost(
    boundWorkspace: WorkspaceEntity,
    conversation: Conversation,
    onUpdateConversation: (Conversation) -> Unit,
    onDismiss: () -> Unit,
) {
    WorkspaceCwdPickerSheet(
        workspaceId = boundWorkspace.id,
        workspaceDir = boundWorkspace.workspaceDir(),
        currentCwd = conversation.workspaceCwd,
        onSelectCwd = { newCwd ->
            onUpdateConversation(conversation.copy(workspaceCwd = newCwd))
        },
        onDismiss = onDismiss,
    )
}
