package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import java.time.LocalDateTime
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.export.readableExportParts
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.semanticRole
import app.androidrik.ai.util.EncodedImage
import app.androidrik.ai.util.encodeBase64
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.buildConversationExportFileName
import app.androidrik.rikkahub.data.export.effectiveExportDisplayConfig
import app.androidrik.rikkahub.data.export.messageExportDisplayConfig
import app.androidrik.rikkahub.data.export.resolveExportMessageTimestamp
import app.androidrik.rikkahub.data.export.resolveExportModelLabel
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.HtmlCardSplitter
import app.androidrik.rikkahub.ui.components.cards.MessagePiece
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.CHART_LIBRARY
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.message.isSuccessfulChartDisplay
import app.androidrik.rikkahub.ui.components.richtext.CALLOUT_CSS
import app.androidrik.rikkahub.ui.components.richtext.generateMarkdownHtml
import app.androidrik.rikkahub.utils.JsonInstantPretty
import app.androidrik.rikkahub.utils.escapeHtml
import app.androidrik.rikkahub.utils.toLocalString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * T1（包 5）：导出不再编译 TikZ——命中 [TikzSvgCache] 的历史图内联为矢量 `<svg>`，
 * 未命中回退 `<pre><code class="language-tikz">`（design §8.5）。
 * html/svg 卡片按 [HtmlCardSplitter] 与聊天同一口径拆分后单独导出。
 */
internal suspend fun renderExportMarkdown(
    context: Context,
    content: String,
    cardConfig: CardRenderConfig,
    footnoteIdPrefix: String = "",
): String = renderExportMarkdown(
    content = content,
    cardConfig = cardConfig,
    nextSvgIdPrefix = { "c${java.util.UUID.randomUUID()}_" },
    compileTikz = { cachedTikzSvg(context, it) },
    readCardAsset = { path -> runCatching { context.assets.open("cards/$path").use { it.readBytes() } }.getOrNull() },
    footnoteIdPrefix = footnoteIdPrefix,
)

internal suspend fun renderExportMarkdown(
    content: String,
    cardConfig: CardRenderConfig,
    nextSvgIdPrefix: () -> String,
    compileTikz: suspend (String) -> String?,
    readCardAsset: (String) -> ByteArray?,
    footnoteIdPrefix: String = "",
): String {
    suspend fun renderText(text: String, textPrefix: String): String =
        renderTikzHtml(text, svgIdPrefix = nextSvgIdPrefix(), footnoteIdPrefix = textPrefix, compile = compileTikz)

    if (!cardConfig.enabled) return renderText(content, footnoteIdPrefix)
    val pieces = HtmlCardSplitter.split(
        text = content,
        autoRenderFencedHtml = cardConfig.autoRenderFencedHtml,
        autoRenderRawHtml = cardConfig.autoRenderRawHtml,
    )
    val sb = StringBuilder(content.length + 256)
    var mdSegmentIndex = 0
    pieces.forEach { piece ->
        when (piece) {
            is MessagePiece.Markdown -> {
                val segPrefix = if (mdSegmentIndex++ == 0) footnoteIdPrefix else "${footnoteIdPrefix}s${mdSegmentIndex}-"
                sb.append(renderText(piece.content, segPrefix))
            }
            is MessagePiece.HtmlCard -> {
                sb.append(
                    renderCardPieceHtml(
                        piece = piece,
                        allowExternalResources = cardConfig.allowExternalResources,
                        svgIdPrefix = nextSvgIdPrefix(),
                        readAsset = readCardAsset,
                    ),
                )
                sb.append('\n')
            }
        }
    }
    return sb.toString()
}

internal suspend fun renderTikzHtml(content: String, compile: suspend (String) -> String?): String =
    renderTikzHtml(content = content, svgIdPrefix = "", footnoteIdPrefix = "", compile = compile)

