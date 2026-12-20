package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.ContextOverflowRecoveryRequest
import app.androidrik.rikkahub.data.ai.MidTurnCompressionOutcome
import app.androidrik.rikkahub.data.ai.MidTurnCompressionRequest
import app.androidrik.rikkahub.data.ai.compression.MidTurnCompressionDecision
import app.androidrik.rikkahub.data.ai.compression.decideMidTurnCompression
import app.androidrik.rikkahub.data.ai.compression.pendingSignedToolKind
import app.androidrik.rikkahub.data.ai.contextOverflowProtectedStart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.model.CompressionSummary
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow

private const val TAG = "ChatService"

internal data class TurnCheckpointRequest(
    val windowTokens: Int,
    val messages: List<UIMessage>,
    val followModel: Model?,
    val keepRecentMessages: Int = 0,
    val compressAll: Boolean = true,
)

/** One instance per handleMessageComplete invocation, including a fresh instance on approval resume. */
internal class TurnCompression(
    private val conversationId: Uuid,
    private val settings: Settings,
    private val model: Model,
    private val processingStatus: MutableStateFlow<String?>,
    private val compressingLabel: () -> String,
    private val checkpoint: suspend (TurnCheckpointRequest) -> Result<CompressionSummary?>,
    private val onFailure: (Throwable) -> Unit,
) {
    private var midTurnCompressedReplyId: Uuid? = null // 已试过压缩的回复 id（成功/失败都记）
    private var midTurnAwaitingFirstCheck = false // 压缩成功后还没做过占用检查（防抖判据）
    private var midTurnCompressionUseless = false // 本轮不再压缩（摘要自身就超窗）

    suspend fun compressMidTurn(request: MidTurnCompressionRequest): MidTurnCompressionOutcome {
        if (!settings.autoCompressEnabled) return MidTurnCompressionOutcome.NotNeeded
        val decision = decideMidTurnCompression(
            usedTokens = request.usedTokens,
            windowTokens = request.windowTokens,
            thresholdPercent = settings.autoCompressThresholdPercent,
            replyAlreadyTried = request.replyMessageId == midTurnCompressedReplyId,
            compressionUseless = midTurnCompressionUseless,
            // 防抖判据用布尔「压缩后还没检查过」而不是 stepsExecuted 差值：
            // 生成器压缩后会把步数归零（新回复重新计数），拿绝对值相减会得到负数、
            // 在压缩点较深时把后续几次合法的检查也误判成「刚压完」。
            stepsSinceCompression = if (midTurnAwaitingFirstCheck) 1 else null,
        )
        // 本次就是「压缩后的第一次检查」：判定完立刻销掉标记（无论结论是放弃还是继续）
        midTurnAwaitingFirstCheck = false
        if (decision == MidTurnCompressionDecision.GiveUp) {
            // 防抖：压缩后的第一次占用检查仍超阈值 ⇒ 摘要 + 系统提示词自身就装不下窗口，
            // 本轮不再压（再压只会把摘要越压越薄）。交给优雅停止/硬限去收尾。
            midTurnCompressionUseless = true
            Log.w(
                TAG,
                "mid-turn compression given up for this turn " +
                    "(${request.usedTokens}/${request.windowTokens} tokens, step=${request.stepsExecuted})",
            )
            return MidTurnCompressionOutcome.NotNeeded
        }
        if (decision != MidTurnCompressionDecision.Compress) {
            return MidTurnCompressionOutcome.NotNeeded
        }
        pendingSignedToolKind(request.messages)?.let { kind ->
            Log.i(
                TAG,
                "mid-turn compress skipped: signed tool round pending (${kind.code}, conv=$conversationId)",
            )
            return MidTurnCompressionOutcome.NotNeeded
        }
        // 先记「这条回复已试过」：压缩失败时本轮照常接着原回复写，同一回复不再重试
        // （否则下一批工具执行完又会再发一次压缩请求，每批白烧一次摘要 token）。
        midTurnCompressedReplyId = request.replyMessageId
        Log.i(
            TAG,
            "mid-turn compress triggered: ${request.usedTokens}/${request.windowTokens} tokens, " +
                "step=${request.stepsExecuted} (conv=$conversationId)",
        )
        // 状态栏文案（上游同款）：压缩可能跑几百毫秒到数秒，期间用户看不到流式输出，
        // 不给提示会像卡死。**恢复原值**而不是直接置 null——上层可能正挂着别的状态
        //（重试/OCR 等），清掉会把它们的提示一并抹了。
        val result = withCompressionStatus {
            checkpoint(TurnCheckpointRequest(request.windowTokens, request.messages, model))
        }
        return when {
            result.isFailure -> {
                val error = result.exceptionOrNull()
                // 用户点停止：取消必须继续传播（runCatching 会吞掉 CancellationException），
                // 否则会被当成「压缩失败」报一条假错误，还让已取消的循环多跑一步。
                if (error is CancellationException) throw error
                // 失败不崩回合：报一条可见错误，接着原回复继续（同一条回复不重试，见上）
                Log.w(TAG, "mid-turn compress failed for $conversationId", error)
                onFailure(error ?: IllegalStateException("mid-turn compression failed"))
                MidTurnCompressionOutcome.Failed
            }
            result.getOrNull() == null -> {
                // 窗口里没有可压缩内容：不是错误，按「不需要」处理
                midTurnCompressionUseless = true
                MidTurnCompressionOutcome.NotNeeded
            }
            else -> {
                midTurnAwaitingFirstCheck = true
                MidTurnCompressionOutcome.Compressed
            }
        }
    }

    // ---- 输入超窗反应式兜底（design-context-boundaries-and-overflow-recovery §3.1）----
    // 判定/执行闭包：由 GenerationHandler 在 provider 报「上下文超限」且零增量时调用。
    // 检查点**立即落盘**（2026-11-21 拍板）：复用 midTurn 提交机制（快照回写 + NonCancellable），
    // 重试再失败时历史已压缩是净收益，原错误照常透传——不做「请求期投影」。
    // 闸门沿用 autoCompressEnabled（预应式自动压缩是主路径，本兜底只是最后防线）；
    // 重新生成不启用（与 midTurnCompress 同款理由）。
    suspend fun recoverContextOverflow(request: ContextOverflowRecoveryRequest): Boolean {
        if (!settings.autoCompressEnabled) return false
        pendingSignedToolKind(request.messages)?.let { kind ->
            Log.i(
                TAG,
                "context overflow recovery skipped: signed tool round pending (${kind.code}, conv=$conversationId)",
            )
            return false
        }
        // 保护区：最后一个真实 USER 轮起点起的全部消息（当前输入 + 已执行工具结果 +
        // 待审批批）留在原文侧，压的是较早历史。无 USER 轮 ⇒ 无从保护区，放弃恢复。
        val protectedStart = contextOverflowProtectedStart(request.messages) ?: return false
        val protectedCount = request.messages.size - protectedStart
        Log.w(
            TAG,
            "context overflow recovery (${request.trigger}): compressing history, protecting last " +
                "$protectedCount messages (conv=$conversationId, step=${request.stepsExecuted})"
        )
        // 状态栏文案：与中途压缩同款——恢复要发一次独立摘要请求，不给提示会像卡死
        val result = withCompressionStatus {
            checkpoint(
                TurnCheckpointRequest(
                    windowTokens = request.windowTokens,
                    messages = request.messages,
                    keepRecentMessages = protectedCount,
                    followModel = settings.findModelById(request.modelId),
                    compressAll = false,
                )
            )
        }
        return when {
            result.isFailure -> {
                val error = result.exceptionOrNull()
                // 用户点停止：取消必须继续传播（吞掉会被当成「恢复失败」还多跑一步）
                if (error is CancellationException) throw error
                // 恢复失败不崩回合：原超窗错误由生成器透传，这里只记日志
                Log.w(TAG, "context overflow recovery compress failed for $conversationId", error)
                false
            }
            result.getOrNull() == null -> {
                // 无可压缩（保护区自身占满窗口 / 进度闸拦下）⇒ 无收益，透传原错误
                Log.w(TAG, "context overflow recovery: no beneficial compression (conv=$conversationId)")
                false
            }
            else -> true
        }
    }

    private suspend fun withCompressionStatus(
        block: suspend () -> Result<CompressionSummary?>,
    ): Result<CompressionSummary?> {
        val previousStatus = processingStatus.value
        processingStatus.value = compressingLabel()
        return try {
            block()
        } finally {
            processingStatus.value = previousStatus
        }
    }
}
