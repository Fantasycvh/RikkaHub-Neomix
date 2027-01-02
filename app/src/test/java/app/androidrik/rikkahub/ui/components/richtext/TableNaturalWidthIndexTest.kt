package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import app.androidrik.rikkahub.ui.components.table.TableLayoutCache
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TableNaturalWidthIndexTest {
    private fun plain(text: String) = TableCell(listOf(MarkdownInline.Text(text)))

    @Test
    fun deduplicatesRepeatedPlainStringsAndShortCircuitsSaturatedColumns() {
        var measureCalls = 0
        val index = TableNaturalWidthIndex(
            columnCount = 3,
            stats = null,
            showDataView = false,
        ) { text ->
            measureCalls++
            text.lines().maxOfOrNull { it.length * 10 } ?: 0
        }
        val baseRows = List(100) { r ->
            listOf(
                plain(if (r == 88) "very-wide-offscreen-key" else "short"),
                plain("same"),
                plain("x".repeat(40)),
            )
        }
        val table = MarkdownBlock.Table(
            header = listOf(plain("K"), plain("S"), plain("Desc")),
            rows = baseRows,
        )
        index.update(table)
        // Unique plain texts across all 300 cells: "short", "very-wide-offscreen-key", "same", "x"*40 -> 4 calls.
        assertEquals(4, measureCalls)
        assertFalse(index.requiresFullComposition)

        // Column 0 is not saturated (current 60 < max 400): returns only the single widest offscreen row 88.
        assertArrayEquals(intArrayOf(88), index.candidateRowsForColumn(0, currentNaturalWidthPx = 60, maxWidthPx = 400, horizontalPaddingPx = 8))
        // Column 0 saturated at maxWidthPx -> 0 candidates.
        assertArrayEquals(intArrayOf(), index.candidateRowsForColumn(0, currentNaturalWidthPx = 400, maxWidthPx = 400, horizontalPaddingPx = 8))
        // Column 1 max plain width is 40px + 8px pad + 4px margin = 52px <= current 80px -> 0 candidates.
        assertArrayEquals(intArrayOf(), index.candidateRowsForColumn(1, currentNaturalWidthPx = 80, maxWidthPx = 400, horizontalPaddingPx = 8))

        // Streaming append of 2 rows with 1 new string only measures the 1 new string.
        val appended = table.copy(
            rows = baseRows + listOf(
                listOf(plain("short"), plain("same"), plain("x".repeat(40))),
                listOf(plain("even-wider-appended-cell-value"), plain("same"), plain("x".repeat(40))),
            ),
        )
        index.update(appended)
        assertEquals(5, measureCalls)
        assertArrayEquals(intArrayOf(101), index.candidateRowsForColumn(0, currentNaturalWidthPx = 60, maxWidthPx = 500, horizontalPaddingPx = 8))
    }

    @Test
    fun includesUniqueRichCellsExtremaBadgesAndFlagsFootnotesForFullComposition() {
        val boldA = TableCell(listOf(MarkdownInline.Styled(SpanStyle(fontWeight = FontWeight.Bold), listOf(MarkdownInline.Text("A")))))
        val boldB = TableCell(listOf(MarkdownInline.Styled(SpanStyle(fontWeight = FontWeight.Bold), listOf(MarkdownInline.Text("B")))))
        val rows = listOf(
            listOf(boldA, plain("10")),
            listOf(boldA, plain("50")),
            listOf(boldB, plain("20")),
        )
        val table = MarkdownBlock.Table(header = listOf(plain("Name"), plain("Val")), rows = rows)
        val stats = requireNotNull(table.computeTableDataViewStats())
        val index = TableNaturalWidthIndex(
            columnCount = 2,
            stats = stats,
            showDataView = true,
        ) { it.length * 10 }.update(table)

        // Column 0 deduplicates boldA (rows 0 and 1) and boldB (row 2) -> representatives [0, 2].
        assertArrayEquals(intArrayOf(0, 2), index.candidateRowsForColumn(0, currentNaturalWidthPx = 10, maxWidthPx = 500, horizontalPaddingPx = 8))
        // Column 1 has min at row 0 (extrema badge), max at row 1 (extrema badge), plain "20" at row 2.
        val col1Candidates = index.candidateRowsForColumn(1, currentNaturalWidthPx = 10, maxWidthPx = 500, horizontalPaddingPx = 8)
        assertTrue(0 in col1Candidates)
        assertTrue(1 in col1Candidates)
        assertFalse(index.requiresFullComposition)

        // Footnote reference disables row windowing so BringIntoViewRequester remains attached.
        val footnoteCell = TableCell(listOf(MarkdownInline.FootnoteRef("1", 1)))
        val withNote = table.copy(rows = rows + listOf(listOf(footnoteCell, plain("30"))))
        index.update(withNote)
        assertTrue(index.requiresFullComposition)
    }

    @Test
    fun estimatesOffscreenHeightsUsingOracleForRepeatedAndWrappedCells() {
        val rows = listOf(
            listOf(plain("short"), plain("long text that wraps across lines")),
            listOf(plain("short"), plain("long text that wraps across lines")),
            listOf(plain("a"), plain("b")),
        )
        val table = MarkdownBlock.Table(header = listOf(plain("H1"), plain("H2")), rows = rows)
        val index = TableNaturalWidthIndex(2, null, false) { it.length * 10 }.update(table)
        val cache = TableLayoutCache()
        cache.configure(2, 16, 16, intArrayOf(80, 80), intArrayOf(200, 200), 400, true, "s")
        cache.recordCellHeightOracle(1, 200, index.cellHeightKey(0, 1), 132)
        cache.recordMeasuredRowHeight(2, 44, singleLineRow = true)

        // Row 1 shares identical text with row 0 -> oracle supplies exact 132px height.
        val h1 = index.estimateRowHeight(1, intArrayOf(100, 200), 16, 16, 48, 24, cache)
        assertEquals(132, h1)
        // Row 2 has only single-line cells -> oracle supplies exact single-line 44px height.
        val h2 = index.estimateRowHeight(2, intArrayOf(100, 200), 16, 16, 48, 24, cache)
        assertEquals(44, h2)
    }
}
