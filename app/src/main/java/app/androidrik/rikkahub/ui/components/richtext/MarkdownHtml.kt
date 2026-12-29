package app.androidrik.rikkahub.ui.components.richtext

import me.rerere.bettertext.markdown.ContainerHeader
import me.rerere.bettertext.markdown.DoubleTildeGfmFlavourDescriptor
import me.rerere.bettertext.markdown.FootnoteExtraction
import me.rerere.bettertext.markdown.MarkdownContainers
import me.rerere.bettertext.markdown.MarkdownFootnotes
import me.rerere.bettertext.markdown.MarkdownSpoilers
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
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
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
@media (prefers-color-scheme: dark) {
  .callout { border-color: var(--accent); }
  mark { background: rgba(255, 214, 10, 0.25); }
}
kbd { display: inline-block; padding: 0.1em 0.42em; font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 0.85em; line-height: 1.35; border: 1px solid color-mix(in srgb, currentColor 22%, transparent);
  border-bottom-width: 2px; border-radius: 5px; background: color-mix(in srgb, currentColor 7%, transparent); }
mark { background: rgba(255, 214, 10, 0.36); color: inherit; padding: 0.05em 0.25em; border-radius: 3px; }
.md-spoiler { background: color-mix(in srgb, currentColor 82%, transparent); color: transparent; border-radius: 4px;
  padding: 0 4px; cursor: pointer; transition: color 0.16s ease, background-color 0.16s ease; }
.md-spoiler:not(:hover):not(:focus):not(:focus-within):not(:active) * { opacity: 0; }
.md-spoiler:hover, .md-spoiler:focus, .md-spoiler:focus-within, .md-spoiler:active {
  background: color-mix(in srgb, currentColor 10%, transparent); color: inherit; }
