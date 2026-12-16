package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.ai.anchorIdsOf
import app.androidrik.rikkahub.data.ai.fileAnchorIds
import app.androidrik.rikkahub.data.ai.fileAnchorSnapshot
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first

/** 手动固化记忆。生成时首次冻结仍由 [DefaultGenerationMemoryGateway] 处理。 */
internal class ConversationAnchorManager(
    private val sessions: ChatSessionStore,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val memoryRepository: MemoryRepository,
    private val memoryFiles: MemoryFileRepository,
) {
    /** 同一个助手的所有会话共享本次读取的快照。返回数据库实际更新的会话数。 */
    suspend fun refreshFrozenAnchorsForAssistant(
        assistantId: Uuid,
        active: Map<Uuid, ConversationSession>,
    ): Int {
        val assistant = settingsStore.settingsFlow.first().getAssistantById(assistantId) ?: return 0
        if (assistant.memoryMode == MemoryMode.FILES) {
            val storeId = assistant.memoryId()
            val frozen = fileAnchorSnapshot(storeId, fileAnchorIds(memoryFiles.list(storeId)))
            return refreshAnchorSnapshots(
                assistantId, active,
                update = { it.copy(frozenFileAnchors = frozen) },
                persist = { conversationRepo.updateConversationFrozenFileAnchors(it, frozen) },
                bulkUpdate = { conversationRepo.updateFrozenFileAnchorsForAssistant(assistantId, frozen) },
            )
        }
        // 空串表示已冻结且无锚点，null 留给首次生成。
        val frozen = anchorIdsOf(memoryRepository.loadMemoriesForAssistant(assistant)).joinToString(",")
        return refreshAnchorSnapshots(
            assistantId, active,
            update = { it.copy(frozenAnchors = frozen) },
            persist = { conversationRepo.updateConversationFrozenAnchors(it, frozen) },
            bulkUpdate = { conversationRepo.updateFrozenAnchorsForAssistant(assistantId, frozen) },
        )
    }

    /** 仅固化当前会话，返回写入的锚点条数。 */
    suspend fun freezeAnchorsForConversation(conversationId: Uuid, assistantId: Uuid): Int {
        if (sessions.currentConversation(conversationId).groupChat != null) return 0
        val assistant = settingsStore.settingsFlow.first().getAssistantById(assistantId) ?: return 0
        if (assistant.memoryMode == MemoryMode.FILES) {
            val storeId = assistant.memoryId()
            val ids = fileAnchorIds(memoryFiles.list(storeId))
            val frozen = fileAnchorSnapshot(storeId, ids)
            sessions.updateMetadata(
                conversationId = conversationId,
                update = { it.copy(frozenFileAnchors = frozen) },
                persist = { conversationRepo.updateConversationFrozenFileAnchors(conversationId, frozen) },
            )
            return ids.size
        }
        val ids = anchorIdsOf(memoryRepository.loadMemoriesForAssistant(assistant))
        val frozen = ids.joinToString(",")
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(frozenAnchors = frozen) },
            persist = { conversationRepo.updateConversationFrozenAnchors(conversationId, frozen) },
        )
        return ids.size
    }
}

/**
 * 遍历调用方提供的实时视图。先在各会话的元数据锁内更新内存并写单列，再覆盖未加载的会话。
 * 若顺序颠倒，活跃会话的后续整对象保存可能把旧快照写回数据库。
 */
internal suspend fun refreshAnchorSnapshots(
    assistantId: Uuid,
    active: Map<Uuid, ConversationSession>,
    update: (Conversation) -> Conversation,
    persist: suspend (Uuid) -> Unit,
    bulkUpdate: suspend () -> Int,
): Int {
    active.forEach { (conversationId, session) ->
        if (session.state.value.assistantId != assistantId) return@forEach
        session.updateMetadata(
            update = update,
            persist = { persist(conversationId) },
        )
    }
    return bulkUpdate()
}
