package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.rikkahub.ui.components.visual.VisualCardActions
import app.androidrik.rikkahub.ui.components.visual.rememberVisualSvgExport
import app.androidrik.rikkahub.ui.components.visual.captureVisualFrame
import app.androidrik.rikkahub.ui.components.visual.rememberVisualReader
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import app.androidrik.rikkahub.ui.components.charts.ChartPaint
import app.androidrik.rikkahub.ui.components.charts.chartEngine
import app.androidrik.rikkahub.ui.components.charts.awaitChartPaint
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DEFAULT_MAX_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.datastore.MAX_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.data.datastore.MIN_ACTIVE_HTML_CARDS
import app.androidrik.rikkahub.ui.components.richtext.HighlightCodeBlock
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupAlignment
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupPlacement
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.webview.rememberWebSkinStyle
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.toComposeColorOrNull
import app.androidrik.rikkahub.utils.toCssHex
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Download01
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.WebDesign01
import kotlin.math.abs
import kotlin.uuid.Uuid

private class CardRuntime(
    val hasListHost: Boolean,
    val maxActiveCards: Int,
) {
    val pool = CardPoolManager()
    val scheduler = CardLoadScheduler()
    var initialChartSlot: CardKey? = null
    var initialChartActivation: Any? = null
    var settledVisibleRowKeys: Set<String> = emptySet()
    var settledKeyToMessageId: Map<String, String> = emptyMap()
    var settledOrderedMessageIds: List<String> = emptyList()
    val viewportBoundsFlow = MutableStateFlow<VerticalBounds?>(null)
    val viewportBounds: VerticalBounds? get() = viewportBoundsFlow.value
    var settledEdge: ScrollEdge = ScrollEdge.NONE
    var stableViewportHeightPx: Float = 0f
    private val retainedCards = mutableMapOf<CardKey, RetainedCard>()

    fun peekRetained(
        slotKey: CardKey,
        webKey: CardWebViewKey,
        activation: Any?,
        reloadEpoch: Int,
        context: Context,
    ): RetainedCard? {
        val retained = retainedCards[slotKey] ?: return null
        return retained.takeIf {
            isRetainedCardReusable(
                storedWebKey = it.webKey,
                storedActivation = it.activation,
                storedReloadEpoch = it.reloadEpoch,
                webKey = webKey,
                activation = activation,
                reloadEpoch = reloadEpoch,
                isDestroyed = it.card.isDestroyed,
            ) && it.card.view.context === context
        }
    }

    fun putRetained(slotKey: CardKey, entry: RetainedCard) {
        retainedCards[slotKey] = entry
    }

    fun isCurrentRetained(slotKey: CardKey, entry: RetainedCard): Boolean =
        retainedCards[slotKey] === entry

    fun removeRetained(slotKey: CardKey, entry: RetainedCard) {
        if (retainedCards[slotKey] === entry) {
            retainedCards.remove(slotKey)
        }
    }

    fun pauseAllLive() {
        retainedCards.values.forEach { it.card.pause() }
    }

    fun resumeAllLive() {
        retainedCards.forEach { (slotKey, entry) ->
            if (!pool.isDetached(slotKey) && pool.activationOf(slotKey) === entry.activation) {
                entry.card.resume()
            }
        }
    }

    fun disposeAll() {
        pool.disposeAll()
        val leftover = retainedCards.values.toList()
        retainedCards.clear()
        leftover.forEach { it.dispose() }
    }
}

private data class ScrollStateSnapshot(
    val scrolling: Boolean,
    val visibleRowKeys: Set<String>,
    val edge: ScrollEdge,
    val imeBottomPx: Int,
)

private data class ScrollReconcileSnapshot(
    val scrolling: Boolean,
    val visibleRowKeys: Set<String>,
    val viewport: VerticalBounds?,
    val edge: ScrollEdge,
    val imeBottomPx: Int,
    val boundsVersion: Int,
    val reconcileVersion: Long,
)

private val LocalCardRuntime = staticCompositionLocalOf<CardRuntime?> { null }

internal fun VerticalBounds.cardViewport(padding: PaddingValues, density: Density): VerticalBounds {
    val insetTop = top + with(density) { padding.calculateTopPadding().toPx() }
    val insetBottom = bottom - with(density) { padding.calculateBottomPadding().toPx() }
    return if (insetBottom > insetTop) VerticalBounds(insetTop, insetBottom) else this
}

/**
 * Provides the bounded active-card pool and 180ms scroll-settle coordinator for chat cards.
 */
