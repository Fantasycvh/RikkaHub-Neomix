package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.uuid.Uuid

// ── 工具别名归一化 ──

/**
 * 显式、参数兼容的工具别名白名单（常见模型 / DSML 惯用名 → 本仓实际注册名）。
 *
 * 规则：
 * 1. 精确命中 [availableTools] 永远优先，不覆写已注册的同名工具；
 * 2. 仅当目标规范名实际存在于当前轮次 [availableTools] 时才映射，绝不越权映射未启用工具。
 */
private val TOOL_NAME_ALIASES: Map<String, List<String>> = mapOf(
    "web_search" to listOf("search_web"),
    "internet_search" to listOf("search_web"),
    "online_search" to listOf("search_web"),
    "web_fetch" to listOf("scrape_web"),
    "fetch_url" to listOf("scrape_web"),
    "fetch_web" to listOf("scrape_web"),
    "read_url" to listOf("scrape_web"),
    "scrape_url" to listOf("scrape_web"),
    "read_file" to listOf("workspace_read_file"),
    "write_file" to listOf("workspace_write_file"),
    "edit_file" to listOf("workspace_edit_file"),
    "glob" to listOf("workspace_glob"),
    "grep" to listOf("workspace_grep"),
    "shell" to listOf("workspace_shell"),
    "bash" to listOf("workspace_shell"),
    "run_shell" to listOf("workspace_shell"),
    "clipboard" to listOf("clipboard_tool"),
    "get_time" to listOf("get_time_info"),
    "current_time" to listOf("get_time_info"),
)

/**
 * 把模型给出的工具名归一化到当前轮次可用的规范名。
 * 未命中任何可用别名时原样返回（下游执行层会按未知工具返回明确错误）。
 */
internal fun resolveToolNameAlias(rawName: String, availableTools: Set<String>): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty() || trimmed in availableTools) return trimmed

    val lower = trimmed.lowercase()
    if (lower in availableTools) return lower

    TOOL_NAME_ALIASES[lower]?.firstOrNull { it in availableTools }?.let { return it }

    // 仅支持两段下划线词序互换（如 web_search ↔ search_web），并排除群聊工具域避免误映射
    val parts = lower.split('_')
    if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
        val swapped = "${parts[1]}_${parts[0]}"
        if (!swapped.startsWith("group_") && swapped in availableTools) {
            return swapped
        }
    }

    return trimmed
}

/**
 * 对助手消息中尚未执行的工具调用执行别名归一化。未发生改名时原样返回同一对象。
 */
internal fun normalizeToolCallAliases(
    message: UIMessage,
    availableTools: Set<String>,
): UIMessage {
    if (availableTools.isEmpty() || message.role != MessageRole.ASSISTANT) return message
    var changed = false
    val mapped = message.parts.map { part ->
        if (part is UIMessagePart.Tool && !part.isExecuted) {
            val resolved = resolveToolNameAlias(part.toolName, availableTools)
            if (resolved != part.toolName) {
                changed = true
                part.copy(toolName = resolved)
            } else {
                part
            }
        } else {
            part
        }
    }
    return if (changed) message.copy(parts = mapped) else message
}

// ── DSML 文本工具调用解析、清理与流式遮蔽 ──

// 兼容单/双全角竖线（｜ U+FF5C）与单/双半角竖线（|）变体
private const val DSML_MARKER = """(?:[｜|]{1,2})DSML(?:[｜|]{1,2})\s*"""

private val DSML_WRAPPER_RE = Regex(
    """<${DSML_MARKER}(?:function_calls|calls)\b[^<>]*>[\s\S]*?</${DSML_MARKER}(?:function_calls|calls)\s*>""",
)

// 部分推理端点会把结束标签配置为 stop sequence，导致响应中残留孤立的 <...function_calls> 或 </...function_calls>
private val DSML_ORPHAN_WRAPPER_TAG_RE = Regex(
    """</?${DSML_MARKER}(?:function_calls|calls)\b[^<>]*>""",
)

private val DSML_INVOKE_RE = Regex(
    """<${DSML_MARKER}invoke\b([^<>]*?)(?:/>|>([\s\S]*?)</${DSML_MARKER}invoke\s*>)""",
)

