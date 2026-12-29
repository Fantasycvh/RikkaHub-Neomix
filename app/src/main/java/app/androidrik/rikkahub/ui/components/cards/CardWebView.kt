package app.androidrik.rikkahub.ui.components.cards

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.androidrik.rikkahub.ui.components.charts.CHART_LANGUAGE
import app.androidrik.rikkahub.ui.components.webview.WebViewProcessTimerBudget
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

internal data class CardWebViewKey(
    val card: CardKey,
    val allowExternalResources: Boolean,
    val conversationId: String? = null,
    /** Distinguishes bridge-enabled documents from plain previews so they are never reused. */
    val interactionToken: String = "",
    /** Invalidate retained chart DOM on edits without changing the pool's stable card slot. */
    val chartDocumentHash: String? = null,
)

internal data class CardScrollZone(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val canScrollUp: Boolean,
    val canScrollDown: Boolean,
    val canScrollLeft: Boolean = false,
    val canScrollRight: Boolean = false,
    val captureTouch: Boolean = false,
)

internal class CardScrollZones(private val zones: List<CardScrollZone> = emptyList()) {
    private fun CardScrollZone.contains(xCss: Float, yCss: Float): Boolean =
        xCss >= left && xCss < right && yCss >= top && yCss < bottom

    fun capturesTouchAt(xCss: Float, yCss: Float): Boolean =
        zones.any { it.captureTouch && it.contains(xCss, yCss) }

    fun canScrollAt(xCss: Float, yCss: Float, fingerDown: Boolean): Boolean = zones.any {
        it.contains(xCss, yCss) && if (fingerDown) it.canScrollUp else it.canScrollDown
    }

    fun canScrollHorizontalAt(xCss: Float, yCss: Float, fingerRight: Boolean): Boolean = zones.any {
        it.contains(xCss, yCss) && if (fingerRight) it.canScrollLeft else it.canScrollRight
    }

    fun hasAnyGestureAt(xCss: Float, yCss: Float): Boolean = zones.any {
        it.contains(xCss, yCss) &&
            (it.captureTouch || it.canScrollUp || it.canScrollDown || it.canScrollLeft || it.canScrollRight)
    }
}

internal fun isCardTouchCaptureHeightAllowed(top: Float, bottom: Float): Boolean =
    bottom - top in 1f..96f

internal enum class CardTouchDecision {
    UNDECIDED,
    CARD,
    PARENT,
}

/**
 * Single-lock drag gesture arbiter between nested card scrolling / sliders and the outer chat list.
 * Locks once at `0.45 * touchSlop` so ownership never flips mid-drag and jumps `LazyColumn`.
 */
internal class CardTouchGestureDecider(touchSlopPx: Float) {
    private val decisionSlopPx = (touchSlopPx * 0.45f).coerceAtLeast(1f)
    private var downRawX = 0f
    private var downRawY = 0f
    var decision: CardTouchDecision = CardTouchDecision.UNDECIDED
        private set

    fun onDown(
        xCss: Float,
        yCss: Float,
        rawX: Float,
        rawY: Float,
        heightCapped: Boolean,
        zones: CardScrollZones,
    ): Boolean {
        downRawX = rawX
        downRawY = rawY
        decision = when {
            zones.capturesTouchAt(xCss, yCss) -> CardTouchDecision.CARD
            heightCapped || zones.hasAnyGestureAt(xCss, yCss) -> CardTouchDecision.UNDECIDED
            else -> CardTouchDecision.PARENT
        }
        return decision != CardTouchDecision.PARENT
    }

    fun onMove(
        xCss: Float,
        yCss: Float,
        rawX: Float,
        rawY: Float,
        heightCapped: Boolean,
        zones: CardScrollZones,
        canScrollHorizontally: (Int) -> Boolean,
        canScrollVertically: (Int) -> Boolean,
    ): Boolean {
        if (decision == CardTouchDecision.CARD) return true
        if (decision == CardTouchDecision.PARENT) return false
        val totalDx = rawX - downRawX
        val totalDy = rawY - downRawY
        if (maxOf(abs(totalDx), abs(totalDy)) < decisionSlopPx) {
            return true
        }
        val cardCanScroll = if (abs(totalDx) > abs(totalDy)) {
            val fingerRight = totalDx > 0f
            zones.canScrollHorizontalAt(xCss, yCss, fingerRight) ||
                canScrollHorizontally(if (fingerRight) -1 else 1)
        } else {
            val fingerDown = totalDy > 0f
            zones.canScrollAt(xCss, yCss, fingerDown) ||
                (heightCapped && canScrollVertically(if (fingerDown) -1 else 1))
        }
        decision = if (cardCanScroll) CardTouchDecision.CARD else CardTouchDecision.PARENT
        return decision == CardTouchDecision.CARD
    }

