package app.androidrik.rikkahub

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardPoolManager
import app.androidrik.rikkahub.ui.components.cards.ChatCardBlock
import app.androidrik.rikkahub.ui.components.cards.HtmlCardHost
import app.androidrik.rikkahub.ui.components.cards.LocalHtmlCardPool
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartDiagnostics
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.asr.ASRState
import app.androidrik.rikkahub.ui.context.LocalASRState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalTTSState
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.CustomAsrState
import app.androidrik.rikkahub.ui.hooks.CustomTtsState
import app.androidrik.rikkahub.ui.pages.chat.chartSnapshots
import app.androidrik.tts.model.PlaybackState
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.math.ceil
import kotlin.uuid.Uuid

/**
 * Extra C2/C3 release-host scenarios: long-history pool contention, soft-keyboard IME,
 * portrait/landscape recreation and multi-page PNG capture. Only compiled by host.init.gradle.
 * Results are logged under tag ChartC2 with prefix SCENARIO_RESULT so scripts can assert them.
 */
class ChartScenarioActivity : ComponentActivity() {
    private val scenario: String by lazy { intent.getStringExtra("scenario") ?: "history" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val display = DisplaySetting(
            chartBackend = ChartBackendPreference.WEB,
            maxActiveHtmlCards = 2,
            enableHtmlCards = true,
            codeBlockAutoPreview = false,
            enableHtmlCardInteraction = false,
            allowHtmlCardExternalResources = true,
        )
        val settings = Settings(displaySetting = display)
        setContent {
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalToaster provides rememberToasterState(),
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalTTSState provides remember { stubTts },
                LocalASRState provides remember { stubAsr },
            ) {
                MaterialTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when (scenario) {
                            "history" -> HistoryScenario()
                            "ime" -> ImeScenario()
                            "rotate" -> RotateScenario()
                            "replay" -> ReplayScenario()
                            "pngmulti" -> PngMultiScenario()
                            else -> Text("Unknown scenario")
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isChangingConfigurations) {
            Log.i("ChartC2", "scenario=$scenario recreating configChange=true")
        }
        super.onDestroy()
    }

    private fun chartMessage(index: Int, style: String = "bar"): UIMessage {
        val raw = if (style == "line") {
            """{"title":"L$index","style":"line","series":[{"name":"S1","values":[1,${3 + index},2,${6 + index}]},{"name":"S2","values":[4,2,${5 + index},3]}]}"""
        } else {
            """{"title":"H$index","style":"bar","series":[{"name":"A","values":[-2,${4 + index % 3},${3 + index % 4},5]}]}"""
        }
        return UIMessage(
            id = Uuid.random(),
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool(
                toolCallId = "chart-$index-$style", toolName = "chart_display", input = raw,
                output = listOf(UIMessagePart.Text("""{"success":true}""")),
            )),
        )
    }

    private fun cardStatesEmpty(): Boolean =
        !File(filesDir, "card_states").exists() || File(filesDir, "card_states").listFiles().isNullOrEmpty()

    private suspend fun hasBlueBars(): Boolean {
        val sample = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(sample.width * sample.height)
        val latch = CountDownLatch(1)
        val main = Handler(Looper.getMainLooper())
        var blueCount = 0
        window.decorView.post {
            PixelCopy.request(window, sample, { result ->
                if (result == PixelCopy.SUCCESS) {
                    sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
                    blueCount = pixels.count { Color.blue(it) - Color.red(it) > 90 && Color.blue(it) > 150 }
                }
                latch.countDown()
            }, main)
        }
        val deadline = System.currentTimeMillis() + 2000
        while (latch.count > 0L && System.currentTimeMillis() < deadline) delay(25)
        sample.recycle()
        return blueCount > sample.width * sample.height / 50
    }

