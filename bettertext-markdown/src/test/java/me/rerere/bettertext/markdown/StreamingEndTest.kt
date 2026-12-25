package me.rerere.bettertext.markdown

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamingEndTest {
    @Test
    fun `partial closing fences never create a temporary line of code`() {
        for (marker in listOf("```", "~~~~")) {
            val code = "Intro\n\n${marker}text\nval answer = 42\n"
            for (length in 1 until marker.length) {
                val partial = code + marker.take(length)
                assertStreamsAs(code, partial)
                assertUnchanged(partial + "literal")
                assertUnchanged(partial + "\nnext")
            }
            assertUnchanged(code + marker)
        }
    }

    @Test
    fun `multiline formula stays hidden up to the last dollar`() {
        val formula = "Intro\n\n\$\$\nx = 1\n+ 2\n\$\$"
        for (end in 9 until formula.length) assertStreamsAs("Intro", formula.take(end))
        assertUnchanged(formula)
        val paragraph = parseMarkdown(formula).blocks.last() as MarkdownBlock.Paragraph
        assertEquals(MarkdownInline.Math("x = 1\n+ 2", display = true), paragraph.content.single())
        assertUnchanged("```text\n\$\$\nx = 1\n+ 2\n\$\$\n```\n\n- real list")
        assertUnchanged("Cost \$\$\n\n- not math")
    }

    @Test
    fun `incremental mixed Markdown agrees with complete parsing at each boundary`() {
        val parser = MarkdownStreamParser()
        val source = "Intro\n\nLeft | Right\n--- | :---:\nA | B\n\n\$\$\nx = 1\n+ 2\n\$\$\n\n```text\nabc\n```\n\nEnd"
        for (end in 1..source.length) {
            val chunk = source.take(end)
            assertEquals(chunk, parseMarkdown(chunk, streaming = true).blocks, parser.parse(chunk, streaming = true).blocks)
        }
        assertEquals(parseMarkdown(source), parser.parse(source))
    }

    @Test
    fun `table without a leading pipe does not flash its delimiter as a paragraph`() {
        val header = "Left | Right\n"
        val divider = "--- | :---:"
        for (end in 1..7) assertStreamsAs(header, header + divider.take(end))
        assertUnchanged(header + divider + "\nA | B")
        assertUnchanged("ordinary text\n---\n")
        assertUnchanged("Left | Right\n--- | literal")
        assertUnchanged("Left | Right\n--- |\n\nDone")
    }

    /** Asserts that [streamed], while streaming, renders like [expected] does when complete. */
    private fun assertStreamsAs(expected: String, streamed: String) {
        assertEquals(streamed, parseMarkdown(expected).blocks, parseMarkdown(streamed, streaming = true).blocks)
    }

    private fun assertUnchanged(streamed: String) = assertStreamsAs(streamed, streamed)

    @Test
    fun `emphasis and code are closed`() {
        assertStreamsAs("a **bold**", "a **bold")
        assertStreamsAs("a ~~gone~~", "a ~~gone")
        assertStreamsAs("**a *b***", "**a *b")
        assertStreamsAs("a *it and `code`*", "a *it and `code")
        // Delimiters in code that is still open aren't converted to math.
        assertStreamsAs("""Code: `\(x\)`""", """Code: `\(x\)""")
        assertStreamsAs("- item **b**", "- item **b")
        assertStreamsAs("# Head **b**", "# Head **b")
        assertStreamsAs("> quote **b**", "> quote **b")
    }

    @Test
    fun `delimiters without text after them are hidden`() {
        assertStreamsAs("a", "a **")
        assertStreamsAs("a", "a `")
        assertStreamsAs("see", "see [")
        assertStreamsAs("see", "see ![")
    }

    @Test
    fun `unfinished math is hidden`() {
        assertStreamsAs("x", "x \$-\\frac{")
        assertStreamsAs("", "\$\$\nx = ")
        assertStreamsAs("> quote", "> quote \$x")
        assertStreamsAs("x", "x \\(a + ")
        // An escaped backslash before ( is text.
        assertUnchanged("""a \\(literal)""")
        assertStreamsAs("x", "x \\[\na = ")
        val table = parseMarkdown("| a |\n|---|\n| \$1, ", streaming = true).blocks.single() as MarkdownBlock.Table
        assertEquals(emptyList<MarkdownInline>(), table.rows.flatten().flatMap { it.content })
        // A dollar sign followed by prose is a price.
        assertUnchanged("costs \$5 each")
    }

    @Test
    fun `unfinished links images and tags are hidden`() {
        assertStreamsAs("see text", "see [text](https://exa")
        assertStreamsAs("see", "see ![alt](https://i")
        assertStreamsAs("see", "see ![alt]")
        assertStreamsAs("see", "see ![alt][lo")
        // Reference images that resolve are complete.
        assertUnchanged("[logo]: https://example.com/image.png\n\n![logo]")
        assertUnchanged("[logo]: https://example.com/image.png\n\n![alt][logo]")
        assertStreamsAs("text", "text <b")
        assertStreamsAs("text", "text\n\n<")
        assertStreamsAs("", "<span style")
        assertStreamsAs("<details>\n<summary>More</summary>", "<details>\n<summary>More</summary></")
    }

    @Test
    fun `blocks that would change are hidden`() {
        assertStreamsAs("Intro", "Intro\n\n| a | b |")
        assertStreamsAs("Title", "Title\n=")
        assertStreamsAs("Title", "Title\n-")
        assertStreamsAs("Title", "Title\n- ")
        assertUnchanged("Title\n===\n")
    }

    @Test
    fun `text that only looks like syntax is left alone`() {
        assertUnchanged("a * b")
        assertUnchanged("snake_case_name")
        assertUnchanged("```\na **b")
        assertUnchanged("Code: `a **b`")
        // A finished paragraph stays as written, even with unmatched delimiters.
        assertUnchanged("a **b\n\nnext")
    }

    @Test
    fun `single tildes never flash strikethrough while streaming`() {
        val source = "大约 10~20 分钟，温度 25~30 度"
        for (end in 1..source.length) {
            val prefix = source.take(end)
            val blocks = parseMarkdown(prefix, streaming = true).blocks
            val hasStrike = blocks.filterIsInstance<MarkdownBlock.Paragraph>()
                .flatMap { it.content }
                .filterIsInstance<MarkdownInline.Styled>()
                .any { it.style.textDecoration == androidx.compose.ui.text.style.TextDecoration.LineThrough }
            org.junit.Assert.assertFalse("unexpected strikethrough at prefix=$prefix -> $blocks", hasStrike)
            // StreamingEnd hides a trailing '~' while waiting to see if another '~' completes '~~'.
            if (!prefix.endsWith("~")) {
                assertUnchanged(prefix)
            }
        }
        assertStreamsAs("a ~~gone~~", "a ~~gone")
    }

    @Test
    fun `nothing changes when not streaming`() {
        assertEquals(
            listOf(MarkdownBlock.Paragraph(listOf(MarkdownInline.Text("a **bold")))),
            parseMarkdown("a **bold").blocks,
        )
    }
}
