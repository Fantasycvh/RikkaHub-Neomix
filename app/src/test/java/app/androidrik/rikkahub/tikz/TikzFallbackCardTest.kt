package app.androidrik.rikkahub.tikz

import java.io.File
import java.security.MessageDigest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T1（包 5）contract: historical TikZ blocks are read-only.
 *
 * Regression guard for design §8.4 invariant 2: an uncached TikZ environment must never be
 * handed to KaTeX (that produced red error text); it always degrades to the source card.
 */
class TikzFallbackCardTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `a missing version marker cannot destroy restored historical diagrams`() {
        val root = temp.newFolder()
        val directory = File(root, "tikz_cache")
        assertNull(TikzSvgCache.get(root, "missing"))
        assertTrue(!directory.exists())
        directory.mkdir()
        val key = MessageDigest.getInstance("SHA-256").digest("v9:diagram".toByteArray()).toHexString()
        File(directory, "$key.svg").writeText(validSvg)
        val marker = File(directory, "tikz_cache_v8").apply { writeText("old") }
        assertEquals(validSvg, TikzSvgCache.get(root, " diagram "))
        assertEquals("old", marker.readText())
        assertEquals(2, directory.list()!!.size)
    }

    private val validSvg = """
        <svg xmlns="http://www.w3.org/2000/svg" width="120" height="60" viewBox="0 0 120 60">
          <rect x="0" y="0" width="120" height="60" fill="#fff"/>
          <circle cx="60" cy="30" r="20" fill="#333"/>
        </svg>
    """.trimIndent()

    @Test
    fun `missing cache degrades to the source card`() {
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode(null))
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode(""))
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode("   \n "))
    }

    @Test
    fun `broken cache payload degrades to the source card instead of error text`() {
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode("<svg") { false })
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode("not an svg at all") { false })
    }

    @Test
    fun `validated cache payload selects the vector path`() {
        // AndroidSVG 的 XML 解析不可用于纯 JVM 单测，走注入的校验器验证分流契约；
        // 真实解析由设备/界面回归覆盖。
        assertEquals(TikzLegacyMode.CACHED_SVG, resolveTikzLegacyMode(validSvg) { it != null })
        assertEquals(TikzLegacyMode.SOURCE_CARD, resolveTikzLegacyMode(validSvg) { false })
    }

    @Test
    fun `dimension guard rejects zero and non-positive sizes`() {
        assertTrue(!isValidSvgDimension(0f, 60f))
        assertTrue(!isValidSvgDimension(-1f, 60f))
        assertTrue(!isValidSvgDimension(120f, Float.NaN))
        assertTrue(!isValidSvgDimension(MAX_SVG_DIMENSION + 1f, 60f))
        assertTrue(isValidSvgDimension(120f, 60f))
    }

    @Test
    fun `tolerant svg parser rejects null or blank payloads`() {
        assertNull(parseValidTikzSvg(null))
        assertNull(parseValidTikzSvg("  "))
    }

    @Test
    fun `tikz environments are still detected so they never reach katex`() {
        assertTrue(TikzDiagramDetector.isDiagramCode("\\begin{tikzpicture}\\draw (0,0) -- (1,1);\\end{tikzpicture}"))
        assertTrue(
            TikzDiagramDetector.shouldRenderFence(
                "tikz",
                "\\begin{tikzpicture}\\draw (0,0) -- (1,1);\\end{tikzpicture}",
            ),
        )
    }
}