private val DSML_PARAM_RE = Regex(
    """<${DSML_MARKER}parameter\b([^<>]*)>([\s\S]*?)</${DSML_MARKER}parameter\s*>""",
)

private val DSML_UNCLOSED_OPEN_RE = Regex(
    """<${DSML_MARKER}(?:function_calls|calls|invoke)\b[\s\S]*$""",
)

private val DSML_TRAILING_PARTIAL_TAG_RE = Regex(
    """<[｜|]{1,2}(?:D(?:S(?:M(?:L(?:[｜|]{0,2}[\sa-zA-Z_]*)?)?)?)?)?$""",
)

private val ATTR_NAME_RE = Regex("""\bname\s*=\s*(?:"([^"]+)"|'([^']+)')""")
private val ATTR_STRING_RE = Regex("""\bstring\s*=\s*(?:"([^"]+)"|'([^']+)')""")

private val CODE_FENCE_LINE_RE = Regex("""^ {0,3}(?:(?:[-+*]|\d+[.)])[ \t]+)?(`{3,}|~{3,})""")

internal data class DsmlExtractionResult(
    val message: UIMessage,
    val extractedTools: List<UIMessagePart.Tool>,
)

/**
 * 共享的协议边界扫描：代码示例不参与解析、清理或流式遮蔽。
 * 一旦在代码外遇到 DSML 调用，整体跳过其内容；参数中的 Markdown 是数据，
 * 不能再开启代码块并把这个调用切成几段。未完成调用也整体保留给流式遮蔽。
 */
internal fun findNonCodeBlockSpans(text: String): List<IntRange> {
    if (text.isEmpty()) return emptyList()
    val spans = mutableListOf<IntRange>()
    var openSpanStart = 0
    var cursor = 0

    fun excludeThrough(endExclusive: Int) {
        if (cursor > openSpanStart) spans += openSpanStart until cursor
        cursor = endExclusive
        openSpanStart = cursor
    }

    while (cursor < text.length) {
        if (cursor == 0 || text[cursor - 1] == '\n') {
            val newline = text.indexOf('\n', cursor)
            val lineEnd = if (newline == -1) text.length else newline + 1
            val line = text.substring(cursor, lineEnd).trimEnd('\r', '\n')
            // 保守排除缩进代码和引用行；它们都可能包含可运行的协议示例。
            if (line.startsWith('\t') || line.startsWith("    ") || line.trimStart(' ').startsWith('>')) {
                excludeThrough(lineEnd)
                continue
            }
            val fence = CODE_FENCE_LINE_RE.find(line)?.groupValues?.get(1)
            if (fence != null) {
                var blockEnd = lineEnd
                while (blockEnd < text.length) {
                    val nextNewline = text.indexOf('\n', blockEnd)
                    val nextEnd = if (nextNewline == -1) text.length else nextNewline + 1
                    val closing = text.substring(blockEnd, nextEnd).trim()
                    blockEnd = nextEnd
                    if (closing.length >= fence.length && closing.all { it == fence[0] }) break
                }
                excludeThrough(blockEnd)
                continue
            }
        }

        if (text[cursor] == '<') {
            val call = DSML_WRAPPER_RE.matchAt(text, cursor) ?: DSML_INVOKE_RE.matchAt(text, cursor)
            if (call != null) {
                cursor = call.range.last + 1
                continue
            }
            if (DSML_UNCLOSED_OPEN_RE.matchesAt(text, cursor)) {
                cursor = text.length
                continue
            }
        }
        if (text[cursor] == '`') {
            val delimiterStart = cursor
            var runEnd = cursor + 1
            while (runEnd < text.length && text[runEnd] == '`') runEnd++
            val delimiterLength = runEnd - delimiterStart
            var codeEnd = text.length
            var next = runEnd
            while (next < text.length) {
                val tick = text.indexOf('`', next)
                if (tick == -1) break
                var tickEnd = tick + 1
                while (tickEnd < text.length && text[tickEnd] == '`') tickEnd++
                if (tickEnd - tick == delimiterLength) {
                    codeEnd = tickEnd
                    break
                }
                next = tickEnd
            }
            // 未闭合反引号也不执行：流式生成时它仍可能成为一个完整代码示例。
            excludeThrough(codeEnd)
            continue
        }
        if (text[cursor] == '\\' && cursor + 1 < text.length && text[cursor + 1] in "`<\\") {
            excludeThrough(cursor + 2)
            continue
        }
        cursor++
    }
    if (openSpanStart < text.length) spans += openSpanStart until text.length
    return spans
}

