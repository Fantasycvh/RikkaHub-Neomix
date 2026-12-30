package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.*
import app.androidrik.rikkahub.ui.pages.chat.renderChartExport
import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class StatisticalSceneTest {
    private val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Data") { "Series $it" }
    private val matrix = ChartModel(ChartStyle.Heatmap, xAxis = ChartAxis(data = listOf("Mon", "Tue")),
        yAxis = ChartAxis(title = "ms"), series = listOf(
            ChartSeries("X", values = listOf(-1.0, 0.0)), ChartSeries("Y", values = listOf(0.0, 4.0))))
    private val histogram = ChartModel(ChartStyle.Histogram, series = listOf(ChartSeries(values = listOf(0.0, 1.0, 1.0, 2.0, 3.0))),
        binEdges = listOf(0.0, 1.0, 2.0, 3.0))

    @Test fun colorsAndHitsFollowReorderedRowsAndZeroIsNeutral() {
        val scene = matrix.statisticalScene(300f, 180f)
        val swapped = matrix.copy(series = matrix.series.reversed()).statisticalScene(300f, 180f)
        val cell = checkNotNull(scene.hit(120f, 44f))
        assertEquals("X · Mon · -1 · ms", cell.readout)
        assertEquals(cell.readout, swapped.hit(120f, 106f)?.readout)
        assertEquals(cell.rgb, swapped.hit(120f, 106f)?.rgb)
        assertEquals(scene.hit(265f, 44f)?.rgb, scene.hit(120f, 106f)?.rgb)
        assertNull(scene.hit(20f, 20f))
        assertEquals(0.5, HeatScale(-1.0, 4.0).fraction(0.0), 0.0)
        assertEquals(0.5, HeatScale(7.0, 7.0).fraction(7.0), 0.0)
    }

    @Test fun countsMatchAcrossTapTableAndStandaloneSvg() {
        val scene = histogram.statisticalScene(342f, 210f)
        val edges = scene.labels.filter { it.y == 198f }
        assertEquals(listOf("0", "1", "2", "3"), edges.map { it.text })
        assertEquals(listOf(36f, 136f, 236f, 336f), edges.map { it.x })
        assertEquals("[1, 2) · n=2 · 40.0%", scene.hit(180f, 80f)?.readout)
        val data = histogram.buildTableData(histogram.seriesColors(), listOf("Samples"), "series")
        assertEquals(listOf("[1, 2)", "2", "40.0%"), data.rows[1])
        val svg = exportChartToSvg(histogram)
        assertTrue(svg.contains("[1, 2) · n=2 · 40.0%"))
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream())
    }

    @Test fun scriptFreeHtmlAndNativeRoutingNeverLoadChartJs() {
        for (spec in listOf(matrix, histogram)) {
            val raw = spec.copy(title = "</text><script>bad()</script>").asChartArguments().toString()
            val prepared = prepareChart(raw, labels, "test") { error("unexpected chart engine") }
            assertNull(prepared.body)
            assertNotNull(prepared.model)
            for (enabled in listOf(false, true)) {
                val html = renderChartExport(raw, labels, enabled) { error("unexpected library") }
                assertTrue(html.contains("<svg"))
                assertTrue(html.contains("<table>"))
                assertTrue(html.contains("&lt;script&gt;"))
                assertFalse(html.contains("<script"))
            }
        }
    }
}
