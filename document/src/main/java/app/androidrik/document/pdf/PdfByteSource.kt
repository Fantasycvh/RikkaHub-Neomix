package app.androidrik.document.pdf

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * PDF 原始字节只读随机访问抽象，隔离整文件内存数组与按页分块文件读取。
 */
internal interface PdfByteSource : AutoCloseable {
    val size: Long

    fun byteAt(offset: Long): Int

    fun readRange(start: Long, length: Int): ByteArray

    fun readAscii(start: Long, length: Int): String

    fun matches(at: Long, pattern: ByteArray): Boolean

    fun indexOf(pattern: ByteArray, from: Long, endExclusive: Long = size): Long

    fun lastIndexOf(pattern: ByteArray, from: Long): Long
}

internal class ByteArrayPdfByteSource(
    private val bytes: ByteArray,
) : PdfByteSource {
    override val size: Long
        get() = bytes.size.toLong()

    override fun byteAt(offset: Long): Int {
        if (offset < 0L || offset >= size) {
            throw IndexOutOfBoundsException("Offset $offset out of bounds [0, $size)")
        }
        return bytes[offset.toInt()].toInt() and 0xFF
    }

    override fun readRange(start: Long, length: Int): ByteArray {
        require(length >= 0) { "Negative read length: $length" }
        if (start < 0L || start + length.toLong() > size) {
            throw IndexOutOfBoundsException("Range [$start, ${start + length}) out of bounds [0, $size)")
        }
        if (length == 0) return ByteArray(0)
        val from = start.toInt()
        return bytes.copyOfRange(from, from + length)
    }

    override fun readAscii(start: Long, length: Int): String {
        require(length >= 0) { "Negative read length: $length" }
        if (start < 0L || start + length.toLong() > size) {
            throw IndexOutOfBoundsException("Range [$start, ${start + length}) out of bounds [0, $size)")
        }
        if (length == 0) return ""
        return String(bytes, start.toInt(), length, Charsets.ISO_8859_1)
    }

    override fun matches(at: Long, pattern: ByteArray): Boolean {
        if (pattern.isEmpty()) return at in 0L..size
        if (at < 0L || at + pattern.size.toLong() > size) return false
        val base = at.toInt()
        for (i in pattern.indices) {
            if (bytes[base + i] != pattern[i]) return false
        }
        return true
    }

    override fun indexOf(pattern: ByteArray, from: Long, endExclusive: Long): Long {
        val clampedEnd = minOf(endExclusive, size)
        if (pattern.isEmpty()) return from.coerceIn(0L, clampedEnd)
        val last = (clampedEnd - pattern.size).toInt()
        var i = maxOf(0L, from).toInt()
        val first = pattern[0]
        while (i <= last) {
            if (bytes[i] == first && matches(i.toLong(), pattern)) return i.toLong()
            i++
        }
        return -1L
    }

    override fun lastIndexOf(pattern: ByteArray, from: Long): Long {
        if (pattern.isEmpty()) return minOf(from, size).coerceAtLeast(-1L)
        var i = minOf(from, size - pattern.size).toInt()
        val first = pattern[0]
        while (i >= 0) {
            if (bytes[i] == first && matches(i.toLong(), pattern)) return i.toLong()
            i--
        }
        return -1L
    }

    override fun close() = Unit
}

/**
 * 基于 [FileChannel] 的固定页分块只读字节源：使用小容量 LRU 页缓存控制常驻堆内存，
 * 超过单页的大块流读取直接走通道而不驱逐结构页缓存。
 */
