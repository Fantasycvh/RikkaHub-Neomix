package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test

class TableDataOverlayTest {
    private fun parseTable(markdown: String): Table =
        parseMarkdown(markdown).blocks.filterIsInstance<Table>().single()

    @Test
    fun positiveColumnNormalizesFromZeroAndMarksExtrema() {
        val table = parseTable(
            """
            | Model | Score | Note |
            |---|---:|---|
            | Alpha | 25 | fast |
            | Beta | 100 | best |
            | Gamma | 50 | mid |
            """.trimIndent(),
        )

        val stats = checkNotNull(table.computeTableDataViewStats())
        assertNull(stats.cellAt(0, 0))
        assertNull(stats.cellAt(0, 2))

        val col = checkNotNull(stats.columnsByIndex[1])
        assertTrue(col.hasDistinctExtrema)
        assertEquals(25.0, col.min, 1e-6)
        assertEquals(100.0, col.max, 1e-6)

        val c0 = col.cells[0]
        assertEquals(0f, c0.barStartFraction, 1e-5f)
        assertEquals(0.25f, c0.barEndFraction, 1e-5f)
        assertFalse(c0.isNegative)
        assertFalse(c0.hasMixedSign)
        assertFalse(c0.isMax)
        assertTrue(c0.isMin)

        val c1 = col.cells[1]
        assertEquals(0f, c1.barStartFraction, 1e-5f)
        assertEquals(1f, c1.barEndFraction, 1e-5f)
        assertTrue(c1.isMax)
        assertFalse(c1.isMin)

        val c2 = col.cells[2]
        assertEquals(0f, c2.barStartFraction, 1e-5f)
        assertEquals(0.5f, c2.barEndFraction, 1e-5f)
        assertFalse(c2.isMax)
        assertFalse(c2.isMin)
    }

    @Test
    fun negativeAndMixedSignColumnsUseZeroBaseline() {
        val negTable = parseTable(
            """
            | Metric | Delta |
            |---|---:|
            | A | -40 |
            | B | -10 |
            """.trimIndent(),
        )
        val negCol = checkNotNull(negTable.computeTableDataViewStats()!!.columnsByIndex[1])
        assertTrue(negCol.hasDistinctExtrema)
        assertEquals(1f, negCol.cells[0].zeroFraction, 1e-5f)
        assertEquals(0f, negCol.cells[0].barStartFraction, 1e-5f)
        assertEquals(1f, negCol.cells[0].barEndFraction, 1e-5f)
        assertTrue(negCol.cells[0].isNegative)
        assertFalse(negCol.cells[0].hasMixedSign)
        assertTrue(negCol.cells[0].isMin)
        assertEquals(0.75f, negCol.cells[1].barStartFraction, 1e-5f)
        assertEquals(1f, negCol.cells[1].barEndFraction, 1e-5f)
        assertTrue(negCol.cells[1].isMax)

        val mixedTable = parseTable(
            """
            | Item | Change |
            |---|---:|
            | Drop | -25 |
            | Flat | 0 |
            | Gain | 75 |
            """.trimIndent(),
        )
        val mixedCol = checkNotNull(mixedTable.computeTableDataViewStats()!!.columnsByIndex[1])
        assertTrue(mixedCol.cells.all { it.hasMixedSign })
        assertEquals(0.25f, mixedCol.cells[0].zeroFraction, 1e-5f)
        assertEquals(0f, mixedCol.cells[0].barStartFraction, 1e-5f)
        assertEquals(0.25f, mixedCol.cells[0].barEndFraction, 1e-5f)
        assertTrue(mixedCol.cells[0].isNegative)
        assertTrue(mixedCol.cells[0].isMin)

        assertEquals(0.25f, mixedCol.cells[1].barStartFraction, 1e-5f)
        assertEquals(0.25f, mixedCol.cells[1].barEndFraction, 1e-5f)
        assertFalse(mixedCol.cells[1].isNegative)
        assertFalse(mixedCol.cells[1].isMax)
        assertFalse(mixedCol.cells[1].isMin)

        assertEquals(0.25f, mixedCol.cells[2].barStartFraction, 1e-5f)
        assertEquals(1f, mixedCol.cells[2].barEndFraction, 1e-5f)
        assertFalse(mixedCol.cells[2].isNegative)
        assertTrue(mixedCol.cells[2].isMax)
    }

    @Test
    fun equalValuesSingleRowNonNumericAndSpoilerSkipExtremaOrReturnNull() {
        val equalTable = parseTable(
            """
            | Name | Latency |
            |---|---|
            | X | 12 |
            | Y | 12 |
            """.trimIndent(),
        )
        val equalCol = checkNotNull(equalTable.computeTableDataViewStats()!!.columnsByIndex[1])
        assertFalse(equalCol.hasDistinctExtrema)
        assertTrue(equalCol.cells.none { it.isMax || it.isMin })

        val singleRow = parseTable(
            """
            | Name | Latency |
            |---|---|
            | Solo | 42 |
            """.trimIndent(),
        )
        val soloCol = checkNotNull(singleRow.computeTableDataViewStats()!!.columnsByIndex[1])
        assertFalse(soloCol.hasDistinctExtrema)
        assertTrue(soloCol.cells.none { it.isMax || it.isMin })

        val textOnly = parseTable(
            """
            | Feature | Status |
            |---|---|
            | Dark Mode | Supported |
            | Export | Supported |
            """.trimIndent(),
        )
        assertNull(textOnly.computeTableDataViewStats())

        val base = equalTable
        val spoilerCell = TableCell(listOf(MarkdownInline.Spoiler(listOf(MarkdownInline.Text("secret")))))
        val withSpoiler = base.copy(rows = listOf(listOf(spoilerCell, base.rows[0][1]), base.rows[1]))
        assertNull(withSpoiler.computeTableDataViewStats())
    }
}
