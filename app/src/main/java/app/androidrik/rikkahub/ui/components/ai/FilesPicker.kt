package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Files02
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Setting07
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.hugeicons.stroke.Time02
import me.rerere.hugeicons.stroke.Video01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.mcp.McpManager
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.components.sketch.SketchDialog
import app.androidrik.rikkahub.ui.pages.chat.ChatWorkspaceCwdRow
import app.androidrik.rikkahub.ui.pages.chat.ChatWorkspaceRow
import app.androidrik.rikkahub.ui.components.ui.ExtensionSelector
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionCamera
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import com.dokar.sonner.ToastType
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@Composable
internal fun FilesPicker(
    conversation: Conversation,
    assistant: Assistant,
    state: ChatInputState,
    mcpManager: McpManager,
    /** 请求打开压缩参数对话框（对话框本身由 ChatPage 渲染：容量面板也要用它）。 */
    onRequestCompress: () -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismiss: () -> Unit,
    onTakePic: () -> Unit,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onPickAudio: () -> Unit,
    onPickFile: () -> Unit,
    /** 「为此会话创建定时任务」：由 ChatPage 提供（跳转前要先同步落库，见 ChatVM.saveConversationNow） */
    onCreateScheduledTask: () -> Unit = {},
    onEditSystemPrompt: (() -> Unit)? = null,
    onEditGoal: (() -> Unit)? = null,
) {
    val settings = LocalSettings.current
    val provider = settings.getCurrentChatModel()?.findProvider(providers = settings.providers)
    val navController = LocalNavController.current
    val workspaceRepository: WorkspaceRepository = koinInject()
    val workspaces by workspaceRepository.listFlow().collectAsState(initial = emptyList())
    // 会话配置盒模式：开 = 面板只留「产生附件」的按钮；群聊没有盒，故群聊下保持原样
    // （否则配置入口会一个不剩）。design-chat-config-consolidation.md §四 / D7。
    val pureAttachmentsOnly = (settings.displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING ||
        settings.displaySetting.chatInputConfigBox) && assistant.groupChatContext == null

    // 新草图：画板确认后落成聊天附件，走和相册导入相同的 upload/managed_files 持久化路径
    val sketchSaveFailed = stringResource(R.string.sketch_save_failed)
    val toaster = LocalToaster.current
    val filesManager: FilesManager = koinInject()
    val scope = rememberCoroutineScope()
    var showSketch by remember { mutableStateOf(false) }
    if (showSketch) {
        SketchDialog(
            onDismiss = { showSketch = false },
            onConfirm = { result ->
                showSketch = false
                scope.launch {
                    val uri = filesManager.createChatFileBySketch(result)
                    if (uri == null) {
                        toaster.show(
                            message = sketchSaveFailed,
                            type = ToastType.Error,
                        )
                        return@launch
                    }
                    state.addImages(listOf(uri))
                    onDismiss()
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp)
            // 矮屏上放不下时可以滚动，避免底部的入口被挤出屏幕（上游 a046505a6，#2258）
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TakePicButton(onLaunchCamera = onTakePic)

            ImagePickButton(onClick = onPickImage)

            SketchButton(onClick = { showSketch = true })

            if (provider != null && provider is ProviderSetting.Google) {
                VideoPickButton(onClick = onPickVideo)

                AudioPickButton(onClick = onPickAudio)
            }

            FilePickButton(onClick = onPickFile)
        }

        // 会话配置盒模式开时，配置类入口已全部迁入盒（§四 行 2-8），面板只留上面 6 个按钮。
        // 关盒 / 群聊时保持原有 7 行，形状与薄盒上线前一致。
        if (!pureAttachmentsOnly) {
            ClassicPanelConfigRows(
                conversation = conversation,
                assistant = assistant,
                mcpManager = mcpManager,
                workspaces = workspaces,
                onRequestCompress = onRequestCompress,
                onUpdateAssistant = onUpdateAssistant,
                onUpdateConversation = onUpdateConversation,
                onUpdateConversationInjections = onUpdateConversationInjections,
                onDismiss = onDismiss,
                onCreateScheduledTask = onCreateScheduledTask,
                onEditSystemPrompt = onEditSystemPrompt,
                onEditGoal = onEditGoal,
            )
        }
    }
}

/** SPEC IA-RoundA §4.2 / §8.1：B1-1C 纯抽取的经典面板配置行；B4-4C 再在同一份列表内分组排序。 */
@Composable
internal fun ClassicPanelConfigRows(
    conversation: Conversation,
    assistant: Assistant,
    mcpManager: McpManager,
    workspaces: List<app.androidrik.rikkahub.data.db.entity.WorkspaceEntity>,
    onRequestCompress: () -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateConversation: (Conversation) -> Unit,
    onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit,
    onDismiss: () -> Unit,
    onCreateScheduledTask: () -> Unit,
    onEditSystemPrompt: (() -> Unit)? = null,
    onEditGoal: (() -> Unit)? = null,
) {
    val settings = LocalSettings.current
    val navController = LocalNavController.current
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth()
            )

            if (workspaces.isNotEmpty()) {
                ChatWorkspaceRow(
                    assistant = assistant,
                    conversation = conversation,
                    workspaces = workspaces,
                    onUpdateAssistant = onUpdateAssistant,
                    onUpdateConversation = onUpdateConversation,
                    onNavigateToDetail = { id ->
                        onDismiss()
                        navController.navigate(Screen.WorkspaceDetail(id))
                    },
                    onNavigateToTerminal = { id ->
                        onDismiss()
                        navController.navigate(Screen.WorkspaceTerminal(id))
                    },
                    onNavigateToManage = {
                        onDismiss()
                        navController.navigate(Screen.Workspaces)
                    },
                )
            }

            // 会话级动作行：MCP 与「为此会话创建定时任务」并排一行（窄行省高度）；
            // 定时任务与压缩/提示词预览一样是「对这条会话发起的动作」，不是聊天内容的一部分
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (settings.mcpServers.isNotEmpty()) {
                    McpPickerListItem(
                        assistant = assistant,
                        servers = settings.mcpServers,
                        mcpManager = mcpManager,
                        modifier = Modifier.weight(1f),
                        onUpdateAssistant = onUpdateAssistant,
                    )
                }
                CompactPickerListItem(
                    icon = HugeIcons.Time02,
                    text = stringResource(R.string.scheduled_task_create_for_conversation),
                    onClick = {
                        onDismiss()
                        onCreateScheduledTask()
                    },
                    modifier = if (settings.mcpServers.isNotEmpty()) Modifier.weight(1.5f) else Modifier,
                )
            }

            ChatExtensionsRow(
                assistant = assistant,
                conversation = conversation,
                settings = settings,
                onUpdateAssistant = onUpdateAssistant,
                onUpdateConversationInjections = onUpdateConversationInjections,
                onDismissHost = onDismiss,
            )

            // Compress History Button
            CompactPickerListItem(
                icon = HugeIcons.Package01,
                text = stringResource(R.string.chat_page_compress_context),
                onClick = { onRequestCompress() },
            ) {
                if (conversation.messageNodes.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_page_message_count, conversation.messageNodes.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
            }

            // 拼装后提示词预览（只读）：显示这次请求实际会发什么、按来源分段。
            // 与真实请求共用同一条组装与 transformer 链，故不会漂移。
            CompactPickerListItem(
                icon = HugeIcons.Search01,
                text = stringResource(R.string.prompt_inspect_title),
                onClick = {
                    navController.navigate(Screen.PromptInspect(conversation.id.toString()))
                    onDismiss()
                },
            )

            // Workspace CWD（未绑定/未就绪时自身不渲染）
            ChatWorkspaceCwdRow(
                assistant = assistant,
                conversation = conversation,
                workspaces = workspaces,
                onUpdateConversation = onUpdateConversation,
            )

            if (assistant.allowConversationSystemPrompt && onEditSystemPrompt != null) {
                CompactPickerListItem(
                    icon = HugeIcons.Setting07,
                    text = stringResource(R.string.chat_page_conversation_system_prompt),
                    onClick = {
                        onDismiss()
                        onEditSystemPrompt()
                    },
                )
            }

            if (onEditGoal != null) {
                CompactPickerListItem(
                    icon = HugeIcons.CheckList,
                    text = stringResource(R.string.chat_page_conversation_goal),
                    onClick = {
                        onDismiss()
                        onEditGoal()
                    },
                )
            }
}