    fun reset() {
        decision = CardTouchDecision.UNDECIDED
    }
}

internal fun attachCardTouchArbiter(
    webView: WebView,
    isHeightCapped: () -> Boolean,
    currentZones: () -> CardScrollZones,
    onTouchDown: () -> Unit = {},
    onTouchEvent: (MotionEvent) -> Unit = {},
) {
    val touchDecider = CardTouchGestureDecider(
        touchSlopPx = ViewConfiguration.get(webView.context).scaledTouchSlop.toFloat(),
    )
    @SuppressLint("ClickableViewAccessibility")
    webView.setOnTouchListener { _, event ->
        val parent = webView.parent
        val density = webView.resources.displayMetrics.density.coerceAtLeast(1f)
        onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onTouchDown()
                val x = event.x / density
                val y = event.y / density
                parent?.requestDisallowInterceptTouchEvent(
                    touchDecider.onDown(
                        xCss = x,
                        yCss = y,
                        rawX = event.rawX,
                        rawY = event.rawY,
                        heightCapped = isHeightCapped(),
                        zones = currentZones(),
                    ),
                )
            }
            MotionEvent.ACTION_MOVE -> {
                val x = event.x / density
                val y = event.y / density
                parent?.requestDisallowInterceptTouchEvent(
                    touchDecider.onMove(
                        xCss = x,
                        yCss = y,
                        rawX = event.rawX,
                        rawY = event.rawY,
                        heightCapped = isHeightCapped(),
                        zones = currentZones(),
                        canScrollHorizontally = webView::canScrollHorizontally,
                        canScrollVertically = webView::canScrollVertically,
                    ),
                )
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                touchDecider.reset()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        false
    }
}

/**
 * Hardened sandboxed WebView host for inline interactive HTML/SVG cards.
 */
