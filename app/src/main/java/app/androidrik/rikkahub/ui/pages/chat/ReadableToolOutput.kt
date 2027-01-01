package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessagePart

/**
 * Stream ordinary tool results in message order, without copying the output list.
 * The heading follows the original list, even if it contains only unsupported parts.
 * Nested tool calls are not rendered recursively. Escaping and image fallback belong to each format.
 */
internal inline fun UIMessagePart.Tool.visitReadableOutput(
    onStart: () -> Unit,
    onText: (String) -> Unit,
    onNotice: (String) -> Unit,
    onReasoning: (String) -> Unit,
    onImage: (UIMessagePart.Image) -> Unit,
    onAttachment: (label: String, url: String, fileName: String?) -> Unit,
) {
    if (output.isEmpty()) return
    onStart()
    for (part in output) {
        when (part) {
            is UIMessagePart.Text -> onText(part.text)
            is UIMessagePart.Notice -> onNotice(part.text)
            is UIMessagePart.Reasoning -> onReasoning(part.reasoning)
            is UIMessagePart.Image -> onImage(part)
            is UIMessagePart.Document -> onAttachment("Document", part.url, part.fileName)
            is UIMessagePart.Video -> onAttachment("Video", part.url, null)
            is UIMessagePart.Audio -> onAttachment("Audio", part.url, null)
            else -> Unit
        }
    }
}
