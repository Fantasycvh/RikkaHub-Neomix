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
        assertEquals("%", chart.chart(ChartStyle.Bar, chart.columns.last())!!.yAxis.title)
        assertEquals(1, chart.skipped)
        assertFalse(chart.canCombine)
        assertNull(chart.chart(ChartStyle.Area, null))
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
        assertTrue(chart.canCombine)
        assertEquals(2, chart.chart(ChartStyle.Line, null)!!.series.size)
        assertNull(chart.chart(ChartStyle.StackedBar, null))
    }
}
