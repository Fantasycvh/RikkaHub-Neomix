package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.richtext.exportTableColumns
import app.androidrik.rikkahub.ui.components.cards.fullCardCaptureScale
import app.androidrik.rikkahub.ui.components.cards.resolveSvgRenderSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportImagePlanTest {

    @Test
    fun `pages zip preserves order resolves name collisions and keeps output open`() {
        val file = java.nio.file.Files.createTempFile("page", ".png").toFile()
        try {
            file.writeText("page bytes")
            val pages = listOf("a.png", "a_2.png", "a.png").map { ExportedFile(file, it, "image/png") }
            val output = object : java.io.ByteArrayOutputStream() {
                override fun close() = error("Output belongs to the atomic writer")
            }
            writeExportPagesZip(pages, output)
            java.util.zip.ZipInputStream(output.toByteArray().inputStream()).use { zip ->
                for (name in listOf("a.png", "a_2.png", "a_3.png")) {
                    assertEquals(name, zip.nextEntry.name)
                    assertEquals("page bytes", zip.readBytes().decodeToString())
                }
                assertNull(zip.nextEntry)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun `planned page ranges cover exact total height and leave zero overflow gap`() {
        assertTrue(runCatching { computePlannedPageRanges(30_001, 15_000, 2) }.isFailure)
        assertEquals(2, computePlannedPageRanges(30_000, 15_000, 2).size)
        val twoPages = computePlannedPageRanges(totalHeightPx = 18_000, pageHeightPx = 15_000)
        assertEquals(listOf(0..14_999, 15_000..17_999), twoPages)
        assertEquals(18_000, nextOverflowStartOffset(twoPages))

        val singlePage = computePlannedPageRanges(totalHeightPx = 12_000, pageHeightPx = 15_000)
        assertEquals(listOf(0..11_999), singlePage)
        assertEquals(12_000, nextOverflowStartOffset(singlePage))
    }

    @Test
    fun `tall cards preserve the full source within output size and pixel limits`() {
        val scale = fullCardCaptureScale(1440, 2400, 24_000)
        assertEquals(8192.0, scale * 24_000, 0.001)
        assertTrue(scale * scale * 1440 * 24_000 <= 8_000_000)
        assertTrue(fullCardCaptureScale(1440, 9000, 10_000) < 1)
        assertTrue(runCatching { fullCardCaptureScale(1440, 100, 100_000) }.exceptionOrNull() is java.io.IOException)
    }

    @Test
    fun `resolveSvgRenderSize falls back to viewBox when width and height are absent`() {
        assertEquals(
            1080 to 720,
            resolveSvgRenderSize(
                docWidth = -1f,
                docHeight = -1f,
                viewBoxWidth = 600f,
                viewBoxHeight = 400f,
                targetWidthPx = 1080,
            ),
        )
        assertEquals(
            1620 to 810,
            resolveSvgRenderSize(
                docWidth = 800f,
                docHeight = -1f,
                viewBoxWidth = 400f,
                viewBoxHeight = 200f,
                targetWidthPx = 1620,
            ),
        )
        assertNull(
            resolveSvgRenderSize(
                docWidth = -1f,
                docHeight = -1f,
                viewBoxWidth = null,
                viewBoxHeight = null,
                targetWidthPx = 1080,
            ),
        )
        assertNull(
            resolveSvgRenderSize(
                docWidth = 60_000f,
                docHeight = 100f,
                viewBoxWidth = null,
                viewBoxHeight = null,
                targetWidthPx = 1080,
            ),
        )
    }

    @Test
    fun `wide export tables repeat the row key and preserve every column in order`() {
        for (count in 1..24) {
            val panels = exportTableColumns(count)
            assertTrue(panels.all { it.size in 1..4 && it.first() == 0 })
            assertEquals((1 until count).toList(), panels.flatMap { it.drop(1) })
        }
    }

    @Test
    fun `PNG preheat and capture consume the same card surrounded by both text fragments`() {
        val text = "before\n\n```html-card\n<div>diagram</div>\n```\n\nafter"
        val config = CardRenderConfig(true, true, true, false, 2)
        val plan = planImageExportText(listOf(UIMessage.user(text)), config)
        val pieces = plan.getValue(text)
        assertEquals("before", (pieces.first() as MessagePiece.Markdown).content.trim())
        assertEquals("after", (pieces.last() as MessagePiece.Markdown).content.trim())
        val card = pieces[1] as MessagePiece.HtmlCard
        assertEquals(card.html, imageSnapshotRequests(plan, config).single().html)
        val disabled = planImageExportText(listOf(UIMessage.user(text)), config.copy(enabled = false))
        assertEquals(text, (disabled.getValue(text).single() as MessagePiece.Markdown).content)
    }

    @Test
    fun `collectCardSnapshotRequests skips pure svg and includes impure svg html and mermaid`() {
        val text = """
            ```svg
            <svg viewBox="0 0 100 50"><rect width="100" height="50"/></svg>
            ```

            ```svg
            <svg viewBox="0 0 100 50"><style>rect{fill:red}</style><rect width="100" height="50"/></svg>
            ```

            ```svg
            <svg viewBox="0 0 100 50"><rect width="100" height="50" fill="var(--md-primary)"/></svg>
            ```

            ```html-card
            <div>card</div>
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
        assertEquals(4, requests.size)
        assertTrue(requests.any { it.sourceLanguage == "svg" && it.html.contains("<style>") })
        assertTrue(requests.any { it.sourceLanguage == "svg" && it.html.contains("var(--md-primary)") })
        assertTrue(requests.any { it.sourceLanguage == "html" && it.html.contains("<div>card</div>") })
        assertTrue(requests.any { it.sourceLanguage == "mermaid" })
    }
}
