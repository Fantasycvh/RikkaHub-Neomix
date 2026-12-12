package app.androidrik.rikkahub.data.task

import app.androidrik.rikkahub.data.ai.isMemoryTool
import app.androidrik.rikkahub.data.ai.applyApprovalDecisions
import app.androidrik.rikkahub.data.ai.pendingApprovalCalls
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart

/** The same scheduled generation job owns the wait and continuation, so cancellation reaches both. */
internal suspend fun bridgeScheduledMemoryApprovals(
    pending: () -> List<UIMessagePart.Tool>,
    decide: suspend (List<UIMessagePart.Tool>) -> Map<String, ToolApprovalState>,
    apply: suspend (Map<String, ToolApprovalState>) -> Unit,
    resume: suspend () -> Unit,
    onLimit: suspend () -> Unit,
    maxRounds: Int = 3,
) {
    repeat(maxRounds) {
        val tools = pending()
        if (tools.isEmpty()) return
        apply(decide(tools))
        resume()
    }
    val remaining = pending()
    if (remaining.isNotEmpty()) {
        apply(remaining.associate { it.toolCallId to ToolApprovalState.Denied("Scheduled memory approval limit reached; wait for user review.") })
        onLimit()
    }
}

/** 仅队列和通知使用局部副本，消息、数据库和模型回放保留原始调用 ID。 */
internal fun pendingScheduledMemoryTools(messages: List<UIMessage>, owner: String): List<UIMessagePart.Tool> =
    pendingApprovalCalls(messages).filter { isMemoryTool(it.tool.toolName) }
        .map { it.forQueue(owner) }

internal fun applyScheduledMemoryDecisions(
    messages: List<UIMessage>,
    owner: String,
    decisions: Map<String, ToolApprovalState>,
): List<UIMessage> = applyApprovalDecisions(messages, decisions) { call ->
    if (isMemoryTool(call.tool.toolName)) call.queueKey(owner) else null
}