internal suspend fun renderTikzHtml(
    content: String,
    svgIdPrefix: String,
    footnoteIdPrefix: String = "",
    compile: suspend (String) -> String?,
): String {
    // 消息正文和代码示例也可能含有旧占位符。只替换本轮生成的标记，避免递归改写源码。
    val prefix = "%%TIKZ" + java.util.UUID.randomUUID().toString().replace("-", "") + "X"
    val (withPlaceholders, pendingRaw) = extractTikzPlaceholders(content, prefix)
    val html = generateMarkdownHtml(withPlaceholders, idPrefix = footnoteIdPrefix)
    if (pendingRaw.isEmpty()) return html
    val replacements = pendingRaw.mapIndexed { index, code ->
        // Markdown 已转换完毕，回退内容必须作为纯文本写入 HTML。
        val svg = compile(code)
        if (svg != null) {
            val cleaned = stripSvgPrologue(svg)
            val namespaced = if (svgIdPrefix.isNotEmpty()) {
                namespaceSvgIds(cleaned, "${svgIdPrefix}${index}_")
            } else {
                cleaned
            }
            "<div class=\"tikz-svg\">$namespaced</div>"
        } else {
            tikzSourceFallbackBlock(code)
        }
    }
    val pWrapped = Regex("""<p(?:\s[^>]*)?>$prefix([0-9]+)%%</p>""", RegexOption.IGNORE_CASE)
    val withoutWrapperP = pWrapped.replace(html) { replacements[it.groupValues[1].toInt()] }
    return Regex("$prefix([0-9]+)%%").replace(withoutWrapperP) { replacements[it.groupValues[1].toInt()] }
}

private val MERMAID_CODE_FENCE_HTML_REGEX = Regex(
    """<pre\b[^>]*>\s*<code\b[^>]*\blanguage-mermaid\b""",
    RegexOption.IGNORE_CASE,
)

private val MHCHEM_MACRO_REGEX = Regex("""\\(?:ce|pu)\{""")

private fun isHttpUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

private fun appendAttachmentHtml(sb: StringBuilder, label: String, url: String, fileName: String? = null) {
    val caption = if (!fileName.isNullOrBlank()) "$label: ${fileName.escapeHtml()}" else label
    if (isHttpUrl(url)) {
        sb.append("<div class=\"attachment\"><a href=\"").append(escapeHtmlAttribute(url))
            .append("\" rel=\"noopener noreferrer\">").append(caption).append("</a></div>\n")
    } else {
        sb.append("<div class=\"attachment\">").append(caption).append("</div>\n")
    }
}

private val PARENT_RESIZE_SCRIPT = """
(() => {
  'use strict';
  const MIN_H = 80, MAX_H = 12000;
  const resizeState = new WeakMap();
  function applyHeight(iframe, rawHeight) {
    const h = Math.max(MIN_H, Math.min(MAX_H, Math.ceil(Number(rawHeight) || 0)));
    if (!Number.isFinite(h) || h < MIN_H) return;
    const prev = parseFloat(iframe.style.height) || 0;
    if (Math.abs(prev - h) < 1) return;
    const now = Date.now();
    let st = resizeState.get(iframe);
    if (!st || now - st.t > 1000) {
      st = { t: now, count: 0 };
    }
    if (st.count >= 25 && h > prev) return;
    st.count += 1;
    resizeState.set(iframe, st);
    iframe.style.height = h + 'px';
  }
  window.addEventListener('message', (e) => {
    const d = e.data;
    if (!d || d.type !== 'rikka-card-height') return;
    for (const iframe of document.querySelectorAll('iframe[data-rikka-card-frame]')) {
      if (iframe.contentWindow === e.source) {
        applyHeight(iframe, d.height);
        break;
      }
    }
  });
  function ping(iframe) {
    try {
      if (iframe.contentWindow) {
        iframe.contentWindow.postMessage({ type: 'rikka-card-measure' }, '*');
      }
    } catch (_) {}
  }
  function pingAll() {
    for (const iframe of document.querySelectorAll('iframe[data-rikka-card-frame]')) {
      ping(iframe);
    }
  }
  document.addEventListener('DOMContentLoaded', () => {
    for (const iframe of document.querySelectorAll('iframe[data-rikka-card-frame]')) {
      iframe.addEventListener('load', () => ping(iframe));
    }
    pingAll();
  });
  window.addEventListener('load', pingAll);
  let resizeTimer = 0;
  window.addEventListener('resize', () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(() => {
      for (const iframe of document.querySelectorAll('iframe[data-rikka-card-frame]')) {
        resizeState.delete(iframe);
      }
      pingAll();
    }, 60);
  });
})();
""".trimIndent()

