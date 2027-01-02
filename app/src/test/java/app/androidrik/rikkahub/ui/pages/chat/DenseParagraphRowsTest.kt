package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.ui.text.TextStyle
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import kotlinx.coroutines.runBlocking
import me.rerere.bettertext.markdown.MarkdownBlock
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownRenderUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class DenseParagraphRowsTest {
    private fun input(text: String) = StaticMessageInput(Uuid.random(), UIMessage.assistant(text), null, false, "")

    private fun MarkdownRenderUnit.literal(): String {
        val paragraph = blocks.single() as MarkdownBlock.Paragraph
        return (paragraph.content.single() as MarkdownInline.Text).text
    }

    @Test fun `dense rows reach the last character without clipping or changing the parsed document`() = runBlocking {
        val text = "汉".repeat(200_000) + "尾哨兵"
        val prepared = prepareStaticMessage(input(text), 1)
        val document = prepared.markdown.getValue(0)
        val original = document.units.single()
        val rows = requireNotNull(prepared.lazyUnits(0))
        assertEquals(text, original.literal())
        assertEquals(original.id, rows.first().id)
        assertEquals(rows.size, rows.distinctBy { it.id }.size)
        assertTrue(rows.all { it.firstBlockIndex == original.firstBlockIndex && it.literal().length <= 1024 })
        assertTrue(rows.all { atomicBlockPreview(document, it) == null })
        assertTrue(rows.last().literal().endsWith("尾哨兵"))
        assertEquals(text, rows.joinToString("") { it.literal() })
        assertEquals(text.length, rows.last().sourceRange.end)
    }

    @Test fun `real paragraphs keep their own bubbles and CRLF source while continuations preserve graphemes`() =
        runBlocking {
            val clusters = listOf("😀", "👩🏽‍💻", "e\u0301", "🇹🇼", "1️⃣", "👩‍👩‍👧‍👦")
            val dense = clusters.joinToString("") { "字".repeat(1023) + it } +
                "文".repeat(1023) + "\n" + "中".repeat(20_000)
            val text = "前段\n\n$dense\n\n后段"
            val raw = text.replace("\n", "\r\n")
            val prepared = prepareStaticMessage(input(raw).copy(splitParagraphs = true), 1)
            val document = prepared.markdown.getValue(0)
            assertEquals(raw, document.document.source)
            assertEquals(text, document.renderSource)
            val rows = requireNotNull(prepared.lazyUnits(0))
            val pieces = rows.drop(1).dropLast(1)
            assertTrue(prepared.startsBubble(0, pieces.first()))
            assertTrue(prepared.startsBubble(0, rows.last()))
            assertFalse(pieces.first().isDenseContinuation)
            assertTrue(pieces.drop(1).all { it.isDenseContinuation && !prepared.startsBubble(0, it) })
            assertTrue(clusters.all { cluster -> pieces.any { cluster in it.literal() } })
            assertEquals(dense, pieces.joinToString("") { it.literal() })
            assertEquals("后段", rows.last().literal())
            var cursor = 0
            for (row in rows) {
                assertEquals(cursor, row.sourceRange.start)
                cursor = row.sourceRange.end
                assertEquals(row.literal(), text.substring(row.syntaxRange.start, row.syntaxRange.end))
            }
            assertEquals(text.length, cursor)
        }

    @Test fun `stream grows only its tail and keeps the old row keys through finalization`() = runBlocking {
        val text = "a".repeat(25 * 1024)
        val session = MessageDocumentSession(42)
        val first = input(text).copy(streaming = true)
        val previous = requireNotNull(session.prepare(first).lazyUnits(0))
        val grown = text + "\u0301" + "x".repeat(512)
        val next = first.copy(message = first.message.copy(parts = listOf(UIMessagePart.Text(grown))))
        val rows = requireNotNull(session.prepare(next).lazyUnits(0))
        for (i in 0 until previous.lastIndex) assertSame(previous[i], rows[i])
        assertEquals(previous.last().id, rows[previous.lastIndex].id)
        assertTrue(rows[previous.lastIndex].literal().endsWith("a\u0301"))
        val final = requireNotNull(session.prepare(next.copy(streaming = false)).lazyUnits(0))
        assertEquals(rows.map { it.id }, final.map { it.id })
        assertEquals(grown, final.joinToString("") { it.literal() })
    }

    @Test fun `only literal unstyled text matching the entire syntax range is eligible`() = runBlocking {
        val text = "文".repeat(LARGE_ATOMIC_BLOCK_CHARS + 1)
        val prepared = prepareStaticMessage(input(text), 1)
        val unit = prepared.markdown.getValue(0).units.single()
        val literal = MarkdownInline.Text(text)
        val unsafe = listOf(
            MarkdownBlock.Paragraph(listOf(MarkdownInline.Text(text.drop(1) + "改"))),
            MarkdownBlock.Paragraph(listOf(MarkdownInline.Text(text.dropLast(1)))),
            MarkdownBlock.Paragraph(listOf(literal), style = TextStyle.Default),
            MarkdownBlock.Paragraph(listOf(literal, MarkdownInline.Code("尾"))),
        )
        for (block in unsafe) {
            val units = listOf(unit.copy(blocks = listOf(block)))
            assertSame(units, splitDenseParagraphs(text, units, prepared, 0))
        }
        assertNull(prepareStaticMessage(input(text.dropLast(1)), 2).lazyUnits(0))
        assertNotNull(prepared.lazyUnits(0))
    }
}
