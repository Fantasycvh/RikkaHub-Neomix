package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartPoint
import app.androidrik.rikkahub.data.charts.ChartSeries
import app.androidrik.rikkahub.data.charts.ChartStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartTablePageTest {
    @Test fun pagesMatchFullExportAcrossSeriesBoundaries() {
        for (style in ChartStyle.entries) {
            val series = List(2) { i ->
                val values = List(73) { (i * 73 + it).toDouble() }
                if (style == ChartStyle.Scatter) ChartSeries(points = values.map { ChartPoint(it, it) })
                else ChartSeries(values = values)
            }
            val model = ChartModel(style, series = series)
            val colors = model.seriesColors()
            val names = listOf("A", "B")
            val all = model.buildTableData(colors, names, "Series").rows
            assertEquals(if (style == ChartStyle.Scatter) 146 else 73, model.tableRowCount)
            assertEquals(model.tableRowCount, all.size)
            val pages = (0 until model.tableRowCount step 50).flatMap {
                model.buildTableData(colors, names, "Series", it, 50).rows
            }
            assertEquals(all, pages)
        }
    }
}
