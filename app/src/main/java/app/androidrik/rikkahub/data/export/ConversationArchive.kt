package app.androidrik.rikkahub.data.export

import android.content.Context
import android.util.Log
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TAG = "ConversationArchive"
private const val STREAM_BUFFER_BYTES = 64 * 1024

/** zip 内主 JSON 的条目名。 */
const val CONVERSATION_JSON_ENTRY: String = "conversation.json"

/** 附件合计体积软上限：超过则提示确认（**不硬拒**——见设计稿 §六 阶段 2 约束 7）。 */
const val ATTACHMENTS_SOFT_LIMIT_BYTES: Long = 100L * 1024 * 1024

/** 单个附件体积上限：超过则跳过（防止一次导出产出一个巨大的 zip，SAF 分享体验崩坏）。 */
const val ATTACHMENT_MAX_BYTES: Long = 50L * 1024 * 1024

/**
 * 附件的**预算结果**（只 stat 不读内容 —— 软上限确认要在打包前做，避免白读一遍大文件）。
 *
 * ⚠️ [planAttachments] 与 [packConversationArchive] / [packConversationArchiveToStream] **都在 IO 线程执行**：
 * 它们做文件 stat/读取与 SHA-256（大附件下是重活）。调用方多在 Compose 的 `rememberCoroutineScope()`（Main）里，
 * 若在这两个函数内部不切线程就会把主线程卡住 → **ANR**（本实现首次真机验证时即因此 ANR）。
 *
 * @param totalBytes 可打包附件的合计字节（已扣除缺失与超限项）
 * @param missingUrls 引用存在但读不到的 URL
 * @param oversizedUrls 超过 [ATTACHMENT_MAX_BYTES] 而会被跳过的 URL
 * @param count 实际会进 zip 的附件数（去重前；去重发生在打包时）
 */
data class AttachmentPlan(
    val totalBytes: Long,
    val missingUrls: List<String>,
    val oversizedUrls: List<String>,
    val count: Int,
) {
    /** 合计体积是否超过软上限（→ 调用方提示确认，**不硬拒**）。 */
    val exceedsSoftLimit: Boolean get() = totalBytes > ATTACHMENTS_SOFT_LIMIT_BYTES
}

/**
 * 预算附件（**只 stat，不读内容**）。
 *
 * 用于在打包前决定是否提示软上限：读一遍大文件才发现超限是浪费。
 */
suspend fun planAttachments(context: Context, conversation: Conversation): AttachmentPlan =
    withContext(Dispatchers.IO) {
        var total = 0L
        var count = 0
        val missing = mutableListOf<String>()
        val oversized = mutableListOf<String>()
        conversation.collectAttachmentUrls().forEach { url ->
            val file = resolveAttachmentFile(context, url)
            if (file == null) {
                missing += url
            } else if (file.length() > ATTACHMENT_MAX_BYTES) {
                oversized += url
            } else {
                total += file.length()
                count++
            }
        }
        AttachmentPlan(
            totalBytes = total,
            missingUrls = missing,
            oversizedUrls = oversized,
            count = count,
        )
    }

/** 流式打包结果（不把完整 zip/附件字节堆进内存）。 */
data class ArchiveStreamPackResult(
    val manifest: List<ExportFileEntry>,
    /** 引用存在但读不到（已被删、或旧包名且同名文件也不在）的 URL。 */
    val missingUrls: List<String>,
    /** 体积超过 [ATTACHMENT_MAX_BYTES] 而跳过的 URL。 */
    val oversizedUrls: List<String>,
    /** zip 内附件合计字节（用于软上限提示）。 */
    val attachmentsBytes: Long,
)

/** 打包结果：zip 字节 + 清单 + 缺失/超限的跳过统计。 */
data class ArchivePackResult(
    val bytes: ByteArray,
    val manifest: List<ExportFileEntry>,
    /** 引用存在但读不到（已被删、或旧包名且同名文件也不在）的 URL。 */
    val missingUrls: List<String>,
    /** 体积超过 [ATTACHMENT_MAX_BYTES] 而跳过的 URL。 */
    val oversizedUrls: List<String>,
    /** zip 内附件合计字节（用于软上限提示）。 */
    val attachmentsBytes: Long,
)

/** 解压结果：清单里的附件字节（key = zip 条目名）+ 主 JSON 文本。 */
data class ArchiveUnpackResult(
    val json: String,
    val attachments: Map<String, ByteArray>,
    /** 清单里有、但 zip 里没有（或损坏）的条目名。 */
    val missingEntries: List<String>,
)

