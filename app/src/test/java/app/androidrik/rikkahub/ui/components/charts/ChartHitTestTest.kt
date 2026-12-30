package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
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
        assertNull(hitTestChartTap(bar, names, bounds, 340f, 22f, 1f))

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

    @Test
    fun `hitTestChartTap and crosshair support hbar, pie, donut, stacked_percent_bar, radar and dual-axis combo`() {
        val hbar = ChartModel(
            style = ChartStyle.HorizontalBar,
            xAxis = ChartAxis(data = listOf("Alpha", "Beta", "Gamma")),
            series = listOf(ChartSeries(name = "Score", values = listOf(20.0, 80.0, 50.0))),
        )
        val hHit = hitTestChartTap(hbar, listOf("Score"), bounds, tapX = 240f, tapY = 120f, density = 1f)
        assertNotNull(hHit)
        assertEquals(1, hHit!!.categoryIndex)
        assertEquals("Beta", hHit.categoryLabel)
        assertNull(hitTestChartTap(hbar, listOf("Score"), bounds, 344f, 52f, 1f))
        val hCross = hitTestChartCrosshair(hbar, listOf("Score"), bounds, xPx = 200f, yPx = 120f)
        assertNotNull(hCross)
        assertEquals("Beta", hCross!!.categoryLabel)

        val donut = ChartModel(
            style = ChartStyle.Donut,
            xAxis = ChartAxis(data = listOf("Cloud", "Edge")),
            series = listOf(ChartSeries(name = "Share", values = listOf(75.0, 25.0))),
        )
        // Center hole on donut returns null; ring right quadrant hits slice 0 ("Cloud").
        val cx = (bounds.left + bounds.right) / 2f
        val cy = (bounds.top + bounds.bottom) / 2f
        assertNull(hitTestChartTap(donut, listOf("Share"), bounds, tapX = cx, tapY = cy, density = 1f))
        val sliceHit = hitTestChartTap(donut, listOf("Share"), bounds, tapX = cx + 65f, tapY = cy, density = 1f)
        assertNotNull(sliceHit)
        assertEquals(0, sliceHit!!.categoryIndex)
        assertTrue(sliceHit.valueText.contains("75.0%"))
        assertNull(hitTestChartCrosshair(donut, listOf("Share"), bounds, xPx = cx, yPx = cy))

        val pctBar = ChartModel(
            style = ChartStyle.StackedPercentBar,
            xAxis = ChartAxis(data = listOf("Q1", "Q2")),
            series = listOf(
                ChartSeries(name = "A", values = listOf(30.0, 80.0)),
                ChartSeries(name = "B", values = listOf(70.0, 20.0)),
            ),
        )
        val pctHit = hitTestChartTap(pctBar, listOf("A", "B"), bounds, tapX = 120f, tapY = 200f, density = 1f)
        assertNotNull(pctHit)
        assertTrue(pctHit!!.valueText.contains("%"))
        assertEquals("100", pctHit.totalText)
        assertNull(hitTestChartTap(pctBar, listOf("A", "B"), bounds, 194f, 120f, 1f))

        val radar = ChartModel(
            style = ChartStyle.Radar,
            xAxis = ChartAxis(data = listOf("Speed", "Cost", "Quality", "Safety")),
            yAxis = ChartAxis(max = 100.0),
            series = listOf(ChartSeries(name = "M1", values = listOf(80.0, 60.0, 90.0, 70.0))),
        )
        val radarHit = hitTestChartTap(radar, listOf("M1"), bounds, tapX = cx, tapY = cy - 45f, density = 1f)
        assertNotNull(radarHit)
        assertEquals(0, radarHit!!.categoryIndex)
        val radarCross = hitTestChartCrosshair(radar, listOf("M1"), bounds, xPx = cx + 40f, yPx = cy)
        assertNotNull(radarCross)
        assertEquals(1, radarCross!!.categoryIndex)

        val combo = ChartModel(
            style = ChartStyle.Combo,
            xAxis = ChartAxis(data = listOf("Mon", "Tue", "Wed")),
            yAxis = ChartAxis(title = "Req"),
            y2Axis = ChartAxis(title = "ms", format = ".0f"),
            series = listOf(
                ChartSeries(name = "Req", kind = ChartSeriesKind.Bar, values = listOf(100.0, 200.0, 150.0)),
                ChartSeries(name = "P95", kind = ChartSeriesKind.Line, yAxisIndex = 1, values = listOf(20.0, 50.0, 35.0)),
            ),
        )
        val comboTap = hitTestChartTap(combo, listOf("Req", "P95"), bounds, tapX = 200f, tapY = 40f, density = 1f)
        assertNotNull(comboTap)
        assertEquals(1, comboTap!!.categoryIndex)
        val comboCross = hitTestChartCrosshair(combo, listOf("Req", "P95"), bounds, xPx = 200f)
        assertNotNull(comboCross)
        assertEquals(listOf("200", "50"), comboCross!!.entries.map { it.valueText })
    }

    @Test fun hiddenImplicitComboNeverReassignsTheFirstRemainingLineToBars() {
        val combo = ChartModel(ChartStyle.Combo, yAxis = ChartAxis(title = "Requests"),
            y2Axis = ChartAxis(title = "Latency"),
            series = listOf(ChartSeries(values = listOf(4.0)), ChartSeries(values = listOf(90.0), yAxisIndex = 1)))
        val rightOnly = filterVisibleSeries(combo, setOf(0)).first
        assertEquals(ChartSeriesKind.Line, rightOnly.series.single().kind)
        assertNull(rightOnly.yAxis.title)
        assertTrue("Requests" !in exportChartToSvg(rightOnly))
        assertNull(filterVisibleSeries(combo, setOf(1)).first.y2Axis)
    }

    @Test fun scatterCrosshairUsesNearestXAndDoesNotMergeNearbyDistinctValues() {
        val model = ChartModel(ChartStyle.Scatter, xAxis = ChartAxis(min = 0.0, max = 100.0),
            yAxis = ChartAxis(min = 0.0, max = 100.0), series = listOf(
                ChartSeries(points = listOf(ChartPoint(20.0, 95.0), ChartPoint(20.0, 80.0), ChartPoint(40.0, 0.0))),
                ChartSeries(points = listOf(ChartPoint(20.01, 1.0)))))
        val hit = checkNotNull(hitTestChartCrosshair(model, listOf("A","B"), bounds, 110f, 220f))
        assertEquals("A", hit.entries.single().name)
        assertEquals("80 … 95 (n=2)", hit.entries.single().valueText)
    }

    @Test fun pieTapSkipsZeroAndComboTapRecognizesBarInterior() {
        val pie = ChartModel(ChartStyle.Pie, series = listOf(ChartSeries(values = listOf(0.0, 1.0))))
        assertEquals(1, hitTestChartTap(pie, listOf("P"), bounds, 200f, 70f)?.categoryIndex)
        val combo = ChartModel(ChartStyle.Combo, series = listOf(
            ChartSeries(values = listOf(100.0)), ChartSeries(values = listOf(20.0))))
        assertEquals(0, hitTestChartTap(combo, listOf("A","B"), bounds, 200f, 201f, 1f)?.seriesIndex)
        assertNull(hitTestChartTap(combo, listOf("A","B"), bounds, 70f, 151f, 1f))
    }
}
