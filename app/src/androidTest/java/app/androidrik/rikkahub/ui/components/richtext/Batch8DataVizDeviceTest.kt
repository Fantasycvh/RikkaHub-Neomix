package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import app.androidrik.rikkahub.R
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.charts.CHART_LIBRARY
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.charts.ChartWebDocument
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.charts.exportChartToSvg
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class Batch8DataVizDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Before
    fun resetCache() {
        TableChartSessionCache.clear()
    }

    private fun savePng(name: String, bitmap: Bitmap) {
        File(target.cacheDir, "batch8-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Composable
    private fun TestEnv(dark: Boolean = false, content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides dark,
                LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[0].skin),
            ) {
                Surface {
                    content()
                }
            }
        }
    }

    private fun parseChart(json: String): ChartModel =
        (ChartModel.parse(json) as ChartParseResult.Success).model

    @Test
    fun p1ChartsNativeWebSvgAndDualAxisCombo() {
        val hbarSpec = parseChart(
            """{
                "style":"horizontal_bar",
                "title":"Runtime Latency (P50)",
                "x_axis":{"data":["Rust Engine","Go Gateway","Kotlin Worker","Python Agent"]},
                "y_axis":{"title":"ms"},
                "series":[{"name":"P50","values":[12,24,38,64]}]
            }"""
        )
        val pieSpec = parseChart(
            """{
                "style":"pie",
                "title":"Token Share",
                "x_axis":{"data":["Prompt","Reasoning","Output"]},
                "series":[{"name":"Tokens","values":[45,30,25]}]
            }"""
        )
        val donutSpec = parseChart(
            """{
                "style":"donut",
                "title":"Cache Hit Ratio",
                "x_axis":{"data":["L1 Memory","Warm SSD","Cold Miss"]},
                "series":[{"name":"Share","values":[62,26,12]}]
            }"""
        )
        val pctSpec = parseChart(
            """{
                "style":"stacked_percent_bar",
                "title":"Traffic Mix",
                "x_axis":{"data":["Q1","Q2","Q3"]},
                "series":[
                    {"name":"Local","values":[60,52,40]},
                    {"name":"Cloud","values":[40,48,60]}
                ]
            }"""
        )
        val radarSpec = parseChart(
            """{
                "style":"radar",
                "title":"Model Capability",
                "x_axis":{"data":["Speed","Reasoning","Code","Math","Safety"]},
                "y_axis":{"max":100},
                "series":[
                    {"name":"Alpha","values":[88,82,91,79,85]},
                    {"name":"Beta","values":[72,90,84,88,78]}
                ]
            }"""
        )
        val comboSpec = parseChart(
            """{
                "style":"combo",
                "title":"Throughput & Latency",
                "x_axis":{"data":["Mon","Tue","Wed","Thu"]},
                "y_axis":{"title":"req/s"},
                "y2_axis":{"title":"ms","min":0,"max":100},
                "series":[
                    {"name":"Throughput","kind":"bar","values":[140,185,160,210]},
                    {"name":"Latency","kind":"line","y_axis_index":1,"values":[52,38,45,29]}
                ]
            }"""
        )

        // Verify offline pure-vector SVG export for all 6 P1 styles.
        for (spec in listOf(hbarSpec, pieSpec, donutSpec, pctSpec, radarSpec, comboSpec)) {
            val seriesNames = spec.series.mapIndexed { idx, s -> s.name ?: "Series ${idx + 1}" }
            val svg = exportChartToSvg(spec, seriesNames, CardExportSnapshots.defaultTheme())
            assertTrue("Expected SVG for ${spec.style}", svg.startsWith("<svg"))
            assertFalse("Unexpected script in SVG for ${spec.style}", "<script" in svg.lowercase())
        }

        // Phase 1: Native Compose rendering & screenshots for hbar, donut, radar, combo.
        var activeSpec by mutableStateOf<ChartModel?>(hbarSpec)
        var showWeb by mutableStateOf(false)
        var openSheet by mutableStateOf(false)
        val webResult = AtomicReference<String>()
        val labels = ChartWebLabels.from(target)
        val mixedTable = parseMarkdown(
            """
            | Model | Throughput (req/s) | Latency (ms) |
            | --- | ---: | ---: |
            | Alpha | 180 | 42 |
            | Beta | 140 | 55 |
            | Gamma | 210 | 34 |
            """.trimIndent(),
        ).blocks.filterIsInstance<Table>().single()

        compose.setContent {
            TestEnv(dark = false) {
                activeSpec?.let { spec ->
                    ChartCard(
                        spec = spec,
                        modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("batch8-chart-card"),
                    )
                }
                if (showWeb) {
                    val html = remember {
                        inlineCardLocalAssets(
                            ChartWebDocument(comboSpec, labels).document(CardExportSnapshots.defaultTheme()),
                        ) { name ->
                            if (name == CHART_LIBRARY) target.assets.open("cards/$name").use { it.readBytes() } else null
                        }
                    }
                    lateinit var web: WebView
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                web = this
                                settings.blockNetworkLoads = true
                                settings.allowFileAccess = false
                                settings.javaScriptEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String) {
                                        view.evaluateJavascript(
                                            """(() => {
                                                const ready = document.body.dataset.chart === 'ready';
                                                const canvas = document.querySelector('canvas');
                                                const chart = canvas ? Chart.getChart(canvas) : null;
                                                const rect = canvas ? canvas.getBoundingClientRect() : null;
                                                return JSON.stringify({
                                                    ready,
                                                    hasChart: !!chart,
                                                    datasets: chart ? chart.data.datasets.length : 0,
                                                    hasY1: !!(chart && chart.scales && chart.scales.y1),
                                                    w: rect ? Math.round(rect.width) : 0,
                                                    h: rect ? Math.round(rect.height) : 0
                                                });
                                            })()""".trimIndent(),
                                        ) { res -> webResult.set(res) }
                                    }
                                }
                                loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { web.destroy() },
                    )
                }
                if (openSheet) {
                    TableChartSheet(table = mixedTable, onDismiss = { openSheet = false })
                }
            }
        }

        val captures = listOf(
            "hbar" to hbarSpec,
            "donut" to donutSpec,
            "radar" to radarSpec,
            "combo" to comboSpec,
        )
        for ((name, spec) in captures) {
            compose.runOnIdle { activeSpec = spec }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(spec.title!!).fetchSemanticsNodes().isNotEmpty()
            }
            val card = compose.onNodeWithTag("batch8-chart-card").assertIsDisplayed()
            savePng(name, card.captureToImage().asAndroidBitmap())
        }

        // Phase 2: Offline Chart.js Web rendering verification for dual-axis combo.
        compose.runOnIdle {
            activeSpec = null
            showWeb = true
        }
        compose.waitUntil(10_000) { webResult.get() != null }
        val payload = webResult.get() ?: ""
        assertTrue("Expected ready Chart.js dual-axis output, got $payload", payload.contains("\\\"ready\\\":true"))
        assertTrue("Expected hasChart=true, got $payload", payload.contains("\\\"hasChart\\\":true"))
        assertTrue("Expected y1 scale for combo, got $payload", payload.contains("\\\"hasY1\\\":true"))

        // Phase 3: Mixed-unit table switching into dual-axis Combo in TableChartSheet.
        compose.runOnIdle {
            showWeb = false
            openSheet = true
        }
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("table-chart-style-combo").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("table-chart-style-combo").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("table-chart-combo").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("table-chart-combo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chart-combo-swap").performScrollTo().performClick()
        compose.onNodeWithTag("chart-combo-bar-2").assertIsSelected()
        compose.onNodeWithTag("chart-combo-line-1").assertIsSelected()
        compose.onNodeWithTag("table-chart-sort-desc").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-sort-by-1").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("table-chart-range-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-range-slider").performScrollTo().assertIsDisplayed().performTouchInput {
            swipe(Offset(width * 0.05f, center.y), center, durationMillis = 400)
        }
        compose.onNodeWithText(target.getString(R.string.table_chart_range_rows, 2, 3, 3)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("table-chart-range-start-minus").performScrollTo().performClick()
        compose.onNodeWithText(target.getString(R.string.table_chart_range_rows, 1, 3, 3)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("table-chart-range-toggle").performClick()
        compose.onNodeWithTag("table-chart-range-slider").assertDoesNotExist()
        compose.onNodeWithTag("table-chart-combo").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun lightweightDataContainersStreamingDarkAndHtmlExport() {
        val md = """
            ::: metrics Q2 Telemetry
            | Metric | Value | Change | Trend |
            | --- | --- | --- | --- |
            | P95 Latency | 42 ms | -18% [good] | 62,56,49,42 |
            | Error Rate | 1.2% | +0.3% [bad] | 0.8,0.9,1.1,1.2 |
            :::

            ::: progress Release Gate
            | Stage | Progress | Note |
            | --- | --- | --- |
            | Core Tests | 92% | On track [good] |
            | Docs Audit | 860/1000 | Final pass |
            :::

            ::: ranking Throughput Leaderboard
            | Engine | Score | Tier |
            | --- | --- | --- |
            | Native Canvas | 94.5 pts | Fast |
            | Offline Web | 81.2 pts | Full |
            :::

            ::: sparkline Live Signals
            | Signal | Now | Series | Delta |
            | --- | --- | --- | --- |
            | QPS | 210 | 140,165,180,210 | +16% [good] |
            | Drop | 2.4% | 1.1,1.5,1.9,2.4 | +0.5% [bad] |
            :::
        """.trimIndent()

        // Verify unclosed streaming blocks degrade gracefully to normal fallback without premature cards.
        val partialMd = """
            ::: progress Unclosed
            | Stage | Progress |
            | --- | --- |
            | Core | 80% |
        """.trimIndent()
        val parser = MarkdownStreamParser()
        var doc by mutableStateOf(parser.parseRenderDocument(partialMd, streaming = true))
        var streaming by mutableStateOf(true)
        var showDarkClosed by mutableStateOf(false)
        var showWebExport by mutableStateOf(false)
        val htmlResult = AtomicReference<String>()
        val exportedHtml = generateMarkdownHtml(md)

        compose.setContent {
            TestEnv(dark = true) {
                when {
                    showWebExport -> {
                        lateinit var web: WebView
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    web = this
                                    settings.blockNetworkLoads = true
                                    settings.allowFileAccess = false
                                    settings.javaScriptEnabled = true
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView, url: String) {
                                            view.evaluateJavascript(
                                                """(() => {
                                                    const svgs = Array.from(document.querySelectorAll('svg'));
                                                    const minW = svgs.reduce((m, s) => Math.min(m, s.getBoundingClientRect().width), 9999);
                                                    return JSON.stringify({
                                                        metrics: document.querySelectorAll('.md-metrics').length,
                                                        progress: document.querySelectorAll('.md-progress').length,
                                                        ranking: document.querySelectorAll('.md-ranking').length,
                                                        sparkline: document.querySelectorAll('.md-sparkline').length,
                                                        svgs: svgs.length,
                                                        minW: Math.round(minW),
                                                        scripts: document.querySelectorAll('script').length
                                                    });
                                                })()""".trimIndent(),
                                            ) { res -> htmlResult.set(res) }
                                        }
                                    }
                                    loadDataWithBaseURL(null, exportedHtml, "text/html", "UTF-8", null)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                            onRelease = { web.destroy() },
                        )
                    }

                    showDarkClosed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                                .testTag("batch8-containers-root"),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MarkdownBlock(content = md, streaming = false)
                        }
                    }

                    else -> {
                        MarkdownBlock(
                            content = partialMd,
                            streaming = streaming,
                            renderDocument = doc,
                        )
                    }
                }
            }
        }

        // Streaming unclosed container must NOT render premature progress card, while keeping table text visible.
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("markdown-progress").fetchSemanticsNodes().size)
        compose.onNodeWithText("Core").assertIsDisplayed()

        // Render closed enhanced metrics, progress, ranking, and sparkline in dark mode.
        compose.runOnIdle {
            streaming = false
            showDarkClosed = true
        }
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("markdown-metrics").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("markdown-progress").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("markdown-ranking").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("markdown-sparkline").fetchSemanticsNodes().isNotEmpty()
        }
        val rootCard = compose.onNodeWithTag("batch8-containers-root").assertIsDisplayed()
        savePng("containers-dark", rootCard.captureToImage().asAndroidBitmap())

        // Verify offline HTML export renders inline SVGs with zero scripts.
        compose.runOnIdle {
            showDarkClosed = false
            showWebExport = true
        }
        compose.waitUntil(10_000) { htmlResult.get() != null }
        val json = htmlResult.get() ?: ""
        assertTrue("Expected metrics in HTML export, got $json", json.contains("\\\"metrics\\\":1"))
        assertTrue("Expected progress in HTML export, got $json", json.contains("\\\"progress\\\":1"))
        assertTrue("Expected ranking in HTML export, got $json", json.contains("\\\"ranking\\\":1"))
        assertTrue("Expected sparkline in HTML export, got $json", json.contains("\\\"sparkline\\\":1"))
        assertTrue("Expected zero scripts in HTML export, got $json", json.contains("\\\"scripts\\\":0"))
        assertFalse("Expected positive SVG width, got $json", json.contains("\\\"minW\\\":0"))
    }

    @Test
    fun tableDataViewDefaultOffAndManualToggle() {
        val tableMd = """
            | Model | Score | Delta |
            | --- | ---: | ---: |
            | Alpha | 40 | -25 |
            | Beta | 95 | 0 |
            | Gamma | 68 | 75 |
        """.trimIndent()

        var exportMode by mutableStateOf(false)
        compose.setContent {
            TestEnv(dark = false) {
                CompositionLocalProvider(LocalExportContext provides exportMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                            .testTag("batch8-table-root"),
                    ) {
                        MarkdownBlock(content = tableMd, streaming = false)
                    }
                }
            }
        }

        // Default OFF: toggle present, zero data bars or extrema badges.
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("markdown-table-data-view-toggle").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("markdown-table-data-view-toggle").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTag("markdown-table-data-bar", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("markdown-table-extrema-max", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("markdown-table-extrema-min", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Manual click turns ON bars + min/max extrema indicators across both numeric columns.
        compose.onNodeWithTag("markdown-table-data-view-toggle").performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("markdown-table-data-bar", useUnmergedTree = true).fetchSemanticsNodes().size == 6
        }
        assertEquals(2, compose.onAllNodesWithTag("markdown-table-extrema-max", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithTag("markdown-table-extrema-min", useUnmergedTree = true).fetchSemanticsNodes().size)
        savePng("table-dataview", compose.onNodeWithTag("batch8-table-root").captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription(target.getString(R.string.markdown_table_fullscreen)).performClick()
        val inReader = hasAnyAncestor(isDialog())
        compose.onNode(hasTestTag("markdown-table-data-view-toggle") and inReader).performClick()
        compose.onNodeWithContentDescription(target.getString(R.string.close)).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("markdown-table-data-bar", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("markdown-table-data-view-toggle").performClick()

        // Second click turns OFF cleanly.
        compose.onNodeWithTag("markdown-table-data-view-toggle").performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("markdown-table-data-bar", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }

        // Export context hides toolbar toggle and keeps raw clean table.
        compose.runOnIdle { exportMode = true }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("markdown-table-data-view-toggle").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("markdown-table-data-bar", useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