/** Release ZIP resources on all paths while leaving the caller's stream open for fsync. */
internal fun writeExportZip(output: OutputStream, write: (ZipOutputStream) -> Unit) {
    val buffer = object : BufferedOutputStream(output, STREAM_BUFFER_BYTES) {
        override fun close() = flush()
    }
    ZipOutputStream(buffer).use(write)
}

/**
 * 流式打包核心逻辑（不持有整包内存，便于 JVM 单测）。
 * 关闭 ZIP 压缩器，保留宿主传入的 [output] 供后续同步落盘。
 */
internal fun packConversationArchiveFilesToStream(
    conversation: Conversation,
    exportData: ExportData,
    output: OutputStream,
    resolveFile: (String) -> File?,
): ArchiveStreamPackResult {
    val urls = conversation.collectAttachmentUrls()
    val manifest = mutableListOf<ExportFileEntry>()
    val missing = mutableListOf<String>()
    val oversized = mutableListOf<String>()
    val entryToFile = LinkedHashMap<String, Pair<File, String>>()
    var attachmentBytes = 0L

    urls.forEach { url ->
        val file = resolveFile(url)
        if (file == null || !file.isFile) {
            missing += url
            return@forEach
        }
        val size = file.length()
        if (size > ATTACHMENT_MAX_BYTES) {
            oversized += url
            return@forEach
        }
        val sha = runCatching { sha256OfFile(file) }.getOrNull()
        if (sha == null) {
            missing += url
            return@forEach
        }
        val fileName = attachmentBasename(url)
        val mime = guessMimeFromFileName(fileName)
        val ext = guessExtension(url, fileName, mime)
        val entry = attachmentEntryName(sha, ext)
        val previous = entryToFile.putIfAbsent(entry, file to sha)
        if (previous == null) {
            attachmentBytes += size
        } else if (previous.second != sha) {
            throw IOException("Conflicting archive entry: $entry")
        }
        manifest += ExportFileEntry(
            originalUrl = url,
            entry = entry,
            fileName = fileName,
            mime = mime,
            size = size,
            sha256 = sha,
        )
    }

    val json = JsonInstant.encodeToString(
        ExportData.serializer(),
        exportData.copy(version = 2, files = manifest),
    )

    writeExportZip(output) { zip ->
        zip.putNextEntry(ZipEntry(CONVERSATION_JSON_ENTRY))
        zip.write(json.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        entryToFile.forEach { (entry, source) ->
            val (file, expectedSha) = source
            zip.putNextEntry(ZipEntry(entry))
            // 文件可能在清单生成后被替换。拒绝发布与清单不符的归档。
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    written += read
                    if (written > ATTACHMENT_MAX_BYTES) throw IOException("Attachment grew during export: $entry")
                    digest.update(buffer, 0, read)
                    zip.write(buffer, 0, read)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != expectedSha) {
                throw IOException("Attachment changed during export: $entry")
            }
            zip.closeEntry()
        }
    }

    Log.i(
        TAG,
        "packConversationArchiveToStream: urls=${urls.size} entries=${entryToFile.size} " +
            "missing=${missing.size} oversized=${oversized.size} attachmentsBytes=$attachmentBytes",
    )
    return ArchiveStreamPackResult(
        manifest = manifest,
        missingUrls = missing,
        oversizedUrls = oversized,
        attachmentsBytes = attachmentBytes,
    )
}

/**
 * 流式把会话打包写进 [output]（`conversation.json` + `attachments/<sha256 前 16>.<ext>`），
 * 避免全量附件字节与整份 zip 同时常驻堆内存。
 */
suspend fun packConversationArchiveToStream(
    context: Context,
    conversation: Conversation,
    exportData: ExportData,
    output: OutputStream,
): ArchiveStreamPackResult = withContext(Dispatchers.IO) {
    packConversationArchiveFilesToStream(conversation, exportData, output) { url ->
        resolveAttachmentFile(context, url)
    }
}

/**
 * 把会话打包成 zip（`conversation.json` + `attachments/<sha256 前 16>.<ext>`）。
 *
 * 复用流式打包路径写出到 [ByteArrayOutputStream]（供仍需内存字节数组的测试/调用方兼容使用）。
 */
suspend fun packConversationArchive(
    context: Context,
    conversation: Conversation,
    exportData: ExportData,
): ArchivePackResult = withContext(Dispatchers.IO) {
    val out = ByteArrayOutputStream()
    val packed = packConversationArchiveToStream(context, conversation, exportData, out)
    ArchivePackResult(
        bytes = out.toByteArray(),
        manifest = packed.manifest,
        missingUrls = packed.missingUrls,
        oversizedUrls = packed.oversizedUrls,
        attachmentsBytes = packed.attachmentsBytes,
    )
}

