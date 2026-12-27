package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import java.time.LocalDateTime
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.semanticRole
import app.androidrik.ai.util.EncodedImage
import app.androidrik.ai.util.encodeBase64
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.buildConversationExportFileName
import app.androidrik.rikkahub.data.export.effectiveExportDisplayConfig
import app.androidrik.rikkahub.data.export.messageExportDisplayConfig
import app.androidrik.rikkahub.data.export.readableExportParts
import app.androidrik.rikkahub.data.export.resolveExportMessageTimestamp
import app.androidrik.rikkahub.data.export.resolveExportModelLabel
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.message.isSuccessfulChartDisplay
import app.androidrik.rikkahub.utils.JsonInstantPretty
import app.androidrik.rikkahub.utils.toLocalString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun exportToMarkdown(
    context: Context,
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
): ExportedFile = withContext(Dispatchers.IO) {
    val filename = buildConversationExportFileName(conversation.title, "md")
    val content = buildConversationMarkdown(
        conversation = conversation,
        messages = messages,
        settings = settings,
    )

    // **不再吞异常**（原实现 catch + printStackTrace 导致卡片误报「已导出」，设计稿 §1.2 ①）；
    // 也**不再自己分享**——统一由调用方按用途分流（分享面板 / 另存对话框）
    writeExportBytes(
        displayName = filename,
        bytes = content.toByteArray(Charsets.UTF_8),
        mimeType = "text/markdown",
    )
}

internal suspend fun buildConversationMarkdown(
    conversation: Conversation,
    messages: List<UIMessage>,
    settings: Settings,
    exportedAt: String = LocalDateTime.now().toLocalString(),
    encodeImage: suspend (UIMessagePart.Image) -> EncodedImage? = { it.encodeBase64().getOrNull() },
): String {
    // 会话级覆盖优先，否则跟随全局（三个导出器共用同一决策点）；
    // 每个消息再叠一层「消息级覆盖」（三级：消息 > 会话 > 全局）
    val baseDisplayConfig = effectiveExportDisplayConfig(
        conversationOverride = conversation.exportDisplayConfig,
        global = settings.exportDisplayConfig,
    )

    val sb = StringBuilder()
    sb.append("# ").append(conversation.title).append("\n\n")
    sb.append("*Exported on ").append(exportedAt).append("*\n\n")

    // 会话所属助手名（自定义文案的 {assistant} 占位符）：整篇导出只解析一次
    val assistantName = settings.assistants
        .find { it.id == conversation.assistantId }
        ?.name
        ?.takeIf { it.isNotBlank() }

    for (message in messages) {
        val role = when (message.semanticRole) {
            MessageRole.USER -> "**User**"
            MessageRole.SYSTEM -> "**System**"
            else -> "**Assistant**"
        }
        // 提供商 / 模型标签：与 PNG / HTML 同一套三级优先级（消息 > 会话 > 全局）。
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
        val roleLine = StringBuilder(role)
        if (message.role == MessageRole.ASSISTANT && message.groupSpeakerId != null) {
            roleLine.append(" · ").append(message.groupSpeakerName ?: "群成员")
        }
        if (label.isNotBlank()) {
            roleLine.append(" (").append(label).append(")")
        }
        if (timestamp.isNotBlank()) {
            roleLine.append(" · *").append(timestamp).append("*")
        }
        sb.append(roleLine.append(":\n\n").toString())

        for (part in message.readableExportParts()) {
            when (part) {
                is UIMessagePart.Text -> {
                    sb.append(part.text)
                    sb.appendLine()
                }

                is UIMessagePart.Image -> {
                    appendMarkdownImage(sb, part, alt = "Image", unavailableLabel = "Image unavailable", encodeImage)
                }

                is UIMessagePart.Reasoning -> {
                    if (sb.appendReasoningQuote(part.reasoning)) {
                        sb.appendLine()
                    }
                }

                is UIMessagePart.Document -> {
                    appendMarkdownAttachment(sb, label = "Document", url = part.url, fileName = part.fileName)
                }

                is UIMessagePart.Video -> {
                    appendMarkdownAttachment(sb, label = "Video", url = part.url)
                }

                is UIMessagePart.Audio -> {
                    appendMarkdownAttachment(sb, label = "Audio", url = part.url)
                }

                is UIMessagePart.Notice -> {
                    val noticeLines = part.text
                        .replace("\r\n", "\n")
                        .replace('\r', '\n')
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (noticeLines.isNotEmpty()) {
                        noticeLines.forEach { sb.append("> *").append(it).appendLine('*') }
                        sb.appendLine()
                    }
                }

                is UIMessagePart.ServerTool -> {
                    sb.append("**Tool**: `").append(part.toolName).appendLine('`')
                    if (part.toolCallId.isNotBlank()) {
                        sb.append("- Call ID: `").append(part.toolCallId).appendLine('`')
                    }
                    part.input?.let { inputJson ->
                        sb.appendLine("Input:")
                        sb.appendLine(markdownCodeFence(JsonInstantPretty.encodeToString(inputJson), "json"))
                    }
                    part.output?.let { outputJson ->
                        sb.appendLine("Output:")
                        sb.appendLine(markdownCodeFence(JsonInstantPretty.encodeToString(outputJson), "json"))
                    }
                    sb.appendLine()
                }

                is UIMessagePart.Tool -> {
                    sb.append("**Tool**: `").append(part.toolName).appendLine('`')
                    if (part.toolCallId.isNotBlank()) {
                        sb.append("- Call ID: `").append(part.toolCallId).appendLine('`')
                    }

                    sb.appendLine("Input:")
                    // Preserve even malformed historical chart data. inputAsJson() substitutes {} on failure.
                    sb.appendLine(markdownToolInput(part))

                    if (part.output.isNotEmpty()) {
                        sb.appendLine("Output:")
                        for (outputPart in part.output) {
                            when (outputPart) {
                                is UIMessagePart.Text -> {
                                    sb.appendLine(markdownCodeFence(outputPart.text, "text"))
                                }

                                is UIMessagePart.Reasoning -> {
                                    sb.appendReasoningQuote(outputPart.reasoning)
                                }

                                is UIMessagePart.Image -> {
                                    appendMarkdownImage(
                                        sb,
                                        outputPart,
                                        alt = "Tool Image",
                                        unavailableLabel = "Tool Image unavailable",
                                        encodeImage,
                                    )
                                }

                                is UIMessagePart.Document -> {
                                    appendMarkdownAttachment(sb, label = "Document", url = outputPart.url, fileName = outputPart.fileName)
                                }

                                is UIMessagePart.Video -> {
                                    appendMarkdownAttachment(sb, label = "Video", url = outputPart.url)
                                }

                                is UIMessagePart.Audio -> {
                                    appendMarkdownAttachment(sb, label = "Audio", url = outputPart.url)
                                }

                                else -> {}
                            }
                        }
                    }
                    sb.appendLine()
                }

                else -> {}
            }
        }
        sb.appendLine()
        sb.appendLine("---")
    }

    return sb.toString()
}

