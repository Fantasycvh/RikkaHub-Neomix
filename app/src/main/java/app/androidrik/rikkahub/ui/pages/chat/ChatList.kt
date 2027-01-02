package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.ui.appSkinButtonShape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.CursorPointer01
import me.rerere.hugeicons.stroke.Cancel01
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.FilledIconButton
import app.androidrik.rikkahub.ui.components.ui.AppFloatingToolbar as HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import app.androidrik.rikkahub.ui.components.ui.HeightClamp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import app.androidrik.rikkahub.ui.components.haze.hazeSourceCompat
import app.androidrik.rikkahub.ui.components.haze.liquidGlassChromeEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.regex.computeRegexDepths
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.service.ChatError
import app.androidrik.rikkahub.ui.components.cards.HtmlCardHost
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.components.message.ChatMessageCollapsedPreviewSlice
import app.androidrik.rikkahub.ui.components.message.ChatMessageCopySheet
import app.androidrik.rikkahub.ui.components.message.ChatMessageMarkdownSlice
import app.androidrik.rikkahub.ui.components.message.ChatMessageSlice
import app.androidrik.rikkahub.ui.pages.chat.isDenseContinuation
import app.androidrik.rikkahub.ui.components.message.MessageTextDocumentId
import app.androidrik.rikkahub.ui.components.message.rememberStreamingText
import app.androidrik.rikkahub.ui.components.message.ChatBranchController
import app.androidrik.rikkahub.ui.components.message.LocalChatBranchController
import app.androidrik.rikkahub.ui.components.message.MAX_RENDER_TEXT_LENGTH
import app.androidrik.rikkahub.ui.components.richtext.MessageSelectionGroup
import app.androidrik.rikkahub.ui.components.richtext.SharedSelectableContent
import app.androidrik.rikkahub.ui.components.message.CompactionCheckpointRow
import app.androidrik.rikkahub.ui.components.message.CompactionUndoConfirmDialog
import app.androidrik.rikkahub.ui.components.message.CompressionSummarySheet
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.components.ui.ErrorCardsDisplay
import app.androidrik.rikkahub.ui.components.ui.ListSelectableItem
import app.androidrik.rikkahub.ui.components.ui.LocalConversationImageUrls
import app.androidrik.rikkahub.ui.components.ui.RabbitLoadingIndicator
import app.androidrik.rikkahub.ui.modifier.shimmer
import app.androidrik.rikkahub.ui.components.ui.ScrollJumperBar
import app.androidrik.rikkahub.ui.components.ui.Tooltip
import app.androidrik.rikkahub.ui.hooks.ImeLazyListAutoScroller
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.ChatFontProvider
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.collectConversationImageUrls
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import app.androidrik.rikkahub.utils.openUrl
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

private const val TAG = "ChatList"
private const val LoadingIndicatorKey = "LoadingIndicator"
private const val ScrollBottomKey = "ScrollBottomKey"

// Scaffold 的上下补白会随 IME 和输入框高度变化。只在列表测量、卡片视口观察时读取，
// 不在组合阶段求和；横向仍只用聊天布局的边距，避免重复叠加系统边距。
internal class ChatListContentPadding(
    private val inner: PaddingValues,
    private val margin: Dp,
) : PaddingValues by PaddingValues(margin) {
    override fun calculateTopPadding() = margin + inner.calculateTopPadding()
    override fun calculateBottomPadding() = margin + (32.dp + inner.calculateBottomPadding())
}

private data class BottomFollowSnapshot(
    val items: List<LazyListItemInfo>,
    val scrolling: Boolean,
    val dragging: Boolean,
    val imeScrolling: Boolean,
    val pending: Boolean,
    val position: Pair<Int, Int>,
    val shouldFollow: Boolean,
)

/**
 * #1906-B：引用块跳转——目标消息在**当前渲染列表**中的下标（已含压缩检查点行的偏移）。
 *
 * 两处容易算错的地方，抽出来单测：
 * - 列表可能是压缩折叠后的 `windowNodes()`（只有边界之后的尾巴），所以按 **messageId** 查找，
 *   不能用「完整节点列表下标」（两者下标空间不一致）；
 * - 折叠与展开两种状态下，检查点行都恒为列表第一项 ⇒ 下标要 +1。
 *
 * @return 目标所在节点下标；**不在当前可见列表**（在折叠的历史里、在别的分支、或已被删除）
 *   返回 -1，由调用方决定「先展开再说」还是放弃。
 */
internal fun List<MessageNode>.quoteJumpTargetIndex(messageId: Uuid, hasCheckpointRow: Boolean): Int {
    val index = indexOfFirst { node -> node.messages.any { it.id == messageId } }
    if (index < 0) return -1
    return index + if (hasCheckpointRow) 1 else 0
}

internal fun selectionGroupMessageId(group: Any?): Uuid? = when (group) {
    is StaticTextGroup -> group.messageId
    is MessageSelectionGroup -> group.messageId
    else -> null
}

internal fun canQuoteSelectionGroup(
    group: Any?,
    selecting: Boolean,
    loading: Boolean,
    streamingMessageId: Uuid?,
    messageById: Map<Uuid, UIMessage>,
): Boolean {
    if (selecting) return false
    val messageId = selectionGroupMessageId(group) ?: return false
    if (loading && messageId == streamingMessageId) return false
    return messageId in messageById
}

