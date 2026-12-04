package app.androidrik.rikkahub.service

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.uuid.Uuid
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupTurnParameters

/** In-memory continuation across tool approvals; a process restart never invents remaining recipients. */
internal class GroupReplyRound(val parameters: List<GroupTurnParameters>) {
    var index: Int = 0
    var stopAfterCurrent: Boolean = false
    val current: GroupTurnParameters? get() = parameters.getOrNull(index)
}

/** An approved remote call may already have side effects even when its reply is cancelled. */
internal fun interruptedGroupMcpTool(tool: UIMessagePart.Tool, reason: InterruptReason): UIMessagePart.Tool? {
    if (!tool.toolName.startsWith("gmcp_") || tool.approvalState != ToolApprovalState.Approved || tool.isExecuted) return null
    return tool.copy(output = listOf(UIMessagePart.Text(buildJsonObject {
        put("status", reason.toolStatus)
        put("error", reason.toolOutputError + " The remote MCP operation may have executed. Verify its state; do not assume rollback or retry automatically.")
    }.toString())), approvalState = ToolApprovalState.Denied(
        "${reason.approvalReason.substringBefore('，')}；MCP 调用可能已开始，停止不能撤销服务端操作，请确认结果"))
}

internal fun interruptedGroupFileTool(tool: UIMessagePart.Tool, reason: InterruptReason): UIMessagePart.Tool? {
    if (tool.toolName !in setOf("group_workspace", "group_shell", "group_linux") || tool.approvalState != ToolApprovalState.Approved || tool.isExecuted) return null
    return tool.copy(output = listOf(UIMessagePart.Text(buildJsonObject {
        put("status", reason.toolStatus)
        put("error", reason.toolOutputError + " The file operation may have committed. Read the current file version; do not replay automatically.")
    }.toString())), approvalState = ToolApprovalState.Denied(
        "${reason.approvalReason.substringBefore('，')}；文件操作可能已提交，请刷新工作区确认结果"))
}

/** A member awaiting its first token must not mark the preceding member's finished reply. */
internal fun Conversation.groupInterruptionTarget(replyId: Uuid?): Uuid? = replyId?.takeIf { id ->
    currentMessages.any { it.id == id && it.role == MessageRole.ASSISTANT && it.groupSpeakerId != null }
}

/** One bounded round. Cancellation, failure or an unfinished reply leaves later members unstarted. */
internal suspend fun runGroupReplyPlan(plan: List<Uuid>, reply: suspend (Uuid) -> Boolean) {
    for (speaker in plan.toList()) {
        currentCoroutineContext().ensureActive()
        if (!reply(speaker)) break
    }
}