private val KATEX_RENDER_SCRIPT = """
(() => {
  'use strict';
  if (typeof katex === 'undefined') return;
  for (const el of document.querySelectorAll('span.math')) {
    const tex = el.textContent || '';
    const displayMode = el.getAttribute('inline') !== 'true';
    try {
      katex.render(tex, el, { displayMode, throwOnError: false, strict: false });
      if (displayMode) el.classList.add('math-block');
    } catch (_) {}
  }
})();
""".trimIndent()

private val MERMAID_RENDER_SCRIPT = """
(() => {
  'use strict';
  const lib = globalThis.mermaid;
  if (!lib || typeof lib.initialize !== 'function' || typeof lib.render !== 'function') return;
  lib.initialize({ startOnLoad: false, theme: 'default', securityLevel: 'strict', fontFamily: 'inherit' });
  const blocks = Array.from(document.querySelectorAll('pre > code.language-mermaid'));
  if (!blocks.length) return;
  (async () => {
    let seq = 0;
    for (const codeEl of blocks) {
      const pre = codeEl.parentElement;
      if (!pre) continue;
      const src = (codeEl.textContent || '').trim();
      if (!src) continue;
      const id = 'rikka-mmd-' + (++seq);
      try {
        const res = await lib.render(id, src);
        const svg = typeof res === 'string' ? res : (res && res.svg);
        if (svg && /<svg[\s>]/i.test(svg)) {
          const box = document.createElement('div');
          box.className = 'mermaid';
          box.innerHTML = svg;
          pre.replaceWith(box);
        }
      } catch (_) {
        const leftover = document.getElementById('d' + id);
        if (leftover) leftover.remove();
      }
    }
  })();
})();
""".trimIndent()

private val EXPORT_BASE_CSS = """
$CALLOUT_CSS
*, *::before, *::after { box-sizing: border-box; }
body { font-family: -apple-system, 'Segoe UI', Roboto, sans-serif; max-width: 800px; margin: 0 auto; padding: 16px; background: #f5f6f8; color: #1a1a1a; line-height: 1.6; overflow-wrap: break-word; }
h1 { font-size: 1.5em; margin-bottom: 4px; }
.meta { color: #888; font-size: 0.85em; margin-bottom: 24px; }
.message { border-radius: 10px; padding: 12px 16px; margin: 12px 0; min-width: 0; overflow-wrap: anywhere; }
.message.user { background: #e8f0fe; border-left: 4px solid #4285f4; }
.message.assistant { background: #ffffff; border-left: 4px solid #b0b0b0; box-shadow: 0 1px 2px rgba(0,0,0,0.05); }
.message.system { background: #f3edf7; border-left: 4px solid #7e57c2; }
.role { font-weight: 700; margin-bottom: 6px; font-size: 0.9em; }
.model-label, .message-time { font-weight: 400; color: #888; margin-left: 8px; font-size: 0.85em; }
.message.user .role { color: #1a5dc7; }
.message.assistant .role { color: #555; }
.message.system .role { color: #5e35b1; }
.tool { background: #fafafa; border: 1px solid #e5e5e5; border-radius: 6px; padding: 8px 12px; margin: 8px 0; }
.tool-name { font-weight: 600; font-family: ui-monospace, monospace; font-size: 0.9em; }
.notice { background: #eef4ff; border: 1px solid #d0e0fc; border-radius: 6px; padding: 8px 12px; margin: 8px 0; color: #264178; }
.attachment { background: #f4f4f6; border: 1px solid #e0e0e6; border-radius: 6px; padding: 6px 10px; margin: 6px 0; font-size: 0.9em; }
details { margin: 8px 0; background: #fff8e1; border-radius: 6px; padding: 8px 12px; }
summary { cursor: pointer; font-weight: 600; color: #b26a00; }
img { max-width: 100%; height: auto; border-radius: 6px; }
pre { background: #f0f0f0; padding: 10px; border-radius: 6px; overflow-x: auto; max-width: 100%; }
code { background: #f0f0f0; padding: 2px 4px; border-radius: 4px; font-family: ui-monospace, monospace; font-size: 0.9em; }
pre code { background: transparent; padding: 0; }
blockquote { border-left: 4px solid #d0d7de; color: #57606a; margin: 8px 0; padding: 2px 12px; }
hr { border: none; border-top: 1px solid #d8dee4; margin: 16px 0; }
mark { background: rgba(255, 235, 59, 0.45); padding: 0 2px; border-radius: 2px; }
.user-del { text-decoration: line-through; }
.table-wrap { max-width: 100%; overflow-x: auto; margin: 10px 0; overflow-wrap: normal; }
table { border-collapse: collapse; width: 100%; }
th, td { border: 1px solid #d8dee4; padding: 6px 10px; text-align: left; }
th { background: #f6f8fa; font-weight: 600; }
.card-svg, .tikz-svg, .mermaid { max-width: 100%; overflow-x: auto; margin: 10px 0; }
.card-svg svg[viewBox], .tikz-svg svg[viewBox], .mermaid svg { display: block; max-width: 100%; height: auto; margin: 0 auto; }
.card-svg svg:not([viewBox]), .tikz-svg svg:not([viewBox]) { display: block; margin: 0 auto; }
.card-frame { max-width: 100%; margin: 8px 0; border-radius: 8px; }
.chart-display { margin: 10px 0; }
.math-block, span.math[inline="false"] { display: block; overflow-x: auto; max-width: 100%; margin: 8px 0; }
.katex-display { overflow-x: auto; overflow-y: hidden; max-width: 100%; padding: 2px 0; }
@media print { body { background: #ffffff; max-width: none; } .message { box-shadow: none; break-inside: avoid-page; } }
""".trimIndent()

