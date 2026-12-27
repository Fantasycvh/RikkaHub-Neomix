package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import java.util.Base64
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.tikz.TikzDiagramDetector
import app.androidrik.rikkahub.tikz.TikzSvgCache
import app.androidrik.rikkahub.tikz.parseValidTikzSvg
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardLocalAssets
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.CardSnapshotRequest
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.richtext.LatexEnvironments
import app.androidrik.rikkahub.ui.components.richtext.markdownCodeRegions
import app.androidrik.rikkahub.ui.components.richtext.normalizeDisplayMath
import app.androidrik.rikkahub.utils.escapeHtml
import org.jsoup.Jsoup

/** 匹配 `$$...$$` 与 `\[...\]` 块级数学定界符，跳过行内 `\\` 换行命令避免将 `\\[4pt]` 误判为公式起点。 */
internal val EXPORT_DISPLAY_MATH_REGEX = Regex("""(\\\\)|\$\$([\s\S]*?)\$\$|\\\[([\s\S]*?)\\\]""")

/**
 * 扫描并替换 markdown 中的 TikZ 图表（先归一化裸环境，再统一识别代码围栏与 `$$`/`\[...\]`）。
 * 返回：替换占位符后的文本 + 待查询缓存源码列表（按出现顺序，已剥离外层数学定界符）。
 */
internal fun extractTikzPlaceholders(content: String, prefix: String = "%%TIKZ_PH_"): Pair<String, List<String>> {
    val normalized = LatexEnvironments.normalize(content)
    val pending = mutableListOf<String>()
    val sb = StringBuilder(normalized.length)
    var cursor = 0

    // 第一遍：按文本顺序扫描代码围栏；围栏外再替换 $$...$$ / \[...\] 图表块
    fun processOutsideFence(segment: String) {
        val replaced = EXPORT_DISPLAY_MATH_REGEX.replace(segment) { match ->
            if (match.groups[1] != null) return@replace match.value
            val inner = match.groupValues[2].ifEmpty { match.groupValues[3] }
            if (TikzDiagramDetector.isDiagramCode(inner)) {
                val placeholder = "$prefix${pending.size}%%"
                // 与聊天中的空行折叠一致，否则导出与聊天使用不同的缓存键。
                pending.add(normalizeDisplayMath(match.value).drop(2).dropLast(2).trim())
                placeholder
            } else {
                match.value
            }
        }
        sb.append(replaced)
    }

    for (region in markdownCodeRegions(normalized)) {
        processOutsideFence(normalized.substring(cursor, region.range.first))
        val body = region.body?.let { normalized.substring(it) }
        if (body != null && TikzDiagramDetector.shouldRenderFence(region.language, body)) {
            val placeholder = "$prefix${pending.size}%%"
            pending.add(TikzDiagramDetector.stripMathWrappers(body))
            sb.append(placeholder)
        } else {
            sb.append(normalized, region.range.first, region.range.last + 1)
        }
        cursor = region.range.last + 1
    }
    processOutsideFence(normalized.substring(cursor))
    return sb.toString() to pending
}

/**
 * T1（包 5）：原生 TeX 引擎已移除，导出只读取 [TikzSvgCache] 中已有的历史 SVG。
 * 未命中返回 null，由调用方回退为 `<pre><code class="language-tikz">` 源码块。
 */
internal fun cachedTikzSvg(context: Context, code: String): String? {
    val trimmed = code.trim()
    val cached = TikzSvgCache.get(context, trimmed) ?: return null
    return cached.takeIf { parseValidTikzSvg(it) != null }
}

/** 收集消息里的可交互卡片（html/svg 围栏与裸 HTML），与聊天渲染同一份 [HtmlCardSplitter] 口径。 */
internal fun collectExportCards(
    messages: List<UIMessage>,
    cardConfig: CardRenderConfig,
): List<MessagePiece.HtmlCard> {
    if (!cardConfig.enabled) return emptyList()
    return messages.flatMap { message ->
        message.parts.filterIsInstance<UIMessagePart.Text>().flatMap { part ->
            HtmlCardSplitter.split(
                text = part.text,
                autoRenderFencedHtml = cardConfig.autoRenderFencedHtml,
                autoRenderRawHtml = cardConfig.autoRenderRawHtml,
            ).filterIsInstance<MessagePiece.HtmlCard>()
        }
    }
}

/**
 * 纯 SVG 走同步矢量光栅；含 `<style>` / CSS 变量 / `<script>` / `<foreignObject>` 的非纯 SVG
 * 必须进离屏 WebView 快照列表，避免 AndroidSVG 丢失样式或失败退化为源码。
 */