/**
 * 解压 zip，取出主 JSON 与附件字节。
 *
 * **zip-slip 防护**：只接受 [CONVERSATION_JSON_ENTRY] 与 [ATTACHMENTS_PREFIX] 下的条目，
 * 且条目名不得含 `..`——我们从不落盘到用户指定的路径（附件走 [FilesManager] 生成 UUID 名），
 * 但仍按最小暴露面处理（对齐 `BackupArchiveEngine` 的判定手法）。
 *
 * @return null = 不是有效 zip / 缺主 JSON（调用方据此报"无效文件"）。
 */
fun unpackConversationArchive(bytes: ByteArray): ArchiveUnpackResult? {
    var json: String? = null
    val attachments = LinkedHashMap<String, ByteArray>()
    try {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == CONVERSATION_JSON_ENTRY ->
                        json = zip.readBytes().toString(Charsets.UTF_8)

                    name.startsWith(ATTACHMENTS_PREFIX) && isSafeEntryName(name) ->
                        attachments[name] = zip.readBytes()

                    else -> Unit  // 未知条目：忽略（前向兼容，不报错）
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    } catch (t: Throwable) {
        // Throwable：损坏的 zip 可能抛 Error 系（与项目内其它解析路径一致的兜底口径）
        Log.w(TAG, "unpackConversationArchive: failed to read zip", t)
        return null
    }
    return json?.let { ArchiveUnpackResult(json = it, attachments = attachments, missingEntries = emptyList()) }
}

/** 拒绝 `..`、绝对路径、空段（zip-slip 的基本形态）。 */
private fun isSafeEntryName(name: String): Boolean {
    if (name.startsWith('/')) return false
    val relative = name.removePrefix(ATTACHMENTS_PREFIX)
    if (relative.isBlank()) return false
    return relative.split('/').none { it.isBlank() || it == ".." || it == "." }
}

internal fun sha256OfFile(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(STREAM_BUFFER_BYTES)
    file.inputStream().use { input ->
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * 解码本地 `file://` URL 中的 RFC-3986 百分号转义 UTF-8 路径（保留 `+` 原义，不与查询串空格混淆）。
 */
internal fun decodeFileUrlPath(normalizedUrl: String): String? {
    val raw = normalizedUrl.removePrefix("file://").takeIf { it.isNotBlank() } ?: return null
    if ('%' !in raw) return raw
    val out = ByteArrayOutputStream(raw.length)
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '%' && i + 2 < raw.length) {
            val hi = raw[i + 1].digitToIntOrNull(16)
            val lo = raw[i + 2].digitToIntOrNull(16)
            if (hi != null && lo != null) {
                out.write((hi shl 4) or lo)
                i += 3
                continue
            }
        }
        val cp = raw.codePointAt(i)
        val charCount = Character.charCount(cp)
        out.write(raw.substring(i, i + charCount).toByteArray(Charsets.UTF_8))
        i += charCount
    }
    return out.toString(Charsets.UTF_8.name())
}

/**
 * 按归一化后的 URL 定位附件文件；找不到返回 null（= 缺失，跳过并计数）。
 *
 * 先按原路径匹配，若未命中再按 UTF-8 百分号解码后的路径匹配（兼容带空格/中文转义的 `file://` URL）。
 */
private fun resolveAttachmentFile(context: Context, url: String): File? {
    val normalized = runCatching { context.normalizeLocalFileUrl(url) }.getOrNull() ?: return null
    val rawPath = normalized.removePrefix("file://").takeIf { it.isNotBlank() } ?: return null
    File(rawPath).takeIf { it.isFile }?.let { return it }
    val decodedPath = decodeFileUrlPath(normalized)
    if (decodedPath != null && decodedPath != rawPath) {
        File(decodedPath).takeIf { it.isFile }?.let { return it }
    }
    return null
}

/** 由文件名推测 MIME（内置常见映射；未知回退 `application/octet-stream`）。 */
private fun guessMimeFromFileName(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return EXTENSION_MIME[ext] ?: "application/octet-stream"
}

private val EXTENSION_MIME: Map<String, String> = mapOf(
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "webp" to "image/webp",
    "gif" to "image/gif",
    "bmp" to "image/bmp",
    "heic" to "image/heic",
    "svg" to "image/svg+xml",
    "mp4" to "video/mp4",
    "webm" to "video/webm",
    "mov" to "video/quicktime",
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "wav" to "audio/wav",
    "ogg" to "audio/ogg",
    "pdf" to "application/pdf",
    "json" to "application/json",
    "zip" to "application/zip",
    "txt" to "text/plain",
    "md" to "text/markdown",
    "html" to "text/html",
    "csv" to "text/csv",
)
