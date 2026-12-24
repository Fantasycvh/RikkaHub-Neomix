package app.androidrik.rikkahub.data.export

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart

/** Readable exports mirror the chat's origin card. JSON archives retain the original instruction. */
internal fun UIMessage.readableExportParts(): List<UIMessagePart> {
    val followUp = annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>().firstOrNull { it.proactive }
        ?: return parts.filterNot { it is UIMessagePart.Reasoning && it.reasoning.isBlank() }
    return listOf(UIMessagePart.Text("主动跟进：${followUp.followUpTitle.orEmpty()}\n来源：你安排的待跟进记忆"))
}
