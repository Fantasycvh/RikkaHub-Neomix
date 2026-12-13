package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.followingCount

internal sealed interface RetryTarget {
    data object Generating : RetryTarget
    data object Missing : RetryTarget
    data class Ready(val message: UIMessage) : RetryTarget
}

internal fun Conversation.retryTarget(isGenerating: Boolean): RetryTarget {
    val target = currentMessages.lastOrNull()
    return when {
        isGenerating -> RetryTarget.Generating
        target == null -> RetryTarget.Missing
        else -> RetryTarget.Ready(target)
    }
}

internal fun Conversation.requiresRegenerateScope(message: UIMessage): Boolean =
    followingCount(message.id) > 0

internal fun UIMessage?.canContinueReply(isGenerating: Boolean): Boolean =
    !isGenerating && this?.role == MessageRole.ASSISTANT && parts.none { it is UIMessagePart.ServerTool }

internal enum class StopTarget { GENERATION, COMPRESSION, NONE }

internal fun stopTarget(isGenerating: Boolean, isCompressing: Boolean): StopTarget = when {
    isGenerating -> StopTarget.GENERATION
    isCompressing -> StopTarget.COMPRESSION
    else -> StopTarget.NONE
}
