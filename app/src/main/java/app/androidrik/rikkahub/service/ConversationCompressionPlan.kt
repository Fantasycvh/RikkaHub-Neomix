package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.compression.CompressionPlan
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import app.androidrik.rikkahub.data.ai.compression.effectiveMinKeep
import app.androidrik.rikkahub.data.ai.compression.estimateCompressionPlan
import app.androidrik.rikkahub.data.ai.compression.midTurnCompressionPlan
import app.androidrik.rikkahub.data.ai.compression.publicGroupMessages
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.utils.estimateTokenCount

/** Both preview and execution plan from the hydrated snapshot supplied by ChatService. */
internal fun Conversation.compressionPlanForWindow(
    windowTokens: Int,
    retainRatio: Double,
    keepRecentMessages: Int,
    midTurn: Boolean,
    compressAll: Boolean,
): CompressionPlan {
    // 只看发送窗口内的历史：边界前的旧内容已由 prior 检查点覆盖
    val effectiveWindow = compressionWindow()
    val rawWindow = effectiveWindow?.let { pathNodes().drop(it.boundaryIndex + 1) }
        ?: pathNodes()
    val window = if (groupChat == null) rawWindow else rawWindow.map { node ->
        node.copy(messages = publicGroupMessages(listOf(node.currentMessage)).ifEmpty {
            listOf(UIMessage.user(""))
        }, selectIndex = 0)
    }
    val budget = (windowTokens * retainRatio.coerceIn(0.05, 0.9)).toInt()
    return if (midTurn && compressAll) {
        // 中途压缩：不保留尾部（判据见 compressToCheckpoint 参数注释）
        midTurnCompressionPlan(window)
    } else {
        // 恢复压缩（midTurn + compressAll=false）与常规压缩同走 token 驱动计划：
        // keepRecentMessages 作为保护区尾下限（守卫六同源的切点安全判定在 planner 内）
        estimateCompressionPlan(
            nodes = window,
            budgetTokens = budget,
            minKeep = effectiveMinKeep(keepRecentMessages),
        )
    }
}

internal fun CompressionPlan.toCompressionPreview(): CompressionPreview? {
    if (!shouldCompress) return null
    val messages = toCompress.map { it.currentMessage }
    return CompressionPreview(
        toCompressCount = messages.size,
        keptCount = toKeep.size,
        estimatedTokens = estimateTokenCount(messages),
        firstSnippet = messages.first().summaryAsText(maxLength = 120),
        lastSnippet = messages.last().summaryAsText(maxLength = 120),
    )
}
