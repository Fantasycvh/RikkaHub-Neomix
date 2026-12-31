package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.accumulateRound
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.util.HttpException
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

// Only this documented input rejection is terminal. Other 400s keep their own recovery paths.
internal fun Throwable.isDeepSeekInputRejection(): Boolean =
    this is HttpException && statusCode == 400 &&
        (message.orEmpty().contains("Content Exists Risk", ignoreCase = true) ||
            errorCode.equals("content_exists_risk", ignoreCase = true))

/**
 * Restore the boundary of the rejected HTTP request. Earlier tool steps and a continuation's
 * original text belong to the same assistant ID. Never copy parts or annotations from the delta.
 */
internal fun List<UIMessage>.withdrawDeepSeekReply(
    current: UIMessage,
    model: Model,
    providerName: String,
    reason: String,
    usage: TokenUsage?,
): List<UIMessage> {
    val original = last().takeIf { it.role == MessageRole.ASSISTANT }
    val shell = original ?: UIMessage(
        role = MessageRole.ASSISTANT,
        parts = emptyList(),
        modelId = model.id,
        modelNameSnapshot = model.displayName.takeIf { it.isNotBlank() },
        providerNameSnapshot = providerName.takeIf { it.isNotBlank() },
    ).let { fresh ->
        if (current.role == MessageRole.ASSISTANT) fresh.copy(id = current.id, createdAt = current.createdAt)
        else fresh
    }
    val reply = shell.copy(
        finishReason = reason,
        finishIncomplete = false,
        finishedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
        usage = usage?.let { (shell.usage ?: TokenUsage()).accumulateRound(it) } ?: shell.usage,
        lastUsage = usage,
    )
    return if (original == null) this + reply else dropLast(1) + reply
}

/**
 * Keep the text and reasoning already shown, but never replay unfinished tool calls from a
 * refused step. Otherwise request balancing synthesizes results for calls that did not run.
 * Earlier steps can reuse the same call ID, so preserve them by position.
 */
internal fun UIMessage.withoutRefusedToolCalls(previous: UIMessage?): UIMessage {
    val boundary = previous?.takeIf { it.role == MessageRole.ASSISTANT && it.id == id }?.parts?.size ?: 0
    val kept = parts.filterIndexed { index, part ->
        index < boundary || part !is UIMessagePart.Tool || part.isExecuted
    }
    return if (kept.size == parts.size) this else copy(parts = kept)
}