@Composable
internal fun HtmlCardHost(
    conversationId: String,
    allowExternalResources: Boolean,
    maxActiveCards: Int = DEFAULT_MAX_ACTIVE_HTML_CARDS,
    listState: LazyListState? = null,
    contentPadding: PaddingValues = PaddingValues(),
    keyToMessageId: Map<String, Uuid> = emptyMap(),
    orderedMessageIds: List<Uuid> = emptyList(),
    useWebCharts: Boolean = false,
    content: @Composable () -> Unit,
) {
    val clampedMax = maxActiveCards.coerceIn(MIN_ACTIVE_HTML_CARDS, MAX_ACTIVE_HTML_CARDS)
    val runtime = remember(conversationId, allowExternalResources, clampedMax, listState != null, useWebCharts) {
        CardRuntime(hasListHost = listState != null, maxActiveCards = clampedMax)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(runtime, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runtime.pauseAllLive()
                Lifecycle.Event.ON_RESUME -> runtime.resumeAllLive()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runtime.disposeAll()
        }
    }

    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val stringKeyToMessageId by rememberUpdatedState(
        remember(keyToMessageId) { keyToMessageId.mapValues { it.value.toString() } }
    )
    val stringOrderedMessageIds by rememberUpdatedState(
        remember(orderedMessageIds) { orderedMessageIds.map { it.toString() } }
    )

    // IME 升降可只改变 Scaffold 补白而不移动外层 Box，须同时观察外框与补白。
    var hostBounds by remember { mutableStateOf<VerticalBounds?>(null) }
    LaunchedEffect(runtime, contentPadding, density) {
        snapshotFlow { hostBounds?.cardViewport(contentPadding, density) }.collect { next ->
            val prev = runtime.viewportBoundsFlow.value
            val unchanged = prev == next || (
                prev != null && next != null &&
                    abs(prev.top - next.top) <= 2f && abs(prev.bottom - next.bottom) <= 2f
                )
            if (!unchanged) runtime.viewportBoundsFlow.value = next
        }
    }

    if (listState != null) {
        LaunchedEffect(runtime) {
            runtime.pool.hasDetachedCardsFlow.collectLatest { hasDetached ->
                if (!hasDetached) return@collectLatest
                snapshotFlow { stringOrderedMessageIds }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect {
                        runtime.pool.scheduleReconcile()
                    }
            }
        }
        LaunchedEffect(runtime, listState, clampedMax) {
            var initial = true
            val scrollFlow = snapshotFlow {
                val edge = when {
                    !listState.canScrollForward -> ScrollEdge.BOTTOM
                    !listState.canScrollBackward -> ScrollEdge.TOP
                    else -> ScrollEdge.NONE
                }
                ScrollStateSnapshot(
                    scrolling = listState.isScrollInProgress,
                    visibleRowKeys = listState.layoutInfo.visibleItemsInfo.map { it.key.toString() }.toSet(),
                    edge = edge,
                    imeBottomPx = ime.getBottom(density),
                )
            }
            combine(
                scrollFlow,
                runtime.viewportBoundsFlow,
                runtime.pool.boundsVersionFlow,
                runtime.pool.reconcileVersionFlow,
            ) { scroll, viewport, boundsVersion, reconcileVersion ->
                ScrollReconcileSnapshot(
                    scrolling = scroll.scrolling,
                    visibleRowKeys = scroll.visibleRowKeys,
                    viewport = viewport,
                    edge = scroll.edge,
                    imeBottomPx = scroll.imeBottomPx,
                    boundsVersion = boundsVersion,
                    reconcileVersion = reconcileVersion,
                )
            }.collectLatest { state ->
                if (state.scrolling || state.imeBottomPx > 0) initial = false
                if (!state.scrolling) {
                    val firstChart = initial && runtime.pool.canStartInitialChart(runtime.initialChartSlot, state.viewport)
                    if (!firstChart) delay(180L)
                    initial = false
                    val imeVisible = state.imeBottomPx > 0
                    val viewport = state.viewport
                    if (!imeVisible && viewport != null && viewport.height > 0f) {
                        runtime.stableViewportHeightPx = viewport.height
                    }
                    val referenceHeight = maxOf(
                        viewport?.height ?: 0f,
                        runtime.stableViewportHeightPx,
                        (viewport?.height ?: 0f) + state.imeBottomPx,
                    )
                    val keepAliveMarginPx = referenceHeight * DEFAULT_KEEP_ALIVE_VIEWPORT_MULTIPLIER
                    runtime.settledVisibleRowKeys = state.visibleRowKeys
                    runtime.settledKeyToMessageId = stringKeyToMessageId
                    runtime.settledOrderedMessageIds = stringOrderedMessageIds
                    runtime.settledEdge = state.edge
                    runtime.pool.updateViewport(
                        visibleRowKeys = state.visibleRowKeys,
                        keyToMessageId = stringKeyToMessageId,
                        orderedMessageIds = stringOrderedMessageIds,
                        limit = clampedMax,
                        viewport = viewport,
                        edge = state.edge,
                        keepAliveMarginPx = keepAliveMarginPx,
                        preserveActiveDuringIme = imeVisible,
                    )
                    if (firstChart) {
                        // A single measured candidate won the empty pool. No other mount to stagger.
                        runtime.initialChartActivation = runtime.initialChartSlot?.let(runtime.pool::activationOf)
                    }
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalCardRuntime provides runtime,
        LocalHtmlCardPool provides runtime.pool,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (!coords.isAttached) return@onGloballyPositioned
                    val rect = coords.boundsInRoot()
                    hostBounds = if (rect.height > 0f) VerticalBounds(rect.top, rect.bottom) else null
                },
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChatCardBlock(
    cardKey: String,
    messageId: Uuid,
    html: String,
    title: String? = null,
    sourceLanguage: String = "html",
    collapsedByDefault: Boolean = false,
    allowExternalResources: Boolean = false,
    enableInteraction: Boolean = false,
    enableCommunityCompat: Boolean = false,
    messageDepth: Int = 0,
    modifier: Modifier = Modifier,
    onChartEvent: ((ChartEvent, Long) -> Unit)? = null,
    preparedKey: CardKey? = null,
) {
    val resolvedTitle = title?.takeIf { it.isNotBlank() } ?: stringResource(
        if (sourceLanguage.equals("svg", ignoreCase = true)) {
            R.string.card_default_title_svg
        } else {
            R.string.card_default_title_html
        },
    )

    if (LocalExportContext.current) {
        // Dynamic cards and impure SVGs are pre-rendered offscreen (CardSnapshotRenderer); prefer the snapshot
        // so CSS variables / <style> / <foreignObject> are preserved accurately.
        val snapshot = CardExportSnapshots.get(CardExportSnapshots.key(html, sourceLanguage))
        if (snapshot != null) {
            Image(
                bitmap = snapshot,
                contentDescription = null,
                modifier = modifier
                    .fillMaxWidth()
                    .clip(appSkinRoundedShape(12f)),
            )
            return
        }
        // Pure SVG cards render synchronously as vector on white paper (design §8.5).
        if (sourceLanguage.equals("svg", ignoreCase = true)) {
            val exportTargetWidthPx = with(LocalDensity.current) { 540.dp.roundToPx() }
            val vector = remember(html, exportTargetWidthPx) {
                renderSvgVectorBitmap(html, targetWidthPx = exportTargetWidthPx)
            }
            if (vector != null) {
                Image(
                    bitmap = vector,
                    contentDescription = null,
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(appSkinRoundedShape(12f)),
                )
                return
            }
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = appSkinRoundedShape(16f),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(HugeIcons.WebDesign01, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(resolvedTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    text = html.take(400),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    val runtime = LocalCardRuntime.current
    val settingsMaxActive = LocalSettings.current.displaySetting.maxActiveHtmlCards
        .coerceIn(MIN_ACTIVE_HTML_CARDS, MAX_ACTIVE_HTML_CARDS)
    val maxActiveCards = runtime?.maxActiveCards ?: settingsMaxActive

    val fullCardKey = preparedKey ?: remember(cardKey, messageId, html) {
        val normalizedPart = if (cardKey.startsWith("$messageId:")) cardKey else "$messageId:$cardKey"
        CardKey.of(normalizedPart, pieceIndex = 0, html = html)
    }
    val slotKey = remember(fullCardKey.messagePart, fullCardKey.pieceIndex) { fullCardKey.slotKey() }

    var expanded by rememberSaveable(slotKey.messagePart, slotKey.pieceIndex) { mutableStateOf(!collapsedByDefault) }
    var source by rememberSaveable(slotKey.messagePart, slotKey.pieceIndex) { mutableStateOf(false) }
    var fullscreen by rememberSaveable(slotKey.messagePart, slotKey.pieceIndex) { mutableStateOf(false) }
    var reloadEpoch by rememberSaveable(slotKey.messagePart, slotKey.pieceIndex) { mutableIntStateOf(0) }
    var reloadRequested by remember(slotKey) { mutableStateOf(false) }
    var liveWebView by remember { mutableStateOf<WebView?>(null) }
    var exporting by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val activity = LocalActivity.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    // 包 4：双向交互桥。host 由聊天页注入；缺省（预览/导出等场景）时静默关闭，
    // 卡片退回纯展示，绝不出现「按钮点了没反应」的半死状态。
    val displaySetting = LocalSettings.current.displaySetting
    val chatHost = LocalCardChatHost.current
    val interactionEnabled = enableInteraction && displaySetting.enableHtmlCards && chatHost != null
    var pendingSendText by remember(slotKey, chatHost, interactionEnabled, allowExternalResources) {
        mutableStateOf<String?>(null)
    }
    val bridgeUi = remember(chatHost, slotKey, interactionEnabled, allowExternalResources) {
        object : CardBridgeUi {
            override fun expandCard() {
                fullscreen = true
            }

            override fun requestSend(text: String) {
                pendingSendText = text
            }
        }
    }
    val interactionSpec = remember(
        chatHost,
        interactionEnabled,
        enableCommunityCompat,
        slotKey.messagePart,
        slotKey.pieceIndex,
        allowExternalResources,
        bridgeUi,
    ) {
        val host = chatHost
        if (!interactionEnabled || host == null) {
            null
        } else {
            CardInteractionSpec(
                host = host,
                cardStateId = "${slotKey.messagePart}:${slotKey.pieceIndex}",
                allowExternalResources = allowExternalResources,
                enableCommunityCompat = enableCommunityCompat,
                ui = bridgeUi,
            )
        }
    }

    LaunchedEffect(runtime, slotKey, expanded, fullscreen) {
        if (!expanded || fullscreen) {
            runtime?.pool?.unregisterCandidate(slotKey)
        }
    }

    val showBody = expanded && !fullscreen
    val bodyMode = when {
        !showBody -> CardBodyMode.HIDDEN
        source -> CardBodyMode.SOURCE
        else -> CardBodyMode.PREVIEW
    }
    val bodyInstance = remember(bodyMode) { Any() }
    val titleTooltipState = rememberTooltipState()
    val vector = sourceLanguage.equals("svg", ignoreCase = true)
    val svgExport = rememberVisualSvgExport()
    val readSnapshot = rememberVisualReader(html, resolvedTitle, html) {
        captureVisualFrame(checkNotNull(liveWebView), vector)
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_card:$cardKey"),
        shape = appSkinRoundedShape(20f),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(
                        onClick = { expanded = !expanded },
                        onLongClick = { scope.launch { titleTooltipState.show() } },
                    )
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = HugeIcons.WebDesign01,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
                        tooltip = { PlainTooltip { Text(resolvedTitle) } },
                        state = titleTooltipState,
                        enableUserInput = false,
                    ) {
                        Text(
                            text = resolvedTitle,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box {
                    IconButton(
                        enabled = !exporting,
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        if (exporting) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = HugeIcons.MoreVertical,
                                contentDescription = stringResource(R.string.more_options),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ExpressivePopup(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        placement = ExpressivePopupPlacement.Below,
                        alignment = ExpressivePopupAlignment.End,
                    ) {
                        if (!source) liveWebView?.let { view ->
                            VisualCardActions(view, vector, readSnapshot, svgExport) { menuExpanded = false }
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.card_action_fullscreen)) },
                            onClick = {
                                menuExpanded = false
                                fullscreen = true
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Lucide.Maximize2,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (source) R.string.card_action_view_preview else R.string.card_action_view_source,
                                    ),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                source = !source
                                expanded = true
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (source) HugeIcons.View else HugeIcons.Code,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.card_action_reload)) },
                            onClick = {
                                menuExpanded = false
                                reloadEpoch++
                                reloadRequested = true
                                source = false
                                expanded = true
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = HugeIcons.Refresh03,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                        if (!source && liveWebView != null) {
                            if (activity != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.card_action_save_png)) },
                                    enabled = !exporting,
                                    onClick = {
                                        menuExpanded = false
                                        val preview = liveWebView ?: return@DropdownMenuItem
                                        exporting = true
                                        scope.launch {
                                            try {
                                                val saved = CardImageExporter.saveToGallery(
                                                    context = context,
                                                    activity = activity,
                                                    webView = preview,
                                                    title = resolvedTitle,
                                                )
                                                if (saved) {
                                                    toaster.show(
                                                        resources.getString(R.string.card_export_success),
                                                        type = ToastType.Success,
                                                    )
                                                } else {
                                                    toaster.show(
                                                        resources.getString(R.string.card_export_failed),
                                                        type = ToastType.Error,
                                                    )
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                toaster.show(
                                                    resources.getString(R.string.card_export_failed),
                                                    type = ToastType.Error,
                                                )
                                            } finally {
                                                exporting = false
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = HugeIcons.Download01,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.card_action_share_png)) },
                                enabled = !exporting,
                                onClick = {
                                    menuExpanded = false
                                    val preview = liveWebView ?: return@DropdownMenuItem
                                    exporting = true
                                    scope.launch {
                                        try {
                                            CardImageExporter.sharePng(context, preview, resolvedTitle)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            toaster.show(
                                                resources.getString(R.string.card_share_failed),
                                                type = ToastType.Error,
                                            )
                                        } finally {
                                            exporting = false
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = HugeIcons.Share04,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = stringResource(
                            if (expanded) R.string.card_action_collapse else R.string.card_action_expand,
                        ),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SafeCardSlotLayout(
                visible = bodyMode != CardBodyMode.HIDDEN,
                slotToken = bodyInstance,
                modifier = Modifier.fillMaxWidth(),
            ) {
                when (bodyMode) {
                    CardBodyMode.HIDDEN -> Unit
                    CardBodyMode.SOURCE -> CardSource(
                        html = html,
                        language = sourceLanguage,
                        modifier = Modifier.padding(8.dp),
                    )
                    CardBodyMode.PREVIEW -> CardPreview(
                        html = html,
                        sourceLanguage = sourceLanguage,
                        cardKey = fullCardKey,
                        allowExternalResources = allowExternalResources,
                        maxActiveCards = maxActiveCards,
                        reloadEpoch = reloadEpoch,
                        reloadRequested = reloadRequested,
                        onReloadHandled = { reloadRequested = false },
                        messageDepth = messageDepth,
                        onWebViewChanged = { liveWebView = it },
                        interaction = interactionSpec,
                        onChartEvent = onChartEvent,
                    )
                }
            }
        }
    }

    if (fullscreen) {
        CardFullscreenDialog(
            html = html,
            title = resolvedTitle,
            sourceLanguage = sourceLanguage,
            cardKey = fullCardKey.copy(messagePart = fullCardKey.messagePart + ":fullscreen"),
            interaction = interactionSpec,
            allowExternalResources = allowExternalResources,
            maxActiveCards = maxActiveCards,
            onDismiss = { fullscreen = false },
            onChartEvent = onChartEvent,
        )
    }

    pendingSendText?.let { text ->
        CardSendConfirmDialog(
            cardTitle = resolvedTitle,
            text = text,
            onDismiss = { pendingSendText = null },
            onFillInput = {
                pendingSendText = null
                chatHost?.fillInput(text, replace = true)
            },
            onConfirmSend = {
                pendingSendText = null
                if (chatHost?.isGenerating() == true) {
                    toaster.show(resources.getString(R.string.card_send_rejected_generating), type = ToastType.Error)
                } else {
                    chatHost?.sendText(text)
                }
            },
        )
    }
}

@Composable
internal fun CardSource(
    html: String,
    language: String = "html",
    modifier: Modifier = Modifier,
) {
    HighlightCodeBlock(
        code = html,
        language = language,
        modifier = modifier.fillMaxWidth(),
        completeCodeBlock = true,
        allowInlinePreview = false,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CardPreview(
    html: String,
    cardKey: CardKey,
    allowExternalResources: Boolean,
    maxActiveCards: Int = DEFAULT_MAX_ACTIVE_HTML_CARDS,
    fullscreen: Boolean = false,
    modifier: Modifier = Modifier,
    reloadEpoch: Int = 0,
    reloadRequested: Boolean = false,
    onReloadHandled: () -> Unit = {},
    messageDepth: Int = 0,
    onWebViewChanged: ((WebView?) -> Unit)? = null,
    sourceLanguage: String = "html",
    interaction: CardInteractionSpec? = null,
    onChartEvent: ((ChartEvent, Long) -> Unit)? = null,
) {
    val chart = onChartEvent != null
    val reportChart by rememberUpdatedState(onChartEvent)
    val runtime = LocalCardRuntime.current ?: remember(allowExternalResources, maxActiveCards) {
        CardRuntime(hasListHost = false, maxActiveCards = maxActiveCards)
    }
    val pool = runtime.pool
    val slotKey = remember(cardKey.messagePart, cardKey.pieceIndex) { cardKey.slotKey() }
    val lifecycle = remember(runtime, slotKey) { CardPreviewLifecycle() }
    val webKey = CardWebViewKey(
        card = slotKey,
        chartDocumentHash = if (chart) cardKey.contentHash else null,
        allowExternalResources = allowExternalResources,
        interactionToken = interaction?.let { if (it.enableCommunityCompat) "on+compat" else "on" }.orEmpty(),
    )
    var crashed by remember(webKey, reloadEpoch) { mutableStateOf(false) }
    var attempt by remember(webKey) { mutableIntStateOf(0) }
    var height by remember(webKey, pool) {
        mutableIntStateOf(pool.height(slotKey) ?: pool.height(cardKey) ?: if (chart) 320 else 132)
    }
    val activation = pool.activationOf(slotKey)
    val reportBounds = if (fullscreen) Modifier else Modifier.onGloballyPositioned { coords ->
        if (!lifecycle.disposed && coords.isAttached) {
            val rect = coords.findRootCoordinates().localBoundingBoxOf(coords, clipBounds = false)
            if (rect.height > 0f) pool.updateBounds(slotKey, rect.top, rect.bottom)
        }
    }

    DisposableEffect(runtime, slotKey) {
        lifecycle.disposed = false
        if (fullscreen) {
            pool.activateManual(slotKey, maxActiveCards, messageDepth)
        } else {
            pool.registerCandidate(slotKey, messageDepth)
            if (chart) runtime.initialChartSlot = slotKey
            if (runtime.hasListHost) {
                pool.scheduleReconcile()
            } else {
                pool.updateViewport(
                    visibleRowKeys = runtime.settledVisibleRowKeys,
                    keyToMessageId = runtime.settledKeyToMessageId,
                    orderedMessageIds = runtime.settledOrderedMessageIds,
                    limit = maxActiveCards,
                    viewport = runtime.viewportBounds,
                    edge = runtime.settledEdge,
                )
            }
        }
        onDispose {
            lifecycle.disposed = true
            if (runtime.initialChartSlot == slotKey) runtime.initialChartSlot = null
            if (fullscreen || !runtime.hasListHost) {
                pool.unregisterCandidate(slotKey)
            } else {
                pool.detachCandidate(slotKey)
            }
            pool.scheduleReconcile()
        }
    }

    LaunchedEffect(runtime, slotKey, messageDepth) {
        if (!fullscreen && !crashed && pool.registerCandidate(slotKey, messageDepth)) {
            if (runtime.hasListHost) {
                pool.scheduleReconcile()
            } else {
                pool.updateViewport(
                    visibleRowKeys = runtime.settledVisibleRowKeys,
                    keyToMessageId = runtime.settledKeyToMessageId,
                    orderedMessageIds = runtime.settledOrderedMessageIds,
                    limit = maxActiveCards,
                    viewport = runtime.viewportBounds,
                    edge = runtime.settledEdge,
                )
            }
        }
    }

    var handledReloadEpoch by remember(runtime, slotKey) { mutableIntStateOf(reloadEpoch) }
    LaunchedEffect(runtime, slotKey, reloadEpoch, reloadRequested) {
        if (reloadRequested || (fullscreen && reloadEpoch != handledReloadEpoch)) {
            pool.activateManual(slotKey, maxActiveCards, messageDepth)
            handledReloadEpoch = reloadEpoch
            onReloadHandled()
        }
    }

    val previewSlotToken = remember(crashed, activation) { Any() }
    val cap = (LocalConfiguration.current.screenHeightDp * if (fullscreen) 0.86f else 0.65f)
        .toInt().coerceIn(48, 800)
    val previewHostModifier = if (fullscreen && modifier != Modifier) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxWidth()
    }

    SafeCardSlotLayout(
        visible = true,
        slotToken = previewSlotToken,
        modifier = previewHostModifier,
        contentModifier = previewHostModifier,
    ) {
        when {
            crashed -> {
                LaunchedEffect(slotKey, crashed) {
                    onWebViewChanged?.invoke(null)
                }
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.Alert02,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.card_renderer_crashed),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(
                                onClick = {
                                    crashed = false
                                    attempt++
                                    pool.activateManual(slotKey, maxActiveCards, messageDepth)
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Refresh03,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.card_action_retry), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    CardSource(html = html, language = sourceLanguage)
                }
            }

            activation == null -> {
                LaunchedEffect(slotKey, activation) {
                    onWebViewChanged?.invoke(null)
                }
                Surface(
                    onClick = {
                        attempt++
                        pool.pinCard(slotKey, maxActiveCards, messageDepth)
                    },
                    modifier = modifier
                        .then(reportBounds)
                        .fillMaxWidth()
                        .then(if (chart) Modifier.height(height.coerceIn(48, cap).dp) else Modifier)
                        .padding(10.dp),
                    shape = appSkinRoundedShape(16f),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CardGroupIcon(
                            icon = HugeIcons.Moon02,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.card_sleeping_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.card_sleeping_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Play,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.card_action_wake),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                val context = LocalContext.current
                val reusable = remember(runtime, slotKey, activation, webKey, reloadEpoch, context) {
                    runtime.peekRetained(slotKey, webKey, activation, reloadEpoch, context)
                }
                val initialChart = chart && runtime.initialChartActivation === activation
                val owner = LocalLifecycleOwner.current
                fun isCurrent() = !lifecycle.disposed && pool.activationOf(slotKey) === activation
                fun failChart(reason: ChartEvent, elapsed: Long) {
                    if (!isCurrent()) return
                    reportChart?.invoke(reason, elapsed)
                    pool.unregisterCandidate(slotKey)
                }
                var permitted by remember(activation, webKey, reloadEpoch, attempt) {
                    mutableStateOf(reusable != null || (initialChart && chartEngine.ready))
                }
                var contentReady by remember(activation, webKey, reloadEpoch, attempt) {
                    mutableStateOf(!chart && reusable?.card?.isReady == true)
                }
                if (!permitted) {
                    LaunchedEffect(owner, activation, webKey, reloadEpoch, attempt) {
                        if (!initialChart) runtime.scheduler.awaitMount()
                        val startup = if (chart) chartEngine.result else null
                        if (startup == null) {
                            permitted = true
                        } else {
                            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                val started = android.os.SystemClock.elapsedRealtime()
                                val success = withTimeoutOrNull(3000L) { startup.await() }
                                if (success == true) {
                                    permitted = true
                                } else {
                                    if (success == null) chartEngine.expire(startup)
                                    failChart(
                                        if (success == null) ChartEvent.TIMEOUT else ChartEvent.HOST,
                                        android.os.SystemClock.elapsedRealtime() - started,
                                    )
                                }
                            }
                        }
                    }
                }
                LaunchedEffect(permitted, activation, webKey, reloadEpoch, attempt) {
                    if (!chart && permitted && !contentReady) {
                        delay(1500)
                        contentReady = true
                    }
                }

                val previewModifier = when {
                    fullscreen && modifier != Modifier -> modifier.fillMaxWidth()
                    fullscreen -> Modifier.fillMaxWidth().height(cap.dp)
                    else -> modifier.fillMaxWidth().height(height.coerceIn(48, cap).dp)
                }

                val theme = currentCardTheme()
                val webSlotToken = remember(permitted, activation, webKey, reloadEpoch, attempt) { Any() }
                val chartPage = if (chart && permitted) remember(webSlotToken) { CompletableDeferred<WebView>() } else null
                if (chartPage != null) {
                    LaunchedEffect(owner, chartPage) {
                        reportChart?.invoke(ChartEvent.MOUNT, 0)
                        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                            if (contentReady || !isCurrent()) return@repeatOnLifecycle
                            val started = android.os.SystemClock.elapsedRealtime()
                            // Wait for the page callback before inspecting the canvas. Both loading
                            // and the compositor acknowledgement share the original three seconds.
                            val result = withTimeoutOrNull(3000L) {
                                chartPage.await().awaitChartPaint()
                            } ?: ChartPaint(ChartEvent.TIMEOUT)
                            val elapsed = android.os.SystemClock.elapsedRealtime() - started
                            if (!isCurrent()) return@repeatOnLifecycle
                            if (result.event == ChartEvent.READY) {
                                if (!fullscreen) {
                                    height = result.heightCss
                                    pool.saveHeight(slotKey, height)
                                }
                                contentReady = true
                                onWebViewChanged?.invoke(chartPage.await())
                                reportChart?.invoke(result.event, elapsed)
                            } else {
                                failChart(result.event, elapsed)
                            }
                        }
                    }
                }

                Box(modifier = previewModifier.then(reportBounds)) {
                    SafeCardSlotLayout(
                        visible = permitted,
                        slotToken = webSlotToken,
                        modifier = Modifier.fillMaxSize(),
                        contentModifier = Modifier.fillMaxSize(),
                    ) {
                        val slot = remember { MountedCard() }
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { viewContext ->
                                FrameLayout(viewContext).apply {
                                    val retained = runtime.peekRetained(
                                        slotKey,
                                        webKey,
                                        activation,
                                        reloadEpoch,
                                        viewContext,
                                    )
                                    val entry = if (retained != null) {
                                        retained.card.resumeForAttach(interaction)
                                        retained
                                    } else {
                                        val card = try {
                                            CardWebView(
                                                context = viewContext,
                                                rawHtml = html,
                                                initialTheme = theme,
                                                allowExternalResources = allowExternalResources,
                                                sourceLanguage = sourceLanguage,
                                                interaction = interaction,
                                            )
                                        } catch (error: RuntimeException) {
                                            if (!chart) throw error
                                            post { failChart(ChartEvent.HOST, 0) }
                                            return@apply
                                        }
                                        val created = RetainedCard(
                                            webKey = webKey,
                                            activation = activation,
                                            reloadEpoch = reloadEpoch,
                                            card = card,
                                            onDispose = { runtime.removeRetained(slotKey, it) },
                                        )
                                        if (!pool.mount(slotKey, activation, created.dispose)) {
                                            created.dispose()
                                            return@apply
                                        }
                                        runtime.putRetained(slotKey, created)
                                        created
                                    }
                                    slot.retained = entry
                                    val card = entry.card
                                    (card.view.parent as? ViewGroup)?.removeView(card.view)
                                    addView(card.view, FrameLayout.LayoutParams(-1, -1))
                                    if (!chart) onWebViewChanged?.invoke(card.view)
                                    if (card.height > 0 && card.height != height) {
                                        height = card.height
                                        pool.saveHeight(slotKey, card.height)
                                    }
                                    fun pageLoaded() {
                                        if (!isCurrent()) return
                                        if (chartPage != null) chartPage.complete(card.view) else contentReady = true
                                    }
                                    if (card.isReady) pageLoaded()
                                    card.onPageLoaded = ::pageLoaded
                                    card.onResize = { reported ->
                                        if (!lifecycle.disposed && (!chart || contentReady)) {
                                            height = reported
                                            pool.saveHeight(slotKey, reported)
                                            if (!chart) contentReady = true
                                        }
                                    }
                                    card.onTouch = {
                                        if (!lifecycle.disposed) pool.touch(slotKey)
                                    }
                                    card.onCrash = {
                                        if (chart && isCurrent()) {
                                            failChart(ChartEvent.HOST, 0)
                                        } else if (pool.activationOf(slotKey) === activation) {
                                            if (!lifecycle.disposed) crashed = true
                                            pool.unregisterCandidate(slotKey)
                                        }
                                    }
                                }
                            },
                            update = {
                                slot.retained?.card?.let { card ->
                                    card.heightCapped = fullscreen || height >= cap
                                    card.loadCard(
                                        rawHtml = html,
                                        theme = theme,
                                        allowExternalResources = allowExternalResources,
                                        sourceLanguage = sourceLanguage,
                                    )
                                }
                            },
                            onRelease = {
                                onWebViewChanged?.invoke(null)
                                chartPage?.cancel()
                                val entry = slot.retained
                                slot.retained = null
                                if (entry != null) {
                                    if (!fullscreen &&
                                        runtime.hasListHost &&
                                        pool.isActive(slotKey) &&
                                        runtime.isCurrentRetained(slotKey, entry)
                                    ) {
                                        entry.detachFromHost(onDetachedCrash = { pool.unregisterCandidate(slotKey) })
                                    } else {
                                        pool.unmount(slotKey, entry.dispose)
                                    }
                                }
                            },
                        )
                    }

                    AnimatedVisibility(
                        visible = !permitted || !contentReady,
                        modifier = Modifier.matchParentSize(),
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                        // The chart already waited for the compositor. Reveal that frame immediately.
                        exit = if (chart) androidx.compose.animation.ExitTransition.None
                            else fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = stringResource(R.string.card_rendering),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class CardBodyMode {
    HIDDEN,
    PREVIEW,
    SOURCE,
}

private class CardPreviewLifecycle {
    var disposed: Boolean = false
}

private class RetainedCard(
    val webKey: CardWebViewKey,
    val activation: Any,
    val reloadEpoch: Int,
    val card: CardWebView,
    private val onDispose: (RetainedCard) -> Unit,
) {
    fun detachFromHost(onDetachedCrash: () -> Unit) {
        card.onResize = null
        card.onTouch = null
        card.onPageLoaded = null
        card.onCrash = onDetachedCrash
        card.pauseForDetach()
    }

    val dispose: () -> Unit = {
        onDispose(this)
        card.dispose()
    }
}

private class MountedCard {
    var retained: RetainedCard? = null
}

@Composable
internal fun rememberCurrentCardTheme(): CardThemeColors {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalDarkMode.current
    val webSkin = rememberWebSkinStyle()
    val accent = LocalAppSkin.current.skin.embedded.web.accentHex.toComposeColorOrNull()
    return remember(scheme, dark, webSkin, accent) {
        val colors = mapOf(
            "--md-background" to scheme.background.toCssHex(),
            "--md-on-background" to scheme.onBackground.toCssHex(),
            "--md-surface" to scheme.surface.toCssHex(),
            "--md-surface-container-lowest" to scheme.surfaceContainerLowest.toCssHex(),
            "--md-surface-container-low" to scheme.surfaceContainerLow.toCssHex(),
            "--md-surface-container" to scheme.surfaceContainer.toCssHex(),
            "--md-surface-container-high" to scheme.surfaceContainerHigh.toCssHex(),
            "--md-surface-container-highest" to scheme.surfaceContainerHighest.toCssHex(),
            "--md-on-surface" to scheme.onSurface.toCssHex(),
            "--md-on-surface-variant" to scheme.onSurfaceVariant.toCssHex(),
            "--md-primary" to scheme.primary.toCssHex(),
            "--md-on-primary" to scheme.onPrimary.toCssHex(),
            "--md-primary-container" to scheme.primaryContainer.toCssHex(),
            "--md-on-primary-container" to scheme.onPrimaryContainer.toCssHex(),
            "--md-secondary" to scheme.secondary.toCssHex(),
            "--md-on-secondary" to scheme.onSecondary.toCssHex(),
            "--md-secondary-container" to scheme.secondaryContainer.toCssHex(),
            "--md-on-secondary-container" to scheme.onSecondaryContainer.toCssHex(),
            "--md-tertiary" to scheme.tertiary.toCssHex(),
            "--md-on-tertiary" to scheme.onTertiary.toCssHex(),
            "--md-tertiary-container" to scheme.tertiaryContainer.toCssHex(),
            "--md-on-tertiary-container" to scheme.onTertiaryContainer.toCssHex(),
            "--md-outline" to scheme.outline.toCssHex(),
            "--md-outline-variant" to scheme.outlineVariant.toCssHex(),
            "--md-error" to scheme.error.toCssHex(),
            "--md-on-error" to scheme.onError.toCssHex(),
            "--md-error-container" to scheme.errorContainer.toCssHex(),
            "--md-on-error-container" to scheme.onErrorContainer.toCssHex(),
        )
        CardThemeColors(
            dark = dark,
            colors = colors,
            rikkaBackground = (if (webSkin.enabled) webSkin.background else scheme.surfaceContainerLow).toCssHex(),
            rikkaForeground = (if (webSkin.enabled) webSkin.foreground else scheme.onSurface).toCssHex(),
            rikkaAccent = (if (webSkin.enabled) (accent ?: webSkin.accent) else scheme.primary).toCssHex(),
            fontFamily = if (webSkin.enabled) webSkin.fontFamily else "system-ui,-apple-system,Roboto,sans-serif",
            fontSizePx = if (webSkin.enabled) webSkin.fontSizePx else 15f,
        )
    }
}

@Composable
private fun currentCardTheme(): CardThemeColors = rememberCurrentCardTheme()