internal class PagedFilePdfByteSource(
    file: File,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
    private val maxCachedPages: Int = DEFAULT_MAX_CACHED_PAGES,
) : PdfByteSource {
    private val raf: RandomAccessFile
    private val channel: FileChannel
    override val size: Long

    var totalBytesReadFromDisk: Long = 0L
        private set

    var pageLoadCount: Long = 0L
        private set

    private var lastPageIndex: Long = -1L
    private var lastPageData: ByteArray? = null

    private val lruCache = object : LinkedHashMap<Long, ByteArray>(maxCachedPages * 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > maxCachedPages
    }

    init {
        require(pageSize >= 16) { "pageSize must be >= 16, was $pageSize" }
        require(maxCachedPages >= 1) { "maxCachedPages must be >= 1, was $maxCachedPages" }
        val opened = RandomAccessFile(file, "r")
        try {
            raf = opened
            channel = opened.channel
            size = opened.length()
        } catch (t: Throwable) {
            runCatching { opened.close() }
            throw t
        }
    }

    private fun getPage(pageIndex: Long): ByteArray {
        if (pageIndex == lastPageIndex) {
            lastPageData?.let { return it }
        }
        lruCache[pageIndex]?.let { cached ->
            lastPageIndex = pageIndex
            lastPageData = cached
            return cached
        }
        val pageStart = pageIndex * pageSize.toLong()
        val toRead = minOf(pageSize.toLong(), size - pageStart).toInt()
        val data = readExactFromChannel(pageStart, toRead)
        pageLoadCount++
        lruCache[pageIndex] = data
        lastPageIndex = pageIndex
        lastPageData = data
        return data
    }

    private fun readExactFromChannel(offset: Long, length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        val out = ByteArray(length)
        val buf = ByteBuffer.wrap(out)
        var pos = offset
        while (buf.hasRemaining()) {
            val read = channel.read(buf, pos)
            if (read < 0) {
                throw PdfException("Unexpected EOF reading PDF at offset $pos (expected $length bytes)")
            }
            pos += read.toLong()
        }
        totalBytesReadFromDisk += length.toLong()
        return out
    }

    override fun byteAt(offset: Long): Int {
        if (offset < 0L || offset >= size) {
            throw IndexOutOfBoundsException("Offset $offset out of bounds [0, $size)")
        }
        val pageIndex = offset / pageSize.toLong()
        val pageOffset = (offset % pageSize.toLong()).toInt()
        return getPage(pageIndex)[pageOffset].toInt() and 0xFF
    }

    override fun readRange(start: Long, length: Int): ByteArray {
        require(length >= 0) { "Negative read length: $length" }
        if (start < 0L || start + length.toLong() > size) {
            throw IndexOutOfBoundsException("Range [$start, ${start + length}) out of bounds [0, $size)")
        }
        if (length == 0) return ByteArray(0)
        // 超过单页的大流载荷直接走 FileChannel，避免冲刷结构解析页缓存
        if (length > pageSize) {
            return readExactFromChannel(start, length)
        }
        val out = ByteArray(length)
        var written = 0
        var cur = start
        while (written < length) {
            val pageIndex = cur / pageSize.toLong()
            val pageOffset = (cur % pageSize.toLong()).toInt()
            val page = getPage(pageIndex)
            val chunk = minOf(length - written, page.size - pageOffset)
            System.arraycopy(page, pageOffset, out, written, chunk)
            written += chunk
            cur += chunk.toLong()
        }
        return out
    }

    override fun readAscii(start: Long, length: Int): String {
        require(length >= 0) { "Negative read length: $length" }
        if (start < 0L || start + length.toLong() > size) {
            throw IndexOutOfBoundsException("Range [$start, ${start + length}) out of bounds [0, $size)")
        }
        if (length == 0) return ""
        if (length <= pageSize) {
            val firstPage = start / pageSize.toLong()
            val lastPage = (start + length.toLong() - 1L) / pageSize.toLong()
            if (firstPage == lastPage) {
                val page = getPage(firstPage)
                val pageOffset = (start % pageSize.toLong()).toInt()
                return String(page, pageOffset, length, Charsets.ISO_8859_1)
            }
        }
        return String(readRange(start, length), Charsets.ISO_8859_1)
    }

    override fun matches(at: Long, pattern: ByteArray): Boolean {
        if (pattern.isEmpty()) return at in 0L..size
        if (at < 0L || at + pattern.size.toLong() > size) return false
        val firstPage = at / pageSize.toLong()
        val lastPage = (at + pattern.size.toLong() - 1L) / pageSize.toLong()
        if (firstPage == lastPage) {
            val page = getPage(firstPage)
            val pageOffset = (at % pageSize.toLong()).toInt()
            for (i in pattern.indices) {
                if (page[pageOffset + i] != pattern[i]) return false
            }
            return true
        }
        for (i in pattern.indices) {
            if (byteAt(at + i.toLong()) != (pattern[i].toInt() and 0xFF)) return false
        }
        return true
    }

    override fun indexOf(pattern: ByteArray, from: Long, endExclusive: Long): Long {
        val clampedEnd = minOf(endExclusive, size)
        if (pattern.isEmpty()) return from.coerceIn(0L, clampedEnd)
        val limit = clampedEnd - pattern.size.toLong()
        var cur = maxOf(0L, from)
        if (cur > limit) return -1L
        val first = pattern[0]
        val restLen = pattern.size - 1
        while (cur <= limit) {
            val pageIndex = cur / pageSize.toLong()
            val pageStart = pageIndex * pageSize.toLong()
            val page = getPage(pageIndex)
            val startInPage = (cur - pageStart).toInt()
            val maxOffsetInPage = minOf(page.size - 1, (limit - pageStart).toInt())
            for (idx in startInPage..maxOffsetInPage) {
                if (page[idx] == first) {
                    if (idx + restLen < page.size) {
                        var ok = true
                        for (k in 1 until pattern.size) {
                            if (page[idx + k] != pattern[k]) {
                                ok = false
                                break
                            }
                        }
                        if (ok) return pageStart + idx.toLong()
                    } else if (matches(pageStart + idx.toLong(), pattern)) {
                        return pageStart + idx.toLong()
                    }
                }
            }
            cur = pageStart + page.size.toLong()
        }
        return -1L
    }

    override fun lastIndexOf(pattern: ByteArray, from: Long): Long {
        if (pattern.isEmpty()) return minOf(from, size).coerceAtLeast(-1L)
        var cur = minOf(from, size - pattern.size.toLong())
        if (cur < 0L) return -1L
        val first = pattern[0]
        val restLen = pattern.size - 1
        while (cur >= 0L) {
            val pageIndex = cur / pageSize.toLong()
            val pageStart = pageIndex * pageSize.toLong()
            val page = getPage(pageIndex)
            val startInPage = (cur - pageStart).toInt()
            for (idx in startInPage downTo 0) {
                if (page[idx] == first) {
                    if (idx + restLen < page.size) {
                        var ok = true
                        for (k in 1 until pattern.size) {
                            if (page[idx + k] != pattern[k]) {
                                ok = false
                                break
                            }
                        }
                        if (ok) return pageStart + idx.toLong()
                    } else if (matches(pageStart + idx.toLong(), pattern)) {
                        return pageStart + idx.toLong()
                    }
                }
            }
            cur = pageStart - 1L
        }
        return -1L
    }

    override fun close() {
        lastPageIndex = -1L
        lastPageData = null
        lruCache.clear()
        runCatching { channel.close() }
        runCatching { raf.close() }
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 8 * 1024
        const val DEFAULT_MAX_CACHED_PAGES = 128
    }
}
