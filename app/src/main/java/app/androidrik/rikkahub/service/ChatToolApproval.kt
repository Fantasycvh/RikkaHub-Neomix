package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.PendingToolCall
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

/** 等待前任结束后，从最新的激活路径重新取得工具实例。协议 ID 不能单独标识一次调用。 */
internal data class ApprovalTarget(
    val messageId: Uuid,
    val tool: UIMessagePart.Tool,
    val groupSpeakerId: Uuid?,
)

internal fun Conversation.resolveApprovalTarget(captured: PendingToolCall): ApprovalTarget? {
    val message = currentMessages.firstOrNull { it.id == captured.messageId } ?: return null
    val tool = message.getTools().getOrNull(captured.ordinal) ?: return null
    if (tool != captured.tool) return null
    return ApprovalTarget(message.id, tool, message.groupSpeakerId)
}

/** 只复制包含目标的分支。跳过时直接写入合成结果，续跑时无需执行该工具。 */
internal fun Conversation.withToolDecision(
    target: ApprovalTarget,
    approved: Boolean,
    reason: String,
    answer: String?,
    skip: Boolean,
): Conversation {
    val state = when {
        answer != null -> ToolApprovalState.Answered(answer)
        approved -> ToolApprovalState.Approved
        else -> ToolApprovalState.Denied(reason)
    }
    val updatedNodes = messageNodes.map { node ->
        val index = node.messages.indexOfFirst { it.id == target.messageId }
        if (index < 0) return@map node
        val message = node.messages[index]
        val parts = message.parts.map { part ->
            when {
                part !== target.tool -> part
                skip -> target.tool.skippedQuestion()
                else -> target.tool.copy(approvalState = state)
            }
        }
        node.copy(messages = node.messages.mapIndexed { i, msg ->
            if (i == index) msg.copy(parts = parts) else msg
        })
    }
    val updated = copy(messageNodes = updatedNodes)
    return if (target.tool.toolName == PHONE_USE_TOOL_NAME) {
        updated.withPhoneUseBatchDecision(approved && !skip, reason)
    } else updated
}

private fun UIMessagePart.Tool.skippedQuestion(): UIMessagePart.Tool {
    val skipped = InterruptReason.SkippedQuestion
    return copy(
        output = listOf(
            UIMessagePart.Text("""{"status":"${skipped.toolStatus}","error":"${skipped.toolOutputError}"}""")
        ),
        approvalState = ToolApprovalState.Denied(reason = skipped.approvalReason),
    )
}

/** 同批所有待批的 phone_use 共用回合授权，避免其余动作等待一张不会再出现的卡。 */
private fun Conversation.withPhoneUseBatchDecision(approved: Boolean, reason: String): Conversation {
    val state = if (approved) ToolApprovalState.Approved else ToolApprovalState.Denied(reason)
    var changed = false
    val nodes = messageNodes.map { node ->
        var nodeChanged = false
        val messages = node.messages.map { msg ->
            var msgChanged = false
            val parts = msg.parts.map { part ->
                if (part is UIMessagePart.Tool && part.isPending && part.toolName == PHONE_USE_TOOL_NAME) {
                    msgChanged = true
                    part.copy(approvalState = state)
                } else part
            }
            if (msgChanged) {
                nodeChanged = true
                msg.copy(parts = parts)
            } else msg
        }
        if (nodeChanged) {
            changed = true
            node.copy(messages = messages)
        } else node
    }
    return if (changed) copy(messageNodes = nodes) else this
}

internal data class ApprovedToolBatch(
    val conversation: Conversation,
    val groupSpeakerId: Uuid?,
)

/** 批量批准覆盖整棵树，恢复发言者取自修改前激活路径上最后一条带待批工具的消息。 */
internal fun Conversation.approveAllPendingTools(onPhoneUseApproved: () -> Unit): ApprovedToolBatch? {
    var approvedCount = 0
    val updatedNodes = messageNodes.map { node ->
        var nodeChanged = false
        val updatedMessages = node.messages.map { msg ->
            val updatedParts = msg.parts.map { part ->
                if (part is UIMessagePart.Tool && part.isPending) {
                    nodeChanged = true
                    approvedCount++
                    if (part.toolName == PHONE_USE_TOOL_NAME) onPhoneUseApproved()
                    part.copy(approvalState = ToolApprovalState.Approved)
                } else part
            }
            if (nodeChanged) msg.copy(parts = updatedParts) else msg
        }
        if (nodeChanged) node.copy(messages = updatedMessages) else node
    }
    if (approvedCount == 0) return null
    val speaker = currentMessages.lastOrNull { message -> message.getTools().any { it.isPending } }?.groupSpeakerId
    return ApprovedToolBatch(copy(messageNodes = updatedNodes), speaker)
}