private fun parseDsmlParameterValue(rawValue: String, stringAttr: String?): JsonElement {
    if (stringAttr.equals("false", ignoreCase = true)) {
        val trimmed = rawValue.trim()
        if (trimmed.isNotEmpty()) {
            val parsed = runCatching { JsonInstant.parseToJsonElement(trimmed) }.getOrNull()
            if (parsed != null) return parsed
        }
    }
    return JsonPrimitive(rawValue)
}

private fun extractAttrValue(regex: Regex, attrs: String): String? {
    val match = regex.find(attrs) ?: return null
    return match.groupValues[1].ifEmpty { match.groupValues[2] }
}

/**
 * 从单段文本（自动跳过 Markdown 代码示例）解析 DSML 格式的工具调用。
 */
internal fun parseDsmlToolCalls(
    text: String,
    availableTools: Set<String>,
    startIndex: Int = 0,
    nextCallId: (toolName: String, index: Int) -> String = { toolName, index ->
        "dsml_${toolName}_${Uuid.random().toString().take(8)}_$index"
    },
): List<UIMessagePart.Tool> {
    if (!text.contains("DSML")) return emptyList()

    val results = mutableListOf<UIMessagePart.Tool>()
    for (span in findNonCodeBlockSpans(text)) {
        val segment = text.substring(span.first, span.last + 1)
        if (!segment.contains("DSML")) continue

        for (match in DSML_INVOKE_RE.findAll(segment)) {
            val attrs = match.groupValues[1]
            val rawName = extractAttrValue(ATTR_NAME_RE, attrs)?.trim().orEmpty()
            if (rawName.isEmpty()) continue

            val toolName = resolveToolNameAlias(rawName, availableTools)
            val body = match.groupValues[2]
            val args = buildJsonObject {
                if (body.isNotEmpty()) {
                    for (param in DSML_PARAM_RE.findAll(body)) {
                        val paramName = extractAttrValue(ATTR_NAME_RE, param.groupValues[1])?.trim().orEmpty()
                        if (paramName.isEmpty()) continue
                        val stringAttr = extractAttrValue(ATTR_STRING_RE, param.groupValues[1])
                        put(paramName, parseDsmlParameterValue(param.groupValues[2], stringAttr))
                    }
                }
            }
            val callIndex = startIndex + results.size
            results += UIMessagePart.Tool(
                toolCallId = nextCallId(toolName, callIndex),
                toolName = toolName,
                input = args.toString(),
                output = emptyList(),
            )
        }
    }
    return results
}

/**
 * 从文本的非代码块区域移除完整 DSML 标签块，保留其余正文与代码块内容。
 */
internal fun stripDsmlBlocks(text: String): String {
    if (!text.contains("DSML")) return text
    val stripped = transformNonCodeSegments(text) { segment ->
        if (!segment.contains("DSML")) segment
        else segment
            .replace(DSML_WRAPPER_RE, "")
            .replace(DSML_INVOKE_RE, "")
            .replace(DSML_ORPHAN_WRAPPER_TAG_RE, "")
    }
    return if (stripped == text) text else stripped.trimEnd()
}

/**
 * 流式展示遮蔽：隐藏非代码块区域内已完整输出的 DSML 块以及尾部尚未闭合的 DSML 标签前缀，
 * 避免用户在流式生成过程中看到原始 DSML 标记闪烁。
 */
