package app.androidrik.rikkahub.ui.components.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton

private const val TAG = "WebView"
internal const val MAX_AUTO_INLINE_WEBVIEWS = 2

/**
 * 限制自动挂载的内联 WebView 并发数量，防止复杂回复包含多张图表/HTML 块时同时启动过多渲染进程导致 OOM。
 */
internal object InlineWebViewSlotRegistry {
    private val activeAutoSlots = LinkedHashSet<Any>()

    @Synchronized
    fun tryAcquireAutoSlot(slotId: Any, maxSlots: Int = MAX_AUTO_INLINE_WEBVIEWS): Boolean {
        if (slotId in activeAutoSlots) return true
        if (activeAutoSlots.size >= maxSlots) return false
        activeAutoSlots += slotId
        return true
    }

    @Synchronized
    fun releaseAutoSlot(slotId: Any) {
        activeAutoSlots.remove(slotId)
    }

    @Synchronized
    internal fun clearForTest() {
        activeAutoSlots.clear()
    }
}

/** 每个组件实例独立占槽；只在组合提交后申请，且只释放自己成功申请的槽位。 */
@Composable
internal fun rememberAutoInlineWebViewSlot(
    enabled: Boolean = true,
    maxSlots: Int = MAX_AUTO_INLINE_WEBVIEWS,
): Boolean {
    val slotId = remember { Any() }
    val clampedMax = maxSlots.coerceIn(1, 4)
    var acquired by remember(enabled, clampedMax) { mutableStateOf(false) }
    DisposableEffect(slotId, enabled, clampedMax) {
        val owned = enabled && InlineWebViewSlotRegistry.tryAcquireAutoSlot(slotId, clampedMax)
        acquired = owned
        onDispose {
            if (owned) InlineWebViewSlotRegistry.releaseAutoSlot(slotId)
        }
    }
    return acquired
}

internal class MyWebChromeClient(private val state: WebViewState) : WebChromeClient() {
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        state.loadingProgress = newProgress / 100f
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title)
        state.pageTitle = title
    }

    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
        state.pushConsoleMessage(consoleMessage)
        if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR || consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
            Log.e(
                TAG,
                "onConsoleMessage:  ${consoleMessage.message()}  ${consoleMessage.lineNumber()}  ${consoleMessage.sourceId()}"
            )
        }
        return super.onConsoleMessage(consoleMessage);
    }
}

/** 渲染进程失效后实例不可继续复用，标记随 View 存活以识别列表复用池中的死实例。 */
private class ManagedWebView(context: Context) : WebView(context) {
    var rendererGone = false
}

private object SafeReleasedWebViewClient : WebViewClient() {
    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean = true
}

internal class MyWebViewClient(
    private val state: WebViewState,
    private val onRendererGone: () -> Unit,
) : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        return WebViewLocalAssets.intercept(view.context.applicationContext, request.url)
            ?: super.shouldInterceptRequest(view, request)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        state.isLoading = true
        state.currentUrl = url // Update current URL
        state.appliedSkinScript = null
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        state.isLoading = false
        state.loadingProgress = 0f // Reset progress when finished
        state.pageTitle = view?.title // Update title
        state.canGoBack = view?.canGoBack() == true
        state.canGoForward = view?.canGoForward() == true
        state.currentUrl = url
        view?.let { state.applySkin(it) }
    }

    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        Log.w(
            TAG,
            "WebView render process gone: didCrash=${detail?.didCrash()} priority=${detail?.rendererPriorityAtExit()}",
        )
        (view as? ManagedWebView)?.rendererGone = true
        if (view != null && state.onRendererGone(view)) {
            onRendererGone()
        }
        return true
    }
}

private fun WebView.resetState(
    interfaces: Map<String, Any>,
    clearClients: Boolean = false,
) {
    stopLoading()
    interfaces.forEach { (name, _) ->
        removeJavascriptInterface(name)
    }
    if (clearClients) {
        webChromeClient = null
        webViewClient = SafeReleasedWebViewClient
    }
}