    @Composable
    private fun ScenarioHost(
        ids: List<Uuid>,
        maxCards: Int = 2,
        listState: LazyListState = rememberLazyListState(),
        onPool: (CardPoolManager?) -> Unit = {},
        extraBottom: (@Composable () -> Unit)? = null,
        content: LazyListScope.() -> Unit,
    ) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                HtmlCardHost(
                    "scenario-$scenario", true, maxCards, listState,
                    keyToMessageId = ids.associateBy { it.toString() },
                    orderedMessageIds = ids, useWebCharts = true,
                ) {
                    val pool = LocalHtmlCardPool.current
                    LaunchedEffect(pool) { onPool(pool) }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        content = content,
                    )
                }
            }
            extraBottom?.invoke()
        }
    }

    @Composable
    private fun ChatChartItem(message: UIMessage) {
        ChatMessage(
            MessageNode(messages = listOf(message)), loading = false, lastMessage = false,
            onFork = {}, onRegenerate = {}, onEdit = {}, onDelete = {}, onShare = {}, onUpdate = {},
        )
    }

    private fun finishScenario(name: String, pass: Boolean, detail: String) {
        Log.i("ChartC2", "SCENARIO_RESULT scenario=$name pass=$pass $detail")
    }

    @Composable
    private fun HistoryScenario() {
        val messages = remember { List(13) { chartMessage(it) } }
        val htmlIds = remember { List(4) { Uuid.random() } }
        val rows = remember {
            buildList {
                messages.take(12).forEachIndexed { index, m ->
                    add("c$index" to m.id)
                    if (index % 3 == 2) add("h$index" to htmlIds[index / 3])
                    add("s$index" to Uuid.random())
                }
            }
        }
        val rowIds = remember { rows.map { it.second } }
        val list = rememberLazyListState()
        var poolManager by remember { mutableStateOf<CardPoolManager?>(null) }
        LaunchedEffect(Unit) {
            while (ChartDiagnostics.counts.ready < 1) delay(80)
            delay(500)
            var maxActive = poolManager?.activeKeysSnapshot()?.size ?: 0
            for (round in 1..2) {
                for (target in listOf(4, 8, 12, 17, 21, 26, 31)) {
                    list.animateScrollToItem(target)
                    delay(700)
                    maxActive = maxOf(maxActive, poolManager?.activeKeysSnapshot()?.size ?: 0)
                }
                for (target in listOf(20, 12, 5, 0)) {
                    list.animateScrollToItem(target)
                    delay(700)
                    maxActive = maxOf(maxActive, poolManager?.activeKeysSnapshot()?.size ?: 0)
                }
            }
            list.animateScrollToItem(0)
            var topBlue = false
            val deadline = System.currentTimeMillis() + 8000
            while (System.currentTimeMillis() < deadline) {
                delay(300)
                topBlue = hasBlueBars()
                if (topBlue && ChartDiagnostics.counts.fallback == 0) break
            }
            val counts = ChartDiagnostics.counts
            val mounts = ChartDiagnostics.samples().count { it.event == ChartEvent.MOUNT }
            finishScenario(
                "history",
                pass = maxActive <= 2 && counts.fallback == 0 && topBlue && mounts >= 6 && cardStatesEmpty(),
                detail = "maxActive=$maxActive limit=2 fallback=${counts.fallback} ready=${counts.ready} mounts=$mounts topBlue=$topBlue cardStatesEmpty=${cardStatesEmpty()}",
            )
        }
        ScenarioHost(ids = rowIds, maxCards = 2, listState = list, onPool = { poolManager = it }) {
            items(rows.size, key = { rows[it].first }) { idx ->
                val (key, id) = rows[idx]
                val msg = messages.firstOrNull { it.id == id }
                when {
                    msg != null -> ChatChartItem(msg)
                    key.startsWith("h") -> ChatCardBlock("0:html", id, "<div style='height:360px'>HTML panel</div>")
                    else -> Spacer(Modifier.height(260.dp))
                }
            }
        }
    }

    @Composable
    private fun ImeScenario() {
        val msg = remember { chartMessage(0) }
        val list = rememberLazyListState()
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val focusManager = LocalFocusManager.current
        var text by remember { mutableStateOf("") }
        val view = LocalView.current
        val activity = this
        var poolManager by remember { mutableStateOf<CardPoolManager?>(null) }

        Box(modifier = Modifier.fillMaxSize()) {
            ScenarioHost(
                ids = listOf(msg.id), maxCards = 2, listState = list, onPool = { poolManager = it },
                extraBottom = {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().padding(8.dp).focusRequester(focusRequester),
                        placeholder = { Text("type") },
                    )
                },
            ) {
                item(key = msg.id.toString()) { ChatChartItem(msg) }
                item(key = "fill") { Spacer(Modifier.height(120.dp)) }
            }
        }

        LaunchedEffect(Unit) {
            while (ChartDiagnostics.counts.ready < 1) delay(80)
            delay(600)
            focusRequester.requestFocus()
            keyboard?.show()
            val imm = activity.getSystemService(InputMethodManager::class.java)
            imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            val startFallback = ChartDiagnostics.counts.fallback
            var maxBottom = 0
            var minActive = 99
            val until = System.currentTimeMillis() + 4500
            while (System.currentTimeMillis() < until) {
                val rootInset = ViewCompat.getRootWindowInsets(view)
                val bottom = rootInset?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                maxBottom = maxOf(maxBottom, bottom)
                poolManager?.let { minActive = minOf(minActive, it.activeKeysSnapshot().size) }
                delay(100)
            }
            keyboard?.hide()
            imm.hideSoftInputFromWindow(view.windowToken, 0)
            focusManager.clearFocus()
            delay(2200)
            val blue = hasBlueBars()
            val fallbackDelta = ChartDiagnostics.counts.fallback - startFallback
            finishScenario(
                "ime",
                pass = maxBottom > 100 && fallbackDelta == 0 && ChartDiagnostics.counts.fallback == 0 && blue,
                detail = "maxImePx=$maxBottom minActiveDuringIme=$minActive fallback=$fallbackDelta blueAfter=$blue cardStatesEmpty=${cardStatesEmpty()}",
            )
        }
    }

    companion object {
        var rotateStage: Int = 0

        private val stubTts = object : CustomTtsState {
            override val isAvailable = MutableStateFlow(false)
            override val isSpeaking = MutableStateFlow(false)
            override val error = MutableStateFlow<String?>(null)
            override val currentChunk = MutableStateFlow(0)
            override val totalChunks = MutableStateFlow(0)
            override val playbackState = MutableStateFlow(PlaybackState())
            override fun speak(text: String, flushCalled: Boolean) = Unit
            override fun stop() = Unit
            override fun pause() = Unit
            override fun resume() = Unit
            override fun skipNext() = Unit
            override fun fastForward(ms: Long) = Unit
            override fun setSpeed(speed: Float) = Unit
            override fun cleanup() = Unit
        }
        private val stubAsr = object : CustomAsrState {
            override val state = MutableStateFlow(ASRState())
            override fun start(onTranscriptChange: (String) -> Unit) = Unit
            override fun stop() = Unit
            override fun cleanup() = Unit
        }
    }

    @Composable
    private fun RotateScenario() {
        val msg = remember { chartMessage(0) }
        val list = rememberLazyListState()
        LaunchedEffect(Unit) {
            Log.i("ChartC2", "rotate-stage=$rotateStage readyNow=${ChartDiagnostics.counts.ready}")
            if (rotateStage == 0) {
                while (ChartDiagnostics.counts.ready < 1) delay(80)
                delay(400)
                rotateStage = 1
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else if (rotateStage == 1) {
                val baseReady = ChartDiagnostics.counts.ready
                val until = System.currentTimeMillis() + 10_000
                while (System.currentTimeMillis() < until && ChartDiagnostics.counts.ready <= baseReady) delay(100)
                delay(400)
                rotateStage = 2
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else if (rotateStage == 2) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                var blue = false
                val until = System.currentTimeMillis() + 12_000
                while (System.currentTimeMillis() < until) {
                    delay(300)
                    if (hasBlueBars() && ChartDiagnostics.counts.ready >= 3) {
                        blue = true
                        break
                    }
                }
                val counts = ChartDiagnostics.counts
                finishScenario(
                    "rotate",
                    pass = blue && counts.fallback == 0 && counts.ready >= 3,
                    detail = "ready=${counts.ready} fallback=${counts.fallback} blue=$blue cardStatesEmpty=${cardStatesEmpty()}",
                )
            }
        }
        ScenarioHost(ids = listOf(msg.id), maxCards = 2, listState = list) {
            item(key = msg.id.toString()) { ChatChartItem(msg) }
        }
    }

    @Composable
    private fun ReplayScenario() {
        val messages = remember { List(4) { chartMessage(it) } }
        val list = rememberLazyListState()
        LaunchedEffect(Unit) {
            while (ChartDiagnostics.counts.ready < 1) delay(80)
            delay(400)
            Log.i("ChartC2", "REPLAY_READY ready=${ChartDiagnostics.counts.ready} fallback=${ChartDiagnostics.counts.fallback} cardStatesEmpty=${cardStatesEmpty()}")
        }
        ScenarioHost(ids = messages.map { it.id }, maxCards = 2, listState = list) {
            items(messages.size, key = { messages[it].id.toString() }) { idx ->
                ChatChartItem(messages[idx])
                Spacer(Modifier.height(140.dp))
            }
        }
    }

    @Composable
    private fun PngMultiScenario() {
        val messages = remember { List(8) { chartMessage(it, if (it % 2 == 0) "bar" else "line") } }
        val list = rememberLazyListState()
        val density = LocalDensity.current
        val activity: Activity = this
        LaunchedEffect(Unit) {
            val config = resolveCardRenderConfig(
                DisplaySetting(chartBackend = ChartBackendPreference.WEB, enableHtmlCards = true),
            )
            val images = chartSnapshots(activity, messages, config, emptyList())
            var minInkPct = 100.0
            for (img in images.values) {
                val bmp = img.asAndroidBitmap()
                val bg = bmp.getPixel(0, 0) and 0x00FFFFFF
                var ink = 0
                var total = 0
                val stepX = (bmp.width / 120).coerceAtLeast(1)
                val stepY = (bmp.height / 120).coerceAtLeast(1)
                var y = 0
                while (y < bmp.height) {
                    var x = 0
                    while (x < bmp.width) {
                        if ((bmp.getPixel(x, y) and 0x00FFFFFF) != bg) ink++
                        total++
                        x += stepX
                    }
                    y += stepY
                }
                minInkPct = minOf(minInkPct, if (total > 0) ink * 100.0 / total else 0.0)
            }
            val distinctOk = minInkPct >= 0.2
            val inputs = messages.map { (it.parts[0] as UIMessagePart.Tool).input }
            val content: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth().background(ComposeColor.White).padding(16.dp)) {
                    Text("Multi-page chart export", fontSize = 24.sp)
                    inputs.forEachIndexed { i, raw ->
                        Text("Chart ${i + 1}", fontSize = 20.sp)
                        images[raw]?.let { bmp ->
                            Image(bitmap = bmp, contentDescription = "chart-$i", modifier = Modifier.fillMaxWidth())
                        }
                        Text("Data summary paragraph $i: values are taken from chart_display input parameters.", fontSize = 14.sp)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
            val composer = BitmapComposer(this)
            val totalH = composer.measureContentHeight(activity, 540.dp, density, content)
            val pages = ceil(totalH / 4500.0).toInt().coerceAtLeast(2)
            val pagePx = (totalH + pages - 1) / pages
            val pageDp = with(density) { pagePx.toDp() }
            var captured = 0
            var nonBlank = true
            val dir = File(activity.cacheDir, "png-verify").apply { mkdirs() }
            try {
                for (i in 0 until pages) {
                    val offsetPx = i * pagePx
                    val hPx = minOf(pagePx, totalH - offsetPx)
                    if (hPx <= 0) break
                    val bmp = composer.composableToBitmapPage(
                        activity, 540.dp, pageDp, with(density) { offsetPx.toDp() }, density, content,
                    )
                    val bytes = ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 90, out); out.toByteArray() }
                    val file = File(dir, "page-$i.png")
                    file.writeBytes(bytes)
                    val decoded = BitmapFactory.decodeFile(file.absolutePath)
                    if (decoded != null) {
                        var nonWhite = 0
                        var total = 0
                        val stepX = (decoded.width / 180).coerceAtLeast(1)
                        val stepY = (decoded.height / 180).coerceAtLeast(1)
                        var y = 0
                        while (y < decoded.height) {
                            var x = 0
                            while (x < decoded.width) {
                                val c = decoded.getPixel(x, y)
                                if ((c and 0x00FFFFFF) != 0x00FFFFFF) nonWhite++
                                total++
                                x += stepX
                            }
                            y += stepY
                        }
                        if (nonWhite * 100 <= total) nonBlank = false
                        decoded.recycle()
                    } else nonBlank = false
                    if (file.length() != bytes.size.toLong() || bytes.size < 5000) nonBlank = false
                    bmp.recycle()
                    captured++
                }
            } finally {
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
            val samples = ChartDiagnostics.samples()
            val exportReady = samples.count { it.event == ChartEvent.EXPORT_READY }
            val exportFailed = samples.count { it.event == ChartEvent.EXPORT_FAILED }
            finishScenario(
                "pngmulti",
                pass = images.size == 8 && distinctOk && nonBlank && captured == pages && exportReady == 8 && exportFailed == 0 && ChartDiagnostics.counts.fallback == 0,
                detail = "charts=${images.size} pages=$captured/$pages totalH=$totalH exportReady=$exportReady exportFailed=$exportFailed nonBlank=$nonBlank distinctOk=$distinctOk minInkPct=$minInkPct fallback=${ChartDiagnostics.counts.fallback}",
            )
        }
        ScenarioHost(ids = messages.map { it.id }, maxCards = 2, listState = list) {
            item(key = "placeholder") { Spacer(Modifier.height(20.dp)) }
        }
    }
}
