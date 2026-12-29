package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.files.GroupWorkspaceManager
import app.androidrik.rikkahub.data.files.LinuxImageCatalogEntry
import app.androidrik.rikkahub.data.files.LinuxImageState
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupFileEntry
import app.androidrik.rikkahub.data.model.GroupFileSnapshot
import app.androidrik.rikkahub.data.model.GroupMcpGrant
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupMemoryEntry
import app.androidrik.rikkahub.data.model.GroupSkillGrant
import app.androidrik.rikkahub.data.model.GroupToolCapability
import app.androidrik.rikkahub.data.model.GroupWorkspacePermission
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.availableGroupMcpTools
import app.androidrik.rikkahub.data.model.duplicateSanitized
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.groupPublicSources
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.model.toolsFor
import java.io.InputStream
import java.io.OutputStream
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface GroupChatStrings {
    val deleteBusyCompressing: String
    val deleteNotGroup: String
}

internal interface GroupConversationPersistence {
    suspend fun insertConversation(conversation: Conversation)
    suspend fun getConversationById(conversationId: Uuid): Conversation?
    suspend fun existsConversationById(conversationId: Uuid): Boolean
    suspend fun updateUpstreamConfig(conversationId: Uuid, upstreamConfig: UpstreamConversationConfig?)
    suspend fun updateUpstreamConfigAndTitle(
        conversationId: Uuid,
        upstreamConfig: UpstreamConversationConfig?,
        titleToPersist: String?,
    )
    suspend fun updateUpstreamConfigAndMemoryDisabled(
        conversationId: Uuid,
        upstreamConfig: UpstreamConversationConfig?,
        memoryDisabled: Boolean,
    )
    suspend fun deleteConversation(conversation: Conversation, deleteFiles: Boolean)
}

internal interface GroupDeletionHooks {
    suspend fun cancelAndJoinPreCompress(conversationId: Uuid)
    suspend fun stopGenerationWithoutPersist(session: ConversationSession)
    fun cleanupQueuedAttachments(message: QueuedMessage)
}

/**
 * 群聊配置、权限、公开记忆、工作区/镜像及安全删除业务管理器（第四轮 P11b 从 [ChatService] 拆出）。
 */
