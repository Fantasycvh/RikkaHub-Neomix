package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import java.time.LocalDateTime
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.export.readableExportParts
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.semanticRole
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
): String {
    suspend fun renderText(text: String): String = renderTikzHtml(text) { cachedTikzSvg(context, it) }
    if (!cardConfig.enabled) return renderText(content)
    val pieces = HtmlCardSplitter.split(
        text = content,
        autoRenderFencedHtml = cardConfig.autoRenderFencedHtml,
        autoRenderRawHtml = cardConfig.autoRenderRawHtml,
    )
    val sb = StringBuilder(content.length + 256)
    pieces.forEach { piece ->
        when (piece) {
            is MessagePiece.Markdown -> sb.append(renderText(piece.content))
            is MessagePiece.HtmlCard -> {
                sb.append(renderCardPieceHtml(context, piece, cardConfig.allowExternalResources))
                sb.append('\n')
            }
        }
    }
    return sb.toString()
}

internal suspend fun renderTikzHtml(content: String, compile: suspend (String) -> String?): String {
    // 消息正文和代码示例也可能含有旧占位符。只替换本轮生成的标记，避免递归改写源码。
    val prefix = "%%TIKZ" + java.util.UUID.randomUUID().toString().replace("-", "") + "X"
    val (withPlaceholders, pendingRaw) = extractTikzPlaceholders(content, prefix)
    val html = generateMarkdownHtml(withPlaceholders)
    if (pendingRaw.isEmpty()) return html
    val replacements = pendingRaw.map { code ->
        // Markdown 已转换完毕，回退内容必须作为纯文本写入 HTML。
        compile(code) ?: "<pre><code class=\"language-tikz\">${code.escapeHtml()}</code></pre>"
    }
    return Regex("$prefix([0-9]+)%%").replace(html) { replacements[it.groupValues[1].toInt()] }
}

