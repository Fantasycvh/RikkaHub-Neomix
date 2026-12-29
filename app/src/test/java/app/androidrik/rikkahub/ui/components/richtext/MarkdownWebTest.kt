package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import app.androidrik.rikkahub.ui.components.webview.WEB_VIEW_ASSET_URL
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MarkdownWebTest {
    @Test fun previewUsesTheSameSanitizedCalloutsInBothThemes() {
        for (theme in listOf(lightColorScheme(), darkColorScheme())) {
            val page = renderMarkdownPreviewDocument(readMarkTemplate(), "::: warn- Title\nbody\n:::", theme)
            assertTrue(page.contains("<details class=\"callout callout-warning\""))
            assertTrue(page.contains(".callout > summary"))
            assertFalse(page.contains("{{CALLOUT_CSS}}"))
            assertFalse(page.contains("bt-container"))
        }
    }


    private fun readMarkTemplate(): String {
        val appDir = listOf(File("."), File("app")).first { it.resolve("src/main/assets/html/mark.html").isFile }
        return appDir.resolve("src/main/assets/html/mark.html").readText(Charsets.UTF_8)
    }

    @Test
    fun `preview leaves template tokens inside markdown untouched`() {
        val html = renderMarkdownPreviewDocument(
            template = readMarkTemplate(),
            markdown = "`{{LOCAL_SCRIPTS}} {{PRIMARY_COLOR}} {{MERMAID_THEME}}`",
            colorScheme = lightColorScheme(),
        )
        assertTrue(html.contains("<code>{{LOCAL_SCRIPTS}} {{PRIMARY_COLOR}} {{MERMAID_THEME}}</code>"))
    }

    @Test
    fun `preview html uses local bundled assets and contains zero external CDNs`() {
        val template = readMarkTemplate()
        val html = renderMarkdownPreviewDocument(
            template = template,
            markdown = """
                # Preview Title

                Inline ${'$'}E = mc^2${'$'} and chemistry \ce{H2O}.

                ```mermaid
                graph TD; A-->B;
                ```

                [External](https://example.com)
            """.trimIndent(),
            colorScheme = lightColorScheme(),
        )
        assertFalse(html.contains("esm.sh", ignoreCase = true))
        assertFalse(html.contains("cdn.jsdelivr.net", ignoreCase = true))
        assertTrue(html.contains("$WEB_VIEW_ASSET_URL/cards/katex.min.css"))
        assertTrue(html.contains("$WEB_VIEW_ASSET_URL/cards/katex.min.js"))
        assertTrue(html.contains("$WEB_VIEW_ASSET_URL/cards/mhchem.min.js"))
        assertTrue(html.contains("$WEB_VIEW_ASSET_URL/html/mermaid.min.js"))
        assertTrue(html.contains("theme: 'default'"))
        assertFalse(html.contains("{{CONTENT_HTML}}"))
    }

    @Test
    fun `preview html sanitizes scripts and unclosed styles while matching dark theme`() {
        val template = readMarkTemplate()
        val html = renderMarkdownPreviewDocument(
            template = template,
            markdown = """
                Hello <script>alert(1)</script> world.

                <style>body{display:none!important}

                TAIL_MARKER_OK
            """.trimIndent(),
            colorScheme = darkColorScheme(),
        )
        val contentHtml = html.substringAfter("<div id=\"content\">").substringBefore("{{LOCAL_SCRIPTS}}")
        val contentBeforeFooterScript = contentHtml.substringBefore("<script>")
        assertFalse(contentBeforeFooterScript.contains("<script", ignoreCase = true))
        assertFalse(contentBeforeFooterScript.contains("<style", ignoreCase = true))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;") || !html.contains("alert(1)"))
        assertTrue(html.contains("TAIL_MARKER_OK"))
        assertTrue(html.contains("theme: 'dark'"))
        assertFalse(html.contains("mermaid.min.js"))
    }

    @Test
    fun `preview html renders batch 2 components safely in light and dark themes`() {
        val md = """
            ::: steps
            1. Step with <kbd>Alt+Enter</kbd> and ==highlight==.
            :::

            ::: tabs
            ::: tab One
            ||spoiler <img src="javascript:alert(1)" onerror="alert(2)">||[^ref]
            :::
            :::

            ```tree
            docs/
            └── guide.md # <script>bad</script>
            ```

            [^ref]: Clarification text
        """.trimIndent()
        val template = readMarkTemplate()
        for (theme in listOf(lightColorScheme(), darkColorScheme())) {
            val page = renderMarkdownPreviewDocument(template, md, theme)
            assertTrue(page.contains(".md-steps-list"))
            assertTrue(page.contains(".md-compare-grid"))
            assertTrue(page.contains(".md-spoiler"))
            assertTrue(page.contains("<kbd>Alt+Enter</kbd>"))
            assertTrue(page.contains("<mark>highlight</mark>"))
            assertTrue(page.contains("class=\"md-tab-panel\""))
            assertTrue(page.contains("class=\"md-file-tree\""))
            assertTrue(page.contains("<section class=\"footnotes\">"))
            val contentBody = page.substringAfter("<div id=\"content\">").substringBefore("<script>")
            assertFalse(contentBody.contains("onerror=", ignoreCase = true))
            assertFalse(contentBody.contains("javascript:", ignoreCase = true))
            assertFalse(contentBody.contains("<script", ignoreCase = true))
        }
    }
}
