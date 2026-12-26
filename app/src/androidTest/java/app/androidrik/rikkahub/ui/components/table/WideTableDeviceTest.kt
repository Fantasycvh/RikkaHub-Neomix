package app.androidrik.rikkahub.ui.components.table

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.ui.components.charts.ChartTable
import app.androidrik.rikkahub.ui.components.charts.seriesColors
import org.junit.Assert.assertTrue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.SketchTestHostActivity
import org.junit.Rule
import org.junit.Test

class WideTableDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test
    fun zoomAndScrollBeyondPackedConstraintWidth() {
        val zoom = mutableFloatStateOf(1f)
        val headers = List<@Composable () -> Unit>(452) { i -> { Text("H$i") } }
        val rows = List(4) { r -> List<@Composable () -> Unit>(452) { c -> { Text("R$r-C$c") } } }
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(3f)) {
                DataTable(
                    headers = headers,
                    rows = rows,
                    columnMinWidths = List(headers.size) { 88.dp * zoom.floatValue },
                    columnMaxWidths = List(headers.size) { 320.dp * zoom.floatValue },
                    enableVerticalScroll = true,
                    stickyHeader = true,
                    modifier = Modifier.width(300.dp).height(110.dp),
                )
            }
        }
        rule.onNodeWithText("H0").assertIsDisplayed()
        rule.runOnIdle { zoom.floatValue = 2.2f }
        // Nested orthogonal scroll nodes require separate actions. performScrollTo on
        // the cell can keep retrying the inner vertical node for the horizontal offset.
        val x = SemanticsProperties.HorizontalScrollAxisRange
        val y = SemanticsProperties.VerticalScrollAxisRange
        val horizontal = rule.onNode(SemanticsMatcher.keyIsDefined(x), useUnmergedTree = true)
        val vertical = rule.onNode(SemanticsMatcher.keyIsDefined(y), useUnmergedTree = true)
        val maxX = horizontal.fetchSemanticsNode().config[x].maxValue()
        val maxY = vertical.fetchSemanticsNode().config[y].maxValue()
        assertTrue(maxX > 261000f && maxY > 0f)
        horizontal.performSemanticsAction(SemanticsActions.ScrollBy) { it(maxX, 0f) }
        vertical.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, maxY) }
        rule.onNodeWithText("R3-C451").assertIsDisplayed()
        rule.onNodeWithText("H451").assertIsDisplayed()
        rule.runOnIdle { zoom.floatValue = 1f }
        horizontal.performSemanticsAction(SemanticsActions.ScrollBy) { it(-maxX, 0f) }
        vertical.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -maxY) }
        rule.onNodeWithText("H0").assertIsDisplayed()
        rule.onNodeWithText("R0-C0").assertIsDisplayed()
    }

    @Test
    fun nativeTableCanPageToLastRowAndBack() {
        val model = ChartModel(
            style = ChartStyle.Line,
            series = listOf(ChartSeries(values = List(51) { (it + 100).toDouble() })),
        )
        rule.setContent { ChartTable(model, model.seriesColors(), listOf("series")) }
        rule.onNodeWithText("100").assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.chart_table_next)).performClick()
        rule.onNodeWithText("150").assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.chart_table_previous)).performClick()
        rule.onNodeWithText("100").assertIsDisplayed()
    }
}
