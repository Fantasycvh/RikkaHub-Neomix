package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.markdown.parseMarkdown
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class MetricCardsTest {
    private val body = "|Name|Value|Change|\n|---|---|---|\n|Sales|**42**|+3%|\n|Returns|2|−1|"
    private val source = "::: metrics Week\n$body\n:::"

    @Test fun validOnlyOnCloseAndPreservesAllCells() {
        val parser = MarkdownStreamParser()
        val open = parser.parseRenderDocument(source.dropLast(3), true)
        assertNull((open.document.blocks.single() as CustomContainer).metricTable())
        val doc = parser.parseRenderDocument(source)
        assertEquals(open.units.single().id, doc.units.single().id)
        assertEquals(source, doc.document.source)
        assertEquals(2, (doc.document.blocks.single() as CustomContainer).metricTable()!!.rows.size)
        val html = Jsoup.parse(generateMarkdownHtml(source))
        assertEquals(6, html.select(".md-metrics td").size)
        assertEquals("42", html.select(".md-metrics strong").text())
        assertEquals("Week", html.select(".md-container-title").text())
    }

    @Test fun invalidAndMixedContainersRetainContent() {
        for (sample in listOf("$body\n\nExtra", body.replace("**42**", ""), body + "\n|X|1|2|".repeat(11))) {
            val raw = "::: metrics\n$sample\n:::"
            assertNull((parseMarkdown(raw).blocks.single() as CustomContainer).metricTable())
            val html = Jsoup.parse(generateMarkdownHtml(raw))
            assertTrue(html.select(".md-metrics").isEmpty())
            assertTrue(html.text().contains("Sales"))
        }
        for (sample in listOf("> [!metrics]\n> text", "```\n$source\n```", source.dropLast(3))) {
            assertFalse(parseMarkdown(sample).blocks.any { it is CustomContainer })
        }
    }
}
