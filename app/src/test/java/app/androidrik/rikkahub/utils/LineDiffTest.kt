package app.androidrik.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行级 diff（交互 #8 审批预览）的核心契约：对齐正确、上下文折叠、截断兜底、
 * 超大中段不对齐降级不炸。
 */
class LineDiffTest {

    private fun types(result: LineDiffResult) = result.rows.map { it.type }

    @Test
    fun `identical text produces no added or removed rows`() {
        val text = (1..30).joinToString("\n") { "line $it" }
        val result = computeLineDiff(text, text)
        assertFalse(result.truncated)
        assertFalse(types(result).contains(DiffRowType.ADDED))
        assertFalse(types(result).contains(DiffRowType.REMOVED))
    }

    @Test
    fun `mid insertion is a single added row between equal context`() {
        val old = listOf("a", "b", "c").joinToString("\n")
        val new = listOf("a", "b", "X", "c").joinToString("\n")
        val result = computeLineDiff(old, new)
        assertEquals(
            listOf(DiffRowType.EQUAL, DiffRowType.EQUAL, DiffRowType.ADDED, DiffRowType.EQUAL),
            types(result),
        )
        assertEquals("X", result.rows[2].text)
    }

    @Test
    fun `mid deletion is a single removed row`() {
        val old = listOf("a", "b", "c").joinToString("\n")
        val new = listOf("a", "c").joinToString("\n")
        val result = computeLineDiff(old, new)
        assertEquals(
            listOf(DiffRowType.EQUAL, DiffRowType.REMOVED, DiffRowType.EQUAL),
            types(result),
        )
    }

    @Test
    fun `modification produces removed followed by added`() {
        val old = listOf("a", "old", "c").joinToString("\n")
        val new = listOf("a", "new", "c").joinToString("\n")
        val result = computeLineDiff(old, new)
        assertEquals(
            listOf(DiffRowType.EQUAL, DiffRowType.REMOVED, DiffRowType.ADDED, DiffRowType.EQUAL),
            types(result),
        )
    }

    @Test
    fun `long unchanged head folds to skip plus context`() {
        val head = (1..100).joinToString("\n") { "h$it" }
        val old = head
        val new = head + "\nappended"
        val result = computeLineDiff(old, new)
        // 100 行未变头：折叠成 1 个 SKIP + 3 行上下文，然后 ADDED
        assertEquals(DiffRowType.SKIP, result.rows.first().type)
        assertTrue(result.rows.drop(1).take(3).all { it.type == DiffRowType.EQUAL })
        assertEquals(DiffRowType.ADDED, result.rows.last().type)
        assertFalse(result.truncated)
        // 不该把 100 行 unchanged 全摆出来
        assertTrue(result.rows.size < 20)
    }

    @Test
    fun `rows are capped at maxRows with truncated flag`() {
        val old = (1..300).joinToString("\n") { "o$it" }
        val new = (1..300).joinToString("\n") { "n$it" }
        val result = computeLineDiff(old, new, maxRows = 50)
        assertEquals(50, result.rows.size)
        assertTrue(result.truncated)
    }

    @Test
    fun `oversized middle falls back to block replace without alignment`() {
        // 600x600 = 360k > MAX_LCS_CELLS(260k)：不做对齐，整段删+整段加
        val old = (1..600).joinToString("\n") { "o$it" }
        val new = (1..600).joinToString("\n") { "n$it" }
        val result = computeLineDiff(old, new, maxRows = 120)
        assertTrue(result.truncated)
        assertEquals(120, result.rows.size)
        // 前缀 0 行（首行即不同），故开头全是 REMOVED
        assertTrue(types(result).take(50).all { it == DiffRowType.REMOVED })
    }

    @Test
    fun `empty to content is all added`() {
        val result = computeLineDiff("", "a\nb")
        assertEquals(listOf(DiffRowType.ADDED, DiffRowType.ADDED), types(result))
        assertFalse(result.truncated)
    }

    @Test
    fun `edit_file style replacement keeps surrounding context`() {
        val old = listOf(
            "fun foo() {",
            "    val a = 1",
            "    val b = 2",
            "}",
        ).joinToString("\n")
        val new = old.replace("val a = 1", "val a = 42")
        val result = computeLineDiff(old, new)
        // 尾部 "    val b = 2" 与 "}" 两行都在 CONTEXT_LINES(3) 内，原样保留
        assertEquals(
            listOf(
                DiffRowType.EQUAL, DiffRowType.REMOVED, DiffRowType.ADDED, DiffRowType.EQUAL, DiffRowType.EQUAL,
            ),
            types(result),
        )
        assertEquals("    val a = 42", result.rows[2].text)
    }
}
