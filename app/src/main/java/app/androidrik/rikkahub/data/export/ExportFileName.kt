package app.androidrik.rikkahub.data.export

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

const val EXPORT_FILENAME_TIMESTAMP_PATTERN: String = "yyyy-MM-dd_HH-mm-ss"
const val DEFAULT_EXPORT_TITLE: String = "conversation"
const val MAX_EXPORT_TITLE_CODE_POINTS: Int = 60
const val MAX_EXPORT_TITLE_UTF8_BYTES: Int = 120
const val MAX_SHARE_FILENAME_UTF8_BYTES: Int = 200

private val EXPORT_TIMESTAMP_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern(EXPORT_FILENAME_TIMESTAMP_PATTERN)

private val ILLEGAL_FILENAME_CHARS: Set<Char> = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

private val SAFE_EXTENSION_REGEX: Regex = Regex("^[a-zA-Z0-9]{1,16}$")

private val WINDOWS_RESERVED_NAMES: Set<String> = buildSet {
    add("CON")
    add("PRN")
    add("AUX")
    add("NUL")
    for (i in 1..9) {
        add("COM$i")
        add("LPT$i")
    }
}

/**
 * 清洗导出文件名的标题部分（纯函数、无 Android 依赖）。
 *
 * 按 Unicode code point 逐个处理，避免 UTF-16 代理对被截断；同时约束字符数与 UTF-8 字节数，
 * 过滤控制字符/行分隔符/非法路径字符，裁剪首尾空白与 `.` / `_`，并规避 Windows 保留设备名。
 */
fun sanitizeExportFileName(
    title: String,
    fallback: String = DEFAULT_EXPORT_TITLE,
): String = sanitizeFileNameStem(
    raw = title,
    fallback = fallback,
    maxCodePoints = MAX_EXPORT_TITLE_CODE_POINTS,
    maxUtf8Bytes = MAX_EXPORT_TITLE_UTF8_BYTES,
)

/**
 * 清洗分享展示文件名（用于 `ManagedFileEntity.displayName` 等任意用户可见文件名）。
 *
 * 仅接受最后一段路径分隔符之后、符合 `[a-zA-Z0-9]{1,16}` 的扩展名，避免 `../../evil` 误拆扩展名。
 * 主干沿用非法字符/控制字符/首尾点号/Windows 保留名清洗规则，并保证总 UTF-8 字节数受限。
 */
fun sanitizeShareDisplayName(
    displayName: String,
    fallbackName: String = "file",
    fallbackExtension: String? = null,
): String {
    val tail = displayName.substringAfterLast('/').substringAfterLast('\\')
    val lastDot = tail.lastIndexOf('.')
    val extractedExt = if (lastDot > 0 && lastDot < tail.length - 1) {
        tail.substring(lastDot + 1).takeIf { SAFE_EXTENSION_REGEX.matches(it) }
    } else {
        null
    }
    val rawStem = if (extractedExt != null) {
        tail.substring(0, lastDot)
    } else {
        // 含路径分隔符时，若没有合法扩展名，仍清洗整串以避免丢弃标题里的可读部分
        if (tail.isBlank()) displayName else tail
    }
    val resolvedExt = extractedExt ?: fallbackExtension
        ?.trimStart('.')
        ?.takeIf { SAFE_EXTENSION_REGEX.matches(it) && !it.equals("bin", ignoreCase = true) }
    val extBytes = if (resolvedExt != null) 1 + resolvedExt.toByteArray(Charsets.UTF_8).size else 0
    val maxStemBytes = (MAX_SHARE_FILENAME_UTF8_BYTES - extBytes).coerceAtLeast(16)
    val stem = sanitizeFileNameStem(
        raw = rawStem,
        fallback = fallbackName,
        maxCodePoints = MAX_SHARE_FILENAME_UTF8_BYTES,
        maxUtf8Bytes = maxStemBytes,
    )
    return if (resolvedExt != null) "$stem.$resolvedExt" else stem
}

fun formatExportTimestamp(now: LocalDateTime = LocalDateTime.now()): String =
    now.format(EXPORT_TIMESTAMP_FORMATTER)