internal class GroupChatManager(
    private val awaitSettings: suspend () -> Settings,
    private val currentSettings: () -> Settings,
    private val conversations: ChatSessionStore,
    private val persistence: GroupConversationPersistence,
    private val deletionHooks: GroupDeletionHooks,
    private val workspaceManager: GroupWorkspaceManager,
    private val strings: GroupChatStrings,
    private val manualCompressRegistry: ManualCompressionRegistry,
    private val auxJobs: AuxJobRegistry,
    private val errorReporter: ChatErrorReporter,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun createGroupConversation(title: String, memberIds: List<Uuid>): Uuid {
        val settings = awaitSettings()
        val members = memberIds.map { id ->
            val member = requireNotNull(settings.getAssistantById(id)) { "群成员已删除，请重新选择" }
            GroupChatMember(id, member.name.ifBlank { "未命名助手" })
        }
        return createGroupConversation(title, GroupChatConfig(members))
    }

    suspend fun createGroupConversation(title: String, config: GroupChatConfig): Uuid {
        val settings = awaitSettings()
        val sanitized = config.duplicateSanitized(settings.assistants)
        val conversation = Conversation.ofId(Uuid.random(), sanitized.members.first().assistantId, newConversation = true).copy(
            title = title.trim().ifBlank { "群聊 · ${sanitized.members.joinToString("、") { it.name }}" },
            memoryDisabled = true,
            upstreamConfig = UpstreamConversationConfig(groupChat = sanitized),
        )
        persistence.insertConversation(conversation)
        conversations.putConversation(conversation.id, conversation)
        return conversation.id
    }

    /** 复制群聊（空白历史 + 剥离所有敏感授权，仅保留有效成员与安全参数覆盖）。 */
    suspend fun duplicateGroupConversation(sourceId: Uuid): Uuid {
        val settings = awaitSettings()
        val source = conversations.sessionOrNull(sourceId)?.state?.value
            ?: persistence.getConversationById(sourceId)
            ?: throw IllegalArgumentException("群聊已删除或不存在")
        val sourceGroup = requireNotNull(source.groupChat) { "仅支持复制群聊会话" }
        val sanitized = sourceGroup.duplicateSanitized(settings.assistants)
        val baseTitle = source.title.trim().ifBlank {
            "群聊 · ${sanitized.members.joinToString("、") { it.name }}"
        }
        val conversation = Conversation.ofId(Uuid.random(), sanitized.members.first().assistantId, newConversation = true).copy(
            title = "$baseTitle（副本）",
            memoryDisabled = true,
            upstreamConfig = UpstreamConversationConfig(groupChat = sanitized),
        )
        persistence.insertConversation(conversation)
        conversations.putConversation(conversation.id, conversation)
        return conversation.id
    }

    suspend fun updateGroupChat(conversationId: Uuid, config: GroupChatConfig, title: String? = null) {
        val session = conversations.getOrCreateSession(conversationId)
        require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请先停止生成并处理待发消息" }
        val settings = awaitSettings()
        require(config.members.all { settings.getAssistantById(it.assistantId) != null }) { "请先移除已删除的助手" }
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请先停止生成并处理待发消息" }
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val existing = requireNotNull(current.groupChat) { "请新建空白群聊，不会直接共享私聊历史" }
                // Roster controls do not own parameter fields; a stale frame must not undo a just-saved override.
                val roster = existing.withMembers(config.members.map { member ->
                    existing.members.find { it.assistantId == member.assistantId }?.let {
                        member.copy(
                            overrides = it.overrides,
                            allowedTools = it.allowedTools,
                            mcpGrants = it.mcpGrants,
                            skillGrants = it.skillGrants,
                            workspacePermissions = it.workspacePermissions,
                        )
                    } ?: member.copy(
                        allowedTools = emptySet(),
                        mcpGrants = emptySet(),
                        skillGrants = emptySet(),
                        workspacePermissions = emptySet(),
                    )
                }).copy(
                    selectedSpeakerId = config.selectedSpeakerId,
                    replyMode = config.replyMode,
                    replyOrder = config.replyOrder,
                    discussion = config.discussion,
                )
                current.copy(
                    upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = roster),
                    title = title?.trim()?.takeIf { it.isNotBlank() } ?: current.title,
                )
            },
            persist = { updated ->
                persistence.updateUpstreamConfigAndTitle(
                    conversationId = conversationId,
                    upstreamConfig = updated.upstreamConfig,
                    titleToPersist = if (title != null) updated.title else null,
                )
            },
        )
    }

    /**
     * 删除群聊：先校验未处于手动压缩中与群聊类型，再撤空并暂停待发队列、取消辅助任务、
     * 停止在途生成/讨论（不回写中断内容）、执行仓库级删除，最后清空内存会话节点并回收队列附件。
     */
    suspend fun deleteGroupConversation(conversationId: Uuid) =
        deleteConversation(conversationId, expectGroup = true)

    /** IM 首页允许直接删除仍在生成的私聊，必须同样串行化发送、停止和落库。 */
    suspend fun deleteDirectConversation(conversationId: Uuid) =
        deleteConversation(conversationId, expectGroup = false)

    private suspend fun deleteConversation(conversationId: Uuid, expectGroup: Boolean) {
        // Even a cold chat needs a shared lock if a send starts while the repository is loading.
        val session = conversations.getOrCreateSession(conversationId)
        session.withRefSuspend {
            session.immediateSendMutex.withLock {
                if (session.deleting || conversations.sessionOrNull(conversationId) !== session) return
                deleteConversationLocked(session, expectGroup)
            }
        }
        conversations.removeSession(conversationId)
    }

    private suspend fun deleteConversationLocked(session: ConversationSession, expectGroup: Boolean) {
        fun checkKind(conversation: Conversation) {
            require((conversation.groupChat != null) == expectGroup) {
                if (expectGroup) strings.deleteNotGroup else "会话类型已变更，请刷新后重试"
            }
        }
        val conversationId = session.id
        require(!manualCompressRegistry.isActive(conversationId)) {
            strings.deleteBusyCompressing
        }
        val existing = persistence.getConversationById(conversationId)
        if (existing != null) {
            checkKind(existing)
        } else {
            val inMemory = session.state.value
            if (inMemory.messageNodes.isNotEmpty() || inMemory.groupChat != null) checkKind(inMemory)
        }
        auxJobs.cancelAll(conversationId)
        synchronized(session) { session.deleting = true }
        try {
            deletionHooks.cancelAndJoinPreCompress(conversationId)
            val clearedQueue = drainSessionForDeletion(session)
            deletionHooks.stopGenerationWithoutPersist(session)
            val target = persistence.getConversationById(conversationId) ?: existing
            if (target != null) {
                checkKind(target)
                persistence.deleteConversation(target, deleteFiles = true)
            }
            resetDeletedSessionState(session, target?.assistantId ?: Uuid.random())
            clearedQueue.forEach(deletionHooks::cleanupQueuedAttachments)
            errorReporter.dismissByConversation(conversationId)
        } catch (failure: Throwable) {
            // 文件清理失败时，数据库可能已提交删除。只允许仍有记录的会话再次接收写入。
            val exists = withContext(NonCancellable) {
                runCatching { persistence.existsConversationById(conversationId) }
                    .onFailure { failure.addSuppressed(it) }.getOrNull()
            }
            if (exists == true) {
                synchronized(session) { session.deleting = false }
            } else if (exists == false) {
                resetDeletedSessionState(session, session.state.value.assistantId)
            }
            throw failure
        }
    }

    /** Field transform on latest metadata; never writes the sanitized runtime assistant to Settings. */
    suspend fun updateGroupMemberOverrides(
        conversationId: Uuid,
        memberId: Uuid,
        transform: (GroupMemberOverrides) -> GroupMemberOverrides,
    ) {
        val settings = awaitSettings()
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat) { "群聊已删除或不存在" }
                require(group.members.any { it.assistantId == memberId }) { "群成员已移除" }
                val updated = group.copy(members = group.members.map { member ->
                    if (member.assistantId == memberId) member.copy(overrides = transform(member.overrides)) else member
                })
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated)).also {
                    it.resolveGroupMember(settings, memberId)
                }
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    /** Group-owned settings never accept an assistant/global memory-store ID or a private capability object. */
    suspend fun updateGroupCapabilities(
        conversationId: Uuid,
        memoryEnabled: Boolean,
        allowed: Set<GroupToolCapability>,
        members: Map<Uuid, Set<GroupToolCapability>>,
    ) {
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
                val updated = group.copy(
                    memory = group.memory.copy(enabled = memoryEnabled),
                    allowedTools = allowed.toSet(),
                    members = group.members.map { it.copy(allowedTools = members[it.assistantId].orEmpty().toSet()) },
                )
                current.copy(
                    upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated),
                    memoryDisabled = if (memoryEnabled != group.memory.enabled) !memoryEnabled else current.memoryDisabled,
                )
            },
            persist = { updated ->
                persistence.updateUpstreamConfigAndMemoryDisabled(
                    conversationId = conversationId,
                    upstreamConfig = updated.upstreamConfig,
                    memoryDisabled = updated.memoryDisabled,
                )
            },
        )
    }

    suspend fun updateGroupMcpGrants(
        conversationId: Uuid,
        grants: Set<GroupMcpGrant>,
        members: Map<Uuid, Set<GroupMcpGrant>>,
    ) {
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
                val servers = currentSettings().mcpServers
                fun validate(added: Set<GroupMcpGrant>) {
                    require(added.all { availableGroupMcpTools(servers, setOf(it)).size == 1 }) {
                        "MCP 工具或服务已变化，请重新打开后授权"
                    }
                }
                validate(grants - group.mcpGrants)
                group.members.forEach { validate(members[it.assistantId].orEmpty() - it.mcpGrants) }
                val updated = group.copy(
                    mcpGrants = grants.toSet(),
                    members = group.members.map { it.copy(mcpGrants = members[it.assistantId].orEmpty().toSet()) },
                )
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated))
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    suspend fun updateGroupSkillGrants(
        conversationId: Uuid,
        grants: Set<GroupSkillGrant>,
        members: Map<Uuid, Set<GroupSkillGrant>>,
    ) {
        val requested = grants + members.values.flatten()
        require(requested.size <= 16 * 9) { "技能授权过多" }
        val available = requested.associateWith {
            try {
                workspaceManager.readGroupSkill(it.name)?.grant == it
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
                fun validate(added: Set<GroupSkillGrant>) {
                    require(added.all { available[it] == true }) { "技能缺失、过大或内容已变化，请重新授权" }
                }
                validate(grants - group.skillGrants)
                group.members.forEach { validate(members[it.assistantId].orEmpty() - it.skillGrants) }
                current.copy(
                    upstreamConfig = requireNotNull(current.upstreamConfig).copy(
                        groupChat = group.copy(
                            skillGrants = grants.toSet(),
                            members = group.members.map { it.copy(skillGrants = members[it.assistantId].orEmpty().toSet()) },
                        )
                    )
                )
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    suspend fun updateGroupWorkspacePermissions(
        conversationId: Uuid,
        enabled: Boolean,
        permissions: Set<GroupWorkspacePermission>,
        members: Map<Uuid, Set<GroupWorkspacePermission>>,
    ) {
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
                current.copy(
                    upstreamConfig = requireNotNull(current.upstreamConfig).copy(
                        groupChat = group.copy(
                            workspaceEnabled = enabled,
                            workspacePermissions = permissions.toSet(),
                            members = group.members.map {
                                it.copy(workspacePermissions = members[it.assistantId].orEmpty().toSet())
                            },
                        )
                    )
                )
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    private suspend fun requireGroupFileOwner(id: Uuid) {
        require(conversations.currentConversation(id).groupChat != null && persistence.existsConversationById(id)) { "群聊不存在" }
    }

    suspend fun groupLinuxImages(): List<LinuxImageState> = workspaceManager.listLinuxImages()

    suspend fun installGroupLinuxImage(input: InputStream): LinuxImageCatalogEntry =
        workspaceManager.installLinuxImage(input)

    suspend fun removeGroupLinuxImage(image: String) = workspaceManager.removeLinuxImage(image)

    suspend fun groupLinuxImageInfo(image: String): String = workspaceManager.readLinuxImageInfo(image)

    suspend fun selectGroupLinuxImage(conversationId: Uuid, image: String?) {
        if (image != null) workspaceManager.ensureLinuxImageInstalled(image)
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                val group = requireNotNull(current.groupChat)
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(linuxImageId = image)))
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

    suspend fun listGroupWorkspaceFiles(id: Uuid): List<GroupFileEntry> =
        workspaceManager.listFiles(id) { requireGroupFileOwner(id) }

    suspend fun readGroupWorkspaceFile(id: Uuid, path: String): GroupFileSnapshot =
        workspaceManager.readFile(id, path) { requireGroupFileOwner(id) }

    suspend fun writeGroupWorkspaceFile(
        id: Uuid,
        path: String,
        content: String?,
        expected: String?,
    ): GroupFileEntry? = workspaceManager.writeFile(id, path, content, expected) { requireGroupFileOwner(id) }

    suspend fun exportGroupWorkspace(id: Uuid, output: OutputStream) =
        workspaceManager.exportWorkspace(id, output) { requireGroupFileOwner(id) }

    suspend fun changeGroupMemory(
        conversationId: Uuid,
        change: GroupMemoryChange,
        actor: GroupChatContext? = null,
    ): GroupMemoryEntry? {
        var result: GroupMemoryEntry? = null
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                if (actor != null) {
                    val write = GroupToolCapability.MEMORY_WRITE
                    require(actor.conversationId == current.id && group.memory.enabled && actor.publicMemory.enabled && !current.memoryDisabled)
                    require(write in actor.allowedTools && write in group.toolsFor(actor.speaker.assistantId)) { "群记忆写入权限已撤销" }
                    require(currentSettings().getAssistantById(actor.speaker.assistantId) != null) { "记忆写入成员已删除" }
                    require(change.content == null || change.sourceMessageIds.isNotEmpty()) { "必须引用本群公开来源" }
                }
                val currentSources = current.groupPublicSources()
                val sources = change.sourceMessageIds.distinct().map { id ->
                    val evidence = actor?.let { it.writeEvidence ?: it.publicSources }
                    if (actor != null) require(evidence.orEmpty().any { it.messageId == id }) { "来源不在本轮公开索引中" }
                    val source = requireNotNull(currentSources.find { it.messageId == id }
                        ?: if (actor == null) group.memory.entries.find { it.id == change.id }?.sources?.find { it.messageId == id } else null) {
                        "来源已不在本群当前分支，请重新提取"
                    }
                    if (actor != null) require(source == evidence.orEmpty().find { it.messageId == id }) { "公开来源已变化，请重新提取后审批" }
                    source
                }
                val bank = group.memory.change(
                    change.id,
                    change.content,
                    change.expectedRevision,
                    sources,
                    actor?.speaker?.assistantId,
                    actor?.speaker?.name ?: "用户",
                    clockMs(),
                )
                result = if (change.content != null) bank.entries.last() else null
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(memory = bank)))
            },
            persist = { updated -> persistence.updateUpstreamConfig(conversationId, updated.upstreamConfig) },
        )
        return result
    }

    suspend fun restoreGroupMemory(conversationId: Uuid, eventId: Uuid, expectedCurrentRevision: Long?) {
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val group = requireNotNull(current.groupChat)
                current.copy(
                    upstreamConfig = requireNotNull(current.upstreamConfig).copy(
                        groupChat = group.copy(
                            memory = group.memory.restore(eventId, expectedCurrentRevision, clockMs()),
                        )
                    )
                )
            },
            persist = { updated -> persistence.updateUpstreamConfig(conversationId, updated.upstreamConfig) },
        )
    }

    /** Selection can change for the next send while the active/queued rounds retain their frozen plans. */
    suspend fun updateGroupReplySelection(conversationId: Uuid, selection: GroupChatConfig) {
        conversations.updateMetadata(
            conversationId,
            update = { current ->
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val latest = requireNotNull(current.groupChat) { "群聊已删除或不存在" }
                // Deliberately copy no roster or member parameters from the UI snapshot.
                val updated = latest.copy(
                    selectedSpeakerId = selection.selectedSpeakerId,
                    replyMode = selection.replyMode,
                    replyOrder = selection.replyOrder.toList(),
                    discussion = selection.discussion,
                )
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated))
            },
            persist = { persistence.updateUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }
}
