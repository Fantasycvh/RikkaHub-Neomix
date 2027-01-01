package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.FailureReason
import app.androidrik.rikkahub.data.repository.GenerationFailure
import app.androidrik.rikkahub.service.ChatError

/** Recreate copy from a closed category. A restored card never sees the server's raw error. */
internal fun GenerationFailure.toFailureCard(
    context: Context,
    idle: Boolean,
    retry: (GenerationFailure) -> Unit,
): ChatError {
    val detail = when (reason) {
        FailureReason.EMPTY -> context.getString(R.string.chat_generation_empty_reply)
        FailureReason.NETWORK -> context.getString(R.string.chat_failure_network)
        FailureReason.HTTP -> context.getString(R.string.chat_failure_http, status)
        FailureReason.UNKNOWN -> context.getString(R.string.chat_failure_unknown)
    }
    return ChatError(
        id = attemptId,
        conversationId = conversationId,
        timestamp = timestamp,
        title = context.getString(R.string.error_title_generation),
        error = IllegalStateException(detail),
        autoDismiss = false,
        retryGeneration = if (idle && retryable) ({ retry(this) }) else null,
    )
}
