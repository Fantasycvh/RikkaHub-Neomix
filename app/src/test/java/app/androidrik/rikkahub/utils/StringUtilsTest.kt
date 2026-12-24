package app.androidrik.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StringUtilsTest {

    @Test
    fun `guess mime from file name`() {
        assertEquals("image/png", guessMimeTypeFromFileName("photo.png"))
        assertEquals("application/pdf", guessMimeTypeFromFileName("doc.PDF"))
    }

    @Test
    fun `guess mime does not crash on hash in file name`() {
        // Android 9/10 的 URLConnection.guessContentTypeFromName 在 '#' 位于最后一个 '.' 之前时崩溃
        assertEquals("text/plain", guessMimeTypeFromFileName("a#b.txt"))
        assertEquals("application/octet-stream", guessMimeTypeFromFileName("##"))
        assertEquals("application/octet-stream", guessMimeTypeFromFileName("no-extension"))
    }

    @Test
    fun `extract chinese double quotes`() {
        assertEquals(listOf("你好"), "他说“你好”".extractQuotedContent())
    }

    @Test
    fun `extract chinese single quotes`() {
        assertEquals(listOf("世界"), "标题是‘世界’".extractQuotedContent())
    }

    @Test
    fun `extract english double quotes`() {
        assertEquals(listOf("hello"), "he said \"hello\"".extractQuotedContent())
    }

    @Test
    fun `extract english single quotes`() {
        assertEquals(listOf("world"), "title is 'world'".extractQuotedContent())
    }

    @Test
    fun `extract corner brackets`() {
        assertEquals(listOf("你好"), "他说「你好」".extractQuotedContent())
    }

    @Test
    fun `extract white corner brackets`() {
        assertEquals(listOf("世界"), "标题是『世界』".extractQuotedContent())
    }

    @Test
    fun `extract multiple quotes`() {
        assertEquals(
            listOf("你好", "世界"),
            "“你好” 和 ‘世界’".extractQuotedContent(),
        )
    }

    @Test
    fun `blank content is ignored`() {
        assertTrue("“” \"\" '  '".extractQuotedContent().isEmpty())
    }

    @Test
    fun `no quotes returns empty`() {
        assertTrue("没有任何引号".extractQuotedContent().isEmpty())
    }

    @Test
    fun `extract as text joins with separator`() {
        assertEquals("你好\n世界", "“你好”‘世界’".extractQuotedContentAsText())
    }

    @Test
    fun `extract as text returns null when empty`() {
        assertNull("没有引号".extractQuotedContentAsText())
    }

    @Test
    fun `remove english brackets`() {
        assertEquals("你好世界", "你好(旁白)世界".removeBracketedContent())
    }

    @Test
    fun `remove chinese brackets`() {
        assertEquals("你好世界", "你好（旁白）世界".removeBracketedContent())
    }

    @Test
    fun `remove multiple brackets`() {
        assertEquals("你好世界", "你好(注释)世界（备注）".removeBracketedContent())
    }

    @Test
    fun `remove brackets keeps outside text trimmed`() {
        assertEquals("你好", "(旁白) 你好 ".removeBracketedContent())
    }

    @Test
    fun `remove brackets does not cross bracket boundaries`() {
        assertEquals("ac", "a(b)c".removeBracketedContent())
    }

    @Test
    fun `remove brackets returns null when all removed`() {
        assertNull("(全是旁白)".removeBracketedContent())
    }

    @Test
    fun `remove brackets returns null for blank result`() {
        assertNull("（旁白） ".removeBracketedContent())
    }

    @Test
    fun `no brackets returns original text`() {
        assertEquals("没有括号", "没有括号".removeBracketedContent())
    }

    @Test
    fun `base64 decode valid input works`() {
        assertEquals("hello", "aGVsbG8=".base64Decode())
        assertEquals("你好", "5L2g5aW9".base64Decode())
    }

    @Test
    fun `base64 decode corrupted input returns empty string`() {
        // 回归：损坏 base64 曾抛 IllegalArgumentException（分享/粘贴路径崩溃）
        assertEquals("", "!!!not-base64!!!".base64Decode())
        assertEquals("", "aGVsbG8=".dropLast(1).base64Decode())
        assertEquals("", "".base64Decode())
    }

    @Test
    fun `roundToHundredths quantizes without locale-sensitive formatting`() {
        // #2486：修复前走 toFixed(2).toFloatOrNull()，小数逗号 locale 下回退为 1.0
        assertEquals(0.5f, 0.5f.roundToHundredths())
        assertEquals(0.56f, 0.555f.roundToHundredths())
        assertEquals(0.25f, 0.2549f.roundToHundredths())
        assertEquals(0f, 0.004f.roundToHundredths())
        assertEquals(1f, 1f.roundToHundredths())
    }
}
