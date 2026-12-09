package app.androidrik.rikkahub.ui.floating

import app.androidrik.rikkahub.service.floating.FloatingWindowGeometry as Geometry
import app.androidrik.rikkahub.service.floating.WindowGeometry
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalView
import android.graphics.Rect
import androidx.compose.runtime.DisposableEffect
import android.view.ViewTreeObserver
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
import android.app.Application
import android.app.AppOpsManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.CancellationException
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.petterp.floatingx.compose.compose
import com.petterp.floatingx.core.FloatingX
import com.petterp.floatingx.core.FxControl
import com.petterp.floatingx.core.animation.FxAnimations
import com.petterp.floatingx.core.gesture.FxDrag
import com.petterp.floatingx.core.gesture.FxGesture
import com.petterp.floatingx.core.layout.FxAdsorb
import com.petterp.floatingx.core.layout.FxGravity
import com.petterp.floatingx.core.storage.FxSpStorage
import com.petterp.floatingx.system.container.FxWindowContainer
import com.petterp.floatingx.system.permission.FxPermissionStrategy
import com.petterp.floatingx.system.systemHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.SubagentApprovalQueue
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.conversationIntent
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GenerationPhase
import app.androidrik.rikkahub.data.model.generationPhase
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.model.pendingToolCalls
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.phoneuse.PhoneUseExperimentPreview
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplays
import app.androidrik.rikkahub.service.ChatError
import app.androidrik.rikkahub.service.ChatFloatingTracker
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.hooks.rememberUserSettingsState
import kotlin.uuid.Uuid

private const val TAG = "ChatFloatingWindows"
private const val BUBBLE_TAG = "chat_floating_bubble"
private const val PANEL_TAG = "chat_floating_panel"
private const val PANEL_TOP_OFFSET_DP = 8f