internal fun shouldPreRenderSvgSnapshot(html: String): Boolean =
    !isPureInlineSvg(html) || html.contains("var(--", ignoreCase = true)

/**
 * PNG 导出预热清单：动态 html 卡片、非纯 svg 卡片与 mermaid 围栏（纯 SVG 由矢量路径直出，无需预热）。
 * mermaid 只从 Markdown 文本段中抽取围栏，避免把卡片内部或代码示例里的字样误当成图。
 */
internal fun collectCardSnapshotRequests(
    messages: List<UIMessage>,
    cardConfig: CardRenderConfig,
): List<CardSnapshotRequest> {
    val htmlCards = collectExportCards(messages, cardConfig)
        .filterNot { it.sourceLanguage.equals("svg", ignoreCase = true) && !shouldPreRenderSvgSnapshot(it.html) }
        .map { CardExportSnapshots.request(it.html, it.sourceLanguage, cardConfig.allowExternalResources) }

    val mermaidBlocks = messages.flatMap { message ->
        message.parts.filterIsInstance<UIMessagePart.Text>().flatMap { part ->
            val markdownTexts: List<String> = if (cardConfig.enabled) {
                HtmlCardSplitter.split(
                    text = part.text,
                    autoRenderFencedHtml = cardConfig.autoRenderFencedHtml,
                    autoRenderRawHtml = cardConfig.autoRenderRawHtml,
                ).mapNotNull { (it as? MessagePiece.Markdown)?.content }
            } else {
                listOf(part.text)
            }
            markdownTexts.flatMap { md ->
                markdownCodeRegions(md).mapNotNull { region ->
                    val body = region.body ?: return@mapNotNull null
                    if (region.language.equals(CardExportSnapshots.MERMAID_LANGUAGE, ignoreCase = true)) {
                        md.substring(body)
                    } else {
                        null
                    }
                }
            }
        }
    }.map { CardExportSnapshots.mermaidRequest(it) }

    return (htmlCards + mermaidBlocks).distinctBy { it.key }
}

/** Escapes a document for the `srcdoc` attribute of a sandboxed iframe. */
internal fun escapeHtmlAttribute(value: String): String = value
    .replace("&", "&amp;")
    .replace("\"", "&quot;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")

/**
 * Wraps a fully self-contained card document in a sandboxed iframe so the exported `.html`
 * keeps scripts enabled without granting access to the surrounding document.
 *
 * Uses `height` (as the initial no-JS fallback) + `min-height:80px` instead of a rigid `min-height:320px`
 * so the parent resize bridge can both expand tall cards and shrink short cards cleanly.
 */
internal fun buildCardExportIframe(document: String, title: String?, chart: Boolean = false): String = buildString {
    val height = if (chart) "clamp(340px, calc(170px + 48vw), 460px)" else "320px"
    append("<iframe sandbox=\"allow-scripts\" class=\"card-frame\" data-rikka-card-frame=\"1\"")
    append(" style=\"width:100%;height:$height;min-height:80px;border:0;display:block;\"")
    if (!title.isNullOrBlank()) {
        append(" title=\"").append(escapeHtmlAttribute(title)).append("\"")
    }
    append(" srcdoc=\"").append(escapeHtmlAttribute(document)).append("\"></iframe>")
}

/**
 * Replaces `https://cards.rikkahub.invalid/assets/...` script/link references with their inlined
 * content so the exported single-file HTML opens offline in a desktop browser.
 *
 * [readAsset] receives the validated asset path (e.g. `chart.umd.min.js`) and returns its bytes.
 * Pure Kotlin: JVM unit tests drive it with a fake loader.
 */