internal suspend fun exportToHtml(
    context: Context,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
): ExportedFile = withContext(Dispatchers.IO) {
    val filename = buildConversationExportFileName(conversation.title, "html")

    val sb = StringBuilder()
    sb.append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"UTF-8\">\n")
    sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
    sb.append("<style>\n")
    sb.append(
        """
        body { font-family: -apple-system, 'Segoe UI', Roboto, sans-serif; max-width: 800px; margin: 0 auto; padding: 20px; background: #f5f6f8; color: #1a1a1a; line-height: 1.6; }
        h1 { font-size: 1.5em; margin-bottom: 4px; }
        .meta { color: #888; font-size: 0.85em; margin-bottom: 24px; }
        .message { border-radius: 10px; padding: 12px 16px; margin: 12px 0; }
        .message.user { background: #e8f0fe; border-left: 4px solid #4285f4; }
        .message.assistant { background: #ffffff; border-left: 4px solid #b0b0b0; box-shadow: 0 1px 2px rgba(0,0,0,0.05); }
        .role { font-weight: 700; margin-bottom: 6px; font-size: 0.9em; }
        .model-label { font-weight: 400; color: #888; margin-left: 8px; font-size: 0.85em; }
        .message-time { font-weight: 400; color: #888; margin-left: 8px; font-size: 0.85em; }
        .message.user .role { color: #1a5dc7; }
        .message.assistant .role { color: #555; }
        .tool { background: #fafafa; border: 1px solid #e5e5e5; border-radius: 6px; padding: 8px 12px; margin: 8px 0; }
        .tool-name { font-weight: 600; font-family: ui-monospace, monospace; font-size: 0.9em; }
        details { margin: 8px 0; background: #fff8e1; border-radius: 6px; padding: 8px 12px; }
        summary { cursor: pointer; font-weight: 600; color: #b26a00; }
        img { max-width: 100%; border-radius: 6px; }
        pre { background: #f0f0f0; padding: 10px; border-radius: 6px; overflow-x: auto; }
        code { background: #f0f0f0; padding: 2px 4px; border-radius: 4px; font-family: ui-monospace, monospace; font-size: 0.9em; }
        pre code { background: transparent; padding: 0; }
        """.trimIndent()
    )
    sb.append("\n</style>\n</head>\n<body>\n")

    sb.append("<h1>").append(conversation.title.escapeHtml()).append("</h1>\n")
    sb.append("<p class=\"meta\">Exported on ").append(LocalDateTime.now().toLocalString().escapeHtml()).append("</p>\n")

    // 会话所属助手名（自定义文案的 {assistant} 占位符）：整篇导出只解析一次
    val assistantName = settings.assistants
        .find { it.id == conversation.assistantId }
        ?.name
        ?.takeIf { it.isNotBlank() }
    // 会话级覆盖优先，否则跟随全局（三个导出器共用同一决策点）；
    // 每个消息再叠一层「消息级覆盖」（三级：消息 > 会话 > 全局）
    val baseDisplayConfig = effectiveExportDisplayConfig(
        conversationOverride = conversation.exportDisplayConfig,
        global = settings.exportDisplayConfig,
    )
    val cardConfig = resolveCardRenderConfig(
        displaySetting = settings.displaySetting,
        assistant = settings.assistants.find { it.id == conversation.assistantId },
    )
    val chartLabels by lazy { ChartWebLabels.from(context) }
    val chartLibrary by lazy {
        runCatching { context.assets.open("cards/$CHART_LIBRARY").use { it.readBytes() } }.getOrNull()
    }
    messages.forEach { message ->
        val isUser = message.semanticRole == MessageRole.USER
        val roleClass = if (message.semanticRole == MessageRole.SYSTEM) "system" else if (isUser) "user" else "assistant"
        val roleLabel = if (message.semanticRole == MessageRole.SYSTEM) "System" else if (isUser) "User" else "Assistant"
        sb.append("<div class=\"message ").append(roleClass).append("\">\n")
        // 提供商 / 模型标签：与 PNG / Markdown 同一套三级优先级；用户可自定义文案，必须转义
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
        // 消息时间戳（#2368）：全角色生效，同一份三级决议的 config
        val timestamp = resolveExportMessageTimestamp(message, resolvedConfig)
        sb.append("<div class=\"role\">").append(roleLabel).append(if (message.role == MessageRole.ASSISTANT && message.groupSpeakerId != null) " · " + (message.groupSpeakerName ?: "群成员").escapeHtml() else "")
        if (label.isNotBlank()) {
            sb.append("<span class=\"model-label\">").append(label.escapeHtml()).append("</span>")
        }
        if (timestamp.isNotBlank()) {
            sb.append("<span class=\"message-time\">").append(timestamp.escapeHtml()).append("</span>")
        }
        sb.append("</div>\n")
        message.readableExportParts().forEach partLoop@{ part ->
            when (part) {
                is UIMessagePart.Text -> {
                    sb.append(renderExportMarkdown(context, part.text, cardConfig))
                    sb.append('\n')
                }

                is UIMessagePart.Image -> {
                    part.encodeBase64().getOrNull()?.let { enc ->
                        sb.append("<img src=\"").append(enc.base64).append("\" alt=\"image\" />\n")
                    }
                }

                is UIMessagePart.Reasoning -> {
                    sb.append("<details>\n<summary>").append(context.getString(R.string.export_reasoning_summary).escapeHtml()).append("</summary>\n")
                    sb.append(generateMarkdownHtml(part.reasoning))
                    sb.append("\n</details>\n")
                }

                is UIMessagePart.Tool -> {
                    if (part.isSuccessfulChartDisplay()) {
                        val allowed = cardConfig.enabled && message.allowsSpeakerCharts(settings.assistants)
                        sb.append(renderChartExport(part.input, chartLabels, allowed) { chartLibrary })
                        return@partLoop
                    }
                    sb.append("<div class=\"tool\">\n")
                    sb.append("<div class=\"tool-name\">").append(part.toolName.escapeHtml()).append("</div>\n")
                    if (part.toolCallId.isNotBlank()) {
                        sb.append("<div style=\"color:#888;font-size:0.8em;\">Call ID: ").append(part.toolCallId.escapeHtml()).append("</div>\n")
                    }
                    sb.append("<div><strong>Input</strong></div>\n")
                    sb.append("<pre>").append(JsonInstantPretty.encodeToString(part.inputAsJson()).escapeHtml()).append("</pre>\n")
                    if (part.output.isNotEmpty()) {
                        sb.append("<div><strong>Output</strong></div>\n")
                        part.output.forEach { outputPart ->
                            when (outputPart) {
                                is UIMessagePart.Text -> {
                                    sb.append("<pre>").append(outputPart.text.escapeHtml()).append("</pre>\n")
                                }

                                is UIMessagePart.Reasoning -> {
                                    sb.append(generateMarkdownHtml(outputPart.reasoning)).append('\n')
                                }

                                is UIMessagePart.Image -> {
                                    outputPart.encodeBase64().getOrNull()?.let { enc ->
                                        sb.append("<img src=\"").append(enc.base64).append("\" alt=\"tool image\" />\n")
                                    }
                                }

                                is UIMessagePart.Document -> {
                                    sb.append("<a href=\"").append(outputPart.url.escapeHtml()).append("\">Document: ").append(outputPart.fileName.escapeHtml()).append("</a>\n")
                                }

                                is UIMessagePart.Video -> {
                                    sb.append("<a href=\"").append(outputPart.url.escapeHtml()).append("\">Video</a>\n")
                                }

                                is UIMessagePart.Audio -> {
                                    sb.append("<a href=\"").append(outputPart.url.escapeHtml()).append("\">Audio</a>\n")
                                }

                                else -> {}
                            }
                        }
                    }
                    sb.append("</div>\n")
                }

                else -> {}
            }
        }
        sb.append("</div>\n")
    }
    sb.append("</body>\n</html>")

    // 同 Markdown：不吞异常、不自行分享
    writeExportBytes(
        displayName = filename,
        bytes = sb.toString().toByteArray(Charsets.UTF_8),
        mimeType = "text/html",
    )
}
