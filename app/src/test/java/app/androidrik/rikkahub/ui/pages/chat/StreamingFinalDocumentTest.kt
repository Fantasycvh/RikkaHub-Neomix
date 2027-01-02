package app.androidrik.rikkahub.ui.pages.chat

import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownRenderDocument
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingFinalDocumentTest {
    @Test
    fun mixedMarkdownMatchesStaticAfterFinalization() = checkFinalDocument(fixture("mixed"))

    @Test
    fun denseParagraphWithoutNewlinesMatchesStaticAfterFinalization() = checkFinalDocument(fixture("dense"))

    @Test
    fun earlyFootnoteMatchesStaticAfterFinalization() {
        val prefix = "见注[^a]。\n\n[^a]: 长文开头的注释。\n\n"
        checkFinalDocument(prefix + fixture("prose").dropLast(prefix.length))
    }

    @Test
    fun longTableMatchesStaticAfterFinalization() = checkFinalDocument(fixture("table"))

    @Test
    fun extendingDefinitionInvalidatesEarlierReferenceWhileStreamingAndAfterFinalization() {
        val parser = MarkdownStreamParser()
        val original = "[a][r]\n\nb\n\n[r]: x"
        val first = parser.parse(original, streaming = true).blocks.first() as MarkdownBlock.Paragraph
        assertEquals("x", (first.content.single() as MarkdownInline.Link).destination)

        val invalid = "$original z"
        val streaming = parser.parseRenderDocument(invalid, streaming = true)
        val final = parser.parseRenderDocument(invalid, streaming = false)
        for ((isStreaming, result) in listOf(true to streaming, false to final)) {
            val fresh = parseMarkdown(invalid, streaming = isStreaming)
            val paragraph = fresh.blocks.first() as MarkdownBlock.Paragraph
            assertEquals(MarkdownInline.Text("[a][r]"), paragraph.content.single())
            assertEquals("streaming=$isStreaming", fresh, result.document)
        }
    }

    private fun checkFinalDocument(source: String) {
        assertEquals(LENGTH, source.length)
        val parser = MarkdownStreamParser()
        // Replay the last 40 appends of 80 characters, then switch modes without changing the input.
        for (end in LENGTH - 40 * 80..LENGTH step 80) {
            val prefix = source.take(end)
            assertEquals(prefix, parser.parseRenderDocument(prefix, streaming = true).document.source)
        }
        val final = parser.parseRenderDocument(source, streaming = false)
        val fresh = MarkdownStreamParser().parseRenderDocument(source, streaming = false)
        assertEquals(source, final.document.source)
        assertEquals(fresh.document.source, final.document.source)
        assertEquals(fresh.renderSource, final.renderSource)
        assertTrue("Blocks differ from static Markdown", parseMarkdown(source).blocks == final.document.blocks)
        assertTrue("Blocks differ from a fresh parser", fresh.document.blocks == final.document.blocks)
        assertRenderUnits(fresh, final)
    }

    private fun assertRenderUnits(fresh: MarkdownRenderDocument, final: MarkdownRenderDocument) {
        // Unit ids and revision counters belong to a parser instance, not the Markdown content.
        assertEquals(fresh.units.size, final.units.size)
        var offset = 0
        final.units.forEachIndexed { index, unit ->
            val expected = fresh.units[index]
            assertEquals("Gap at unit $index", offset, unit.sourceRange.start)
            assertEquals(expected.sourceRange, unit.sourceRange)
            assertEquals(expected.syntaxRange, unit.syntaxRange)
            assertEquals(expected.firstBlockIndex, unit.firstBlockIndex)
            assertTrue("Block mismatch in unit $index", expected.blocks == unit.blocks)
            offset = unit.sourceRange.end
        }
        assertEquals(final.renderSource.length, offset)
        assertTrue("Incomplete block projection", final.units.flatMap { it.blocks } == final.document.blocks)
    }

    // Match LongTextFixtures v1 from androidTest, which is not on the JVM test classpath.
    private fun fixture(kind: String): String {
        if (kind == "dense") return SENTENCE.repeat(LENGTH / SENTENCE.length + 1).take(LENGTH)
        val unit = when (kind) {
            "prose" -> "$SENTENCE$SENTENCE\n\n"
            "mixed" -> "## 旅途记录\n\n$SENTENCE **继续前行**，参考[说明](https://example.invalid/note)。\n\n" +
                "> 记住每个细节。\n\n- 观察环境\n- 记录变化\n\n" +
                "```kotlin\nval route = listOf(1, 2, 3)\nprintln(route.sum())\n```\n\n" +
                "公式：\$x^2+y^2=1\$。\n\n| 地点 | 时间 |\n|---|---|\n| 河边 | 清晨 |\n\n"
            "table" -> "| 河边的观察 | 清晨 | $SENTENCE |\n"
            else -> error(kind)
        }
        val prefix = if (kind == "table") "| 地点 | 时间 | 描述 |\n|---|---|---|\n" else ""
        val available = LENGTH - prefix.length - 2
        return prefix + unit.repeat(available / unit.length).padEnd(available, '文') + "\n\n"
    }

    private companion object {
        const val LENGTH = 100_000
        const val SENTENCE = "清晨的风从河面吹来，街道逐渐苏醒。旅人记录沿途的见闻，思考故事中的人物、动机与转折。"
    }
}
