package app.androidrik.rikkahub.tikz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TikzSvgCacheArchiveTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun cacheHitIsPinnedAndSurvivesCacheDeletion() {
        val filesDir = temp.root
        val code = "\\begin{tikzpicture}\\node {A};\\end{tikzpicture}"
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"></svg>"

        val name = TikzSvgCache.svgFileName(code)
        val cacheFile = File(File(filesDir, "tikz_cache"), name).apply {
            parentFile?.mkdirs()
            writeText(svg)
        }

        assertEquals(svg, TikzSvgCache.get(filesDir, code))
        val archived = File(File(filesDir, TikzSvgCache.ARCHIVE_DIR), name)
        assertTrue("Expected archive file to be created on cache hit", archived.isFile)
        assertEquals(svg, archived.readText())
        assertEquals(1, TikzSvgCache.archiveFileCount(filesDir))

        // Simulate storage cleanup deleting the whole tikz_cache directory
        assertTrue(File(filesDir, "tikz_cache").deleteRecursively())
        assertNull(File(filesDir, "tikz_cache").takeIf { it.exists() })
        assertEquals("Archived preview must still replay after cache clear", svg, TikzSvgCache.get(filesDir, code))
    }

    @Test
    fun pinAllExistingProtectsUnviewedCachedImagesIdempotently() {
        val filesDir = temp.root
        val codes = listOf("img1", "img2", "img3")
        for (code in codes) {
            File(File(filesDir, "tikz_cache"), TikzSvgCache.svgFileName(code)).apply {
                parentFile?.mkdirs()
                writeText("<svg><!-- $code --></svg>")
            }
        }
        // No per-image get() call yet: pinAllExisting must protect all of them
        assertEquals(0, TikzSvgCache.archiveFileCount(filesDir))
        assertEquals(3, TikzSvgCache.pinAllExisting(filesDir))
        assertEquals(3, TikzSvgCache.pinAllExisting(filesDir))
        assertEquals(3, TikzSvgCache.archiveFileCount(filesDir))
    }

    @Test
    fun uncachedCodeReturnsNullWithoutThrowing() {
        assertNull(TikzSvgCache.get(temp.root, "nonexistent-${System.nanoTime()}"))
    }

}
