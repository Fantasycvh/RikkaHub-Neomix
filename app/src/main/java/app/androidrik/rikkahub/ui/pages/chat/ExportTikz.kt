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

/** 匹配 `$$...$$` 与 `\[...\]` 块级数学定界符 */
internal val EXPORT_DISPLAY_MATH_REGEX = Regex("""\$\$([\s\S]*?)\$\$|\\\[([\s\S]*?)\\\]""")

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
            val inner = (match.groupValues[1].ifEmpty { match.groupValues[2] })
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
 * PNG 导出预热清单：动态 html 卡片与 mermaid 围栏（SVG 由矢量路径直出，无需预热）。
 * mermaid 只从 Markdown 文本段中抽取围栏，避免把卡片内部或代码示例里的字样误当成图。
 */
internal fun collectCardSnapshotRequests(
    messages: List<UIMessage>,
    cardConfig: CardRenderConfig,
): List<CardSnapshotRequest> {
    val htmlCards = collectExportCards(messages, cardConfig)
        .filterNot { it.sourceLanguage.equals("svg", ignoreCase = true) }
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
 */
internal fun buildCardExportIframe(document: String, title: String?, chart: Boolean = false): String = buildString {
    val height = if (chart) "clamp(340px, calc(170px + 48vw), 460px)" else "320px"
    append("<iframe sandbox=\"allow-scripts\" style=\"width:100%;min-height:$height;border:0;\"")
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
        val path = match.groupValues[1]
        val bytes = path.takeIf { it in CardLocalAssets.ALLOWED_ASSET_PATHS }?.let(readAsset)
        if (bytes == null) "" else "<script>${bytes.toString(Charsets.UTF_8)}</script>"
    }
    return links.replace(withScripts) { match ->
        val path = match.groupValues[1]
        val css = path.takeIf { it in CardLocalAssets.ALLOWED_ASSET_PATHS && it.endsWith(".css") }
            ?.let(readAsset)
            ?.toString(Charsets.UTF_8)
        if (css == null) "" else "<style>${inlineCssFontUrls(css, readAsset)}</style>"
    }
}

/** Rewrites KaTeX font references (`url(fonts/X.woff2)`) into base64 data URIs. */
internal fun inlineCssFontUrls(css: String, readAsset: (String) -> ByteArray?): String {
    val fontUrl = Regex("""url\(\s*["']?(?:\./)?(fonts/[A-Za-z0-9_.-]+\.woff2)["']?\s*\)""")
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

/**
 * Renders one html/svg card for the HTML export: SVG stays inline vector, HTML becomes a
 * self-contained sandboxed iframe with the local visualization libraries inlined.
 */
internal fun renderCardPieceHtml(
    context: Context,
    piece: MessagePiece.HtmlCard,
    allowExternalResources: Boolean,
): String {
    if (piece.sourceLanguage.equals("svg", ignoreCase = true)) {
        return "<div class=\"card-svg\">${piece.html}</div>"
    }
    val document = CardDocumentBuilder.buildDocument(
        rawHtml = piece.html,
        theme = CardExportSnapshots.defaultTheme(),
        allowExternalResources = allowExternalResources,
        sourceLanguage = piece.sourceLanguage,
    )
    val inlined = inlineCardLocalAssets(document) { path ->
        runCatching { context.assets.open("cards/$path").use { it.readBytes() } }.getOrNull()
    }
    return buildCardExportIframe(inlined, piece.title)
}
