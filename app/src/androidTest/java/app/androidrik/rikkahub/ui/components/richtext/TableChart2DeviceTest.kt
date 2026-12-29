package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.charts.exportChartToSvg
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class TableChart2DeviceTest {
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
        File(target.cacheDir, "batch7-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Composable
    private fun TestEnv(content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = lightColorScheme()) {
            val settings = remember { Settings() }
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalDarkMode provides false,
                LocalAppSkin provides ResolvedAppSkin(builtInAppSkins[0].skin),
            ) {
                Surface {
                    content()
                }
            }
        }
    }

    private val benchmarkMarkdown = """
        | Model | Vendor | Latency (ms) | Memory (MB) |
        | --- | --- | ---: | ---: |
        | Beta | TeamB | 30 | 200 |
        | Alpha | TeamA | 10 | 400 |
        | Delta | TeamD | 40 | 150 |
        | Gamma | TeamC | 20 | 300 |
        | Epsilon | TeamE | 50 | 100 |
        | Zeta | TeamF | 15 | 350 |
    """.trimIndent()

    @Test
    fun arbitraryAxisScatterSortTopNAndSessionRestore() {
        val table = parseMarkdown(benchmarkMarkdown).blocks.single() as Table
        var open by mutableStateOf(true)
        compose.setContent {
            TestEnv {
                if (open) {
                    TableChartSheet(table = table, onDismiss = { open = false })
                }
            }
        }

        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("table-chart-bar").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch X axis to Vendor (col 1), sort DESC, and slice Top 5.
        compose.onNodeWithTag("chart-axis-1").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-sort-desc").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-top-5").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("table-chart-projection-summary").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("table-chart-projection-summary").assertIsDisplayed()
        val sortedChart = compose.onNodeWithTag("table-chart-bar").performScrollTo().assertIsDisplayed()
        savePng("sorted-top5", sortedChart.captureToImage().asAndroidBitmap())

        // Switch to Scatter with distinct units: X = Latency (ms, col 2), Y = Memory (MB, col 3).
        compose.onNodeWithTag("table-chart-style-scatter").performScrollTo().performClick()
        compose.onNodeWithTag("chart-axis-2").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("table-chart-scatter").fetchSemanticsNodes().isNotEmpty()
        }
        val scatterChart = compose.onNodeWithTag("table-chart-scatter").performScrollTo().assertIsDisplayed()
        savePng("scatter", scatterChart.captureToImage().asAndroidBitmap())

        // Close and reopen: session memory restores Scatter + Top 5 projection.
        compose.runOnIdle { open = false }
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("table-chart-scatter").fetchSemanticsNodes().isEmpty()
        }
        compose.runOnIdle { open = true }
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("table-chart-scatter").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("table-chart-projection-summary").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun nativeChartLegendToggleTapAndLongPressReadout() {
        val model = ChartModel(
            style = ChartStyle.Line,
            title = "Latency Comparison",
            xAxis = ChartAxis(data = listOf("Mon", "Tue", "Wed", "Thu")),
            yAxis = ChartAxis(title = "ms"),
            series = listOf(
                ChartSeries(name = "Alpha", values = listOf(12.0, 44.0, 28.0, 56.0)),
                ChartSeries(name = "Beta", values = listOf(30.0, 18.0, 48.0, 34.0)),
            ),
        )
        compose.setContent {
            TestEnv {
                ChartCard(
                    spec = model,
                    modifier = Modifier.padding(16.dp).testTag("interactive-chart"),
                )
            }
        }

        val legend0 = compose.onNodeWithTag("chart-legend-0").assertIsDisplayed()
        val legend1 = compose.onNodeWithTag("chart-legend-1").assertIsDisplayed()

        // Hide series 0 -> series 1 becomes the sole visible series and guards against hiding all.
        legend0.performClick()
        legend1.assertIsNotEnabled()
        legend0.performClick()

        compose.onNodeWithText("Latency Comparison").assertIsDisplayed()

        // Tap inside the ChartPlot area via parent Card bounds.
        compose.onNodeWithTag("interactive-chart").assertIsDisplayed().performTouchInput {
            click(Offset(width * 0.45f, height * 0.50f))
        }
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("chart-readout").fetchSemanticsNodes().isNotEmpty()
        }
        val tapCapture = compose.onNodeWithTag("interactive-chart").captureToImage().asAndroidBitmap()
        savePng("tap-readout", tapCapture)

        // Long press to trigger category crosshair with both Alpha and Beta values.
        compose.onNodeWithTag("interactive-chart").performTouchInput {
            longClick(Offset(width * 0.65f, height * 0.50f))
        }
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Alpha:", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Beta:", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val crosshairCapture = compose.onNodeWithTag("interactive-chart").captureToImage().asAndroidBitmap()
        savePng("crosshair-readout", crosshairCapture)
    }

    @Test
    fun tableChartSvgCsvProjectionAndFullscreenReader() {
        val table = parseMarkdown(benchmarkMarkdown).blocks.single() as Table
        val originalSource = table.source
        val chart = checkNotNull(table.toTableChart())
        val projection = chart.project(
            TableChartConfig(
                style = ChartStyle.Bar,
                xColumnIndex = 0,
                yColumnIndices = setOf(2),
                sortOrder = TableSortOrder.DESCENDING,
                topN = 3,
            ),
        )
        val projTable = checkNotNull(projection.projectedTable)
        val csv = buildTableCsv(projTable.headers, projTable.rows)
        assertTrue(csv.contains("Epsilon"))
        assertTrue(csv.contains("Delta"))
        assertTrue(csv.contains("Beta"))
        assertFalse(csv.contains("Alpha"))
        assertEquals(originalSource, table.source)

        val svg = exportChartToSvg(checkNotNull(projection.model), listOf("Latency (ms)"), CardExportSnapshots.defaultTheme())
        assertTrue(svg.startsWith("<svg"))
        assertFalse("<script" in svg.lowercase())

        // Verify exported SVG renders offline in WebView with blockNetworkLoads = true.
        val svgHtml = """<!DOCTYPE html><html><body style="margin:0">$svg</body></html>"""
        val svgWidthResult = AtomicReference<String>()
        var openSheet by mutableStateOf(false)
        compose.setContent {
            TestEnv {
                if (!openSheet) {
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
                                            "(() => { const s = document.querySelector('svg'); return s ? Math.round(s.getBoundingClientRect().width) : 0; })()",
                                        ) { res -> svgWidthResult.set(res?.trim('"')) }
                                    }
                                }
                                loadDataWithBaseURL(null, svgHtml, "text/html", "UTF-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { web.destroy() },
                    )
                } else {
                    TableChartSheet(table = table, onDismiss = { openSheet = false })
                }
            }
        }
        compose.waitUntil(8000) { svgWidthResult.get() != null }
        assertTrue("Expected SVG width > 100, got ${svgWidthResult.get()}", (svgWidthResult.get()?.toIntOrNull() ?: 0) > 100)

        // Open fullscreen reader from TableChartSheet toolbar.
        compose.runOnIdle { openSheet = true }
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("table-chart-fullscreen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("table-chart-fullscreen").performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithTag("visual-reader").fetchSemanticsNodes().isNotEmpty()
        }
        savePng("fullscreen-reader", compose.onNodeWithTag("visual-canvas").captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription(target.getString(R.string.visual_exit)).performClick()
    }
}
