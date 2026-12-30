package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.*
import app.androidrik.rikkahub.ui.components.richtext.*
import app.androidrik.rikkahub.ui.pages.chat.renderChartExport
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class BoxPlotTest {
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

    @Test fun sortedOutliersKeepSourceRowsAcrossEveryRenderer() {
        val data = table("| ms |\n|---|\n|1|\n|2|\n|3|\n|4|\n|100|")
        val cfg = data.sanitizeConfig(data.defaultConfig().copy(style = ChartStyle.Boxplot, sortOrder = TableSortOrder.DESCENDING))
        val model = checkNotNull(data.project(cfg).model)
        val summary = model.series.single().boxSummary()
        assertEquals(listOf("1", "2", "3", "4", "4"), summary.fields())
        assertEquals(0, summary.outliers.single().index)
        assertEquals("#5: 100", verified(model).rows.single().last())
        assertTrue("#5 · 100" in exportChartToSvg(model))
        assertTrue("#5 · 100" in model.statisticalScene(300f, 120f).hit(290f, 47f)?.readout.orEmpty())
    }

    @Test fun interpolationUnequalGroupsAndMalformedIndices() {
        val spec = parse("""{"style":"boxplot","series":[{"values":[1,3]},{"values":[7]}]}""")
        assertEquals(listOf("1", "1.5", "2", "2.5", "3"), verified(spec).rows.first().drop(2).take(5))
        assertEquals("#2", filterVisibleSeries(spec, setOf(0)).first.series.single().name)
        assertEquals(7.0, filterVisibleSeries(spec, setOf(0)).first.series.single().boxSummary().q1, 0.0)
        for (rows in listOf("[1]", "[2,2]", "[1,0]")) {
            assertTrue(ChartModel.parse("""{"style":"boxplot","series":[{"values":[2,3],"source_rows":$rows}]}""") is ChartParseResult.Failure)
        }
        val data = table("| s | ms |\n|---|---|\n|1|20|")
        assertNull(data.project(TableChartConfig(ChartStyle.Boxplot, -1, setOf(0, 1))).model)
    }
}
