package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.repository.PrefixPruneResult
import java.time.Instant
import kotlin.uuid.Uuid

internal data class PreparedCompressionCheckpoint(
    val boundaryIndex: Int,
    val checkpoint: CompressionSummary,
)

internal fun Conversation.prepareCompressionCheckpoint(
    conversationId: Uuid,
    boundaryNode: MessageNode,
    content: String,
    batchCount: Int,
): PreparedCompressionCheckpoint {
    val boundaryNodeId = boundaryNode.id.toString()
    // 区域指纹：记录被摘要区域（含边界）的节点/选中消息状态，供 activeCompression 检测
    // 后续改动（编辑/删除/重生成/切分支）使检查点失效。
    // 下标必须取**激活路径**（pathNodes）而非 messageNodes：后者是含旁支的扁平列表，
    // 分支会话里同一节点的两个下标不相等，用前者算出的指纹在 activeCompression 里
    // 永远校验不过 —— 压缩刚落库就被判「摘要过时」，窗口/新会话 fork 全部失效。
    val boundaryIndex = pathNodes().indexOfFirst { it.id == boundaryNode.id }
    val areaFingerprint = areaFingerprintFor(boundaryIndex)
    // 被压缩条数按「有效窗口内普通消息」计：此前若是导入的原版检查点（其正文也是被摘要区），
    // 该计入累计数；仅取 compressionSummaries 会漏掉它，导致「已压缩 N 条」显示偏少。
    val priorCount = displayCompression()?.messageCount ?: 0
    // 会话内压缩序号接力（#2294）：表经 trim 只留最新行，最新行的 seq 就是起点；
    // 0（旧数据/导入检查点）也自然从 1 起。batchCount 只记本次（messageCount 才是累计口径）。
    val nextSeq = (displayCompression()?.seq ?: 0) + 1
    val checkpoint = CompressionSummary(
        conversationId = conversationId,
        content = content,
        messageCount = priorCount + batchCount,
        boundaryNodeId = boundaryNodeId,
        createdAt = Instant.now(),
        areaFingerprint = areaFingerprint,
        seq = nextSeq,
        batchCount = batchCount,
    )
    return PreparedCompressionCheckpoint(boundaryIndex, checkpoint)
}

/** Apply the persisted result to the latest state, retaining edits made during compression. */
internal fun Conversation.withCompressionCheckpoint(
    saved: CompressionSummary,
    prune: PrefixPruneResult?,
): Conversation =
    if (prune == null || prune.deletedIds.isEmpty()) {
        copy(compressionSummaries = listOf(saved))
    } else {
        copy(
            compressionSummaries = listOf(saved),
            messageNodes = messageNodes.filter { it.id !in prune.deletedIds },
            nodeSummaries = prune.remainingSummaries,
        )
    }
