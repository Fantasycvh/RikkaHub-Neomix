package app.androidrik.rikkahub.tikz

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.richtext.markdownCodeRegions

/**
 * 历史 TikZ 与现存卡片之间的纯转换函数（无 Android 依赖，JVM 单测直接覆盖）。
 */
object TikzCardConversion {
    private val svgOpenRegex = Regex("""<svg\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val svgCloseRegex = Regex("""</svg\s*>""", RegexOption.IGNORE_CASE)
    private val viewBoxRegex = Regex("""\bviewBox\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val leadingNumberRegex = Regex("""^\s*([0-9]+(?:\.[0-9]+)?)""")
    private val styleAttrRegex = Regex("""\bstyle\s*=\s*("[^"]*"|'[^']*')""", RegexOption.IGNORE_CASE)
    private val backfillFenceLanguages = setOf("html-card", "svg", "svg-card")

    /**
     * 把缓存的 TikZ SVG 包装为显式 ` ```svg ` 围栏。
     *
     * - 丢弃 XML 声明与 DOCTYPE（卡片文档经 WebView HTML 解析器处理，不需要也不接受它们）；
     * - 保证 `viewBox` 存在（缺失时由数值 `width`/`height` 推导），并写入 `max-width:100%;height:auto` 行内样式；
     * - 在根节点下垫一块铺满 viewBox 的白底 `<rect>`，保证黑线笔画在暗色主题下仍可读（卡片背景透明）；
     * - 围栏长度避开正文中已有的连续反引号。
     */
    fun buildSvgFence(svg: String): String? {
        if (svg.isBlank()) return null
        val open = svgOpenRegex.find(svg) ?: return null
        val close = svgCloseRegex.findAll(svg).lastOrNull { it.range.first >= open.range.last } ?: return null

        var openTag = open.value.trim()
        val hasViewBox = viewBoxRegex.containsMatchIn(openTag)
        val width = numericAttribute(openTag, "width")
        val height = numericAttribute(openTag, "height")

        if (!hasViewBox && width != null && height != null) {
            openTag = openTag.removeSuffix(">").removeSuffix("/").trimEnd() +
                """ viewBox="0 0 ${formatNumber(width)} ${formatNumber(height)}">"""
        }

        // 行内样式确保宽图自适应缩放、不撑破卡片容器
        val styleAdd = "max-width:100%;height:auto"
        val existingStyle = styleAttrRegex.find(openTag)?.groupValues?.get(1)
            ?.trim('\'', '"')
        openTag = if (existingStyle != null) {
            openTag.replace(styleAttrRegex) { "style=\"${existingStyle.trimEnd(';')};$styleAdd\"" }
        } else {
            openTag.removeSuffix(">").removeSuffix("/").trimEnd() + """ style="$styleAdd">"""
        }

        val backgroundRect = buildBackgroundRect(openTag, width, height)
        val body = svg.substring(open.range.last + 1, close.range.first).replace("\r\n", "\n").trim()
        val cleanedSvg = openTag + backgroundRect + body + "</svg>"

        val marker = if (cleanedSvg.contains("```")) "````" else "```"
        return "$marker" + "svg\n$cleanedSvg\n$marker"
    }

    /**
     * 将正文中所有「有可用缓存 SVG」的 TikZ 片段原位替换为 `svg` 围栏。
     * 未命中缓存的片段保持原样。返回新文本与替换数量（无替换时返回原字符串引用与 0）。
     */
    fun solidifyText(
        text: String,
        svgLookup: (String) -> String?,
    ): Pair<String, Int> {
        if (text.isBlank()) return text to 0
        val spans = TikzBlockLocator.findSpans(text)
        if (spans.isEmpty()) return text to 0

        val edits = ArrayList<Triple<Int, Int, String>>(spans.size)
        for (span in spans) {
            val svg = svgLookup(span.code)?.takeIf { it.isNotBlank() } ?: continue
            val fence = buildSvgFence(svg) ?: continue
            val replacement = withLineBoundaries(text, span.start, span.endExclusive, fence)
            edits += Triple(span.start, span.endExclusive, replacement)
        }
        if (edits.isEmpty()) return text to 0

        val builder = StringBuilder(text)
        for ((start, end, replacement) in edits.asReversed()) {
            builder.replace(start, end, replacement)
        }
        return builder.toString() to edits.size
    }

    /** 从新生成的助手回复中提取第一个可直接渲染的 `html-card` / `svg` 围栏块（原样字符串）。 */
    fun findBackfillFence(replyText: String): String? {
        if (replyText.isBlank()) return null
        for (region in markdownCodeRegions(replyText)) {
            if (region.body == null) continue
            if (region.language.lowercase() !in backfillFenceLanguages) continue
            val candidate = replyText.substring(region.range.first, region.range.last + 1).trim()
            val pieces = HtmlCardSplitter.split(
                text = candidate,
                autoRenderFencedHtml = false,
                autoRenderRawHtml = false,
            )
            if (pieces.any { it is MessagePiece.HtmlCard }) return candidate
        }
        return null
    }

    data class BackfillEdit(
        val message: UIMessage,
        val partIndex: Int,
        val beforeText: String,
        val afterText: String,
    )

    /** 在单条消息的 Text 部件中把与 [tikzCode] 匹配的首个 TikZ 区间替换为 [fence]，保留消息 id 与元数据。 */
    fun replaceFirstInMessage(message: UIMessage, tikzCode: String, fence: String): BackfillEdit? {
        val expected = tikzCode.trim()
        message.parts.forEachIndexed { index, part ->
            if (part !is UIMessagePart.Text) return@forEachIndexed
            val span = TikzBlockLocator.findSpans(part.text)
                .firstOrNull { it.code.trim() == expected } ?: return@forEachIndexed
            val replacement = withLineBoundaries(part.text, span.start, span.endExclusive, fence)
            val after = part.text.replaceRange(span.start, span.endExclusive, replacement)
            val newParts = message.parts.toMutableList().apply { set(index, part.copy(text = after)) }
            return BackfillEdit(message.copy(parts = newParts), index, part.text, after)
        }
        return null
    }

    /** 安全撤销：仅当对应 Text 部件自替换后未再被改动（内容完全一致）时恢复原文本。 */
    fun undoInMessage(current: UIMessage, edit: BackfillEdit): UIMessage? {
        val part = current.parts.getOrNull(edit.partIndex) as? UIMessagePart.Text ?: return null
        if (part.text != edit.afterText) return null
        val newParts = current.parts.toMutableList().apply { set(edit.partIndex, part.copy(text = edit.beforeText)) }
        return current.copy(parts = newParts)
    }

    private fun withLineBoundaries(text: String, start: Int, end: Int, block: String): String {
        val prefix = if (start == 0 || text[start - 1] == '\n') "" else "\n\n"
        val suffix = if (end == text.length || text[end] == '\n') "" else "\n\n"
        return prefix + block + suffix
    }

    private fun numericAttribute(openTag: String, name: String): Double? {
        val match = Regex("""\b$name\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(openTag) ?: return null
        val number = leadingNumberRegex.find(match.groupValues[1])?.groupValues?.get(1)?.toDoubleOrNull()
        return number?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

    private fun buildBackgroundRect(openTag: String, width: Double?, height: Double?): String {
        val vb = viewBoxRegex.find(openTag)?.groupValues?.get(1)
            ?.trim()
            ?.split(Regex("""[\s,]+"""))
            ?.mapNotNull { it.toDoubleOrNull() }
        if (vb != null && vb.size == 4 && vb[2] > 0 && vb[3] > 0) {
            return """<rect x="${formatNumber(vb[0])}" y="${formatNumber(vb[1])}" """ +
                """width="${formatNumber(vb[2])}" height="${formatNumber(vb[3])}" fill="#FFFFFF"/>"""
        }
        if (width != null && height != null) {
            return """<rect x="0" y="0" width="${formatNumber(width)}" height="${formatNumber(height)}" fill="#FFFFFF"/>"""
        }
        return """<rect x="0" y="0" width="100%" height="100%" fill="#FFFFFF"/>"""
    }
}