@Composable
fun ChatList(
    innerPadding: PaddingValues,
    conversation: Conversation,
    state: LazyListState,
    loading: Boolean,
    replyMessageId: Uuid? = null,
    generationKey: Any? = null,
    /** 本轮续写已有回复（审批续跑/继续生成）：ANCHOR_START 不再把既有回复拉回视口顶。 */
    replyContinuation: Boolean = false,
    processingStatus: String? = null,
    previewMode: Boolean,
    settings: Settings,
    hazeState: HazeState,
    glassHazeState: HazeState,
    enableListHazeSource: Boolean = settings.displaySetting.enableBlurEffect || settings.displaySetting.enableTopBarBlur,
    errors: List<ChatError> = emptyList(),
    onDismissError: (Uuid) -> Unit = {},
    onClearAllErrors: () -> Unit = {},
    onRegenerate: (UIMessage) -> Unit = {},
    /** 手动「继续生成」：把被截断的末条消息接着写下去（本批：裸断流/撞上限时可用） */
    onContinue: (UIMessage) -> Unit = {},
    onEdit: (UIMessage) -> Unit = {},
    /** 多文本段消息按段编辑；null = 动作面板只给整体编辑入口 */
    onEditSegment: ((UIMessage, Int) -> Unit)? = null,
    onQuoteMessage: (UIMessage) -> Unit = {},
    onQuoteSelection: ((UIMessage, String) -> Unit)? = null,
    onForkMessage: (UIMessage) -> Unit = {},
    /** 树内分叉（§7.3）：在该消息处开新时间线（本会话内兄弟节点） */
    onForkBranch: (UIMessage) -> Unit = {},
    onDelete: (UIMessage) -> Unit = {},
    onUpdateMessage: (MessageNode) -> Unit = {},
    /** 分支切换（时间线）：切到某兄弟子树（服务端落到该子树最近更新叶子）；树形分支 P1 */
    onSwitchBranch: (Uuid) -> Unit = {},
    onClickSuggestion: (String) -> Unit = {},
    onLongClickSuggestion: ((String) -> Unit)? = null,
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    /** 预览搜索跳转：参数为目标节点（外层借此退出预览模式；滚动由列表内部解析） */
    onJumpToMessage: (MessageNode) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToolSkip: ((toolCallId: String) -> Unit)? = null,
    onApproveAll: (() -> Unit)? = null,
    onEditReasoning: ((messageId: Uuid, reasoning: UIMessagePart.Reasoning, text: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onOpenIdentitySwitcher: () -> Unit = {},
    onQuickMessageClick: (String) -> Unit = {},
    onEditConversationSystemPrompt: (() -> Unit)? = null,
    onEditConversationGoal: (() -> Unit)? = null,
    /** 稀疏加载：「加载更早」点击（把窗口外的更早消息正文补进内存） */
    onLoadEarlierNodes: () -> Unit = {},
    /** 稀疏加载：跳转目标不在窗口内时按节点 id 补齐正文 */
    onHydrateNode: (Uuid) -> Unit = {},
    /** 压缩摘要编辑保存（「摘要可见可编辑」）；null = 折叠行不显示编辑入口 */
    onUpdateCompressionSummary: ((summaryId: Long, content: String, onResult: (Boolean) -> Unit) -> Unit)? = null,
    /** 撤回（删除）压缩检查点（「删线即还原」，NMoi D324–D327）；null = 不显示撤回入口 */
    onDeleteCompressionSummary: ((summaryId: Long, onResult: (Boolean) -> Unit) -> Unit)? = null,
    scrollController: ChatListScrollController? = null,
) {
    // 「点击消息里的图片 ⇒ 全屏后在**本会话**的图片间左右切换」：
    // 候选集合在这里算一份（当前分支的顶层 Image part），经 CompositionLocal 下发给
    // 消息里的图片渲染点。放在 ChatList 而不是 ChatPage：两种模式（普通/预览）都从这里过，
    // 且不需要把列表逐层透传到深层的消息组件里。
    val context = LocalContext.current
    val conversationImageUrls = remember(conversation.currentMessages) {
        collectConversationImageUrls(conversation.currentMessages)
            .map { context.normalizeLocalFileUrl(it) }
    }
    CompositionLocalProvider(LocalConversationImageUrls provides conversationImageUrls) {
        val defaultScrollController = rememberSaveable(conversation.id, saver = ChatListScrollController.Saver) { ChatListScrollController() }
        // 预览搜索跳转：目标以**节点**表达（不是完整列表下标——压缩折叠态的下标空间不同），
        // 交给 ChatListNormal 的 quoteJump 机制解析（含「目标在折叠历史里先展开」）
        var pendingPreviewJump by remember(conversation.id) { mutableStateOf<Uuid?>(null) }
        AnimatedContent(
            targetState = previewMode,
            label = "ChatListMode",
            transitionSpec = {
                (fadeIn() + scaleIn(initialScale = 0.8f) togetherWith fadeOut() + scaleOut(targetScale = 0.8f))
            }
        ) { target ->
            if (target) {
                ChatListPreview(
                    innerPadding = innerPadding,
                    conversation = conversation,
                    settings = settings,
                    hazeState = hazeState,
                    onJumpToMessage = { node ->
                        pendingPreviewJump = node.id
                        onJumpToMessage(node)
                    },
                    animatedVisibilityScope = this@AnimatedContent,
                )
            } else {
                // 分支（时间线）切换上下文：全量节点集 + 切换回调，经 CompositionLocal 下发，
                // ChatMessageBranchSelector 消费（避免给 ChatMessage 全链路加参数）
                CompositionLocalProvider(
                    LocalChatBranchController provides ChatBranchController(
                        nodes = conversation.messageNodes,
                        onSwitchBranch = onSwitchBranch,
                    )
                ) {
                    ChatListNormal(
                    pendingPreviewJump = pendingPreviewJump,
                    onPreviewJumpConsumed = { pendingPreviewJump = null },
                    innerPadding = innerPadding,
                    conversation = conversation,
                    state = state,
                    loading = loading,
                    replyMessageId = replyMessageId,
                    generationKey = generationKey,
                    replyContinuation = replyContinuation,
                    processingStatus = processingStatus,
                    settings = settings,
                    hazeState = hazeState,
                    glassHazeState = glassHazeState,
                    enableListHazeSource = enableListHazeSource,
                    errors = errors,
                    onDismissError = onDismissError,
                    onClearAllErrors = onClearAllErrors,
                    onRegenerate = onRegenerate,
                    onContinue = onContinue,
                    onEdit = onEdit,
                    onEditSegment = onEditSegment,
                    onQuoteMessage = onQuoteMessage,
                    onQuoteSelection = onQuoteSelection,
                    onForkMessage = onForkMessage,
                    onForkBranch = onForkBranch,
                    onDelete = onDelete,
                    onUpdateMessage = onUpdateMessage,
                    onClickSuggestion = onClickSuggestion,
                    onLongClickSuggestion = onLongClickSuggestion,
                    onTranslate = onTranslate,
                    onClearTranslation = onClearTranslation,
                    animatedVisibilityScope = this@AnimatedContent,
                    onToolApproval = onToolApproval,
                    onToolAnswer = onToolAnswer,
                    onToolSkip = onToolSkip,
                    onApproveAll = onApproveAll,
                    onEditReasoning = onEditReasoning,
                    onToggleFavorite = onToggleFavorite,
                    onOpenIdentitySwitcher = onOpenIdentitySwitcher,
                    onQuickMessageClick = onQuickMessageClick,
                    onEditConversationSystemPrompt = onEditConversationSystemPrompt,
                    onEditConversationGoal = onEditConversationGoal,
                    onLoadEarlierNodes = onLoadEarlierNodes,
                    onHydrateNode = onHydrateNode,
                    onUpdateCompressionSummary = onUpdateCompressionSummary,
                    onDeleteCompressionSummary = onDeleteCompressionSummary,
                    scrollController = scrollController ?: defaultScrollController,
                )
                }
            }
        }
    }
}

@Composable
private fun ChatListNormal(
    /** 预览搜索跳转的待办目标（节点 id）；由外层（ChatList）写入、消费后回调清空 */
    pendingPreviewJump: Uuid? = null,
    onPreviewJumpConsumed: () -> Unit = {},
    innerPadding: PaddingValues,
    conversation: Conversation,
    state: LazyListState,
    loading: Boolean,
    replyMessageId: Uuid? = null,
    generationKey: Any? = null,
    replyContinuation: Boolean = false,
    processingStatus: String? = null,
    settings: Settings,
    hazeState: HazeState,
    glassHazeState: HazeState,
    enableListHazeSource: Boolean = settings.displaySetting.enableBlurEffect || settings.displaySetting.enableTopBarBlur,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
    onRegenerate: (UIMessage) -> Unit,
    onContinue: (UIMessage) -> Unit,
    onEdit: (UIMessage) -> Unit,
    onEditSegment: ((UIMessage, Int) -> Unit)? = null,
    onQuoteMessage: (UIMessage) -> Unit,
    onQuoteSelection: ((UIMessage, String) -> Unit)? = null,
    onForkMessage: (UIMessage) -> Unit,
    onForkBranch: (UIMessage) -> Unit = {},
    onDelete: (UIMessage) -> Unit,
    onUpdateMessage: (MessageNode) -> Unit,
    onClickSuggestion: (String) -> Unit,
    onLongClickSuggestion: ((String) -> Unit)? = null,
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)?,
    onClearTranslation: (UIMessage) -> Unit,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onToolSkip: ((toolCallId: String) -> Unit)? = null,
    onApproveAll: (() -> Unit)? = null,
    onEditReasoning: ((messageId: Uuid, reasoning: UIMessagePart.Reasoning, text: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onOpenIdentitySwitcher: () -> Unit = {},
    onQuickMessageClick: (String) -> Unit = {},
    onEditConversationSystemPrompt: (() -> Unit)? = null,
    onEditConversationGoal: (() -> Unit)? = null,
    /** 稀疏加载：「加载更早」点击 */
    onLoadEarlierNodes: () -> Unit = {},
    /** 稀疏加载：跳转目标不在窗口内时按节点 id 补齐正文 */
    onHydrateNode: (Uuid) -> Unit = {},
    /** 压缩摘要编辑保存；null = 折叠行不显示编辑入口 */
    onUpdateCompressionSummary: ((summaryId: Long, content: String, onResult: (Boolean) -> Unit) -> Unit)? = null,
    /** 撤回（删除）压缩分界线；null = 不显示撤回入口 */
    onDeleteCompressionSummary: ((summaryId: Long, onResult: (Boolean) -> Unit) -> Unit)? = null,
    scrollController: ChatListScrollController? = null,
) {
    val scope = rememberCoroutineScope()
    val loadingState by rememberUpdatedState(loading)
    var isRecentScroll by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val activity = LocalActivity.current as? app.androidrik.rikkahub.RouteActivity
    var userScrollPending by remember(conversation.id, state) { mutableStateOf(false) }

    // 监听器随 DisposableEffect 只注册一次；设置与内边距会随组合更新，
    // 用 rememberUpdatedState 让闭包读到最新值，而不是首次组合的旧值。
    val currentDisplaySetting by rememberUpdatedState(settings.displaySetting)
    val currentInnerPadding by rememberUpdatedState(innerPadding)

    DisposableEffect(activity, conversation.id, state, scrollController, density) {
        val listener: (Boolean) -> Boolean = { isVolumeUp ->
            val displaySetting = currentDisplaySetting
            if (displaySetting.enableVolumeKeyScroll) {
                val bottomPaddingPx = with(density) {
                    (32.dp + currentInnerPadding.calculateBottomPadding()).toPx()
                }
                val scrollAmount = (state.layoutInfo.viewportSize.height - bottomPaddingPx) *
                    displaySetting.volumeKeyScrollRatio
                scope.launch {
                    // A single scrollBy may start and finish between snapshot emissions.
                    scrollController?.abandonApprovalFollow()
                    userScrollPending = true
                    state.scrollBy(if (isVolumeUp) -scrollAmount else scrollAmount)
                }
                true
            } else false
        }
        activity?.volumeKeyListeners?.add(listener)
        onDispose {
            activity?.volumeKeyListeners?.remove(listener)
        }
    }

    fun List<LazyListItemInfo>.isAtBottom(): Boolean {
        val lastItem = lastOrNull() ?: return false
        if (lastItem.index != state.layoutInfo.totalItemsCount - 1) return false
        val inputBarHeight = with(density) { currentInnerPadding.calculateBottomPadding().toPx() }
        val lastPos = lastItem.offset + lastItem.size
        val inputPos = (state.layoutInfo.viewportEndOffset - inputBarHeight.roundToInt())
        // println("lastPos = $lastPos, inputPos = $inputPos  | ${lastPos <= inputPos - 8}")
        return lastPos <= inputPos - 8
    }

    // 聊天选择
    val selectedItems = remember { mutableStateListOf<Uuid>() }
    var selecting by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }

    // 对话大小警告对话框
    val sizeInfo = rememberConversationSizeInfo(conversation)
    var showSizeWarningDialog by rememberSaveable(conversation.id) { mutableStateOf(true) }
    if (sizeInfo.showWarning && showSizeWarningDialog) {
        ConversationSizeWarningDialog(
            sizeInfo = sizeInfo,
            onDismiss = { showSizeWarningDialog = false }
        )
    }

    val assistant = remember(settings.assistants, conversation.assistantId) {
        settings.getAssistantById(conversation.assistantId)
    }
    val modelById = remember(settings.providers) {
        settings.providers
            .flatMap { it.models }
            .associateBy { it.id }
    }
    // 压缩检查点（design §4.1 界面侧三边界对齐）：
    // 收起 = 检查点之后的窗口（= AI 实际看到的内容）；展开 = 完整轨迹。
    // 展开态直接复用同一渲染块 -> 历史消息的编辑/重新生成/删除/分支/收藏等操作全部可用。
    // P1：渲染 = **激活路径**（树形分支后 messageNodes 是全量节点集，含 off-path 兄弟子树）
    val activeCheckpoint = conversation.displayCompression()
    var showCompressedHistory by remember(conversation.id) { mutableStateOf(false) }
    // #2294 R3：折叠行「现 N 条（总 M 条）」——现 = 边界后未压缩的普通消息（AI 当前看到的原文），
    // 总 = 累计已压缩 + 现。稀疏会话按已载入部分计（与「加载更早」口径一致，展开后如实补齐）。
    val liveMessageCount = remember(conversation, activeCheckpoint) {
        val live = conversation.compressionWindow()
            ?.let { conversation.pathNodes().drop(it.boundaryIndex + 1) }
            ?: conversation.pathNodes()
        live.count { !it.currentMessage.isContextCheckpoint }
    }
    // 压缩摘要查看/编辑 sheet（native 检查点；入口在折叠行上的编辑图标）
    var showSummarySheet by remember(conversation.id) { mutableStateOf(false) }
    // 撤回压缩分界线确认弹窗（从折叠行直接点删线时弹出；sheet 内部自带同款确认弹窗）
    var showUndoCheckpointDialog by remember(conversation.id) { mutableStateOf(false) }
    // 物理清理检测：若边界前的路径节点数小于检查点记录的累计压缩条数，或首节点本身就是检查点，说明没有完整早先原文可还原
    val checkpointPrefixPruned = remember(activeCheckpoint, conversation.nodeSummaries, conversation.messageNodes) {
        val boundaryId = activeCheckpoint?.boundaryNodeId ?: return@remember false
        val pathIds = conversation.summaryPathNodeIds()
        val boundaryIdx = pathIds.indexOfFirst { it.toString() == boundaryId }
        (boundaryIdx >= 0 && (boundaryIdx + 1) < activeCheckpoint.messageCount) ||
            (boundaryIdx == 0 && conversation.pathNodes().firstOrNull()?.currentMessage?.isContextCheckpoint == true)
    }
    val visibleNodes = remember(conversation, activeCheckpoint, showCompressedHistory) {
        if (activeCheckpoint != null && !showCompressedHistory) {
            conversation.windowNodes()
        } else {
            conversation.pathNodes()
        }
    }
    val nodeDepths = remember(visibleNodes) {
        computeRegexDepths(visibleNodes.map { it.currentMessage })
    }
    val lastMessageIndex = visibleNodes.lastIndex
    // 活动感知加载态（方向 I §9.1）：当前阶段一行（思考中/工具执行中/输出中），
    // processingStatus（OCR/压缩/重试显式状态）优先；见 ChatActivityStage.kt 的事件映射
    val activityStage = rememberChatActivityStage(visibleNodes.lastOrNull(), processingStatus)
    val appearance = rememberChatAppearance(settings.displaySetting)
    val truncatedNotice = stringResource(R.string.chat_message_truncated_notice, MAX_RENDER_TEXT_LENGTH)
    val tail = visibleNodes.lastOrNull()?.currentMessage
    val messageById = remember(visibleNodes) {
        visibleNodes.associate { it.currentMessage.id to it.currentMessage }
    }
    val streamingMessageId = tail?.id?.takeIf { loading }
    val streamingText = key(conversation.id) {
        val reply = tail?.takeIf { it.role == MessageRole.ASSISTANT }
        // StreamChunk.Finish stamps finishedAt. Manual stops and partial failures flush immediately.
        val finishing = reply?.finishedAt != null && !reply.finishIncomplete &&
            UIMessageAnnotation.PartialFailure !in reply.annotations
        val part = reply?.parts?.lastOrNull() as? UIMessagePart.Text
        rememberStreamingText(
            source = part?.text.orEmpty(),
            identity = if (reply != null && part != null) MessageTextDocumentId(reply.id, reply.parts.lastIndex) else null,
            enabled = (loading || finishing) && settings.displaySetting.enableGenerationSizeAnimation &&
                assistant?.streamOutput != false,
            finishing = finishing,
        )
    }
    val cardConfig = remember(settings.displaySetting, assistant) {
        resolveCardRenderConfig(settings.displaySetting, assistant)
    }
    val staticDocuments = rememberStaticDocuments(conversation.id, visibleNodes, assistant, appearance,
        settings.displaySetting.enableLongMessageLazyRendering, loading || streamingText != null,
        settings.displaySetting.wholeTurnFolding, truncatedNotice,
        nodeDepths = nodeDepths, userNickname = settings.displaySetting.userNickname, promptPresets = settings.promptPresets,
        assistants = settings.assistants, streamingText = streamingText,
        displaySetting = settings.displaySetting,
        cardConfig = cardConfig)
    // Keep the independent row for the first response, special messages and anchor layouts.
    // A standard reply already has a footer; its loading state replaces the actions in place.
    val inlineLoading = loading && settings.displaySetting.chatListScrollMode == ChatListScrollMode.BOTTOM &&
        appearance.layout.rendererId == "builtin.standard" && tail?.role == MessageRole.ASSISTANT &&
        hasMessageFooter(tail)
    val separateLoading = loading && !inlineLoading
    val tailKeys = remember(separateLoading) {
        if (separateLoading) listOf(LoadingIndicatorKey, ScrollBottomKey) else listOf(ScrollBottomKey)
    }
    val alreadySplit = remember(conversation.id) { mutableSetOf<Uuid>() }
    val lastNode by rememberUpdatedState(visibleNodes.lastOrNull()?.id)
    // A whole-message row has no source coordinate for its interior pixel offset. Defer its
    // first split while the reader is inside it; promote at its start/bottom instead of jumping.
    val readingWholeTail by remember(state) { derivedStateOf {
        lastNode?.takeIf { state.firstVisibleItemScrollOffset > 0 && state.canScrollForward &&
            state.layoutInfo.visibleItemsInfo.firstOrNull()?.key == it.toString() }
    } }
    val deferredNodes = remember(readingWholeTail) {
        val candidate = readingWholeTail
        if (candidate != null && candidate !in alreadySplit) setOf(candidate) else emptySet()
    }
    val hasLoadEarlier = conversation.isSparse && conversation.omittedNodeCount > 0
    val previousIndex = remember(conversation.id) { arrayOfNulls<ChatRenderIndex>(1) }
    val renderIndex = remember(
        visibleNodes, staticDocuments.ready, staticDocuments.pending, staticDocuments.retainHostNodes,
        appearance.layout, appearance.userBubble, appearance.assistantBubble,
        activeCheckpoint != null, tailKeys, deferredNodes, hasLoadEarlier,
    ) {
        android.os.Trace.beginSection("Chat.buildRenderIndex")
        try {
            buildChatRenderIndex(
                nodes = visibleNodes,
                documents = staticDocuments,
                appearance = appearance,
                hasCheckpoint = activeCheckpoint != null,
                tailKeys = tailKeys,
                deferredNodes = deferredNodes,
                hasLoadEarlier = hasLoadEarlier,
                previous = previousIndex[0],
            )
        } finally {
            android.os.Trace.endSection()
        }
    }
    SideEffect { renderIndex.rows.filter { it.slice is ChatMessageSlice.Markdown }
        .forEach { alreadySplit += it.nodeId } }
    val renderIndexUpdated by rememberUpdatedState(renderIndex)
    val initialAnchor = remember(conversation.id) { scrollController?.readAnchor }
    var stickToBottom by remember(conversation.id) { mutableStateOf(initialAnchor == null || scrollController?.readAtBottom == true) }
    var hasGenerated by remember(conversation.id, settings.displaySetting.chatListScrollMode) { mutableStateOf(false) }
    val dragging by state.interactionSource.collectIsDraggedAsState()
    var imeScrollInProgress by remember(state) { mutableStateOf(false) }
    var pendingQuoteJump by remember(conversation.id) { mutableStateOf<Uuid?>(null) }
    var initialAnchorConsumed by remember(conversation.id) { mutableStateOf(initialAnchor == null) }
    val canRecordAnchor by rememberUpdatedState(initialAnchorConsumed && staticDocuments.pending.isEmpty())
    LaunchedEffect(state, scrollController) {
        snapshotFlow {
            if (!canRecordAnchor) null else {
                val first = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == state.firstVisibleItemIndex }
                renderIndexUpdated.anchor(first?.key, state.firstVisibleItemScrollOffset)?.let { it to state.layoutInfo.visibleItemsInfo.isAtBottom() }
            }
        }.collect { position -> if (position != null) {
            scrollController?.readAnchor = position.first
            scrollController?.readAtBottom = position.second
        } }
    }
    SideEffect {
        val old = previousIndex[0]
        previousIndex[0] = renderIndex
        val bottomMode = settings.displaySetting.chatListScrollMode == ChatListScrollMode.BOTTOM
        if (bottomMode && loading) hasGenerated = true
        if (old != null && old !== renderIndex && !state.isScrollInProgress && !dragging &&
            !imeScrollInProgress && !userScrollPending && scrollController?.request == null &&
            pendingQuoteJump == null && pendingPreviewJump == null && initialAnchorConsumed
        ) {
            val firstIndex = state.firstVisibleItemIndex
            val key = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstIndex }?.key
            val lostKey = key != null && key !in renderIndex.keyToIndex
            // The whole row and its future header share a key but not a pixel coordinate.
            // Remap before measurement: restoring the old source offset after draw can show
            // the header for one frame, then compete with the bottom follower.
            val changedHost = old.rows.lastOrNull()?.messageId == renderIndex.rows.lastOrNull()?.messageId &&
                old.hasSlicedTail != renderIndex.hasSlicedTail
            if (bottomMode && hasGenerated && stickToBottom && (changedHost || lostKey)) {
                state.requestScrollToItem(renderIndex.lastIndex)
            } else if (lostKey) {
                old.anchor(key, state.firstVisibleItemScrollOffset)?.let(renderIndex::restore)
                    ?.let { (index, offset) -> state.requestScrollToItem(index, offset) }
            }
        }
    }
    val replyStartAnchor = remember(conversation.id, generationKey, settings.displaySetting.chatListScrollMode) {
        ReplyStartAnchorState()
    }
    val replyAnchorEnabled = settings.displaySetting.chatListScrollMode == ChatListScrollMode.ANCHOR_START &&
        loading && !replyContinuation

    // #1906-B：引用块点击 → 跳到被引用的原消息。
    //
    // 不能直接复用 onJumpToMessage(index)：那个 index 是**完整节点列表**下标，而这里渲染的
    // 可能是压缩折叠后的 `windowNodes()`（只有边界之后的尾巴），两者下标空间不一致；折叠时
    // 列表顶部还多一个检查点行。所以按 **messageId** 定位，并处理三种边界：
    //  1. 目标在折叠的历史里（很常见——引用往往指向更早的消息）⇒ 先展开完整轨迹，
    //     由 visibleNodes 变化触发本 effect 重跑，再滚动；
    //  2. 目标在**off-path 分支**里 ⇒ 先切到目标所在子树（跨分支定位，P2 §7.2），再滚动；
    //  3. 完全找不到（消息已被删除）或生成中（切分支被守卫拒绝）时放弃，不报错。
    if (dragging) {
        SideEffect {
            replyStartAnchor.release()
            stickToBottom = false
            scrollController?.cancel()
            pendingQuoteJump = null
            initialAnchorConsumed = true
        }
    }

    ImeLazyListAutoScroller(lazyListState = state, onScrollStateChange = { imeScrollInProgress = it }) { delta ->
        // Logical navigation owns the viewport until its target is ready. During reply
        // anchoring, a closing IME must not undo the request or release layout correction.
        scrollController?.request == null && pendingQuoteJump == null &&
            (!replyAnchorEnabled || replyStartAnchor.allowsImeScroll(delta))
    }

    // 分支切换滚动锚点（树形分支 P2 §7.2）：时间线切换后滚到目标节点——pendingQuoteJump
    // 以节点 id 表达（ChatRenderIndex.target 节点 id/消息 id 双寻址）。切换落库前 renderIndex
    // 仍走旧路径，quoteJump 跨分支逻辑会保留待办并随 renderIndex 重算重试。
    val outerBranchController = LocalChatBranchController.current
    fun requestBranchSwitch(nodeId: Uuid) {
        scrollController?.abandonApprovalFollow()
        if (!loadingState) pendingQuoteJump = nodeId
        outerBranchController?.onSwitchBranch(nodeId)
    }
    val anchoredBranchController = outerBranchController?.let {
        ChatBranchController(nodes = it.nodes, onSwitchBranch = ::requestBranchSwitch)
    }
    LaunchedEffect(initialAnchor, renderIndex, staticDocuments.pending) {
        if (initialAnchorConsumed || staticDocuments.pending.isNotEmpty()) return@LaunchedEffect
        if (initialAnchor != null && scrollController?.request == null && pendingPreviewJump == null && pendingQuoteJump == null) {
            renderIndex.restore(initialAnchor)?.let { (index, offset) -> state.scrollToItem(index, offset) }
        }
        initialAnchorConsumed = true
    }
    // 预览搜索跳转并入同一条 quoteJump 管线（含检查点行偏移与「折叠历史先展开」）
    LaunchedEffect(pendingPreviewJump) {
        val target = pendingPreviewJump ?: return@LaunchedEffect
        scrollController?.abandonApprovalFollow()
        onPreviewJumpConsumed()
        pendingQuoteJump = target
    }
    LaunchedEffect(scrollController?.request, renderIndex, staticDocuments.pending) {
        when (val request = scrollController?.request) {
            is ChatListScrollController.Request.Message -> { replyStartAnchor.release(); stickToBottom = false; pendingQuoteJump = request.id; scrollController.consume(request.serial) }
            is ChatListScrollController.Request.Bottom -> {
                if (staticDocuments.pending.isNotEmpty()) return@LaunchedEffect
                if (request.waitForChange && request.waitForChangeFrom == conversation.currentMessages.lastOrNull()?.id) return@LaunchedEffect
                if (!request.waitForChange) replyStartAnchor.release()
                state.requestScrollToItem(renderIndex.lastIndex)
                stickToBottom = true
                scrollController.consume(request.serial)
            }
            null -> Unit
        }
    }
    LaunchedEffect(pendingQuoteJump, renderIndex, activeCheckpoint, staticDocuments.pending) {
        val targetId = pendingQuoteJump ?: return@LaunchedEffect
        replyStartAnchor.release()
        stickToBottom = false
        val index = renderIndex.target(targetId)
        if (index < 0) {
            // 折叠态找不到 ⇒ 目标很可能在折叠的历史里，先展开完整轨迹再重试
            if (activeCheckpoint != null && !showCompressedHistory) {
                showCompressedHistory = true
                return@LaunchedEffect
            }
            // 跨分支（P2 §7.2）：目标存在于节点集但不在激活路径 ⇒ 先切到目标所在子树
            // （服务端落到该子树最近更新叶子），保留待办，待 renderIndex（新路径）重算重试。
            // 目标已删除、或生成中（切分支被守卫拒绝）时放弃。
            // 稀疏窗口：目标可能只是正文未加载（搜索/引用直达）⇒ 按 id 补齐，保留待办。
            if (conversation.isSparse && conversation.nodeSummaries.any { it.id == targetId }) {
                onHydrateNode(targetId)
                return@LaunchedEffect
            }
            val targetNode = conversation.messageNodes.firstOrNull {
                it.id == targetId || it.messages.any { message -> message.id == targetId }
            }
            if (targetNode != null && !loadingState) {
                outerBranchController?.onSwitchBranch(targetNode.id)
                return@LaunchedEffect
            }
            pendingQuoteJump = null
            return@LaunchedEffect
        }
        state.animateScrollToItem(index)
        pendingQuoteJump = null
    }

    // 内容整体包一层：把「带滚动锚点」的分支切换器下发给消息组件（覆盖 ChatList 的外层提供）
    CompositionLocalProvider(LocalChatBranchController provides anchoredBranchController) {
    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        // 流式滚动三态（#2371）：BOTTOM 跟随贴底 / ANCHOR_START 锚定新回复开头后放手 / NONE 不动
        if (settings.displaySetting.chatListScrollMode != ChatListScrollMode.NONE) {
            // 锚定开头：本轮回复的首条 assistant 消息滚到视口顶部，然后不跟随。
            // 手动拖动视为用户已自选视口，放弃锚定；锚定覆盖发送触发的贴底请求。
            if (settings.displaySetting.chatListScrollMode == ChatListScrollMode.ANCHOR_START) {
                val replyIdLatest by rememberUpdatedState(replyMessageId)
                AnchorReplyStartEffect(conversation.id, generationKey, replyAnchorEnabled, dragging,
                    targetIndex = { replyIdLatest?.let { renderIndexUpdated.replyStart(it) } ?: -1 },
                    released = replyStartAnchor.released,
                ) { index ->
                    scrollController?.cancel()
                    state.requestScrollToItem(index)
                    stickToBottom = false
                }
            }
            // 贴底闩锁（#1662）：生成中内容增长会把视口「顶离」底部——布局增长瞬间
            // isAtBottom() 判 false ⇒ 老逻辑错失贴底请求，此后每帧检查依然 false，
            // 视口永远停在中间。手势（含惯性）或翻页结束后按最终位置恢复/暂停跟随；
            // 内容增长和 IME 补偿不改跟随意图。普通布局变化不能自行重新开启跟随。
            // requestScrollToItem 是瞬时重定位，不会置 isScrollInProgress，无自锁风险。
            if (settings.displaySetting.chatListScrollMode == ChatListScrollMode.BOTTOM) {
                val pacedTail by rememberUpdatedState(streamingText != null)
                // The last prefix can finish before its rows are measured. Only an already paced,
                // sliced reply can hand off to a new follower; never animate unrelated history.
                val eligible = renderIndex.hasSlicedTail && currentDisplaySetting.enableGenerationSizeAnimation &&
                    stickToBottom && !dragging && !imeScrollInProgress && !userScrollPending &&
                    scrollController?.request == null && pendingQuoteJump == null && pendingPreviewJump == null
                val handoff = remember(conversation.id, state, tail?.id, eligible) { mutableStateOf(false) }
                val awaitingStatic = staticDocuments.ready[lastNode]?.input?.streaming == true
                LaunchedEffect(handoff, pacedTail, loading, awaitingStatic) {
                    if (pacedTail || loading) {
                        handoff.value = eligible && pacedTail
                    } else if (handoff.value && !awaitingStatic) {
                        // Wait for the layout that applies the final document, not the previous bottom.
                        withFrameNanos { }
                        snapshotFlow { state.canScrollForward }.first { !it }
                        handoff.value = false
                    }
                }
                val settling by rememberUpdatedState(!loading && !pacedTail && handoff.value)
                val previewPending by rememberUpdatedState(pendingPreviewJump != null)
                // Changing phase cancels the old frame job even if both phases are animated.
                LaunchedEffect(conversation.id, state, scrollController, tail?.id, pacedTail, settling,
                    renderIndexUpdated.hasSlicedTail) {
                    var followJob: Job? = null
                    fun canFollow() = stickToBottom && !state.isScrollInProgress && !dragging &&
                        !imeScrollInProgress && !userScrollPending && scrollController?.request == null &&
                        pendingQuoteJump == null && !previewPending && initialAnchorConsumed
                    var lastUserPosition: Pair<Int, Int>? = null
                    var lastUserWasAtBottom = false
                    fun followsInSteps() = usePacedTailFollow(pacedTail || settling, renderIndexUpdated.hasSlicedTail)
                    snapshotFlow {
                        BottomFollowSnapshot(state.layoutInfo.visibleItemsInfo, state.isScrollInProgress,
                            dragging, imeScrollInProgress, userScrollPending,
                            state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset,
                            state.canScrollForward && (loadingState || hasGenerated) && canFollow())
                    }.collect { (visibleItemsInfo, scrolling, dragged, imeScrolling, pending, position, shouldFollow) ->
                        if (!imeScrolling) {
                            if (scrolling || dragged) {
                                val atBottom = visibleItemsInfo.isAtBottom()
                                if (!pending || position != lastUserPosition || atBottom) {
                                    lastUserPosition = position
                                    lastUserWasAtBottom = atBottom
                                }
                                stickToBottom = false
                                userScrollPending = true
                            } else if (pending) {
                                // Include drag release and fling completion; neither requires
                                // another layout change or a finger still touching the screen.
                                // Growth after reaching the old tail is not a scroll away from it.
                                stickToBottom = visibleItemsInfo.isAtBottom() ||
                                    (lastUserWasAtBottom && position == lastUserPosition)
                                userScrollPending = false
                                lastUserPosition = null
                                lastUserWasAtBottom = false
                            }
                        }
                        // The near-bottom tolerance is for deciding user intent. Once following,
                        // even a single new line or a small final layout shift should be tracked.
                        if (!shouldFollow) {
                            followJob?.cancel()
                            followJob = null
                        } else if (followsInSteps()) {
                            if (followJob?.isActive != true) {
                                followJob = launch {
                                    state.followStreamingBottom(
                                        lastIndex = { renderIndexUpdated.lastIndex },
                                        allowed = {
                                            canFollow() && followsInSteps() &&
                                                currentDisplaySetting.enableGenerationSizeAnimation
                                        },
                                    )
                                }
                            }
                        } else {
                            // The unsliced path keeps the existing direct follow, but must not
                            // leave a paced follower writing the same LazyListState.
                            followJob?.cancel()
                            followJob = null
                            state.requestScrollToItem(renderIndexUpdated.lastIndex)
                        }
                    }
                }
                if (scrollController?.approvalNode != null && loading && replyMessageId != null) {
                    ResumeApprovalFollowEffect(
                        state, scrollController, generationKey, replyMessageId, replyContinuation,
                        renderIndex = { renderIndexUpdated },
                        blocked = { pendingQuoteJump != null || imeScrollInProgress || userScrollPending || dragging },
                    ) { stickToBottom = true }
                }
            }
        }

        // ANCHOR_START 锚定补白（上游 2afc907d2）：短回复不足一屏时末行补白补足一屏，
        // 锚定才能落到真正的视口顶。只在生成窗口生效（enabled 含 loading），结束清零。
        val anchorTailMinHeight = rememberAnchorTailMinHeight(
            listState = state,
            enabled = replyAnchorEnabled && replyMessageId != null,
            dragging = dragging,
            anchorState = replyStartAnchor,
            anchorRowIndex = { replyMessageId?.let { renderIndexUpdated.replyStart(it) } ?: -1 },
            lastRowKey = renderIndexUpdated.rows.lastOrNull()?.key.orEmpty(),
            bottomKey = ScrollBottomKey,
        )

        // 判断最近是否滚动（通过 snapshotFlow 观察，避免 state.isScrollInProgress 触发整页重组）
        LaunchedEffect(state) {
            snapshotFlow { state.isScrollInProgress }.collectLatest { scrolling ->
                if (scrolling) {
                    isRecentScroll = true
                    delay(1500)
                    isRecentScroll = false
                } else {
                    delay(1500)
                    isRecentScroll = false
                }
            }
        }

        ChatFontProvider(displaySetting = settings.displaySetting, backdropState = glassHazeState) {
            // 容器不再被顶栏 padding 挡住：列表与玻璃层都延伸到顶栏底下，
            // 滚动时消息从顶栏下穿过被 blur（顶栏消费 hazeState，见 ChatPage.TopBar）
            //
            // ⚠️ 父子层结构实验（2026-10-31）：效果挂在**包含 LazyColumn 的容器**上——
            // 这正是 2.4.10~2.4.12 闪退时代的拓扑（22552aaa6 包固定 Box 仍闪退 /
            // 76910162a 定位「blur 容器不能含可滚动子节点」后改兄弟层）。haze 2.0.1 +
            // 门控层下重试真机是否可行。仍只消费 glassHazeState（背景）——hazeState 里
            // 注册了 LazyColumn 自己，父层采样会把列表内容模糊进自己的背景（重影）。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (settings.displaySetting.enableGlassTheme) Modifier.liquidGlassChromeEffect(
                            hazeState = glassHazeState,
                            effectType = settings.displaySetting.listGlassEffectType,
                            readabilityMode = settings.displaySetting.liquidGlassReadabilityMode,
                        ) else Modifier
                    ),
            ) {
            SharedSelectableContent(
                documentText = { staticDocuments.originalText(it, messageById) },
                modifier = Modifier.fillMaxSize(),
                obscuredPadding = innerPadding,
                onQuoteSelection = onQuoteSelection?.let { callback ->
                    { group, text ->
                        selectionGroupMessageId(group)?.let(messageById::get)?.let { message ->
                            callback(message, text)
                        }
                    }
                },
                canQuoteGroup = { group ->
                    canQuoteSelectionGroup(
                        group = group,
                        selecting = selecting,
                        loading = loading,
                        streamingMessageId = streamingMessageId,
                        messageById = messageById,
                    )
                },
            ) {
            val listContentPadding = remember(innerPadding, appearance.layout.listPaddingDp) {
                ChatListContentPadding(innerPadding, appearance.layout.listPaddingDp.dp)
            }
            val cardKeyToMessageId = remember(renderIndex.rows) {
                renderIndex.rows.associate { it.key to it.messageId }
            }
            val cardOrderedMessageIds = remember(visibleNodes) {
                visibleNodes.map { it.currentMessage.id }
            }
            val context = LocalContext.current
            var copySheetNodeId by remember(conversation.id) { mutableStateOf<Uuid?>(null) }
            val expandedPreviewRows = remember(conversation.id) { mutableStateMapOf<String, Boolean>() }
            val latestVisibleNodes by rememberUpdatedState(visibleNodes)
            val latestMessageById by rememberUpdatedState(messageById)
            val latestOnEdit by rememberUpdatedState(onEdit)
            val latestOnUpdateMessage by rememberUpdatedState(onUpdateMessage)
            val onSliceCitationClick: (Uuid, String) -> Unit = remember(context) {
                handler@{ msgId, citationId ->
                    val parts = latestMessageById[msgId]?.parts ?: return@handler
                    parts.forEach { part ->
                        if (part is UIMessagePart.Tool && part.toolName == "search_web" && part.isExecuted) {
                            val outputText = part.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                            val items = runCatching { JsonInstant.parseToJsonElement(outputText).jsonObject["items"]?.jsonArray }.getOrNull()
                                ?: return@forEach
                            items.forEach { item ->
                                val id = item.jsonObject["id"]?.jsonPrimitive?.content ?: return@forEach
                                val url = item.jsonObject["url"]?.jsonPrimitive?.content ?: return@forEach
                                if (citationId == id) { context.openUrl(url); return@handler }
                            }
                        }
                    }
                }
            }
            val onSliceEditUser: (Uuid) -> Unit = remember {
                { targetNodeId ->
                    latestVisibleNodes.firstOrNull { it.id == targetNodeId }?.currentMessage?.let { latestOnEdit(it) }
                }
            }
            val onSliceOpenCopySheet: (Uuid) -> Unit = remember { { targetNodeId -> copySheetNodeId = targetNodeId } }
            val onSliceSolidifyTikz: suspend (Uuid, Uuid, String) -> Boolean = remember(context) {
                solidify@{ targetNodeId, targetMessageId, code ->
                    if (loadingState) return@solidify false
                    val snapshot = latestVisibleNodes.firstOrNull { it.id == targetNodeId } ?: return@solidify false
                    val targetIdx = snapshot.messages.indexOfFirst { it.id == targetMessageId }
                    if (targetIdx < 0) return@solidify false
                    val targetMsg = snapshot.messages[targetIdx]
                    var changedCount = 0
                    val computedParts: List<UIMessagePart> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        targetMsg.parts.map { part ->
                            if (part is UIMessagePart.Text) {
                                val (after, count) = app.androidrik.rikkahub.tikz.TikzCardConversion.solidifyText(part.text) { blockCode ->
                                    if (blockCode.trim() == code.trim()) {
                                        app.androidrik.rikkahub.tikz.TikzSvgCache.get(context, blockCode)
                                            ?.takeIf { svg -> app.androidrik.rikkahub.tikz.parseValidTikzSvg(svg) != null }
                                    } else null
                                }
                                if (count > 0) {
                                    changedCount += count
                                    part.copy(text = after)
                                } else part
                            } else part
                        }
                    }
                    if (changedCount == 0) return@solidify false
                    val currentSnapshot = latestVisibleNodes.firstOrNull { it.id == targetNodeId } ?: return@solidify false
                    if (currentSnapshot.messages.getOrNull(targetIdx) != targetMsg) return@solidify false
                    val newMessages = currentSnapshot.messages.toMutableList().apply { set(targetIdx, targetMsg.copy(parts = computedParts)) }
                    latestOnUpdateMessage(currentSnapshot.copy(messages = newMessages))
                    true
                }
            }
            HtmlCardHost(
                conversationId = conversation.id.toString(),
                allowExternalResources = settings.displaySetting.allowHtmlCardExternalResources,
                maxActiveCards = settings.displaySetting.maxActiveHtmlCards,
                listState = state,
                contentPadding = listContentPadding,
                keyToMessageId = cardKeyToMessageId,
                orderedMessageIds = cardOrderedMessageIds,
                useWebCharts = cardConfig.useWebCharts,
            ) {
            LazyColumn(
                state = state,
                // top 进 contentPadding 而非容器 padding：静止时首条消息仍从顶栏下缘起排，
                // 滚动时消息可穿过顶栏被 blur（与 bottom 穿过输入栏同款）
                contentPadding = listContentPadding,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("chat_list")
                    .then(if (enableListHazeSource) Modifier.hazeSourceCompat(state = hazeState) else Modifier),
            ) {
            // 稀疏加载入口（阶段 4）：显式按钮而非滚到顶自动加载——长会话打开就是尾巴，
            // 自动加载会让「打开」逐渐退化回全量。点击后按摘要路径补一页，锚点由 LazyColumn
            // 的稳定 key 维持（新行在上方插入，可见消息不跳）。
            if (conversation.isSparse && conversation.omittedNodeCount > 0) {
                item(key = LOAD_EARLIER_KEY) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(onClick = onLoadEarlierNodes) {
                            Text(stringResource(R.string.chat_list_load_earlier, conversation.omittedNodeCount))
                        }
                    }
                }
            }

            // 压缩检查点折叠行：展开/收起切换 visibleNodes（历史消息仍是完整可操作的行）
            if (activeCheckpoint != null) {
                item(key = "CompactionCheckpoint") {
                    // 编辑入口只给 native 检查点（id≠0 = DB 行存在）：导入检查点的正文
                    // 是树节点消息，走行内展开，且其编辑会动指纹覆盖区域（语义不同，不开放）
                    CompactionCheckpointRow(
                        messageCount = activeCheckpoint.messageCount,
                        currentCount = liveMessageCount,
                        totalCount = activeCheckpoint.messageCount + liveMessageCount,
                        summaryPreview = (app.androidrik.rikkahub.data.ai.compression.groupSummaryBody(activeCheckpoint.content)
                            ?: activeCheckpoint.content).lineSequence().firstOrNull().orEmpty(),
                        expanded = showCompressedHistory,
                        onToggle = { showCompressedHistory = !showCompressedHistory },
                        onEditClick = if (activeCheckpoint.id != 0L && onUpdateCompressionSummary != null) {
                            { showSummarySheet = true }
                        } else {
                            null
                        },
                        onDeleteClick = if (activeCheckpoint.id != 0L && !loading && onDeleteCompressionSummary != null) {
                            { showUndoCheckpointDialog = true }
                        } else {
                            null
                        },
                    )
                }
            }

            items(
                items = renderIndex.rows,
                key = { it.key },
                contentType = { it.contentType },
            ) { row ->
                val index = row.nodeIndex
                val node = visibleNodes[index]
                // 哨兵只兜异常高度（防 Int.MAX 崩溃），正常长内容不再被裁剪
                HeightClamp(normalLimit = 100_000.dp) {
                // 锚定补白只挂最后一行（空白在行下方，见 rememberAnchorTailMinHeight）
                val isLastRow = row.key == renderIndex.rows.lastOrNull()?.key
                Column(
                    modifier = Modifier
                        .padding(top = row.topGapDp.dp)
                        .then(if (isLastRow) Modifier.anchorTailMinHeight(anchorTailMinHeight) else Modifier)
                        .testTag("chat_row:${row.key}")
                ) {
                    ListSelectableItem(
                        key = node.id,
                        onSelectChange = {
                            if (!selectedItems.contains(node.id)) {
                                selectedItems.add(node.id)
                            } else {
                                selectedItems.remove(node.id)
                            }
                        },
                        selectedKeys = selectedItems,
                        enabled = selecting,
                        showCheckbox = row.firstInMessage,
                    ) {
                        val currentMessage = node.currentMessage
                        if (currentMessage.isContextCheckpoint) {
                            var showCheckpointBody by remember(currentMessage.id) { mutableStateOf(false) }
                            Column {
                                CompactionCheckpointRow(
                                    // 根检查点（「压缩后在新会话继续」）前面没有节点，
                                    // 沿用迁移过来的累计条数，避免展开历史时显示 0 条
                                    messageCount = if (node.parentId == null) {
                                        activeCheckpoint?.messageCount ?: 0
                                    } else {
                                        conversation.pathNodes().takeWhile { it.id != node.id }
                                            .count { !it.currentMessage.isContextCheckpoint }
                                    },
                                    summaryPreview = currentMessage.toText().lineSequence().firstOrNull().orEmpty(),
                                    expanded = showCheckpointBody,
                                    onToggle = { showCheckpointBody = !showCheckpointBody },
                                )
                                if (showCheckpointBody) {
                                    Text(
                                        text = currentMessage.toText(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (row.slice is ChatMessageSlice.Markdown) {
                            val previewText = row.slice.preview
                            // Parser unit ids restart in every part. The row key includes node, message, part and epoch.
                            val previewKey = row.key
                            if (previewText != null && expandedPreviewRows[previewKey] != true) {
                                ChatMessageCollapsedPreviewSlice(
                                    unitId = row.slice.unit.id,
                                    first = row.slice.first,
                                    last = row.slice.last,
                                    continuation = row.slice.unit.isDenseContinuation,
                                    group = row.slice.group,
                                    preview = previewText,
                                    nodeId = row.nodeId,
                                    role = currentMessage.role,
                                    onExpand = { expandedPreviewRows[previewKey] = true },
                                    onOpenCopySheet = onSliceOpenCopySheet,
                                    onEditUserMessage = onSliceEditUser,
                                )
                            } else {
                                ChatMessageMarkdownSlice(
                                    slice = row.slice,
                                    nodeId = row.nodeId,
                                    messageId = row.messageId,
                                    role = currentMessage.role,
                                    groupSpeakerId = currentMessage.groupSpeakerId,
                                    groupSpeakerName = currentMessage.groupSpeakerName,
                                    assistant = assistant,
                                    onClickCitation = onSliceCitationClick,
                                    onEditUserMessage = onSliceEditUser,
                                    onCollapsePreview = if (previewText == null) null else {
                                        { expandedPreviewRows.remove(previewKey) }
                                    },
                                    onSolidifyTikz = onSliceSolidifyTikz,
                                )
                            }
                        } else ChatMessage(
                            slice = row.slice,
                            loadingIndicator = if (inlineLoading && isLastRow) {
                                { ReplyLoadingIndicator(activityStage) }
                            } else null,
                            streamingText = streamingText.takeIf { index == lastMessageIndex },
                            node = node,
                            model = node.currentMessage.modelId?.let(modelById::get),
                            assistant = assistant,
                            depth = nodeDepths.getOrNull(index),
                            loading = loading && index == lastMessageIndex,
                            onRegenerate = {
                                onRegenerate(node.currentMessage)
                            },
                            onContinue = {
                                onContinue(node.currentMessage)
                            },
                            onEdit = {
                                onEdit(node.currentMessage)
                            },
                            onEditSegment = onEditSegment,
                            onQuote = {
                                onQuoteMessage(node.currentMessage)
                            },
                            onQuoteSelection = onQuoteSelection,
                            onQuoteClick = { quotedMessageId ->
                                scrollController?.abandonApprovalFollow()
                                pendingQuoteJump = quotedMessageId
                            },
                            onFork = {
                                onForkMessage(node.currentMessage)
                            },
                            onForkBranch = {
                                onForkBranch(node.currentMessage)
                            },
                            onDelete = {
                                onDelete(node.currentMessage)
                            },
                            onShare = {
                                selecting = true  // 使用 CoroutineScope 延迟状态更新
                                selectedItems.clear()
                                selectedItems.addAll(conversation.messageNodes.map { it.id }
                                    .subList(0, conversation.messageNodes.indexOf(node) + 1))
                            },
                            onUpdate = {
                                onUpdateMessage(it)
                            },
                            isFavorite = node.isFavorite,
                            onToggleFavorite = {
                                onToggleFavorite?.invoke(node)
                            },
                            onTranslate = onTranslate,
                            onClearTranslation = onClearTranslation,
                            onToolApproval = onToolApproval,
                            onToolAnswer = onToolAnswer,
                            onToolSkip = onToolSkip,
                            onApproveAll = onApproveAll,
                            onEditReasoning = onEditReasoning,
                            lastMessage = index == lastMessageIndex,
                        )
                    }
                }
                }
                }

            if (separateLoading) {
                item(LoadingIndicatorKey) {
                    val hasPrevious = renderIndex.keyToIndex.getValue(LoadingIndicatorKey) > 0
                    ReplyLoadingIndicator(
                        activityStage,
                        Modifier.padding(top = if (hasPrevious) appearance.layout.listSpacingDp.dp else 0.dp)
                            .padding(vertical = 8.dp),
                    )
                }
            }

            // 为了能正确滚动到这
            item(ScrollBottomKey) {
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = if (renderIndex.keyToIndex.getValue(ScrollBottomKey) > 0) appearance.layout.listSpacingDp.dp else 0.dp)
                        .height(5.dp)
                )
            }
            }
            }
            copySheetNodeId?.let { targetNodeId ->
                val targetIndex = visibleNodes.indexOfFirst { it.id == targetNodeId }
                val targetMessage = visibleNodes.getOrNull(targetIndex)?.currentMessage
                if (targetMessage != null) {
                    val isStreamingTarget = loading && targetIndex == lastMessageIndex
                    ChatMessageCopySheet(
                        message = targetMessage,
                        onQuoteText = if (!isStreamingTarget && onQuoteSelection != null) {
                            { selected -> onQuoteSelection(targetMessage, selected) }
                        } else {
                            null
                        },
                        onDismissRequest = { copySheetNodeId = null },
                    )
                } else {
                    copySheetNodeId = null
                }
            }
            }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!loading && visibleNodes.isEmpty() && activeCheckpoint == null &&
                !hasLoadEarlier && conversation.groupChat == null
            ) {
                ChatEmptyState(
                    assistant = assistant,
                    conversation = conversation,
                    settings = settings,
                    onOpenIdentitySwitcher = onOpenIdentitySwitcher,
                    onQuickMessageClick = onQuickMessageClick,
                    onEditSystemPrompt = onEditConversationSystemPrompt,
                    onEditGoal = onEditConversationGoal,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            // 错误消息卡片。
            // 按当前会话过滤：errors 是 ChatService 的全局流，后台会话（切走后仍在生成的）
            // 报错时不该落在当前浏览的会话底部；conversationId 为 null 的全局错误照常显示
            ErrorCardsDisplay(
                errors = errors.filter { it.conversationId == null || it.conversationId == conversation.id },
                onDismissError = onDismissError,
                onClearAllErrors = onClearAllErrors,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(5f)
            )

            // 完成选择
            AnimatedVisibility(
                visible = selecting,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = -(48).dp),
                enter = slideInVertically(
                    initialOffsetY = { it * 2 },
                ),
                exit = slideOutVertically(
                    targetOffsetY = { it * 2 },
                ),
            ) {
                // 进入多选只是底部多出一条工具栏，读屏用户察觉不到；标成窗格让 TalkBack 在它出现时播报
                val selectionPaneTitle = stringResource(R.string.chat_list_select_messages_to_export)
                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier.semantics { paneTitle = selectionPaneTitle },
                ) {
                    Tooltip(
                        tooltip = {
                            Text(stringResource(R.string.chat_list_clear_selection))
                        }
                    ) {
                        IconButton(
                            onClick = {
                                selecting = false
                                selectedItems.clear()
                            }
                        ) {
                            // Tooltip 文案只在长按/悬停时出现，TalkBack 读的是 contentDescription
                            Icon(HugeIcons.Cancel01, stringResource(R.string.chat_list_clear_selection))
                        }
                    }
                    Tooltip(
                        tooltip = {
                            Text(stringResource(R.string.chat_list_select_all))
                        }
                    ) {
                        IconButton(
                            onClick = {
                                if (selectedItems.isNotEmpty()) {
                                    selectedItems.clear()
                                } else {
                                    selectedItems.addAll(conversation.messageNodes.map { it.id })
                                }
                            }
                        ) {
                            Icon(HugeIcons.CursorPointer01, stringResource(R.string.chat_list_select_all))
                        }
                    }
                    Tooltip(
                        tooltip = {
                            Text(stringResource(R.string.chat_list_confirm_selection))
                        }
                    ) {
                        FilledIconButton(
                            onClick = {
                                selecting = false
                                val messages = conversation.messageNodes.filter { it.id in selectedItems }
                                if (messages.isNotEmpty()) {
                                    showExportSheet = true
                                }
                            }
                        ) {
                            Icon(HugeIcons.Tick01, stringResource(R.string.chat_list_confirm_selection))
                        }
                    }
                }
            }

            // 导出对话框
            ChatExportSheet(
                visible = showExportSheet,
                onDismissRequest = {
                    showExportSheet = false
                    selectedItems.clear()
                },
                conversation = conversation,
                selectedMessages = conversation.messageNodes.filter { it.id in selectedItems }
                    .map { it.currentMessage }
            )

            // 压缩摘要查看/编辑 sheet：正文来自 activeCheckpoint（流式刷新，保存后即时回显）
            if (showSummarySheet && activeCheckpoint != null && activeCheckpoint.id != 0L) {
                CompressionSummarySheet(
                    summary = activeCheckpoint,
                    onDismissRequest = { showSummarySheet = false },
                    onSave = { newContent, onResult ->
                        onUpdateCompressionSummary?.invoke(activeCheckpoint.id, newContent, onResult)
                    },
                    onDelete = if (!loading && onDeleteCompressionSummary != null) {
                        { onResult -> onDeleteCompressionSummary.invoke(activeCheckpoint.id, onResult) }
                    } else {
                        null
                    },
                    prefixPruned = checkpointPrefixPruned,
                )
            }

            if (showUndoCheckpointDialog && activeCheckpoint != null && activeCheckpoint.id != 0L && onDeleteCompressionSummary != null) {
                val toaster = LocalToaster.current
                val undoSuccessMsg = stringResource(R.string.compaction_undo_success)
                val undoFailedMsg = stringResource(R.string.compaction_undo_failed)
                CompactionUndoConfirmDialog(
                    messageCount = activeCheckpoint.messageCount,
                    prefixPruned = checkpointPrefixPruned,
                    onDismissRequest = { showUndoCheckpointDialog = false },
                    onConfirm = {
                        showUndoCheckpointDialog = false
                        onDeleteCompressionSummary(activeCheckpoint.id) { ok ->
                            toaster.show(message = if (ok) undoSuccessMsg else undoFailedMsg)
                        }
                    },
                )
            }

            val captureProgress = LocalScrollCaptureInProgress.current

            // 消息快速跳转（共享组件；拼装预览页复用同一份）
            ScrollJumperBar(
                show = if (isRecentScroll && settings.displaySetting.showMessageJumper && !captureProgress) {
                    !state.isScrollInProgress
                } else {
                    false
                },
                onLeft = settings.displaySetting.messageJumperOnLeft,
                scope = scope,
                state = state,
                onTop = { scrollController?.abandonApprovalFollow(); stickToBottom = false; state.requestScrollToItem(0) },
                onBottom = { scrollController?.abandonApprovalFollow(); stickToBottom = true; state.requestScrollToItem(renderIndex.lastIndex) },
                onPrevious = { scope.launch {
                    scrollController?.abandonApprovalFollow()
                    userScrollPending = true
                    state.animateScrollToItem(renderIndex.previousMessage(state.firstVisibleItemIndex))
                } },
                onNext = { scope.launch {
                    scrollController?.abandonApprovalFollow()
                    userScrollPending = true
                    state.animateScrollToItem(renderIndex.nextMessage(state.firstVisibleItemIndex))
                } },
            )

            // Suggestion
            if (conversation.chatSuggestions.isNotEmpty() && !captureProgress) {
                ChatSuggestionsRow(
                    conversation = conversation,
                    onClickSuggestion = onClickSuggestion,
                    onLongClickSuggestion = onLongClickSuggestion,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
            }
        }
    }
    }

@Composable
private fun ChatSuggestionsRow(
    modifier: Modifier = Modifier,
    conversation: Conversation,
    onClickSuggestion: (String) -> Unit,
    onLongClickSuggestion: ((String) -> Unit)? = null,
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(conversation.chatSuggestions) { suggestion ->
            Box(
                modifier = Modifier
                    .clip(appSkinButtonShape())
                    .combinedClickable(
                        onClick = { onClickSuggestion(suggestion) },
                        onLongClick = onLongClickSuggestion?.let { action -> { action(suggestion) } },
                    )
                    .background(MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp))
                    .padding(vertical = 4.dp, horizontal = 8.dp),
            ) {
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun ReplyLoadingIndicator(activityStage: String?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RabbitLoadingIndicator(modifier = Modifier.size(28.dp))
        AnimatedVisibility(visible = activityStage != null) {
            Text(
                text = activityStage.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.shimmer(isLoading = true),
            )
        }
    }
}
