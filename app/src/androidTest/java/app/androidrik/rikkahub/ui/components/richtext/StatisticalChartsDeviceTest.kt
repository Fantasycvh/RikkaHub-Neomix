package app.androidrik.rikkahub.ui.components.richtext

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.charts.ChartCard
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.builtInAppSkins
import com.dokar.sonner.rememberToasterState
import java.io.File
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatisticalChartsDeviceTest {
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
        File(target.cacheDir, "batch9-$name.png").outputStream().use {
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

    @Test
    fun oneColumnMarkdownOpensHistogramAndReader() {
        val md = "| Duration (ms) |\n|---|\n|0|\n|1|\n|1|\n|2|\n|3|"
        compose.setContent {
            TestEnv { MarkdownBlock(content = md, streaming = false) }
        }
        compose.waitUntil(5000) {
            compose.onAllNodesWithContentDescription(target.getString(R.string.markdown_table_chart))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(target.getString(R.string.markdown_table_chart)).performClick()
        val plot = compose.onNodeWithTag("stat-histogram")
        plot.performScrollTo().performTouchInput { click(center) }
        compose.onNodeWithTag("stat-readout").assertTextContains("[1, 2) · n=2 · 40.0%", substring = true)
        savePng("hist", compose.onNodeWithTag("table-chart-histogram").captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("table-chart-fullscreen").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("visual-reader").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("visual-canvas").assertIsDisplayed()
        compose.onNodeWithContentDescription(target.getString(R.string.visual_exit)).performClick()
        compose.onNodeWithTag("histogram-edit").performScrollTo().performClick()
        val edges = compose.onNodeWithTag("histogram-edges").performScrollTo()
        edges.performTextReplacement("0,1,2")
        compose.onNodeWithTag("histogram-apply").assertIsNotEnabled()
        edges.performTextReplacement("0,1,3")
        compose.onNodeWithTag("histogram-apply").performScrollTo().performClick()
        plot.performScrollTo().performTouchInput { click(center) }
        compose.onNodeWithTag("stat-readout").assertTextContains("[1, 3] · n=4 · 80.0%", substring = true)
    }

    @Test
    fun darkHeatmapPicksColumnsAndReadsReorderedCell() {
        val table = parseMarkdown("| City | AM (ms) | PM (ms) |\n|---|---|---|\n|Taipei|-2|0|\n|Tokyo|4|3|")
            .blocks.filterIsInstance<Table>().single()
        compose.setContent { TestEnv(dark = true) { TableChartSheet(table) {} } }
        compose.onNodeWithTag("table-chart-style-heatmap").performScrollTo().performClick()
        compose.onNodeWithTag("chart-column-2").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-sort-desc").performScrollTo().performClick()
        compose.onNodeWithTag("stat-heatmap").performScrollTo().performTouchInput {
            click(Offset(width * 0.41f, height * 0.29f))
        }
        compose.onNodeWithTag("stat-readout").assertTextContains("Tokyo · AM (ms) · 4 · ms")
        savePng("matrix", compose.onNodeWithTag("table-chart-heatmap").captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("table-chart-style-histogram").performScrollTo().performClick()
        compose.onNodeWithTag("histogram-sample-2").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("stat-histogram").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun landscapeConstantHistogram() {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(8000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        val model = (ChartModel.parse("""{"style":"histogram","series":[{"values":[7,7,7]}]}""")
            as ChartParseResult.Success).model
        compose.setContent {
            TestEnv {
                CompositionLocalProvider(LocalExportContext provides true) {
                    ChartCard(model, Modifier.testTag("constant-card"))
                }
            }
        }
        compose.onNodeWithTag("stat-histogram").assertIsDisplayed()
        savePng("landscape", compose.onNodeWithTag("constant-card").captureToImage().asAndroidBitmap())
    }

    @Test
    fun narrowExportDropsReadout() {
        val spec = (ChartModel.parse("""{"style":"heatmap","x_axis":{"data":["A","B","C"]},"series":[{"name":"Demo","values":[-1,0,1]}]}""")
            as ChartParseResult.Success).model
        var exporting by mutableStateOf(false)
        compose.setContent {
            TestEnv {
                CompositionLocalProvider(LocalExportContext provides exporting) {
                    ChartCard(spec, Modifier.width(240.dp).testTag("matrix-card"))
                }
            }
        }
        compose.onNodeWithTag("stat-heatmap").performTouchInput { click(center) }
        compose.onNodeWithTag("stat-readout").assertExists()
        compose.runOnIdle { exporting = true }
        compose.onNodeWithTag("stat-readout").assertDoesNotExist()
        savePng("narrow", compose.onNodeWithTag("matrix-card").captureToImage().asAndroidBitmap())
    }

    @Test
    fun boxplotOutlierSurvivesSortAndFullscreen() {
        val table = parseMarkdown("| Time (ms) |\n|---|\n|1|\n|2|\n|3|\n|4|\n|100|").blocks.single() as Table
        compose.setContent { TestEnv { TableChartSheet(table) {} } }
        compose.onNodeWithTag("table-chart-style-boxplot").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-sort-desc").performScrollTo().performClick()
        compose.onNodeWithTag("stat-boxplot").performScrollTo().performTouchInput {
            click(Offset(width - 10.dp.toPx(), height * .33f))
        }
        compose.onNodeWithTag("stat-readout").assertTextContains("#5 · 100", substring = true)
        savePng("box", compose.onNodeWithTag("table-chart-boxplot").captureToImage().asAndroidBitmap())
        compose.onNodeWithTag("table-chart-fullscreen").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("visual-reader").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("visual-canvas").assertIsDisplayed()
        compose.onNodeWithContentDescription(target.getString(R.string.visual_exit)).performClick()
        compose.onNodeWithContentDescription(target.getString(R.string.chart_mode_table)).performScrollTo().performClick()
        compose.onNodeWithText("#5: 100").assertExists()
    }

    @Test
    fun narrowDarkBoxWithSingletonAndExtremeValues() {
        val raw = """{"style":"boxplot","series":[{"name":"Single","values":[2]},{"name":"Spread","values":[-1e300,0,1e300]}]}"""
        val model = (ChartModel.parse(raw) as ChartParseResult.Success).model
        compose.setContent {
            TestEnv(dark = true) {
                CompositionLocalProvider(LocalExportContext provides true) {
                    ChartCard(model, Modifier.width(240.dp).testTag("box-export"))
                }
            }
        }
        compose.onNodeWithText(target.getString(R.string.chart_box_small), substring = true).assertExists()
        savePng("box-export", compose.onNodeWithTag("box-export").captureToImage().asAndroidBitmap())
    }

    @Test
    fun darkBubbleSwapsColumnsCyclesOverlapsAndRetainsZero() {
        val table = parseMarkdown("| ms | % | kg |\n|---|---|---|\n|2|70|1|\n|2|70|4|\n|2|70|0|").blocks.single() as Table
        compose.setContent { TestEnv(dark = true) { TableChartSheet(table) {} } }
        compose.onNodeWithTag("table-chart-style-bubble").performScrollTo().performClick()
        compose.onNodeWithTag("bubble-2-1").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("bubble-2-2").performScrollTo().performClick().assertIsSelected()
        val plot = compose.onNodeWithTag("stat-bubble").performScrollTo()
        for (size in listOf(1, 4)) {
            plot.performTouchInput { click(Offset(center.x + 26.dp.toPx(), 80.dp.toPx())) }
            compose.onNodeWithTag("stat-readout").assertTextContains("kg=$size", substring = true)
        }
        compose.onNodeWithTag("table-chart-bubble").performScrollTo()
        savePng("bubble", compose.onNodeWithTag("table-chart-bubble").captureToImage().asAndroidBitmap())
        compose.onNodeWithContentDescription(target.getString(R.string.chart_mode_table)).performScrollTo().performClick()
        compose.onNodeWithText("0").assertExists()
    }

    @Test
    fun waterfallLocksOrderAndCarriesOpening() {
        val table = parseMarkdown("|Stage|USD|Role|\n|---|---|---|\n|Sales|100|delta|\n|Cost|-30|delta|\n|Net|70|subtotal|\n|Other|20|delta|\n|End|90|total|")
            .blocks.single() as Table
        compose.setContent { TestEnv { TableChartSheet(table) {} } }
        compose.onNodeWithTag("table-chart-sort-desc").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-style-waterfall").performScrollTo().performClick()
        compose.onNodeWithTag("waterfall-role-2").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-sort-desc").assertDoesNotExist()
        compose.onNodeWithTag("table-chart-top-5").assertDoesNotExist()
        compose.onNodeWithTag("table-chart-range-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("table-chart-range-start-plus").performScrollTo().performClick()
        compose.onNodeWithText(target.getString(R.string.chart_waterfall_summary, "100", "90", 4)).assertExists()
        compose.onNodeWithTag("stat-waterfall").performScrollTo().performTouchInput {
            click(Offset(53.dp.toPx() + (width - 53.dp.toPx()) / 8f, 35.dp.toPx()))
        }
        compose.onNodeWithTag("stat-readout").assertTextContains("100 → 70", substring = true)
        compose.onNodeWithTag("table-chart-waterfall").performScrollTo()
        savePng("water", compose.onNodeWithTag("table-chart-waterfall").captureToImage().asAndroidBitmap())
    }

    @Test
    fun landscapeCrossZeroWaterfallExport() {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(8000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        val raw = """{"style":"waterfall","x_axis":{"data":["A very long category label for a narrow plot","B","C","D"]},"roles":["delta","delta","delta","total"],"series":[{"values":[40,-60,10,-10]}]}"""
        val model = (ChartModel.parse(raw) as ChartParseResult.Success).model
        compose.setContent {
            TestEnv(dark = true) {
                CompositionLocalProvider(LocalExportContext provides true) {
                    ChartCard(model, Modifier.testTag("water-export"))
                }
            }
        }
        compose.onNodeWithTag("stat-waterfall").assertIsDisplayed()
        savePng("water-export", compose.onNodeWithTag("water-export").captureToImage().asAndroidBitmap())
    }

    @Test
    fun ratingWaitsForClosureAndKeepsMissingMaximumAsTable() {
        val prefix = "::: rating Review\n|Task|Score|Max|Note|\n|---|---|---|---|\n|Z|0|5|Pending|\n"
        var md by mutableStateOf(prefix + "|A|8.50|10|Manual|\n")
        var streaming by mutableStateOf(true)
        compose.setContent {
            TestEnv {
                androidx.compose.foundation.layout.Column(Modifier.width(240.dp)) {
                    MarkdownBlock(content = md, streaming = streaming)
                }
            }
        }
        compose.onNodeWithTag("markdown-rating").assertDoesNotExist()
        // Markdown reparses on Dispatchers.Default. Compose idleness alone can still show the last document.
        compose.runOnIdle { md += ":::"; streaming = false }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("markdown-rating").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("markdown-rating").assertIsDisplayed()
        compose.onNodeWithText("8.50 / 10").assertExists()
        savePng("rating", compose.onNodeWithTag("markdown-rating").captureToImage().asAndroidBitmap())
        compose.runOnIdle { md = prefix + "|A|8.50||Manual|\n:::" }
        val chartAction = target.getString(R.string.markdown_table_chart)
        compose.waitUntil(5000) { compose.onAllNodesWithContentDescription(chartAction).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("markdown-rating").assertDoesNotExist()
        compose.onNodeWithContentDescription(chartAction).assertExists()
    }
}
