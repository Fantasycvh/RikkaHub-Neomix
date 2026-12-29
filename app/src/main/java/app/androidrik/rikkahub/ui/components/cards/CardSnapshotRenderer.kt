package app.androidrik.rikkahub.ui.components.cards

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import app.androidrik.rikkahub.ui.components.charts.CHART_LANGUAGE
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import app.androidrik.rikkahub.ui.components.charts.awaitChartPaint
import kotlinx.coroutines.CancellationException
import app.androidrik.rikkahub.ui.components.richtext.buildMermaidHtml
import app.androidrik.rikkahub.ui.components.webview.WEB_VIEW_BASE_URL
import app.androidrik.rikkahub.ui.components.webview.WebViewLocalAssets
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

private const val TAG = "CardSnapshotRenderer"

/** Per-card budget for the offscreen render; a slow card degrades to the source placeholder. */
internal const val CARD_SNAPSHOT_TIMEOUT_MS = 6_000L
private const val SNAPSHOT_SETTLE_DELAY_MS = 150L
private const val SNAPSHOT_MIN_HEIGHT_PX = 48
private const val SNAPSHOT_MAX_HEIGHT_PX = 6_000

/**
 * Offscreen pre-render of html-card and mermaid blocks for PNG export (T1, design §8.5).
 *
 * Each view is hosted in an attached [FrameLayout] pushed outside the visible viewport, waits for
 * page load plus a height report, then captures its bitmap. Failures and timeouts are swallowed:
 * the export falls back to the summary placeholder.
 */
internal suspend fun preheatCardSnapshots(
    context: Context,
    activity: Activity,
    requests: List<CardSnapshotRequest>,
    widthPx: Int,
    theme: CardThemeColors = CardExportSnapshots.defaultTheme(),
) {
    if (requests.isEmpty()) return
    val normalizedWidth = widthPx.coerceAtLeast(320)
    requests.distinctBy { it.key }.forEach { request ->
        if (CardExportSnapshots.get(request.key) != null) return@forEach
        val bitmap = if (request.sourceLanguage.equals(CardExportSnapshots.MERMAID_LANGUAGE, ignoreCase = true)) {
            renderMermaidSnapshot(activity, request, normalizedWidth)
        } else {
            renderCardSnapshot(activity, request, normalizedWidth, theme)
        }
        if (bitmap != null) {
            CardExportSnapshots.put(request.key, bitmap.asImageBitmap())
        }
    }
}

internal suspend fun renderCardSnapshot(
    activity: Activity,
    request: CardSnapshotRequest,
    widthPx: Int,
    theme: CardThemeColors,
): Bitmap? = withContext(Dispatchers.Main.immediate) {
    val loaded = CompletableDeferred<Unit>()
    val sized = CompletableDeferred<Int>()
    val latestHeight = AtomicInteger(0)
    val chart = request.sourceLanguage == CHART_LANGUAGE
    val card = try {
        CardWebView(
            context = activity,
            rawHtml = request.html,
            initialTheme = theme,
            allowExternalResources = !chart && request.allowExternalResources,
            sourceLanguage = request.sourceLanguage,
        )
    } catch (_: RuntimeException) {
        return@withContext null
    }
    card.onCrash = { loaded.completeExceptionally(IllegalStateException("Renderer unavailable")) }
    card.onPageLoaded = { if (!loaded.isCompleted) loaded.complete(Unit) }
    card.onResize = { height ->
        if (height > 0) {
            latestHeight.set(height)
            if (!sized.isCompleted) sized.complete(height)
        }
    }
    runOffscreenCapture(
        activity = activity,
        webView = card.view,
        widthPx = widthPx,
        loaded = loaded,
        sized = sized,
        latestHeight = latestHeight,
        chart = chart,
        dispose = { card.dispose() },
    )
}

private class MermaidSnapshotBridge(
    private val onReportHeight: (Float) -> Unit,
) {
    @JavascriptInterface
    fun reportHeight(heightCssPx: Float) {
        onReportHeight(heightCssPx)
    }

    @JavascriptInterface
    fun exportImage(base64Image: String) = Unit
}

@SuppressLint("SetJavaScriptEnabled")
private suspend fun renderMermaidSnapshot(
    activity: Activity,
    request: CardSnapshotRequest,
    widthPx: Int,
): Bitmap? = withContext(Dispatchers.Main.immediate) {
    val loaded = CompletableDeferred<Unit>()
    val sized = CompletableDeferred<Int>()
    val latestHeight = AtomicInteger(0)
    var rendererGone = false
    val webView = WebView(activity)
    webView.settings.javaScriptEnabled = true
    webView.settings.domStorageEnabled = true
    webView.settings.builtInZoomControls = true
    webView.settings.displayZoomControls = false
    webView.settings.useWideViewPort = true
    webView.settings.loadWithOverviewMode = false
    webView.settings.allowFileAccess = false
    webView.settings.allowContentAccess = false
    webView.webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val uri: Uri = request.url ?: return null
            return WebViewLocalAssets.intercept(activity, uri)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!loaded.isCompleted) loaded.complete(Unit)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            rendererGone = true
            val error = IllegalStateException("Renderer unavailable")
            if (!loaded.isCompleted) loaded.completeExceptionally(error)
            if (!sized.isCompleted) sized.completeExceptionally(error)
            runCatching {
                view.removeJavascriptInterface("AndroidInterface")
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
            }
            return true
        }
    }
    webView.addJavascriptInterface(
        MermaidSnapshotBridge { height ->
            val rounded = height.roundToInt()
            if (rounded > 0) {
                latestHeight.set(rounded)
                if (!sized.isCompleted) sized.complete(rounded)
            }
        },
        "AndroidInterface",
    )
    val html = buildMermaidHtml(
        code = request.html,
        colorScheme = lightColorScheme(background = Color.White, surface = Color.White),
        fontFamily = "sans-serif",
        fontSize = 16f,
        accent = null,
    )
    runOffscreenCapture(
        activity = activity,
        webView = webView,
        widthPx = widthPx,
        loaded = loaded,
        sized = sized,
        latestHeight = latestHeight,
        onLoad = { webView.loadDataWithBaseURL(WEB_VIEW_BASE_URL, html, "text/html", "UTF-8", null) },
        dispose = {
            if (rendererGone) return@runOffscreenCapture
            webView.stopLoading()
            webView.removeJavascriptInterface("AndroidInterface")
            webView.destroy()
        },
    )
}

