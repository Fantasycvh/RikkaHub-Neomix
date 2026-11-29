package app.androidrik.rikkahub.utils

import app.androidrik.common.tokenizer.TokenizerRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class TokenCountDiskCacheTest {
    @get:Rule val folder = TemporaryFolder()
    @After fun release() = TokenizerRegistry.release()
    private val text = "a".repeat(64)

    private fun install(vararg tokens: String) {
        TokenizerRegistry.release()
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gz ->
            tokens.forEach { token ->
                val bytes = token.toByteArray()
                gz.write(bytes.size)
                gz.write(bytes)
            }
        }
        check(TokenizerRegistry.install(out.toByteArray().inputStream()))
    }

    @Test fun `same vocabulary size with different data cannot reuse persisted counts`() {
        install("a", "b", "aa")
        val firstKey = TokenizerRegistry.current!!.cacheKey
        val dir = folder.newFolder()
        TokenCountDiskCache.attach(dir)
        TokenCountDiskCache.put(text, 32)
        assertEquals(32, TokenCountDiskCache.get(text))
        TokenCountDiskCache.flush()
        val file = File(dir, "token_counts.v2.bin")
        val deadline = System.nanoTime() + 3_000_000_000L
        while (!file.isFile && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue("cache was not persisted", file.isFile)
        TokenCountDiskCache.attach(dir)
        assertEquals(32, TokenCountDiskCache.get(text))

        install("a", "b", "ab")
        assertEquals(3, TokenizerRegistry.current!!.vocabSize)
        assertNotEquals(firstKey, TokenizerRegistry.current!!.cacheKey)
        assertNull(TokenCountDiskCache.get(text))
        TokenCountDiskCache.onTokenizerReady()
        assertNull(TokenCountDiskCache.get(text))
        TokenCountDiskCache.attach(dir)
        assertNull(TokenCountDiskCache.get(text))
    }

    @Test fun `released tokenizer cannot read old counts`() {
        install("a", "b", "aa")
        TokenCountDiskCache.attach(folder.newFolder())
        TokenCountDiskCache.put(text, 32)
        TokenizerRegistry.release()
        assertNull(TokenCountDiskCache.get(text))
    }
}
