package app.androidrik.rikkahub.ui.components.richtext

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 超长代码不进全文高亮（#2436：自定义 JS 1000+ 行输入会卡死 / ANR）。
 * 边界必须稳定：刚好等于上限仍高亮，超一个字符就退化。
 */
class CodeHighlightGuardTest {

    @Test
    fun `highlights normal and boundary-sized text`() {
        assertTrue(shouldHighlightCode(1))
        assertTrue(shouldHighlightCode(CODE_HIGHLIGHT_MAX_CHARS))
    }

    @Test
    fun `skips empty and oversized text`() {
        assertFalse(shouldHighlightCode(0))
        assertFalse(shouldHighlightCode(CODE_HIGHLIGHT_MAX_CHARS + 1))
        assertFalse(shouldHighlightCode(200_000))
    }
}