internal fun inlineCardLocalAssets(
    document: String,
    readAsset: (String) -> ByteArray?,
): String {
    if (CARD_ASSET_BASE_URL !in document) return document
    val scripts = Regex(
        """<script\b[^>]*\bsrc\s*=\s*["']""" + Regex.escape(CARD_ASSET_BASE_URL) +
            """([^"']+)["'][^>]*>\s*</script\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    val links = Regex(
        """<link\b[^>]*\bhref\s*=\s*["']""" + Regex.escape(CARD_ASSET_BASE_URL) +
            """([^"']+)["'][^>]*/?>""",
        RegexOption.IGNORE_CASE,
    )
    val withScripts = scripts.replace(document) { match ->
        val resolved = CardLocalAssets.resolveAllowedAssetPath(CARD_ASSET_BASE_URL + match.groupValues[1])
        val bytes = resolved?.let(readAsset)
        if (bytes == null) "" else "<script>${bytes.toString(Charsets.UTF_8)}</script>"
    }
    return links.replace(withScripts) { match ->
        val resolved = CardLocalAssets.resolveAllowedAssetPath(CARD_ASSET_BASE_URL + match.groupValues[1])
        val css = resolved?.takeIf { it.endsWith(".css") }
            ?.let(readAsset)
            ?.toString(Charsets.UTF_8)
        if (css == null) "" else "<style>${inlineCssFontUrls(css, readAsset)}</style>"
    }
}

/** Rewrites KaTeX font references (`url(fonts/X.woff2)`) into base64 data URIs. */
internal fun inlineCssFontUrls(css: String, readAsset: (String) -> ByteArray?): String {
    val fontUrl = Regex("""url\(\s*["']?(?:\./)?(fonts/[A-Za-z0-9_.-]+\.woff2)(?:[?#][^)"'\s]*)?["']?\s*\)""")
    return fontUrl.replace(css) { match ->
        val path = match.groupValues[1]
        val bytes = path.takeIf { it in CardLocalAssets.ALLOWED_ASSET_PATHS }?.let(readAsset)
        if (bytes == null) {
            match.value
        } else {
            val base64 = Base64.getEncoder().encodeToString(bytes)
            "url(data:font/woff2;base64,$base64)"
        }
    }
}

/** Fallback block for historical TikZ without a cached SVG (design §8.5). */
internal fun tikzSourceFallbackBlock(code: String): String =
    "<pre><code class=\"language-tikz\">${code.escapeHtml()}</code></pre>"

private val SVG_PROLOGUE_REGEX = Regex(
    """^(?:[\s\uFEFF]|<\?xml\b[\s\S]*?\?>|<!--[\s\S]*?-->)*""",
    RegexOption.IGNORE_CASE,
)
private val INLINE_SVG_TAGS = setOf(
    "svg", "g", "defs", "symbol", "use", "title", "desc", "path", "rect", "circle", "ellipse",
    "line", "polygon", "polyline", "text", "tspan", "textpath", "marker", "clippath", "mask",
    "lineargradient", "radialgradient", "stop", "pattern",
)
private val SVG_LOCAL_URL = Regex("""url\(\s*["']?#[\w.:-]+["']?\s*\)""", RegexOption.IGNORE_CASE)
private val SVG_STRUCTURE_TAG_REGEX = Regex(
    """<!--[\s\S]*?-->|<(/?)svg(?=[\s>/])(?:[^>"'/]++|/(?!>)|"[^"]*"|'[^']*')*+(/?)>""",
    RegexOption.IGNORE_CASE,
)
private val SVG_ID_DEF_REGEX = Regex(
    """(?<![\w:-])id\s*=\s*(?:"([^"\s]+)"|'([^'\s]+)')""",
    RegexOption.IGNORE_CASE,
)
private val SVG_ID_REF_REGEX = Regex(
    """((?<![\w:-])id\s*=\s*)(?:"([^"\s]+)"|'([^'\s]+)')|(url\(\s*["']?#)([^)"'\s]+)(["']?\s*\))|((?:xlink:)?href\s*=\s*["']#)([^"'\s]+)(["'])|(aria-(?:labelledby|describedby)\s*=\s*)(?:"([^"]*)"|'([^']*)')""",
    RegexOption.IGNORE_CASE,
)

internal fun stripSvgPrologue(svg: String): String =
    SVG_PROLOGUE_REGEX.replaceFirst(svg, "").trim()

/**
 * Returns true only when [html] is a single balanced `<svg>...</svg>` root free of `<style>`,
 * `<script>`, `<foreignObject>`, inline event handlers, or `javascript:` URLs.
 * Impure SVGs are routed to a sandboxed card iframe so their styles/scripts stay isolated.
 */
internal fun isPureInlineSvg(html: String): Boolean {
    val cleaned = stripSvgPrologue(html)
    if (!cleaned.startsWith("<svg", ignoreCase = true)) return false
    // Check the browser-facing structure and decoded attribute values. Only
    // static shapes and local references belong in the parent document.
    val root = Jsoup.parseBodyFragment(cleaned).body().children().singleOrNull() ?: return false
    if (root.normalName() != "svg") return false
    for (element in root.allElements) {
        if (element.normalName().lowercase() !in INLINE_SVG_TAGS) return false
        for (attr in element.attributes()) {
            val key = attr.key.lowercase()
            val value = attr.value.trim()
            if (key.startsWith("on") || key == "style" || key == "src" || key == "xml:base") return false
            if ((key == "href" || key.endsWith(":href")) && !value.startsWith('#')) return false
            if (value.contains("url(", ignoreCase = true) && !SVG_LOCAL_URL.matches(value)) return false
        }
    }
    var depth = 0
    var opened = false
    for (match in SVG_STRUCTURE_TAG_REGEX.findAll(cleaned)) {
        val raw = match.value
        if (raw.startsWith("<!--")) continue
        val isClosing = match.groupValues[1].isNotEmpty()
        val isSelfClosing = match.groupValues[2].isNotEmpty()
        if (!opened) {
            if (match.range.first != 0 || isClosing) return false
            opened = true
            if (isSelfClosing) return match.range.last == cleaned.lastIndex
            depth = 1
        } else if (!isClosing) {
            if (!isSelfClosing) depth++
        } else {
            depth--
            if (depth == 0) return match.range.last == cleaned.lastIndex
            if (depth < 0) return false
        }
    }
    return false
}

/**
 * Prefixes `id` definitions and intra-SVG `#id` references (`url(#...)`, `href`, `xlink:href`,
 * `aria-labelledby`, `aria-describedby`) so multiple inline SVGs never collide on `<clipPath>`,
 * gradients, markers, or glyphs. Returns [svg] unchanged when it declares no `id`.
 */
internal fun namespaceSvgIds(svg: String, prefix: String): String {
    if (prefix.isEmpty()) return svg
    val ids = SVG_ID_DEF_REGEX.findAll(svg)
        .mapNotNull { it.groupValues[1].ifEmpty { it.groupValues[2] }.takeIf(String::isNotEmpty) }
        .toSet()
    if (ids.isEmpty()) return svg
    return SVG_ID_REF_REGEX.replace(svg) { m ->
        when {
            m.groupValues[1].isNotEmpty() -> {
                val id = m.groupValues[2].ifEmpty { m.groupValues[3] }
                if (id !in ids) m.value
                else {
                    val q = if (m.groupValues[2].isNotEmpty()) '"' else '\''
                    "${m.groupValues[1]}$q$prefix$id$q"
                }
            }
            m.groupValues[4].isNotEmpty() -> {
                val id = m.groupValues[5]
                if (id in ids) "${m.groupValues[4]}$prefix$id${m.groupValues[6]}" else m.value
            }
            m.groupValues[7].isNotEmpty() -> {
                val id = m.groupValues[8]
                if (id in ids) "${m.groupValues[7]}$prefix$id${m.groupValues[9]}" else m.value
            }
            m.groupValues[10].isNotEmpty() -> {
                val doubleQuoted = m.groupValues[11].isNotEmpty() || !m.value.endsWith('\'')
                val rawList = if (doubleQuoted) m.groupValues[11] else m.groupValues[12]
                val q = if (doubleQuoted) '"' else '\''
                val mapped = rawList.split(Regex("""\s+""")).joinToString(" ") { tok ->
                    if (tok in ids) "$prefix$tok" else tok
                }
                "${m.groupValues[10]}$q$mapped$q"
            }
            else -> m.value
        }
    }
}

/**
 * Renders one html/svg card for the HTML export: pure SVG stays inline vector with isolated IDs,
 * while HTML (and `<style>`/`<script>`/`<foreignObject>` SVGs) becomes a self-contained sandboxed
 * iframe with the local visualization libraries inlined.
 */
internal fun renderCardPieceHtml(
    piece: MessagePiece.HtmlCard,
    allowExternalResources: Boolean,
    svgIdPrefix: String = "",
    readAsset: (String) -> ByteArray?,
): String {
    if (piece.sourceLanguage.equals("svg", ignoreCase = true) && isPureInlineSvg(piece.html)) {
        val cleaned = stripSvgPrologue(piece.html)
        return "<div class=\"card-svg\">${namespaceSvgIds(cleaned, svgIdPrefix)}</div>"
    }
    val document = CardDocumentBuilder.buildDocument(
        rawHtml = piece.html,
        theme = CardExportSnapshots.defaultTheme(),
        allowExternalResources = allowExternalResources,
        sourceLanguage = piece.sourceLanguage,
    )
    val inlined = inlineCardLocalAssets(document, readAsset)
    return buildCardExportIframe(inlined, piece.title)
}

internal fun renderCardPieceHtml(
    context: Context,
    piece: MessagePiece.HtmlCard,
    allowExternalResources: Boolean,
    svgIdPrefix: String = "",
): String = renderCardPieceHtml(
    piece = piece,
    allowExternalResources = allowExternalResources,
    svgIdPrefix = svgIdPrefix,
) { path ->
    runCatching { context.assets.open("cards/$path").use { it.readBytes() } }.getOrNull()
}
