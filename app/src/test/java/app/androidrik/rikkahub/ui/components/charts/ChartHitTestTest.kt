package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartHitTestTest {
    private val bounds = ChartPlotBounds(left = 50f, top = 20f, right = 350f, bottom = 220f)

    @Test
    fun `filterVisibleSeries preserves original series palette colors and guards last series`() {
        val model = ChartModel(
            style = ChartStyle.Line,
            xAxis = ChartAxis(data = listOf("Q1", "Q2")),
            series = listOf(
                ChartSeries(name = "A", values = listOf(10.0, 20.0)),
                ChartSeries(name = "B", values = listOf(30.0, 40.0)),
                ChartSeries(name = "C", values = listOf(50.0, 60.0)),
            ),
        )
        val (filtered, indices) = filterVisibleSeries(model, setOf(0))
        assertEquals(listOf(1, 2), indices)
        assertEquals(2, filtered.series.size)
        assertEquals(model.seriesColorArgb(1), filtered.seriesColorArgb(0))
        assertEquals(model.seriesColorArgb(2), filtered.seriesColorArgb(1))

        val (fallback, fallbackIndices) = filterVisibleSeries(model, setOf(0, 1, 2))
        assertEquals(listOf(0, 1, 2), fallbackIndices)
        assertEquals(3, fallback.series.size)
    }

    @Test
    fun `hitTestChartTap resolves bar, stacked bar segments and totals, line, area, step and scatter`() {
        val categories = listOf("Mon", "Tue", "Wed")
        val names = listOf("S1", "S2")

        // Bar
        val bar = ChartModel(
            style = ChartStyle.Bar,
            xAxis = ChartAxis(data = categories),
            series = listOf(
                ChartSeries(name = "S1", values = listOf(10.0, 40.0, 20.0)),
                ChartSeries(name = "S2", values = listOf(30.0, 15.0, 25.0)),
            ),
        )
        val barHit = hitTestChartTap(bar, names, bounds, tapX = 185f, tapY = 120f, density = 1f)
        assertNotNull(barHit)
        assertEquals(1, barHit!!.categoryIndex)
        assertEquals("Tue", barHit.categoryLabel)

        // StackedBar positive and negative segments include stack total
        val stacked = bar.copy(
            style = ChartStyle.StackedBar,
            series = listOf(
                ChartSeries(name = "S1", values = listOf(20.0, -10.0, 15.0)),
                ChartSeries(name = "S2", values = listOf(30.0, -20.0, 25.0)),
            ),
        )
        val posHit = hitTestChartTap(stacked, names, bounds, tapX = 100f, tapY = 60f, density = 1f)
        assertNotNull(posHit)
        assertEquals(0, posHit!!.categoryIndex)
        assertEquals(1, posHit.seriesIndex)
        assertEquals("50", posHit.totalText)

        // Line, Area, Step
        for (style in listOf(ChartStyle.Line, ChartStyle.Area, ChartStyle.Step)) {
            val lineModel = bar.copy(style = style)
            val lineHit = hitTestChartTap(lineModel, names, bounds, tapX = 200f, tapY = 30f, density = 1f)
            assertNotNull("Expected tap hit for $style", lineHit)
            assertEquals(1, lineHit!!.categoryIndex)
            assertEquals("Tue", lineHit.categoryLabel)
        }

        // Scatter
        val scatter = ChartModel(
            style = ChartStyle.Scatter,
            series = listOf(
                ChartSeries(
                    name = "Points",
                    points = listOf(ChartPoint(0.0, 0.0), ChartPoint(10.0, 100.0)),
                ),
            ),
        )
        val scatterHit = hitTestChartTap(scatter, listOf("Points"), bounds, tapX = 350f, tapY = 20f, density = 1f)
        assertNotNull(scatterHit)
        assertEquals("10", scatterHit!!.xValueText)
        assertEquals("100", scatterHit.valueText)

        // Far outside plot returns null
        assertNull(hitTestChartTap(bar, names, bounds, tapX = 0f, tapY = 0f, density = 1f))
    }

    @Test
    fun `hitTestChartCrosshair returns all visible series at hovered category and stack sums`() {
        val model = ChartModel(
            style = ChartStyle.StackedBar,
            xAxis = ChartAxis(data = listOf("Q1", "Q2", "Q3")),
            series = listOf(
                ChartSeries(name = "Online", values = listOf(30.0, 45.0, 60.0)),
                ChartSeries(name = "Offline", values = listOf(20.0, -5.0, 40.0)),
            ),
        )
        val crosshair = hitTestChartCrosshair(model, listOf("Online", "Offline"), bounds, xPx = 200f)
        assertNotNull(crosshair)
        assertEquals(1, crosshair!!.categoryIndex)
        assertEquals("Q2", crosshair.categoryLabel)
        assertEquals(2, crosshair.entries.size)
        assertEquals("45", crosshair.entries[0].valueText)
        assertEquals("-5", crosshair.entries[1].valueText)
        assertEquals("45", crosshair.positiveTotalText)
        assertEquals("-5", crosshair.negativeTotalText)
        assertTrue(crosshair.lineX in bounds.left..bounds.right)
    }
}
