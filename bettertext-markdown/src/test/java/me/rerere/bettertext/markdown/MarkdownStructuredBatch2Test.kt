package me.rerere.bettertext.markdown

import me.rerere.bettertext.markdown.MarkdownBlock.Callout
import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownBlock.Details
import me.rerere.bettertext.markdown.MarkdownBlock.Footnotes
import me.rerere.bettertext.markdown.MarkdownBlock.Paragraph
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline.Code
import me.rerere.bettertext.markdown.MarkdownInline.FootnoteRef
import me.rerere.bettertext.markdown.MarkdownInline.Highlight
import me.rerere.bettertext.markdown.MarkdownInline.Kbd
import me.rerere.bettertext.markdown.MarkdownInline.Math
import me.rerere.bettertext.markdown.MarkdownInline.Spoiler
import me.rerere.bettertext.markdown.MarkdownInline.Styled
import me.rerere.bettertext.markdown.MarkdownInline.Text
import org.junit.Assert.*
import org.junit.Test

class MarkdownStructuredBatch2Test {
    @Test
    fun `embedded spoiler media stays grouped until revealed`() {
        val content = listOf(MarkdownInline.Image("image"), MarkdownInline.Math("x", display = true))
        val segments = listOf(Spoiler(content)).toSegments()
        assertEquals(InlineSegment.Spoiler(content), segments.single())
        assertEquals(2, content.toSegments().size)
    }

    @Test
    fun `structured colon containers parse with scoping and details fold defaults`() {
        val tabs = parseMarkdown(
            """
            :::: tabs Setup
            ::: tab Windows
            Run `winget`
            :::
            ::: tab Linux
            ::: tip Hint
            Use curl
            :::
            :::
            ::::
            """.trimIndent(),
        ).blocks.single() as CustomContainer
        assertEquals("tabs", tabs.name)
        assertEquals("Setup", tabs.title.plainText())
        assertEquals(2, tabs.children.size)
        val win = tabs.children[0] as CustomContainer
        assertEquals("tab", win.name)
        assertEquals("Windows", win.title.plainText())
        val linux = tabs.children[1] as CustomContainer
        assertEquals("Linux", linux.title.plainText())
        assertTrue(linux.children.single() is Callout)

        val compare = parseMarkdown(
            """
            ::: compare
            ::: option A
            Fast
            :::
            ::: option B
            Safe
            :::
            :::
            """.trimIndent(),
        ).blocks.single() as CustomContainer
        assertEquals("compare", compare.name)
        assertEquals(2, compare.children.size)

        val steps = parseMarkdown("::: steps Build\n1. Compile\n2. Test\n:::").blocks.single() as CustomContainer
        assertEquals("steps", steps.name)
        assertEquals("Build", steps.title.plainText())

        val timeline = parseMarkdown("::: timeline\n- 2025 · Alpha\n- 2026 · Beta\n:::").blocks.single() as CustomContainer
        assertEquals("timeline", timeline.name)

        val detailsClosed = parseMarkdown("::: details Derivation\nx = 1\n:::").blocks.single() as Details
        assertEquals("Derivation", detailsClosed.summary.plainText())
        assertFalse(detailsClosed.open)
        val detailsOpen = parseMarkdown("::: details+ Derivation\nx = 1\n:::").blocks.single() as Details
        assertTrue(detailsOpen.open)
        val detailsExplicitClosed = parseMarkdown("::: details- Derivation\nx = 1\n:::").blocks.single() as Details
        assertFalse(detailsExplicitClosed.open)
    }

    @Test
    fun `non colon syntax and top level child containers remain plain text`() {
        for (raw in listOf(
            "> [!steps]\n> 1. One",
            "> [!tabs]\n> text",
            "!!! tabs \"OS\"\n    content",
            "??? timeline\n    item",
            "::: tab Isolated\ntext\n:::",
            "::: item Isolated\ntext\n:::",
            "::: col Isolated\ntext\n:::",
            "::: tabs Unclosed\n### Win\ntext",
        )) {
            val blocks = parseMarkdown(raw).blocks
            assertFalse("unexpected CustomContainer for: $raw", blocks.any { it is CustomContainer })
            assertFalse("unexpected Details for: $raw", blocks.any { it is Details })
            assertFalse("unexpected Callout for: $raw", blocks.any { it is Callout })
        }
    }

