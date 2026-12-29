package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.data.charts.ChartStyle
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test

class MarkdownTableChartTest {
    private fun table(a: String, b: String) = parseMarkdown(
        "| Month | Sales | Ratio | Note |\n|---|---|---|---|\n| Feb | $a | 6.2% | ok |\n| Jan | $b | −1％ | n/a |"
    ).blocks.single() as Table

    @Test fun unitsAndSourceStayIntact() {
        val table = table("**1,234.50**", "-2e2")
        val original = table.source
        val chart = checkNotNull(table.toTableChart())
        assertEquals(listOf("Feb", "Jan"), chart.axis.data)
        assertEquals(listOf(1234.5, -200.0), chart.columns.first().values)
        assertEquals(listOf(6.2, -1.0), chart.columns.last().values)
        assertEquals("%", chart.chart(ChartStyle.Bar, listOf(chart.columns.last()))!!.yAxis.title)
        assertEquals(1, chart.skipped)
        assertNull(chart.chart(ChartStyle.Area, chart.columns))
        assertEquals(original, table.source)
    }

    @Test fun omissionsAndOverflowNeverBecomeZero() {
        for (invalid in listOf("", "-", "1,2", "NaN", "1e301", "1e-600", "1%", "4 kg")) {
            assertEquals(invalid, listOf("Ratio"), table(invalid, "2").toTableChart()!!.columns.map { it.name })
        }
        val source = table("1", "2")
        val hidden = TableCell(listOf(MarkdownInline.Spoiler(listOf(MarkdownInline.Text("private")))))
        assertNull(source.copy(rows = listOf(listOf(hidden) + source.rows.first().drop(1))).toTableChart())
        assertNull(source.copy(rows = List(2001) { source.rows.first() }).toTableChart())
        assertNull(source.copy(rows = listOf(source.rows.first().dropLast(1))).toTableChart())
    }

    @Test fun multipleSeriesAndStackLimit() {
        val chart = checkNotNull(parseMarkdown("|t|A|B|\n|-|-|-|\n|x|1e300|1e300|").blocks
            .filterIsInstance<Table>().single().toTableChart())
        assertNull(chart.chart(ChartStyle.Line, chart.columns))
        assertEquals(2, chart.chart(ChartStyle.Line, chart.columns, unitsConfirmed = true)!!.series.size)
        assertNull(chart.chart(ChartStyle.StackedBar, chart.columns, unitsConfirmed = true))
    }

    @Test fun unitSelectionNeverConvertsOrGuesses() {
        val data = checkNotNull(parseMarkdown(
            "|x|A (ms)|B（毫秒）|C MB|D|E (token/s)|F (s)|\n|-|-|-|-|-|-|-|\n|x|1|2|3|4|5|6|"
        ).blocks.filterIsInstance<Table>().single().toTableChart())
        val cols = data.columns
        assertEquals("ms", data.chart(ChartStyle.StackedBar, cols.take(2))!!.yAxis.title)
        cols.drop(2).forEach { other ->
            for (style in ChartStyle.entries) assertNull(data.chart(style, listOf(cols.first(), other), true, true))
        }
        assertEquals(ColumnUnit.Unknown, headerUnit("Items"))
        assertEquals(ColumnUnit.Unknown, headerUnit("Time (ms"))
        assertEquals(ColumnUnit.Unknown, headerUnit("Bandwidth (Mb)"))
        assertEquals(ColumnUnit.Known("s"), headerUnit("延迟（秒）"))
        assertEquals(ColumnUnit.Known("token/s"), headerUnit("Speed tokens/s"))
        assertEquals(ColumnUnit.Percent, headerUnit("Rate (%)"))
        assertNull(data.chart(ChartStyle.StackedBar, cols.take(1)))
    }

    @Test fun stackedPercentRequiresExplicitConfirmationAndFlagsInvalidTotals() {
        val data = table("96%", "2%").toTableChart()!!
        assertTrue(data.columns.invalidComposition())
        assertNotNull(data.chart(ChartStyle.Line, data.columns))
        assertNull(data.chart(ChartStyle.StackedBar, data.columns, unitsConfirmed = true))
        assertNotNull(data.chart(ChartStyle.StackedBar, data.columns, percentConfirmed = true))
        assertFalse(data.columns.map { it.copy(values = listOf(50.0)) }.invalidComposition())
    }
}
