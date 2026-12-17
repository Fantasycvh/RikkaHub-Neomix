package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.appendInterruptionNotice
import app.androidrik.ai.ui.finishPendingTools
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.workspace.WorkspaceTaskSnapshot
import kotlin.uuid.Uuid

/**
 * 把「回填快照」里**已完成**的工具结果并回当前会话——**只补 `output`，绝不覆盖正文**。
 *
 * 这是取消安全落点的消费端（`stopGeneration` 用）：工具结果回填后本来要靠 `emit` →
 * `flow`/`flowOn` 的 channel → collect 端才进内存态，而生成协程被取消时这条链必断
 * ⇒「工具已算完、随即被取消」的那一份结果会消失。停止路径用本函数把它补回来。
 *
 * 为什么是「只补」而不是整份替换（`updateCurrentMessages`）：快照可能与内存态**各有胜负**——
 * 快照有最新回填的工具结果，内存里可能有快照之后才收到的流式正文。整份替换会拿旧正文盖掉
 * 新正文（另一种丢内容）；按消息 ID 和工具序号只补「当前还没执行、快照里已完成」的那些，
 * 两个方向都不会丢：
 * - 当前已执行的工具：一律保留当前值（当前更新）；
 * - 当前未执行、快照已执行：补上快照的结果（这正是要救的那份）；
 * - 正文/推理等其它 part：一个字都不动。
 *
 * 无可补时返回**同一个实例**（`===` 可判「没变化」，调用方据此跳过写回）。**纯函数**，便于单测。
 */
internal fun Conversation.withRestoredToolOutputs(committed: List<UIMessage>): Conversation {
    val snapshots = committed.associateBy { it.id }
    if (snapshots.isEmpty()) return this

    var changed = false
    val restoredNodes = messageNodes.map { node ->
        var nodeChanged = false
        val messages = node.messages.map messageLoop@{ message ->
            if (message.parts.none { it is UIMessagePart.Tool && !it.isExecuted }) return@messageLoop message
            // 正文/思考的视觉转换可能改变绝对下标。计入所有工具（包括未执行的），不跨消息补位。
            val tools = snapshots[message.id]?.getTools() ?: return@messageLoop message
            var ordinal = 0
            var messageChanged = false
            val parts = message.parts.map partLoop@{ part ->
                if (part !is UIMessagePart.Tool) return@partLoop part
                val result = tools.getOrNull(ordinal++)
                if (part.isExecuted || result == null || !result.isExecuted ||
                    result.toolCallId != part.toolCallId || result.toolName != part.toolName || result.input != part.input
                ) return@partLoop part
                messageChanged = true
                result
            }
            if (messageChanged) {
                nodeChanged = true
                message.copy(parts = parts)
            } else {
                message
            }
        }
        if (nodeChanged) {
            changed = true
            node.copy(messages = messages)
        } else {
            node
        }
    }
    return if (changed) copy(messageNodes = restoredNodes) else this
}

/**
 * 把一个**尚未执行**的工具收尾成「被用户打断」。
 *
 * ## 为什么同时写 `output` 与 `approvalState = Denied`
 *
 * 两者各管一件事，缺一不可：
 * - `output` 非空 ⇒ `isExecuted = true`、`isPending = false` ⇒ **审批闸门放开**
 *   （`canResumeToolExecution()` 对 `Pending` 为假），后续消息才发得出去；
 * - `approvalState = Denied(reason)` ⇒ 审批卡片显示成「已拒绝 + 理由」。
 *
 * **与历史行为的差异（2026-10-13 用户拍板）**：原先这里不写 `Denied`，注释理由是
 * 「cancel 后 output 非空 ⇒ 不会误标成拒绝待处理」——那确实避免了误标，代价是**卡片静默消失**、
 * 用户看不出这个工具是被拒绝还是从未被请求。现在明确写 `Denied` 并带上**区分来源**的理由
 * （用户取消 / 插队发送），因为在「插队」这个新路径上，「我这个工具到底怎么了」是需要回答的问题。
 */
private fun cancelToolByUser(
    tool: UIMessagePart.Tool,
    reason: InterruptReason,
): UIMessagePart.Tool {
    return tool.copy(
        output = listOf(
            UIMessagePart.Text(
                """{"status":"${reason.toolStatus}","error":"${reason.toolOutputError}"}"""
            )
        ),
        approvalState = ToolApprovalState.Denied(reason = reason.approvalReason),
    )
}

/** 待批收尾只处理末节点的选中候选。返回原对象表示无需保存。 */
internal fun Conversation.withFinishedInterruptedTools(
    reason: InterruptReason,
    retainedRuns: List<String> = emptyList(),
    retainedShellTasks: List<WorkspaceTaskSnapshot> = emptyList(),
): Conversation {
    val lastNode = messageNodes.lastOrNull() ?: return this
    val lastMessage = lastNode.currentMessage
    val updatedMessage = lastMessage.finishPendingTools { tool ->
        retainedSubagentToolResult(tool, retainedRuns) ?: retainedWorkspaceToolResult(tool, retainedShellTasks)
            ?: groupChat?.let { interruptedGroupMcpTool(tool, reason) }
            ?: groupChat?.let { interruptedGroupFileTool(tool, reason) }
            ?: cancelToolByUser(tool, reason)
    }
    if (updatedMessage == lastMessage) return this

    return copy(
        messageNodes = messageNodes.dropLast(1) + lastNode.copy(
            messages = lastNode.messages.map { message ->
                if (message.id == lastMessage.id) updatedMessage else message
            }
        )
    )
}

/**
 * 给「被打断的那条消息」追加可见提示（见 [appendInterruptionNotice]）。
 *
 * **替换选中分支而不再追加一条消息**：`MessageNode.messages` 是**同节点的多个候选分支**
 * （重新生成产生），push 一条新消息会凭空多出一个分支；正确做法是把 `selectIndex` 指向的
 * 那条原地替换成「原文 + 提示」。
 */
internal fun Conversation.messageNodesWithInterruptionNotice(
    replyId: Uuid?,
    preserveTasks: Boolean,
    interruptionNotice: () -> String,
): List<MessageNode> {
    val nodes = messageNodes
    val targetMessageId = if (groupChat == null) null else groupInterruptionTarget(replyId) ?: return nodes
    val lastIndex = if (targetMessageId == null) nodes.lastIndex
        else nodes.indexOfFirst { it.currentMessage.id == targetMessageId }
    if (lastIndex < 0) return nodes
    val node = nodes[lastIndex]
    val selected = node.messages.getOrNull(node.selectIndex) ?: return nodes
    val (updated, appended) = listOf(selected)
        .appendInterruptionNotice(if (preserveTasks) "本轮已让路，已启动的子代理和后台任务继续运行，结果稍后送达。"
            else interruptionNotice())
    if (!appended) return nodes
    val newMessages = node.messages.toMutableList().also { it[node.selectIndex] = updated.first() }
    return nodes.toMutableList().also { it[lastIndex] = node.copy(messages = newMessages) }
}
