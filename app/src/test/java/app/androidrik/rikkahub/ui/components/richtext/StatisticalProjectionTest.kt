package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.data.charts.*
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test

class StatisticalProjectionTest {
    private fun chart(source: String) = checkNotNull((parseMarkdown(source).blocks.single() as Table).toTableChart())

    @Test fun singleColumnIsAccessibleAndNeverReplacesRawRowsWithCounts() {
        val chart = chart("| P50 (ms) |\n|---|\n|3|\n|1|\n|3|\n|4|")
        val config = chart.sanitizeConfig(chart.defaultConfig().copy(sortOrder = TableSortOrder.DESCENDING, topN = 3, rangeStart = 2))
        val projection = chart.project(config)
        val model = checkNotNull(projection.model)
        assertEquals(ChartStyle.Histogram, model.style)
        assertEquals("P50 (ms)", model.xAxis.title)
        assertEquals(listOf(3.0, 3.0), model.series.single().values)
        assertEquals(2, model.histogramBins().single().count)
        assertEquals(listOf(1, 3), projection.projectedTable!!.sourceRows)
        assertEquals(listOf(listOf("3"), listOf("3")), projection.projectedTable.rows)
        assertEquals(ChartParseResult.Success(model), ChartModel.parse(model.asChartArguments()))
    }

    @Test fun heatmapUsesRowLabelsAndColumnNamesAfterStableSort() {
        val chart = chart("|Name|A (ms)|B (ms)|C (MB)|\n|---|---|---|---|\n|One|0|-2|1|\n|Two|3|0|2|")
        val config = chart.defaultConfig().copy(style = ChartStyle.Heatmap, yColumnIndices = setOf(1, 2),
            sortOrder = TableSortOrder.DESCENDING)
        val model = checkNotNull(chart.project(config).model)
        assertEquals(listOf("A (ms)", "B (ms)"), model.xAxis.data)
        assertEquals("ms", model.yAxis.title)
        assertEquals(listOf("Two", "One"), model.series.map { it.name })
        assertEquals(listOf(0.0, -2.0), model.series.last().values)
        assertEquals(ChartParseResult.Success(model), ChartModel.parse(model.asChartArguments()))
        assertEquals(SelectionStatus.Incompatible, chart.project(config.copy(yColumnIndices = setOf(1, 3))).status)
    }

    @Test fun heatmapRespectsFilteredRowLimitAndUnknownUnits() {
        val chart = chart("|item|a|b|\n|---|---|---|\n" + (1..20).joinToString("\n") { "|r$it|$it|$it|" })
        val config = chart.defaultConfig().copy(style = ChartStyle.Heatmap, yColumnIndices = setOf(1, 2))
        assertEquals(SelectionStatus.Incompatible, chart.project(config).status)
        assertEquals(SelectionStatus.ConfirmUnits, chart.project(config.copy(topN = 10)).status)
        assertEquals(10, chart.project(config.copy(topN = 10, unitsConfirmed = true)).model!!.series.size)
    }

    @Test fun customEdgesAreValidatedAndEditingDoesNotChangeSource() {
        val chart = chart("| V |\n|---|\n|0|\n|1|\n|1|\n|2|\n|3|")
        val values = chart.columns.first().values
        val edges = checkNotNull(parseHistogramEdges("0，1, 2, 3", values))
        for (bad in listOf("0", "0,1,2", "0,0,3", "0,,3", "1e-500,3", "0,NaN,3")) {
            assertNull(parseHistogramEdges(bad, values))
        }
        val config = chart.sanitizeConfig(chart.defaultConfig().copy(binEdges = edges))
        assertEquals(listOf(1, 2, 2), chart.project(config).model!!.histogramBins().map { it.count })
        val outside = chart.project(config.copy(binEdges = listOf(1.0, 2.0)))
        assertEquals(SelectionStatus.Incompatible, outside.status)
        assertEquals(5, outside.projectedTable!!.rows.size)
    }

    @Test fun histogramCanUseTheFormerAxisAsASample() {
        val chart = chart("|X|Y|\n|---|---|\n|2|7|\n|3|8|")
        val config = chart.sanitizeConfig(chart.defaultConfig().copy(style = ChartStyle.Histogram, yColumnIndices = setOf(0)))
        assertEquals(listOf(2.0, 3.0), chart.project(config).model!!.series.single().values)
        assertEquals(1, config.xColumnIndex)
    }
}
