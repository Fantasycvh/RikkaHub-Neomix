package app.androidrik.rikkahub.data.files

import androidx.core.net.toFile
import androidx.core.net.toUri
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.document.DocumentFormat
import java.io.File
import java.security.MessageDigest

/** 附件转成文字的结果 */
sealed interface DocumentContent {
    data class Text(val text: String) : DocumentContent

    /** 读不出文字，[reason] 直接给模型看 */
    data class Unreadable(val reason: String) : DocumentContent
}

/** 附件在对话里的短 ID；只由存储的文件名决定，不随消息增删变化 */
val UIMessagePart.Document.shortId: String
    get() = sha256(url.substringAfterLast('/')).take(8)

/**
 * 把附件转成文字（吸收上游 `194e83f1b` 的 DocumentReader，改名避免与 `app.androidrik.document.DocumentReader` 冲突）。
 *
 * 历史里的附件在每次请求、每次工具调用后都会用到，PDF/DOCX/PPTX/EPUB 的解析结果存在缓存目录里，
 * 同一个文件版本只解析一次。无解析器的格式只读纯文本，二进制（xlsx/doc 等）返回 [DocumentContent.Unreadable]
 * 而不再把乱码当文本发给模型。
 */
class AttachmentDocumentReader(
    cacheDir: File,
    private val parseDocument: (DocumentFormat, File) -> String = { format, file ->
        app.androidrik.document.DocumentReader.readAllText(format, file)
    },
) {
    private val dir = cacheDir.resolve("document_text")

    fun read(document: UIMessagePart.Document): DocumentContent {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull()
            ?: return DocumentContent.Unreadable("[ERROR, invalid file uri: ${document.fileName}]")
        return read(file, document.mime, document.fileName)
    }

    fun read(file: File, mime: String, displayName: String = file.name): DocumentContent {
        if (!file.isFile) return DocumentContent.Unreadable("[ERROR, file not found: $displayName]")
        // 用 runCatching：解析大文件时可能抛 OutOfMemoryError 或解析异常，不能让整个请求跟着失败
        return runCatching {
            val format = DocumentFormat.fromMime(mime)
            if (format != null) {
                cached(file, format)
            } else {
                readPlainText(file)
                    ?: return DocumentContent.Unreadable(
                        "[ERROR, this file format cannot be read as text: $displayName]",
                    )
            }
        }.fold(
            onSuccess = { DocumentContent.Text(it) },
            onFailure = { DocumentContent.Unreadable("[ERROR, failed to read file: $displayName]") },
        )
    }

    /** 删除这些附件的解析缓存。附件被删除时要调用，否则正文还会留在磁盘上 */
    fun forget(files: Collection<File>) {
        if (files.isEmpty()) return
        val prefixes = files.mapTo(HashSet()) { it.cachePrefix() }
        dir.listFiles { cache -> cache.name.substringBefore('_') in prefixes }?.forEach { it.delete() }
    }

    /** 二进制文件（xlsx、doc、xls 等没有解析器的格式）返回 null，当文本读出来只会是乱码 */
    private fun readPlainText(file: File): String? {
        val head = file.inputStream().use { input ->
            val buffer = ByteArray(BINARY_CHECK_BYTES)
            var size = 0
            while (size < buffer.size) {
                val count = input.read(buffer, size, buffer.size - size)
                if (count < 0) break
                size += count
            }
            buffer.copyOf(size)
        }
        // UTF-16 文本里也有大量 0 字节，要先按 BOM 认出来
        val utf16 = head.size >= 2 &&
            ((head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()) ||
                (head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()))
        return when {
            utf16 -> file.readText(Charsets.UTF_16)
            head.any { it == 0.toByte() } -> null
            else -> file.readText()
        }
    }

    private fun cached(file: File, format: DocumentFormat): String {
        val key = sha256("$VERSION|$format|${file.absolutePath}|${file.lastModified()}|${file.length()}")
        // 前缀只由附件的文件名决定，删除附件时靠它找到对应的全部历史版本缓存
        val target = dir.resolve("${file.cachePrefix()}_$key.txt")
        runCatching {
            if (target.isFile) {
                target.setLastModified(System.currentTimeMillis())
                return target.readText()
            }
        }
        val text = parseDocument(format, file)
        // 部分解析器失败时不抛异常而是返回错误说明；这类文本不缓存，下次还能重试
        if (!isFailureSentinel(text)) runCatching { write(target, text) }
        // 解析期间附件可能已经被删除，那次清理时缓存还没写出来
        if (!file.exists()) forget(listOf(file))
        return text
    }

    private fun isFailureSentinel(text: String): Boolean =
        text.startsWith("Error parsing ") ||
            text.startsWith("Unable to ") ||
            text.startsWith("No slides found in PPTX file")

    private fun File.cachePrefix(): String = sha256(name).take(16)

    private fun write(target: File, text: String) {
        dir.mkdirs()
        // 先写临时文件再重命名，避免并发请求读到写了一半的缓存
        val temp = File.createTempFile("tmp_", ".part", dir)
        try {
            temp.writeText(text)
            if (!temp.renameTo(target)) {
                target.writeText(text)
            }
        } finally {
            temp.delete()
        }
        trim()
    }

    private fun trim() {
        val files = dir.listFiles { file -> file.extension == "txt" } ?: return
        var total = files.sumOf { it.length() }
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_TOTAL_BYTES) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private companion object {
        // 解析逻辑变化时递增，让旧缓存失效
        const val VERSION = 1
        const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
        const val BINARY_CHECK_BYTES = 8 * 1024
    }
}

private fun sha256(input: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(input.toByteArray())
        .joinToString("") { "%02x".format(it) }
