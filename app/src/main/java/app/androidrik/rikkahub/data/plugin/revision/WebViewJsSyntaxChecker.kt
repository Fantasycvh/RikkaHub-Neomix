package app.androidrik.rikkahub.data.plugin.revision

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.androidrik.rikkahub.ui.components.webview.WebViewProcessTimerBudget
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.atomic.AtomicInteger

private const val COMPILE_TIMEOUT_MS = 3_000L
private const val LOAD_TIMEOUT_MS = 3_000L

/**
 * 用 WebView 做 **compile-no-execute** 语法检查（设计稿 §四.2）。
 *
 * 只做 `new Function(<源码>)`：编译失败即语法错误，**从不执行**插件代码——比完整的
 * [app.androidrik.rikkahub.data.plugin.js.JsPluginRuntime] 求值轻得多，也没有任何插件副作用。
 *
 * WebView 生命周期全部在主线程，设置镜像 JsPluginRuntime 的沙箱（同款禁项，无 JS 桥），
 * 先载空白页等 `onPageFinished` 再求值（同款加载约定），用完即毁。
 * 等待必须用**挂起**而非 latch：主线程阻塞会让 `evaluateJavascript` 的回调饿死
 * （真机走查实证：latch.await 在 Main 上 3s 必超时）。
 */
class WebViewJsSyntaxChecker(private val context: Context) : JsSyntaxChecker {
    private val seq = AtomicInteger()

    override suspend fun compile(source: String): String? {
        val fn = "__rikka_precheck_${seq.incrementAndGet()}"
        val script = """
            (function(){ try {
                new Function(${JsonPrimitive(source)});
                window.$fn = 'OK'; return 'OK';
            } catch (e) { return 'ERR:' + (e && e.message || e); } })()
        """.trimIndent()
        return evaluateInSandbox(
            script = script,
            loadTimeoutMessage = "预检页面加载超时",
            evalTimeoutMessage = "语法检查超时",
            failurePrefix = "语法检查失败",
        )
    }

    override suspend fun evaluateTopLevel(source: String): String? {
        // 顶层求值：只加载函数定义、不调用任何钩子（网络/存储均不可用）；
        // 原样内嵌源码——它是合法 JS 语句序列，语法错误已在 compile 项先行拦截
        val fn = "__rikka_smoke_${seq.incrementAndGet()}"
        val script = """
            (function(){ try {
                $source;
                window.$fn = 'OK'; return 'OK';
            } catch (e) { return 'ERR:' + (e && e.message || e); } })()
        """.trimIndent()
        return evaluateInSandbox(
            script = script,
            loadTimeoutMessage = "smoke 页面加载超时",
            evalTimeoutMessage = "smoke 求值超时",
            failurePrefix = "smoke 求值失败",
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun evaluateInSandbox(
        script: String,
        loadTimeoutMessage: String,
        evalTimeoutMessage: String,
        failurePrefix: String,
    ): String? = withContext(Dispatchers.Main) {
        val view = WebView(context)
        val timerOwner = Any()
        var rendererGone = false
        var activeEvalCont: CancellableContinuation<String?>? = null
        WebViewProcessTimerBudget.activate(timerOwner, view)
        try {
            view.settings.let { s ->
                s.javaScriptEnabled = true
                s.allowFileAccess = false
                s.allowContentAccess = false
                s.blockNetworkLoads = true
                s.blockNetworkImage = true
                s.domStorageEnabled = false
                s.databaseEnabled = false
                s.loadsImagesAutomatically = false
                s.javaScriptCanOpenWindowsAutomatically = false
                s.setSupportMultipleWindows(false)
                s.cacheMode = WebSettings.LOAD_NO_CACHE
                s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            // 先载空白页等 onPageFinished（同 JsPluginRuntime 加载约定）；任何导航都拒绝：
            // 预检不加载任何远端内容
            val pageLoaded = CompletableDeferred<Unit>()
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    pageLoaded.complete(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                override fun onRenderProcessGone(
                    v: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    rendererGone = true
                    WebViewProcessTimerBudget.discard(timerOwner)
                    if (!pageLoaded.isCompleted) {
                        pageLoaded.completeExceptionally(IllegalStateException("WebView 渲染进程已退出"))
                    }
                    val evalCont = activeEvalCont
                    activeEvalCont = null
                    if (evalCont != null && evalCont.isActive) {
                        evalCont.resume("ERR:WebView 渲染进程已退出")
                    }
                    runCatching {
                        (v?.parent as? ViewGroup)?.removeView(v)
                        v?.destroy()
                    }
                    return true
                }
            }
            view.loadDataWithBaseURL(null, "<html><body></body></html>", "text/html", "utf-8", null)
            withTimeoutOrNull(LOAD_TIMEOUT_MS) { pageLoaded.await() }
                ?: return@withContext loadTimeoutMessage

            val result = withTimeoutOrNull(COMPILE_TIMEOUT_MS) {
                suspendCancellableCoroutine<String?> { cont ->
                    if (rendererGone) {
                        cont.resume("ERR:WebView 渲染进程已退出")
                        return@suspendCancellableCoroutine
                    }
                    activeEvalCont = cont
                    cont.invokeOnCancellation {
                        if (activeEvalCont === cont) activeEvalCont = null
                    }
                    view.evaluateJavascript(script) { value ->
                        if (activeEvalCont === cont) activeEvalCont = null
                        if (cont.isActive) {
                            cont.resume(value?.trim()?.removeSurrounding("\""))
                        }
                    }
                }
            } ?: return@withContext evalTimeoutMessage
            when {
                result == "OK" -> null
                result == null -> failurePrefix
                else -> result.removePrefix("ERR:")
            }
        } catch (e: Exception) {
            "$failurePrefix: ${e.message}"
        } finally {
            if (!rendererGone) {
                WebViewProcessTimerBudget.deactivate(timerOwner)
                runCatching { view.destroy() }
            }
        }
    }
}
