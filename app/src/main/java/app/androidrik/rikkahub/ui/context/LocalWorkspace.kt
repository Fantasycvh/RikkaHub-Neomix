package app.androidrik.rikkahub.ui.context

import androidx.compose.runtime.compositionLocalOf
import java.io.ByteArrayOutputStream

/**
 * 当前内容所属的工作区 ID，用于把 Markdown 引用的环境内绝对路径（如 /workspace/out.png）
 * 解析成宿主机文件；远程工作区经 WorkspaceBackend 解析。
 */
val LocalWorkspaceId = compositionLocalOf<String?> { null }

private const val SANDBOX_SCHEME = "sandbox:"

/**
 * Markdown 里的链接或图片地址指向工作区文件时返回解码后的绝对路径，否则返回 null。
 *
 * `sandbox:/path` 是 ChatGPT 系模型引用沙箱文件的习惯写法，总是当成工作区文件；`/path` 只在绑定了工作区时才算。
 * 解析器会对地址做百分号编码（空格、中文等），所以取解码后的 path，query/fragment 会丢掉。
 * 纯 Kotlin 实现（不依赖 `android.net.Uri`），可在 JVM 单元测试直接运行。
 */
internal fun workspaceFilePath(url: String, hasWorkspace: Boolean): String? {
    val rawPath = when {
        url.regionMatches(0, SANDBOX_SCHEME, 0, SANDBOX_SCHEME.length, ignoreCase = true) -> {
            val ssp = url.substring(SANDBOX_SCHEME.length)
                .substringBefore('#')
                .substringBefore('?')
            when {
                ssp.startsWith("//") -> {
                    val slash = ssp.indexOf('/', startIndex = 2)
                    if (slash >= 0) ssp.substring(slash) else null
                }
                ssp.startsWith("/") -> ssp
                else -> null
            }
        }
        hasWorkspace && url.startsWith("/") && !url.startsWith("//") -> {
            url.substringBefore('#').substringBefore('?')
        }
        else -> null
    } ?: return null
    val decoded = percentDecodeUtf8(rawPath)
    return decoded.takeIf { it.startsWith("/") }
}

private fun percentDecodeUtf8(raw: String): String {
    if ('%' !in raw) return raw
    val out = StringBuilder(raw.length)
    val bytes = ByteArrayOutputStream()
    var i = 0
    while (i < raw.length) {
        if (raw[i] == '%' && i + 2 < raw.length) {
            val hi = hexDigit(raw[i + 1])
            val lo = hexDigit(raw[i + 2])
            if (hi >= 0 && lo >= 0) {
                bytes.write((hi shl 4) or lo)
                i += 3
                continue
            }
        }
        if (bytes.size() > 0) {
            out.append(bytes.toByteArray().decodeToString())
            bytes.reset()
        }
        out.append(raw[i])
        i++
    }
    if (bytes.size() > 0) {
        out.append(bytes.toByteArray().decodeToString())
    }
    return out.toString()
}

private fun hexDigit(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
}