@Composable
private fun ImagePickButton(onClick: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.Image02, null)
    }, text = {
        Text(stringResource(R.string.photo))
    }) {
        onClick()
    }
}

@Composable
private fun SketchButton(onClick: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.PaintBoard, null)
    }, text = {
        Text(stringResource(R.string.sketch))
    }) {
        onClick()
    }
}

@Composable
fun TakePicButton(onLaunchCamera: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.Camera01, null)
    }, text = {
        Text(stringResource(R.string.take_picture))
    }) {
        onLaunchCamera()
    }
}

@Composable
fun VideoPickButton(onClick: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.Video01, null)
    }, text = {
        Text(stringResource(R.string.video))
    }) {
        onClick()
    }
}

@Composable
fun AudioPickButton(onClick: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.MusicNote03, null)
    }, text = {
        Text(stringResource(R.string.audio))
    }) {
        onClick()
    }
}

@Composable
fun FilePickButton(onClick: () -> Unit = {}) {
    BigIconTextButton(icon = {
        Icon(HugeIcons.Files02, null)
    }, text = {
        Text(stringResource(R.string.upload_file))
    }) {
        onClick()
    }
}

/**
 * 「+」面板的功能行：替代默认 ListItem（其固定最小高度偏大，行数多时面板被撑长）。
 * 行高收到 44dp、图标 20dp，视觉上与 [ListItem] 同款 surfaceContainer + large 圆角。
 */
@Composable
internal fun CompactPickerListItem(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    /** 覆盖默认图标（如 MCP 同步中显示进度圈） */
    leadingContent: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .padding(start = 12.dp, end = 8.dp)
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                supportingText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing()
        }
    }
}

@Composable
private fun BigIconTextButton(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    text: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .clip(appSkinRoundedShape(8f))
            .clickable(
                interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick
            )
            .semantics {
                role = Role.Button
            }
            .wrapContentWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer, shape = appSkinRoundedShape(8f)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 14.dp)
            ) {
                icon()
            }
        }
        ProvideTextStyle(MaterialTheme.typography.bodySmall) {
            text()
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BigIconTextButtonPreview() {
    Row(
        modifier = Modifier.padding(16.dp)
    ) {
        BigIconTextButton(icon = {
            Icon(HugeIcons.Image02, null)
        }, text = {
            Text(stringResource(R.string.photo))
        }) {}
    }
}
