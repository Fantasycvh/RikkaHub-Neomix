package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.DoubleTildeGfmFlavourDescriptor
import me.rerere.bettertext.markdown.MarkdownContainers
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.html.GeneratingProvider
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.LinkMap
import org.intellij.markdown.parser.MarkdownParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI

internal const val CALLOUT_CSS = """
.callout { --accent: #4387d5; margin: 1em 0; padding: .7em 1em; border: 1px solid var(--accent);
  border-inline-start-width: 4px; border-radius: .75em; background: color-mix(in srgb,var(--accent) 8%,transparent); }
.callout-tip, .callout-success { --accent: #239a72; }
.callout-important, .callout-example { --accent: #a06dd9; }
.callout-warning { --accent: #d98d17; }
.callout-error, .callout-caution, .callout-bug { --accent: #d95052; }
.callout-quote { --accent: #8893a0; }
.callout-question, .callout-summary { --accent: #7385df; }
.callout > .callout-title { font-weight: 650; color: inherit; }
.callout > summary { cursor: pointer; }
.callout > .callout-title::before { content: ""; display: inline-block; width: .6em; height: .6em;
  border-radius: 50%; background: var(--accent); margin-inline-end: .55em; }
.callout > :last-child { margin-bottom: 0; }
@media (prefers-color-scheme: dark) { .callout { border-color: var(--accent); } }
@media print { .callout { break-inside: avoid; background: none; } .callout::details-content { content-visibility: visible; } }
"""

// ---- Preprocessing ----

private val LINE_ENDING_REGEX = Regex("""\r\n?""")
private val INLINE_LATEX_REGEX = Regex("""(\\\\)|\\\((.+?)\\\)|\\\[([\s\S]+?)\\\]""")
private val LATEX_LINE_BREAK_REGEX = Regex("""[ \t]*\n[ \t]*""")
private val EQUATION_OPERATOR_REGEX = Regex("""(?m)^ {0,3}[+*-](?=[ \t])""")

private fun preProcess(content: String): String {
    // 统一 CRLF -> LF（IntelliJ Markdown 仅识别 \n 作为行尾，\r 会导致闭合围栏匹配失败）；
    // 先补裸块级环境 $$ 并归一环境名，再折叠块内空行，最后在代码区外转换 \(...\) 与 \[...\]。
    val normalizedLf = content.replace(LINE_ENDING_REGEX, "\n")
    val withEnvs = normalizeDisplayMath(LatexEnvironments.normalize(normalizedLf))

    fun math(text: String): String {
        if ("\\(" !in text && "\\[" !in text) return text
        return INLINE_LATEX_REGEX.replace(text) { match ->
            if (match.groups[1] != null) return@replace match.value
            val inline = match.groups[2]?.value?.trim()
            if (inline != null) {
                if (inline.isEmpty()) match.value else "$$inline$"
            } else {
                "$$" + match.groupValues[3].trim().replace(LATEX_LINE_BREAK_REGEX, " ") + "$$"
            }
        }
    }
    return transformOutsideMarkdownCode(withEnvs, ::math)
}

/**
 * 与 `bettertext-markdown` 保持一致：若 `$$\n...\n$$` 公式内部续行以 `+`/`-`/`*` 开头，
 * GFM 会把整块拆成无序列表。仅在建树阶段屏蔽该操作符（偏移量不变），[HtmlGenerator] 仍读取原文。
 */
private fun parseTreeSafely(text: String): ASTNode {
    val tree = parser.buildMarkdownTreeFromString(text)
    if ("$$\n" !in text || tree.children.none { it.type == MarkdownElementTypes.UNORDERED_LIST }) return tree

    var masked: StringBuilder? = null
    for (node in tree.children) {
        val start = node.startOffset
        if (node.type != MarkdownElementTypes.PARAGRAPH || !text.startsWith("$$\n", start)) continue
        val end = text.indexOf("$$", start + 3)
        if (end < 0 || text[end - 1] != '\n' || (end + 2 < text.length && text[end + 2] != '\n')) continue
        val body = text.substring(start + 3, end)
        if ("\n\n" in body || "```" in body || "~~~" in body) continue
        for (match in EQUATION_OPERATOR_REGEX.findAll(body)) {
            val copy = masked ?: StringBuilder(text).also { masked = it }
            copy[start + 3 + match.range.last] = 'x'
        }
    }
    return masked?.let { parser.buildMarkdownTreeFromString(it.toString()) } ?: tree
}

