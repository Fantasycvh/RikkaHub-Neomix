package me.rerere.bettertext.markdown

import me.rerere.bettertext.markdown.MarkdownBlock.Callout
import org.junit.Assert.*
import org.junit.Test

class MarkdownCalloutTest {
    @Test fun aliasesAndHeadersSurviveSoftBreakFolding() {
        for (kind in CalloutKind.entries) for (name in kind.aliases.toList() + kind.name) {
            val source = "> [!$name]\r\n> first line"
            for (soft in listOf(true, false)) {
                val parsed = parseMarkdown(source, soft)
                assertTrue("$name $parsed", parsed.blocks.single() is Callout)
                val block = parsed.blocks.single() as Callout
                assertEquals(kind, block.kind)
                assertNull(block.title)
                assertEquals("first line", (block.children.single() as MarkdownBlock.Paragraph).content.plainText())
                assertEquals(parseMarkdown(source, soft), MarkdownStreamParser(soft).parse(source))
            }
        }
    }

    @Test fun richTitleAndFold() {
        val block = parseMarkdown("> [!tip]- **Title** `code`\n> body\n>\n> - item").blocks.single() as Callout
        assertTrue(block.collapsible)
        assertFalse(block.defaultExpanded)
        assertTrue(block.title!!.any { it is MarkdownInline.Styled })
        assertTrue(block.title.any { it is MarkdownInline.Code })
        assertTrue(block.children.last() is MarkdownBlock.ListBlock)
        assertTrue((parseMarkdown("???+ note \"\"\n    text").blocks.single() as Callout).title!!.isEmpty())
        assertEquals(2, parseMarkdown("!!! warn \"Title\"\n    text\noutside").blocks.size)
    }

    @Test fun nestedContainersAndFences() {
        val sample = ":::: tip Heading\nbefore\n\n::: danger-\n```txt\n:::\n```\n:::\n\nafter\n::::"
        val block = parseMarkdown(sample).blocks.single() as Callout
        assertEquals(3, block.children.size)
        val nested = block.children[1] as Callout
        assertEquals(CalloutKind.CAUTION, nested.kind)
        assertEquals(":::", (nested.children.single() as MarkdownBlock.CodeBlock).code.trim())
        assertFalse(nested.defaultExpanded)
        val outer = parseMarkdown("::: warning\n::: unknown\ntest\n:::\nend\n:::")
        assertTrue("$outer", outer.blocks.single() is Callout)
    }

    @Test fun plainAndIncompleteKeepSource() {
        for (text in listOf("> quote", "> [!other]\n> text", "> [!steps]\n> text", "!!! tabs \"Title\"\n    text",
            "::: tab Solo\ntext\n:::", "::: item Solo\ntext\n:::", "::: tip\ntext", "::: unknown-box\ntext\n:::",
            "```\n::: tip\ntext\n:::\n```", "$$\n::: tip\nx\n:::\n$$", "\\[\n::: tip\nx\n:::\n\\]",
            "`\n::: tip\n`\n:::", "    ::: tip\n    text\n    :::")) {
            assertEquals(text, MarkdownContainers.Default.project(text).markdown)
            assertFalse(parseMarkdown(text).blocks.any { it is Callout })
        }
        for (text in listOf("> [!", "> [!WARN", "::: warn", "!!! tip \"half", "???")) {
            assertTrue(text, parseMarkdown(text, streaming = true).blocks.isEmpty())
        }
    }

    @Test fun projectionDoesNotLoseMathOrTreatCodeAsContainers() {
        val text = "::: tip **Use** \\(x\\)\n\\[x^2\\]\n\n|a|b|\n|---|---|\n|1|2|\n\n> quoted\n:::"
        val block = parseMarkdown(text).blocks.single() as Callout
        assertTrue(block.title!!.any { it is MarkdownInline.Math })
        assertTrue(block.children.any { it is MarkdownBlock.Table })
        assertTrue(block.children.any { it is MarkdownBlock.Quote })
        assertEquals(parseMarkdown(text), MarkdownStreamParser().parse(text))
        val code = "~~~md\n> [!note]\n> code\n~~~\n\n::: tip\ntip\n:::"
        assertEquals(1, MarkdownContainers.Default.project(code).ranges.size)
        assertTrue(parseMarkdown(code).blocks.first() is MarkdownBlock.CodeBlock)
        assertTrue(parseMarkdown(code).blocks.last() is Callout)
    }

    @Test fun partialClosersNeverLeakAndInterruptedStreamsRestoreSource() {
        val parser = MarkdownStreamParser()
        val base = "::: note\none\n\ntwo\n\nthree\n\nfour\n"
        val first = parser.parseRenderDocument(base, true).units.single()
        assertFalse((first.blocks.single() as Callout).closed)
        for (tail in listOf(":", "::", ":::")) {
            val unit = parser.parseRenderDocument(base + tail, true).units.single()
            assertEquals(first.id, unit.id)
            assertEquals(tail == ":::", (unit.blocks.single() as Callout).closed)
            assertEquals((first.blocks.single() as Callout).children, (unit.blocks.single() as Callout).children)
        }
        val interrupted = parser.parse(base)
        assertEquals(base, interrupted.source)
        assertEquals(parseMarkdown(base), interrupted)
        assertTrue(interrupted.blocks.none { it is Callout })
    }

    @Test fun streamingAndRegisteredExtensionStayAtomic() {
        val registry = MarkdownContainers(setOf("demo"))
        val parser = MarkdownStreamParser(containers = registry)
        val source = "::: demo Demo\none\n\ntwo\n\nthree\n\nfour\n\n::: tip\nnested\n:::\n:::"
        val first = parser.parseRenderDocument("::: demo Demo\none", true).units.single().id
        for (length in 18..source.length) {
            val doc = parser.parseRenderDocument(source.take(length), true)
            assertEquals(first, doc.units.single().id)
        }
        val doc = parser.parseRenderDocument(source)
        assertEquals(first, doc.units.single().id)
        assertEquals(source, doc.document.source)
        val block = doc.document.blocks.single() as MarkdownBlock.CustomContainer
        assertTrue(block.closed)
        assertTrue("$block", block.children.last() is Callout)
        assertFalse(parser.parse(source.dropLast(4)).blocks.any { it is MarkdownBlock.CustomContainer })
        assertEquals(source, MarkdownContainers.Default.project(source).markdown)
    }
}
