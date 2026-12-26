package app.androidrik.rikkahub.data.search

import app.androidrik.search.SearchResult
import app.androidrik.search.SearchResultImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SearchImageCacheTest {

    private lateinit var tempRoot: File
    private lateinit var filesDir: File
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("search-image-cache-test").toFile()
        filesDir = File(tempRoot, "files").apply { mkdirs() }
        cacheDir = File(tempRoot, "cache").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun `concurrent cache and region requests share completed files only`() = runBlocking {
        val hits = AtomicInteger()
        val url = "https://cdn.deepseek.test/img/one"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            hits.incrementAndGet()
            val html = chain.request().url.encodedPath == "/login"
            val type = if (html) "text/html" else "image/png"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", type)
                .body((if (html) "<html>login</html>" else "complete").toResponseBody(type.toMediaType()))
                .build()
        }.build()
        val cache = SearchImageCache(filesDir, cacheDir, client)
        val image = SearchResultImage(url = url, thumbnailUrl = "$url/thumb")
        val item = SearchResult.SearchResultItem("test", url, "", image = image)
        val result = SearchResult(items = List(4) { item })
        List(4) { async { cache.cacheResultImages(result) } }.awaitAll()
        assertEquals(1, hits.get())
        assertEquals(1, cache.stats().fileCount)

        val regionUrl = "$url/region"
        val dir = File(cacheDir, "search_region_tmp").apply { mkdirs() }
        File(dir, "${SearchImageCache.sha256Hex(regionUrl)}.tmp").writeText("partial")
        val regions = List(4) { async { cache.getOrDownloadTempFile(regionUrl).getOrThrow() } }.awaitAll()
        assertEquals("complete", regions.distinct().single().readText())
        assertEquals(2, hits.get())

        val login = "https://cdn.deepseek.test/login"
        cache.cacheResultImages(SearchResult(items = listOf(item.copy(image = image.copy(url = login)))))
        assertNull(cache.resolveLocalFile(login))
        assertNotNull(cache.resolveLocalFile("$url/thumb"))
    }

    @Test
    fun `clear invalidates downloads still waiting for their response`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(Unit)
            check(release.await(10, TimeUnit.SECONDS))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "image/png").body("complete".toResponseBody()).build()
        }.build()
        val cache = SearchImageCache(filesDir, cacheDir, client)
        val url = "https://cdn.deepseek.test/img/in-flight"
        val job = async { cache.cacheResultImages(SearchResult(items = emptyList(), images = listOf(url))) }
        try {
            withTimeout(5_000) { started.await() }
            cache.clear()
        } finally {
            release.countDown()
        }
        job.await()
        assertNull(cache.resolveLocalFile(url))
        assertEquals(0, cache.stats().fileCount)
    }

    @Test
    fun `caches primary image url and falls back to thumbnailUrl when primary returns 410`() = runBlocking {
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x01, 0x02, 0x03, 0x04,
        )
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val (code, body, contentType) = when (url) {
                    "https://cdn.deepseek.test/img/1" -> Triple(200, pngBytes, "image/png")
                    "https://cdn.deepseek.test/img/2" -> Triple(410, ByteArray(0), "text/plain")
                    "https://cdn.deepseek.test/thumb/2" -> Triple(200, pngBytes, "image/png")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .header("Content-Type", contentType)
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        val cache = SearchImageCache(filesDir = filesDir, cacheDir = cacheDir, okHttpClient = client)
        cache.cacheResultImages(
            SearchResult(
                items = listOf(
                    SearchResult.SearchResultItem(
                        title = "One",
                        url = "https://example.com/1",
                        text = "t1",
                        image = SearchResultImage(
                            url = "https://cdn.deepseek.test/img/1",
                            thumbnailUrl = "https://cdn.deepseek.test/thumb/1",
                        ),
                    ),
                    SearchResult.SearchResultItem(
                        title = "Two",
                        url = "https://example.com/2",
                        text = "t2",
                        image = SearchResultImage(
                            url = "https://cdn.deepseek.test/img/2",
                            thumbnailUrl = "https://cdn.deepseek.test/thumb/2",
                        ),
                    ),
                    SearchResult.SearchResultItem(
                        title = "Three",
                        url = "https://example.com/3",
                        text = "t3",
                        image = SearchResultImage(url = "https://cdn.deepseek.test/missing"),
                    ),
                ),
            )
        )

        val cachedOne = cache.resolveLocalFile("https://cdn.deepseek.test/img/1")
        assertNotNull(cachedOne)
        assertTrue(cachedOne!!.name.endsWith(".png"))
        assertNull("主图命中时不再重复下载缩略图", cache.resolveLocalFile("https://cdn.deepseek.test/thumb/1"))

        assertNull(cache.resolveLocalFile("https://cdn.deepseek.test/img/2"))
        assertNotNull("主图 410 时应自动回退缓存缩略图", cache.resolveLocalFile("https://cdn.deepseek.test/thumb/2"))

        assertEquals(2, cache.stats().fileCount)
        assertEquals(cachedOne, SearchImageCache.resolveLocalFromFilesDir(filesDir, "https://cdn.deepseek.test/img/1"))

        cache.clear()
        assertEquals(0, cache.stats().fileCount)
        assertNull(cache.resolveLocalFile("https://cdn.deepseek.test/img/1"))
    }

    @Test
    fun `prunes oldest entries when exceeding maxFiles or maxBytes`() = runBlocking {
        val payload = ByteArray(64) { 0x2A }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/jpeg")
                    .body(payload.toResponseBody("image/jpeg".toMediaType()))
                    .build()
            }
            .build()

        val cache = SearchImageCache(
            filesDir = filesDir,
            cacheDir = cacheDir,
            okHttpClient = client,
            maxFiles = 2,
            maxBytes = 1024L,
        )

        listOf(
            "https://cdn.deepseek.test/a",
            "https://cdn.deepseek.test/b",
            "https://cdn.deepseek.test/c",
        ).forEachIndexed { idx, url ->
            cache.cacheResultImages(
                SearchResult(
                    items = listOf(
                        SearchResult.SearchResultItem(
                            title = "Item $idx",
                            url = "https://example.com/$idx",
                            text = "t",
                            image = SearchResultImage(url = url),
                        )
                    )
                )
            )
            // 保证各文件 mtime 严格递增
            cache.resolveLocalFile(url)?.setLastModified(1_000_000L + idx * 1000L)
        }

        // 再触发一次带新图的写操作以按最新 mtime 校验淘汰
        cache.cacheResultImages(
            SearchResult(
                items = listOf(
                    SearchResult.SearchResultItem(
                        title = "Item d",
                        url = "https://example.com/d",
                        text = "t",
                        image = SearchResultImage(url = "https://cdn.deepseek.test/d"),
                    )
                )
            )
        )

        val stats = cache.stats()
        assertEquals(2, stats.fileCount)
        assertFalse(cache.resolveLocalFile("https://cdn.deepseek.test/a") != null)
        assertNotNull(cache.resolveLocalFile("https://cdn.deepseek.test/d"))
    }

    @Test
    fun `getOrDownloadTempFile reuses persistent cache before hitting network`() = runBlocking {
        var hits = 0
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5, 6, 7, 8)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                hits++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/jpeg")
                    .body(bytes.toResponseBody("image/jpeg".toMediaType()))
                    .build()
            }
            .build()

        val cache = SearchImageCache(filesDir = filesDir, cacheDir = cacheDir, okHttpClient = client)
        val url = "https://cdn.deepseek.test/img/cached"
        cache.cacheResultImages(
            SearchResult(
                items = listOf(
                    SearchResult.SearchResultItem(
                        title = "Cached",
                        url = "https://example.com/c",
                        text = "t",
                        image = SearchResultImage(url = url),
                    )
                )
            )
        )
        assertEquals(1, hits)

        val resolved = cache.getOrDownloadTempFile(url).getOrThrow()
        assertEquals(1, hits)
        assertTrue(resolved.absolutePath.contains("search_image_cache"))

        val uncachedUrl = "https://cdn.deepseek.test/img/uncached"
        val tempFile = cache.getOrDownloadTempFile(uncachedUrl).getOrThrow()
        assertEquals(2, hits)
        assertTrue(tempFile.absolutePath.contains("search_region_tmp"))
    }
}