// ---- HTML generation (导出 / 预览用；聊天内渲染已迁移到 BetterText) ----

private val flavour by lazy {
    DoubleTildeGfmFlavourDescriptor(useSafeLinks = true, makeHttpsAutoLinks = true)
}

private val parser by lazy { MarkdownParser(flavour) }

private val SAFE_HTML_TAGS = setOf(
    "a", "abbr", "b", "blockquote", "br", "caption", "center", "cite", "code", "col", "colgroup",
    "dd", "del", "details", "dfn", "div", "dl", "dt", "em", "figcaption", "figure", "font",
    "h1", "h2", "h3", "h4", "h5", "h6", "hr", "i", "img", "ins", "kbd", "li", "mark", "ol",
    "p", "pre", "q", "rp", "rt", "ruby", "s", "samp", "section", "small", "span", "strike",
    "strong", "sub", "summary", "sup", "table", "tbody", "td", "tfoot", "th", "thead", "time",
    "tr", "tt", "u", "ul", "var", "wbr",
)

private val UNSAFE_HTML_ATTRIBUTES = setOf(
    "style", "srcset", "background", "srcdoc", "formaction", "ping", "target", "autofocus",
)

private val DISALLOWED_HTML_SELECTOR =
    "script, style, iframe, object, embed, applet, textarea, title, xmp, noscript, base, meta, link, form, input, button, select, svg, math, template"

private val HTML_CHUNK_SCAN_REGEX = Regex(
    """<!--[\s\S]*?-->|<!--|</?([a-zA-Z][a-zA-Z0-9-]*)\b(?:[^>"']++|"[^"]*"|'[^']*')*+>""",
)

private val SAFE_IMAGE_DATA_URL_REGEX = Regex(
    """^data:image/[a-z0-9.+-]+;base64,[a-z0-9+/=\s]+$""",
    RegexOption.IGNORE_CASE,
)

private fun escapeHtmlText(text: CharSequence): String =
    text.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/**
 * 转义非白名单/原始文本容器标签（如未闭合 `<style>`/`<script>`/`<textarea>`/`<title>`、
 * `<!--`、泛型 `List<String>`、脱敏 `<redacted .../>` 等），保留允许的排版标签供后续 Jsoup 片段配平。
 */
private fun sanitizeRawHtmlChunk(chunk: String): String {
    if ('<' !in chunk) return chunk
    return HTML_CHUNK_SCAN_REGEX.replace(chunk) { match ->
        val raw = match.value
        when {
            raw == "<!--" -> "&lt;!--"
            raw.startsWith("<!--") -> ""
            else -> {
                val tagName = match.groupValues[1].lowercase()
                if (tagName in SAFE_HTML_TAGS) raw else escapeHtmlText(raw)
            }
        }
    }
}

private object SafeExportHtmlTagProvider : GeneratingProvider {
    override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
        visitor.consumeHtml(sanitizeRawHtmlChunk(node.getTextInNode(text).toString()))
    }
}

private object SafeExportHtmlBlockProvider : GeneratingProvider {
    override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
        visitor.consumeHtml(sanitizeRawHtmlChunk(node.getTextInNode(text).toString()))
    }
}

private class ExportMathProvider(private val inline: Boolean) : GeneratingProvider {
    override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
        val children = node.children
        val formula = if (children.size >= 2) {
            children.subList(1, children.size - 1).joinToString("") { it.getTextInNode(text) }
        } else {
            node.getTextInNode(text).toString()
        }
        visitor.consumeTagOpen(node, "span", "class=\"math\"", "inline=\"$inline\"")
        visitor.consumeHtml(escapeHtmlText(formula.trimSurroundingBackticks()))
        visitor.consumeTagClose("span")
    }

    private fun String.trimSurroundingBackticks(): String {
        var n = 0
        while (length - 2 * n > 2 && this[n] == '`' && this[lastIndex - n] == '`') n++
        return substring(n, length - n).trim()
    }
}

