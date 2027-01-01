package app.androidrik.rikkahub.ui.pages.chat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isEmptyInputMessage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.deleteGroupTemplate
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.renameGroupTemplate
import app.androidrik.rikkahub.data.datastore.saveGroupTemplate
import app.androidrik.rikkahub.data.draft.ChatDraft
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.draft.ConversationDraftEvent
import app.androidrik.rikkahub.data.draft.localDraftFileExists
import app.androidrik.rikkahub.utils.DEFAULT_CONTEXT_LENGTH
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.ai.compression.groupInputLimit
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.forGroupChat
import app.androidrik.rikkahub.data.model.resolveMember
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.model.captureParameters
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupModelOverride
import app.androidrik.rikkahub.data.model.GroupReasoningOverride
import kotlinx.coroutines.async
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.NodeTreeInfo
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.NodeFavoriteTarget
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.DraftIndexResult
import app.androidrik.rikkahub.data.repository.FavoriteRepository
import app.androidrik.rikkahub.service.AssistantMoveResult
import app.androidrik.rikkahub.service.ChatError
import app.androidrik.rikkahub.service.matches
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.CompressionEvent
import app.androidrik.rikkahub.service.InterruptReason
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.PromptInspection
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import app.androidrik.rikkahub.service.ManualCompressionParams
import app.androidrik.rikkahub.ui.components.ui.normalizeUserNicknameInput
import app.androidrik.rikkahub.ui.pages.promptinspect.buildPromptInspectionLabels
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.service.QueuedMessage
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.ui.hooks.readBooleanPreference
import app.androidrik.rikkahub.ui.hooks.writeStringPreference
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatVM"

internal fun Conversation.effectiveAssistant(settings: Settings): Assistant {
    val group = groupChat
    val base = settings.getAssistantById(group?.selectedSpeakerId ?: assistantId) ?: if (group != null) Assistant(id = group.selectedSpeakerId, name = "已删除的群成员") else settings.getCurrentAssistant()
    if (group != null) return runCatching { resolveGroupMember(settings).assistant }.getOrElse {
        val parameters = group.captureParameters(settings, group.selectedSpeakerId)
        base.copy(chatModelId = parameters.modelId, reasoningLevel = parameters.reasoningLevel,
            reasoningPresetId = parameters.reasoningPresetId, temperature = parameters.temperature,
            topP = parameters.topP, maxTokens = parameters.maxTokens)
            .forGroupChat(GroupChatContext(group.members.first { it.assistantId == group.selectedSpeakerId }, group.members))
    }
    return upstreamConfig?.applyTo(base) ?: base
}

/** Apply only intentional edits; an empty/false/null frozen field is never an inheritance marker. */
internal fun UpstreamConversationConfig.withAssistantChanges(old: Assistant, new: Assistant) = copy(
    chatModelId = if (old.chatModelId != new.chatModelId) new.chatModelId else chatModelId,
    reasoningLevel = if (old.reasoningLevel != new.reasoningLevel) new.reasoningLevel else reasoningLevel,
    reasoningPresetId = if (old.reasoningPresetId != new.reasoningPresetId) new.reasoningPresetId else reasoningPresetId,
    enableWebSearch = if (old.enableWebSearch != new.enableWebSearch) new.enableWebSearch else enableWebSearch,
    mcpServers = if (old.mcpServers != new.mcpServers) new.mcpServers else mcpServers,
    workspaceId = if (old.workspaceId != new.workspaceId) new.workspaceId else workspaceId,
    extraWorkspaceIds = if (old.extraWorkspaceIds != new.extraWorkspaceIds) new.extraWorkspaceIds else extraWorkspaceIds,
    enabledSkills = if (old.enabledSkills != new.enabledSkills) new.enabledSkills else enabledSkills,
)

internal fun shouldCleanupEmptyImDraftPlaceholder(
    imMode: Boolean,
    skipDraftFlush: Boolean,
    draftRestored: Boolean,
    draftIsEmpty: Boolean,
    draftConversationIndexed: Boolean,
    isGroupChat: Boolean,
    hasMessages: Boolean,
    hasActiveJob: Boolean,
): Boolean = imMode &&
    !skipDraftFlush &&
    draftRestored &&
    draftIsEmpty &&
    draftConversationIndexed &&
    !isGroupChat &&
    !hasMessages &&
    !hasActiveJob