private suspend fun runOffscreenCapture(
    activity: Activity,
    webView: WebView,
    widthPx: Int,
    loaded: CompletableDeferred<Unit>,
    sized: CompletableDeferred<Int>,
    latestHeight: AtomicInteger? = null,
    chart: Boolean = false,
    onLoad: () -> Unit = {},
    dispose: () -> Unit,
): Bitmap? {
    val decor = activity.window?.decorView as? ViewGroup ?: run {
        dispose()
        return null
    }
    val host = FrameLayout(activity)
    return try {
        host.addView(webView, FrameLayout.LayoutParams(widthPx, SNAPSHOT_MIN_HEIGHT_PX))
        // Offscreen but still attached so WebView can render without flashing on screen.
        host.translationX = -(widthPx + 400).toFloat()
        decor.addView(host, FrameLayout.LayoutParams(widthPx, SNAPSHOT_MIN_HEIGHT_PX))
        onLoad()
        withTimeoutOrNull(CARD_SNAPSHOT_TIMEOUT_MS) {
            loaded.await()
            var cssHeight = if (chart) {
                val paint = webView.awaitChartPaint()
                if (paint.event != ChartEvent.READY) return@withTimeoutOrNull null
                paint.heightCss
            } else sized.await()
            val scale = if (webView.scale > 0f) webView.scale else activity.resources.displayMetrics.density
            if (chart && cssHeight * scale > SNAPSHOT_MAX_HEIGHT_PX) return@withTimeoutOrNull null
            var heightPx = (cssHeight * scale).roundToInt()
                .coerceIn(SNAPSHOT_MIN_HEIGHT_PX, SNAPSHOT_MAX_HEIGHT_PX)
            host.layoutParams = (host.layoutParams as FrameLayout.LayoutParams).apply { height = heightPx }
            webView.layoutParams = (webView.layoutParams as FrameLayout.LayoutParams).apply { height = heightPx }
            webView.requestLayout()
            host.requestLayout()
            // Give the runtime one layout + paint pass (fonts/Canvas draws happen after load).
            delay(SNAPSHOT_SETTLE_DELAY_MS)
            if (!chart && latestHeight != null) {
                for (attempt in 0 until 2) {
                    val grownCssHeight = latestHeight.get()
                    if (grownCssHeight <= cssHeight) break
                    cssHeight = grownCssHeight
                    heightPx = (cssHeight * scale).roundToInt()
                        .coerceIn(SNAPSHOT_MIN_HEIGHT_PX, SNAPSHOT_MAX_HEIGHT_PX)
                    host.layoutParams = (host.layoutParams as FrameLayout.LayoutParams).apply { height = heightPx }
                    webView.layoutParams = (webView.layoutParams as FrameLayout.LayoutParams).apply { height = heightPx }
                    webView.requestLayout()
                    host.requestLayout()
                    delay(SNAPSHOT_SETTLE_DELAY_MS)
                }
            }
            if (chart) {
                val final = webView.awaitChartPaint(snapshot = true)
                if (final.event != ChartEvent.READY || webView.height < (final.heightCss * scale).roundToInt()) {
                    return@withTimeoutOrNull null
                }
            }
            // The offscreen host is bounded, but cards can extend past its last visible row.
            val bitmap = if (!chart && (heightPx == SNAPSHOT_MAX_HEIGHT_PX ||
                    (latestHeight?.get() ?: 0) * scale > webView.height + 2)
            ) {
                CardImageExporter.captureFullBitmap(webView)
            } else {
                CardImageExporter.captureBitmap(webView)
            }
            if (chart && !bitmap.hasChartInk()) {
                bitmap.recycle()
                null
            } else bitmap
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Log.w(TAG, "snapshot failed: ${t.javaClass.simpleName}")
        null
    } finally {
        runCatching { decor.removeView(host) }
        runCatching { dispose() }
    }
}

private fun Bitmap.hasChartInk(): Boolean {
    val background = getPixel(0, 0)
    for (y in 0 until height step (height / 96).coerceAtLeast(1)) {
        for (x in 0 until width step (width / 96).coerceAtLeast(1)) {
            if (getPixel(x, y) != background) return true
        }
    }
    return false
}
