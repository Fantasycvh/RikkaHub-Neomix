package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.assertIsDisplayed
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.MarkdownVisualGuidanceMode
import app.androidrik.rikkahub.ui.pages.setting.components.VisualGuidanceSheet
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import app.androidrik.rikkahub.ui.components.visual.transparentBounds
import app.androidrik.rikkahub.ui.components.visual.captureVisualFrame
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.allViews
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardImageExporter
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.preheatCardSnapshots
import app.androidrik.rikkahub.ui.components.charts.CHART_LIBRARY
import app.androidrik.rikkahub.ui.components.charts.ChartWebDocument
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.ui.BitmapComposer
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.pages.chat.buildConversationHtmlDocument
import app.androidrik.rikkahub.ui.pages.chat.inlineCardLocalAssets
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.rerere.bettertext.markdown.MarkdownStreamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualizationDeviceTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    private fun capture(name: String, bitmap: Bitmap) {
        File(target.cacheDir, "visual3-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Composable
    private fun TestEnvironment(
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides dark,
                LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[if (dark) 1 else 0].skin),
            ) {
                Surface {
                    content()
                }
            }
        }
    }

    private val table = "|Month|Sales|Cost|Memo|\n|---|---|---|---|\n|Jan|4|2|x|\n|Feb|-2|-1|y|\n|Mar|6|1|z|"
    private val metrics = "::: metrics Q1\n|Metric|Value|Change|\n|---|---|---|\n|Revenue|**12,500**|+12%|\n|Refunds|76|−4%|\n:::"
    private fun label(id: Int) = target.getString(id)
    private fun chartAction() = compose.onNodeWithContentDescription(label(R.string.markdown_table_chart))

    private val flow = """
        flowchart TD
        A[输入参数] --> B{类型判断}
        B -->|静态数据| C[标准图表]
        B -->|需交互| D[自定义卡片]
        C --> E[输出渲染结果]
        D --> E
    """.trimIndent()

    @Test fun fullScreenMermaidSearchAndRestore() {
        var complete by mutableStateOf(false)
        compose.setContent { TestEnvironment { HighlightCodeBlock(flow, "mermaid", Modifier.width(320.dp), complete) } }
        compose.onNodeWithTag("visual-toolbar").assertDoesNotExist()
        compose.runOnIdle { complete = true }
        compose.onNodeWithTag("visual-toolbar").assertIsDisplayed()
        val root = compose.activity.window.decorView
        compose.waitUntil(15000) {
            compose.runOnIdle { root.allViews.filterIsInstance<WebView>().singleOrNull()?.let { it.height > it.width } == true }
        }
        val browser = compose.runOnIdle { root.allViews.filterIsInstance<WebView>().single() }
        val projection = runBlocking(Dispatchers.Main) { captureVisualFrame(browser, true) }
        assertTrue("Expected Mermaid edges, nodes=${projection.labels.map { it.id }} edges=${projection.edges.map { it.from }}",
            projection.edges.any { it.from == "0:A" && it.to == "0:B" && it.points.isNotEmpty() })
        compose.onNodeWithTag("visual-open").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("visual-search").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("visual-search").performClick()
        compose.onNodeWithTag("visual-query").performTextInput("类型判断")
        compose.onNodeWithTag("visual-next").performClick()
        compose.onNodeWithText("1/1").assertIsDisplayed()
        compose.onNodeWithTag("visual-map").assertIsDisplayed()
        capture("reader", compose.onNodeWithTag("visual-reader").captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("visual-All").performClick()
        compose.onNodeWithTag("visual-map").assertDoesNotExist()
        compose.onNodeWithContentDescription(label(R.string.visual_exit)).performClick()
        compose.onNodeWithTag("visual-toggle").performClick()
        compose.waitUntil(5000) { compose.runOnIdle { root.allViews.none { it is WebView } } }
    }

    @Test fun nativeChartReaderExportsWithoutControls() {
        val spec = (ChartModel.parse("""{"style":"bar","title":"Sales","x_axis":{"data":["A","B"]},
            "series":[{"values":[1,3]}]}""") as ChartParseResult.Success).model
        compose.setContent { TestEnvironment { app.androidrik.rikkahub.ui.components.charts.ChartCard(spec) } }
        compose.onNodeWithTag("visual-menu").performClick()
        compose.onNodeWithText(label(R.string.card_action_fullscreen)).performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("visual-reader").fetchSemanticsNodes().isNotEmpty() }
        capture("chart-reader", compose.onNodeWithTag("visual-canvas").captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription(label(R.string.visual_exit)).performClick()
        compose.onNodeWithTag("visual-menu").assertIsDisplayed()
    }

    @Test fun svgTrimAndTransparentPixelsAreNonDestructive() {
        val bitmap = Bitmap.createBitmap(12, 10, Bitmap.Config.ARGB_8888)
        assertEquals(null, transparentBounds(bitmap))
        bitmap.setPixel(2, 1, 0x01000000)
        bitmap.setPixel(8, 6, 0xff000000.toInt())
        assertEquals(android.graphics.Rect(2, 1, 9, 7), transparentBounds(bitmap))
        assertEquals(12, bitmap.width)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        assertEquals(null, transparentBounds(bitmap))
        val code = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200">
            <rect x="60" y="60" width="80" height="80" fill="red" stroke="black" stroke-width="2"/>
            <text x="80" y="100">SVG</text></svg>"""
        compose.setContent { TestEnvironment { HighlightCodeBlock(code, "svg", Modifier.width(300.dp)) } }
        val root = compose.activity.window.decorView
        compose.waitUntil(10000) {
            compose.runOnIdle { root.allViews.filterIsInstance<WebView>().singleOrNull()?.let { it.height >= it.width - 5 } == true }
        }
        val view = compose.runOnIdle { root.allViews.filterIsInstance<WebView>().single() }
        fun snapshot() = runBlocking(Dispatchers.Main) { captureVisualFrame(view, true) }
        val frame = snapshot()
        assertTrue("Missing SVG trim, labels=${frame.labels}", frame.trim != null)
        assertTrue(frame.trim!!.width() in frame.bitmap.width / 3..frame.bitmap.width * 2 / 3)
        compose.onNodeWithTag("visual-open").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("visual-reader").fetchSemanticsNodes().isNotEmpty() }
        capture("trim", compose.onNodeWithTag("visual-canvas").captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("visual-reader-menu").performClick()
        compose.onNodeWithText(label(R.string.visual_restore)).performClick()
        capture("restore", compose.onNodeWithTag("visual-canvas").captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription(label(R.string.visual_exit)).performClick()
        val changed = AtomicReference<String>()
        compose.runOnIdle {
            view.evaluateJavascript("document.querySelector('svg').style.filter='blur(2px)'") { changed.set(it) }
        }
        compose.waitUntil(5000) { changed.get() != null }
        assertEquals(null, snapshot().trim)
    }

    @Test fun mermaidFitsChatWidthAndResizesWhenReused() {
        var code by mutableStateOf(flow)
        var width by mutableStateOf(269.dp)
        compose.setContent { TestEnvironment(dark = true) { Mermaid(code, Modifier.width(width)) } }
        val root = compose.activity.window.decorView
        fun browser() = root.allViews.filterIsInstance<WebView>().singleOrNull()
        fun awaitDiagram(name: String, matches: (WebView) -> Boolean): Bitmap {
            compose.waitUntil(15_000) {
                compose.runOnIdle { browser()?.let(matches) == true }
            }
            val view = compose.runOnIdle { requireNotNull(browser()) }
            return runBlocking { CardImageExporter.captureBitmap(view) }.also { capture(name, it) }
        }
        fun fitsFlow(view: WebView) = view.height.toFloat() / view.width in 1.1f..1.6f
        val initial = awaitDiagram("flow", ::fitsFlow)
        assertFlowBounds(initial)
        val overflow = AtomicReference<String>()
        compose.runOnIdle {
            requireNotNull(browser()).evaluateJavascript(
                "Math.max(document.documentElement.scrollWidth - innerWidth, " +
                    "document.documentElement.scrollHeight - innerHeight)",
            ) { overflow.set(it) }
        }
        compose.waitUntil(5000) { overflow.get() != null }
        assertTrue("Unexpected overflow ${overflow.get()} CSS px", overflow.get().toInt() <= 1)
        compose.runOnIdle { width = 200.dp }
        assertFlowBounds(awaitDiagram("narrow") { it.width < initial.width && fitsFlow(it) })
        compose.runOnIdle { code = "flowchart LR; A[读取] --> B[处理] --> C[输出]" }
        awaitDiagram("wide") { it.height in 1 until it.width / 2 }
        compose.runOnIdle { code = "flowchart TD; " + ('A'..'J').joinToString(" --> ") }
        awaitDiagram("tall") { it.canScrollVertically(1) && it.height > it.width }
        compose.runOnIdle { requireNotNull(browser()).pageDown(true) }
        awaitDiagram("bottom") { it.scrollY > 0 && !it.canScrollVertically(1) }
    }

    // The sample has a node at each extreme. Require a small, nonzero margin on all four sides.
    private fun assertFlowBounds(image: Bitmap) {
        val background = image.getPixel(0, 0)
        val bounds = android.graphics.Rect()
        for (y in 0 until image.height step 4) {
            for (x in 0 until image.width step 4) {
                if (image.getPixel(x, y) != background) bounds.union(x, y, x + 1, y + 1)
            }
        }
        val edges = listOf(bounds.left, bounds.top, image.width - bounds.right, image.height - bounds.bottom)
        assertTrue("Diagram margins $edges", edges.all { it in 1..image.width / 10 })
    }

    @Test fun mermaidSnapshotMeasuresDiagramInsteadOfSource() {
        val activity = compose.activity
        val request = CardExportSnapshots.mermaidRequest(flow + "\n%% comment".repeat(80))
        try {
            val width = with(Density(activity)) { 269.dp.roundToPx() }
            runBlocking { preheatCardSnapshots(target, activity, listOf(request), width) }
            val image = requireNotNull(CardExportSnapshots.get(request.key)).asAndroidBitmap()
            capture("snapshot", image)
            assertTrue(image.height.toFloat() / image.width in 1.05f..1.65f)
            assertFlowBounds(image)
        } finally {
            CardExportSnapshots.clear()
        }
    }

    @Test fun tableSwitchesChartsAndRetainsOriginal() {
        val doc = MarkdownStreamParser().parseRenderDocument(table)
        var streaming by mutableStateOf(true)
        compose.setContent { TestEnvironment { MarkdownBlock(table, streaming = streaming, renderDocument = doc) } }
        chartAction().assertDoesNotExist()
        compose.runOnIdle { streaming = false }
        chartAction().assertIsDisplayed().performTouchInput { click() }
        compose.waitUntil(8000) { compose.onAllNodesWithTag("table-chart-bar").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("chart-column-2").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-bar").assertDoesNotExist()
        compose.onNodeWithTag("chart-confirm").performScrollTo().performClick()
        fun select(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        for ((name, id) in listOf(
            "bar" to R.string.markdown_chart_bar, "line" to R.string.markdown_chart_line,
            "area" to R.string.markdown_chart_area, "step" to R.string.markdown_chart_step,
            "stacked_bar" to R.string.markdown_chart_stack,
        )) {
            select(label(id))
            val chart = compose.onNodeWithTag("table-chart-$name").performScrollTo().assertIsDisplayed()
            capture(name, chart.captureToImage().asAndroidBitmap())
        }
        compose.onNodeWithTag("chart-only-1").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-bar").assertExists()
        compose.onNodeWithText(label(R.string.markdown_chart_stack)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.common_close)).performClick()
        chartAction().assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.markdown_table_fullscreen)).assertIsDisplayed()
        assertEquals(table, doc.document.source)
    }

    @Test fun unitConflictsAndPercentStackAreExplicit() {
        val text = "|model|A (ms)|B MB|C token/s|D|E|\n|-|-|-|-|-|-|\n|x|2|3|4|60%|52%|"
        val doc = MarkdownStreamParser().parseRenderDocument(text)
        compose.setContent { TestEnvironment { MarkdownBlock(text, renderDocument = doc) } }
        chartAction().performTouchInput { click() }
        compose.waitUntil(8000) { compose.onAllNodesWithTag("chart-column-2").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("chart-column-2").assertIsNotEnabled()
        compose.onNodeWithTag("chart-column-3").assertIsNotEnabled()
        compose.onNodeWithTag("chart-only-4").performScrollTo().performClick()
        compose.onNodeWithTag("chart-column-5").performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.markdown_chart_stack)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.chart_bad_composition)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("table-chart-stacked_bar").assertDoesNotExist()
        compose.onNodeWithTag("chart-confirm").performScrollTo().performClick()
        val chart = compose.onNodeWithTag("table-chart-stacked_bar").performScrollTo().assertIsDisplayed()
        capture("confirmed", chart.captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("chart-only-1").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-bar").assertExists()
    }

    @Test fun guidanceSettingsStayIndependentOfAppearance() {
        val initial = Settings().displaySetting.copy(calloutStyle = CalloutStyle.PLAIN)
        var result = initial
        compose.setContent {
            TestEnvironment {
                VisualGuidanceSheet(initial, {}) { mode, cards, groups ->
                    result = initial.copy(markdownVisualGuidanceMode = mode, enableVisualCardGuidance = cards,
                        visualGuidanceGroups = groups)
                }
            }
        }
        compose.onNodeWithText(label(R.string.callout_rich)).performScrollTo().performClick()
        compose.onNodeWithTag("guidance-${R.string.guide_callouts}").assertIsNotEnabled()
        compose.onNodeWithTag("guidance-${R.string.guide_metrics}").performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.common_save)).performClick()
        compose.runOnIdle {
            assertEquals(MarkdownVisualGuidanceMode.RICH, result.markdownVisualGuidanceMode)
            assertEquals(false, result.visualGuidanceGroups.dataMetrics)
            assertTrue(result.visualGuidanceGroups.structured)
        }
    }

    @Test fun nonNumericTableExplainsFallback() {
        val text = "|key|value|\n|---|---|\n|one|unknown|"
        val doc = MarkdownStreamParser().parseRenderDocument(text)
        compose.setContent { TestEnvironment { MarkdownBlock(text, renderDocument = doc) } }
        chartAction().performTouchInput { click() }
        val explanation = label(R.string.markdown_table_not_numeric)
        compose.waitUntil(5000) { compose.onNodeWithText(explanation).isDisplayed() }
        compose.onNodeWithText(explanation).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.common_close)).performClick()
    }

    @Test fun metricsRequireClosureAndExportStatically() {
        val parser = MarkdownStreamParser()
        var doc by mutableStateOf(parser.parseRenderDocument(metrics.dropLast(3), true))
        val id = doc.units.single().id
        compose.setContent {
            TestEnvironment(dark = true) {
                MarkdownBlock(doc.document.source, renderDocument = doc, streaming = doc.document.source != metrics)
            }
        }
        val cards = compose.onNodeWithTag("markdown-metrics", true)
        cards.assertDoesNotExist()
        compose.runOnIdle { doc = parser.parseRenderDocument(metrics) }
        assertEquals(id, doc.units.single().id)
        cards.assertIsDisplayed()
        capture("metrics", cards.captureToImage().asAndroidBitmap())
        val activity = compose.activity
        val png = runBlocking {
            BitmapComposer(CoroutineScope(Dispatchers.Main.immediate)).composableToBitmap(
                activity, width = 340.dp, screenDensity = Density(activity),
            ) {
                TestEnvironment { MarkdownBlock(metrics, renderDocument = doc) }
            }
        }
        assertTrue(png.height > 0)
        capture("metrics-png", png)
    }

    @Test fun offlineChartsAndMetrics() {
        lateinit var browser: WebView
        compose.setContent {
            AndroidView(factory = {
                WebView(it).apply {
                    browser = this
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.javaScriptEnabled = true
                }
            }, modifier = Modifier.fillMaxSize(), onRelease = { it.destroy() })
        }
        fun checkPage(name: String, page: String, script: String) {
            val result = AtomicReference<String>()
            compose.runOnIdle {
                browser.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript("(() => { $script })()") { result.set(it) }
                    }
                }
                browser.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null)
            }
            compose.waitUntil(10000) { result.get() != null }
            assertEquals(name, "true", result.get())
        }
        val labels = ChartWebLabels.from(target)
        for (style in listOf("area", "step", "stacked_bar")) {
            val raw = """{"style":"$style","series":[{"values":[4,-2,6]},{"values":[2,-1,1]}]}"""
            val model = (ChartModel.parse(raw) as ChartParseResult.Success).model
            val page = inlineCardLocalAssets(ChartWebDocument(model, labels).document(CardExportSnapshots.defaultTheme())) {
                if (it == CHART_LIBRARY) target.assets.open("cards/$it").use { stream -> stream.readBytes() } else null
            }
            checkPage(style, page, """
                const chart = Chart.getChart(document.querySelector('canvas'));
                if (!chart || document.body.dataset.chart !== 'ready') return false;
                const first = chart.data.datasets[0];
                if ('$style' === 'area' && first.fill !== 'origin') return false;
                if ('$style' === 'step' && first.stepped !== 'before') return false;
                if ('$style' === 'stacked_bar' && (!chart.scales.y.options.stacked || chart.scales.y.min > -3 || chart.scales.y.max < 7)) return false;
                document.getElementById('table').click();
                return !document.getElementById('values').hidden && document.querySelectorAll('tbody tr').length === 3;
            """.trimIndent())
        }
        val text = "$metrics\n\n$table"
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(text)))
        val export = runBlocking {
            buildConversationHtmlDocument(
                Conversation(assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(message))),
                messages = listOf(message), settings = Settings(),
                cardConfig = CardRenderConfig(
                    enabled = true, autoRenderFencedHtml = true, autoRenderRawHtml = true,
                    allowExternalResources = false, maxActiveCards = 2,
                ),
                chartLabels = labels,
            )
        }
        for (page in listOf(export, buildMarkdownPreviewHtml(target, text, darkColorScheme()))) {
            checkPage("metrics", page, """
                const grid = document.querySelector('.md-metrics tbody');
                return grid && getComputedStyle(grid).display === 'grid' && grid.innerText.includes('12,500') &&
                    grid.querySelectorAll('td').length === 6 && document.querySelectorAll('table').length === 2;
            """.trimIndent())
        }
    }
}