    @Test
    fun `streaming structured containers keep stable unit identity and restore on interrupt`() {
        val source = "::: tabs Guide\n::: tab One\nFirst para\n\nSecond para\n:::\n\n::: tab Two\nThird para\n:::\n:::"
        val parser = MarkdownStreamParser()
        val firstDoc = parser.parseRenderDocument(source.take(28), streaming = true)
        val unitId = firstDoc.units.single().id
        for (end in 28..source.length) {
            val prefix = source.take(end)
            val doc = parser.parseRenderDocument(prefix, streaming = true)
            assertEquals(1, doc.units.size)
            assertEquals(unitId, doc.units.single().id)
            assertEquals(parseMarkdown(prefix, streaming = true).blocks, doc.document.blocks)
        }
        val finalDoc = parser.parseRenderDocument(source, streaming = false)
        assertEquals(unitId, finalDoc.units.single().id)
        assertEquals(source, finalDoc.document.source)

        val interrupted = parser.parse(source.dropLast(4), streaming = false)
        assertFalse(interrupted.blocks.any { it is CustomContainer })
    }

    @Test
    fun `kbd highlight and spoiler parse with nesting and boundary protection`() {
        val mixed = parseMarkdown("Press <kbd>Ctrl</kbd>+<kbd>K</kbd>, see ==key **term**== and ||hidden `code` **txt**||.")
            .blocks.single() as Paragraph
        val kbds = mixed.content.filterIsInstance<Kbd>()
        assertEquals(listOf("Ctrl", "K"), kbds.map { it.text })
        val highlight = mixed.content.filterIsInstance<Highlight>().single()
        assertEquals("key term", highlight.children.plainText())
        val spoiler = mixed.content.filterIsInstance<Spoiler>().single()
        assertEquals("hidden code txt", spoiler.children.plainText())
        assertTrue(spoiler.children.any { it is Code })
        assertTrue(spoiler.children.any { it is Styled })
        assertEquals("Press Ctrl+K, see key term and hidden code txt.", mixed.content.plainText())

        // Tables with empty cells (||), inline code, fenced code, math, un-flanked logical OR, triple pipes, and escaped pipes stay untouched.
        val table = parseMarkdown("| A || B |\n|---|---|---|\n| 1 || 2 |").blocks.single() as Table
        assertTrue(table.header.flatMap { it.content }.none { it is Spoiler })
        assertTrue(table.rows.flatten().flatMap { it.content }.none { it is Spoiler })
        val cellWithTightPipes = parseMarkdown("| Col |\n|---|\n| \\|foo\\| \\|\\|bar\\|\\| |").blocks.single() as Table
        assertTrue(cellWithTightPipes.rows.flatten().flatMap { it.content }.none { it is Spoiler })

        for (protected in listOf(
            "Use `a ||b|| c` in code",
            "boolean a || b || c stays literal",
            "escaped \\|foo\\| and \\|\\|bar\\|\\|",
            "triple |||not spoiler|||",
            "math \$\\|x\\|\$ and \$a || b\$",
            "unclosed ||secret\n\nnext||",
        )) {
            val blocks = parseMarkdown(protected).blocks
            val allInlines = blocks.filterIsInstance<Paragraph>().flatMap { it.content }
            assertTrue("unexpected spoiler in $protected -> $blocks", allInlines.none { it is Spoiler })
        }
    }

    @Test
    fun `streaming highlight and spoiler mask cleanly without flashing raw delimiters`() {
        for ((streamed, expected) in listOf(
            "Intro ==" to "Intro",
            "Intro ==bold" to "Intro ==bold==",
            "Intro ||" to "Intro",
            "Intro ||secret" to "Intro ||secret||",
            "Intro ||**secret" to "Intro ||**secret**||",
            "Result x =" to "Result x =",
            "See a || b" to "See a || b",
        )) {
            assertEquals(
                "streamed='$streamed'",
                parseMarkdown(expected).blocks,
                parseMarkdown(streamed, streaming = true).blocks,
            )
        }
        // Character-by-character consistency with stream parser
        val mixed = "Check ==important== and ||hidden note|| done."
        val parser = MarkdownStreamParser()
        for (end in 1..mixed.length) {
            val prefix = mixed.take(end)
            assertEquals(
                "prefix='$prefix'",
                parseMarkdown(prefix, streaming = true).blocks,
                parser.parse(prefix, streaming = true).blocks,
            )
        }
        assertEquals(parseMarkdown(mixed).blocks, parser.parse(mixed).blocks)
    }

