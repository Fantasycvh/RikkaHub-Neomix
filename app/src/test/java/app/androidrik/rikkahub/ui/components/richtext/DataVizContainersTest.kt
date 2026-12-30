package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.markdown.parseMarkdown
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataVizContainersTest {
    @Test
    fun `progress parser accepts percentages and fractions and degrades on streaming or invalid input`() {
        val md = """
            ::: progress Release Gate
            | Task | Done | Note |
            | --- | --- | --- |
            | Core | 85% | On track [good] |
            | Docs | 860/1000 | Final pass |
            | Bonus | 120% | Exceeded |
            :::
        """.trimIndent()
        val closed = parseMarkdown(md).blocks.single() as CustomContainer
        val spec = checkNotNull(closed.progressSpec())
        assertEquals(3, spec.rows.size)
        assertEquals(0.85, spec.rows[0].ratio, 1e-6)
        assertEquals(MetricChangeTone.GOOD, spec.rows[0].note?.tone)
        assertEquals(0.86, spec.rows[1].ratio, 1e-6)
        assertEquals(1.2, spec.rows[2].ratio, 1e-6)

        val unclosed = MarkdownStreamParser().parse(md.dropLast(3), streaming = true).blocks.single() as CustomContainer
        assertNull(unclosed.progressSpec())

        val zeroDen = "::: progress\n|A|B|\n|---|---|\n|X|5/0|\n:::"
        assertNull((parseMarkdown(zeroDen).blocks.single() as CustomContainer).progressSpec())

        val html = Jsoup.parse(generateMarkdownHtml(md))
        assertEquals(1, html.select(".md-progress").size)
        assertEquals(3, html.select(".md-progress svg").size)
        assertEquals(1, html.select(".md-progress .md-metric-good").size)
        assertTrue(html.select("script").isEmpty())
    }

    @Test
    fun `ranking parser preserves original row order and exports offline SVG bars`() {
        val md = """
            ::: ranking Model Throughput
            | Model | Speed | Tier |
            | --- | --- | --- |
            | Small Model | 42.5 t/s | Fast |
            | Top Model | 95.0 t/s | Flagship |
            | Mid Model | 71.2 t/s | Balanced |
            :::
        """.trimIndent()
        val container = parseMarkdown(md).blocks.single() as CustomContainer
        val spec = checkNotNull(container.rankingSpec())
        // Must strictly preserve original table row order (never auto-sort).
        assertEquals(listOf("42.5 t/s", "95.0 t/s", "71.2 t/s"), spec.rows.map { it.displayValue })
        assertEquals(95.0, spec.maxValue, 0.0)

        val html = Jsoup.parse(generateMarkdownHtml(md))
        assertEquals(listOf("01", "02", "03"), html.select(".md-ranking-badge").eachText())
        assertEquals(3, html.select(".md-ranking svg").size)

        val allZero = "::: ranking\n|A|V|\n|---|---|\n|X|0|\n:::"
        assertNull((parseMarkdown(allZero).blocks.single() as CustomContainer).rankingSpec())
    }

    @Test
    fun `sparkline parser supports 2-col and 4-col tables and exports inline SVG`() {
        val twoCol = """
            ::: sparkline Memory Trend
            | Service | Series |
            | --- | --- |
            | Worker | 120, 140, 135, 160 |
            :::
        """.trimIndent()
        val s2 = checkNotNull((parseMarkdown(twoCol).blocks.single() as CustomContainer).sparklineSpec())
        assertEquals("160", s2.rows.single().currentValue)
        assertEquals(listOf(120.0, 140.0, 135.0, 160.0), s2.rows.single().values)

        val fourCol = """
            ::: sparkline System Health
            | Metric | Now | Trend | Delta |
            | --- | --- | --- | --- |
            | Latency | 34 ms | 48,44,40,36,34 | -18% [good] |
            | Errors | 2.1% | 1.0,1.4,1.8,2.1 | +0.7% [bad] |
            :::
        """.trimIndent()
        val s4 = checkNotNull((parseMarkdown(fourCol).blocks.single() as CustomContainer).sparklineSpec())
        assertEquals(2, s4.rows.size)
        assertEquals(MetricChangeTone.GOOD, s4.rows[0].change?.tone)
        assertEquals(MetricChangeTone.BAD, s4.rows[1].change?.tone)

        val html = Jsoup.parse(generateMarkdownHtml(fourCol))
        assertEquals(2, html.select(".md-sparkline-card").size)
        assertEquals(2, html.select(".md-sparkline svg.md-inline-spark").size)
        assertFalse(html.select(".md-sparkline-change.md-metric-good").isEmpty())
    }

    @Test fun malformedRatiosAndHiddenValuesFallBackToOrdinaryMarkdown() {
        assertNull(parseProgressRatio("1,2%"))
        assertNull(parseProgressRatio("1e300/1e-300"))
        assertNull(parseProgressRatio("1///2"))
        assertEquals(.86, parseProgressRatio("860/1,000")!!, 1e-9)
        val raw = "::: progress\n|Name|Value|\n|-|-|\n|X|42%|\n:::"
        val container = parseMarkdown(raw).blocks.single() as CustomContainer
        val tab = container.children.single() as me.rerere.bettertext.markdown.MarkdownBlock.Table
        val hidden = me.rerere.bettertext.markdown.TableCell(listOf(
            me.rerere.bettertext.markdown.MarkdownInline.Spoiler(listOf(me.rerere.bettertext.markdown.MarkdownInline.Text("42%")))))
        val modified = container.copy(children = listOf(tab.copy(rows = listOf(listOf(tab.rows[0][0], hidden)))))
        assertNull(modified.progressSpec())
    }
}
