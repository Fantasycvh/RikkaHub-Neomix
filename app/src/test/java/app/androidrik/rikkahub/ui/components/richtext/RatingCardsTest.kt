package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.MarkdownBlock.CustomContainer
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.MarkdownStreamParser
import me.rerere.bettertext.markdown.parseMarkdown
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class RatingCardsTest {
    private val header = "::: rating Review\n|Task|Score|Max|Note|\n|---|---|---|---|\n"
    private fun parse(md: String) = parseMarkdown(md).blocks.single() as CustomContainer

    @Test fun explicitMaximaOrderZeroAndNeutralNotes() {
        val md = header + "|Z|0|5|[bad]|\n|A|8.50|10|A & B|\n|C|92|100|ok|\n:::"
        val data = checkNotNull(parse(md).ratingSpec())
        assertEquals(listOf(0.0, .85, .92), data.map { it.ratio })
        assertEquals("8.50 / 10", data[1].score)
        assertEquals("[bad]", data[0].note)
        val html = Jsoup.parse(generateMarkdownHtml(md))
        assertEquals(listOf("0.00", "85.00", "92.00"), html.select(".md-rating svg rect:last-child").map { it.attr("width") })
        assertTrue(html.select(".md-metric-bad").isEmpty())
        assertTrue("A &amp; B" in html.html())
    }

    @Test fun invalidValuesAndOversizedTablesFallBackInBothPaths() {
        for (body in listOf("|X|9|||\n", "|X|3|0||\n", "|X|-1|5||\n", "|X|5.00000000000000001|5||\n",
            "|X|5%|10||\n", "|X|1e-400|1||\n", "|X|4|5||\n".repeat(21), "|X|4|5||\n\nextra\n")) {
            val md = header + body + ":::"
            assertNull(md, parse(md).ratingSpec())
            val html = Jsoup.parse(generateMarkdownHtml(md))
            assertTrue(md, html.select(".md-rating").isEmpty())
            assertTrue(md, html.select("table").isNotEmpty())
        }
    }

    @Test fun streamOnlyPromotesCompleteUnprotectedTable() {
        val md = "::: rating\n|Item|Score|Max|\n|---|---|---|\n|A|1|2|\n:::"
        val stream = MarkdownStreamParser()
        assertNull((stream.parse(md.dropLast(3), streaming = true).blocks.single() as CustomContainer).ratingSpec())
        val block = stream.parse(md, streaming = false).blocks.single() as CustomContainer
        assertEquals(.5, block.ratingSpec()!!.single().ratio, 0.0)
        val table = block.children.single() as Table
        val hidden = TableCell(listOf(MarkdownInline.Spoiler(listOf(MarkdownInline.Text("1")))))
        assertNull(block.copy(children = listOf(table.copy(rows = listOf(table.rows.single().toMutableList().apply {
            set(1, hidden)
        })))).ratingSpec())
    }
}
