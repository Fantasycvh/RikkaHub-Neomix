package app.androidrik.rikkahub.data.ai.mcp

/**
 * MCP 服务端 `InitializeResult.instructions` 的规范化与提示词格式化（#2411）。
 *
 * MCP 协议允许服务端在初始化握手阶段返回 `instructions`，向模型说明该服务器及工具的使用约定。
 * 这里做两层防护：
 * 1. 空白规范化 + 字符上限，防止异常服务端返回超大正文撑爆 system 提示词；
 * 2. 转义 XML 属性名并中和正文中的闭合容器标签，防止第三方服务端文本跳出容器边界。
 */
internal const val MAX_MCP_INSTRUCTIONS_CHARS = 8_000

private val CLOSING_TAG_REGEX = Regex("</\\s*mcp_server_instructions", RegexOption.IGNORE_CASE)

internal fun normalizeMcpServerInstructions(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotEmpty() }

internal fun formatMcpServerInstructionsPrompt(
    serverName: String,
    instructions: String?,
): String {
    val normalized = normalizeMcpServerInstructions(instructions) ?: return ""
    val bounded = normalized.take(MAX_MCP_INSTRUCTIONS_CHARS)
    val escapedName = serverName.trim().ifEmpty { "MCP Server" }.escapeXmlAttr()
    val safeBody = bounded.replace(CLOSING_TAG_REGEX, "&lt;/mcp_server_instructions")
    return buildString {
        appendLine("<mcp_server_instructions server=\"$escapedName\">")
        appendLine(safeBody)
        append("</mcp_server_instructions>")
    }
}

private fun String.escapeXmlAttr(): String = buildString(length) {
    for (c in this@escapeXmlAttr) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            '\n', '\r' -> append(' ')
            else -> append(c)
        }
    }
}
