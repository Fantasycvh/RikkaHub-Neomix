package app.androidrik.rikkahub.ui.components.cards

import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import com.dokar.sonner.rememberToasterState
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

/**
 * Isolated on-device verification for Package 2's unified card engine, Scheme C local bundled
 * visualization libs, bounded WebView pool wake/sleep, dynamic ResizeObserver sizing, and live theme sync.
 */
class ChatCardDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: SketchTestHostActivity

    @Before
    fun launchHost() {
        check(instrumentation.targetContext.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(
                "am start -W -n ${instrumentation.targetContext.packageName}/app.androidrik.rikkahub.SketchTestHostActivity",
            ),
        ).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>()
                .single()
        }
    }

    @After
    fun closeHost() {
        if (::activity.isInitialized) {
            instrumentation.runOnMainSync { activity.finish() }
        }
        compose.waitForIdle()
    }

    private fun findWebViews(): List<WebView> {
        val result = mutableListOf<WebView>()
        instrumentation.runOnMainSync {
            fun walk(view: View) {
                if (view is WebView) result += view
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) walk(view.getChildAt(i))
                }
            }
            walk(activity.window.decorView)
        }
        return result
    }

    private fun evalJs(webView: WebView, script: String): String {
        val latch = CountDownLatch(1)
        var value = ""
        instrumentation.runOnMainSync {
            webView.evaluateJavascript(script) { result ->
                value = result ?: ""
                latch.countDown()
            }
        }
        assertTrue("JS evaluation timed out", latch.await(8, TimeUnit.SECONDS))
        return value
    }

    private fun waitUntil(timeoutMs: Long = 15_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(250)
            compose.waitForIdle()
            if (predicate()) return
            Thread.sleep(100)
        }
        assertTrue("Timed out waiting for card condition (${timeoutMs}ms)", predicate())
    }

    @Test
    fun dynamicHeightGrowsAndCapsHugeCards() {
        val m1 = Uuid.random()
        val m2 = Uuid.random()
        var capDp = 600
        var poolRef: CardPoolManager? = null
        instrumentation.runOnMainSync {
            activity.setContent {
                capDp = (LocalConfiguration.current.screenHeightDp * 0.65f).toInt().coerceIn(48, 800)
                val settings = Settings(displaySetting = DisplaySetting(maxActiveHtmlCards = 2))
                val listState = rememberLazyListState()
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides Navigator(mutableListOf()),
                ) {
                    MaterialTheme {
                        HtmlCardHost(
                            conversationId = "c-height",
                            allowExternalResources = false,
                            maxActiveCards = 2,
                            listState = listState,
                            keyToMessageId = mapOf(m1.toString() to m1, m2.toString() to m2),
                            orderedMessageIds = listOf(m1, m2),
                        ) {
                            poolRef = LocalHtmlCardPool.current
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                item(key = m1.toString()) {
                                    ChatCardBlock(
                                        cardKey = "$m1:0:card:0",
                                        messageId = m1,
                                        html = """<div style="height:420px;background:#2e7d32;">Tall Card</div>""",
                                        title = "Medium Card",
                                    )
                                }
                                item(key = m2.toString()) {
                                    ChatCardBlock(
                                        cardKey = "$m2:0:card:0",
                                        messageId = m2,
                                        html = """<div style="min-height:2500px;background:#1565c0;">Huge Card</div>""",
                                        title = "Huge Card",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val density = activity.resources.displayMetrics.density
        var diag = ""
        val deadline = System.currentTimeMillis() + 15_000L
        var grown = false
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(250)
            compose.waitForIdle()
            val views = findWebViews()
            val heightsDp = views.map { (it.height / density).roundToInt() }.sorted()
            diag = "views=${views.size} heightsDp=$heightsDp pool=[${poolRef?.debugSummary()}]"
            if (views.size == 2 && heightsDp[0] > 260 && heightsDp[1] >= 260) {
                grown = true
                break
            }
            Thread.sleep(100)
        }
        assertTrue("dynamicHeight timed out: $diag", grown)

        val views = findWebViews()
        assertEquals(2, views.size)
        val heightsDp = views.map { (it.height / density).roundToInt() }.sorted()
        assertTrue("Expected card A to grow above 260dp (got ${heightsDp[0]}dp)", heightsDp[0] > 260)
        assertTrue(
            "Expected huge card B to be capped <= ${capDp + 12}dp (got ${heightsDp[1]}dp)",
            heightsDp[1] <= capDp + 12,
        )
    }

    @Test
    fun schemeCOfflineBundledLibsRenderAndBlockExternal() {
        val m1 = Uuid.random()
        val html = """
            <link rel="stylesheet" href="${CARD_ASSET_BASE_URL}katex.min.css">
            <script src="${CARD_ASSET_BASE_URL}katex.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}mhchem.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}chart.umd.min.js"></script>
            <script src="${CARD_ASSET_BASE_URL}rikka-plot.min.js"></script>
            <script>
              window.__blockedExt = 'PENDING';
              window.__blockedTrav = 'PENDING';
            </script>
            <script src="https://example.com/blocked.js"
                    onload="window.__blockedExt='LOADED'"
                    onerror="window.__blockedExt='ERROR'"></script>
            <script src="${CARD_ASSET_BASE_URL}../html/mermaid.min.js"
                    onload="window.__blockedTrav='LOADED'"
                    onerror="window.__blockedTrav='ERROR'"></script>
            <div id="kx"></div>
            <div id="rp"></div>
            <canvas id="ch" width="320" height="160"></canvas>
            <script>
              window.addEventListener('load', () => {
                try {
                  if (window.katex) {
                    document.getElementById('kx').innerHTML =
                      katex.renderToString('\\ce{2H2 + O2 -> 2H2O}', { throwOnError: false });
                  }
                  if (window.RikkaPlot) {
                    RikkaPlot.plot('#rp', {
                      xDomain: [-3, 3],
                      series: [{ fn: x => x * x, label: 'x^2', shadeTo: 0 }]
                    });
                  }
                  if (window.Chart) {
                    new Chart(document.getElementById('ch'), {
                      type: 'bar',
                      data: { labels: ['A', 'B'], datasets: [{ label: 'Demo', data: [4, 9] }] },
                      options: { animation: false, responsive: false }
                    });
                  }
                  window.__renderDone = true;
                } catch (e) {
                  window.__renderErr = String(e);
                }
              });
            </script>
        """.trimIndent()

        instrumentation.runOnMainSync {
            activity.setContent {
                val settings = Settings(
                    displaySetting = DisplaySetting(
                        enableHtmlCards = true,
                        allowHtmlCardExternalResources = false,
                        maxActiveHtmlCards = 2,
                    ),
                )
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides Navigator(mutableListOf()),
                ) {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().padding(12.dp)) {
                            ChatCardBlock(
                                cardKey = "$m1:0:card:0",
                                messageId = m1,
                                html = html,
                                title = "Scheme C Offline Card",
                                allowExternalResources = false,
                            )
                        }
                    }
                }
            }
        }

        waitUntil {
            val wv = findWebViews().singleOrNull() ?: return@waitUntil false
            evalJs(wv, "Boolean(window.__renderDone)") == "true"
        }

        val wv = findWebViews().single()
        val summary = evalJs(
            wv,
            """JSON.stringify({
                hasChart: typeof Chart === 'function',
                hasKatex: Boolean(window.katex && document.querySelector('#kx .katex')),
                hasPlot: Boolean(window.RikkaPlot && document.querySelector('#rp svg path')),
                canvasOk: (document.getElementById('ch')?.width || 0) > 0,
                blockedExt: window.__blockedExt,
                blockedTrav: window.__blockedTrav,
                err: window.__renderErr || null
            })""".trimIndent(),
        )
        val decodedSummary = Json.decodeFromString<String>(summary)
        assertTrue("Unexpected Scheme C render summary: $decodedSummary", decodedSummary.contains("\"hasChart\":true"))
        assertTrue("KaTeX/mhchem failed to render: $decodedSummary", decodedSummary.contains("\"hasKatex\":true"))
        assertTrue("RikkaPlot SVG path missing: $decodedSummary", decodedSummary.contains("\"hasPlot\":true"))
        assertTrue("Chart canvas invalid: $decodedSummary", decodedSummary.contains("\"canvasOk\":true"))
        assertFalse("External blocked script must NOT load: $decodedSummary", decodedSummary.contains("\"blockedExt\":\"LOADED\""))
        assertFalse("Path traversal asset must NOT load: $decodedSummary", decodedSummary.contains("\"blockedTrav\":\"LOADED\""))
    }

    @Test
    fun cardPoolCapsActiveWebViewsAndWakesSleepingCard() {
        val ids = listOf(Uuid.random(), Uuid.random(), Uuid.random())
        val wakeText = activity.getString(R.string.card_action_wake)
        var poolRef: CardPoolManager? = null
        instrumentation.runOnMainSync {
            activity.setContent {
                val settings = Settings(displaySetting = DisplaySetting(maxActiveHtmlCards = 2))
                val listState = rememberLazyListState()
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides Navigator(mutableListOf()),
                ) {
                    MaterialTheme {
                        HtmlCardHost(
                            conversationId = "c-pool",
                            allowExternalResources = false,
                            maxActiveCards = 2,
                            listState = listState,
                            keyToMessageId = ids.associateBy { it.toString() },
                            orderedMessageIds = ids,
                        ) {
                            poolRef = LocalHtmlCardPool.current
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(ids, key = { it.toString() }) { id ->
                                    val idx = ids.indexOf(id)
                                    ChatCardBlock(
                                        cardKey = "$id:0:card:0",
                                        messageId = id,
                                        html = """<div style="height:60px;">Card $idx</div>""",
                                        title = "Pool Card $idx",
                                        messageDepth = idx,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        var lastDiag = ""
        val deadline = System.currentTimeMillis() + 15_000L
        var ready = false
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(250)
            compose.waitForIdle()
            val wvCount = findWebViews().size
            val wakeCount = compose.onAllNodes(hasText(wakeText), useUnmergedTree = true)
                .fetchSemanticsNodes().size
            lastDiag = "webViews=$wvCount wakeNodes=$wakeCount pool=[${poolRef?.debugSummary()}]"
            if (wvCount == 2 && wakeCount == 1) {
                ready = true
                break
            }
            Thread.sleep(100)
        }
        assertTrue("Timed out before wake click: $lastDiag", ready)

        val sleepingTag = ids.first { id ->
            compose.onAllNodes(
                hasText(wakeText) and hasAnyAncestor(hasTestTag("chat_card:$id:0:card:0")),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }.let { "chat_card:$it:0:card:0" }

        compose.onNode(
            hasText(wakeText) and hasAnyAncestor(hasTestTag(sleepingTag)),
            useUnmergedTree = true,
        ).performClick()

        waitUntil {
            compose.onAllNodes(
                hasText(wakeText) and hasAnyAncestor(hasTestTag(sleepingTag)),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty() &&
                findWebViews().size == 2
        }
        assertEquals(2, findWebViews().size)
    }

    @Test
    fun svgCardSourceToggleAndLiveThemeSwitch() {
        val m1 = Uuid.random()
        val darkMode = mutableStateOf(false)
        val html = """
            <svg viewBox="0 0 120 60" xmlns="http://www.w3.org/2000/svg">
              <rect width="120" height="60" fill="#4caf50"/>
            </svg>
            <script>window.__loads = (window.__loads || 0) + 1;</script>
        """.trimIndent()
        val cardTag = "chat_card:$m1:0:card:0"

        instrumentation.runOnMainSync {
            activity.setContent {
                val settings = Settings(displaySetting = DisplaySetting(maxActiveHtmlCards = 2))
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides Navigator(mutableListOf()),
                    LocalDarkMode provides darkMode.value,
                ) {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().padding(12.dp)) {
                            ChatCardBlock(
                                cardKey = "$m1:0:card:0",
                                messageId = m1,
                                html = html,
                                title = "SVG Live Theme",
                                sourceLanguage = "svg",
                            )
                        }
                    }
                }
            }
        }

        waitUntil {
            val wv = findWebViews().singleOrNull() ?: return@waitUntil false
            evalJs(wv, "document.documentElement.dataset.theme") == "\"light\""
        }
        val initialWv = findWebViews().single()
        assertEquals("1", evalJs(initialWv, "window.__loads"))

        // Switch theme without reloading document
        compose.runOnIdle { darkMode.value = true }
        waitUntil {
            val wv = findWebViews().singleOrNull() ?: return@waitUntil false
            evalJs(wv, "document.documentElement.dataset.theme") == "\"dark\""
        }
        assertEquals("1", evalJs(findWebViews().single(), "window.__loads"))
        assertEquals(
            "\"1\"",
            evalJs(findWebViews().single(), "getComputedStyle(document.documentElement).getPropertyValue('--md-is-dark').trim()"),
        )

        // Toggle to source via overflow menu
        val moreDesc = activity.getString(R.string.more_options)
        val viewSourceLabel = activity.getString(R.string.card_action_view_source)
        val viewPreviewLabel = activity.getString(R.string.card_action_view_preview)
        compose.onNode(
            hasContentDescription(moreDesc) and hasAnyAncestor(hasTestTag(cardTag)),
            useUnmergedTree = true,
        ).performClick()
        compose.onNodeWithText(viewSourceLabel).performClick()
        waitUntil { findWebViews().isEmpty() }

        // Toggle back to preview via overflow menu
        compose.onNode(
            hasContentDescription(moreDesc) and hasAnyAncestor(hasTestTag(cardTag)),
            useUnmergedTree = true,
        ).performClick()
        compose.onNodeWithText(viewPreviewLabel).performClick()
        waitUntil { findWebViews().size == 1 }
    }
}
