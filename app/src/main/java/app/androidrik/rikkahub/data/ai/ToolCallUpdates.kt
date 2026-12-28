package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.indexOfToolCallUpdateTarget

/**
 * 空工具输出的占位文本（见 [finalizeToolOutput]）。
 *
 * 为什么必需：`UIMessagePart.Tool.isExecuted` 的定义是 `output.isNotEmpty()`
 * （`ai/.../ui/UIMessagePart.kt`）。工具返回 `emptyList()` 时结果回填后仍算「未执行」，
 * 下一轮 `getTools().filter { !it.isExecuted }` 又把它选出来再执行一次 ⇒ **之后每一步都被重复执行**。
 * 补一个占位 part 让它变成「已执行」，比改 `isExecuted` 的定义安全得多——后者会波及
 * 审批闸门（`isPending` / `canResumeExecution`）、渲染和导出。
 */
internal const val EMPTY_TOOL_OUTPUT = "(no output)"

/**
 * 工具结果的最终形态：空输出补 [EMPTY_TOOL_OUTPUT] 占位，使其 `isExecuted` 为真。
 *
 * 只在**执行完成后**用（截断之后），因此不影响 `maybeTruncateToolOutput` 的既有行为。
 */
internal fun finalizeToolOutput(output: List<UIMessagePart>): List<UIMessagePart> =
    output.ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }

/**
 * 审批阶段：只把「**新出现**且需要审批」的调用置为 `Pending`。
 *
 * 语义（与上游 `c8a9e4e2`/`e10e1043` 同源）：
 * - `Auto` + 需要审批 ⇒ `Pending`（[autoDeny] 时改为策略拒绝，无头 run 用）；
 * - 已经是 `Pending` 的**保持不变**（继续等用户）；
 * - 其余（`Approved` / `Denied` / `Answered` / 不需要审批的 `Auto`）一律不碰。
 *
 * **不能因为「本批有待审批的调用」就整批不执行**——同批那些不需要审批的自动调用
 * 必须照常在本轮执行（见 [toolsToExecute]）。
 *
 * @param requiresApproval 工具定义侧的审批判定；由调用方传入以便保留审批诊断日志
 */
internal fun markPendingApprovals(
    tools: List<UIMessagePart.Tool>,
    requiresApproval: (UIMessagePart.Tool) -> Boolean,
    autoDeny: Boolean = false,
): List<UIMessagePart.Tool> = tools.map { tool ->
    // 对每个工具都求值（即使已执行/已待批）：调用方在这里挂审批诊断日志，
    // 短路会让「该问却没问」那类现场失去唯一的证据行。
    val needsApproval = requiresApproval(tool)
    when {
        tool.isExecuted -> tool
        tool.approvalState is ToolApprovalState.Pending -> tool
        tool.approvalState is ToolApprovalState.Auto && needsApproval ->
            if (autoDeny) {
                // 无头 run：无人可批，等在 Pending 上 = 永远卡死。直接置为**策略拒绝**——
                // 文本经既有 Denied 通路回给模型（"Do not retry" 的措辞是拒绝文本契约）。
                tool.copy(approvalState = ToolApprovalState.Denied(reason = HEADLESS_DENIAL_REASON))
            } else {
                tool.copy(approvalState = ToolApprovalState.Pending)
            }

        else -> tool
    }
}

/**
 * 执行阶段要处理的调用：**所有尚未执行**的（含 `Auto` / `Approved` / `Denied` / `Answered`）。
 *
 * 不能用 `canResumeExecution` 筛：它把 `Auto` 判成 false（见 `ai/.../ui/UIMessagePart.kt`），
 * 于是「同批里有需要审批的调用」时，不需要审批的自动调用会被整批排除——这正是要修的 bug
 * （被跳过的 `Auto` 还会在下一轮被 `ChatService.checkInvalidMessages` 连同那条助手回复一起删掉）。
 * `Pending` 也会被选出来，但执行处的 `when` 分支会跳过它们（等用户批准）。
 */
internal fun toolsToExecute(tools: List<UIMessagePart.Tool>): List<UIMessagePart.Tool> =
    tools.filter { !it.isExecuted }

/**
 * 把一个工具结果并回**最后一条助手消息**（其余 part 原样保留）。
 *
 * **一次只并一个**：调用方每拿到一个结果就并一次并 emit（见 `GenerationHandler` 执行段）——
 * 取消时已完成的结果已经在内存态里，停止生成能读到（`ChatService.persistStoppedGeneration` 只读内存态），
 * 不会随「攒到最后统一回填」的局部列表一起丢掉。
 *
 * 注意：**仅靠 emit 不足以保证「已完成的结果不丢」**。本函数是纯同步变换、永不半途被打断，
 * 但把结果送到会话内存态的那一步（`emit` → `flowOn` 的 channel → collect 端）是挂起的，
 * 生成协程被取消时会整段丢失，而且**加 `withContext(NonCancellable)` 也救不回来**：
 * 1. `flow {}` 的 `SafeCollector` 按 Job 校验发射上下文，换成 `NonCancellable` 会直接抛
 *    `Flow invariant is violated`（coroutines 1.11；见 `GenerationToolLoopTest` 的用例说明）；
 * 2. 即便改成 `channelFlow` 让发射合法，`flowOn` 的 channel 在 collect 端被取消后
 *    也不会再把缓冲值交给 collector（本仓实测：[1] 到、NonCancellable 里的 [2] 不到）。
 *
 * 所以「取消时必定落进消息」由 `generateText` 的 `onMessagesCommitted` 旁路落点保证
 * （每次回填同步写一份快照，`ChatService.stopGeneration` 读它补进内存态）。
 */
internal fun applyToolOutput(
    messages: List<UIMessage>,
    result: UIMessagePart.Tool,
    partIndex: Int? = null,
): List<UIMessage> {
    val lastMessage = messages.last()
    // 只替换结果所属的那一条调用。同一条消息里可能有同 id 的多次调用（部分中转每轮都从 call_0
    // 重新编号），按 id 替换全部同名分片会把上一轮的结果一并改掉。
    val targetIndex = partIndex ?: lastMessage.parts.indexOfToolCallUpdateTarget(result.toolCallId)
    val updatedParts = if (targetIndex >= 0) {
        lastMessage.parts.toMutableList().also { it[targetIndex] = result }
    } else {
        lastMessage.parts
    }
    return messages.dropLast(1) + lastMessage.copy(
        parts = updatedParts,
        sharedMemoryUsed = lastMessage.sharedMemoryUsed || result.sharedMemoryAccess.isNotEmpty(),
    )
}
