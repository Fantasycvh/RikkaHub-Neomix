package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.FolderRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first

internal interface ConversationOrganizationStore {
    suspend fun assistantExists(id: Uuid): Boolean
    suspend fun getConversationById(id: Uuid): Conversation?
    suspend fun updateConversationAssistant(id: Uuid, assistantId: Uuid)
    suspend fun clearFrozenAnchors(id: Uuid)
    suspend fun updateConversationFolderId(id: Uuid, folderId: Uuid?)
    suspend fun deleteFolder(id: Uuid)
    fun folderResolver(targetAssistantId: Uuid): FolderFollowResolver
}

internal class RepositoryConversationOrganizationStore(
    private val settingsStore: SettingsStore,
    private val conversations: ConversationRepository,
    private val folders: FolderRepository,
) : ConversationOrganizationStore {
    override suspend fun assistantExists(id: Uuid) =
        settingsStore.settingsFlow.first().assistants.any { it.id == id }

    override suspend fun getConversationById(id: Uuid) = conversations.getConversationById(id)

    override suspend fun updateConversationAssistant(id: Uuid, assistantId: Uuid) =
        conversations.updateConversationAssistant(id, assistantId)

    override suspend fun clearFrozenAnchors(id: Uuid) =
        conversations.updateConversationFrozenAnchors(id, null)

    override suspend fun updateConversationFolderId(id: Uuid, folderId: Uuid?) =
        conversations.updateConversationFolderId(id, folderId)

    override suspend fun deleteFolder(id: Uuid) = folders.deleteFolder(id)

    override fun folderResolver(targetAssistantId: Uuid) = FolderFollowResolver(
        loadSourceFolder = folders::getFolderById,
        findTargetByName = { name ->
            folders.getFoldersOfAssistant(targetAssistantId).first().find { it.name == name }?.id
        },
        createTargetFolder = { name -> folders.createFolder(targetAssistantId, name).id },
    )
}

internal class ConversationOrganizer(
    private val sessions: ChatSessionStore,
    private val store: ConversationOrganizationStore,
) {
    /**
     * 把会话（单条或批量）移动到另一个助手。
     *
     * 文件夹跟随（设计稿 `design-conversation-batch-assistant-migration.md` D1）：文件夹隶属助手，
     * folderId 不能跨助手字面保留（会话会在新助手抽屉里不可见），也不能一刀切清空（丢组织）。
     * 解析出目标 folderId 后走 [moveConversationToFolder] 落库——它同时同步活跃 session 的
     * 内存 folderId，防止后续整对象保存把旧值覆盖回去。
     *
     * 逐条走 [ChatSessionStore.updateMetadata] 原语（活跃 session 在途内容不丢），不打包整批事务；
     * 已属于目标助手的会话整条跳过（D3）；冻结锚点照旧清空（D4，跨助手串味防回归）。
     */
    suspend fun moveConversationsToAssistant(
        ids: Collection<Uuid>,
        targetAssistantId: Uuid,
    ): AssistantMoveResult {
        // 迁移写库必须显式失败：getAssistantById 的「回落首个助手」在这里等于把会话迁错人
        if (!store.assistantExists(targetAssistantId)) {
            return AssistantMoveResult(moved = 0, skipped = ids.size)
        }
        val resolver = store.folderResolver(targetAssistantId)
        var moved = 0
        var skipped = 0
        for (id in ids) {
            val current = store.getConversationById(id)
            if (current == null || current.groupChat != null || current.assistantId == targetAssistantId) {
                skipped++
                continue
            }
            sessions.updateMetadata(
                conversationId = id,
                // 换助手 ⇒ 锚点来源换了人：一并清空冻结快照，下一次生成按**新助手**的锚点重新冻结。
                // 不清空就会把上一个助手的锚点继续当成本会话的「既定事实」（跨助手串味）。
                update = { it.copy(assistantId = targetAssistantId, frozenAnchors = null, frozenFileAnchors = null) },
                persist = { store.updateConversationAssistant(id, it.assistantId) },
            )
            // 冻结快照单独清（同一原语：内存态上面已置 null，库侧单列补齐）
            store.clearFrozenAnchors(id)
            moveConversationToFolder(id, resolver.resolve(current.folderId))
            moved++
        }
        return AssistantMoveResult(moved = moved, skipped = skipped)
    }

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) {
        moveConversationsToAssistant(listOf(conversationId), assistantId)
    }

    /**
     * 移动会话到文件夹（folderId 为 null 表示移出到未归类）。
     *
     * 若该会话当前有活跃 session（正在查看或后台生成），先同步内存态再落库：
     * 否则仅改数据库 folder_id，而内存里那份 Conversation 仍是旧 folderId，
     * 后续任意 saveConversation(id, state.value) 会用整对象把 folder_id 覆盖回旧值，导致移动丢失。
     * 先改内存可确保这段窗口内的整对象保存也带上新 folderId。
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        val current = sessions.sessionOrNull(conversationId)?.state?.value ?: store.getConversationById(conversationId)
        require(current?.groupChat == null) { "请在独立群聊列表中管理群聊" }
        if (sessions.sessionOrNull(conversationId) != null) {
            sessions.updateConversationState(conversationId) { it.copy(folderId = folderId) }
        }
        store.updateConversationFolderId(conversationId, folderId)
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid, active: Collection<ConversationSession>): Boolean {
        return active.any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     *
     * 先把内存中归属该文件夹的活跃 session folderId 置空，再删库：
     * 否则 clearFolder 只改了数据库，而活跃 session 内存态仍指向该文件夹，
     * 后续整对象保存会写回一个已被删除的 folder_id，导致会话在列表中悬空。
     */
    suspend fun deleteFolder(folderId: Uuid, active: Collection<ConversationSession>) {
        active
            .filter { it.state.value.folderId == folderId }
            .forEach { sessions.updateConversationState(it.id) { c -> c.copy(folderId = null) } }
        store.deleteFolder(folderId)
    }
}
