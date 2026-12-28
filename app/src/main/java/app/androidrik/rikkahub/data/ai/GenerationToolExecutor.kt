package app.androidrik.rikkahub.data.ai

import android.content.Context
import android.util.Log
import app.androidrik.ai.core.Tool
import app.androidrik.ai.core.ToolResourceAccess
import app.androidrik.ai.core.shouldEndTurn
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.TODO_TOOL_NAME
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.phoneuse.PhoneUseDisplayTarget
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateTokenCount
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val TAG = "GenerationHandler"

/** 并行车道的并发上限（借鉴 NMoi D254 的 Read/Process 车道并发数 4）。 */
internal const val TOOL_LANE_MAX_CONCURRENCY = 4

/** 已过预检、待执行的工具调用（车道并行与串行共用的执行单元）。 */
internal data class PreparedTool(
    val tool: UIMessagePart.Tool,
    val signature: String,
    val outputBudget: Int,
    val globalCapChars: Int = outputBudget,
    val hasShellAccess: Boolean,
    val workspaceBound: Boolean,
    val preparingAt: Long,
    val readyAt: Long,
)

/** A batch replaces its immutable message list on every commit. Never share counts across batches. */
internal class ToolBudgetCache(
    private val project: (List<UIMessage>) -> List<UIMessage>,
    private val count: (List<UIMessage>) -> Int = ::estimateTokenCount,
) {
    class Measurement(val messages: List<UIMessage>, val tokens: Int)
    private var source: List<UIMessage>? = null
    private lateinit var last: Measurement

    fun measure(messages: List<UIMessage>): Measurement {
        if (source !== messages) {
            val projected = project(messages)
            last = Measurement(projected, count(projected))
            source = messages
        }
        return last
    }
}

// The persisted history is longer than the active window used for tool and compression budgets.
internal fun toolBudgetMessages(
    messages: List<UIMessage>,
    window: Conversation.CompressionWindow?,
    overflowEvictions: Map<String, String>,
): List<UIMessage> = applyOverflowEvictions(window?.applyTo(messages) ?: messages, overflowEvictions)

internal data class ToolBatchResult(
    val messages: List<UIMessage>,
    val hasResults: Boolean,
    val stopNotice: GenerationNotice?,
    val endTurnAfterTools: Boolean,
    val planWrittenThisTurn: Boolean,
)

/**
 * Bound to a single model attempt. Guards and budgets keep their original lifetimes.
 * Each step gets a fresh Batch, including its reservations, deduplication and pending lane.
 */