private fun isAllowedLinkHref(rawHref: String): Boolean {
    val trimmed = rawHref.trim()
    if (trimmed.isEmpty()) return true
    // A parse error is not a relative URL. Reject malformed input instead of
    // handing it to a browser that may normalize it to a different scheme.
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    return uri.scheme?.lowercase() in setOf(null, "http", "https", "mailto")
}

private fun isAllowedImageSrc(rawSrc: String): Boolean {
    val trimmed = rawSrc.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return true
    }
    if (SAFE_IMAGE_DATA_URL_REGEX.matches(trimmed)) {
        return !trimmed.startsWith("data:image/svg+xml", ignoreCase = true)
    }
    return false
}

private fun balanceAndSanitizeHtmlFragment(rawHtml: String): String {
    val doc = Jsoup.parseBodyFragment(rawHtml)
    doc.outputSettings().prettyPrint(false)
    doc.body().select(DISALLOWED_HTML_SELECTOR).remove()

    for (el in doc.body().select("*")) {
        val toRemove = mutableListOf<String>()
        for (attr in el.attributes()) {
            val key = attr.key.lowercase()
            if (key.startsWith("on") || key in UNSAFE_HTML_ATTRIBUTES) {
                toRemove += attr.key
            } else if ((key == "href" || key == "xlink:href") && !isAllowedLinkHref(attr.value)) {
                toRemove += attr.key
            } else if (key == "src" && (el.normalName() != "img" || !isAllowedImageSrc(attr.value))) {
                toRemove += attr.key
            }
        }
        toRemove.forEach { el.removeAttr(it) }
    }

    // Work only on sanitized nodes. No untrusted text is interpolated into tags or attributes.
    for (quote in doc.body().select("blockquote")) {
        val header = MarkdownContainers.Default.takeHeader(quote) ?: continue
        val kind = header.kind ?: continue
        val title = quote.child(0)
        val folding = header.fold != null
        quote.tagName(if (folding) "details" else "div")
            .addClass("callout").addClass("callout-${kind.name.lowercase()}")
        if (header.fold == '+') quote.attr("open", "")
        title.tagName(if (folding) "summary" else "div").addClass("callout-title")
        if (header.hideTitle) {
            if (folding) title.attr("aria-label", kind.name) else title.remove()
        } else if (title.text().isBlank() && title.childrenSize() == 0) {
            title.text(kind.name.lowercase().replaceFirstChar { it.uppercase() })
        }
    }
    wrapTopLevelTables(doc.body())
    return doc.body().html()
}

private fun wrapTopLevelTables(body: Element) {
    for (table in body.select("table")) {
        val nestedInTable = table.parents().any { it.normalName() == "table" }
        val alreadyWrapped = table.parent()?.hasClass("table-wrap") == true
        if (!nestedInTable && !alreadyWrapped) {
            table.wrap("<div class=\"table-wrap\"></div>")
        }
    }
}

internal fun generateMarkdownHtml(content: String): String {
    val preprocessed = preProcess(MarkdownContainers.Default.project(content).markdown)
    val tree = parseTreeSafely(preprocessed)
    val providers = flavour.createHtmlGeneratingProviders(LinkMap.buildLinkMap(tree, preprocessed), null) + mapOf(
        MarkdownTokenTypes.HTML_TAG to SafeExportHtmlTagProvider,
        MarkdownElementTypes.HTML_BLOCK to SafeExportHtmlBlockProvider,
        GFMElementTypes.INLINE_MATH to ExportMathProvider(inline = true),
        GFMElementTypes.BLOCK_MATH to ExportMathProvider(inline = false),
    )
    val rawHtml = HtmlGenerator(preprocessed, tree, providers, false).generateHtml()
    return escapeMathSpanHtml(balanceAndSanitizeHtmlFragment(rawHtml))
}

/**
 * 转义 math span 内的 `<` / `&`（保留作为纯函数幂等兜底；主路径已由 [ExportMathProvider] 在 AST 层转义）。
 */
private val MATH_SPAN_REGEX = Regex("""(<span class="math"[^>]*>)([\s\S]*?)</span>""")
private val UNESCAPED_AMP_REGEX = Regex("""&(?!(?:amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)""")

internal fun escapeMathSpanHtml(html: String): String =
    MATH_SPAN_REGEX.replace(html) { match ->
        val escaped = UNESCAPED_AMP_REGEX.replace(match.groupValues[2], "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        match.groupValues[1] + escaped + "</span>"
    }
