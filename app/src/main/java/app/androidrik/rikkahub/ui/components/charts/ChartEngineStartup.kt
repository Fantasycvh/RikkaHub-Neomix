package app.androidrik.rikkahub.ui.components.charts

import android.content.Context
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.util.concurrent.Executor

/** One provider startup per process. No Activity, document, WebView or pool slot is retained. */
internal class ChartEngineStartup {
    @Volatile private var pending: CompletableDeferred<Boolean>? = null

    val result: Deferred<Boolean>? get() = pending

    @Synchronized
    fun begin(start: ((Boolean) -> Unit) -> Unit) {
        if (pending != null) return
        val attempt = CompletableDeferred<Boolean>()
        pending = attempt
        try {
            start { success -> attempt.complete(success) }
        } catch (_: RuntimeException) {
            attempt.complete(false)
        } catch (_: LinkageError) {
            attempt.complete(false)
        }
    }

    @Synchronized
    fun expire(attempt: Deferred<Boolean>) {
        pending?.takeIf { it === attempt }?.complete(false)
    }

    @Synchronized
    fun retryFailed() {
        if (pending?.isCompleted == true && !ready) pending = null
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val ready: Boolean get() = pending?.let { it.isCompleted && it.getCompleted() } == true
}

internal val chartEngine = ChartEngineStartup()

/** Called on the document worker only after a typed chart has passed validation and policy checks. */
internal fun startChartEngine(application: Context) {
    chartEngine.begin { complete ->
        val io = Dispatchers.IO.asExecutor()
        val executor = Executor { task ->
            io.execute {
                // Missing/disabled providers may fail while loading the provider class, before
                // AndroidX can deliver onError. Keep this failure inside the normal chart fallback.
                try {
                    task.run()
                } catch (_: RuntimeException) {
                    complete(false)
                } catch (_: LinkageError) {
                    complete(false)
                }
            }
        }
        WebViewCompat.startUpWebView(
            application,
            WebViewStartUpConfig.Builder(executor).build(),
            object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                override fun onResult(result: WebViewStartUpResult) { complete(true) }
                override fun onError(error: WebViewStartupException) { complete(false) }
            },
        )
    }
}