private fun StringBuilder.appendReasoningQuote(reasoning: String): Boolean {
    val lines = reasoning
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .filter { it.isNotBlank() }
    if (lines.isEmpty()) return false
    lines.forEach { line ->
        append("> ").appendLine(line)
    }
    return true
}

private suspend fun appendMarkdownImage(
    sb: StringBuilder,
    image: UIMessagePart.Image,
    alt: String,
    unavailableLabel: String,
    encodeImage: suspend (UIMessagePart.Image) -> EncodedImage?,
) {
    val base64 = encodeImage(image)?.base64?.takeIf { it.isNotBlank() }
    when {
        base64 != null -> sb.append("![").append(alt).append("](").append(base64).appendLine(')')
        image.url.startsWith("http://", ignoreCase = true) ||
            image.url.startsWith("https://", ignoreCase = true) ->
            sb.append("![").append(alt).append("](").append(image.url).appendLine(')')
        else -> sb.append("*[").append(unavailableLabel).appendLine("]*")
    }
}

private fun appendMarkdownAttachment(
    sb: StringBuilder,
    label: String,
    url: String,
    fileName: String? = null,
) {
    val caption = if (!fileName.isNullOrBlank()) "$label: $fileName" else label
    if (url.isNotBlank()) {
        sb.append('[').append(caption).append("](").append(url).appendLine(')')
    } else {
        sb.append("*[").append(caption).appendLine("]*")
    }
}

internal fun markdownCodeFence(content: String, language: String = ""): String {
    val longest = Regex("`{3,}").findAll(content).maxOfOrNull { it.value.length } ?: 2
    val fence = "`".repeat(longest + 1)
    val suffix = if (content.endsWith('\n')) "" else "\n"
    return "$fence$language\n$content$suffix$fence"
}

internal fun markdownToolInput(tool: UIMessagePart.Tool): String {
    val input = if (tool.isSuccessfulChartDisplay()) {
        runCatching { JsonInstantPretty.encodeToString(JsonInstantPretty.parseToJsonElement(tool.input)) }
            .getOrDefault(tool.input)
    } else {
        JsonInstantPretty.encodeToString(tool.inputAsJson())
    }
    return markdownCodeFence(input, "json")
}