internal class GenerationToolExecutor(
    private val context: Context,
    private val json: Json,
    private val settings: Settings,
    private val targetModel: Model,
    private val pureHistoryLimit: Int?,
    private val memoryBinding: String,
    private val sharedMemory: SharedMemorySession?,
    private val phoneUseDisplay: PhoneUseDisplayTarget?,
    private val ruleEngine: RuleEngine,
    private val loopGuard: ToolCallLoopGuard,
    private val denialGuard: DenialGuard?,
    private val contextGuard: ContextBudgetGuard?,
    private val overheadTokens: Int,
    private val workspaceBudget: WorkspaceTurnBudget,
    private val phoneUseBudget: PhoneUseTurnBudget,
    private val onMessagesCommitted: ((List<UIMessage>) -> Unit)?,
    private val emitSnapshot: suspend (List<UIMessage>) -> Unit,
) {
    suspend fun executeBatch(
        messages: List<UIMessage>,
        toolsInternal: List<Tool>,
        toolsToProcess: List<UIMessagePart.Tool>,
        window: Conversation.CompressionWindow?,
        overflowEvictions: Map<String, String>,
        stopNotice: GenerationNotice?,
        planWrittenThisTurn: Boolean,
    ): ToolBatchResult = Batch(
        messages, toolsInternal, toolsToProcess, window, overflowEvictions, stopNotice, planWrittenThisTurn,
    ).execute()

    private inner class Batch(
        private var messages: List<UIMessage>,
        private val toolsInternal: List<Tool>,
        private val toolsToProcess: List<UIMessagePart.Tool>,
        private val window: Conversation.CompressionWindow?,
        private val overflowEvictions: Map<String, String>,
        private var stopNotice: GenerationNotice?,
        private var planWrittenThisTurn: Boolean,
    ) {
        private val batchStart = System.nanoTime()
        private val executedTools = arrayListOf<UIMessagePart.Tool>()
        // 同一批里「工具名 + 参数」完全相同的重复调用只真正执行一次，其余复用首个结果。
        // 为什么需要：部分提供商（实测 Gemini 系）会在一次响应里下发**多条内容相同、
        // 但 toolCallId 不同**的并行 tool_call，逐条执行会重复产生副作用
        // （实测 memory_tool create 被下发 2 条 → 重复建记忆）。
        // 注意：每个 toolCallId 都必须有 tool 结果（协议要求），故把首条输出复制回填给重复项。
        private val executedSignature = mutableMapOf<String, UIMessagePart.Tool>()
        private var endTurnAfterTools = false

        // —— 车道并行（借鉴 NMoi D254「车道并行」，台账 nmoi-agent.md §13.4 候选 2）——
        // Explicit disjoint resource accesses and concurrentSafe tools share a lane.
        // Conflicting resources and unknown/shell tools flush it, preserving input order.
        // 关键约束：
        // - **护栏与去重的记录仍在派发前按调用顺序逐条做**（prepareExecutableTool），
        //   与串行完全一致——LoopGuard/ContextBudget 判定的是「模型要什么」，不是执行序；
        // - 只有「执行 + 回填」并发，结果按完成序回填（每个子协程算完立即 commit，
        //   与下方串行的逐个回填同款取消安全语义）；
        // - 同签名重复下发（Gemini 系实测）：串行靠「先执行先入 map」天然去重，并行车道
        //   里重复项的预检先于执行——挂起等首调用出结果再复用（deferredDuplicates），
        //   失败的首调用不进 map，重复项照常重走执行（与串行的失败重试语义一致）；
        // - endTurnAfterTools/stopNotice 会被并行子协程并发写：都是「置真/设一次」的
        //   单向写，竞态最坏情形是两个等价 stopNotice 互相覆盖，语义无害。
        private val preparedSignatures = mutableSetOf<String>()
        private val deferredDuplicates = mutableListOf<UIMessagePart.Tool>()
        private val pendingLane = mutableListOf<PreparedTool>()
        private val pendingAccess = mutableListOf<ToolResourceAccess>()
        private val laneSemaphore = Semaphore(TOOL_LANE_MAX_CONCURRENCY)
        // Only the collector coroutine may emit. In-flight overlays never enter the committed history.
        private val laneMutex = Mutex()
        private val running = mutableMapOf<String, UIMessagePart.Tool>()

        private fun displaySnapshot(): List<UIMessage> {
            val last = messages.last()
            val parts = last.parts.map { part ->
                if (part !is UIMessagePart.Tool || part.isExecuted || part.isPending) part
                else running[part.toolCallId] ?: when (part.approvalState) {
                    ToolApprovalState.Auto, ToolApprovalState.Approved -> part.copy(queued = true)
                    else -> part
                }
            }
            return messages.dropLast(1) + last.copy(parts = parts)
        }

        // 阶段 2 批次预算协调器（design-tool-output-budget A1 两级限幅 + A2 执行前预留/结清 + A3 零额度）：
        // 本批即将执行的工具共用同一份额池；执行前预留、完成/失败统一结清、下一步请求前断言清零。
        private val executableToolCount = toolsToProcess.count {
            it.approvalState !is ToolApprovalState.Denied &&
                it.approvalState !is ToolApprovalState.Answered &&
                it.approvalState !is ToolApprovalState.Pending
        }
        private val estimates = ToolBudgetCache(project = { current ->
            if (pureHistoryLimit != null) {
                applyOverflowEvictions(current.pureHistory(targetModel, toolsInternal, window, pureHistoryLimit), overflowEvictions)
            } else {
                toolBudgetMessages(current, window, overflowEvictions)
            }
        })
        private fun toolBudgetUsedTokens(): Int = estimates.measure(messages).tokens + overheadTokens
        private val batchBudget = ToolOutputBatchBudget(
            windowTokens = targetModel.effectiveContextLength(settings),
            initialUsedTokens = toolBudgetUsedTokens(),
            batchSize = executableToolCount.coerceAtLeast(1),
            policy = settings.toolContextBudget.policy,
            reserveTokens = settings.toolContextBudget.effectiveReplyReserve,
        )

        suspend fun execute(): ToolBatchResult {
            toolsToProcess.forEach { tool ->
                when (tool.approvalState) {
                    is ToolApprovalState.Denied -> {
                        // 冲刷车道：拒绝/应答/待审批的提交先于并行工具的结果进入消息序
                        flushParallelLane()
                        val reason = (tool.approvalState as ToolApprovalState.Denied).reason
                        // 重复拒绝护栏（仅无头 run 传入）：**不按签名**计数——换参数/换工具
                        // 的连续拒绝是 LoopGuard 的盲区（§9.2.1）。超限 → 优雅停止，
                        // run 以 failed(permission_denied) 收尾而非「正常完成」。
                        if (denialGuard != null) {
                            val verdict = denialGuard.record()
                            if (verdict is DenialGuard.Verdict.Exceeded && stopNotice == null) {
                                Log.w(
                                    TAG,
                                    "generateText: too many denials (${verdict.denials}), " +
                                        "will stop this turn after applying results",
                                )
                                stopNotice = GenerationNotice.TooManyDenials(verdict.denials)
                            }
                        }
                        commitToolResult(
                            tool.copy(
                                output = listOf(
                                    UIMessagePart.Text(
                                        json.encodeToString(
                                            buildJsonObject {
                                                put(
                                                    "error",
                                                    JsonPrimitive("Tool execution denied. Reason: ${reason.ifBlank { "No reason provided" }}")
                                                )
                                            }
                                        )
                                    )
                                )
                            )
                        )
                    }

                    is ToolApprovalState.Answered -> {
                        // Tool was answered by user (e.g., ask_user tool)
                        flushParallelLane()
                        val answer = (tool.approvalState as ToolApprovalState.Answered).answer
                        commitToolResult(
                            tool.copy(
                                output = listOf(
                                    UIMessagePart.Text(answer)
                                )
                            )
                        )
                    }

                    is ToolApprovalState.Pending -> {
                        // 同批里待审批的调用：本轮不执行，等用户批准。
                        // （自动调用已在上面照常执行完，见 markPendingApprovals / toolsToExecute）
                    }

                    else -> {
                        // Auto or Approved - execute the tool
                        // 预检保持顺序语义（去重/护栏/预算，见 prepareExecutableTool）；
                        // Resource conflicts and unknown accesses form barriers.
                        val prepared = prepareExecutableTool(tool)
                        if (prepared != null) {
                            val definition = toolsInternal.find { it.name == tool.toolName }
                            val resolver = definition?.resourceAccess
                            val access = try {
                                if (resolver != null) {
                                    resolver.invoke(
                                        parseToolArguments(tool.input.ifBlank { "{}" }, json).args
                                    )
                                } else if (definition?.concurrentSafe == true) {
                                    ToolResourceAccess()
                                } else null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Malformed or unresolvable access stays serial; execution reports its error.
                                null
                            }
                            if (access != null) {
                                if (pendingAccess.any { it.conflictsWith(access) }) flushParallelLane()
                                pendingLane += prepared
                                pendingAccess += access
                            } else {
                                flushParallelLane()
                                runPreparedTool(prepared)
                            }
                        }
                    }
                }
            }

            // 批内工具全部处理完：冲刷尾部车道（批内最后几条是只读工具时它们还挂在车道上）
            flushParallelLane()
            // A2：推进下一步模型请求前核验本批所有预算预留已结清
            val leakedReservations = batchBudget.assertAllSettled()
            if (leakedReservations > 0) {
                Log.w(TAG, "generateText: cleared $leakedReservations unsettled tool budget reservation(s)")
            }
            return ToolBatchResult(
                messages = messages,
                hasResults = executedTools.isNotEmpty(),
                stopNotice = stopNotice,
                endTurnAfterTools = endTurnAfterTools,
                planWrittenThisTurn = planWrittenThisTurn,
            )
        }

        // **每完成一个工具就回填并 emit 一次**（不再攒到整批之后统一回填）：
        // 取消/停止时已完成的结果已经在内存态里，`ChatService.persistStoppedGeneration`
        // （只读内存态）能读到；攒到最后统一回填的实现会把它们随局部列表一起丢掉。
        //
        // 回填的**取消安全**（本仓 2026-10-18 核查项 ①）：工具已算完、结果还没并进消息
        // 就被取消时，只包 `withContext(NonCancellable) { emit(...) }` 是**做不到**的——
        // `flow {}` 的 SafeCollector 会因 Job 变化抛 `Flow invariant is violated`
        // （coroutines 1.11），改用 `channelFlow` 也只能送进缓冲、已取消的 collector 不再取
        // （两条都实测过，用例见 `GenerationToolLoopTest`）。
        // 因此这里做两件事：
        // 1. 「合并 + 写旁路落点」放进 `NonCancellable`：这一段今天不含挂起点（语义等价），
        //    但把「已完成结果必须落地」的意图钉在唯一的回填点上——日后若在此处加落库/检查点
        //    这类挂起调用，取消在飞也不会把它半途撕开；
        // 2. 落点在 emit **之前**同步写给 `onMessagesCommitted`，由停止路径补进内存态，
        //    这条路径不依赖 flow（emit 仍照常尽力送达：collector 还活着时 UI 立刻可见）。
        // 注意：**工具执行本身不在 NonCancellable 内**（上面 `runCatching` 里的 execute 仍是
        // 可取消的），否则用户点停止后会继续跑到工具结束。
        private suspend fun commitToolResult(result: UIMessagePart.Tool) {
            executedTools += result
            val committed = withContext(NonCancellable) {
                messages = applyToolOutput(messages, result)
                onMessagesCommitted?.invoke(messages)
                messages
            }
            emitSnapshot(committed)
        }

        /**
         * 预检（顺序语义与串行一致）：去重 → 规则提醒/LoopGuard/ContextBudget 记录 →
         * 输出预算与执行窗口起点。返回 null = 该调用已被处理（复用提交或挂起等首调用）。
         */
        private suspend fun prepareExecutableTool(tool: UIMessagePart.Tool): PreparedTool? {
            // Include the initial batch token estimate in the first call's preflight.
            val preparingAt = if (tool === toolsToProcess.first()) batchStart else System.nanoTime()
            val signature = toolCallSignature(tool.toolName, tool.input, json)
            executedSignature[signature]?.let { priorOutput ->
                Log.i(TAG, "generateText: duplicate ${tool.toolName} call skipped (same args), reused result")
                commitToolResult(tool.copy(output = priorOutput.output, sharedMemoryAccess = priorOutput.sharedMemoryAccess))
                return null
            }
            if (!preparedSignatures.add(signature)) {
                // 同批先到的同签名调用还没出结果（并行车道执行中/失败重试中）：挂起，
                // 冲刷后按结果复用或重走执行
                deferredDuplicates += tool
                return null
            }
            // 护栏记录发生在**发起时**（而非执行成功后）：判定的是「模型反复要什么」，
            // 失败时由下方 onFailure 用 forget 撤回（见 ToolCallLoopGuard 约束 2）。
            ruleEngine.record(tool.toolName, tool.inputAsJson())
            // 本轮写过计划 ⇒ `plan_missing` 立刻闭嘴（这是该条规则的"落地"形态）
            if (tool.toolName == TODO_TOOL_NAME) planWrittenThisTurn = true
            when (val verdict = loopGuard.record(tool.toolName, signature)) {
                is ToolCallLoopGuard.Verdict.Loop -> {
                    if (stopNotice == null) stopNotice = GenerationNotice.ToolLoopStopped(
                        toolName = verdict.toolName,
                        repeats = verdict.repeats,
                    )
                    Log.w(
                        TAG,
                        "generateText: tool loop detected (${verdict.toolName} ×${verdict.repeats}, " +
                            "failed=${verdict.failed}), will stop this turn after applying results",
                    )
                }

                ToolCallLoopGuard.Verdict.Continue -> Unit
            }
            // 上下文预算：**执行前**判定（与另外两个护栏不同）——撞满窗口是硬墙，
            // provider 会直接报错，先停能保住已经攒到的结果
            if (contextGuard != null && stopNotice == null) {
                val measured = estimates.measure(messages)
                val budget = contextGuard.evaluate(measured.messages, overheadTokens, measured.tokens)
                Log.i(TAG, "generateText: context budget ${budget.describe()}")
                if (budget.verdict is ContextBudget.Verdict.Exhausted) {
                    Log.w(
                        TAG,
                        "generateText: context budget exhausted (${budget.describe()}), " +
                            "will stop this turn before executing ${tool.toolName}",
                    )
                    stopNotice = GenerationNotice.ContextBudgetExhausted(
                        usedTokens = budget.usedTokens,
                        windowTokens = budget.windowTokens,
                    )
                }
            }
            // 上下文闸 A + 阶段 2 两级限幅/执行前预留（design-tool-output-budget A1/A2）：
            // 预留 `min(批次份额, 全局档位上限)`，避免并行工具合力撑爆窗口；能力判定放 runCatching 外
            val reservation = batchBudget.reserve(
                toolCallId = tool.toolCallId,
                currentUsedTokens = toolBudgetUsedTokens(),
            )
            val outputBudget = reservation.budgetChars
            val hasShellAccess = toolsInternal.any { it.name == "workspace_shell" }
            val workspaceBound = toolsInternal.any { it.name == "workspace_read_file" }
            return PreparedTool(
                tool = tool,
                signature = signature,
                outputBudget = outputBudget,
                globalCapChars = reservation.globalCapChars,
                hasShellAccess = hasShellAccess,
                workspaceBound = workspaceBound,
                preparingAt = preparingAt,
                readyAt = System.nanoTime(),
            )
        }

        private suspend fun runPreparedTool(
            prepared: PreparedTool,
            updates: Channel<List<UIMessage>>? = null,
        ) {
            val tool = prepared.tool
            val timer = ToolExecutionTiming(batchStart, prepared.preparingAt, prepared.readyAt)
            val startedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
            var budgetSettled = false
            try {
                val startSnapshot = laneMutex.withLock {
                    running[tool.toolCallId] = tool.copy(
                        startedAt = startedAt, finishedAt = null, timing = null, runningSinceNanos = timer.start,
                    )
                    displaySnapshot().also { updates?.trySend(it) }
                }
                if (updates == null) emitSnapshot(startSnapshot)
            runCatching {
                if (isMemoryTool(tool.toolName)) {
                    check(memoryBinding != MEMORY_CONTEXT_OFF && tool.memoryContext == memoryBinding) {
                        "This memory request has no matching library. Ask the assistant to retry."
                    }
                }
                val toolDef = toolsInternal.find { toolDef -> toolDef.name == tool.toolName }
                    ?: throw ToolNotAvailableException(
                        "Tool ${tool.toolName} is not available in this turn (not enabled for this " +
                            "request's source). Do not retry it; reply in text or use another available tool."
                    )
                val args = try {
                    val parsed = parseToolArguments(tool.input.ifBlank { "{}" }, json)
                    if (parsed.trailingChars > 0 || parsed.lenient) {
                        // 降级修复命中（#1985 双拼接 / Yuihub `0eaf2057` 同源的宽松
                        // 兜底）：已恢复执行；记 warning 便于定位是哪家中转/模型的流
                        // 拼接或畸形输出问题
                        Log.w(
                            TAG,
                            "Tool args for ${tool.toolName} repaired" +
                                "(lenient=${parsed.lenient}, trailingChars=${parsed.trailingChars})"
                        )
                    }
                    parsed.args
                } catch (t: Throwable) {
                    // Throwable：深嵌套工具输入抛 StackOverflowError（Error），runCatching 捕不到
                    error("Invalid tool arguments JSON for ${tool.toolName}: ${t.message}")
                }
                if (tool.toolName == ENTRY_MEMORY_TOOL && sharedMemory != null) {
                    val fields = args as? JsonObject
                    val action = (fields?.get("action") as? JsonPrimitive)?.content
                    val id = (fields?.get("id") as? JsonPrimitive)?.content
                    check(action !in setOf("edit", "delete", "complete", "drop") || !sharedMemory.isShared(id)) {
                        "Shared memories are read-only."
                    }
                }
                Log.i(TAG, "generateText: executing tool ${toolDef.name} with args: $args")
                val result = timer.invoke(toolDef.name == "workspace_shell") {
                    executeToolWithTimeout(toolDef, args) { input ->
                        if (toolDef.name == PHONE_USE_TOOL_NAME) {
                            withContext(checkNotNull(phoneUseDisplay)) { toolDef.execute(input) }
                        } else {
                            toolDef.execute(input)
                        }
                    }
                }
                if (toolDef.shouldEndTurn(result)) endTurnAfterTools = true
                val (boundTool, cleanResult) = sharedMemory?.bind(tool, result) ?: (tool to result)
                // 空输出补占位：否则 isExecuted 仍为假 ⇒ 下一轮又被选出来重复执行
                val output = finalizeToolOutput(
                    maybeTruncateToolOutput(
                        context,
                        boundTool,
                        cleanResult,
                        maxChars = prepared.outputBudget,
                        workspaceBound = prepared.workspaceBound,
                        hasShellAccess = prepared.hasShellAccess,
                        globalCapChars = prepared.globalCapChars,
                        baseCapChars = settings.toolContextBudget.policy.baseChars,
                    )
                )
                // A2 + A4：按最终到达模型的完整线载荷结清预留，盈余自动回池
                batchBudget.settle(
                    tool.toolCallId,
                    measureWirePayload(tool.toolName, tool.toolCallId, output).wireTokens,
                )
                budgetSettled = true
                // 车道合并点：并发子协程只发送快照，不直接向 Flow 发射。NonCancellable
                // 保持与 commitToolResult 相同的「已完成结果必须落地」语义
                withContext(NonCancellable) {
                    laneMutex.withLock {
                        val committed = boundTool.copy(
                            output = output,
                            startedAt = startedAt,
                            timing = timer.finish(),
                            finishedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
                        )
                        executedSignature[prepared.signature] = committed
                        messages = applyToolOutput(messages, committed)
                        executedTools += committed
                        onMessagesCommitted?.invoke(messages)
                        running.remove(tool.toolCallId)
                        updates?.trySend(displaySnapshot())
                    }
                }
                // workspace 单轮预算：**执行并截断后**计费——计的是「实际进入上下文」
                // 的字符数（截断掉的部分写进了 tool_outputs 文件、不进上下文）。
                // 执行前拒绝会让本调用的结果变成合成错误文本，与 LoopGuard 的
                // 「优雅停止」不一致；此处超限只设提示，本批结果照常回填后停本轮。
                if (tool.toolName.startsWith(WorkspaceTurnBudget.TOOL_NAME_PREFIX)) {
                    val chars = output.filterIsInstance<UIMessagePart.Text>().sumOf { it.text.length }
                    val verdict = workspaceBudget.record(chars)
                    if (verdict is WorkspaceTurnBudget.Verdict.Exceeded && stopNotice == null) {
                        Log.w(
                            TAG,
                            "generateText: workspace budget exceeded " +
                                "(${verdict.usedChars}/${verdict.budgetChars} chars, " +
                                "${verdict.steps} steps, by=${verdict.by}), " +
                                "will stop this turn after applying results",
                        )
                        stopNotice = GenerationNotice.WorkspaceBudgetExhausted(
                            usedChars = verdict.usedChars,
                            budgetChars = verdict.budgetChars,
                            steps = verdict.steps,
                            by = verdict.by,
                        )
                    }
                }
                // Phone Use 单轮步数：同样执行后计数（失败调用也耗时间与上下文）。
                if (tool.toolName == PHONE_USE_TOOL_NAME) {
                    when (val verdict = phoneUseBudget.record()) {
                        PhoneUseTurnBudget.Verdict.Continue -> Unit
                        is PhoneUseTurnBudget.Verdict.Exceeded -> if (stopNotice == null) {
                            Log.w(
                                TAG,
                                "generateText: phone use steps exceeded " +
                                    "(${verdict.steps}/${verdict.limit}), will stop this turn after applying results",
                            )
                            stopNotice = GenerationNotice.PhoneUseBudgetExhausted(
                                steps = verdict.steps,
                                limit = verdict.limit,
                            )
                        }
                    }
                }
            }.onFailure {
                // 取消必须向上传播，否则停止生成会被误报为工具执行错误
                if (it is CancellationException || it is SharedMemoryChanged) throw it
                // forget() 补丁：把本次标记为**失败**，使「失败调用」不被算作
                // 「成功调用的重复」——网络恢复后用相同参数重试是合理恢复路径。
                // 注意本仓**不采用**同源实现的「直接移出窗口」：真机实测那样会让
                // 「反复撞同一个必然失败」永远不触发（详见 ToolCallLoopGuard 类注释）。
                loopGuard.markFailed(prepared.signature)
                it.printStackTrace()
                // 失败调用的错误文本（含堆栈）同样进入上下文 ⇒ 同样计费——否则
                // 「每步换参数、每次都失败」的 shell 调用既不占输出预算也不占步数。
                // 判定结果此处不设提示（成功路径统一负责），只记账。
                // 错误文本同样受 per-call 限幅（堆栈可以非常长）；JSON 包裹后
                // 截断会破坏结构，故在编码前硬切。
                // 专用异常：工具不在本回合工具表里（来源门控，如重生成前旧候选里的
                // phone_use 调用被模仿重发）。onFailure 对它不带堆栈——模型只需要
                // 一句「不可用、别重试」，长栈只会污染上下文诱导再试。
                // 失败路径共用单一压缩器（D2 + B5）：错误头进不可裁剪信封，堆栈按余量去重+保头保尾
                val errorHeader = "[${it.javaClass.name}] ${it.message}"
                val stackTrace = if (it is ToolNotAvailableException) null else it.stackTraceToString()
                val errorText = ToolOutputCompressor.compressError(
                    errorHeader = errorHeader,
                    stackTrace = stackTrace,
                    maxChars = prepared.outputBudget,
                )
                val errorOutput = listOf(
                    UIMessagePart.Text(
                        json.encodeToString(
                            buildJsonObject {
                                put("error", JsonPrimitive(errorText))
                            }
                        )
                    )
                )
                batchBudget.settle(
                    tool.toolCallId,
                    measureWirePayload(tool.toolName, tool.toolCallId, errorOutput).wireTokens,
                )
                budgetSettled = true
                if (tool.toolName.startsWith(WorkspaceTurnBudget.TOOL_NAME_PREFIX)) {
                    workspaceBudget.record(errorText.length)
                }
                if (tool.toolName == PHONE_USE_TOOL_NAME) {
                    when (val verdict = phoneUseBudget.record()) {
                        PhoneUseTurnBudget.Verdict.Continue -> Unit
                        is PhoneUseTurnBudget.Verdict.Exceeded -> if (stopNotice == null) {
                            Log.w(
                                TAG,
                                "generateText: phone use steps exceeded " +
                                    "(${verdict.steps}/${verdict.limit}), will stop this turn after applying results",
                            )
                            stopNotice = GenerationNotice.PhoneUseBudgetExhausted(
                                steps = verdict.steps,
                                limit = verdict.limit,
                            )
                        }
                    }
                }
                // 失败输出与成功路径相同，先提交再通知收集协程。
                withContext(NonCancellable) {
                    laneMutex.withLock {
                        val committed = tool.copy(
                            output = errorOutput,
                            startedAt = startedAt,
                            timing = timer.finish(),
                            finishedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
                        )
                        messages = applyToolOutput(messages, committed)
                        executedTools += committed
                        onMessagesCommitted?.invoke(messages)
                        running.remove(tool.toolCallId)
                        updates?.trySend(displaySnapshot())
                    }
                }
            }
                if (updates == null) emitSnapshot(displaySnapshot())
            } finally {
                if (!budgetSettled) {
                    batchBudget.release(tool.toolCallId)
                }
            }
        }

        /** 冲刷并行车道（串行单工具路径也走这里以兑现挂起的重复调用）。 */
        private suspend fun flushParallelLane() {
            if (pendingLane.isEmpty()) return
            val lane = pendingLane.toList()
            pendingLane.clear()
            pendingAccess.clear()
            if (lane.size == 1) {
                runPreparedTool(lane.single())
            } else {
                Log.i(TAG, "generateText: parallel lane with ${lane.size} concurrent-safe tools")
                coroutineScope {
                    val updates = Channel<List<UIMessage>>(Channel.CONFLATED)
                    val workers = launch {
                        lane.forEach { prepared ->
                            launch { laneSemaphore.withPermit { runPreparedTool(prepared, updates) } }
                        }
                    }
                    workers.invokeOnCompletion { updates.close(it) }
                    for (snapshot in updates) emitSnapshot(snapshot)
                }
            }
            // 兑现挂起的重复调用：首调用已出结果则复用；没出（首调用失败）则重走
            // 预检+执行，与串行的「失败调用重试」语义一致
            val deferred = deferredDuplicates.toList()
            deferredDuplicates.clear()
            deferred.forEach { tool ->
                val signature = toolCallSignature(tool.toolName, tool.input, json)
                val priorOutput = executedSignature[signature]
                if (priorOutput != null) {
                    commitToolResult(tool.copy(output = priorOutput.output, sharedMemoryAccess = priorOutput.sharedMemoryAccess))
                } else {
                    prepareExecutableTool(tool)?.let {
                        runPreparedTool(it)
                    }
                }
            }
        }
    }
}