internal fun maskStreamingDsmlText(text: String): String {
    if (text.isEmpty()) return text
    val hasMarker = text.contains("DSML")
    val hasPotentialTail = !hasMarker && text.takeLast(16).let { it.contains("<｜") || it.contains("<|") }
    if (!hasMarker && !hasPotentialTail) return text

    val spans = findNonCodeBlockSpans(text)
    if (spans.isEmpty()) return text
    val lastSpan = spans.last()
    val reachesEnd = lastSpan.last == text.lastIndex

    val sb = StringBuilder(text.length)
    var cursor = 0
    for (span in spans) {
        if (span.first > cursor) {
            sb.append(text, cursor, span.first)
        }
        var segment = text.substring(span.first, span.last + 1)
        if (segment.contains("DSML")) {
            segment = segment
                .replace(DSML_WRAPPER_RE, "")
                .replace(DSML_INVOKE_RE, "")
        }
        if (reachesEnd && span == lastSpan) {
            segment = segment
                .replace(DSML_UNCLOSED_OPEN_RE, "")
                .replace(DSML_TRAILING_PARTIAL_TAG_RE, "")
        }
        sb.append(segment)
        cursor = span.last + 1
    }
    if (cursor < text.length) {
        sb.append(text, cursor, text.length)
    }
    val masked = sb.toString()
    return if (masked == text) text else masked.trimEnd()
}

/**
 * 对消息列表末尾的助手消息做流式 DSML 视觉遮蔽（不修改未遮蔽的原消息）。
 */
internal fun maskStreamingDsmlInMessages(messages: List<UIMessage>): List<UIMessage> {
    val tail = messages.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT } ?: return messages
    var changed = false
    val maskedParts = tail.parts.map { part ->
        if (part is UIMessagePart.Text) {
            val masked = maskStreamingDsmlText(part.text)
            if (masked != part.text) {
                changed = true
                part.copy(text = masked)
            } else {
                part
            }
        } else {
            part
        }
    }
    if (!changed) return messages
    return messages.dropLast(1) + tail.copy(parts = maskedParts)
}

/**
 * 从助手消息正文中兜底提取 DSML 工具调用（仅在无未执行原生工具调用、且本轮有可用工具时触发）。
 * 逐个 `UIMessagePart.Text` 独立清理，不破坏多文本片段结构与代码块内容。
 */
internal fun extractDsmlToolCallsFromMessage(
    message: UIMessage,
    availableTools: Set<String>,
    nextCallId: (toolName: String, index: Int) -> String = { toolName, index ->
        "dsml_${toolName}_${Uuid.random().toString().take(8)}_$index"
    },
): DsmlExtractionResult? {
    if (availableTools.isEmpty() || message.role != MessageRole.ASSISTANT) return null
    if (message.parts.any { it is UIMessagePart.Tool && !it.isExecuted }) return null

    val extracted = mutableListOf<UIMessagePart.Tool>()
    val cleanedParts = mutableListOf<UIMessagePart>()

    for (part in message.parts) {
        if (part is UIMessagePart.Text && part.text.contains("DSML")) {
            val found = parseDsmlToolCalls(
                text = part.text,
                availableTools = availableTools,
                startIndex = extracted.size,
                nextCallId = nextCallId,
            )
            if (found.isNotEmpty()) {
                extracted += found
                val stripped = stripDsmlBlocks(part.text)
                if (stripped.isNotBlank()) {
                    cleanedParts += part.copy(text = stripped)
                }
            } else {
                cleanedParts += part
            }
        } else {
            cleanedParts += part
        }
    }

    if (extracted.isEmpty()) return null
    return DsmlExtractionResult(
        message = message.copy(parts = cleanedParts + extracted),
        extractedTools = extracted,
    )
}

private fun transformNonCodeSegments(text: String, transform: (String) -> String): String {
    val spans = findNonCodeBlockSpans(text)
    if (spans.isEmpty()) return text
    val sb = StringBuilder(text.length)
    var cursor = 0
    for (span in spans) {
        if (span.first > cursor) {
            sb.append(text, cursor, span.first)
        }
        sb.append(transform(text.substring(span.first, span.last + 1)))
        cursor = span.last + 1
    }
    if (cursor < text.length) {
        sb.append(text, cursor, text.length)
    }
    return sb.toString()
}
