package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.*
import app.androidrik.rikkahub.ui.components.richtext.*
import app.androidrik.rikkahub.ui.pages.chat.renderChartExport
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class BubbleTest {
    private fun table(md: String) = checkNotNull((parseMarkdown(md).blocks.single() as Table).toTableChart())
    private fun parse(raw: String) = (ChartModel.parse(raw) as ChartParseResult.Success).model
    private fun verified(spec: ChartModel): ChartTableData {
        val raw = spec.asChartArguments().toString()
        assertEquals(spec, parse(raw))
        val svg = exportChartToSvg(spec)
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream())
        val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Data") { "Series $it" }
        val html = renderChartExport(raw, labels, true) { error("unexpected script") }
        assertTrue("<svg" in html && "<table>" in html && "<script" !in html)
        return spec.buildTableData(spec.seriesColors(), spec.series.map { it.name ?: "Series" }, "Series")
    }

    @Test fun areaAndOverlapsUseStableScaleAndRetainZero() {
        val model = parse("""{"style":"bubble","series":[{"points":[{"x":1,"y":2,"size":4}]},{"points":[{"x":1,"y":2,"size":1},{"x":1,"y":2,"size":0}]}]}""")
        assertEquals("0", verified(model).rows.last().last())
        val scene = model.statisticalScene(280f, 210f)
        val (big, small) = scene.rects.filter { it.readout != null }
        assertEquals(big.width, small.width * 2, 0f)
        val x = big.x + big.width / 2
        val y = big.y + big.height / 2
        assertEquals(small, scene.hit(x, y))
        assertEquals(big, scene.hit(x, y, small))
        val filtered = filterVisibleSeries(model, setOf(0)).first
        assertEquals("#2", filtered.series.single().name)
        assertEquals(small.width, filtered.statisticalScene(280f, 210f).rects.single { it.readout != null }.width, 0f)
    }

    @Test fun independentUnitsAndSourceRowsSurviveSorting() {
        val data = table("| ms | % | kg |\n|---|---|---|\n|2|4|5|\n|1|6|7|")
        val cfg = data.sanitizeConfig(data.defaultConfig().copy(style = ChartStyle.Bubble, sortOrder = TableSortOrder.DESCENDING))
        val spec = checkNotNull(data.project(cfg).model)
        assertEquals("kg", spec.sizeTitle)
        assertEquals(listOf("2", "1", "6", "7"), verified(spec).rows.first().drop(1))
        assertNull(data.project(cfg.copy(sizeColumnIndex = 0)).model)
        for (extra in listOf("", ""","size":-1""", ""","size":null""")) {
            assertTrue(ChartModel.parse("""{"style":"bubble","series":[{"points":[{"x":1,"y":1$extra}]}]}""") is ChartParseResult.Failure)
        }
        assertTrue(ChartModel.parse("""{"style":"scatter","series":[{"points":[{"x":1,"y":1,"size":2}]}]}""") is ChartParseResult.Failure)
    }
}
