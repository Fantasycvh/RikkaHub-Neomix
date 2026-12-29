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

    @Test fun enhancedSemanticChangeTagsAnd4thColSparklineParseAndExport() {
        assertEquals(MetricChangeDisplay("-18%", MetricChangeTone.GOOD), parseMetricSemanticChange("-18% [good]"))
        assertEquals(MetricChangeDisplay("+5%", MetricChangeTone.BAD), parseMetricSemanticChange("+5% [BAD]"))
        // Never infer good/bad from + or - without explicit tag.
        assertEquals(MetricChangeDisplay("-18%", MetricChangeTone.NEUTRAL), parseMetricSemanticChange("-18%"))
        assertEquals(listOf(10.0, 20.5, 15.0), parseSparklineValues("10, 20.5, 15"))
        assertNull(parseSparklineValues("10,20"))

        val enhanced = """
            ::: metrics Q2 KPI
            | Metric | Value | Change | Trend |
            | --- | --- | --- | --- |
            | Latency | 42 ms | -18% [good] | 60,55,48,42 |
            | Errors | 1.2% | +0.3% [bad] | SLA 1.0% |
            :::
        """.trimIndent()
        val container = parseMarkdown(enhanced).blocks.single() as CustomContainer
        val table = checkNotNull(container.metricTable())
        assertEquals(4, table.header.size)

        val html = Jsoup.parse(generateMarkdownHtml(enhanced))
        assertEquals(1, html.select(".md-metrics .md-metric-good").size)
        assertEquals(1, html.select(".md-metrics .md-metric-bad").size)
        assertEquals("-18%", html.select(".md-metrics .md-metric-good").text())
        assertEquals(1, html.select(".md-metrics svg.md-inline-spark").size)
        assertTrue(html.text().contains("SLA 1.0%"))
    }
}