class ChatVM(
    id: String,
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val filesManager: FilesManager,
    private val favoriteRepository: FavoriteRepository,
    private val chatDraftStore: ChatDraftStore,
    private val appScope: AppScope,
    private val assistantId: String? = null,
) : ViewModel() {
    private val _conversationId: Uuid = Uuid.parse(id)
    val conversation: StateFlow<Conversation> = chatService.getConversationFlow(_conversationId)
    val draftConversationIds: StateFlow<Set<Uuid>> = chatDraftStore.draftConversationIds
    var chatListInitialized by mutableStateOf(false) // 聊天列表是否已经滚动到底部

    suspend fun createGroup(title: String, config: GroupChatConfig): Uuid = appScope.async {
        chatService.createGroupConversation(title, config)
    }.await()
    suspend fun duplicateCurrentGroup(): Uuid = appScope.async {
        chatService.duplicateGroupConversation(_conversationId)
    }.await()
    suspend fun saveGroupTemplate(name: String, config: GroupChatConfig) = appScope.async {
        settingsStore.saveGroupTemplate(name, config)
    }.await()
    suspend fun renameGroupTemplate(templateId: Uuid, newName: String) = appScope.async {
        settingsStore.renameGroupTemplate(templateId, newName)
    }.await()
    suspend fun deleteGroupTemplate(templateId: Uuid) = appScope.async {
        settingsStore.deleteGroupTemplate(templateId)
    }.await()
    suspend fun updateGroup(config: GroupChatConfig, title: String? = null) = chatService.updateGroupChat(_conversationId, config, title)
    fun finalizeDeletedCurrentConversation() {
        skipDraftFlush = true
        lastSyncedDraft = ChatDraft()
        inputState.clearInput()
        chatDraftStore.remove(_conversationId)
    }
    suspend fun deleteCurrentGroup() {
        skipDraftFlush = true
        try {
            appScope.async { chatService.deleteGroupConversation(_conversationId) }.await()
            lastSyncedDraft = ChatDraft()
            inputState.clearInput()
            chatDraftStore.remove(_conversationId)
        } catch (e: Throwable) {
            skipDraftFlush = false
            throw e
        }
    }
    suspend fun updateGroupReplySelection(config: GroupChatConfig) = appScope.async {
        chatService.updateGroupReplySelection(_conversationId, config)
    }.await()
    fun requestGroupReply(id: Uuid) = chatService.requestGroupReply(_conversationId, id)

    suspend fun saveGroupCapabilities(memory: Boolean, allowed: Set<app.androidrik.rikkahub.data.model.GroupToolCapability>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupToolCapability>>) = appScope.async {
        chatService.updateGroupCapabilities(_conversationId, memory, allowed, members)
    }.await()

    suspend fun saveGroupMcpGrants(grants: Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>>) = appScope.async {
        chatService.updateGroupMcpGrants(_conversationId, grants, members)
    }.await()

    suspend fun saveGroupSkillGrants(grants: Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>>) = appScope.async {
        chatService.updateGroupSkillGrants(_conversationId, grants, members)
    }.await()

    suspend fun saveGroupWorkspacePermissions(enabled: Boolean, permissions: Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>>) = appScope.async {
        chatService.updateGroupWorkspacePermissions(_conversationId, enabled, permissions, members)
    }.await()
    suspend fun listGroupWorkspaceFiles() = chatService.listGroupWorkspaceFiles(_conversationId)
    suspend fun groupLinuxImages() = chatService.groupLinuxImages()
    suspend fun installGroupLinuxImage(input: java.io.InputStream) = chatService.installGroupLinuxImage(input)
    suspend fun removeGroupLinuxImage(image: String) = chatService.removeGroupLinuxImage(image)
    suspend fun groupLinuxImageInfo(image: String) = chatService.groupLinuxImageInfo(image)
    suspend fun selectGroupLinuxImage(image: String?) = appScope.async {
        chatService.selectGroupLinuxImage(_conversationId, image)
    }.await()
    suspend fun readGroupWorkspaceFile(path: String) = chatService.readGroupWorkspaceFile(_conversationId, path)
    suspend fun writeGroupWorkspaceFile(path: String, content: String?, expected: String?) = appScope.async {
        chatService.writeGroupWorkspaceFile(_conversationId, path, content, expected)
    }.await()
    suspend fun exportGroupWorkspace(output: java.io.OutputStream) = appScope.async {
        chatService.exportGroupWorkspace(_conversationId, output)
    }.await()

    internal suspend fun changeGroupMemory(change: app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange) = appScope.async {
        chatService.changeGroupMemory(_conversationId, change)
    }.await()

    suspend fun restoreGroupMemory(id: Uuid, revision: Long?) = appScope.async {
        chatService.restoreGroupMemory(_conversationId, id, revision)
    }.await()

    suspend fun saveGroupMemberOverrides(id: Uuid, overrides: GroupMemberOverrides) = appScope.async {
        chatService.updateGroupMemberOverrides(_conversationId, id) { overrides }
    }.await()

    private fun editGroupMemberOverrides(id: Uuid, transform: (GroupMemberOverrides) -> GroupMemberOverrides): Job = appScope.launch {
        try { chatService.updateGroupMemberOverrides(_conversationId, id, transform) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { chatService.addError(failure, _conversationId, title = "本群参数更新失败") }
    }

    // 聊天输入状态 - 保存在 ViewModel 中避免 TransactionTooLargeException
    val inputState = ChatInputState()
    private val draftRestoreCompleted = CompletableDeferred<Unit>()
    private var draftRestored = false
    private var skipDraftFlush = false
    private var lastSyncedDraft: ChatDraft = ChatDraft()
    private val conversationInitialized = CompletableDeferred<Unit>()
    private var draftIndex = DraftIndexResult(indexed = false)
    private var draftIndexJob: Job? = null
    // Navigation payloads are applied once per ViewModel, including configuration changes.
    internal var initializedShareText: String? = null
    internal var initializedShareFiles: List<android.net.Uri>? = null

    // 异步任务 (从ChatService获取，响应式)
    val conversationJob: StateFlow<Job?> =
        chatService
            .getGenerationJobStateFlow(_conversationId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val processingStatus: StateFlow<String?> =
        chatService
            .getProcessingStatusFlow(_conversationId)

    internal val replyViewport = chatService.getReplyViewportFlow(_conversationId)

    val conversationJobs = chatService
        .getConversationJobs()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        // 添加对话引用
        chatService.addConversationReference(_conversationId)

        if (chatDraftStore.isLoaded) {
            chatDraftStore.getImmediate(_conversationId)?.let(::restoreDraftIntoInput)
            draftRestored = true
            draftRestoreCompleted.complete(Unit)
        }

        // 外部路径（如压栈进入历史记录页）删除当前会话时，清空栈底仍存活的输入态防幽灵残留
        viewModelScope.launch {
            chatDraftStore.conversationEvents.collect { event ->
                if (event.conversationId == _conversationId && !skipDraftFlush) {
                    when (event) {
                        is ConversationDraftEvent.Deleted -> {
                            lastSyncedDraft = ChatDraft()
                            inputState.clearInput()
                        }
                        is ConversationDraftEvent.Restored -> {
                            // 删除后用户若已开始新输入，不用撤销快照覆盖活跃编辑态。
                            if (inputState.toDraft().isEmpty) {
                                chatDraftStore.getImmediate(_conversationId)?.let(::restoreDraftIntoInput)
                                reconcileEditingTargetAfterLoad()
                            }
                        }
                    }
                }
            }
        }

        // 会话内删除消息 / 剪枝子树 / 重生成移除下游后，若当前编辑目标已消失则立即对账退出编辑态
        viewModelScope.launch {
            conversation.collect {
                if (draftRestored) {
                    reconcileEditingTargetAfterLoad()
                }
            }
        }

        // 初始化对话
        val initialization = appScope.launch {
            if (!draftRestored) {
                try {
                    val diskDraft = chatDraftStore.get(_conversationId)
                    if (diskDraft != null && inputState.toDraft().isEmpty) {
                        restoreDraftIntoInput(diskDraft)
                    }
                    draftRestored = true
                    val current = inputState.toDraft()
                    if (!current.isEmpty && !current.contentEquals(lastSyncedDraft)) {
                        lastSyncedDraft = current
                        chatDraftStore.save(_conversationId, current)
                    }
                } finally {
                    draftRestoreCompleted.complete(Unit)
                }
            }
            chatService.initializeConversation(
                conversationId = _conversationId,
                assistantId = assistantId?.let { runCatching { Uuid.parse(it) }.getOrNull() },
            )
            conversationInitialized.complete(Unit)
            ensureDraftConversationIndexed()
            reconcileEditingTargetAfterLoad()
        }
        initialization.invokeOnCompletion { error ->
            if (error != null) conversationInitialized.completeExceptionally(error)
        }
        viewModelScope.launch {
            initialization.join()
            if (initialization.isCancelled) return@launch
            // 初始化之后再预热：此时 settings/conversation 快照已稳定，预览 join 才对得上
            chatService.prewarmPromptTokenCounts(
                _conversationId,
                labels = app.androidrik.rikkahub.ui.pages.promptinspect.buildPromptInspectionLabels(context),
            )
        }

        // 记住对话ID, 方便下次启动恢复
        context.writeStringPreference("lastConversationId", _conversationId.toString())
    }

    suspend fun awaitDraftRestored() {
        draftRestoreCompleted.await()
    }

    private fun restoreDraftIntoInput(draft: ChatDraft) {
        inputState.restoreDraft(draft) { url ->
            localDraftFileExists(url, filesManager.getFilesDir())
        }
        val restored = inputState.toDraft()
        lastSyncedDraft = restored
        if (!restored.contentEquals(draft)) {
            chatDraftStore.save(_conversationId, restored)
        }
    }

    private fun reconcileEditingTargetAfterLoad() {
        val editingId = inputState.editingMessage ?: return
        val loadedConv = conversation.value
        if (loadedConv.newConversation || loadedConv.isSparse) return
        if (loadedConv.getMessageNodeByMessageId(editingId) == null) {
            inputState.reconcileDeletedEditingTarget()
            onInputDraftChanged(inputState.toDraft())
        }
    }

    fun onInputDraftChanged(draft: ChatDraft) {
        if (!draftRestored || skipDraftFlush) return
        if (draft.contentEquals(lastSyncedDraft)) return
        lastSyncedDraft = draft
        chatDraftStore.save(_conversationId, draft, immediate = draft.isEmpty)
        if (!draft.isEmpty) ensureDraftConversationIndexed()
    }

    private fun ensureDraftConversationIndexed() {
        if (draftIndex.indexed || skipDraftFlush || draftIndexJob?.isActive == true) return
        draftIndexJob = appScope.launch {
            conversationInitialized.await()
            if (!skipDraftFlush) {
                draftIndex = conversationRepo.indexDraftConversation(conversation.value)
            }
        }
    }

    fun flushInputDraftNow() {
        if (!draftRestored || skipDraftFlush) return
        val current = inputState.toDraft()
        lastSyncedDraft = current
        chatDraftStore.save(_conversationId, current, immediate = true)
        if (!current.isEmpty) ensureDraftConversationIndexed()
    }

    override fun onCleared() {
        flushInputDraftNow()
        val shouldCleanupPlaceholder = shouldCleanupEmptyImDraftPlaceholder(
            imMode = context.readBooleanPreference(IM_MODE_PREFERENCE, false),
            skipDraftFlush = skipDraftFlush,
            draftRestored = draftRestored,
            draftIsEmpty = inputState.toDraft().isEmpty,
            draftConversationIndexed = draftIndex.insertedPlaceholder != null || draftIndexJob?.isActive == true,
            isGroupChat = conversation.value.groupChat != null,
            hasMessages = conversation.value.messageNodes.isNotEmpty(),
            hasActiveJob = conversationJob.value != null,
        )
        if (shouldCleanupPlaceholder) {
            val targetId = _conversationId
            appScope.launch {
                draftIndexJob?.join()
                if (draftIndex.insertedPlaceholder == null || skipDraftFlush) return@launch
                if (chatService.getConversationJobs().first()[targetId] != null) return@launch
                conversationRepo.removeEmptyDraftPlaceholder(draftIndex)
            }
        }
        super.onCleared()
        // 移除对话引用
        chatService.removeConversationReference(_conversationId)
    }

    // 用户设置
    val settings: StateFlow<Settings> =
        settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings.dummy())

    // 网络搜索(每个助手独立)
    val enableWebSearch = combine(settings, conversation) { settings, conversation ->
        conversation.effectiveAssistant(settings).enableWebSearch
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // 与生成使用同一份会话配置（null 模型 id 仍跟随全局默认模型）。
    val currentChatModel = combine(settings, conversation) { settings, conversation ->
        if (conversation.groupChat != null) return@combine runCatching { conversation.resolveGroupMember(settings).model }.getOrNull()
        val assistant = conversation.effectiveAssistant(settings)
        settings.findModelById(assistant.chatModelId ?: settings.chatModelId)?.let { model ->
            conversation.upstreamConfig?.applyToModel(model) ?: model
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    // 错误状态：只显示本对话及全局无归属错误，其他对话的常驻压缩失败卡不串台（上游 26c320077）
    private val failureStore = conversationRepo.generationFailures
    private val failures = failureStore?.observe(_conversationId) ?: kotlinx.coroutines.flow.flowOf(emptyList())
    private val localFailure = combine(failures, conversation, conversationJob, processingStatus,
        chatService.getMessageQueueFlow(_conversationId)) { records, chat, job, processing, queue ->
        if (job != null) return@combine null
        val record = records.lastOrNull { it.matches(chat) } ?: return@combine null
        record.toFailureCard(context, processing == null && !queue.paused && queue.messages.isEmpty(),
            chatService::retryGenerationFailure)
    }
    val errors: StateFlow<List<ChatError>> = combine(chatService.errors, localFailure) { runtime, local ->
        runtime.filter { !it.representedLocally && it.isVisibleIn(_conversationId) } + listOfNotNull(local)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun dismissError(id: Uuid) {
        chatService.dismissError(id)
        appScope.launch { failureStore?.dismiss(_conversationId, id) }
    }

    fun clearAllErrors() {
        val visible = errors.value
        chatService.clearErrors(_conversationId)
        appScope.launch { visible.forEach { failureStore?.dismiss(_conversationId, it.id) } }
    }

    // 生成完成
    val generationDoneFlow: SharedFlow<Uuid> = chatService.generationDoneFlow

    // MCP管理器
    val mcpManager = chatService.mcpManager

    suspend fun claimConfigBoxHint(): Boolean {
        conversationInitialized.await()
        val display = settingsStore.awaitLoaded().displaySetting
        if (conversation.value.groupChat != null || !display.chatInputConfigBox || display.chatInputConfigBoxHintShown) return false
        var claimed = false
        settingsStore.update { current ->
            val latest = current.displaySetting
            claimed = latest.chatInputConfigBox && !latest.chatInputConfigBoxHintShown
            if (claimed) current.copy(displaySetting = latest.copy(chatInputConfigBoxHintShown = true)) else current
        }
        return claimed
    }

    fun dismissHubRingFirstRunHint() {
        appScope.launch {
            settingsStore.update { current ->
                val latest = current.displaySetting
                if (latest.hubRingFirstRunHintShown) current
                else current.copy(displaySetting = latest.copy(hubRingFirstRunHintShown = true))
            }
        }
    }

    fun selectSearchService(index: Int) = viewModelScope.launch {
        settingsStore.update { it.copy(searchServiceSelected = index) }
    }

    fun selectAssistant(id: Uuid) = viewModelScope.launch {
        settingsStore.update { it.copy(assistantId = id) }
    }

    // 更新设置
    fun updateSettings(newSettings: Settings): Job {
        return viewModelScope.launch {
            val oldSettings = settings.value
            // 检查用户头像是否有变化，如果有则删除旧头像
            checkUserAvatarDelete(oldSettings, newSettings)
            val assistantId = conversation.value.assistantId
            val oldAssistant = oldSettings.getAssistantById(assistantId) ?: oldSettings.getCurrentAssistant()
            val newAssistant = newSettings.getAssistantById(oldAssistant.id)
            if (newAssistant != null && newAssistant != oldAssistant) {
                // Only fields changed against the GLOBAL baseline are intentional settings edits.
                // Copying the entire assistant would thaw unrelated false/empty/null snapshot fields.
                chatService.updateConversationUpstreamConfig(_conversationId) { config ->
                    config.withAssistantChanges(oldAssistant, newAssistant)
                }
            }
            settingsStore.update(newSettings)
        }
    }

    fun updateUserProfile(
        nickname: String? = null,
        avatar: Avatar? = null,
    ) {
        appScope.launch {
            var staleAvatarUrl: String? = null
            settingsStore.update { current ->
                val display = current.displaySetting
                val nextNickname = nickname?.let(::normalizeUserNicknameInput) ?: display.userNickname
                val nextAvatar = avatar ?: display.userAvatar
                val oldAvatar = display.userAvatar
                staleAvatarUrl = if (avatar != null && oldAvatar is Avatar.Image && oldAvatar != avatar) {
                    oldAvatar.url
                } else {
                    null
                }
                current.copy(
                    displaySetting = display.copy(
                        userNickname = nextNickname,
                        userAvatar = nextAvatar,
                    ),
                )
            }
            staleAvatarUrl?.let { filesManager.deleteChatFiles(listOf(it.toUri())) }
        }
    }

    /** Controls render an effective assistant, so compare to that same baseline, not a stale global one. */
    fun updateAssistantControls(previous: Assistant, updated: Assistant): Job = viewModelScope.launch {
        if (conversation.value.groupChat != null) {
            editGroupMemberOverrides(updated.id) { it.copy(reasoning = GroupReasoningOverride(updated.reasoningLevel, updated.reasoningPresetId)) }.join()
            return@launch
        }
        val workspaceEdit = previous.workspaceId != updated.workspaceId || previous.extraWorkspaceIds != updated.extraWorkspaceIds
        if (conversation.value.upstreamConfig != null) {
            chatService.updateConversationUpstreamConfig(_conversationId) { config ->
                config.withAssistantChanges(previous, updated)
            }
            if (workspaceEdit) return@launch
            // Other controls (e.g. injection bindings) still belong to the global assistant.
            // Never leak the UI's effective frozen fields into that assistant as a side effect.
            settingsStore.update { settings ->
                settings.copy(assistants = settings.assistants.map { global ->
                    if (global.id == updated.id) updated.copy(
                        chatModelId = global.chatModelId,
                        reasoningLevel = global.reasoningLevel,
                        reasoningPresetId = global.reasoningPresetId,
                        enableWebSearch = global.enableWebSearch,
                        mcpServers = global.mcpServers,
                        workspaceId = global.workspaceId,
                        extraWorkspaceIds = global.extraWorkspaceIds,
                        enabledSkills = global.enabledSkills,
                    ) else global
                })
            }
        } else {
            settingsStore.update { settings ->
                settings.copy(assistants = settings.assistants.map {
                    when {
                        it.id != updated.id -> it
                        workspaceEdit -> it.copy(workspaceId = updated.workspaceId, extraWorkspaceIds = updated.extraWorkspaceIds)
                        else -> updated.copy(workspaceId = it.workspaceId, extraWorkspaceIds = it.extraWorkspaceIds)
                    }
                })
            }
        }
    }

    fun setBuiltInSearch(enabled: Boolean) = viewModelScope.launch {
        if (conversation.value.groupChat != null) return@launch
        chatService.updateConversationUpstreamConfig(_conversationId) { it.copy(builtInSearch = enabled) }
    }

    fun setWorkspaceCwd(cwd: String?) = viewModelScope.launch {
        chatService.setConversationWorkspaceCwd(_conversationId, cwd)
    }

    fun setConversationInjections(
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
    ) = viewModelScope.launch {
        chatService.setConversationInjections(_conversationId, modeInjectionIds, lorebookIds)
    }

    fun setConversationSystemPrompt(prompt: String?) = viewModelScope.launch {
        chatService.setConversationSystemPrompt(_conversationId, prompt)
    }

    // 检查用户头像删除
    private fun checkUserAvatarDelete(oldSettings: Settings, newSettings: Settings) {
        val oldAvatar = oldSettings.displaySetting.userAvatar
        val newAvatar = newSettings.displaySetting.userAvatar

        if (oldAvatar is Avatar.Image && oldAvatar != newAvatar) {
            filesManager.deleteChatFiles(listOf(oldAvatar.url.toUri()))
        }
    }

    // 设置聊天模型
    fun setChatModel(assistant: Assistant, model: Model) {
        if (conversation.value.groupChat != null) {
            editGroupMemberOverrides(assistant.id) { it.copy(model = GroupModelOverride(model.id)) }
            return
        }
        viewModelScope.launch {
            if (conversation.value.upstreamConfig != null && conversation.value.groupChat == null) {
                chatService.updateConversationUpstreamConfig(_conversationId) { it.copy(chatModelId = model.id) }
                return@launch
            }
            settingsStore.update { settings ->
                settings.copy(
                    assistants = settings.assistants.map {
                        if (it.id == assistant.id) {
                            it.copy(
                                chatModelId = model.id
                            )
                        } else {
                            it
                        }
                    })
            }
        }
    }

    /**
     * 处理消息发送
     *
     * @param content 消息内容
     * @param answer 是否触发消息生成，如果为false，则仅添加消息到消息列表中
     * @param annotations 随消息落库的注解（#1906 引用快照）；
     *   展开成请求文本由 QuoteTransformer 负责，这里只管携带
     */
    fun handleMessageSend(
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
    ) {
        if (content.isEmptyInputMessage()) return

        chatService.sendMessage(_conversationId, content, answer, annotations)
    }

    /**
     * **插队发送**：打断当前生成轮次，立刻发这条（用户 2026-10-13 拍板的语义）。
     *
     * 与 [handleMessageSend] 的区别只在「当前有轮次在跑」时才有意义：
     * 那边是排队等它跑完，这边是让当前轮次让路（半截落草稿、待审批工具默认拒绝）。
     * 没有东西可打断时自然退化成普通发送。
     *
     * [skipQuestion]：AI 反问（ask_user）待答时的跳过语义（design-ask-user-interrupt §3.1）
     * ——待审批工具收尾为 `skipped` 而非 `cancelled`，模型知道用户没答、该转向新消息。
     */
    fun handleMessageSendInterrupting(
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        skipQuestion: Boolean = false,
    ) {
        if (content.isEmptyInputMessage()) return

        chatService.sendInterrupting(
            _conversationId,
            content,
            answer,
            annotations,
            reason = if (skipQuestion) InterruptReason.SkippedQuestion else InterruptReason.QueueJumped,
        )
    }

    fun handleMessageSendRetainingTasks(content: List<UIMessagePart>, annotations: List<UIMessageAnnotation>) {
        chatService.sendRetainingTasks(_conversationId, content, annotations = annotations)
    }

    /** 轮中引导：当前生成中发出引导消息，在下一个安全步骤边界落为正式 USER 节点并继续生成。 */
    fun handleMessageSendSteering(
        content: List<UIMessagePart>,
        annotations: List<UIMessageAnnotation> = emptyList(),
    ) {
        if (content.isEmptyInputMessage()) return
        chatService.sendSteeringMessage(_conversationId, content, annotations = annotations)
    }

    fun setQueuedMessageSteer(messageId: Uuid, steer: Boolean) =
        chatService.setQueuedMessageSteer(_conversationId, messageId, steer)

    // ---- 消息队列（发送不打断生成：入队等当前轮次结束后自动派发） ----

    val messageQueue: StateFlow<MessageQueueState> = chatService.getMessageQueueFlow(_conversationId)

    val voiceSession = VoiceSessionController(viewModelScope, context::getString) {
        chatService.enqueueVoiceMessage(_conversationId, it)
    }

    fun removeQueuedMessage(messageId: Uuid) = chatService.removeQueuedMessage(_conversationId, messageId)

    fun beginEditQueuedMessage(messageId: Uuid): QueuedMessage? =
        chatService.beginEditQueuedMessage(_conversationId, messageId)

    fun finishEditQueuedMessage(
        messageId: Uuid,
        parts: List<UIMessagePart>?,
        annotations: List<UIMessageAnnotation>? = null,
    ) = chatService.finishEditQueuedMessage(_conversationId, messageId, parts, annotations)

    fun resumeMessageQueue() = chatService.resumeMessageQueue(_conversationId)

    /** 把某条待发消息置顶（下一条就发它）；只改顺序，不打断当前轮次。 */
    fun moveQueuedMessageToFront(messageId: Uuid) =
        chatService.moveQueuedMessageToFront(_conversationId, messageId)

    fun stopVoiceMode() = voiceSession.stop()

    fun handleMessageEdit(parts: List<UIMessagePart>, messageId: Uuid, keepFollowing: Boolean = true) {
        if (parts.isEmptyInputMessage()) return

        viewModelScope.launch {
            chatService.editMessage(_conversationId, messageId, parts, keepFollowing)
        }
    }

    fun updateMessageReasoning(messageId: Uuid, reasoningCreatedAt: kotlin.time.Instant, text: String) {
        viewModelScope.launch {
            chatService.updateMessageReasoning(_conversationId, messageId, reasoningCreatedAt, text)
        }
    }

    /** 历史 TikZ 转换回填结果：记录消息 id 与改动区间，供「撤销」在未被二次编辑时精确恢复。 */
    data class AppliedTikzBackfill(
        val nodeId: Uuid,
        val messageId: Uuid,
        val edit: app.androidrik.rikkahub.tikz.TikzCardConversion.BackfillEdit,
    )

    /**
     * 把 AI 新回复中的 html-card / svg 围栏原位写回历史 TikZ 所在位置。
     * 保留消息 id、模型来源、候选列表与 selectIndex，不新建候选分支也不触发重新生成。
     */
    suspend fun applyTikzBackfill(tikzCode: String, fence: String): AppliedTikzBackfill? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (chatService.isConversationGenerating(_conversationId)) return@withContext null
            if (conversation.value.isSparse) chatService.hydrateAll(_conversationId)
            if (chatService.isConversationGenerating(_conversationId)) return@withContext null
            val current = chatService.getConversationFlow(_conversationId).value

            for (node in current.messageNodes) {
                val targetIndex = node.messages.indexOfFirst { m ->
                    m.parts.filterIsInstance<app.androidrik.ai.ui.UIMessagePart.Text>().any { part ->
                        app.androidrik.rikkahub.tikz.TikzBlockLocator.findSpans(part.text)
                            .any { it.code.trim() == tikzCode.trim() }
                    }
                }
                if (targetIndex < 0) continue
                val targetMessage = node.messages[targetIndex]
                val edit = app.androidrik.rikkahub.tikz.TikzCardConversion
                    .replaceFirstInMessage(targetMessage, tikzCode, fence) ?: continue
                val newMessages = node.messages.toMutableList().apply { set(targetIndex, edit.message) }
                val updatedNode = node.copy(messages = newMessages)
                chatService.saveConversation(_conversationId, current.withReplacedNode(updatedNode), force = true)
                return@withContext AppliedTikzBackfill(node.id, targetMessage.id, edit)
            }
            null
        }

    suspend fun undoTikzBackfill(applied: AppliedTikzBackfill): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (chatService.isConversationGenerating(_conversationId)) return@withContext false
            if (conversation.value.isSparse) chatService.hydrateAll(_conversationId)
            val current = chatService.getConversationFlow(_conversationId).value
            val node = current.messageNodes.firstOrNull { it.id == applied.nodeId } ?: return@withContext false
            val index = node.messages.indexOfFirst { it.id == applied.messageId }
            if (index < 0) return@withContext false
            val restored = app.androidrik.rikkahub.tikz.TikzCardConversion
                .undoInMessage(node.messages[index], applied.edit) ?: return@withContext false
            val newMessages = node.messages.toMutableList().apply { set(index, restored) }
            chatService.saveConversation(
                _conversationId,
                current.withReplacedNode(node.copy(messages = newMessages)),
                force = true,
            )
            true
        }

    /** 手动压缩阶段进度（ChatService 状态提升，design-manual-compress-background §4.2）；
     *  页面按当前会话 id 过滤渲染提示条。未压缩时该会话无条目。 */
    val compressionStates: StateFlow<Map<Uuid, CompressionProgress>> = chatService.compressionStates

    /** 手动压缩一次性事件：完成 toast / fork 结果 / 失败兜底 */
    val compressionEvents: SharedFlow<CompressionEvent> = chatService.compressionEvents

    /** 提示条取消按钮：取消当前会话的后台压缩任务 */
    fun cancelManualCompression() = chatService.cancelManualCompression(_conversationId)

    /**
     * 手动压缩的范围预览（#2294 R1）：对话框阶段 2 调用，只读、不执行。
     * 与 [handleCompressContext] 同一窗口口径（currentChatModel / contextLengthOverride），
     * 保证预览与执行对同一份输入算出同一切分。
     *
     * @return null = 无可压缩内容（非错误）
     */
    suspend fun previewCompression(
        retainRatio: Double,
        keepRecentMessages: Int = 0,
    ): CompressionPreview? {
        val currentSettings = settings.value
        val model = currentChatModel.value
        val windowTokens = compressionInputWindow(currentSettings, model)
        return chatService.previewCompressionPlan(
            conversationId = _conversationId,
            windowTokens = windowTokens,
            retainRatio = retainRatio,
            keepRecentMessages = keepRecentMessages,
        )
    }

    /**
     * 手动压缩：迁入 ChatService 后台任务（design-manual-compress-background §4.1）。
     * VM 只按与 [previewCompression] 同一窗口口径算好参数后转发——任务跑在
     * ChatService 的 AppScope，切走页面/VM 释放不再中断压缩；确认即返回（弹窗立即关闭）。
     */
    fun handleCompressContext(
        additionalPrompt: String,
        targetTokens: Int,
        retainRatio: Double,
        keepRecentMessages: Int = 0,
        continueInNewWindow: Boolean = false,
    ) {
        val currentSettings = settings.value
        val model = currentChatModel.value
        val windowTokens = runCatching { compressionInputWindow(currentSettings, model) }.getOrElse {
            chatService.addError(it, _conversationId)
            return
        }
        chatService.startManualCompression(
            ManualCompressionParams(
                conversationId = _conversationId,
                windowTokens = windowTokens,
                additionalPrompt = additionalPrompt,
                targetTokens = targetTokens,
                retainRatio = retainRatio,
                keepRecentMessages = keepRecentMessages,
                // 「跟随对话模型」时使用当前对话模型
                followModel = model,
                continueInNewWindow = continueInNewWindow,
            )
        )
    }

    private fun compressionInputWindow(settings: Settings, model: Model?): Int {
        val current = conversation.value
        val group = current.groupChat ?: return model?.effectiveContextLength(settings) ?: DEFAULT_CONTEXT_LENGTH
        return group.replyPlan().minOf { id -> current.resolveGroupMember(settings, id).groupInputLimit(settings) }
            .also { require(it > 0) { "成员模型窗口不足以保留回复预算" } }
    }

    /**
     * 只读地组装一次「这次请求会发什么」，供上下文容量面板做组成明细与轮数预测。
     *
     * 与真实发送**同源**（[ChatService.inspectPromptAssembly]：共用 PromptAssembly 与同一个
     * transformer 链、同一套工具装配），因此面板里的分段与实际发出的请求一致；不落库、不发请求。
     */
    suspend fun inspectPromptAssembly(caller: String = "preview"): PromptInspection? = chatService.inspectPromptAssembly(
        caller = caller,
        conversationId = _conversationId,
        labels = buildPromptInspectionLabels(context),
    )

    suspend fun forkMessage(message: UIMessage, fromLastCheckpoint: Boolean = false): Conversation {
        return chatService.forkConversationAtMessage(_conversationId, message.id, fromLastCheckpoint)
    }

    fun deleteMessage(message: UIMessage) {
        viewModelScope.launch {
            chatService.deleteMessage(_conversationId, message)
        }
    }

    fun showDeleteBlockedWhileGeneratingError() {
        chatService.addError(
            error = IllegalStateException(context.getString(R.string.chat_vm_stop_generation_before_delete)),
            conversationId = _conversationId,
            title = context.getString(R.string.error_title_operation)
        )
    }

    /** [showDeleteBlockedWhileGeneratingError] 的编辑版（`onUpdateMessage` 的守卫提示）。 */
    fun showEditBlockedWhileGeneratingError() {
        chatService.addError(
            error = IllegalStateException(context.getString(R.string.chat_vm_stop_generation_before_edit)),
            conversationId = _conversationId,
            title = context.getString(R.string.error_title_operation)
        )
    }

    /**
     * 消息编辑的落点：**基于当前内存值的纯函数变换**（只替换目标节点）。
     *
     * 为什么不再 `updateConversation(conversation.copy(messageNodes = ...))`：
     * 那是拿回调闭包里的快照（可能已落后若干块流式内容）**整对象替换**当前会话，
     * 生成中会把在途正文一并丢掉；即便不在生成中，也会把期间其它字段的改动（标题、
     * 建议、冻结锚点等）一起回滚。变换见 [Conversation.withReplacedNode]（可单测）。
     */
    fun updateMessageNode(node: MessageNode) {
        chatService.updateConversationState(_conversationId) { current ->
            current.withReplacedNode(node)
        }
    }

    fun regenerateAtMessage(
        message: UIMessage,
        scope: ChatService.RegenerateScope = ChatService.RegenerateScope.INCLUDE_FOLLOWING,
    ) {
        chatService.regenerateAtMessage(_conversationId, message, scope, interactive = true)
    }

    private val _switchingBranch = MutableStateFlow(false)

    /** 分支切换进行中（树面板据此显示进度，并在完成后收起）。 */
    val switchingBranch: StateFlow<Boolean> = _switchingBranch.asStateFlow()

    /** 分支切换（时间线）：把激活叶子切到 [nodeId] 子树的最近更新叶子（树形分支 P1）。 */
    fun switchMessageBranch(nodeId: Uuid) {
        if (_switchingBranch.value) return
        // 同步置位：调用方（树面板）靠 true→false 的翻转决定何时收起并定位
        _switchingBranch.value = true
        viewModelScope.launch {
            try {
                chatService.switchMessageBranch(_conversationId, nodeId)
            } finally {
                _switchingBranch.value = false
            }
        }
    }

    /** 树内分叉（§7.3）：在 [message] 所在节点处开新时间线（兄弟节点 + 叶切换，零文件拷贝）。 */
    fun forkBranchAtMessage(message: UIMessage) {
        viewModelScope.launch {
            chatService.forkBranchAtMessage(_conversationId, message.id)
        }
    }

    /** 剪枝整节点子树（树视图入口，§7.3；UI 层负责确认）。 */
    fun pruneNodeSubtree(node: MessageNode) {
        viewModelScope.launch {
            chatService.deleteNodeSubtree(_conversationId, node.id)
        }
    }

    fun handleToolApproval(
        toolCallId: String,
        approved: Boolean,
        reason: String = ""
    ) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved, reason)
    }

    fun handleApproveAllPending() {
        chatService.handleApproveAllPending(_conversationId)
    }

    fun handleToolAnswer(
        toolCallId: String,
        answer: String,
    ) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved = true, answer = answer)
    }

    /** 跳过（ask_user 提问 / 工具审批通用）：结果写 status=skipped，模型知道用户没等这一步。 */
    fun handleToolSkip(toolCallId: String) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved = false, skip = true)
    }

    fun stopGeneration() {
        viewModelScope.launch {
            chatService.stopGeneration(_conversationId)
        }
    }

    /** 手动「继续生成」：把被截断的末条助手消息接着写下去（见 ChatService.continueMessage）。 */
    fun continueMessage() {
        chatService.continueMessage(_conversationId)
    }

    fun saveConversationAsync() {
        viewModelScope.launch {
            chatService.saveConversation(_conversationId, conversation.value)
        }
    }

    /** 稀疏加载：「加载更早」按摘要路径向前补一页正文。 */
    fun loadEarlierMessages() {
        viewModelScope.launch {
            chatService.loadEarlierMessages(_conversationId)
        }
    }

    private val _treeNodes = MutableStateFlow<List<NodeTreeInfo>>(emptyList())

    /** 树面板的轻量树信息：稀疏会话用它渲染，打开面板无需全量载入正文。 */
    val treeNodes: StateFlow<List<NodeTreeInfo>> = _treeNodes.asStateFlow()

    /** 树面板打开前准备数据：全量会话直接返回空（面板按内存节点渲染）。 */
    fun prepareTreeView() {
        if (!conversation.value.isSparse) {
            _treeNodes.value = emptyList()
            return
        }
        viewModelScope.launch {
            _treeNodes.value = chatService.loadNodeTreeInfo(_conversationId)
        }
    }

    /** 稀疏加载：跳转目标（搜索/引用直达）未加载时按节点 id 补齐。 */
    fun ensureNodeLoaded(nodeId: Uuid) {
        viewModelScope.launch {
            chatService.hydrateNodes(_conversationId, listOf(nodeId))
        }
    }

    /**
     * 同步落库（供需要「会话必须已在 DB」的入口等待：如「为此会话创建定时任务」——
     * 未保存的新聊天直接跳转，创建页按 id 查不到会话，目标预选会静默落空）。
     * force：新会话只写了目标（无标题无消息）会被 saveConversation 的空会话拦截跳过，
     * 但这类会话作为任务锚点必须真实存在，强制写行。
     */
    suspend fun saveConversationNow() {
        chatService.saveConversation(_conversationId, conversation.value, force = true)
    }

    fun updateTitle(title: String) {
        viewModelScope.launch {
            val updatedConversation = conversation.value.copy(title = title)
            chatService.saveConversation(_conversationId, updatedConversation)
        }
    }

    /**
     * 用户编辑压缩摘要正文（「摘要可见可编辑」sheet 的保存入口）。
     * 只改检查点 content 单列（DB + 内存态），指纹/边界不动——编辑摘要不影响失效判定。
     */
    fun updateCompressionSummary(summaryId: Long, content: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(chatService.updateCompressionSummaryContent(_conversationId, summaryId, content))
        }
    }

    /**
     * 撤回（删除）压缩分界线（「删线即还原」，NMoi D324–D327）。
     * 删除检查点 DB 行并同步内存态，恢复被压缩前的完整上下文窗口。
     */
    fun deleteCompressionSummary(summaryId: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(chatService.deleteCompressionCheckpoint(_conversationId, summaryId))
        }
    }

    fun deleteConversation(conversation: Conversation): Job =
        viewModelScope.launch {
            if (conversation.id == _conversationId) {
                skipDraftFlush = true
                lastSyncedDraft = ChatDraft()
                inputState.clearInput()
                chatDraftStore.remove(_conversationId)
            }
            conversationRepo.deleteConversation(conversation)
        }

    fun updatePinnedStatus(conversation: Conversation) {
        viewModelScope.launch {
            // 走 ChatService：本会话必有活跃 session（正在查看），只改 DB 单列会被下一次
            // 整对象保存（生成结束/改标题）用内存里的旧 isPinned 覆盖回去。
            chatService.togglePinStatus(conversation.id)
        }
    }

    /**
     * 切换会话级「不使用记忆」（隐身对话）。
     *
     * 走 ChatService 的统一元数据原语（同 [updatePinnedStatus] 的理由）：只改 DB 单列会被
     * 下一次整对象保存用内存里的旧值覆盖回去。
     */
    fun setMemoryDisabled(conversation: Conversation, disabled: Boolean) {
        viewModelScope.launch {
            chatService.setConversationMemoryDisabled(conversation.id, disabled)
        }
    }

    /**
     * 隐藏会话开关（隐形会话手动切换）。走 ChatService 的统一元数据原语，
     * 与 [setMemoryDisabled] 同款理由（只改 DB 单列会被整对象保存用旧内存值盖回）。
     */
    fun setHidden(conversation: Conversation, hidden: Boolean) {
        viewModelScope.launch {
            chatService.setConversationHidden(conversation.id, hidden)
        }
    }

    /**
     * 本会话导出显示覆盖（`null` = 恢复跟随全局）。走 ChatService 统一元数据原语，
     * 理由同 [setHidden]：只改 DB 单列会被整对象保存用旧内存值盖回。
     */
    fun setExportDisplayConfig(conversation: Conversation, config: ExportDisplayConfig?) {
        viewModelScope.launch {
            chatService.setConversationExportDisplayConfig(conversation.id, config)
        }
    }

    /**
     * 按消息覆盖导出显示（整张 `messageId → config` map 替换；空 map = 全部清除）。
     *
     * 与 [setExportDisplayConfig] 同一条路：内存态 + 单列持久化写同一个值，避免整对象保存回滚。
     */
    fun setExportDisplayOverrides(
        conversation: Conversation,
        overrides: Map<String, ExportDisplayConfig>,
    ) {
        viewModelScope.launch {
            chatService.setConversationExportDisplayOverrides(conversation.id, overrides)
        }
    }

    /** 单聊会话级配置覆写：提交走 appScope 并在会话锁内读最新状态变换，避免连点丢写入。 */
    fun updateSessionOverrides(
        conversation: Conversation,
        transform: (app.androidrik.rikkahub.data.model.SessionOverrides) -> app.androidrik.rikkahub.data.model.SessionOverrides,
    ) {
        if (conversation.groupChat != null) return
        appScope.launch {
            chatService.updateConversationSessionOverrides(conversation.id, transform)
        }
    }

    /** 一键清空当前会话全部覆写，恢复继承助手默认。 */
    fun clearSessionOverrides(conversation: Conversation) {
        if (conversation.groupChat != null) return
        appScope.launch {
            chatService.setConversationSessionOverrides(conversation.id, null)
        }
    }

    /** 将当前会话覆写同步写回助手默认，并清空本会话覆写（单列原子事务语义）。 */
    fun syncSessionOverridesToAssistant(
        assistant: Assistant,
        conversation: Conversation,
        validMcpServerIds: Set<Uuid>,
        validSkillNames: Set<String>? = null,
        validReasoningPresetIds: Set<String>? = null,
    ) {
        if (conversation.groupChat != null) return
        val targetId = assistant.id
        appScope.launch {
            settingsStore.update { settings ->
                settings.copy(
                    assistants = settings.assistants.map { current ->
                        if (current.id == targetId) {
                            app.androidrik.rikkahub.data.model.applySessionOverridesToAssistant(
                                assistant = current,
                                conversation = conversation,
                                validMcpServerIds = validMcpServerIds,
                                validSkillNames = validSkillNames,
                                validReasoningPresetIds = validReasoningPresetIds,
                            )
                        } else {
                            current
                        }
                    },
                )
            }
            chatService.setConversationSessionOverrides(conversation.id, null)
        }
    }

    /** 设置会话级权限三档（空会话与群聊在 ChatService 层强制锁档，降档立即终止在跑生成）。 */
    fun setPermissionMode(
        conversation: Conversation,
        mode: app.androidrik.rikkahub.data.model.SessionPermissionMode,
    ) {
        if (conversation.groupChat != null || conversation.messageNodes.isEmpty()) return
        appScope.launch {
            chatService.setConversationPermissionMode(conversation.id, mode)
        }
    }

    /**
     * 会话级「固化记忆」：让**这一条**会话立刻采纳当前的锚点集合（设计稿 §5）。
     *
     * 与记忆页的助手指级入口分工：这里只让选中的这一条付出一次前缀失效，那里一次改完
     * 该助手的所有会话。两者都是**显式**动作 —— 改锚点本身不会再顺带刷新任何已有会话。
     *
     * @return 固化进去的锚点条数（调用方拿去 toast：这个动作没有可见结果，没反馈就像没生效）
     */
    suspend fun freezeMemoryAnchors(conversation: Conversation): Int =
        chatService.freezeAnchorsForConversation(conversation.id, conversation.assistantId)

    fun moveConversationToAssistant(conversation: Conversation, targetAssistantId: Uuid) {
        moveConversationsToAssistant(listOf(conversation.id), targetAssistantId) { }
    }

    /** 批量迁移（多选入口）。当前打开的会话在名单里时联动切换当前助手；结果回调给 toast。 */
    fun moveConversationsToAssistant(
        ids: List<Uuid>,
        targetAssistantId: Uuid,
        onResult: (AssistantMoveResult) -> Unit,
    ) {
        viewModelScope.launch {
            // 走 ChatService 的统一元数据原语：改的是**内存最新态** + 只写单列。
            // 旧写法「读 DB 整对象 → 改字段 → saveConversation」会用旧快照覆盖活跃 session，
            // 生成中途切助手时已在流式接收的内容会被换成 DB 里的旧 messageNodes。
            val result = chatService.moveConversationsToAssistant(ids, targetAssistantId)
            if (_conversationId in ids) {
                settingsStore.updateAssistant(targetAssistantId)
            }
            onResult(result)
        }
    }

    fun translateMessage(message: UIMessage, targetLanguage: Locale) {
        chatService.translateMessage(_conversationId, message, targetLanguage)
    }

    fun generateTitle(conversation: Conversation, force: Boolean = false) {
        viewModelScope.launch {
            regenerateTitle(conversation, force)
        }
    }

    /**
     * 生成标题的**可等待**版本：返回 false = 标题模型没配好（服务已上报错误卡）。
     *
     * 抽屉路径需要立即反馈（错误卡在聊天页、被抽屉挡着），故让调用方拿到结果自己补 toast。
     * 前置条件判定只有服务里一处，这里不做任何重复判断（防两处真相源漂移）。
     */
    suspend fun regenerateTitle(conversation: Conversation, force: Boolean = false): Boolean {
        val conversationFull = conversationRepo.getConversationById(conversation.id) ?: return true
        return chatService.generateTitle(_conversationId, conversationFull, force)
    }

    fun generateSuggestion(conversation: Conversation) {
        viewModelScope.launch {
            chatService.generateSuggestion(_conversationId, conversation)
        }
    }

    fun clearTranslationField(messageId: Uuid) {
        chatService.clearTranslationField(_conversationId, messageId)
    }

    fun updateConversation(newConversation: Conversation) {
        chatService.updateConversationState(_conversationId) {
            newConversation
        }
    }

    /** Write through the session so a goal edit cannot replay an earlier message list. */
    fun updateConversationGoal(goal: String?) = viewModelScope.launch {
        chatService.setConversationGoal(_conversationId, goal)
    }

    /**
     * goal 连跑运行态（design-minechat-round2-adoption.md 批次 1）：状态 dock 的
     * 「目标进行中 X/N」。运行态在 session 内存（GoalRunController），无活跃 session 时恒 null。
     */
    val goalRunState: StateFlow<GoalRunController.State?> =
        chatService.observeGoalRunState(_conversationId)

    /** G07 群聊讨论运行态：用于状态栏实时展示发言进度、预算、决策理由与停止/关闭操作。 */
    val groupDiscussionState: StateFlow<app.androidrik.rikkahub.data.model.GroupDiscussionState?> =
        chatService.observeGroupDiscussionState(_conversationId)

    fun dismissGroupDiscussionState() {
        chatService.dismissGroupDiscussionState(_conversationId)
    }

    fun toggleMessageFavorite(node: MessageNode) {
        viewModelScope.launch {
            val currentlyFavorited = favoriteRepository.isNodeFavorited(_conversationId, node.id)
            if (currentlyFavorited) {
                favoriteRepository.removeNodeFavorite(_conversationId, node.id)
            } else {
                favoriteRepository.addNodeFavorite(
                    NodeFavoriteTarget(
                        conversationId = _conversationId,
                        conversationTitle = conversation.value.title,
                        nodeId = node.id,
                        node = node
                    )
                )
            }

            chatService.updateConversationState(_conversationId) { currentConversation ->
                currentConversation.copy(
                    messageNodes = currentConversation.messageNodes.map { existingNode ->
                        if (existingNode.id == node.id) {
                            existingNode.copy(isFavorite = !currentlyFavorited)
                        } else {
                            existingNode
                        }
                    }
                )
            }
        }
    }

}

/**
 * 消息编辑的**纯函数**落点：只把 id 相同的那个节点换成 [node]，其余节点（含其候选消息）原样保留。
 *
 * 独立的顶层函数只为可测：编辑必须作用在**当前内存值**上（`updateConversationState` 的入参
 * 就是当前值），而不是拿某个回调闭包里的旧快照整对象替换——后者在生成中会把在途正文一起丢掉，
 * 不在生成中也会回滚期间发生过的其它字段改动。
 *
 * 目标节点不存在时**原样返回当前会话**（不新增节点）：编辑不存在的消息说明状态已过期，
 * 静默追加一个节点比丢弃这次编辑更糟。
 */
internal fun Conversation.withReplacedNode(node: MessageNode): Conversation {
    if (messageNodes.none { it.id == node.id }) return this
    return copy(
        messageNodes = messageNodes.map { existing ->
            if (existing.id == node.id) node else existing
        },
    )
}
