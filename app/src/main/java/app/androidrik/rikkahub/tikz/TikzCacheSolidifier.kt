package app.androidrik.rikkahub.tikz

import android.content.Context
import android.util.Log
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.uuid.Uuid

/**
 * 把设备上 `tikz_cache` 已缓存的 TikZ SVG 原位固化为消息正文里的 `svg` 围栏卡片。
 *
 * 安全边界：
 * - 纯离线、零 Token，不重新运行任何 TeX 引擎；未命中缓存或 SVG 校验失败的 TikZ 块原样保留；
 * - 只改 `Text` 部件里的对应区间，消息 `id`、候选分支 `selectIndex`、会话时间戳与拓扑均不变；
 * - 写入走 `ConversationRepository.updateConversation`（同事务差集写节点、同步文件引用与 FTS 索引）；
 * - 跳过正在生成的会话，写完后刷新已加载 session 的内存快照，避免旧内存覆盖磁盘。
 */
class TikzCacheSolidifier(
    private val context: Context,
    private val database: AppDatabase,
    private val conversationRepository: ConversationRepository,
    private val chatService: ChatService,
) {
    data class SolidifySummary(
        val candidateConversations: Int,
        val updatedConversations: Int,
        val solidifiedBlocks: Int,
        val skippedGeneratingConversations: Int,
        val failedConversations: Int,
    )

    /** 立即把现有 `tikz_cache` 文件全部硬链接进独立归档目录并返回归档总数（IO 线程、幂等）。 */
    suspend fun protectArchiveAndCount(): Int = withContext(Dispatchers.IO) {
        TikzSvgCache.pinAllExisting(context.filesDir)
    }

    suspend fun solidifyAll(
        onProgress: suspend (processed: Int, total: Int, solidifiedBlocks: Int) -> Unit = { _, _, _ -> },
    ): SolidifySummary = withContext(Dispatchers.IO) {
        val dao = database.messageNodeDao()
        val total = dao.countTikzCandidateConversations()
        if (total == 0) {
            onProgress(0, 0, 0)
            return@withContext SolidifySummary(0, 0, 0, 0, 0)
        }

        var processed = 0
        var updatedConversations = 0
        var solidifiedBlocks = 0
        var skippedGenerating = 0
        var failed = 0
        var afterId = ""
        val pendingRefreshIds = linkedSetOf<Uuid>()

        suspend fun flushRefresh() {
            if (pendingRefreshIds.isEmpty()) return
            val ids = pendingRefreshIds.toList()
            pendingRefreshIds.clear()
            runCatching { chatService.refreshConversationsAfterLocalWrite(ids) }
                .onFailure { Log.w(TAG, "refresh after solidify failed: ${it.message}") }
        }

        try {
            while (true) {
                coroutineContext.ensureActive()
                val ids = dao.findTikzCandidateConversationIds(afterId = afterId, limit = PAGE_SIZE)
                if (ids.isEmpty()) break
                afterId = ids.last()

                for (idText in ids) {
                    coroutineContext.ensureActive()
                    val uuid = runCatching { Uuid.parse(idText) }.getOrNull()
                    if (uuid == null) {
                        processed++
                        continue
                    }
                    if (chatService.isConversationGenerating(uuid)) {
                        skippedGenerating++
                        processed++
                        continue
                    }

                    try {
                        val conversation = conversationRepository.getConversationById(uuid)
                        if (conversation != null && !chatService.isConversationGenerating(uuid)) {
                            var blocksInConversation = 0
                            val updatedNodes = conversation.messageNodes.map { node ->
                                val newMessages = node.messages.map { message ->
                                    var messageChanged = false
                                    val newParts = message.parts.map { part ->
                                        if (part is UIMessagePart.Text &&
                                            ('\\' in part.text || part.text.contains("tikz", ignoreCase = true))
                                        ) {
                                            val (after, count) = TikzCardConversion.solidifyText(part.text) { code ->
                                                TikzSvgCache.get(context, code)
                                                    ?.takeIf { svg -> parseValidTikzSvg(svg) != null }
                                            }
                                            if (count > 0) {
                                                messageChanged = true
                                                blocksInConversation += count
                                                part.copy(text = after)
                                            } else part
                                        } else part
                                    }
                                    if (messageChanged) message.copy(parts = newParts) else message
                                }
                                if (newMessages != node.messages) {
                                    node.copy(messages = newMessages)
                                } else node
                            }
                            // 再次确认未在扫描期间开始生成
                            if (blocksInConversation > 0 && !chatService.isConversationGenerating(uuid)) {
                                conversationRepository.updateConversation(
                                    conversation.copy(messageNodes = updatedNodes),
                                    deletedNodeIds = emptyList(),
                                )
                                updatedConversations++
                                solidifiedBlocks += blocksInConversation
                                pendingRefreshIds += uuid
                                if (pendingRefreshIds.size >= 25) flushRefresh()
                            }
                        }
                    } catch (failure: Exception) {
                        Log.w(TAG, "solidify failed for conversation $uuid", failure)
                        failed++
                    }
                    processed++
                    if (processed % 5 == 0 || processed == total) {
                        onProgress(processed.coerceAtMost(total), total, solidifiedBlocks)
                    }
                }
            }
        } finally {
            flushRefresh()
        }

        onProgress(processed.coerceAtMost(total), total, solidifiedBlocks)
        SolidifySummary(
            candidateConversations = total,
            updatedConversations = updatedConversations,
            solidifiedBlocks = solidifiedBlocks,
            skippedGeneratingConversations = skippedGenerating,
            failedConversations = failed,
        )
    }

    private companion object {
        const val TAG = "TikzCacheSolidifier"
        const val PAGE_SIZE = 20
    }
}