/** 显示 tracker 选择的会话。FloatingX 操作均运行在主线程 AppScope 上。 */
class ChatFloatingWindows(
    private val context: Application,
    private val appScope: AppScope,
    private val tracker: ChatFloatingTracker,
    private val phoneUseManager: PhoneUseManager,
    lazyChatService: Lazy<ChatService>,
) {
    private val chatService by lazyChatService
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var bubble: FxControl? = null
    private var panel: FxControl? = null

    /** Phone Use 截图/手势期间悬浮窗让位；render 重建窗口后要重新应用 */
    private var yielding = false
    private val sizePreferences = context.getSharedPreferences("floating_chat_window", Context.MODE_PRIVATE)
    private var preferredGeometry by mutableStateOf<WindowGeometry?>(null)
    private var preMaximize by mutableStateOf<WindowGeometry?>(null)

    /**
     * 系统是否**真的**允许 overlay。FloatingX 的 `FxPermission` 在部分 ROM 上会把
     * 「AppOps 允许但系统仍拒绝」判成 true；随后 `install` / `show` 抛
     * `BadTokenException` 直接崩进程（上游 #2440）。权限以系统 API 为准，
     * AppOps 监听只负责「权限变了」这个信号。
     */
    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    private fun clearWindows() {
        runCatching { bubble?.cancel() }
        runCatching { panel?.cancel() }
        bubble = null
        panel = null
    }

    /** FloatingX 的窗口操作失败时清掉两个窗口并放弃本次渲染，不让异常穿到主线程。 */
    private inline fun <T> withFloatingWindow(action: String, block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "floating window $action failed", e)
            clearWindows()
            null
        }

    private fun saveGeometry() {
        val geometry = preMaximize ?: preferredGeometry ?: return
        val density = context.resources.displayMetrics.density
        sizePreferences.edit().putFloat("x_dp", geometry.x / density)
            .putFloat("y_dp", geometry.y / density)
            .putFloat("width_dp", geometry.width / density)
            .putFloat("height_dp", geometry.height / density).apply()
    }

    private val uiState: StateFlow<FloatingChatUiState?> = tracker.window
        .map { it?.conversationId }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else chatState(id) }
        .stateIn(appScope, SharingStarted.Eagerly, null)

    // Application Context 打开链接必须带 NEW_TASK。
    private val uriHandler = object : UriHandler {
        override fun openUri(uri: String) {
            val intent = Intent(Intent.ACTION_VIEW, uri.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "openUri: no activity for $uri", e)
            }
        }
    }

    init {
        appScope.launch {
            phoneUseManager.acting.collect(::yieldScreen)
        }
        appScope.launch {
            // Phone Use 的审批卡必须让用户看得到：出现待批的 phone_use 时自动展开面板。
            // distinctUntilChanged：用户手动收起后不反复弹。
            uiState.map { state ->
                state?.pendingTools?.any { it.toolName == PHONE_USE_TOOL_NAME } == true
            }.distinctUntilChanged().collect { pending ->
                if (pending) tracker.expand()
            }
        }
        appScope.launch {
            combine(tracker.window, overlayPermission().map { granted ->
                tracker.setOverlayAllowed(granted)
                granted
            }) { window, granted ->
                window?.expanded.takeIf { granted }
            }.distinctUntilChanged().collect { expanded ->
                try {
                    render(expanded)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Permission can be revoked between checking the system permission and adding a window.
                    Log.w(TAG, "Unable to render floating chat", e)
                    clearWindows()
                }
            }
        }
    }

    private fun overlayPermission(): Flow<Boolean> = callbackFlow {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val listener = AppOpsManager.OnOpChangedListener { op, packageName ->
            if (op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && packageName == context.packageName) {
                trySend(hasOverlayPermission())
            }
        }
        appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, context.packageName, listener)
        // 初值与变更都用系统权限，不用 FloatingX 的缓存判断。
        trySend(hasOverlayPermission())
        awaitClose { appOps.stopWatchingMode(listener) }
    }

    private fun chatState(id: Uuid): Flow<FloatingChatUiState> {
        // 时间来自启动生成的落点，不能在观察任务时取，以免漏掉快速失败。
        val error = combine(chatService.errors, chatService.getGenerationStartedAtFlow(id)) { errors, since ->
            since?.let { errors.lastOrNull { it.conversationId == id && it.timestamp >= since } }
        }
        val conversation = combine(chatService.getConversationFlow(id), chatService.getReplyMessageIdFlow(id), ::Pair)
        return combine(
            conversation,
            chatService.getGenerationJobStateFlow(id).map { it != null },
            chatService.getProcessingStatusFlow(id),
            chatService.getMessageQueueFlow(id),
            error,
        ) { (conversation, replyMessageId), generating, processingStatus, queue, error ->
            buildFloatingChatUiState(conversation, replyMessageId, generating, processingStatus, queue, error)
        }.combine(SubagentApprovalQueue.requests) { state, requests ->
            state.copy(subagentApprovals = requests.filter { it.parentConversationId == id.toString() })
        }.flowOn(Dispatchers.Default)
    }

    private fun render(expanded: Boolean?) {
        // 后台不申请权限；没有权限直接销毁两个窗口。
        if (expanded == null || !hasOverlayPermission()) {
            clearWindows()
            return
        }
        val bubbleControl = bubble ?: withFloatingWindow("install bubble") { installBubble() }
            ?.also { bubble = it }
            ?: return
        if (expanded) {
            withFloatingWindow("hide bubble") { bubbleControl.hide() }
            val panelControl = panel ?: withFloatingWindow("install panel") { installPanel() }
                ?.also { panel = it }
                ?: return
            withFloatingWindow("show panel") { panelControl.show() } ?: return
        } else {
            panel?.let { withFloatingWindow("hide panel") { it.hide() } }
            withFloatingWindow("show bubble") { bubbleControl.show() } ?: return
        }
        applyYield()
    }

    /**
     * Phone Use 截图或执行手势时让出屏幕：悬浮窗不能出现在截图里，也不能挡住落在它位置上的点击。
     * 不用 hide()，它带动画，每个动作都收起再弹出会一直闪；这里只让窗口透明并且不接收触摸。
     * 透明度要改窗口参数而不是 View：Android 12 起，触摸穿过不透明的悬浮窗落到别的应用上会被系统丢弃。
     */
    private fun yieldScreen(yieldingNow: Boolean) {
        yielding = yieldingNow
        // 展开的面板盖住屏幕上半部分还占着输入焦点，模型操作时直接收起
        if (yieldingNow) tracker.collapse()
        applyYield()
    }

    private fun applyYield() {
        listOfNotNull(bubble, panel).forEach { control ->
            try {
                val window = generateSequence(control.contentView?.parent) { it.parent }
                    .filterIsInstance<FxWindowContainer>()
                    .firstOrNull() ?: return@forEach
                window.windowParams.alpha = if (yielding) 0f else 1f
                window.setWindowTouchable(!yielding)
                // setWindowTouchable 在标志没变时不会提交，透明度单独提交一次
                if (window.isAttachedToWm) windowManager.updateViewLayout(window, window.windowParams)
            } catch (e: Exception) {
                // 窗口可能刚好被系统移除；让位只是尽力而为，不能因此崩掉前台服务。
                Log.w(TAG, "applyYield failed", e)
            }
        }
    }

    private fun installBubble(): FxControl = FloatingX.install(BUBBLE_TAG) {
        compose {
            WindowContent { state -> ChatFloatingBubble(state = state, onClick = tracker::expand) }
        }
        anchor(FxGravity.CENTER_END, dy = -dp(96f))
        margin(left = dp(8f), right = dp(8f))
        adsorb(FxAdsorb.horizontal())
        persist(FxSpStorage(context))
        animation(FxAnimations.scale())
        systemHost(context) { permission(FxPermissionStrategy.skip()) }
    }

    private fun installPanel(): FxControl = FloatingX.install(PANEL_TAG) {
        compose {
            WindowContent { state ->
                val conversationId = state.conversationId
                val configuration = LocalConfiguration.current
                val density = LocalDensity.current
                val screenHeight = rememberPanelMaxHeight()
                val view = LocalView.current
                var visibleHeight by remember { mutableStateOf(screenHeight) }
                DisposableEffect(view, screenHeight, density) {
                    val listener = ViewTreeObserver.OnGlobalLayoutListener {
                        val rect = Rect()
                        view.getWindowVisibleDisplayFrame(rect)
                        if (rect.height() > 0) {
                            visibleHeight = with(density) { rect.height().toDp() }.coerceAtMost(screenHeight)
                        }
                    }
                    view.viewTreeObserver.addOnGlobalLayoutListener(listener)
                    onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
                }
                val imeHeight = with(density) { WindowInsets.ime.getBottom(this).toDp() }
                val availableHeight = minOf(visibleHeight, screenHeight - imeHeight).coerceAtLeast(1.dp)
                val scale = density.density
                val sw = (configuration.screenWidthDp * scale).toInt().coerceAtLeast(1)
                val sh = with(density) { screenHeight.roundToPx() }.coerceAtLeast(1)
                val minW = Geometry.minWidthPx(scale)
                val minH = Geometry.minHeightPx(scale)
                val base = preferredGeometry ?: Geometry.defaultGeometry(sw, sh, scale).let { default ->
                    WindowGeometry(
                        (sizePreferences.getFloat("x_dp", default.x / scale) * scale).toInt(),
                        (sizePreferences.getFloat("y_dp", default.y / scale) * scale).toInt(),
                        (sizePreferences.getFloat("width_dp", default.width / scale) * scale).toInt(),
                        (sizePreferences.getFloat("height_dp", default.height / scale) * scale).toInt(),
                    )
                }
                val normal = Geometry.clamp(if (preMaximize != null) Geometry.maximized(sw, sh) else base, sw, sh, minW, minH)
                SideEffect { if (preferredGeometry != normal) preferredGeometry = normal }
                val displayed = Geometry.aboveIme(normal, sw, sh,
                    (sh - with(density) { availableHeight.roundToPx() }).coerceAtLeast(0), minW, minH)
                val currentGeometry = androidx.compose.runtime.rememberUpdatedState(displayed)
                val change: (WindowGeometry, app.androidrik.rikkahub.service.floating.ResizeEdge?, Int, Int) -> Unit =
                    { origin, edge, dx, dy ->
                        // IME geometry is temporary: don't turn a keyboard-shrunken window into a saved preference.
                        if (availableHeight >= screenHeight) {
                            preMaximize = null
                            preferredGeometry = if (edge == null) Geometry.dragged(origin, dx, dy, sw, sh)
                            else Geometry.resized(origin, edge, dx, dy, sw, sh, minW, minH)
                        }
                    }
                val finish = {
                    preferredGeometry = Geometry.snapped(preferredGeometry ?: normal, sw, Geometry.edgeSnapPx(scale))
                    saveGeometry()
                }
                SideEffect { panel?.moveTo(displayed.x.toFloat(), displayed.y.toFloat(), false) }
                ChatFloatingPanel(
                    state = state,
                    maxHeight = with(density) { displayed.height.toDp() },
                    panelWidth = with(density) { displayed.width.toDp() },
                    windowModifier = Modifier.windowGeometryGesture(20f * scale, { currentGeometry.value }, true, change, finish),
                    titleModifier = Modifier.windowGeometryGesture(0f, { currentGeometry.value }, false, change, finish),
                    onToggleMaximize = {
                        if (preMaximize != null) {
                            preferredGeometry = preMaximize
                            preMaximize = null
                        } else {
                            preMaximize = normal
                            preferredGeometry = Geometry.maximized(sw, sh)
                        }
                        saveGeometry()
                    },
                    maximized = preMaximize != null,
                    onResetSize = {
                        preMaximize = null
                        preferredGeometry = Geometry.defaultGeometry(sw, sh, scale)
                        saveGeometry()
                    },
                    onCollapse = tracker::collapse,
                    onDismiss = {
                        PhoneUseVirtualDisplays.current.value?.close()
                        tracker.dismiss()
                    },
                    onOpenConversation = { openConversation(conversationId) },
                    onToolApproval = { toolCallId, approved ->
                        // 仅普通会话工具；子代理审批必须走独立队列/回调。
                        chatService.handleToolApproval(conversationId, toolCallId, approved)
                    },
                    onSubagentApproval = { request, approved ->
                        // Revalidate membership: stale panel buttons must never answer another parent's run.
                        if (request.parentConversationId == conversationId.toString()) {
                            SubagentApprovalQueue.resolve(request, approved)
                        }
                    },
                    onStop = { appScope.launch { chatService.stopGeneration(conversationId) } },
                    phoneUsePreview = {
                        PhoneUseExperimentPreview {
                            appScope.launch { chatService.stopGeneration(conversationId) }
                        }
                    },
                    onSend = { text -> chatService.sendMessage(conversationId, listOf(UIMessagePart.Text(text))) },
                    onResumeQueue = { chatService.resumeMessageQueue(conversationId) },
                )
            }
        }
        anchor(FxGravity.TOP_START, dx = dp(8f), dy = dp(PANEL_TOP_OFFSET_DP))
        gesture(FxGesture(click = false, longPress = false, drag = FxDrag.DISABLED))
        animation(FxAnimations.fade())
        systemHost(context) {
            permission(FxPermissionStrategy.skip())
            layoutParams {
                it.flags = it.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                it.width = WindowManager.LayoutParams.WRAP_CONTENT
                it.softInputMode = SOFT_INPUT_ADJUST_RESIZE
            }
            onBackPressed {
                tracker.collapse()
                true
            }
        }
    }

    // 隐藏时生命周期退回 STARTED，暂停流式输出引发的重组。
    @Composable
    private fun WindowContent(content: @Composable (FloatingChatUiState) -> Unit) {
        val state by uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
        val settings by rememberUserSettingsState()
        RikkahubTheme {
            CompositionLocalProvider(LocalUriHandler provides uriHandler, LocalSettings provides settings) {
                state?.let { content(it) }
            }
        }
    }

    @Composable
    private fun rememberPanelMaxHeight(): Dp {
        val configuration = LocalConfiguration.current
        val density = LocalDensity.current
        return remember(configuration, density) {
            with(density) { (safeScreenHeight() - dp(PANEL_TOP_OFFSET_DP)).toDp() }
        }
    }

    private fun safeScreenHeight(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return context.resources.displayMetrics.heightPixels
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val insets = WindowInsetsCompat.toWindowInsetsCompat(metrics.windowInsets)
            .getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        return metrics.bounds.height() - insets.top - insets.bottom
    }

    private fun openConversation(conversationId: Uuid) {
        context.startActivity(
            conversationIntent(context, conversationId.toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun dp(value: Float): Float = value * context.resources.displayMetrics.density
}

/** replyMessageId 指向本轮回复，允许其位于较早的节点或未选中的分支。 */
internal fun buildFloatingChatUiState(
    conversation: Conversation,
    replyMessageId: Uuid?,
    generating: Boolean,
    processingStatus: String?,
    queue: MessageQueueState,
    error: ChatError?,
): FloatingChatUiState {
    val reply = replyMessageId?.let { id ->
        conversation.messageNodes.firstNotNullOfOrNull { node -> node.messages.firstOrNull { it.id == id } }
    }
    val text = reply?.parts?.filterIsInstance<UIMessagePart.Text>()?.lastOrNull()?.text?.trim().orEmpty()
    val reasoning = reply?.parts?.filterIsInstance<UIMessagePart.Reasoning>()?.lastOrNull()?.reasoning?.trim().orEmpty()
    return FloatingChatUiState(
        conversationId = conversation.id,
        title = conversation.title,
        generating = generating,
        processingStatus = processingStatus,
        phase = reply?.generationPhase() ?: GenerationPhase.Waiting,
        hasReply = reply != null,
        // Markdown 不能截断，否则切在代码块中间会破坏后续渲染。
        preview = text.ifEmpty { reasoning },
        previewIsReasoning = text.isEmpty(),
        pendingTools = conversation.pendingToolCalls,
        queuedCount = queue.messages.size,
        queuePaused = queue.paused,
        error = error,
    )
}
