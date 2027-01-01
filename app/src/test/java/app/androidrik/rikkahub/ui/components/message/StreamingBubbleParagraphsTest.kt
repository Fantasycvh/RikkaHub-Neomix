package app.androidrik.rikkahub.ui.components.message

import me.rerere.bettertext.markdown.MarkdownFootnotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class StreamingBubbleParagraphsTest {
    @Test
    fun `coalesced chunks and mid-stream rewrites match a fresh parse`() {
        val prefix = (1..100).joinToString("\n\n") { "paragraph $it" }
        val chunks = listOf(
            prefix,
            "$prefix\n\n- list\n\n  continuation\n\ncode",
            "$prefix\n\n- list\n\n  continuation\n\ncode\n\n::: note\n\nbody",
            "$prefix\n\nrewritten\r",
            "$prefix\n\nrewritten\r\n\r\n[^1]: note\n\n    more",
            "",
            "replacement\n\nend",
        )
        for (body in listOf(true, false)) {
            var previous: BubbleParagraphs? = null
            for ((index, text) in chunks.withIndex()) {
                val frame = BubbleParagraphs.parse(text, text, true, body, previous)
                val full = if (body && MarkdownFootnotes.hasDefinitions(text)) {
                    listOf(text)
                } else splitMarkdownParagraphs(text, streaming = true)
                assertEquals("chunk=$index body=$body", full, frame.paragraphs)
                if (index == 1) assertSame(previous!!.paragraphs[98], frame.paragraphs[98])
                previous = frame
            }
        }
    }

    @Test
    fun `every streamed prefix and final flush match the original full parser`() {
        val samples = listOf(
            "head\n\nline one\nline two\n\n   \nlast\n",
            "head\r\n\r\n- one\r\n\r\n  continued\r\n\r\n\tand more\r\n\r\ntail",
            "before\r\r~~~kotlin\rval a = 1\r\rval b = 2\r~~~\r\rafter",
            "one\n\ntwo\n\n````\n```\n\nprotected\n````\n\nend",
            "one\n\ntwo\n\n$$\nx\n\ny\n$$\n\n\\[\na\n\nb\n\\]\n\nend",
            "A\n\nB\n\n::: tabs Example\n::: tab 1\nopen\n\nbody\n:::\n:::\n\nend",
            "A\n\nB\n\n??? note\n    one\n\n    two\n\n!!! tip\n    three",
            "A\n\nB\n\n> [!TIP]\n> hi\n>\n> bye\n\nend",
            "A\n\nB\n\n[^x]: note\n\n    continuation\n\nend",
            "A\n\nB\n\n::: tip\nunfinished\n\nsecond",
        )
        for (sample in samples) {
            for (body in listOf(true, false)) {
                var previous: BubbleParagraphs? = null
                for (length in 0..sample.length) {
                    val text = sample.take(length)
                    val next = BubbleParagraphs.parse(text, text, true, body, previous)
                    val expected = if (body && MarkdownFootnotes.hasDefinitions(text)) {
                        listOf(text)
                    } else splitMarkdownParagraphs(text, streaming = true)
                    assertEquals("$length/$sample body=$body", expected, next.paragraphs)
                    previous = next
                }
                val final = BubbleParagraphs.parse(sample, sample, false, body, previous)
                val expected = if (body && MarkdownFootnotes.hasDefinitions(sample)) {
                    listOf(sample)
                } else splitMarkdownParagraphs(sample)
                assertEquals(expected, final.paragraphs)
            }
        }
    }

    @Test
    fun `only the open tail is reparsed and whole-input transforms must still be prefixes`() {
        val raw = "one\n\ntwo\n\nthree"
        val first = BubbleParagraphs.parse(raw, raw, true, true)
        val appended = BubbleParagraphs.parse(raw + "!", raw + "!", true, true, first)
        assertSame(first.paragraphs[0], appended.paragraphs[0])
        assertSame(first.paragraphs[1], appended.paragraphs[1])
        assertEquals("three!", appended.paragraphs.last())

        val changed = "new\n\nanswer"
        assertFalse(appended.isPrefixOf(raw + "!!", changed))
        val rewritten = BubbleParagraphs.parse(raw + "!!", changed, true, true, appended)
        assertEquals(listOf("new", "answer"), rewritten.paragraphs)
        assertFalse(rewritten.isPrefixOf(raw, changed))
        val truncated = BubbleParagraphs.parse(raw, "", true, true, rewritten)
        assertEquals(emptyList<String>(), truncated.paragraphs)
        assertEquals("", truncated.text)
    }
}
