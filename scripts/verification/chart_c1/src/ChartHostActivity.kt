package app.androidrik.rikkahub

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.WindowManager
import android.webkit.WebView
import androidx.core.view.allViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.*
import app.androidrik.rikkahub.ui.components.charts.*
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.chartSnapshots
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.delay
import kotlin.uuid.Uuid

class ChartPauseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.postDelayed({ finish() }, 3700)
    }
}

/** Dedicated offline C2/C3 fixture. Only compiled by host.init.gradle. */
class ChartHostActivity : ComponentActivity() {
    private val raw = """{"title":"C2","style":"bar","series":[{"name":"A","values":[-2,4,3]}]}"""
    private val message = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Tool(
            toolCallId = "test", toolName = "chart_display", input = raw,
            output = listOf(UIMessagePart.Text("""{"success":true}""")),
        )),
    )
    private val other = Uuid.random()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val mode = intent.getStringExtra("mode") ?: "chat"
        val display = DisplaySetting(
            chartBackend = when (mode) {
                "native", "scroll-native", "cold-native" -> ChartBackendPreference.NATIVE
                "cold-default", "default" -> ChartBackendPreference.FOLLOW_DEFAULT
                else -> ChartBackendPreference.WEB
            },
            maxActiveHtmlCards = 1, enableHtmlCards = mode != "disabled", codeBlockAutoPreview = false,
            enableHtmlCardInteraction = false, allowHtmlCardExternalResources = true,
        )
        val config = resolveCardRenderConfig(display)
        if (mode.startsWith("cold-")) measureFirstChart(mode, config.useWebCharts)
        val settings = Settings(displaySetting = display)
        val ids = listOf(message.id, other)
        val node = MessageNode(messages = listOf(message))
        val doc by lazy { prepareChart(raw, ChartWebLabels.from(this)) }
        setContent {
            val list = rememberLazyListState()
            var inject by remember { mutableStateOf(mode in listOf("script", "timeout", "pause")) }
            CompositionLocalProvider(
                LocalSettings provides settings, LocalToaster provides rememberToasterState(),
                LocalNavController provides remember { Navigator(mutableListOf()) },
            ) {
                MaterialTheme {
                    HtmlCardHost(
                        "fixture", true, 1, list, keyToMessageId = ids.associateBy { it.toString() },
                        orderedMessageIds = ids, useWebCharts = config.useWebCharts,
                    ) {
                        val pool = requireNotNull(LocalHtmlCardPool.current)
                        LaunchedEffect(pool) {
                            if (mode == "crash" && Build.VERSION.SDK_INT >= 29) {
                                while (ChartDiagnostics.counts.ready == 0) delay(50)
                                val view = window.decorView.allViews.filterIsInstance<WebView>().single()
                                Log.i("ChartC2", "terminated=" + view.webViewRenderProcess?.terminate())
                            }
                            if (mode == "pause") {
                                while (ChartDiagnostics.samples().none { it.event == ChartEvent.MOUNT }) delay(50)
                                delay(350)
                                startActivity(Intent(this@ChartHostActivity, ChartPauseActivity::class.java))
                            }
                            if (mode.startsWith("scroll-")) {
                                delay(1800)
                                repeat(20) {
                                    list.animateScrollToItem(5)
                                    delay(500)
                                    list.animateScrollToItem(0)
                                    delay(600)
                                }
                                Log.i("ChartC2", "scroll-complete")
                            }
                            if (mode == "pool") {
                                delay(1800)
                                repeat(3) {
                                    list.animateScrollToItem(2)
                                    delay(650)
                                    Log.i("ChartC2", "html=${pool.activeKeysSnapshot().singleOrNull()?.messageId == other.toString()}")
                                    list.animateScrollToItem(0)
                                    delay(850)
                                }
                            }
                            if (mode == "png") {
                                delay(1500)
                                val images = chartSnapshots(this@ChartHostActivity, listOf(message), config, emptyList())
                                val image = images[raw]
                                Log.i("ChartC2", "png=${image?.width}x${image?.height}")
                            }
                        }
                        LaunchedEffect(pool) {
                            var previous = ""
                            while (true) {
                                val counts = ChartDiagnostics.counts
                                val current = "mode=$mode active=${pool.activeKeysSnapshot().size} ready=${counts.ready} fallback=${counts.fallback} last=${ChartDiagnostics.samples().lastOrNull()?.event}"
                                if (previous != current) Log.i("ChartC2", current)
                                previous = current
                                delay(100)
                            }
                        }
                        LazyColumn(state = list, modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                            item(key = message.id.toString()) {
                                if (inject) {
                                    val broken = when (mode) {
                                        "timeout" -> "<body>pending</body>"
                                        "pause" -> requireNotNull(doc.body).replace(
                                            "document.body.dataset.chart = 'ready';",
                                            "setTimeout(() => document.body.dataset.chart = 'ready', 1400);",
                                        )
                                        else -> requireNotNull(doc.body).replace(CHART_LIBRARY, "missing.js")
                                    }
                                    ChatCardBlock(
                                        "0:chart", message.id, broken, sourceLanguage = CHART_LANGUAGE,
                                        onChartEvent = { event, elapsed ->
                                            ChartDiagnostics.record(event, doc.digest, doc.model, elapsed)
                                            if (event.failed) inject = false
                                        },
                                    )
                                } else if (mode in listOf("chat", "native", "disabled", "crash", "default") ||
                                    mode.startsWith("scroll-") || mode.startsWith("cold-")) {
                                    ChatMessage(
                                        node, loading = true, lastMessage = true, onFork = {}, onRegenerate = {},
                                        onEdit = {}, onDelete = {}, onShare = {}, onUpdate = {},
                                    )
                                } else {
                                    HostedChartBlock(raw, message.id, 0, 0, config.useWebCharts)
                                }
                            }
                            if (mode.startsWith("scroll-")) {
                                items(9, key = { "space-$it" }) { Spacer(Modifier.height(300.dp)) }
                            }
                            if (mode == "pool") {
                                item(key = "space") { Spacer(Modifier.height(680.dp)) }
                                item(key = other.toString()) {
                                    ChatCardBlock("0:html", other, "<div style='height:500px'>HTML</div>")
                                }
                                item(key = "end") { Spacer(Modifier.height(720.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }

    // Measure the displayed bars on both paths, including loading masks, not just page load.
    private fun measureFirstChart(mode: String, web: Boolean) {
        val start = Process.getStartUptimeMillis()
        val sample = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
        val main = Handler(Looper.getMainLooper())
        val pixels = IntArray(sample.width * sample.height)
        fun probe() {
            if (isFinishing || isDestroyed) return
            if (SystemClock.uptimeMillis() - start > 8000) {
                Log.e("ChartCold", "no chart")
                return
            }
            PixelCopy.request(window, sample, { result ->
                val ms = SystemClock.uptimeMillis() - start
                if (result == PixelCopy.SUCCESS) {
                    sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
                    // The fixture has three large blue bars. Icons or the legend alone cannot pass.
                    val blue = pixels.count { Color.blue(it) - Color.red(it) > 90 && Color.blue(it) > 150 }
                    val counts = ChartDiagnostics.counts
                    if (blue > pixels.size / 40 && (!web || counts.ready > 0)) {
                        Log.i("ChartCold", "mode=$mode web=$web ms=$ms fallback=${counts.fallback} ready=${counts.ready}")
                        return@request
                    }
                }
                main.postDelayed({ probe() }, 16)
            }, main)
        }
        window.decorView.post {
            window.decorView.viewTreeObserver.registerFrameCommitCallback { main.post { probe() } }
            window.decorView.invalidate()
        }
    }
}
