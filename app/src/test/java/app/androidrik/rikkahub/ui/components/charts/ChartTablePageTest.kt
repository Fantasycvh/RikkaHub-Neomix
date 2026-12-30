package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartTablePageTest {
    @Test fun pagesMatchFullExportAcrossSeriesBoundaries() {
        for (style in ChartStyle.entries) {
            val seriesCount = if (style == ChartStyle.Pie || style == ChartStyle.Donut || style == ChartStyle.Waterfall || style == ChartStyle.Histogram) 1 else 2
            val series = List(seriesCount) { i ->
                val values = List(73) { (i * 73 + it + 1).toDouble() }
                if (style == ChartStyle.Bubble) ChartSeries(points = values.map { ChartPoint(it, it, it) })
                else if (style == ChartStyle.Scatter) ChartSeries(points = values.map { ChartPoint(it, it) })
                else ChartSeries(values = values)
            }
            val model = if (style == ChartStyle.Heatmap) ChartModel(
                style, xAxis = ChartAxis(data = List(73) { "x$it" }),
                series = series.mapIndexed { i, s -> s.copy(name = "row $i") },
            ) else ChartModel(style, series = series)
            val colors = model.seriesColors()
            val names = List(seriesCount) { if (it == 0) "A" else "B" }
            val all = model.buildTableData(colors, names, "Series").rows
            assertEquals(when (style) {
                ChartStyle.Scatter, ChartStyle.Bubble -> 146
                ChartStyle.Boxplot -> 2
                ChartStyle.Histogram -> 9
                else -> 73
            }, model.tableRowCount)
            assertEquals(model.tableRowCount, all.size)
            val pages = (0 until model.tableRowCount step 50).flatMap {
                model.buildTableData(colors, names, "Series", it, 50).rows
            }
            assertEquals(all, pages)
        }
    }

    @Test fun pieStackedPercentAndDualAxisComboFormatSpecialColumns() {
        val pie = ChartModel(
            style = ChartStyle.Pie,
            xAxis = ChartAxis(title = "Lang", data = listOf("Kotlin", "Rust")),
            series = listOf(ChartSeries(name = "Users", values = listOf(75.0, 25.0))),
        )
        val pieTable = pie.buildTableData(pie.seriesColors(), listOf("Users"), "Series")
        assertEquals(listOf("Lang", "Users", "%"), pieTable.columns.map { it.title })
        assertEquals("75.0%", pieTable.rows[0][2])
        assertEquals("25.0%", pieTable.rows[1][2])

        val pct = ChartModel(
            style = ChartStyle.StackedPercentBar,
            xAxis = ChartAxis(title = "Month", data = listOf("Jan")),
            series = listOf(ChartSeries(name = "A", values = listOf(30.0)), ChartSeries(name = "B", values = listOf(70.0))),
        )
        val pctTable = pct.buildTableData(pct.seriesColors(), listOf("A", "B"), "Series")
        assertEquals(listOf("Month", "A", "A (%)", "B", "B (%)"), pctTable.columns.map { it.title })
        assertEquals("30.0%", pctTable.rows[0][2])
        assertEquals("70.0%", pctTable.rows[0][4])

        val combo = ChartModel(
            style = ChartStyle.Combo,
            xAxis = ChartAxis(title = "Day", data = listOf("D1")),
            yAxis = ChartAxis(title = "Req"),
            y2Axis = ChartAxis(title = "ms"),
            series = listOf(
                ChartSeries(name = "Count", kind = ChartSeriesKind.Bar, values = listOf(100.0)),
                ChartSeries(name = "P95", kind = ChartSeriesKind.Line, yAxisIndex = 1, values = listOf(45.0)),
            ),
        )
        val comboTable = combo.buildTableData(combo.seriesColors(), listOf("Count", "P95"), "Series", leftAxisTag = "左轴", rightAxisTag = "右轴")
        assertTrue(comboTable.columns[1].title.contains("左轴"))
        assertTrue(comboTable.columns[1].title.contains("Req"))
        assertTrue(comboTable.columns[2].title.contains("右轴"))
        assertTrue(comboTable.columns[2].title.contains("ms"))
    }
}
