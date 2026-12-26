package app.androidrik.rikkahub.data.search

import android.content.Context
import android.util.Log
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchResultImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "SearchImageCache"

data class SearchImageCacheStats(
    val fileCount: Int,
    val totalBytes: Long,
)

/**
 * 搜图结果本地可选缓存（默认关闭）。
 *
 * - 落盘目录：`filesDir/search_image_cache/`（与备份包 `images/`、`upload/` 隔离，也不会被系统 `cacheDir` 随时清掉）；
 * - 寻址方式：对图片 URL（`image.url` / `image.thumbnailUrl`）做 SHA-256 哈希映射，**不把本地路径写进给模型的 JSON**；
 * - UI 读取：[resolveCachedSearchImage] 供工具预览、手动搜图弹层、Markdown 内嵌图及全屏看图器零侵入优先读本地。
 */
class SearchImageCache(
    private val filesDir: File,
    private val cacheDir: File,
    private val okHttpClient: OkHttpClient,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxSingleDownloadBytes: Long = DEFAULT_MAX_SINGLE_BYTES,
) {
    private val storageDir = File(filesDir, CACHE_DIR_NAME)
    private val tempRegionDir = File(cacheDir, TEMP_REGION_DIR_NAME)
    private val writeMutex = Mutex()
    private val downloadClient: OkHttpClient = okHttpClient.newBuilder()
        .callTimeout(15, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun resolveLocalFile(url: String): File? = resolveLocalFromFilesDir(filesDir, url)

    suspend fun cacheResultImages(result: SearchResult) = withContext(Dispatchers.IO) {
        val candidates = result.items.mapNotNull { it.image }
            .ifEmpty {
                result.images.map { SearchResultImage(url = it) }
            }
        if (candidates.isEmpty()) return@withContext

        val semaphore = Semaphore(DOWNLOAD_CONCURRENCY)
        coroutineScope {
            candidates.map { image ->
                async {
                    semaphore.withPermit {
                        cacheOneCandidate(image)
                    }
                }
            }.awaitAll()
        }
        writeMutex.withLock {
            pruneIfNeeded()
        }
    }

    /**
     * 获取远端图片对应的可读本地文件（先查持久化缓存，未命中则下载到临时目录供区域框选使用）。
     */
    suspend fun getOrDownloadTempFile(url: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            resolveLocalFile(url)?.let { return@runCatching it }
            if (!tempRegionDir.exists()) tempRegionDir.mkdirs()
            val key = sha256Hex(url)
            tempRegionDir.listFiles()?.firstOrNull { it.nameWithoutExtension == key && it.isFile }?.let {
                return@runCatching it
            }
            val downloaded = downloadToDir(url, tempRegionDir, key)
            pruneTempRegionDir()
            downloaded
        }
    }

    suspend fun stats(): SearchImageCacheStats = withContext(Dispatchers.IO) {
        if (!storageDir.exists()) return@withContext SearchImageCacheStats(0, 0L)
        val files = storageDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        SearchImageCacheStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() },
        )
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            if (storageDir.exists()) {
                storageDir.listFiles()?.forEach { it.delete() }
            }
            indexForRoot(filesDir).clear()
        }
    }

    private suspend fun cacheOneCandidate(image: SearchResultImage) {
        val targets = listOfNotNull(
            image.url?.takeIf(::isHttpUrl),
            image.thumbnailUrl?.takeIf(::isHttpUrl),
        ).distinct()
        if (targets.isEmpty()) return

        var cachedPrimaryFile: File? = null
        for (url in targets) {
            val existing = resolveLocalFile(url)
            if (existing != null) {
                if (cachedPrimaryFile == null) cachedPrimaryFile = existing
                continue
            }
            try {
                if (!storageDir.exists()) storageDir.mkdirs()
                val key = sha256Hex(url)
                val file = downloadToDir(url, storageDir, key)
                indexForRoot(filesDir)[key] = file
                if (cachedPrimaryFile == null) cachedPrimaryFile = file
                // 主图（url）与缩略图（thumbnailUrl）共享一份即可：若主图成功，不再重复下缩略图
                if (url == image.url) break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w(TAG, "cache image skipped ($url): ${e.message}")
            }
        }
    }

    private fun downloadToDir(url: String, targetDir: File, key: String): File {
        if (!targetDir.exists()) targetDir.mkdirs()
        val request = Request.Builder().url(url).get().build()
        downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            val contentLength = response.header("Content-Length")?.toLongOrNull()
            if (contentLength != null && contentLength > maxSingleDownloadBytes) {
                throw IOException("Image exceeds max size ($contentLength bytes)")
            }
            val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
            val ext = extensionForContentType(contentType)
            val target = File(targetDir, "$key.$ext")
            val temp = File(targetDir, "$key.tmp")
            var written = 0L
            try {
                response.body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            written += count
                            if (written > maxSingleDownloadBytes) {
                                throw IOException("Image stream exceeds max size")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (written <= 0L) throw IOException("Empty image body")
                val finalTarget = if (ext == "bin") {
                    val detected = detectExtensionFromMagic(temp)
                    if (detected != null) File(targetDir, "$key.$detected") else target
                } else {
                    target
                }
                if (finalTarget.exists()) finalTarget.delete()
                if (!temp.renameTo(finalTarget)) {
                    throw IOException("Failed to rename temp image to ${finalTarget.name}")
                }
                finalTarget.setLastModified(System.currentTimeMillis())
                return finalTarget
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    private fun pruneIfNeeded() {
        if (!storageDir.exists()) return
        val files = storageDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() }
            ?.toMutableList()
            ?: return

        var totalBytes = files.sumOf { it.length() }
        val index = indexForRoot(filesDir)
        while (files.isNotEmpty() && (files.size > maxFiles || totalBytes > maxBytes)) {
            val oldest = files.removeAt(0)
            val len = oldest.length()
            if (oldest.delete()) {
                totalBytes -= len
                index.remove(oldest.nameWithoutExtension, oldest)
            }
        }
    }

    private fun pruneTempRegionDir() {
        val files = tempRegionDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() }
            ?.toMutableList()
            ?: return
        while (files.size > MAX_TEMP_REGION_FILES) {
            files.removeAt(0).delete()
        }
    }

    companion object {
        private const val CACHE_DIR_NAME = "search_image_cache"
        private const val TEMP_REGION_DIR_NAME = "search_region_tmp"
        private const val DOWNLOAD_CONCURRENCY = 4
        private const val DEFAULT_MAX_FILES = 400
        private const val DEFAULT_MAX_BYTES = 150L * 1024L * 1024L
        private const val DEFAULT_MAX_SINGLE_BYTES = 12L * 1024L * 1024L
        private const val MAX_TEMP_REGION_FILES = 24

        private val indexByRoot = ConcurrentHashMap<String, ConcurrentHashMap<String, File>>()

        internal fun resolveLocalFromFilesDir(filesDir: File, url: String): File? {
            if (!isHttpUrl(url)) return null
            val storage = File(filesDir, CACHE_DIR_NAME)
            if (!storage.exists()) return null
            val index = indexForRoot(filesDir)
            val key = sha256Hex(url)
            val hit = index[key]
            if (hit != null && hit.isFile) return hit
            if (hit != null && !hit.isFile) index.remove(key, hit)
            // 二次扫描仅在未命中但文件可能由另一实例/恢复写入时兜底
            val scanned = storage.listFiles()?.firstOrNull {
                it.isFile && !it.name.endsWith(".tmp") && it.nameWithoutExtension == key
            }
            if (scanned != null) {
                index[key] = scanned
            }
            return scanned
        }

        private fun indexForRoot(filesDir: File): ConcurrentHashMap<String, File> {
            val rootKey = runCatching { filesDir.canonicalPath }.getOrDefault(filesDir.absolutePath)
            return indexByRoot.computeIfAbsent(rootKey) {
                ConcurrentHashMap<String, File>().apply {
                    val storage = File(filesDir, CACHE_DIR_NAME)
                    if (storage.isDirectory) {
                        storage.listFiles()?.forEach { file ->
                            if (file.isFile && !file.name.endsWith(".tmp")) {
                                put(file.nameWithoutExtension, file)
                            }
                        }
                    }
                }
            }
        }

        private fun isHttpUrl(url: String): Boolean =
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

        internal fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (byte in digest) {
                    val v = byte.toInt() and 0xFF
                    append(HEX_CHARS[v ushr 4])
                    append(HEX_CHARS[v and 0x0F])
                }
            }
        }

        private val HEX_CHARS = "0123456789abcdef".toCharArray()

        private fun extensionForContentType(contentType: String?): String = when (contentType) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "bin"
        }

        private fun detectExtensionFromMagic(file: File): String? = runCatching {
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            if (read < 12) return@runCatching null
            when (guessSupportedSearchMimeType(header)) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> null
            }
        }.getOrNull()
    }
}

