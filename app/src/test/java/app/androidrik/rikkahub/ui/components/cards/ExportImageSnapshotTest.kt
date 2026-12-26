package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.ui.pages.chat.collectCardSnapshotRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1（包 5）PNG export snapshot bookkeeping: preheat and capture must agree on one stable key,
 * and the registry must never leak between exports.
 */
class ExportImageSnapshotTest {

    @Test
    fun `snapshot key is stable and content addressed`() {
        val a = CardExportSnapshots.key("<div>hi</div>", "html")
        assertEquals(a, CardExportSnapshots.key("<div>hi</div>", "HTML"))
        assertNotEquals(a, CardExportSnapshots.key("<div>hi!</div>", "html"))
        assertNotEquals(a, CardExportSnapshots.key("<div>hi</div>", "svg"))
        assertEquals(64, a.length)
    }

    @Test
    fun `request keeps the key aligned with its payload`() {
        val request = CardExportSnapshots.request("<div>x</div>", "html", allowExternalResources = false)
        assertEquals(CardExportSnapshots.key("<div>x</div>", "html"), request.key)
        assertEquals("<div>x</div>", request.html)
        assertEquals("html", request.sourceLanguage)
        assertTrue(!request.allowExternalResources)
    }

    @Test
    fun `registry starts empty and clears between exports`() {
        assertNull(CardExportSnapshots.get("missing"))
        CardExportSnapshots.clear()
        assertTrue(CardExportSnapshots.snapshot().isEmpty())
    }

    @Test
    fun `offscreen export theme stays light with a full palette`() {
        val theme = CardExportSnapshots.defaultTheme()
        assertTrue(!theme.dark)
        assertTrue(theme.colors["--md-on-surface"] != null)
        assertTrue(theme.colors.size >= 20)
        assertEquals(theme.colors["--md-on-surface"], theme.rikkaForeground)
    }

    @Test
    fun `snapshot requests include html cards and mermaid fences but skip svg`() {
        val text = """
            Before card.

            ```html-card
            <div id="c">interactive</div>
            ```

            ```svg
            <svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"></svg>
            ```

            ```mermaid
            graph TD; A-->B;
            ```
        """.trimIndent()
        val config = CardRenderConfig(
            enabled = true,
            autoRenderFencedHtml = true,
            autoRenderRawHtml = true,
            allowExternalResources = false,
            maxActiveCards = 2,
        )
        val requests = collectCardSnapshotRequests(listOf(UIMessage.user(text)), config)
        assertEquals(2, requests.size)
        assertTrue(requests.any { it.sourceLanguage == "mermaid" && it.html.contains("A-->B") })
        assertTrue(requests.none { it.sourceLanguage == "svg" })
        assertTrue(requests.none { it.html.contains("A-->B") && it.sourceLanguage != "mermaid" })
    }
}
