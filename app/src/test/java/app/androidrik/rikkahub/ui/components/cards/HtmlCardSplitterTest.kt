package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlCardSplitterTest {
    @Test fun ordinaryCodeSamplesNeedNoCardButCannotMaskLaterTextOnlyFences() {
        val code = "内联 `x`\n\n```kotlin\nprintln(42)\n```\n\n".repeat(200)
        assertFalse(HtmlCardSplitter.hasHtmlCard(code))
        assertEquals(listOf(MessagePiece.Markdown(code)), HtmlCardSplitter.split(code))
        for (language in listOf("HtMl-CaRd", "RIKKA-STATUS", "rikka-card", "htm", "html")) {
            for (ticks in listOf("````", "~~~~~")) {
                val source = code + "$ticks\u2003$language collapsed\n纯文字\n$ticks"
                assertTrue(HtmlCardSplitter.hasHtmlCard(source))
                val explicit = '-' in language
                assertEquals(explicit, HtmlCardSplitter.hasHtmlCard(source, false, false))
                val card = HtmlCardSplitter.split(source).last() as MessagePiece.HtmlCard
                assertEquals("纯文字", card.html)
                assertTrue(card.collapsedByDefault)
            }
        }
    }

    @Test fun rawAndEscapedCardsRemainCandidatesWithoutAnyCodeFence() {
        assertTrue(HtmlCardSplitter.hasHtmlCard("&LT;html&gt;Hi&lt;/html&gt;", false, true))
        assertFalse(HtmlCardSplitter.hasHtmlCard("&lt;html&gt;Hi&lt;/html&gt;", true, false))
        assertTrue(HtmlCardSplitter.hasHtmlCard("<svg><path d=\"M0 0\"/></svg>", false, false))
    }

    @Test fun nestedCardsStayInsideCalloutsAndStructuredContainers() {
        val callout = "::: tip\n```html-card\n<div>Hi</div>\n```\n:::"
        assertEquals(listOf(MessagePiece.Markdown(callout)), HtmlCardSplitter.split(callout, true, true))
        val tabs = "::: tabs\n::: tab Demo\n```html-card\n<div>Tab</div>\n```\n:::\n:::"
        assertEquals(listOf(MessagePiece.Markdown(tabs)), HtmlCardSplitter.split(tabs, true, true))
    }

    @Test
    fun `explicit card and svg fences split even when plain html fences are disabled`() {
        val text = """
            Before card
            ```html-card
            <!-- title: Quadratic Explorer -->
            <div>Hi</div>
            ```
            Middle
            ```svg
            <svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="20"/></svg>
            ```
            ```html
            <div>Plain fenced HTML</div>
            ```
        """.trimIndent()

        val pieces = HtmlCardSplitter.split(text, autoRenderFencedHtml = false, autoRenderRawHtml = false)
        val cards = pieces.filterIsInstance<MessagePiece.HtmlCard>()
        assertEquals(2, cards.size)
        assertEquals("Quadratic Explorer", cards[0].title)
        assertEquals("html", cards[0].sourceLanguage)
        assertNull(cards[1].title)
        assertEquals("svg", cards[1].sourceLanguage)
        val trailing = pieces.last() as MessagePiece.Markdown
        assertTrue("```html" in trailing.content)
    }

    @Test
    fun `plain html fences and standalone raw html obey policy flags`() {
        val text = """
            ```html
            <title>Wave Sim</title>
            <canvas id="c"></canvas>
            ```

            <!DOCTYPE html>
            <html><body><h1>Standalone Title</h1><div style="color:red">Box</div></body></html>
        """.trimIndent()

        val splitAll = HtmlCardSplitter.split(text, autoRenderFencedHtml = true, autoRenderRawHtml = true)
        val cards = splitAll.filterIsInstance<MessagePiece.HtmlCard>()
        assertEquals(2, cards.size)
        assertEquals("Wave Sim", cards[0].title)
        assertEquals("Standalone Title", cards[1].title)

        assertFalse(HtmlCardSplitter.hasHtmlCard(text, autoRenderFencedHtml = false, autoRenderRawHtml = false))
    }

    @Test
    fun `code examples and inline backticks protect svg and div tags from splitting`() {
        val text = """
            Inline example `<svg viewBox="0 0 10 10"><rect width="10" height="10"/></svg>` in text.

                <div style="padding:8px">Indented code block example</div>

            ```xml
            <svg viewBox="0 0 10 10"><path d="M0 0 L10 10"/></svg>
            ```
        """.trimIndent()

        assertFalse(HtmlCardSplitter.hasHtmlCard(text, autoRenderFencedHtml = true, autoRenderRawHtml = true))
        val pieces = HtmlCardSplitter.split(text, autoRenderFencedHtml = true, autoRenderRawHtml = true)
        assertEquals(1, pieces.size)
        assertTrue(pieces.single() is MessagePiece.Markdown)
    }

    @Test
    fun `standalone balanced svg splits without plain html enabled and classifies scripted svg as html`() {
        val plainSvg = """
            Here is a vector diagram:
            <!-- title: Vector Orbit -->
            <svg viewBox="0 0 200 120"><g><circle cx="100" cy="60" r="30"/></g></svg>
            Done.
        """.trimIndent()
        val pieces = HtmlCardSplitter.split(plainSvg, autoRenderFencedHtml = false, autoRenderRawHtml = false)
        val card = pieces.filterIsInstance<MessagePiece.HtmlCard>().single()
        assertEquals("Vector Orbit", card.title)
        assertEquals("svg", card.sourceLanguage)

        val scriptedSvg = """<svg viewBox="0 0 10 10"><rect width="5" height="5"/><script>alert(1)</script></svg>"""
        val scriptedCard = HtmlCardSplitter.split(scriptedSvg, autoRenderFencedHtml = false, autoRenderRawHtml = false)
            .filterIsInstance<MessagePiece.HtmlCard>()
            .single()
        assertEquals("html", scriptedCard.sourceLanguage)
    }

    @Test
    fun `unclosed svg fence or unbalanced svg stays markdown`() {
        val unclosed = "```svg\n<svg viewBox=\"0 0 10 10\"><rect/></svg>"
        assertFalse(HtmlCardSplitter.hasHtmlCard(unclosed, autoRenderFencedHtml = true, autoRenderRawHtml = true))

        val brokenSvg = "```svg\n<svg><circle/><svg></svg>\n```"
        assertFalse(HtmlCardSplitter.hasHtmlCard(brokenSvg, autoRenderFencedHtml = true, autoRenderRawHtml = true))
    }

    @Test
    fun `collapsed modifier and long title sanitization work`() {
        val longTitle = "A".repeat(120)
        val text = "```html-card collapsed\n<h1><b>$longTitle</b> &amp; More</h1>\n<p>Body</p>\n```"
        val card = HtmlCardSplitter.split(text).filterIsInstance<MessagePiece.HtmlCard>().single()
        assertTrue(card.collapsedByDefault)
        assertEquals(80, card.title?.length)
    }
}
