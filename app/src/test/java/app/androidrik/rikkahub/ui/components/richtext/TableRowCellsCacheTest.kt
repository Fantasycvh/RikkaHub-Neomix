package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.ui.components.table.PaddedTableCells
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class TableRowCellsCacheTest {
    private fun cell(text: String) = TableCell(listOf(MarkdownInline.Text(text)))
    private fun rows(vararg values: String) = values.map { listOf(cell(it), cell("${it}_b")) }

    @Test fun `cache keeps unchanged cell lambdas but replaces edits and realigned cells`() {
        val cache = TableRowCellsCache(columnCount = 2, stats = null, showDataView = false)
        val table = MarkdownBlock.Table(header = rows("head").single(), rows = rows("a", "b"))
        val first = cache.update(table)
        assertSame(first, cache.update(table.copy(rows = rows("a", "b"))))
        val more = cache.update(table.copy(rows = rows("a", "b", "c")))
        assertSame(first[1][1], more[1][1])
        val slots = PaddedTableCells(4.dp)
        val original = slots.slot(0, first[1][1])
        assertSame(original, slots.slot(0, more[1][1]))
        val edited = cache.update(table.copy(rows = rows("a", "x")))
        assertEquals(2, edited.size)
        assertSame(first[0], edited[0])
        assertNotSame(first[1][0], edited[1][0])
        val replacement = slots.slot(0, edited[1][1])
        assertNotSame(original, replacement)
        slots.trim(0)
        assertNotSame(replacement, slots.slot(0, edited[1][1]))
        val aligned = cache.update(table.copy(alignments = listOf(TextAlign.End)))
        assertNotSame(first[0][0], aligned[0][0])
        assertEquals(0, cache.update(table.copy(rows = emptyList())).size)
    }

    @Test fun `append reuses the complete settled prefix`() {
        val old = rows("a", "b", "c")
        val new = rows("a", "b", "c", "d")
        assertEquals(3, tableRowPrefix(old, new))
        assertEquals(old.size, tableRowPrefix(old, old))
    }

    @Test fun `replacement insertion or truncation stops at the first changed row`() {
        val old = rows("a", "b", "c")
        assertEquals(1, tableRowPrefix(old, rows("a", "changed", "c")))
        assertEquals(1, tableRowPrefix(old, rows("a", "inserted", "b", "c")))
        assertEquals(2, tableRowPrefix(old, rows("a", "b")))
        assertEquals(3, tableRowPrefix(old, rows("a", "b", "c", "c")))
        assertEquals(0, tableRowPrefix(emptyList(), old))
        assertEquals(0, tableRowPrefix(old, rows("changed", "b", "c")))
    }
}