internal suspend fun buildConversationHtmlDocument(
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
    cardConfig: CardRenderConfig,
    chartLabels: ChartWebLabels,
    reasoningSummaryLabel: String = "Reasoning",
    exportedAt: String = LocalDateTime.now().toLocalString(),
    encodeImage: suspend (UIMessagePart.Image) -> EncodedImage? = { it.encodeBase64().getOrNull() },
    compileTikz: suspend (String) -> String? = { null },
    readCardAsset: (String) -> ByteArray? = { null },
    readHtmlAsset: (String) -> ByteArray? = { null },
): String {
    val assistantName = settings.assistants
        .find { it.id == conversation.assistantId }
        ?.name
        ?.takeIf { it.isNotBlank() }
    val baseDisplayConfig = effectiveExportDisplayConfig(
        conversationOverride = conversation.exportDisplayConfig,
        global = settings.exportDisplayConfig,
    )
    val chartLibrary by lazy { readCardAsset(CHART_LIBRARY) }
    var svgCounter = 0
    val nextSvgIdPrefix = { "rsvg${++svgCounter}_" }

    val bodySb = StringBuilder()
    bodySb.append("<h1>").append(conversation.title.escapeHtml()).append("</h1>\n")
    bodySb.append("<p class=\"meta\">Exported on ").append(exportedAt.escapeHtml()).append("</p>\n")

    messages.forEachIndexed { messageIndex, message ->
        var textPartIndex = 0
        var reasoningPartIndex = 0
        val isUser = message.semanticRole == MessageRole.USER
        val roleClass = if (message.semanticRole == MessageRole.SYSTEM) "system" else if (isUser) "user" else "assistant"
        val roleLabel = if (message.semanticRole == MessageRole.SYSTEM) "System" else if (isUser) "User" else "Assistant"
        bodySb.append("<div class=\"message ").append(roleClass).append("\">\n")

        val resolvedConfig = messageExportDisplayConfig(
            base = baseDisplayConfig,
            messageOverride = conversation.exportDisplayOverrides[message.id.toString()],
        )
        val label = resolveExportModelLabel(
            message = message,
            providers = settings.providers,
            config = resolvedConfig,
            assistantName = assistantName,
        ).label
        val timestamp = resolveExportMessageTimestamp(message, resolvedConfig)
        bodySb.append("<div class=\"role\">").append(roleLabel)
            .append(if (message.role == MessageRole.ASSISTANT && message.groupSpeakerId != null) " · " + (message.groupSpeakerName ?: "群成员").escapeHtml() else "")
        if (label.isNotBlank()) {
            bodySb.append("<span class=\"model-label\">").append(label.escapeHtml()).append("</span>")
        }
        if (timestamp.isNotBlank()) {
            bodySb.append("<span class=\"message-time\">").append(timestamp.escapeHtml()).append("</span>")
        }
        bodySb.append("</div>\n")

        message.readableExportParts().forEach partLoop@{ part ->
            when (part) {
                is UIMessagePart.Text -> {
                    val fnPrefix = if (textPartIndex++ == 0) {
                        "m${messageIndex + 1}-"
                    } else {
                        "m${messageIndex + 1}-t${textPartIndex}-"
                    }
                    bodySb.append(renderExportMarkdown(part.text, cardConfig, nextSvgIdPrefix, compileTikz, readCardAsset, fnPrefix))
                    bodySb.append('\n')
                }

                is UIMessagePart.Notice -> {
                    if (part.text.isNotBlank()) {
                        bodySb.append("<div class=\"notice\">")
                            .append(generateMarkdownHtml(part.text, allowFootnotes = false))
                            .append("</div>\n")
                    }
                }

                is UIMessagePart.Image -> {
                    encodeImage(part)?.let { enc ->
                        bodySb.append("<img src=\"").append(escapeHtmlAttribute(enc.base64)).append("\" alt=\"image\" />\n")
                    }
                }

                is UIMessagePart.Document -> {
                    appendAttachmentHtml(bodySb, "Document", part.url, part.fileName)
                }

                is UIMessagePart.Video -> {
                    appendAttachmentHtml(bodySb, "Video", part.url)
                }

                is UIMessagePart.Audio -> {
                    appendAttachmentHtml(bodySb, "Audio", part.url)
                }

                is UIMessagePart.Reasoning -> {
                    bodySb.append("<details>\n<summary>").append(reasoningSummaryLabel.escapeHtml()).append("</summary>\n")
                    bodySb.append(generateMarkdownHtml(part.reasoning, idPrefix = "m${messageIndex + 1}-r${++reasoningPartIndex}-"))
                    bodySb.append("\n</details>\n")
                }

                is UIMessagePart.ServerTool -> {
                    bodySb.append("<div class=\"tool\">\n")
                    bodySb.append("<div class=\"tool-name\">").append(part.toolName.escapeHtml()).append("</div>\n")
                    if (part.toolCallId.isNotBlank()) {
                        bodySb.append("<div style=\"color:#888;font-size:0.8em;\">Call ID: ").append(part.toolCallId.escapeHtml()).append("</div>\n")
                    }
                    part.input?.let { inputJson ->
                        bodySb.append("<div><strong>Input</strong></div>\n")
                        bodySb.append("<pre>").append(JsonInstantPretty.encodeToString(inputJson).escapeHtml()).append("</pre>\n")
                    }
                    part.output?.let { outputJson ->
                        bodySb.append("<div><strong>Output</strong></div>\n")
                        bodySb.append("<pre>").append(JsonInstantPretty.encodeToString(outputJson).escapeHtml()).append("</pre>\n")
                    }
                    bodySb.append("</div>\n")
                }

                is UIMessagePart.Tool -> {
                    if (part.isSuccessfulChartDisplay()) {
                        val allowed = cardConfig.enabled && message.allowsSpeakerCharts(settings.assistants)
                        bodySb.append(renderChartExport(part.input, chartLabels, allowed) { chartLibrary })
                        return@partLoop
                    }
                    bodySb.append("<div class=\"tool\">\n")
                    bodySb.append("<div class=\"tool-name\">").append(part.toolName.escapeHtml()).append("</div>\n")
                    if (part.toolCallId.isNotBlank()) {
                        bodySb.append("<div style=\"color:#888;font-size:0.8em;\">Call ID: ").append(part.toolCallId.escapeHtml()).append("</div>\n")
                    }
                    bodySb.append("<div><strong>Input</strong></div>\n")
                    bodySb.append("<pre>").append(readableToolInput(part).escapeHtml()).append("</pre>\n")
                    if (part.output.isNotEmpty()) {
                        bodySb.append("<div><strong>Output</strong></div>\n")
                        part.output.forEach { outputPart ->
                            when (outputPart) {
                                is UIMessagePart.Text -> {
                                    bodySb.append("<pre>").append(outputPart.text.escapeHtml()).append("</pre>\n")
                                }

                                is UIMessagePart.Notice -> {
                                    bodySb.append("<div class=\"notice\">").append(generateMarkdownHtml(outputPart.text))
                                        .append("</div>\n")
                                }

                                is UIMessagePart.Reasoning -> {
                                    bodySb.append(generateMarkdownHtml(outputPart.reasoning)).append('\n')
                                }

                                is UIMessagePart.Image -> {
                                    encodeImage(outputPart)?.let { enc ->
                                        bodySb.append("<img src=\"").append(escapeHtmlAttribute(enc.base64)).append("\" alt=\"tool image\" />\n")
                                    }
                                }

                                is UIMessagePart.Document -> {
                                    appendAttachmentHtml(bodySb, "Document", outputPart.url, outputPart.fileName)
                                }

                                is UIMessagePart.Video -> {
                                    appendAttachmentHtml(bodySb, "Video", outputPart.url)
                                }

                                is UIMessagePart.Audio -> {
                                    appendAttachmentHtml(bodySb, "Audio", outputPart.url)
                                }

                                else -> {}
                            }
                        }
                    }
                    bodySb.append("</div>\n")
                }

                else -> {}
            }
        }
        bodySb.append("</div>\n")
    }

    val outerBody = bodySb.toString()
    val hasMath = "<span class=\"math\"" in outerBody
    val hasMhchem = hasMath && MHCHEM_MACRO_REGEX.containsMatchIn(outerBody)
    val hasMermaid = MERMAID_CODE_FENCE_HTML_REGEX.containsMatchIn(outerBody)
    val katexCss = if (hasMath) {
        readCardAsset("katex.min.css")?.toString(Charsets.UTF_8)?.let { inlineCssFontUrls(it, readCardAsset) }
    } else null
    val katexJs = if (hasMath) readCardAsset("katex.min.js")?.toString(Charsets.UTF_8) else null
    val mhchemJs = if (hasMhchem && katexJs != null) readCardAsset("mhchem.min.js")?.toString(Charsets.UTF_8) else null
    val mermaidJs = if (hasMermaid) readHtmlAsset("mermaid.min.js")?.toString(Charsets.UTF_8) else null

    return buildString(outerBody.length + 16_384) {
        append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"UTF-8\">\n")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        append("<title>").append(conversation.title.escapeHtml()).append("</title>\n")
        append("<style>\n").append(EXPORT_BASE_CSS).append("\n</style>\n")
        if (!katexCss.isNullOrEmpty()) {
            append("<style>\n").append(katexCss).append("\n</style>\n")
        }
        append("<script>\n").append(PARENT_RESIZE_SCRIPT).append("\n</script>\n")
        append("</head>\n<body>\n")
        append(outerBody)
        if (!katexJs.isNullOrEmpty()) {
            append("<script>\n").append(katexJs).append("\n</script>\n")
            if (!mhchemJs.isNullOrEmpty()) {
                append("<script>\n").append(mhchemJs).append("\n</script>\n")
            }
            append("<script>\n").append(KATEX_RENDER_SCRIPT).append("\n</script>\n")
        }
        if (!mermaidJs.isNullOrEmpty()) {
            append("<script>\n").append(mermaidJs).append("\n</script>\n")
            append("<script>\n").append(MERMAID_RENDER_SCRIPT).append("\n</script>\n")
        }
        append("</body>\n</html>")
    }
}

internal suspend fun exportToHtml(
    context: Context,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
): ExportedFile = withContext(Dispatchers.IO) {
    val filename = buildConversationExportFileName(conversation.title, "html")
    val cardConfig = resolveCardRenderConfig(
        displaySetting = settings.displaySetting,
        assistant = settings.assistants.find { it.id == conversation.assistantId },
    )
    val html = buildConversationHtmlDocument(
        conversation = conversation,
        messages = messages,
        settings = settings,
        cardConfig = cardConfig,
        chartLabels = ChartWebLabels.from(context),
        reasoningSummaryLabel = context.getString(R.string.export_reasoning_summary),
        encodeImage = { part -> part.encodeBase64().getOrNull() },
        compileTikz = { code -> cachedTikzSvg(context, code) },
        readCardAsset = { path ->
            runCatching { context.assets.open("cards/$path").use { it.readBytes() } }.getOrNull()
        },
        readHtmlAsset = { path ->
            runCatching { context.assets.open("html/$path").use { it.readBytes() } }.getOrNull()
        },
    )

    // 同 Markdown：不吞异常、不自行分享
    writeExportBytes(
        displayName = filename,
        bytes = html.toByteArray(Charsets.UTF_8),
        mimeType = "text/html",
    )
}