    @Test
    fun `footnotes handle urls multiline continuations ordering orphan markers and streaming`() {
        val docText = """
            Second claim[^b] comes before first[^a], orphan[^missing] stays literal, link[^b](https://keep.test) stays link.

            [^a]: First footnote with `code` and second line
            continuation.

                Second paragraph in a.

            [^b]: https://example.com/spec
            [^unused]: Not referenced anywhere.
        """.trimIndent()
        val parsed = parseMarkdown(docText)
        val body = parsed.blocks.first() as Paragraph
        val refs = body.content.filterIsInstance<FootnoteRef>()
        assertEquals(listOf(FootnoteRef("b", 1), FootnoteRef("a", 2)), refs)
        assertTrue("orphan[^missing] stays literal", "orphan[^missing]" in body.content.plainText())
        assertTrue(body.content.any { it is MarkdownInline.Link && it.destination == "https://keep.test" })

        val footnotes = parsed.blocks.last() as Footnotes
        assertEquals(2, footnotes.items.size)
        assertEquals("b" to 1, footnotes.items[0].id to footnotes.items[0].number)
        assertEquals("a" to 2, footnotes.items[1].id to footnotes.items[1].number)
        assertEquals(2, footnotes.items[1].children.size)

        // Streaming consistency when bottom footnote definition arrives late
        val parser = MarkdownStreamParser()
        var initialUnits: MarkdownRenderDocument? = null
        for (end in 1..docText.length) {
            val prefix = docText.take(end)
            val doc = parser.parseRenderDocument(prefix, streaming = true)
            assertEquals(
                "footnote stream prefix $end",
                parseMarkdown(prefix, streaming = true).blocks,
                doc.document.blocks,
            )
            assertEquals(doc.document.blocks, doc.units.flatMap { it.blocks })
            var cursor = 0
            for (u in doc.units) {
                assertEquals(cursor, u.sourceRange.start)
                assertTrue(u.syntaxRange.start >= u.sourceRange.start)
                assertTrue(u.syntaxRange.end <= u.sourceRange.end)
                cursor = u.sourceRange.end
            }
            assertEquals(doc.renderSource.length, cursor)
            if (initialUnits == null && doc.units.isNotEmpty()) initialUnits = doc
        }
        val finalDoc = parser.parseRenderDocument(docText, streaming = false)
        assertEquals(parsed.blocks, finalDoc.document.blocks)
        assertEquals(initialUnits!!.units.first().id, finalDoc.units.first().id)

        // Code and math ignore footnote syntax
        val inCode = parseMarkdown("```md\nUse [^1]\n\n[^1]: Note\n```\n\nRef [^1]")
        val codeBlocks = inCode.blocks
        assertFalse(codeBlocks.any { it is Footnotes })
    }

    @Test
    fun `lightweight data containers progress ranking sparkline parse when closed and stay literal in code`() {
        for (kind in listOf("progress", "rating", "ranking", "sparkline")) {
            val md = ":::\n|A|B|\n|---|---|\n|One|50%|\n:::".replaceFirst(":::", "::: $kind Title")
            val container = parseMarkdown(md).blocks.single() as CustomContainer
            assertEquals(kind, container.name)
            assertTrue(container.closed)
            assertEquals("Title", container.title.plainText())
            assertTrue(container.children.single() is Table)

            val streamingOpen = MarkdownStreamParser().parse(md.dropLast(3), streaming = true).blocks.single() as CustomContainer
            assertFalse(streamingOpen.closed)

            val unclosed = parseMarkdown(md.dropLast(3), streaming = false).blocks
            assertFalse(unclosed.any { it is CustomContainer })

            val inCode = parseMarkdown("```md\n$md\n```").blocks
            assertFalse(inCode.any { it is CustomContainer })
        }
    }
}