private fun ManagedWebView.release(interfaces: Map<String, Any>) {
    if (rendererGone) {
        // 渲染进程已失效，不再调 loadUrl/clearHistory，直接剥离并销毁。
        runCatching {
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        return
    }
    resetState(interfaces, clearClients = true)
    loadUrl("about:blank")
    clearHistory()
    removeAllViews()
    destroy()
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WebView(
    state: WebViewState,
    modifier: Modifier = Modifier,
    onCreated: (WebView) -> Unit = {},
    onUpdated: (WebView) -> Unit = {},
) {
    // 渲染进程失效后递增 generation 强制销毁旧实例并重建
    var generation by remember { mutableIntStateOf(0) }
    val timerOwner = remember { Any() }
    // Remember the clients based on the state
    val webChromeClient = remember(state) { MyWebChromeClient(state) }
    val webViewClient = remember(state, timerOwner) {
        MyWebViewClient(
            state = state,
            onRendererGone = {
                WebViewProcessTimerBudget.discard(timerOwner)
                generation++
            },
        )
    }
    val webSkin = rememberWebSkinStyle()
    val skinScript = remember(webSkin) { webSkin.script() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, state.webView, state.renderProcessCrashed) {
        val activeView = state.webView
        val crashed = state.renderProcessCrashed
        if (activeView == null) {
            if (crashed) WebViewProcessTimerBudget.discard(timerOwner)
            onDispose { }
        } else if (crashed) {
            WebViewProcessTimerBudget.discard(timerOwner)
            onDispose { }
        } else {
            val lifecycle = lifecycleOwner.lifecycle
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                runCatching { activeView.onResume() }
                WebViewProcessTimerBudget.activate(timerOwner, activeView)
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        runCatching { activeView.onResume() }
                        WebViewProcessTimerBudget.activate(timerOwner, activeView)
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        runCatching { activeView.onPause() }
                        WebViewProcessTimerBudget.deactivate(timerOwner)
                    }
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                if (state.renderProcessCrashed) {
                    WebViewProcessTimerBudget.discard(timerOwner)
                } else {
                    runCatching { activeView.onPause() }
                    WebViewProcessTimerBudget.deactivate(timerOwner)
                }
            }
        }
    }

    Box(
        modifier = modifier
    ) {
        if (state.renderProcessCrashed) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.webview_render_process_reset),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { state.reload() },
                    ) {
                        Text(stringResource(R.string.webview_reload_button))
                    }
                }
            }
        } else {
            key(generation) {
                AndroidView(
                    factory = { context ->
                        ManagedWebView(context).apply {
                            layoutParams = LayoutParams(
                                LayoutParams.MATCH_PARENT,
                                LayoutParams.MATCH_PARENT
                            )

                            state.webView = this // Assign the WebView instance to the state
                            state.lastLoadedData = null

                            onCreated(this)

                            settings.javaScriptEnabled = true // Enable JavaScript
                            settings.domStorageEnabled = true
                            settings.allowContentAccess = true
                            settings.apply(state.settings)

                            // Use the created clients
                            this.webChromeClient = webChromeClient
                            this.webViewClient = webViewClient

                            state.interfaces.forEach { (name, obj) ->
                                addJavascriptInterface(obj, name)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(), // Make WebView fill the width
                    onReset = {
                        if (!it.rendererGone) {
                            it.resetState(state.interfaces)
                        }
                        Log.d(TAG, "AndroidView: Resetting WebView")
                    },
                    onRelease = {
                        if (it.rendererGone) {
                            WebViewProcessTimerBudget.discard(timerOwner)
                        } else {
                            WebViewProcessTimerBudget.deactivate(timerOwner)
                        }
                        if (state.webView === it) {
                            state.webView = null
                        }
                        it.release(state.interfaces)
                        Log.d(TAG, "AndroidView: Releasing WebView")
                    },
                    update = update@{ webView ->
                        if (webView.rendererGone) {
                            WebViewProcessTimerBudget.discard(timerOwner)
                            generation++
                            return@update
                        }
                        state.webView = webView
                        state.skinScript = skinScript
                        webView.webChromeClient = webChromeClient
                        webView.webViewClient = webViewClient
                        state.interfaces.forEach { (name, obj) ->
                            webView.addJavascriptInterface(obj, name)
                        }
                        Log.d(TAG, "AndroidView: Updating WebView")
                        // Update settings that might change
                        webView.settings.javaScriptEnabled = state.javaScriptEnabled

                        when (val content = state.content) {
                            is WebContent.Url -> {
                                val url = content.url
                                // Only load new URL if it's different from the current one or if the state forces reload
                                // Also check if the webView's url is null or blank, which might happen initially
                                val currentWebViewUrl = webView.url
                                if (url.isNotEmpty() && (currentWebViewUrl.isNullOrBlank() || url != currentWebViewUrl || state.forceReload)) {
                                    webView.loadUrl(content.url, content.additionalHttpHeaders)
                                    state.forceReload = false // Reset force reload flag
                                }
                            }

                            is WebContent.Data -> {
                                if (content != state.lastLoadedData || state.forceReload) {
                                    webView.loadDataWithBaseURL(
                                        content.baseUrl,
                                        content.data,
                                        content.mimeType,
                                        content.encoding,
                                        content.historyUrl
                                    )
                                    state.lastLoadedData = content
                                    state.forceReload = false
                                }
                            }

                            WebContent.NavigatorOnly -> {
                                // NO-OP: State changes related to navigation are handled by the methods in WebViewState
                            }
                        }
                        state.applySkin(webView)
                        onUpdated(webView)
                    }
                )
            }

            // Loading Progress Indicator
            if (state.isLoading) {
                LinearProgressIndicator(
                    progress = { state.loadingProgress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// --- State and Content Definition ---
sealed class WebContent {
    data class Url(
        val url: String,
        val additionalHttpHeaders: Map<String, String> = emptyMap(),
        val clearHistory: Boolean = false
    ) : WebContent()

    data class Data(
        val data: String,
        val baseUrl: String? = null,
        val encoding: String = "utf-8",
        val mimeType: String? = null,
        val historyUrl: String? = null,
        val appOwned: Boolean = false,
    ) : WebContent()

    data object NavigatorOnly : WebContent()
}

@Stable // Mark as Stable for better Compose performance
class WebViewState(
    initialContent: WebContent = WebContent.NavigatorOnly,
    val interfaces: Map<String, Any> = emptyMap(),
    val settings: WebSettings.() -> Unit = {}
) {
    // --- Content State ---
    var content: WebContent by mutableStateOf(initialContent)
    internal var forceReload: Boolean by mutableStateOf(false) // Internal state to force URL reload if needed
    internal var lastLoadedData: WebContent.Data? = null
    internal var skinScript: String? = null
    internal var appliedSkinScript: String? = null

    // --- Loading State ---
    var isLoading: Boolean by mutableStateOf(false)
        internal set // Only WebViewClients should modify this
    var loadingProgress: Float by mutableFloatStateOf(0f)
        internal set
    var renderProcessCrashed: Boolean by mutableStateOf(false)
        internal set

    // --- Page Information ---
    var pageTitle: String? by mutableStateOf(null)
        internal set
    var currentUrl: String? by mutableStateOf(null)
        internal set

    // --- Navigation State ---
    var canGoBack: Boolean by mutableStateOf(false)
        internal set
    var canGoForward: Boolean by mutableStateOf(false)
        internal set

    // --- Console Message ---
    var consoleMessages: List<ConsoleMessage> by mutableStateOf(emptyList())
        internal set

    // --- Settings ---
    var javaScriptEnabled: Boolean by mutableStateOf(true) // Example setting

    // --- WebView Instance ---
    // Hold the WebView instance internally to perform actions.
    // Be cautious with this reference, ensure it doesn't leak context.
    internal var webView: WebView? by mutableStateOf(null)

    internal fun onRendererGone(view: WebView): Boolean = onRendererGoneIfMatches(webView === view)

    internal fun onRendererGoneIfMatches(matchesCurrent: Boolean): Boolean {
        if (!matchesCurrent) return false
        webView = null
        lastLoadedData = null
        renderProcessCrashed = true
        isLoading = false
        loadingProgress = 0f
        canGoBack = false
        canGoForward = false
        return true
    }

    // --- Public Actions ---

    fun loadUrl(
        url: String,
        additionalHttpHeaders: Map<String, String> = emptyMap()
    ) {
        // Determine if reload is needed: same URL or explicit force flag set elsewhere
        forceReload =
            (content is WebContent.Url && (content as WebContent.Url).url == url) || forceReload
        content = WebContent.Url(url, additionalHttpHeaders)
        renderProcessCrashed = false
    }

    fun loadData(
        data: String,
        baseUrl: String? = null,
        encoding: String = "utf-8",
        mimeType: String? = null,
        historyUrl: String? = null,
        appOwned: Boolean = false,
    ) {
        content = WebContent.Data(data, baseUrl, encoding, mimeType, historyUrl, appOwned)
        renderProcessCrashed = false
    }

    // --- Navigation Methods ---
    fun goBack() {
        webView?.goBack()
    }

    fun goForward() {
        webView?.goForward()
    }

    fun reload() {
        if (renderProcessCrashed) {
            renderProcessCrashed = false
            forceReload = true
            return
        }
        // Set forceReload flag for URL content type to ensure `update` block reloads
        forceReload = true
        // Trigger recomposition/update by changing the content reference slightly,
        // even if the URL is the same. Assigning the same Url object might not trigger update.
        // Or simply call webView?.reload() directly.
        webView?.reload()
        // If content is Data, reloading might mean re-setting the data.
        if (content is WebContent.Data) {
            // Re-assign to trigger update block if necessary
            content = (content as WebContent.Data).copy()
        }
    }

    fun stopLoading() {
        webView?.stopLoading()
    }

    fun clearHistory() {
        webView?.clearHistory()
    }

    fun pushConsoleMessage(message: ConsoleMessage) {
        consoleMessages = consoleMessages + message
        if (consoleMessages.size > 64) { // Limit to 64 messages
            consoleMessages = consoleMessages.takeLast(64)
        }
    }
}

@Composable
fun rememberWebViewState(
    url: String = "about:blank",
    additionalHttpHeaders: Map<String, String> = emptyMap(),
    interfaces: Map<String, Any> = emptyMap(),
    settings: WebSettings.() -> Unit = {},
) = remember(url, additionalHttpHeaders) { // Use keys for better recomposition control
    WebViewState(
        initialContent = WebContent.Url(url, additionalHttpHeaders),
        interfaces = interfaces,
        settings = settings
    )
}

@Composable
fun rememberWebViewState(
    data: String,
    baseUrl: String? = null,
    encoding: String = "utf-8",
    mimeType: String? = null,
    historyUrl: String? = null,
    interfaces: Map<String, Any> = emptyMap(),
    settings: WebSettings.() -> Unit = {},
    appOwned: Boolean = data.contains(APP_SKIN_HTML_META),
) = remember(data, baseUrl, encoding, mimeType, historyUrl, appOwned) { // Use keys
    WebViewState(
        initialContent = WebContent.Data(data, baseUrl, encoding, mimeType, historyUrl, appOwned),
        interfaces = interfaces,
        settings = settings
    )
}
