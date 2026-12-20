package app.androidrik.rikkahub.ui.components.webview

import android.os.Handler
import android.os.Looper
import android.webkit.WebView

internal interface WebViewTimerTarget {
    fun pauseTimers()
    fun resumeTimers()
}

/**
 * Pure lease registry for process-wide WebView JS timers (`pauseTimers` / `resumeTimers`).
 *
 * `WebView.pauseTimers()` affects every WebView in the process (UI pages, inline HTML/Mermaid,
 * JS plugin sandboxes, and syntax checkers). Only pause once all live leases are released, and
 * drop crashed/dead owners via [discard] without touching dead WebView instances.
 */
internal class WebViewTimerLeaseRegistry {
    private val owners = LinkedHashMap<Any, WebViewTimerTarget>()
    var isPaused: Boolean = false
        private set

    val activeCount: Int
        get() = owners.size

    fun activate(owner: Any, target: WebViewTimerTarget) {
        owners[owner] = target
        if (isPaused) {
            target.resumeTimers()
            isPaused = false
        }
    }

    fun deactivate(owner: Any) {
        val target = owners.remove(owner) ?: return
        if (owners.isEmpty() && !isPaused) {
            target.pauseTimers()
            isPaused = true
        }
    }

    fun discard(owner: Any) {
        owners.remove(owner)
    }
}

/** Main-thread coordinator for process-wide WebView timers across UI and plugin sandboxes. */
internal object WebViewProcessTimerBudget {
    private val main = Handler(Looper.getMainLooper())
    private val registry = WebViewTimerLeaseRegistry()

    fun activate(owner: Any, webView: WebView) {
        runOnMain {
            registry.activate(owner, AndroidWebViewTimerTarget(webView))
        }
    }

    fun deactivate(owner: Any) {
        runOnMain {
            registry.deactivate(owner)
        }
    }

    fun discard(owner: Any) {
        runOnMain {
            registry.discard(owner)
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post { block() }
        }
    }
}

private class AndroidWebViewTimerTarget(
    private val webView: WebView,
) : WebViewTimerTarget {
    override fun pauseTimers() {
        runCatching { webView.pauseTimers() }
    }

    override fun resumeTimers() {
        runCatching { webView.resumeTimers() }
    }
}