fun buildConversationExportBaseName(
    title: String,
    now: LocalDateTime = LocalDateTime.now(),
): String = "${sanitizeExportFileName(title)}_${formatExportTimestamp(now)}"

fun buildConversationExportFileName(
    title: String,
    extension: String,
    now: LocalDateTime = LocalDateTime.now(),
): String = "${buildConversationExportBaseName(title, now)}.${extension.trimStart('.')}"

fun buildConversationImagePageFileName(
    baseName: String,
    pageNumber: Int,
    totalEstimatedPages: Int,
): String = if (pageNumber == 1 && totalEstimatedPages <= 1) {
    "$baseName.png"
} else {
    "$baseName-p$pageNumber.png"
}

fun buildGroupWorkspaceExportFileName(
    title: String,
    now: LocalDateTime = LocalDateTime.now(),
): String = "${sanitizeExportFileName(title, fallback = "group-files")}_workspace_${formatExportTimestamp(now)}.zip"

private fun sanitizeFileNameStem(
    raw: String,
    fallback: String,
    maxCodePoints: Int,
    maxUtf8Bytes: Int,
): String {
    if (raw.isBlank()) return fallback

    val cleaned = StringBuilder(raw.length)
    var lastWasSpace = false
    var lastWasUnderscore = false
    var index = 0
    while (index < raw.length) {
        val cp = raw.codePointAt(index)
        val charCount = Character.charCount(cp)
        val isDisallowedControl =
            cp < 0x20 || cp == 0x7F || Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029
        val isIllegalChar = cp <= 0xFFFF && cp.toChar() in ILLEGAL_FILENAME_CHARS
        when {
            isDisallowedControl || isIllegalChar -> {
                if (!lastWasUnderscore) {
                    cleaned.append('_')
                    lastWasUnderscore = true
                    lastWasSpace = false
                }
            }

            Character.isWhitespace(cp) -> {
                if (!lastWasSpace) {
                    cleaned.append(' ')
                    lastWasSpace = true
                    lastWasUnderscore = false
                }
            }

            cp == '_'.code -> {
                if (!lastWasUnderscore) {
                    cleaned.append('_')
                    lastWasUnderscore = true
                    lastWasSpace = false
                }
            }

            else -> {
                cleaned.appendCodePoint(cp)
                lastWasSpace = false
                lastWasUnderscore = false
            }
        }
        index += charCount
    }

    val trimmed = cleaned.toString().trim { it.isWhitespace() || it == '.' || it == '_' }
    if (trimmed.isEmpty()) return fallback

    val truncated = truncateByCodePointsAndUtf8Bytes(trimmed, maxCodePoints, maxUtf8Bytes)
        .trimEnd { it.isWhitespace() || it == '.' || it == '_' }
    if (truncated.isEmpty()) return fallback

    val finalStem = if (truncated.uppercase(Locale.ROOT) in WINDOWS_RESERVED_NAMES) {
        "${truncated}_chat"
    } else {
        truncated
    }
    return finalStem.ifEmpty { fallback }
}

private fun truncateByCodePointsAndUtf8Bytes(
    text: String,
    maxCodePoints: Int,
    maxUtf8Bytes: Int,
): String {
    val result = StringBuilder(text.length.coerceAtMost(maxUtf8Bytes))
    var codePoints = 0
    var utf8Bytes = 0
    var index = 0
    while (index < text.length && codePoints < maxCodePoints) {
        val cp = text.codePointAt(index)
        val cpBytes = utf8ByteLength(cp)
        if (utf8Bytes + cpBytes > maxUtf8Bytes) break
        result.appendCodePoint(cp)
        codePoints += 1
        utf8Bytes += cpBytes
        index += Character.charCount(cp)
    }
    return result.toString()
}

private fun utf8ByteLength(codePoint: Int): Int = when {
    codePoint <= 0x7F -> 1
    codePoint <= 0x7FF -> 2
    codePoint <= 0xFFFF -> 3
    else -> 4
}
