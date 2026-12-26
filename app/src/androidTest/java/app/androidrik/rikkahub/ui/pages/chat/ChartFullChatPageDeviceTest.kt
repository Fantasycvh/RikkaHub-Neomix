package app.androidrik.rikkahub.ui.pages.chat

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartDiagnostics
import app.androidrik.rikkahub.ui.components.message.isSuccessfulChartDisplay
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.uuid.Uuid

/**
 * Full ChatPage isolated acceptance for chart_display Web backend (design §11 C2/C3).
 * Runs in the isolated debug package app.androidrik.rikkahub.nativeverification.debug with the real
 * Application, Koin, Room ConversationRepository, RouteActivity, ChatPage, ChatInput, ChatList and
 * ChatService. Model responses come from a 127.0.0.1 loopback SSE server and never leave the device.
 */
@RunWith(AndroidJUnit4::class)
class ChartFullChatPageDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val koin get() = GlobalContext.get()
    private val chat get() = koin.get<ChatService>()

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command),
    ).use { it.readBytes().toString(Charsets.UTF_8) }

    private suspend fun ready() {
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug") {
            "Refusing to run outside isolated host package: ${context.packageName}"
        }
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        koin.get<SettingsStore>().awaitLoaded()
    }

    private fun imeHeight(decor: View): Int =
        ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0

    private suspend fun pumpUi(durationMs: Long) {
        val until = SystemClock.uptimeMillis() + durationMs
        while (SystemClock.uptimeMillis() < until) {
            compose.mainClock.advanceTimeByFrame()
            delay(20)
        }
    }

    private suspend fun awaitCondition(label: String, timeoutMs: Long = 30_000L, predicate: () -> Boolean) {
        try {
            withTimeout(timeoutMs) {
                while (!predicate()) {
                    compose.mainClock.advanceTimeBy(80)
                    delay(80)
                }
            }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for: $label (${timeoutMs}ms)", e)
        }
    }

    private fun findWebViews(activity: Activity): List<WebView> {
        val result = mutableListOf<WebView>()
        instrumentation.runOnMainSync {
            fun walk(view: View) {
                if (view is WebView && view.isAttachedToWindow) result += view
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) walk(view.getChildAt(i))
                }
            }
            walk(activity.window.decorView)
        }
        return result
    }

    private suspend fun evalJs(webView: WebView, script: String): String = withTimeoutOrNull(5000) {
        suspendCancellableCoroutine { cont ->
            instrumentation.runOnMainSync {
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value ?: "")
                }
            }
        }
    } ?: ""

    /** Directly verify a visible Web chart inside the real ChatPage has a drawn, non-blank canvas. */
    private suspend fun anyVisibleWebChartDrawn(activity: Activity): Boolean {
        val candidates = findWebViews(activity).filter { wv ->
            val loc = IntArray(2)
            instrumentation.runOnMainSync { wv.getLocationOnScreen(loc) }
            val dm = activity.resources.displayMetrics
            loc[1] + wv.height > 0 && loc[1] < dm.heightPixels && wv.width > 0 && wv.height > 0
        }
        for (wv in candidates) {
            val result = evalJs(
                wv,
                """(() => {
                    const canvas = document.querySelector('canvas');
                    if (document.body?.dataset?.chart !== 'ready' || !canvas || !canvas.width || !canvas.height) return 'no';
                    const c = document.createElement('canvas'); c.width = 64; c.height = 64;
                    const ctx = c.getContext('2d'); ctx.drawImage(canvas, 0, 0, 64, 64);
                    const d = ctx.getImageData(0, 0, 64, 64).data;
                    let ink = 0;
                    for (let i = 0; i < d.length; i += 4) { if (d[i+3] > 0 && (d[i] < 245 || d[i+1] < 245 || d[i+2] < 245)) ink++; }
                    return ink > 32 ? 'yes' : 'no';
                })()""".trimIndent(),
            )
            if (result == "\"yes\"") return true
        }
        return false
    }

    private suspend fun windowHasBlueBars(activity: Activity): Boolean = withTimeoutOrNull(2500) {
        suspendCancellableCoroutine { cont ->
            val sample = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sample.width * sample.height)
            val handler = Handler(Looper.getMainLooper())
            handler.post {
                PixelCopy.request(activity.window, sample, { result ->
                    val ok = if (result == PixelCopy.SUCCESS) {
                        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
                        val blue = pixels.count { Color.blue(it) - Color.red(it) > 90 && Color.blue(it) > 150 }
                        blue > pixels.size / 50
                    } else false
                    sample.recycle()
                    if (cont.isActive) cont.resume(ok)
                }, handler)
            }
        }
    } ?: false

    private fun chartInput(title: String, style: String = "bar", seed: Int = 0): String = if (style == "line") {
        """{"title":"$title","style":"line","x_axis":{"data":["A","B","C","D"]},"series":[{"name":"S1","values":[1,${4 + seed},${2 + seed},${7 + seed}]},{"name":"S2","values":[3,${1 + seed},${6 + seed},4]}]}"""
    } else {
        """{"title":"$title","style":"bar","x_axis":{"data":["A","B","C"]},"series":[{"name":"A","values":[-2,${5 + seed % 4},${3 + seed % 5}]}]}"""
    }

    private fun chartMessage(raw: String, callId: String = Uuid.random().toString()): UIMessage = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(UIMessagePart.Tool(
            toolCallId = callId,
            toolName = "chart_display",
            input = raw,
            output = listOf(UIMessagePart.Text("""{"success":true,"message":"Chart displayed to the user."}""")),
        )),
    )

    private class SseResponse(val payloads: List<String>)

    /** Loopback-only OpenAI-compatible SSE fixture. Each POST consumes one queued response. */
    private class LoopbackSseServer : AutoCloseable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port get() = server.localPort
        val responses = LinkedBlockingQueue<SseResponse>()
        val requestCount = AtomicInteger(0)
        @Volatile private var closed = false

        init {
            thread(isDaemon = true, name = "chart-e2e-sse") {
                while (!closed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "chart-e2e-conn") {
                        runCatching { handle(socket) }.onFailure { runCatching { socket.close() } }
                    }
                }
            }
        }

        private fun readLine(input: java.io.InputStream): String = buildString {
            while (true) {
                val b = input.read()
                if (b < 0 || b == 10) break
                if (b != 13) append(b.toChar())
            }
        }

        private fun handle(socket: Socket) = socket.use {
            val input = socket.getInputStream().buffered()
            readLine(input) // request line
            var length = 0
            while (true) {
                val line = readLine(input)
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
            }
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) break
                read += n
            }
            requestCount.incrementAndGet()
            val response = responses.poll(75, TimeUnit.SECONDS) ?: run {
                socket.close()
                return@use
            }
            val out = socket.getOutputStream()
            val payload = buildString {
                response.payloads.forEach { append("data: ").append(it).append("\n\n") }
            }.toByteArray(Charsets.UTF_8)
            val header = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nConnection: close\r\nContent-Length: ${payload.size}\r\n\r\n"
            out.write(header.toByteArray(Charsets.UTF_8))
            out.flush()
            Thread.sleep(120)
            out.write(payload)
            out.flush()
            Thread.sleep(80)
        }

        override fun close() {
            closed = true
            runCatching { server.close() }
        }
    }

    private fun sseChunk(deltaJson: String, finish: String? = null): String {
        val finishPart = finish?.let { "\"$it\"" } ?: "null"
        return """{"id":"chart-e2e","object":"chat.completion.chunk","created":1700000000,"model":"chart-e2e-model","choices":[{"index":0,"delta":$deltaJson,"finish_reason":$finishPart}]}"""
    }

    private fun toolCallPlan(toolCallId: String, argumentsJson: String): SseResponse = SseResponse(listOf(
        sseChunk("""{"role":"assistant","content":""}"""),
        sseChunk(buildJsonObject {
            put("tool_calls", buildJsonArray {
                add(buildJsonObject {
                    put("index", 0)
                    put("id", toolCallId)
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", "chart_display")
                        put("arguments", JsonPrimitive(argumentsJson))
                    })
                })
            })
        }.toString()),
        sseChunk("{}", "tool_calls"),
        "[DONE]",
    ))

    private fun textPlan(text: String): SseResponse = SseResponse(listOf(
        sseChunk(buildJsonObject { put("role", "assistant"); put("content", text) }.toString()),
        sseChunk("{}", "stop"),
        "[DONE]",
    ))

    private inner class Harness(
        val store: SettingsStore,
        val repo: ConversationRepository,
        val server: LoopbackSseServer,
        val beforeSettings: Settings,
        var activityScenario: ActivityScenario<RouteActivity>? = null,
        val conversations: MutableList<Uuid> = mutableListOf(),
        var activity: RouteActivity? = null,
    )

    private suspend fun openChat(
        messages: List<UIMessage>,
        chartBackend: ChartBackendPreference = ChartBackendPreference.WEB,
        enableHtmlCards: Boolean = true,
        maxCards: Int = 2,
        htmlCardMode: AssistantHtmlCardMode = AssistantHtmlCardMode.FOLLOW_GLOBAL,
        scrollMode: ChatListScrollMode = ChatListScrollMode.BOTTOM,
        withFixtureTools: Boolean = false,
    ): Pair<Harness, Uuid> {
        ready()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val before = store.settingsFlow.value
        val server = LoopbackSseServer()
        val model = Model(modelId = "chart-e2e-model")
        val provider = ProviderSetting.OpenAI(
            name = "Chart loopback fixture",
            baseUrl = "http://127.0.0.1:${server.port}/v1",
            apiKey = "fixture",
            models = listOf(model),
        )
        val assistant = Assistant(
            name = "Chart E2E ${Uuid.random()}",
            chatModelId = model.id,
            streamOutput = true,
            enableMemory = false,
            localTools = if (withFixtureTools) listOf(LocalToolOption.ChartDisplay) else listOf(LocalToolOption.TimeInfo),
            htmlCardMode = htmlCardMode,
        )
        val conversation = Conversation.ofId(Uuid.random(), assistant.id).mergeGenerationMessages(messages)
        val harness = Harness(store, repo, server, before)
        try {
            store.update { current ->
                current.copy(
                    providers = listOf(provider),
                    assistants = listOf(assistant),
                    assistantId = assistant.id,
                    chatModelId = model.id,
                    fastModelId = model.id,
                    fallbackChatModelId = null,
                    enableAutoTitle = false,
                    enableSuggestion = false,
                    displaySetting = current.displaySetting.copy(
                        chartBackend = chartBackend,
                        enableHtmlCards = enableHtmlCards,
                        codeBlockAutoPreview = false,
                        maxActiveHtmlCards = maxCards,
                        allowHtmlCardExternalResources = false,
                        enableHtmlCardInteraction = false,
                        enableVisualCardGuidance = false,
                        chatListScrollMode = scrollMode,
                    ),
                )
            }
            store.settingsFlow.first {
                it.assistantId == assistant.id &&
                    it.displaySetting.chartBackend == chartBackend &&
                    it.displaySetting.enableHtmlCards == enableHtmlCards &&
                    it.displaySetting.maxActiveHtmlCards == maxCards
            }
            repo.insertConversation(conversation)
            harness.conversations += conversation.id
            shell("am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId ${conversation.id}")
            val scenario = ActivityScenario.launch<RouteActivity>(
                Intent(context, RouteActivity::class.java).putExtra("conversationId", conversation.id.toString()),
            )
            harness.activityScenario = scenario
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("chat_input").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("chat_list").fetchSemanticsNodes().isNotEmpty() }
            scenario.onActivity { harness.activity = it }
            return harness to conversation.id
        } catch (e: Throwable) {
            closeHarness(harness)
            throw e
        }
    }

    private suspend fun closeHarness(harness: Harness) {
        harness.conversations.forEach { id ->
            try { withContextMain { chat.stopGeneration(id) } } catch (_: Throwable) {}
        }
        try { harness.activityScenario?.close() } catch (_: Throwable) {}
        harness.conversations.forEach { id ->
            try { harness.repo.getConversationById(id)?.let { harness.repo.deleteConversation(it) } } catch (_: Throwable) {}
        }
        try { harness.store.update { harness.beforeSettings } } catch (_: Throwable) {}
        try { harness.server.close() } catch (_: Throwable) {}
    }

    private suspend fun <T> withContextMain(block: suspend () -> T): T =
        kotlinx.coroutines.withContext(Dispatchers.Main) { block() }

    // ---------- 1. End-to-end SSE tool call -> local execution -> Web chart in real ChatPage ----------

    @Test
    fun endToEndToolCallStreamsAndRendersWebChartInChatPage(): Unit = runBlocking {
        val title = "E2E Alpha ${Uuid.random().toString().take(8)}"
        val raw = chartInput(title, seed = 1)
        val (h, id) = openChat(
            messages = listOf(UIMessage.user("Prior question"), UIMessage.assistant("Prior answer")),
            withFixtureTools = true,
        )
        val baseReady = ChartDiagnostics.counts.ready
        val baseFallback = ChartDiagnostics.counts.fallback
        try {
            h.server.responses.put(toolCallPlan("call_e2e_1", raw))
            h.server.responses.put(textPlan("图表已展示在上方，请查看。"))

            compose.onNodeWithTag("chat_input").performTouchInput { click() }
            compose.onNodeWithTag("chat_input").performTextInput("请画一张柱状图")
            compose.onNodeWithTag("chat_send_button").performClick()

            awaitCondition("tool executed", 45_000) {
                chat.getConversationFlow(id).value.currentMessages.any { m ->
                    m.parts.any { p -> p is UIMessagePart.Tool && p.toolName == "chart_display" && p.isExecuted }
                }
            }
            withTimeout(45_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
            awaitCondition("follow-up reply", 20_000) {
                chat.getConversationFlow(id).value.currentMessages.lastOrNull()?.toText()?.contains("图表已展示在上方") == true
            }
            // Chart must be drawn and compositor-confirmed, with zero fallback.
            awaitCondition("web chart ready", 20_000) {
                ChartDiagnostics.counts.ready > baseReady
            }
            pumpUi(1200)

            assertTrue("Tool flow must make at least 2 model requests (call + continuation)", h.server.requestCount.get() >= 2)
            val persisted = h.repo.getConversationById(id)
            assertNotNull(persisted)
            assertTrue(persisted!!.currentMessages.any { m ->
                m.parts.any { p -> p is UIMessagePart.Tool && p.toolName == "chart_display" && p.isExecuted }
            })
            val activity = requireNotNull(h.activity)
            assertTrue("Expected an attached chart WebView in full ChatPage", findWebViews(activity).isNotEmpty())
            assertTrue("Expected blue bars visible on screen", windowHasBlueBars(activity))
            assertEquals("Web chart must not fall back to native in normal E2E", baseFallback, ChartDiagnostics.counts.fallback)
            Log.i("ChartFullChat", "E2E_METRICS requests=${h.server.requestCount.get()} readyDelta=${ChartDiagnostics.counts.ready - baseReady} fallbackDelta=${ChartDiagnostics.counts.fallback - baseFallback} attachedWebViews=${findWebViews(activity).size}")
        } finally {
            closeHarness(h)
        }
    }

    // ---------- 2. Long history, mixed card pool cap and ChatRenderIndex slicing ----------

    @Test
    fun longHistoryMixedPoolAndSlicingInRealChatPage(): Unit = runBlocking {
        val messages = mutableListOf<UIMessage>()
        val chartIds = mutableListOf<Uuid>()
        // Start with a chart early, interleave long text (>26KB for slice path), html-card and charts.
        val firstChart = chartMessage(chartInput("Pool First", seed = 0))
        chartIds += firstChart.id
        messages += firstChart
        for (i in 1..14) {
            messages += UIMessage.user("Pool question $i")
            val reply = when {
                i == 3 -> UIMessage.assistant(
                    (1..420).joinToString("\n\n") { n -> "Long paragraph $n explaining the dataset and background context for slicing checks." }
                )
                i % 3 == 0 -> UIMessage.assistant("```html-card\n<div style='height:260px'>Pool HTML $i</div>\n```")
                else -> {
                    val m = chartMessage(chartInput("Pool Chart $i", if (i % 4 == 0) "line" else "bar", seed = i))
                    chartIds += m.id
                    m
                }
            }
            messages += reply
        }
        val (h, id) = openChat(messages = messages, maxCards = 2, scrollMode = ChatListScrollMode.BOTTOM)
        val baseFallback = ChartDiagnostics.counts.fallback
        val baseReady = ChartDiagnostics.counts.ready
        try {
            val activity = requireNotNull(h.activity)
            awaitCondition("initial chart mounted", 20_000) { findWebViews(activity).isNotEmpty() }

            var maxAttachedWebViews = findWebViews(activity).size
            val itemCount = run {
                val node = compose.onNodeWithTag("chat_list").fetchSemanticsNode()
                val info = node.config.getOrNull(SemanticsProperties.CollectionInfo)
                info?.let { maxOf(it.rowCount, it.columnCount) } ?: 40
            }
            assertTrue("Expected multi-row long history list, got $itemCount", itemCount > 20)

            val jumps = listOf(0, itemCount / 4, itemCount / 2, itemCount * 3 / 4, itemCount - 2, 8, itemCount / 3, 0)
            for (target in jumps) {
                val safeTarget = target.coerceIn(0, itemCount - 1)
                compose.onNodeWithTag("chat_list").performSemanticsAction(SemanticsActions.ScrollToIndex) { it(safeTarget) }
                repeat(8) {
                    pumpUi(100)
                    maxAttachedWebViews = maxOf(maxAttachedWebViews, findWebViews(activity).size)
                }
            }
            // Also exercise real touch gestures (gesture arbitration + pool settle).
            repeat(4) {
                compose.onNodeWithTag("chat_list").performTouchInput {
                    swipeUp(startY = height * 0.75f, endY = height * 0.3f, durationMillis = 350)
                }
                pumpUi(600)
                maxAttachedWebViews = maxOf(maxAttachedWebViews, findWebViews(activity).size)
            }

            // Sweep the list systematically after pool sleeps so previously evicted charts are revisited.
            assertEquals("Pool dormancy/scroll must never trigger native fallback", baseFallback, ChartDiagnostics.counts.fallback)
            var drawnChartSeen = false
            var checkedIndices = 0
            val step = (itemCount / 24).coerceAtLeast(1)
            for (idx in 0 until itemCount step step) {
                compose.onNodeWithTag("chat_list").performSemanticsAction(SemanticsActions.ScrollToIndex) { it(idx) }
                pumpUi(700)
                checkedIndices++
                if (!drawnChartSeen && anyVisibleWebChartDrawn(activity)) drawnChartSeen = true
            }
            // Also return to top and confirm charts render there again.
            compose.onNodeWithTag("chat_list").performSemanticsAction(SemanticsActions.ScrollToIndex) { it(0) }
            pumpUi(1200)
            if (!drawnChartSeen) drawnChartSeen = anyVisibleWebChartDrawn(activity)
            assertTrue("Attached card WebViews must stay within pool cap 2, saw $maxAttachedWebViews", maxAttachedWebViews <= 2)
            assertEquals("Pool dormancy/scroll must never trigger native fallback", baseFallback, ChartDiagnostics.counts.fallback)
            assertTrue("Expected a drawn non-blank Web chart canvas in ChatPage after scrolling ($checkedIndices indices)", drawnChartSeen)
            assertTrue(repoNeverWroteCardStates())
            Log.i("ChartFullChat", "HISTORY_METRICS itemCount=$itemCount maxAttachedWebViews=$maxAttachedWebViews limit=2 fallbackDelta=${ChartDiagnostics.counts.fallback - baseFallback} readyDelta=${ChartDiagnostics.counts.ready - baseReady}")
        } finally {
            closeHarness(h)
        }
    }

    private fun repoNeverWroteCardStates(): Boolean {
        val dir = java.io.File(context.filesDir, "card_states")
        return (!dir.exists() || dir.listFiles().isNullOrEmpty()) &&
            app.androidrik.rikkahub.data.cards.CardStateStore(context.filesDir).legacyDocuments().isEmpty()
    }

    // ---------- 3. Real system IME + landscape/portrait rotation on full ChatPage ----------

    @Test
    fun imePopupAndRotationKeepChartInRealChatPage(): Unit = runBlocking {
        val chart = chartMessage(chartInput("IME Rotate Chart", seed = 2))
        val (h, id) = openChat(messages = listOf(UIMessage.user("Show chart"), chart))
        val baseFallback = ChartDiagnostics.counts.fallback
        try {
            val activity = requireNotNull(h.activity)
            awaitCondition("chart WebView ready", 25_000) {
                findWebViews(activity).isNotEmpty() && ChartDiagnostics.samples().any { it.event.name == "READY" }
            }
            pumpUi(1000)
            val decor = activity.window.decorView

            compose.onNodeWithTag("chat_input").performTouchInput { click() }
            awaitCondition("real system IME opened", 15_000) { imeHeight(decor) > 100 }
            var maxImePx = 0
            repeat(14) { pumpUi(300); maxImePx = maxOf(maxImePx, imeHeight(decor)) }
            assertEquals("IME must not trigger native fallback", baseFallback, ChartDiagnostics.counts.fallback)

            // Hide IME with Back while keyboard is up (IME consumes Back) and clear residual focus.
            if (imeHeight(decor) > 100) {
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            }
            awaitCondition("real IME closed", 15_000) { imeHeight(decor) == 0 }
            instrumentation.runOnMainSync { activity.currentFocus?.clearFocus() }
            pumpUi(1200)
            assertEquals("IME close must not trigger native fallback", baseFallback, ChartDiagnostics.counts.fallback)
            assertEquals("Expected keyboard fully closed before rotation", 0, imeHeight(decor))

            val nodeId = chat.getConversationFlow(id).value.messageNodes.first { it.currentMessage.id == chart.id }.id
            val chartTag = "chat_row:$nodeId"

            suspend fun scrollChartIntoView(): Boolean {
                val node = compose.onNodeWithTag("chat_list").fetchSemanticsNode()
                val info = node.config.getOrNull(SemanticsProperties.CollectionInfo)
                val count = info?.let { maxOf(it.rowCount, it.columnCount) } ?: 1
                val upper = count.coerceAtMost(60)
                for (idx in 0 until upper) {
                    compose.onNodeWithTag("chat_list").performSemanticsAction(SemanticsActions.ScrollToIndex) { it(idx) }
                    pumpUi(150)
                    if (compose.onAllNodesWithTag(chartTag).fetchSemanticsNodes().isNotEmpty()) {
                        compose.onNodeWithTag(chartTag).performScrollTo()
                        return true
                    }
                }
                return false
            }

            for (orientation in listOf(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)) {
                instrumentation.runOnMainSync { activity.requestedOrientation = orientation }
                pumpUi(1500)
                assertEquals("Keyboard must stay closed after orientation change", 0, imeHeight(decor))
                val located = scrollChartIntoView()
                var drawn = false
                val until = SystemClock.uptimeMillis() + 12_000
                while (SystemClock.uptimeMillis() < until) {
                    pumpUi(400)
                    assertEquals("Rotation must not fall back to native (orientation=$orientation)", baseFallback, ChartDiagnostics.counts.fallback)
                    if (anyVisibleWebChartDrawn(activity)) {
                        drawn = true
                        break
                    }
                }
                if (!drawn || !located) {
                    val tags = mutableListOf<String>()
                    fun visit(n: androidx.compose.ui.semantics.SemanticsNode) {
                        val t = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
                        if (t != null && (t.startsWith("chat_row:") || t == "chat_list")) tags.add("$t@y=${n.positionInRoot.y.toInt()},h=${n.boundsInRoot.height.toInt()}")
                        n.children.forEach(::visit)
                    }
                    runCatching { visit(compose.onRoot().fetchSemanticsNode()) }
                    println("CHART_ROT_DIAG orientation=$orientation located=$located ime=${imeHeight(decor)} webViews=${findWebViews(activity).size} tags=$tags")
                    val shotDir = context.getExternalFilesDir(null) ?: context.filesDir
                    java.io.File(shotDir, "rotate-fail-$orientation.png").outputStream().use { out ->
                        instrumentation.uiAutomation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
                assertEquals("Rotation must not fall back to native (orientation=$orientation)", baseFallback, ChartDiagnostics.counts.fallback)
                assertTrue("Chart row located=$located canvas drawn=$drawn after orientation=$orientation (webViews=${findWebViews(activity).size})", drawn && located)
            }
            instrumentation.runOnMainSync { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            assertTrue(repoNeverWroteCardStates())
            Log.i("ChartFullChat", "IME_ROT_METRICS maxImePx=$maxImePx rotations=2 fallbackDelta=${ChartDiagnostics.counts.fallback - baseFallback} ready=${ChartDiagnostics.counts.ready}")
        } finally {
            instrumentation.runOnMainSync { h.activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            closeHarness(h)
        }
    }

    // ---------- 4. Assistant DISABLED / global cards off must use native even when WEB preferred ----------

    @Test
    fun disabledAssistantOrCardsOffUsesNativeInRealChatPage(): Unit = runBlocking {
        val (h1, _) = openChat(
            messages = listOf(UIMessage.user("Native please"), chartMessage(chartInput("AssistantDisabledTitle", seed = 3))),
            chartBackend = ChartBackendPreference.WEB,
            htmlCardMode = AssistantHtmlCardMode.DISABLED,
        )
        val baseReady = ChartDiagnostics.counts.ready
        try {
            pumpUi(1500)
            assertTrue("Native chart title must be drawn in Compose", compose.onAllNodesWithText("AssistantDisabledTitle").fetchSemanticsNodes().isNotEmpty())
            assertTrue("Assistant DISABLED must mount zero WebViews", findWebViews(requireNotNull(h1.activity)).isEmpty())
            assertEquals(baseReady, ChartDiagnostics.counts.ready)
            Log.i("ChartFullChat", "NATIVE_ASSISTANT_DISABLED_METRICS webViews=0 fallback=${ChartDiagnostics.counts.fallback}")
        } finally {
            closeHarness(h1)
        }

        val (h2, _) = openChat(
            messages = listOf(UIMessage.user("Global off"), chartMessage(chartInput("GlobalCardsOffTitle", seed = 4))),
            chartBackend = ChartBackendPreference.WEB,
            enableHtmlCards = false,
        )
        try {
            pumpUi(1500)
            assertTrue(compose.onAllNodesWithText("GlobalCardsOffTitle").fetchSemanticsNodes().isNotEmpty())
            assertTrue("Global enableHtmlCards=false must mount zero WebViews", findWebViews(requireNotNull(h2.activity)).isEmpty())
            assertEquals(baseReady, ChartDiagnostics.counts.ready)
            Log.i("ChartFullChat", "NATIVE_GLOBAL_OFF_METRICS webViews=0")
        } finally {
            closeHarness(h2)
        }
    }

    // ---------- 5. Real Room conversation -> multi-page PNG at production 15000px page height ----------

    @Test
    fun persistedConversationMultiPagePngKeepsConversationUnchanged(): Unit = runBlocking {
        val messages = mutableListOf<UIMessage>()
        val raws = mutableListOf<String>()
        repeat(12) { i ->
            val raw = chartInput("Export Chart $i", if (i % 2 == 0) "bar" else "line", seed = i)
            raws += raw
            messages += chartMessage(raw)
            messages += UIMessage.user("Export context note $i with sufficient narrative text to give each chart room on the page.")
        }
        val (h, id) = openChat(messages = messages, maxCards = 2)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val activity = requireNotNull(h.activity)
            val settings = h.store.settingsFlow.value
            val storedBefore = h.repo.getConversationById(id)!!
            val current = storedBefore.currentMessages
            val assistant = settings.assistants.find { it.id == storedBefore.assistantId }
            val config = resolveCardRenderConfig(settings.displaySetting, assistant)
            assertTrue("Web charts must be enabled for snapshot preheat", config.useWebCharts)

            val snapshots = chartSnapshots(activity, current, config, settings.assistants)
            assertEquals("All 12 distinct charts preheated offscreen", raws.toSet().size, snapshots.size)
            raws.forEach { raw -> assertTrue("Snapshot present for $raw", snapshots.containsKey(raw)) }

            val composer = BitmapComposer(scope)
            val density = Density(activity.resources.displayMetrics.density, activity.resources.configuration.fontScale)
            val content: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth().background(ComposeColor.White).padding(16.dp)) {
                    Text("Export title ${storedBefore.title}", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    raws.forEachIndexed { i, raw ->
                        Text("Section $i", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                        snapshots[raw]?.let { image ->
                            Image(bitmap = image, contentDescription = "chart-$i", modifier = Modifier.fillMaxWidth())
                        }
                        Text("Summary paragraph for section $i.")
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
            val widthDp = 540.dp
            val totalHeightPx = composer.measureContentHeight(activity, widthDp, density, content)
            val pageHeightPx = 15_000 // same PAGE_CAPTURE_HEIGHT_PX as production exportToImage
            val pageCount = ceil(totalHeightPx.toDouble() / pageHeightPx).toInt().coerceAtLeast(1)
            assertTrue("Expected multi-page export at 15000px page height, totalH=$totalHeightPx pages=$pageCount", pageCount >= 2)

            var checkedPages = 0
            for (pageIndex in 0 until pageCount.coerceAtMost(4)) {
                val offsetPx = pageIndex * pageHeightPx
                val hPx = minOf(pageHeightPx, totalHeightPx - offsetPx)
                if (hPx <= 0) break
                val bitmap = composer.composableToBitmapPage(
                    activity = activity,
                    width = widthDp,
                    pageHeight = density.run { pageHeightPx.toDp() },
                    offset = density.run { offsetPx.toDp() },
                    screenDensity = density,
                    content = content,
                )
                val bytes = ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 90, out); out.toByteArray() }
                bitmap.recycle()
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                assertNotNull("PNG page $pageIndex must decode", decoded)
                decoded!!
                var nonWhite = 0
                var total = 0
                var y = 0
                while (y < decoded.height) {
                    var x = 0
                    while (x < decoded.width) {
                        if ((decoded.getPixel(x, y) and 0x00FFFFFF) != 0x00FFFFFF) nonWhite++
                        total++
                        x += 16
                    }
                    y += 32
                }
                decoded.recycle()
                assertTrue("Page $pageIndex must not be blank or uniform (nonWhite=$nonWhite/$total, bytes=${bytes.size})", nonWhite * 100 > total)
                checkedPages++
            }
            assertTrue(checkedPages >= 2)

            // Snapshots/export must never mutate persisted messages.
            val storedAfter = h.repo.getConversationById(id)!!
            assertEquals(storedBefore.currentMessages.size, storedAfter.currentMessages.size)
            assertEquals(storedBefore.currentMessages.map { it.id }, storedAfter.currentMessages.map { it.id })
            Log.i("ChartFullChat", "PNG_METRICS charts=${snapshots.size} totalHeightPx=$totalHeightPx pageCount=$pageCount checkedPages=$checkedPages pageHeightPx=$pageHeightPx")
        } finally {
            scope.cancel()
            closeHarness(h)
        }
    }
}