internal class CardWebView(
    context: Context,
    rawHtml: String,
    initialTheme: CardThemeColors,
    private val allowExternalResources: Boolean,
    private val sourceLanguage: String = "html",
    private var interaction: CardInteractionSpec? = null,
) {
    val view: WebView = WebView(context)
    var onResize: ((Int) -> Unit)? = null
    var onCrash: (() -> Unit)? = null
    var onTouch: (() -> Unit)? = null
    var onPageLoaded: (() -> Unit)? = null
    var heightCapped: Boolean = false
    var height: Int = 0
        private set

    @Volatile
    private var destroyed = false

    @Volatile
    private var attached = true

    @Volatile
    private var paused = false

    @Volatile
    private var documentGeneration = 0L

    private val timerOwner = Any()
    private var zones = CardScrollZones()
    private var theme = initialTheme
    private var documentTheme = initialTheme
    private var currentHtml = rawHtml
    private var loadedExternalFlag = allowExternalResources
    private var ready = false

    private val clickAuthorization = CardClickAuthorization(
        touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
    )
    private val actionCooldown = CardActionCooldown()

    /**
     * Bridge coroutines live with the WebView, not with the composable: pooled cards are
     * retained while scrolled off-screen, and tying the scope to `rememberCoroutineScope()`
     * would permanently kill their bridge the first time the row leaves composition.
     */
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bridgeDispatcher = interaction?.let(::newDispatcher)

    private fun newDispatcher(spec: CardInteractionSpec): CardBridgeDispatcher =
        CardBridgeDispatcher(
            conversationId = spec.host.conversationId,
            cardStateId = spec.cardStateId,
            allowExternalResources = spec.allowExternalResources,
            stateStore = spec.host.stateStore,
            host = spec.host,
            ui = spec.ui,
            authorization = clickAuthorization,
            cooldown = actionCooldown,
            isGenerating = { spec.host.isGenerating() },
            isAttached = { !destroyed && attached },
            documentGeneration = { documentGeneration },
            scope = bridgeScope,
            responder = { id, ok, payload -> respondToCard(id, ok, payload) },
        )

    val isDestroyed: Boolean get() = destroyed
    val isReady: Boolean get() = ready

    init {
        configure()
        loadCard(
            rawHtml = rawHtml,
            theme = initialTheme,
            allowExternalResources = allowExternalResources,
            sourceLanguage = sourceLanguage,
            forceReload = true,
        )
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun configure() {
        val appContext = view.context.applicationContext
        view.settings.apply {
            javaScriptEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkLoads = true
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = false
            displayZoomControls = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isAlgorithmicDarkeningAllowed = false
            }
        }
        view.setBackgroundColor(Color.TRANSPARENT)
        view.webChromeClient = WebChromeClient()
        view.addJavascriptInterface(
            RikkaCardInternalBridge(
                currentGeneration = { documentGeneration },
                onLayout = { gen, reportedHeight, parsedZones ->
                    if (destroyed || documentGeneration != gen) return@RikkaCardInternalBridge
                    zones = parsedZones
                    if (reportedHeight > 0 && reportedHeight != height) {
                        height = reportedHeight
                        onResize?.invoke(reportedHeight)
                    }
                },
                onRpc = { id, method, payload -> bridgeDispatcher?.handle(id, method, payload) },
            ),
            "RikkaCardInternal",
        )
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                if (CardLocalAssets.isLocalCardHost(url)) {
                    return CardLocalAssets.intercept(appContext, request) ?: CardLocalAssets.blockedResponse()
                }
                val scheme = request.url.scheme?.lowercase()
                if (scheme == "data" || scheme == "blob") return null
                if (allowExternalResources && !destroyed && !request.isForMainFrame &&
                    request.method.equals("GET", ignoreCase = true)
                ) {
                    return CardExternalResourceProxy.fetch(request)
                }
                return CardLocalAssets.blockedResponse()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (destroyed) return
                ready = true
                // The generated chart already drew with the embedded theme. Its theme listener
                // destroys and rebuilds Chart.js, so only replay changes made during the load.
                if (sourceLanguage != CHART_LANGUAGE || theme != documentTheme) {
                    view.evaluateJavascript(CardDocumentBuilder.buildThemeUpdateScript(theme), null)
                }
                onPageLoaded?.invoke()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                val callback = onCrash
                WebViewProcessTimerBudget.discard(timerOwner)
                destroyed = true
                bridgeDispatcher?.detach()
                bridgeScope.cancel()
                onResize = null
                onTouch = null
                onPageLoaded = null
                onCrash = null
                runCatching {
                    view.clearFocus()
                    view.removeJavascriptInterface("RikkaCardInternal")
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                }
                callback?.invoke()
                return true
            }
        }
        attachCardTouchArbiter(
            webView = view,
            isHeightCapped = { heightCapped },
            currentZones = { zones },
            onTouchDown = { onTouch?.invoke() },
            onTouchEvent = { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> clickAuthorization.onDown(
                        rawX = event.rawX,
                        rawY = event.rawY,
                        pointerCount = event.pointerCount,
                    )

                    MotionEvent.ACTION_MOVE -> clickAuthorization.onMove(
                        rawX = event.rawX,
                        rawY = event.rawY,
                        pointerCount = event.pointerCount,
                    )

                    MotionEvent.ACTION_UP -> clickAuthorization.onUp(
                        rawX = event.rawX,
                        rawY = event.rawY,
                        pointerCount = event.pointerCount,
                    )

                    MotionEvent.ACTION_CANCEL -> clickAuthorization.onCancel()
                }
            },
        )
    }

    private fun respondToCard(id: String, ok: Boolean, payloadJson: String?) {
        if (destroyed) return
        val idJson = Json.encodeToString(id)
        val script = "window.__rikkaCardResolve?.($idJson, $ok, ${payloadJson ?: "null"});"
        // The dispatcher validates the document generation on Main immediately before delivery.
        if (attached) view.evaluateJavascript(script, null)
    }

    fun loadCard(
        rawHtml: String,
        theme: CardThemeColors,
        allowExternalResources: Boolean,
        sourceLanguage: String = this.sourceLanguage,
        forceReload: Boolean = false,
    ) {
        if (destroyed) return
        if (!forceReload && rawHtml == currentHtml && allowExternalResources == loadedExternalFlag) {
            applyTheme(theme)
            return
        }
        documentGeneration++
        zones = CardScrollZones()
        ready = false
        clickAuthorization.onDetached()
        currentHtml = rawHtml
        loadedExternalFlag = allowExternalResources
        this.theme = theme
        documentTheme = theme
        val built = CardDocumentBuilder.buildDocument(
            rawHtml = rawHtml,
            theme = theme,
            allowExternalResources = allowExternalResources,
            sourceLanguage = sourceLanguage,
            enableInteraction = interaction != null,
            enableCommunityCompat = interaction?.enableCommunityCompat == true,
        )
        view.loadDataWithBaseURL(CardDocumentBuilder.ORIGIN, built, "text/html", "UTF-8", null)
        resume()
    }

    fun applyTheme(newTheme: CardThemeColors) {
        if (destroyed || theme == newTheme) return
        theme = newTheme
        if (ready) {
            view.evaluateJavascript(CardDocumentBuilder.buildThemeUpdateScript(newTheme), null)
        }
    }

    fun pause() {
        if (destroyed || paused) return
        paused = true
        runCatching {
            view.clearFocus()
            view.onPause()
        }
        WebViewProcessTimerBudget.deactivate(timerOwner)
    }

    fun resume() {
        if (destroyed) return
        paused = false
        runCatching { view.onResume() }
        WebViewProcessTimerBudget.activate(timerOwner, view)
    }

    fun pauseForDetach() {
        if (destroyed) return
        attached = false
        documentGeneration++
        bridgeDispatcher?.detach()
        bridgeDispatcher = null
        interaction = null
        clickAuthorization.onDetached()
        pause()
        (view.parent as? ViewGroup)?.removeView(view)
    }

    fun resumeForAttach(spec: CardInteractionSpec?) {
        if (destroyed) return
        // The retained DOM outlives the Compose row. Bind dialogs and chat actions to its new owner.
        documentGeneration++
        bridgeDispatcher?.detach()
        interaction = spec
        bridgeDispatcher = spec?.let(::newDispatcher)
        attached = true
        resume()
        view.requestLayout()
        view.invalidate()
    }

    fun dispose() {
        if (destroyed) return
        destroyed = true
        attached = false
        bridgeDispatcher?.detach()
        bridgeScope.cancel()
        WebViewProcessTimerBudget.deactivate(timerOwner)
        runCatching {
            view.clearFocus()
            view.stopLoading()
            view.removeJavascriptInterface("RikkaCardInternal")
            view.webChromeClient = null
            view.webViewClient = SafeDisposedCardWebViewClient
            (view.parent as? ViewGroup)?.removeView(view)
            view.loadUrl("about:blank")
            view.clearHistory()
            view.removeAllViews()
            view.destroy()
        }
        onResize = null
        onTouch = null
        onPageLoaded = null
        onCrash = null
    }
}

