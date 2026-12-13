package app.androidrik.rikkahub.service

import android.content.Context
import android.util.Log
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.GenerationNotice
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

/** A terminal notice is reported to the user without injecting it into the next request. */
internal fun ChatErrorReporter.reportGenerationNotice(
    notice: GenerationNotice,
    conversationId: Uuid,
    session: ConversationSession,
    context: Context,
) {
    when (notice) {
        // 工具调用失控：本轮已**正常结束**（内容会照常落库），这里只补一条用户可见提示，
        // 让「为什么突然停了」有解释。用 addError 而非写进对话：后者会被持久化并在
        // 下一轮当上下文发给模型，变成自己教自己的噪音。
        is GenerationNotice.ToolLoopStopped -> {
            Log.w(
                TAG,
                "tool loop stopped: ${notice.toolName} ×${notice.repeats} (conv=$conversationId)",
            )
            addError(
                ToolCallLoopStoppedException(notice.toolName, notice.repeats),
                conversationId,
                title = context.getString(R.string.chat_tool_loop_title),
            )
        }
        is GenerationNotice.TooManyDenials -> {
            // 聊天路径不会产生（denialGuard 只由无头 run 传入）；
            // 分支仅为 when 穷尽，防御性记录。
            Log.w(TAG, "too many denials: ${notice.denials} (conv=$conversationId)")
            addError(
                IllegalStateException("Too many tool denials (${notice.denials})"),
                conversationId,
                title = context.getString(R.string.chat_tool_loop_title),
            )
        }
        is GenerationNotice.WorkspaceBudgetExhausted -> {
            Log.w(
                TAG,
                "workspace budget exhausted: ${notice.usedChars}/${notice.budgetChars} chars, " +
                    "${notice.steps} steps (conv=$conversationId)",
            )
            addError(
                WorkspaceBudgetExhaustedException(
                    usedChars = notice.usedChars,
                    budgetChars = notice.budgetChars,
                    steps = notice.steps,
                    by = notice.by,
                ),
                conversationId,
                title = context.getString(R.string.chat_workspace_budget_title),
            )
        }
        is GenerationNotice.PhoneUseBudgetExhausted -> {
            Log.w(
                TAG,
                "phone use steps exhausted: ${notice.steps}/${notice.limit} (conv=$conversationId)",
            )
            addError(
                PhoneUseBudgetExhaustedException(notice.steps, notice.limit),
                conversationId,
                title = context.getString(R.string.chat_phone_use_budget_title),
            )
        }
        is GenerationNotice.ThinkingDegenerationStopped -> {
            Log.w(
                TAG,
                "thinking degeneration stopped: stalled=${notice.stalledCalls} " +
                    "restated=${notice.restated} cut=${notice.cutRule}/${notice.repeated} " +
                    "(conv=$conversationId)",
            )
            addError(
                ThinkingDegenerationStoppedException(
                    stalledCalls = notice.stalledCalls,
                    restated = notice.restated,
                    cutRule = notice.cutRule,
                    repeated = notice.repeated,
                ),
                conversationId,
                title = context.getString(R.string.chat_thinking_loop_title),
            )
        }
        is GenerationNotice.ContextBudgetExhausted -> {
            // 上下文预算守卫（design-tool-context-gate §6）：聊天路径也传入，
            // 工具循环内部增长撞到「剩余 <4K」时优雅停止并在此浮出错误条目
            Log.w(
                TAG,
                "context budget exhausted: ${notice.usedTokens}/${notice.windowTokens} tokens " +
                    "(conv=$conversationId)",
            )
            addError(
                IllegalStateException(
                    "Context budget exhausted (${notice.usedTokens}/${notice.windowTokens})"
                ),
                conversationId,
                title = context.getString(R.string.agent_run_error_context_budget),
            )
        }
        is GenerationNotice.GoalRoundLimitReached -> {
            // goal 连跑轮次上限（批次 1）：不是失败——目标挂起留用户接管
            // （goal 文本保留在会话上），走与护栏停止同款的错误条目通道
            // 让用户看到「为什么停了」。
            Log.w(
                TAG,
                "goal round limit reached: ${notice.rounds}/${notice.maxRounds} (conv=$conversationId)",
            )
            addError(
                IllegalStateException(
                    "Goal round limit reached (${notice.rounds}/${notice.maxRounds})"
                ),
                conversationId,
                title = context.getString(R.string.chat_goal_round_limit_title),
            )
        }
        is GenerationNotice.GroupToolUnauthorized -> {
            Log.w(
                TAG,
                "group tool unavailable/unauthorized: tools=${notice.toolNames} (conv=$conversationId)",
            )
            addError(
                IllegalStateException(notice.reason),
                conversationId,
                title = context.getString(R.string.error_title_operation),
            )
        }
        is GenerationNotice.ToolOutputEvictedOnOverflow -> {
            // 非终止提示（NMoi 11-17 轮）：超窗撤回最大工具结果并同轮重发，
            // 状态栏给出可读提示（不记错误、不压制外部通知）。
            Log.w(
                TAG,
                "overflow tool eviction: tool=${notice.toolName} " +
                    "(${notice.originalChars} -> ${notice.shrunkChars} chars, " +
                    "attempt=${notice.attempt}, conv=$conversationId)",
            )
            session.processingStatus.value = context.getString(
                R.string.chat_overflow_tool_evicted,
                notice.toolName,
            )
        }
    }
}
