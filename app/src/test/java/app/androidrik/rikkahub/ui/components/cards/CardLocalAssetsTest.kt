package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class CardLocalAssetsTest {
    @Test
    fun `whitelist accepts bundled Scheme C libs and fonts`() {
        assertEquals(
            "chart.umd.min.js",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}chart.umd.min.js"),
        )
        assertEquals(
            "katex.min.js",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}katex.min.js"),
        )
        assertEquals(
            "katex.min.css",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}katex.min.css"),
        )
        assertEquals(
            "katex-auto-render.min.js",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}katex-auto-render.min.js"),
        )
        assertEquals(
            "mhchem.min.js",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}mhchem.min.js"),
        )
        assertEquals(
            "rikka-plot.min.js",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}rikka-plot.min.js"),
        )
        assertEquals(
            "fonts/KaTeX_Main-Regular.woff2",
            CardLocalAssets.resolveAllowedAssetPath("${CARD_ASSET_BASE_URL}fonts/KaTeX_Main-Regular.woff2"),
        )
        for (asset in listOf("rikka-geo.min.js", "smiles-drawer.min.js", "rikka-chem.min.js", "rikka-diag.min.js", "rikka-edu.min.js")) {
            assertEquals(asset, CardLocalAssets.resolveAllowedAssetPath(CARD_ASSET_BASE_URL + asset))
        }
        val root = listOf(java.io.File("src/main/assets/cards"), java.io.File("app/src/main/assets/cards"))
            .first { it.isDirectory }
        assertEquals(31, CardLocalAssets.ALLOWED_ASSET_PATHS.size)
        CardLocalAssets.ALLOWED_ASSET_PATHS.forEach { assertTrue(it, root.resolve(it).isFile) }
    }

    @Test
    fun `whitelist rejects traversal encoded segments wrong host and non-assets`() {
        assertNull(CardLocalAssets.resolveAllowedAssetPath("http://cards.rikkahub.invalid/assets/chart.umd.min.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://rikkahub.local/assets/html/mermaid.min.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://cards.rikkahub.invalid/assets/../html/mermaid.min.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://cards.rikkahub.invalid/assets/%2e%2e/katex.min.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://cards.rikkahub.invalid/assets/fonts/KaTeX_Main-Regular.ttf"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://cards.rikkahub.invalid/assets/unknown.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://cards.rikkahub.invalid:8443/assets/katex.min.js"))
        assertNull(CardLocalAssets.resolveAllowedAssetPath("https://user@cards.rikkahub.invalid/assets/katex.min.js"))
    }

    @Test
    fun `external proxy blocks non-public IPs and rejects executable content types`() {
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("127.0.0.1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("10.0.0.1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("100.64.0.1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("169.254.169.254")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("172.16.5.4")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("192.168.1.1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("::1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("fc00::1")))
        assertTrue(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("fe80::1")))
        assertTrue(
            CardExternalResourceProxy.isBlockedIpAddress(
                InetAddress.getByAddress(
                    byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 127, 0, 0, 1),
                ),
            ),
        )

        assertFalse(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("1.1.1.1")))
        assertFalse(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("93.184.216.34")))
        assertFalse(CardExternalResourceProxy.isBlockedIpAddress(InetAddress.getByName("2606:4700:4700::1111")))

        assertTrue(CardExternalResourceProxy.isAllowedStaticContentType("image/png"))
        assertTrue(CardExternalResourceProxy.isAllowedStaticContentType("image/webp; charset=binary"))
        assertTrue(CardExternalResourceProxy.isAllowedStaticContentType("font/woff2"))
        assertTrue(CardExternalResourceProxy.isAllowedStaticContentType("text/css; charset=utf-8"))
        assertFalse(CardExternalResourceProxy.isAllowedStaticContentType("text/javascript"))
        assertFalse(CardExternalResourceProxy.isAllowedStaticContentType("application/javascript"))
        assertFalse(CardExternalResourceProxy.isAllowedStaticContentType("application/ecmascript"))
        assertFalse(CardExternalResourceProxy.isAllowedStaticContentType("text/html"))
        assertFalse(CardExternalResourceProxy.isAllowedStaticContentType("application/xhtml+xml"))
    }
}