/**
 * UI 透明命中本地搜图缓存的桥接函数：仅针对 http(s) URL 查缓存，命中返回 `file://...`，未命中原样返回。
 */
fun resolveCachedSearchImage(context: Context, model: String?): String? {
    if (model.isNullOrBlank()) return model
    val local = SearchImageCache.resolveLocalFromFilesDir(context.filesDir, model) ?: return model
    return "file://${local.absolutePath}"
}

/**
 * 缩略图展示场景的双 URL 查表：优先命中 [primaryUrl]（通常为缩略图）或 [fallbackUrl]（通常为原图临时外链），
 * 避免仅缓存了原图时 7 天后缩略图外链失效。
 */
fun resolveCachedSearchImage(
    context: Context,
    primaryUrl: String?,
    fallbackUrl: String?,
): String? {
    val cleanPrimary = primaryUrl?.takeIf { it.isNotBlank() }
    val cleanFallback = fallbackUrl?.takeIf { it.isNotBlank() }
    if (cleanPrimary != null) {
        SearchImageCache.resolveLocalFromFilesDir(context.filesDir, cleanPrimary)?.let {
            return "file://${it.absolutePath}"
        }
    }
    if (cleanFallback != null) {
        SearchImageCache.resolveLocalFromFilesDir(context.filesDir, cleanFallback)?.let {
            return "file://${it.absolutePath}"
        }
    }
    return cleanPrimary ?: cleanFallback
}