.md-spoiler:hover *, .md-spoiler:focus *, .md-spoiler:focus-within *, .md-spoiler:active * { opacity: 1; }
.footnote-ref a { text-decoration: none; font-weight: 600; padding: 0 2px; border-radius: 3px; color: #3574d4; }
.footnotes { margin-top: 1.4em; padding-top: 0.8em; border-top: 1px solid color-mix(in srgb, currentColor 16%, transparent); font-size: 0.9em; }
.footnotes > ol { padding-inline-start: 1.4em; margin: 0; }
.footnotes li { margin: 0.4em 0; }
.footnote-body { display: inline; }
.footnote-body > p { margin: 0 0 0.35em 0; }
.footnote-body > p:last-child { display: inline; margin-bottom: 0; }
.footnote-backref { text-decoration: none; margin-inline-start: 0.45em; font-weight: 600; color: #3574d4; }
.md-container, .md-steps, .md-timeline, .md-tabs, .md-compare, .md-details, .md-file-tree {
  margin: 1em 0; padding: 0.8em 1em; border: 1px solid color-mix(in srgb, currentColor 15%, transparent);
  border-radius: 12px; background: color-mix(in srgb, currentColor 3%, transparent); }
.md-metrics table { display: block; border: none; width: 100%; }
.md-metrics thead tr { display: flex; flex-wrap: wrap; gap: .75em; }
.md-metrics tbody { display: grid; grid-template-columns: repeat(auto-fit,minmax(min(100%,9em),1fr)); gap: .65em; }
.md-metrics tbody tr { display: block; padding: .8em; border-radius: .85em; break-inside: avoid;
  background: color-mix(in srgb, currentColor 7%, transparent); }
.md-metrics table :is(td,th) { display: block; border: none; background: transparent; padding: .15em;
  text-align: start; white-space: normal; overflow-wrap: anywhere; font-size: .9em; }
.md-metrics tbody td:nth-child(2) { font-size: 1.35em; font-weight: 700; font-variant-numeric: tabular-nums; }
.md-container-title { font-weight: 650; margin-bottom: 0.65em; }
.md-details { padding: 0.65em 1em; }
.md-details > .md-details-summary { cursor: pointer; font-weight: 650; color: inherit; }
.md-steps-list { list-style: none; padding: 0; margin: 0; }
.md-step-item { position: relative; display: flex; align-items: flex-start; gap: 12px; padding-bottom: 14px; }
.md-step-item:last-child { padding-bottom: 0; }
.md-step-item:not(:last-child)::before { content: ""; position: absolute; left: 12px; top: 28px; bottom: 0;
  width: 2px; background: color-mix(in srgb, currentColor 18%, transparent); }
.md-step-num { flex: 0 0 26px; width: 26px; height: 26px; border-radius: 50%; display: flex; align-items: center;
  justify-content: center; font-size: 0.82em; font-weight: 700;
  background: color-mix(in srgb, #3574d4 16%, transparent); color: #3574d4; }
.md-step-content { flex: 1; min-width: 0; }
.md-step-title { font-weight: 650; margin-bottom: 4px; }
.md-step-body > :first-child, .md-timeline-body > :first-child, .md-tab-body > :first-child,
  .md-compare-item-body > :first-child { margin-top: 0; }
.md-step-body > :last-child, .md-timeline-body > :last-child, .md-tab-body > :last-child,
  .md-compare-item-body > :last-child { margin-bottom: 0; }
.md-timeline-list { display: flex; flex-direction: column; }
.md-timeline-item { position: relative; padding-inline-start: 22px; padding-bottom: 14px; }
.md-timeline-item:last-child { padding-bottom: 0; }
.md-timeline-item::after { content: ""; position: absolute; left: 4px; top: 6px; width: 9px; height: 9px;
  border-radius: 50%; background: #3574d4; box-shadow: 0 0 0 3px color-mix(in srgb, #3574d4 20%, transparent); }
.md-timeline-item:not(:last-child)::before { content: ""; position: absolute; left: 8px; top: 18px; bottom: 0;
  width: 1.5px; background: color-mix(in srgb, currentColor 18%, transparent); }
.md-timeline-tag { display: inline-block; padding: 1px 7px; margin-bottom: 4px; border-radius: 6px; font-size: 0.78em;
  font-weight: 650; background: color-mix(in srgb, #3574d4 14%, transparent); color: #3574d4; }
.md-timeline-title { font-weight: 650; margin-bottom: 4px; }
.md-tabs-panels { display: flex; flex-direction: column; gap: 10px; }
.md-tab-panel { border: 1px solid color-mix(in srgb, currentColor 12%, transparent); border-radius: 9px;
  padding: 0.65em 0.85em; background: color-mix(in srgb, currentColor 2%, transparent); }
.md-tab-title { font-weight: 650; font-size: 0.92em; margin-bottom: 0.45em; padding-bottom: 0.35em;
  border-bottom: 1px solid color-mix(in srgb, currentColor 10%, transparent); }
.md-compare-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 10px; }
.md-compare-item { min-width: 0; border: 1px solid color-mix(in srgb, currentColor 12%, transparent); border-radius: 9px;
  padding: 0.7em 0.85em; background: color-mix(in srgb, currentColor 2%, transparent); }
.md-compare-item-title { font-weight: 650; margin-bottom: 0.45em; }
@media (max-width: 520px) { .md-compare-grid { grid-template-columns: 1fr; } }
.md-file-tree { padding: 0.7em 0.9em; overflow-x: auto; }
.md-file-tree-header { font-family: ui-monospace, monospace; font-size: 0.78em; font-weight: 650; text-transform: uppercase;
  opacity: 0.72; margin-bottom: 0.5em; }
.md-file-tree-list { list-style: none; margin: 0; padding: 0; font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 0.88em; line-height: 1.55; }
.md-file-tree-list ul { list-style: none; margin: 0 0 0 0.55em; padding: 0 0 0 0.85em;
  border-inline-start: 1px solid color-mix(in srgb, currentColor 18%, transparent); }
.md-tree-row { display: flex; align-items: baseline; gap: 8px; white-space: nowrap; }
.md-tree-dir > .md-tree-row > .md-tree-name { font-weight: 650; }
.md-tree-comment { opacity: 0.65; font-family: -apple-system, 'Segoe UI', Roboto, sans-serif; font-size: 0.9em; }
@media print {
  .callout { break-inside: avoid; background: none; }
  .callout::details-content { content-visibility: visible; }
  .md-steps, .md-timeline, .md-tabs, .md-compare, .md-details, .md-file-tree { break-inside: avoid; }
  .md-compare-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .md-spoiler { color: inherit !important; background: rgba(128, 128, 128, 0.08) !important; border: 1px dashed rgba(128, 128, 128, 0.45); }
  .md-spoiler * { opacity: 1 !important; }
}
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
    for (quote in doc.body().select("blockquote").asReversed()) {
        val header = MarkdownContainers.Default.takeHeader(quote) ?: continue
        transformContainerBlockquote(doc, quote, header)
    }
    convertFileTreeBlocks(doc, doc.body())
    doc.body().select("span.md-spoiler").forEach { it.attr("tabindex", "0") }
    wrapTopLevelTables(doc.body())
    return doc.body().html()
}

private val HTML_TREE_LANGUAGES = setOf("language-tree", "language-filetree", "language-file-tree")
private val HTML_HEADING_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
private val HTML_TIMELINE_BRACKET_TAG = Regex("""^\[([^\]]{1,24})]\s*(.*)$""")
private val HTML_TIMELINE_SEPARATORS = listOf(" · ", " | ", " — ", " - ")

private fun transformContainerBlockquote(
    doc: Document,
    quote: Element,
    header: ContainerHeader,
) {
    val children = quote.children().toList()
    val titleEl = children.firstOrNull() ?: return
    val bodyEls = children.drop(1)
    val hasTitle = !header.hideTitle && (titleEl.text().isNotBlank() || titleEl.childrenSize() > 0)

    val kind = header.kind
    if (kind != null) {
        val folding = header.fold != null
        quote.tagName(if (folding) "details" else "div")
            .addClass("callout").addClass("callout-${kind.name.lowercase()}")
        if (header.fold == '+') quote.attr("open", "")
        titleEl.tagName(if (folding) "summary" else "div").addClass("callout-title")
        if (header.hideTitle) {
            if (folding) titleEl.attr("aria-label", kind.name) else titleEl.remove()
        } else if (titleEl.text().isBlank() && titleEl.childrenSize() == 0) {
            titleEl.text(kind.name.lowercase().replaceFirstChar { it.uppercase() })
        }
        return
    }

    val name = header.name.lowercase()
    if (name == "details") {
        quote.tagName("details").addClass("md-details")
        if (header.fold == '+') quote.attr("open", "")
        titleEl.tagName("summary").addClass("md-details-summary")
        if (!hasTitle) titleEl.text("Details")
        return
    }

    titleEl.remove()
    bodyEls.forEach { it.remove() }

    when (name) {
        "tab" -> {
            quote.tagName("div").addClass("md-tab-panel")
            val tabTitle = doc.createElement("div").addClass("md-tab-title")
            if (hasTitle) {
                titleEl.childNodes().toList().forEach { tabTitle.appendChild(it) }
            } else {
                tabTitle.text("Tab")
            }
            quote.appendChild(tabTitle)
            val tabBody = doc.createElement("div").addClass("md-tab-body")
            bodyEls.forEach { tabBody.appendChild(it) }
            quote.appendChild(tabBody)
            return
        }

        "item", "col", "side", "option" -> {
            quote.tagName("div").addClass("md-compare-item")
            if (hasTitle) {
                val itemTitle = doc.createElement("div").addClass("md-compare-item-title")
                titleEl.childNodes().toList().forEach { itemTitle.appendChild(it) }
                quote.appendChild(itemTitle)
            }
            val itemBody = doc.createElement("div").addClass("md-compare-item-body")
            bodyEls.forEach { itemBody.appendChild(it) }
            quote.appendChild(itemBody)
            return
        }
    }

    fun appendOuterTitle(target: Element) {
        if (!hasTitle) return
        val heading = doc.createElement("div").addClass("md-container-title")
        titleEl.childNodes().toList().forEach { heading.appendChild(it) }
        target.appendChild(heading)
    }

    when (name) {
        "metrics" -> {
            val table = bodyEls.singleOrNull()?.takeIf { it.normalName() == "table" }
            if (table != null && header.closed && isMetricTable(table)) {
                quote.tagName("div").addClass("md-metrics")
                appendOuterTitle(quote)
                quote.appendChild(table)
                return
            }
        }
        "steps" -> {
            val sections = extractHtmlSectionsOrListItems(bodyEls)
            if (sections != null) {
                quote.tagName("div").addClass("md-steps")
                appendOuterTitle(quote)
                val ol = doc.createElement("ol").addClass("md-steps-list")
                sections.prefix.forEach { quote.appendChild(it) }
                sections.items.forEachIndexed { idx, item ->
                    val li = doc.createElement("li").addClass("md-step-item")
                    li.appendChild(doc.createElement("div").addClass("md-step-num").text("${idx + 1}"))
                    val contentBox = doc.createElement("div").addClass("md-step-content")
                    if (item.heading != null) {
                        val stepTitle = doc.createElement("div").addClass("md-step-title")
                        item.heading.childNodes().toList().forEach { stepTitle.appendChild(it) }
                        contentBox.appendChild(stepTitle)
                    }
                    if (item.body.isNotEmpty() || item.inlineNodes.isNotEmpty()) {
                        val stepBody = doc.createElement("div").addClass("md-step-body")
                        item.inlineNodes.forEach { stepBody.appendChild(it) }
                        item.body.forEach { stepBody.appendChild(it) }
                        contentBox.appendChild(stepBody)
                    }
                    li.appendChild(contentBox)
                    ol.appendChild(li)
                }
                quote.appendChild(ol)
                return
            }
        }

        "timeline" -> {
            val sections = extractHtmlSectionsOrListItems(bodyEls)
            if (sections != null) {
                quote.tagName("div").addClass("md-timeline")
                appendOuterTitle(quote)
                val list = doc.createElement("div").addClass("md-timeline-list")
                sections.prefix.forEach { quote.appendChild(it) }
                sections.items.forEach { item ->
                    val entry = doc.createElement("div").addClass("md-timeline-item")
                    if (item.heading != null) {
                        val tag = extractLeadingTimelineTag(item.heading)
                        if (tag != null) {
                            entry.appendChild(doc.createElement("div").addClass("md-timeline-tag").text(tag))
                        }
                        if (item.heading.childNodeSize() > 0 && (item.heading.text().isNotBlank() || item.heading.childrenSize() > 0)) {
                            val titleDiv = doc.createElement("div").addClass("md-timeline-title")
                            item.heading.childNodes().toList().forEach { titleDiv.appendChild(it) }
                            entry.appendChild(titleDiv)
                        }
                        if (item.body.isNotEmpty()) {
                            val bodyDiv = doc.createElement("div").addClass("md-timeline-body")
                            item.body.forEach { bodyDiv.appendChild(it) }
                            entry.appendChild(bodyDiv)
                        }
                    } else {
                        val tag = extractTimelineTagFromListItemNodes(item.inlineNodes)
                        if (tag != null) {
                            entry.appendChild(doc.createElement("div").addClass("md-timeline-tag").text(tag))
                        }
                        val bodyDiv = doc.createElement("div").addClass("md-timeline-body")
                        item.inlineNodes.forEach { bodyDiv.appendChild(it) }
                        item.body.forEach { bodyDiv.appendChild(it) }
                        if (bodyDiv.childNodeSize() > 0) entry.appendChild(bodyDiv)
                    }
                    list.appendChild(entry)
                }
                quote.appendChild(list)
                return
            }
        }

        "tabs" -> {
            val childTabs = bodyEls.filter { it.hasClass("md-tab-panel") }
            val panels: List<Element>? = when {
                childTabs.isNotEmpty() && childTabs.size == bodyEls.size -> childTabs
                bodyEls.any { it.normalName() in HTML_HEADING_TAGS } -> {
                    val split = splitHtmlByLeadingHeading(bodyEls)
                    split.items.map { sec ->
                        doc.createElement("div").addClass("md-tab-panel").apply {
                            val t = doc.createElement("div").addClass("md-tab-title")
                            sec.heading?.childNodes()?.toList()?.forEach { t.appendChild(it) } ?: t.text("Tab")
                            appendChild(t)
                            val b = doc.createElement("div").addClass("md-tab-body")
                            sec.body.forEach { b.appendChild(it) }
                            appendChild(b)
                        }
                    }
                }
                childTabs.isNotEmpty() -> childTabs
                else -> null
            }
            if (panels != null) {
                quote.tagName("div").addClass("md-tabs")
                appendOuterTitle(quote)
                val container = doc.createElement("div").addClass("md-tabs-panels")
                panels.forEach { container.appendChild(it) }
                if (childTabs.isNotEmpty() && childTabs.size < bodyEls.size) {
                    val extras = bodyEls.filterNot { it.hasClass("md-tab-panel") }
                    if (extras.isNotEmpty()) {
                        val extraPanel = doc.createElement("div").addClass("md-tab-panel")
                        val extraBody = doc.createElement("div").addClass("md-tab-body")
                        extras.forEach { extraBody.appendChild(it) }
                        extraPanel.appendChild(extraBody)
                        container.appendChild(extraPanel)
                    }
                }
                quote.appendChild(container)
                return
            }
        }

        "compare" -> {
            val childItems = bodyEls.filter { it.hasClass("md-compare-item") }
            if (childItems.isNotEmpty()) {
                quote.tagName("div").addClass("md-compare")
                appendOuterTitle(quote)
                val grid = doc.createElement("div").addClass("md-compare-grid")
                childItems.forEach { grid.appendChild(it) }
                quote.appendChild(grid)
                bodyEls.filterNot { it.hasClass("md-compare-item") }.forEach { quote.appendChild(it) }
                return
            }
            if (bodyEls.any { it.normalName() in HTML_HEADING_TAGS }) {
                val split = splitHtmlByLeadingHeading(bodyEls)
                quote.tagName("div").addClass("md-compare")
                appendOuterTitle(quote)
                split.prefix.forEach { quote.appendChild(it) }
                val grid = doc.createElement("div").addClass("md-compare-grid")
                split.items.forEach { sec ->
                    val card = doc.createElement("div").addClass("md-compare-item")
                    sec.heading?.let { h ->
                        val t = doc.createElement("div").addClass("md-compare-item-title")
                        h.childNodes().toList().forEach { t.appendChild(it) }
                        card.appendChild(t)
                    }
                    val b = doc.createElement("div").addClass("md-compare-item-body")
                    sec.body.forEach { b.appendChild(it) }
                    card.appendChild(b)
                    grid.appendChild(card)
                }
                quote.appendChild(grid)
                return
            }
        }
    }

    quote.tagName("div").addClass("md-container").addClass("md-container-$name")
    appendOuterTitle(quote)
    bodyEls.forEach { quote.appendChild(it) }
}

private fun isMetricTable(table: Element): Boolean {
    val columns = table.select("thead th").size
    val rows = table.select("tbody tr")
    return columns in 2..3 && rows.size in 1..MAX_METRICS && rows.all {
        it.childrenSize() == columns && it.child(0).text().isNotBlank() && it.child(1).text().isNotBlank()
    }
}

private data class HtmlStructuredItem(
    val heading: Element? = null,
    val inlineNodes: List<org.jsoup.nodes.Node> = emptyList(),
    val body: List<Element> = emptyList(),
)

private data class HtmlStructuredSplit(
    val prefix: List<Element>,
    val items: List<HtmlStructuredItem>,
)

private fun splitHtmlByLeadingHeading(elements: List<Element>): HtmlStructuredSplit {
    val splitTag = elements.firstOrNull { it.normalName() in HTML_HEADING_TAGS }?.normalName()
        ?: return HtmlStructuredSplit(elements, emptyList())
    val prefix = mutableListOf<Element>()
    val items = mutableListOf<HtmlStructuredItem>()
    var currentHeading: Element? = null
    var currentBody = mutableListOf<Element>()
    for (el in elements) {
        if (el.normalName() == splitTag) {
            if (currentHeading != null) {
                items.add(HtmlStructuredItem(heading = currentHeading, body = currentBody))
                currentBody = mutableListOf()
            }
            currentHeading = el
        } else if (currentHeading == null) {
            prefix.add(el)
        } else {
            currentBody.add(el)
        }
    }
    if (currentHeading != null) {
        items.add(HtmlStructuredItem(heading = currentHeading, body = currentBody))
    }
    return HtmlStructuredSplit(prefix, items)
}

private fun extractHtmlSectionsOrListItems(elements: List<Element>): HtmlStructuredSplit? {
    if (elements.any { it.normalName() in HTML_HEADING_TAGS }) {
        return splitHtmlByLeadingHeading(elements)
    }
    val singleList = elements.singleOrNull()?.takeIf { it.normalName() == "ol" || it.normalName() == "ul" }
        ?: return null
    val listItems = singleList.children().filter { it.normalName() == "li" }
    if (listItems.isEmpty()) return null
    return HtmlStructuredSplit(
        prefix = emptyList(),
        items = listItems.map { li ->
            HtmlStructuredItem(inlineNodes = li.childNodes().toList())
        },
    )
}

private fun extractLeadingTimelineTag(element: Element): String? {
    val firstText = element.childNodes().firstOrNull() as? TextNode ?: return null
    val raw = firstText.wholeText
    HTML_TIMELINE_BRACKET_TAG.matchEntire(raw)?.let { match ->
        val tag = match.groupValues[1].trim().takeIf { it.isNotEmpty() } ?: return null
        val remainder = match.groupValues[2]
        if (remainder.isEmpty()) firstText.remove() else firstText.text(remainder)
        return tag
    }
    for (sep in HTML_TIMELINE_SEPARATORS) {
        val idx = raw.indexOf(sep)
        if (idx in 1..24) {
            val tag = raw.substring(0, idx).trim().takeIf { it.isNotEmpty() } ?: continue
            val remainder = raw.substring(idx + sep.length)
            if (remainder.isEmpty()) firstText.remove() else firstText.text(remainder)
            return tag
        }
    }
    return null
}

private fun extractTimelineTagFromListItemNodes(nodes: List<org.jsoup.nodes.Node>): String? {
    val firstEl = nodes.firstOrNull { it !is TextNode || it.wholeText.isNotBlank() }
    return when (firstEl) {
        is Element -> if (firstEl.normalName() == "p") extractLeadingTimelineTag(firstEl) else null
        is TextNode -> {
            val raw = firstEl.wholeText
            HTML_TIMELINE_BRACKET_TAG.matchEntire(raw)?.let { match ->
                val tag = match.groupValues[1].trim().takeIf { it.isNotEmpty() } ?: return null
                val remainder = match.groupValues[2]
                firstEl.text(remainder)
                return tag
            }
            for (sep in HTML_TIMELINE_SEPARATORS) {
                val idx = raw.indexOf(sep)
                if (idx in 1..24) {
                    val tag = raw.substring(0, idx).trim().takeIf { it.isNotEmpty() } ?: continue
                    firstEl.text(raw.substring(idx + sep.length))
                    return tag
                }
            }
            null
        }
        else -> null
    }
}

private fun convertFileTreeBlocks(doc: Document, body: Element) {
    for (code in body.select("pre > code").toList()) {
        val lang = code.classNames().firstOrNull { it in HTML_TREE_LANGUAGES } ?: continue
        val pre = code.parent()?.takeIf { it.normalName() == "pre" } ?: continue
        val nodes = parseFileTree(code.wholeText()) ?: continue
        val card = doc.createElement("div").addClass("md-file-tree")
        val label = lang.removePrefix("language-").uppercase()
        card.appendChild(doc.createElement("div").addClass("md-file-tree-header").text(label))
        card.appendChild(buildFileTreeListElement(doc, nodes))
        pre.replaceWith(card)
    }
}

private fun buildFileTreeListElement(doc: Document, nodes: List<FileTreeNode>): Element {
    val ul = doc.createElement("ul").addClass("md-file-tree-list")
    for (node in nodes) {
        val li = doc.createElement("li").addClass(if (node.isDirectory) "md-tree-dir" else "md-tree-file")
        val row = doc.createElement("div").addClass("md-tree-row")
        row.appendChild(
            doc.createElement("span").addClass("md-tree-name")
                .text(node.name + if (node.isDirectory) "/" else ""),
        )
        if (!node.comment.isNullOrBlank()) {
            row.appendChild(doc.createElement("span").addClass("md-tree-comment").text("# ${node.comment}"))
        }
        li.appendChild(row)
        if (node.isDirectory && node.children.isNotEmpty()) {
            li.appendChild(buildFileTreeListElement(doc, node.children))
        }
        ul.appendChild(li)
    }
    return ul
}

private fun injectFootnotesHtml(
    html: String,
    footnotes: FootnoteExtraction,
    idPrefix: String,
): String {
    val withRefs = if (footnotes.placeholders.isEmpty()) {
        html
    } else {
        val seenFirst = HashSet<Int>()
        val tokenRegex = Regex(footnotes.placeholders.keys.joinToString("|") { Regex.escape(it) })
        tokenRegex.replace(html) { match ->
            val placeholder = footnotes.placeholders[match.value] ?: return@replace match.value
            val num = placeholder.number
            val idAttr = if (seenFirst.add(num)) " id=\"${idPrefix}fnref-$num\"" else ""
            "<sup$idAttr class=\"footnote-ref\"><a href=\"#${idPrefix}fn-$num\">[$num]</a></sup>"
        }
    }
    val sb = StringBuilder(withRefs.length + 256)
    sb.append(withRefs)
    sb.append("\n<section class=\"footnotes\">\n<ol>\n")
    for (item in footnotes.items) {
        val bodyHtml = generateMarkdownHtml(item.rawBody, idPrefix = "", allowFootnotes = false)
        sb.append("<li id=\"").append(idPrefix).append("fn-").append(item.number).append("\">")
        sb.append("<div class=\"footnote-body\">").append(bodyHtml).append("</div>")
        sb.append("<a href=\"#").append(idPrefix).append("fnref-").append(item.number)
            .append("\" class=\"footnote-backref\" aria-label=\"Back to reference ").append(item.number)
            .append("\">↩</a>")
        sb.append("</li>\n")
    }
    sb.append("</ol>\n</section>")
    return sb.toString()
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

internal fun generateMarkdownHtml(
    content: String,
    idPrefix: String = "",
    allowFootnotes: Boolean = true,
): String {
    val footnotes = if (allowFootnotes) MarkdownFootnotes.extract(content, streaming = false) else null
    val bodySource = footnotes?.body ?: content
    val projected = MarkdownContainers.Default.project(bodySource).markdown
    val preprocessed = preProcess(projected)
    val spoilerTree = if (MarkdownSpoilers.hasCandidates(preprocessed)) parseTreeSafely(preprocessed) else null
    val withSpoilers = if (spoilerTree != null) {
        MarkdownSpoilers.transform(preprocessed, MarkdownSpoilers.collectAllProtected(spoilerTree, 0))
    } else {
        preprocessed
    }
    val tree = parseTreeSafely(withSpoilers)
    val providers = flavour.createHtmlGeneratingProviders(LinkMap.buildLinkMap(tree, withSpoilers), null) + mapOf(
        MarkdownTokenTypes.HTML_TAG to SafeExportHtmlTagProvider,
        MarkdownElementTypes.HTML_BLOCK to SafeExportHtmlBlockProvider,
        GFMElementTypes.INLINE_MATH to ExportMathProvider(inline = true),
        GFMElementTypes.BLOCK_MATH to ExportMathProvider(inline = false),
    )
    val rawHtml = HtmlGenerator(withSpoilers, tree, providers, false).generateHtml()
    val sanitized = escapeMathSpanHtml(balanceAndSanitizeHtmlFragment(rawHtml))
    if (footnotes == null || footnotes.items.isEmpty()) return sanitized
    val safePrefix = idPrefix.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    return injectFootnotesHtml(sanitized, footnotes, safePrefix)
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
