package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.ConversationRepository
import kotlin.uuid.Uuid

/**
 * 只投影本次编辑的字段。会话锁内的最新值由 [ChatSessionStore.updateMetadata] 提供，
 * 持久化回调不能用整行保存覆盖流式消息。系统提示词的强制建行分支仍由 ChatService 处理。
 */
internal class ConversationMetadataEditor(
    private val sessions: ChatSessionStore,
    private val conversationRepo: ConversationRepository,
) {
    suspend fun setConversationWorkspaceCwd(conversationId: Uuid, cwd: String?) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(workspaceCwd = cwd) },
            persist = { conversationRepo.updateConversationWorkspaceCwd(conversationId, it.workspaceCwd) },
        )
    }

    suspend fun updateConversationUpstreamConfig(
        conversationId: Uuid,
        update: (UpstreamConversationConfig) -> UpstreamConversationConfig,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { current -> current.copy(upstreamConfig = current.upstreamConfig?.let(update)) },
            persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    suspend fun setConversationGoal(conversationId: Uuid, goal: String?) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(goal = goal) },
            persist = { conversationRepo.updateConversationGoal(it) },
        )
    }

    suspend fun togglePinStatus(conversationId: Uuid) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updateConversationPinStatus(conversationId, it.isPinned) },
        )
    }

    suspend fun setConversationTitle(conversationId: Uuid, title: String) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, it.title) },
        )
    }

    suspend fun setConversationInjections(
        conversationId: Uuid,
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(modeInjectionIds = modeInjectionIds, lorebookIds = lorebookIds) },
            persist = {
                conversationRepo.updateConversationInjections(
                    conversationId = conversationId,
                    modeInjectionIds = it.modeInjectionIds,
                    lorebookIds = it.lorebookIds,
                )
            },
        )
    }

    suspend fun setConversationMemoryDisabled(conversationId: Uuid, disabled: Boolean) {
        if (sessions.currentConversation(conversationId).groupChat?.memory?.enabled == false && !disabled) return
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(memoryDisabled = disabled) },
            persist = { conversationRepo.updateConversationMemoryDisabled(conversationId, disabled) },
        )
    }

    suspend fun setConversationHidden(conversationId: Uuid, hidden: Boolean) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(hidden = hidden) },
            persist = { conversationRepo.updateConversationHidden(conversationId, hidden) },
        )
    }

    suspend fun setConversationExportDisplayConfig(
        conversationId: Uuid,
        config: ExportDisplayConfig?,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(exportDisplayConfig = config) },
            persist = { conversationRepo.updateConversationExportDisplayConfig(conversationId, config) },
        )
    }

    suspend fun setConversationExportDisplayOverrides(
        conversationId: Uuid,
        overrides: Map<String, ExportDisplayConfig>,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(exportDisplayOverrides = overrides) },
            persist = { conversationRepo.updateConversationExportDisplayOverrides(conversationId, overrides) },
        )
    }

    suspend fun setConversationSessionOverrides(
        conversationId: Uuid,
        overrides: app.androidrik.rikkahub.data.model.SessionOverrides?,
    ) {
        val normalized = overrides?.normalized()
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(sessionOverrides = normalized) },
            persist = { conversationRepo.updateConversationSessionOverrides(conversationId, normalized) },
        )
    }

    suspend fun updateConversationSessionOverrides(
        conversationId: Uuid,
        transform: (app.androidrik.rikkahub.data.model.SessionOverrides) -> app.androidrik.rikkahub.data.model.SessionOverrides,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { current ->
                if (current.groupChat != null) current
                else current.copy(
                    sessionOverrides = transform(
                        current.sessionOverrides ?: app.androidrik.rikkahub.data.model.SessionOverrides(),
                    ).normalized(),
                )
            },
            persist = { updated ->
                if (updated.groupChat == null) {
                    conversationRepo.updateConversationSessionOverrides(conversationId, updated.sessionOverrides)
                }
            },
        )
    }

    suspend fun setConversationPermissionMode(
        conversationId: Uuid,
        mode: app.androidrik.rikkahub.data.model.SessionPermissionMode,
    ) {
        sessions.updateMetadata(
            conversationId = conversationId,
            update = { it.copy(permissionMode = mode) },
            persist = { conversationRepo.updateConversationPermissionMode(conversationId, mode) },
        )
    }
}
