package app.androidrik.rikkahub.tikz

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.pages.chat.extractTikzPlaceholders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikzCardConversionTest {
    private val codeA = """\begin{tikzpicture}\draw (0,0) rectangle (2,2);\end{tikzpicture}"""
    private val codeB = """\begin{tikzpicture}\draw (0,0) -- (3,1);\end{tikzpicture}"""
    private val svgA = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd">
<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="100pt" height="50pt" viewBox="0 0 100 50"><path d="M0 0h10v10z" stroke="black"/></svg>"""

    private fun fenceBlock(code: String = codeA): String = "```tikz\n$code\n```"
    private fun mathBlock(code: String = codeA): String = "$$\n$code\n$$"

    @Test
    fun locatorFindsFencesMathAndBareEnvironmentsWithExactSlices() {
        val source = buildString {
            append("前言 ").append('`').append(codeA).append('`').append(" 不算。\n\n")
            append(fenceBlock(codeA)).append("\n\n")
            append("```python\n").append(codeB).append("\n```\n\n")
            append(mathBlock(codeB)).append("\n\n")
            append("\\[ ").append(codeA).append(" \\]\n\n")
            append("  \\begin{tikzpicture}\\node {ok};\\end{tikzpicture}\n")
        }
        val spans = TikzBlockLocator.findSpans(source)
        assertEquals(4, spans.size)
        assertEquals(TikzBlockLocator.Kind.FENCE, spans[0].kind)
        assertEquals(codeA, spans[0].code)
        assertEquals(codeB, spans[1].code)
        assertEquals(codeA, spans[2].code)
        assertEquals(TikzBlockLocator.Kind.BARE_ENV, spans[3].kind)
        assertTrue(spans[3].code.contains("\\node {ok};"))
        for (span in spans) {
            assertTrue(span.start < span.endExclusive)
            assertTrue(span.code.startsWith("\\begin"))
        }
        assertEquals(source, buildString {
            var cursor = 0
            for (s in spans) {
                append(source, cursor, s.start)
                append(source, s.start, s.endExclusive)
                cursor = s.endExclusive
            }
            append(source, cursor, source.length)
        })
    }

    @Test
    fun locatorSkipsUnclosedAndNestedExampleFences() {
        val examples = listOf(
            "````markdown\n```tikz\n$codeA\n```\n````",
            "```python\n```tikz\n$codeA\n```",
            "```tikz\n$codeA", // unclosed streaming fence
            "`$$$codeA$$$`",
        )
        for (text in examples) {
            val first = TikzBlockLocator.findSpans(text)
            if (text.startsWith("```python")) {
                // 未闭合的外层 python 围栏视为代码区，内部 $$ / tikz 不进入 TikZ
                assertTrue(text, first.none { it.kind == TikzBlockLocator.Kind.FENCE })
            } else {
                assertTrue("Should have no convertible TikZ block: $text", first.isEmpty())
            }
        }
    }

    @Test
    fun locatorCodeMatchesExportCacheKeyParity() {
        val source = "说明\n\n$$\n\\begin{tikzpicture}\n\n\\draw (0,0)--(1,1);\n\n\\end{tikzpicture}\n$$\n\n" +
            fenceBlock(codeA) + "\n"
        val expected = extractTikzPlaceholders(source).second.map { it.trim() }
        val actual = TikzBlockLocator.findSpans(source).map { it.code.trim() }
        assertEquals(expected, actual)
        // 空行被折叠后的缓存键与导出一致
        assertFalse(actual.first().contains("\n\n"))
    }

    @Test
    fun buildSvgFenceCleansHeaderAddsWhitePaperAndKeepsViewBox() {
        val fence = TikzCardConversion.buildSvgFence(svgA)!!
        assertFalse(fence.contains("<?xml"))
        assertFalse(fence.contains("<!DOCTYPE"))
        assertTrue(fence.startsWith("```svg\n<svg "))
        assertTrue(fence.contains("viewBox=\"0 0 100 50\""))
        assertTrue(fence.contains("xmlns:xlink"))
        assertTrue(fence.contains("<rect x=\"0\" y=\"0\" width=\"100\" height=\"50\" fill=\"#FFFFFF\"/>"))
        assertTrue(fence.contains("max-width:100%;height:auto"))
        assertTrue(fence.endsWith("\n```"))
    }

    @Test
    fun buildSvgFenceDerivesViewBoxAndUsesLongerFenceWhenBackticksInside() {
        val raw = "<svg width=\"200pt\" height=\"100pt\" style=\"display:block\"><!-- ``` -->text</svg>"
        val fence = TikzCardConversion.buildSvgFence(raw)!!
        assertTrue(fence.startsWith("````svg\n"))
        assertTrue(fence.endsWith("\n````"))
        assertTrue(fence.contains("viewBox=\"0 0 200 100\""))
        assertTrue(fence.contains("style=\"display:block;max-width:100%;height:auto\""))
        assertNull(TikzCardConversion.buildSvgFence("not svg"))
        assertNull(TikzCardConversion.buildSvgFence("<svg width=\"1\" height=\"1\">"))
    }

    @Test
    fun solidifyTextConvertsOnlyCachedSpansAndIsIdempotent() {
        val uncached = codeB
        val text = "A\n\n${fenceBlock(codeA)}\n\nB\n\n${mathBlock(uncached)}\n\n尾段"
        val (after, count) = TikzCardConversion.solidifyText(text) { code ->
            if (code.trim() == codeA) svgA else null
        }
        assertEquals(1, count)
        assertFalse(after.contains(codeA))
        assertTrue(after.contains(uncached))
        assertTrue(after.startsWith("A\n\n```svg\n"))
        assertTrue(after.endsWith("\n\n尾段"))

        // 替换出的 svg 围栏被 HtmlCardSplitter 识别为 svg 卡片，且再次固化是 0 操作
        val cards = HtmlCardSplitter.split(after, autoRenderFencedHtml = false).filterIsInstance<MessagePiece.HtmlCard>()
        assertEquals(1, cards.size)
        assertEquals("svg", cards.single().sourceLanguage)
        val (again, secondCount) = TikzCardConversion.solidifyText(after) { code -> if (code.trim() == codeA) svgA else null }
        assertEquals(0, secondCount)
        assertEquals(after, again)
    }

    @Test
    fun solidifyHandlesInlineAdjacentBoundaries() {
        val text = "前缀${mathBlock(codeA)}后缀"
        val (after, count) = TikzCardConversion.solidifyText(text) { svgA }
        assertEquals(1, count)
        val cards = HtmlCardSplitter.split(after, autoRenderFencedHtml = false).filterIsInstance<MessagePiece.HtmlCard>()
        assertEquals(1, cards.size)
        assertTrue(after.startsWith("前缀\n\n```svg"))
        assertTrue(after.endsWith("```\n\n后缀"))
    }

    @Test
    fun findBackfillFenceFindsExplicitCardAndIgnoresPlainHtmlOrOpenFence() {
        val reply = "这是重绘结果：\n\n```html\n<div>not explicit</div>\n```\n\n```html-card\n<div>card</div>\n```\n"
        assertEquals("```html-card\n<div>card</div>\n```", TikzCardConversion.findBackfillFence(reply))
        val svgReply = "```svg\n<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>\n```"
        assertNotNull(TikzCardConversion.findBackfillFence(svgReply))
        assertNull(TikzCardConversion.findBackfillFence("只有文字"))
        assertNull(TikzCardConversion.findBackfillFence("```html-card\n<div>open</div>"))
    }

    @Test
    fun backfillAndUndoPreserveMessageIdentityAndRestoreByteForByte() {
        val originalPart = "前段 ${mathBlock(codeA)} 后段"
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text(originalPart)))
        val fence = "```svg\n$svgA\n```"
        val edit = TikzCardConversion.replaceFirstInMessage(message, codeA, fence)!!
        assertEquals(message.id, edit.message.id)
        assertFalse(edit.afterText.contains(codeA))
        assertTrue(edit.afterText.contains("前段"))
        assertTrue(edit.afterText.endsWith("后段"))

        val undone = TikzCardConversion.undoInMessage(edit.message, edit)
        assertNotNull(undone)
        assertEquals(originalPart, undone!!.parts.filterIsInstance<UIMessagePart.Text>().single().text)
        assertEquals(message.id, undone.id)

        // 二次编辑后拒绝盲目撤销
        val editedAgain = edit.message.copy(parts = listOf(UIMessagePart.Text(edit.afterText + " user edit")))
        assertNull(TikzCardConversion.undoInMessage(editedAgain, edit))
    }
}