private object SafeDisposedCardWebViewClient : WebViewClient() {
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean = true
}

private class RikkaCardInternalBridge(
    private val currentGeneration: () -> Long,
    private val onLayout: (Long, Int, CardScrollZones) -> Unit,
    private val onRpc: (String, String, String?) -> Unit = { _, _, _ -> },
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun rpc(id: String, method: String, payload: String?) {
        val generation = currentGeneration()
        val safeId = id.take(64)
        val safeMethod = method.take(64)
        main.post { if (generation == currentGeneration()) onRpc(safeId, safeMethod, payload) }
    }

    @JavascriptInterface
    fun reportLayout(heightCssPx: Float, zonesJson: String?) {
        val gen = currentGeneration()
        val height = if (heightCssPx.isFinite() && heightCssPx > 0f) {
            ceil(heightCssPx.toDouble()).toInt().coerceAtMost(100_000)
        } else {
            0
        }
        val parsedZones = parseZones(zonesJson)
        main.post {
            onLayout(gen, height, parsedZones)
        }
    }

    private fun parseZones(json: String?): CardScrollZones {
        if (json.isNullOrEmpty() || json.length > 16_384) return CardScrollZones()
        val parsed = runCatching {
            val array = JSONArray(json)
            List(array.length().coerceAtMost(64)) { index ->
                val zone = array.getJSONArray(index)
                val top = zone.getDouble(1).toFloat()
                val bottom = zone.getDouble(3).toFloat()
                CardScrollZone(
                    left = zone.getDouble(0).toFloat(),
                    top = top,
                    right = zone.getDouble(2).toFloat(),
                    bottom = bottom,
                    canScrollUp = zone.getBoolean(4),
                    canScrollDown = zone.getBoolean(5),
                    canScrollLeft = zone.optBoolean(6, false),
                    canScrollRight = zone.optBoolean(7, false),
                    captureTouch = zone.optBoolean(8, false) && isCardTouchCaptureHeightAllowed(top, bottom),
                )
            }
        }.getOrNull() ?: emptyList()
        return CardScrollZones(parsed)
    }
}
