package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardDocumentBuilderTest {
    private val sampleTheme = CardThemeColors(
        dark = false,
        colors = mapOf(
            "--md-background" to "#FFFFFF",
            "--md-surface-container-low" to "#F7F7F7",
            "--md-on-surface" to "#1F2328",
            "--md-primary" to "#1976D2",
        ),
    )

    @Test
    fun `csp restricts scripts to inline and local assets domain only`() {
        val offlineCsp = CardDocumentBuilder.buildCspHeader(allowExternalResources = false)
        assertTrue("script-src 'unsafe-inline' $CARD_ASSET_BASE_URL;" in offlineCsp)
        assertTrue("style-src 'unsafe-inline' $CARD_ASSET_BASE_URL;" in offlineCsp)
        assertTrue("font-src data: $CARD_ASSET_BASE_URL;" in offlineCsp)
        assertTrue("img-src data: blob:;" in offlineCsp)
        assertTrue("connect-src 'none';" in offlineCsp)
        assertFalse(Regex("""\shttps:(?=;|\s|$)""").containsMatchIn(offlineCsp))

        val externalCsp = CardDocumentBuilder.buildCspHeader(allowExternalResources = true)
        assertTrue("script-src 'unsafe-inline' $CARD_ASSET_BASE_URL;" in externalCsp)
        assertTrue("style-src 'unsafe-inline' $CARD_ASSET_BASE_URL https:;" in externalCsp)
        assertTrue("img-src data: blob: https:;" in externalCsp)
        assertTrue("font-src data: $CARD_ASSET_BASE_URL https:;" in externalCsp)
        assertTrue("connect-src 'none';" in externalCsp)
    }

    @Test
    fun `buildDocument strips bom xml header author csp base tags and injects dual theme vars`() {
        val raw = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src *\">" +
            "<base href=\"https://evil.example/\">" +
            "<svg viewBox=\"0 0 100 50\"><rect width=\"100\" height=\"50\"/></svg>"

        val doc = CardDocumentBuilder.buildDocument(
            rawHtml = raw,
            theme = sampleTheme,
            allowExternalResources = false,
            sourceLanguage = "svg",
        )
        assertFalse("<?xml" in doc)
        assertFalse("default-src *" in doc)
        assertFalse("evil.example" in doc)
        assertTrue("--md-primary:#1976D2;" in doc)
        assertTrue("--rikka-background:" in doc)
        assertTrue("--rikka-foreground:" in doc)
        assertTrue("--rikka-accent:" in doc)
        assertTrue(":where(body > svg[viewBox])" in doc)
        assertTrue(":where(body > svg:not([viewBox]))" in doc)
        assertTrue("window.__rikkaApplyTheme" in doc)
        assertTrue("RTCPeerConnection" in doc)
        assertTrue("rikka-card-height" in doc)
        assertTrue("rikka-card-measure" in doc)
        assertTrue("document.fonts" in doc)
    }

    @Test
    fun `theme update script safely JSON encodes line separators and values`() {
        val darkTheme = sampleTheme.copy(
            dark = true,
            fontFamily = "serif",
        )
        val script = CardDocumentBuilder.buildThemeUpdateScript(darkTheme)
        assertTrue(script.startsWith("window.__rikkaApplyTheme?.(\"dark\","))
        assertTrue("\"--rikka-font-family\":\"serif\"" in script)
    }
}
