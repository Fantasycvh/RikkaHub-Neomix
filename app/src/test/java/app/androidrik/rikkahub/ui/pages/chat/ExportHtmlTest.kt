package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlinx.coroutines.runBlocking

/**
 * T1（包 5）HTML export contract (design §8.5):
 * cached TikZ becomes inline vector SVG, uncached TikZ falls back to source, and html cards are
 * exported as self-contained sandboxed iframes with local libraries inlined.
 */
class ExportHtmlTest {

    private val tikzBlock = """
        ```tikz
        \begin{tikzpicture}
        \draw (0,0) -- (1,1);
        \end{tikzpicture}
        ```
    """.trimIndent()

    @Test
    fun `uncached tikz exports as escaped source block`() = runBlocking {
        val html = renderTikzHtml(tikzBlock) { null }
        assertTrue(html.contains("language-tikz"))
        assertTrue(html.contains("\\begin{tikzpicture}"))
        assertFalse(html.contains("<svg"))
    }

    @Test
    fun `cached tikz exports as inline vector svg`() = runBlocking {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"></svg>"
        val html = renderTikzHtml(tikzBlock) { svg }
        assertTrue(html.contains(svg))
        assertFalse(html.contains("language-tikz"))
    }

    @Test
    fun `local script references are inlined for offline export`() {
        val document = "<html><body><script src=\"${CARD_ASSET_BASE_URL}chart.umd.min.js\"></script></body></html>"
        val inlined = inlineCardLocalAssets(document) { path ->
            if (path == "chart.umd.min.js") "console.log('chart')".toByteArray() else null
        }
        assertFalse(inlined.contains("src=\"${CARD_ASSET_BASE_URL}chart.umd.min.js\""))
        assertTrue(inlined.contains("<script>console.log('chart')</script>"))
    }

    @Test
    fun `unknown or traversal asset paths are dropped, never inlined`() {
        val document = "<script src=\"${CARD_ASSET_BASE_URL}../secret.js\"></script>"
        val inlined = inlineCardLocalAssets(document) { "any".toByteArray() }
        assertFalse(inlined.contains("../secret.js"))
        assertFalse(inlined.contains("<script>"))
    }

    @Test
    fun `stylesheet links become inline style with base64 fonts`() {
        val fontBytes = byteArrayOf(1, 2, 3)
        val css = "@font-face{src:url(fonts/KaTeX_Main-Regular.woff2)}"
        val document = "<link rel=\"stylesheet\" href=\"${CARD_ASSET_BASE_URL}katex.min.css\">"
        val inlined = inlineCardLocalAssets(document) { path ->
            when {
                path == "katex.min.css" -> css.toByteArray()
                path == "fonts/KaTeX_Main-Regular.woff2" -> fontBytes
                else -> null
            }
        }
        assertTrue(inlined.contains("<style>"))
        assertFalse(inlined.contains("<link"))
        assertTrue(inlined.contains("data:font/woff2;base64," + Base64.getEncoder().encodeToString(fontBytes)))
    }

    @Test
    fun `iframe srcdoc is attribute-escaped and sandboxed`() {
        val iframe = buildCardExportIframe("<p class=\"x\">hi & bye</p>", "Card \"title\"")
        assertTrue(iframe.startsWith("<iframe sandbox=\"allow-scripts\""))
        assertTrue(iframe.contains("&lt;p class=&quot;x&quot;&gt;hi &amp; bye&lt;/p&gt;"))
        assertFalse(iframe.contains("srcdoc=\"<p"))
    }

    @Test
    fun `tikz fallback block escapes raw markup`() {
        val block = tikzSourceFallbackBlock("\\node {a < b};")
        assertTrue(block.contains("&lt;"))
        assertFalse(block.contains("a < b"))
    }
}
