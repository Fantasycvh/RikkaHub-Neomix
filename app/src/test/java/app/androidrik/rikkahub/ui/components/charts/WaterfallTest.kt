package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.*
import app.androidrik.rikkahub.ui.components.richtext.*
import app.androidrik.rikkahub.ui.pages.chat.renderChartExport
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class WaterfallTest {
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

    @Test fun orderedSlicesUseThePriorBalanceAndNeverDoubleCountCheckpoints() {
        val data = table("|Label|USD|Role|\n|---|---|---|\n|Total|100|delta|\n|B|-30|delta|\n|C|70|subtotal|\n|D|20|delta|\n|E|90|total|")
        val cfg = data.defaultConfig().copy(style = ChartStyle.Waterfall, roleColumnIndex = 2,
            sortOrder = TableSortOrder.ASCENDING, topN = 1, rangeStart = 2)
        val model = checkNotNull(data.project(cfg).model)
        assertEquals(100.0, model.opening, 0.0)
        assertEquals(listOf(70.0, 70.0, 90.0, 90.0), model.waterfallSteps()!!.map { it.after })
        assertEquals("2", verified(model).rows.first().first())
        assertTrue("100 → 70" in exportChartToSvg(model))
        assertNull(data.sanitizeConfig(cfg).topN)
        assertEquals(TableSortOrder.ORIGINAL, data.sanitizeConfig(cfg).sortOrder)
    }

    @Test fun crossZeroDecimalAndOverflow() {
        val spec = parse("""{"style":"waterfall","series":[{"values":[100,-30,20]}]}""")
        assertEquals("90", verified(spec).rows.last().last())
        val decimal = parse("""{"style":"waterfall","roles":["delta","delta","total","delta"],"series":[{"values":[0.1,0.2,0.3,-1]}]}""")
        assertEquals("-0.7", verified(decimal).rows.last().last())
        assertEquals(3, decimal.statisticalScene(280f, 210f).rects.filter { it.readout != null }.map { it.rgb }.distinct().size)
        for (bad in listOf(
            """{"style":"waterfall","series":[{"values":[1e300,1]}]}""",
            """{"style":"waterfall","roles":["delta","total"],"series":[{"values":[5,4]}]}""",
            """{"style":"waterfall","roles":["other"],"series":[{"values":[5]}]}""",
            """{"style":"bar","opening":0,"series":[{"values":[1]}]}""",
        )) assertTrue(ChartModel.parse(bad) is ChartParseResult.Failure)
    }
}
