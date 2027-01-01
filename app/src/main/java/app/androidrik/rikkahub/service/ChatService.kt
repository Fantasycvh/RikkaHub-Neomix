package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.ai.pendingApprovalCalls
import app.androidrik.rikkahub.data.ai.isMemoryTool
import app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools

import android.app.Application
import androidx.room.withTransaction
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.task.AppendNoticeResult
import app.androidrik.rikkahub.data.task.NoticeDelivery
import kotlinx.coroutines.channels.Channel
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.seconds
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.CONTINUE_TRUNCATED_HINT
import app.androidrik.rikkahub.data.ai.CONTINUE_INCOMPLETE_HINT
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.LoopGateConfig
import app.androidrik.rikkahub.data.ai.PromptInspection
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.ai.mcp.McpManager
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.utils.DEFAULT_CONTEXT_LENGTH
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateWindowTokens
import app.androidrik.rikkahub.utils.estimateTokenCount
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_RETAIN_RATIO
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionSavings
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.ai.core.TokenUsage
import app.androidrik.rikkahub.data.model.nodeIndexOfMessage
import app.androidrik.rikkahub.data.model.regenerateBaselineRange
import app.androidrik.rikkahub.data.model.regenerateReplyNodeIndex
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.web.NotFoundException
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

class ChatService internal constructor(
    private val context: Application,
    private val database: AppDatabase,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val generationHandler: GenerationHandler,
    val mcpManager: McpManager,
    private val sessionFiles: ChatSessionFiles,
    private val turnTasks: ChatTurnTasks,
    private val translationController: MessageTranslationController,
    private val historyLoader: ConversationHistoryLoader,
    private val metadataEditor: ConversationMetadataEditor,
    private val organizer: ConversationOrganizer,
    private val anchorManager: ConversationAnchorManager,
    private val errorReporter: ChatErrorReporter,
    private val auxJobs: AuxJobRegistry,
    private val auxiliaryGenerator: ChatAuxiliaryGenerator,
    private val promptInspection: PromptInspectionController,
    private val coordinators: ChatCoordinatorFactories,
    private val toolApprovalReviewer: app.androidrik.rikkahub.data.ai.ToolApprovalReviewer? = null,
) {
    private val sessionLifecycle = ChatSessionLifecycle(
        appScope = appScope,
        currentSettings = { settingsStore.settingsFlow.value },
        getOrCreateSession = ::getOrCreateSession,
        onTurnCancelled = ::killBackgroundTasksOfCancelledTurn,
        approvalMessage = { context.getString(R.string.chat_page_voice_tool_approval) },
        dispatchNextQueuedMessage = { dispatchNextQueuedMessage(it) },
        notifyNoticeDelivery = { noticeRequests.trySend(Unit) },
        maybePreCompress = ::maybePreCompress,
    )
    private val sessions get() = sessionLifecycle.sessions

    // 会话访问统一入口（收敛原有 6 套重复会话访问接口；唯一状态源与写删守卫仍在 ChatService）
    internal val sessionStore: ChatSessionStore = object : ChatSessionStore {
        override fun sessionOrNull(conversationId: Uuid): ConversationSession? =
            sessions[conversationId]

        override fun getOrCreateSession(conversationId: Uuid): ConversationSession =
            this@ChatService.getOrCreateSession(conversationId)

        override fun allSessions(): List<ConversationSession> =
            sessions.values.toList()

        override fun currentConversation(conversationId: Uuid): Conversation =
            getConversationFlow(conversationId).value

        override fun putConversation(conversationId: Uuid, conversation: Conversation) =
            updateConversation(conversationId, conversation)

        override fun putStreamingConversation(conversationId: Uuid, conversation: Conversation) =
            updateConversationStreaming(conversationId, conversation)

        override fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) =
            this@ChatService.updateConversationState(conversationId, update)

        override suspend fun updateMetadata(
            conversationId: Uuid,
            update: (Conversation) -> Conversation,
            persist: suspend (Conversation) -> Unit,
        ) = updateConversationMetadata(conversationId, update, persist)

        override suspend fun hydrateAll(conversationId: Uuid) =
            this@ChatService.hydrateAll(conversationId)

        override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) =
            this@ChatService.saveConversation(conversationId, conversation)

        override fun removeSession(conversationId: Uuid) =
            sessionLifecycle.removeSession(conversationId)
    }

    // 错误状态
    val errors: StateFlow<List<ChatError>> get() = errorReporter.errors

    private val compressionController: ChatCompressionController by lazy {
        coordinators.createCompressionController(
            sessions = sessionStore,
            notifyNoticeDelivery = { noticeRequests.trySend(Unit) },
            forkFromCompressionWindow = { conversationId ->
                messageEditor.forkConversationFromCompressionWindow(conversationId)
            },
            onManualCompressionFinished = { id ->
                appScope.launch { dispatchNextQueuedMessage(id) }
            },
        )
    }

    private val groupChatManager: GroupChatManager by lazy {
        coordinators.createGroupChatManager(
            sessions = sessionStore,
            deletionHooks = object : GroupDeletionHooks {
                override suspend fun cancelAndJoinPreCompress(conversationId: Uuid) =
                    compressionController.cancelAndJoinPreCompress(conversationId)

                override suspend fun stopGenerationWithoutPersist(session: ConversationSession) =
                    stopGenerationLocked(session, persistStoppedContent = false)

                override fun cleanupQueuedAttachments(message: QueuedMessage) =
                    this@ChatService.cleanupQueuedAttachments(message)
            },
        )
    }

    private val groupDiscussionCoordinator: GroupDiscussionCoordinator by lazy {
        coordinators.createGroupDiscussionCoordinator(
            sessions = sessionStore,
            compressForGroupRound = GroupRoundCompressor { conversationId, windowTokens, targetTokens, retainRatio, followModel, requestObserver ->
                compressionController.compressToCheckpoint(
                    conversationId = conversationId,
                    windowTokens = windowTokens,
                    targetTokens = targetTokens,
                    retainRatio = retainRatio,
                    followModel = followModel,
                    groupRoundStart = true,
                    requestObserver = requestObserver,
                )
            },
            completeMemberTurn = GroupMemberTurnExecutor { conversationId, groupSpeakerId, groupParameters, resumeGroupTools, groupDecisionAnnotation, groupTurnGuidance, groupMaxStepsOverride, groupRequestObserver ->
                handleMessageComplete(
                    conversationId = conversationId,
                    groupSpeakerId = groupSpeakerId,
                    groupParameters = groupParameters,
                    resumeGroupTools = resumeGroupTools,
                    groupDecisionAnnotation = groupDecisionAnnotation,
                    groupTurnGuidance = groupTurnGuidance,
                    groupMaxStepsOverride = groupMaxStepsOverride,
                    groupRequestObserver = groupRequestObserver,
                )
            },
            onGenerationDone = { conversationId -> _generationDoneFlow.emit(conversationId) },
        )
    }

    private val messageEditor: ChatMessageEditor by lazy {
        coordinators.createMessageEditor(
            sessions = sessionStore,
            onBranchStructureChanged = { workspaceNoticeInbox.request() },
        )
    }

    private val generationRequestFactory: ChatGenerationRequestFactory by lazy {
        coordinators.createGenerationRequestFactory(
            sessions = sessionStore,
            collectAwaitableBackgroundTasks = turnTasks::collectAwaitableBackgroundTasks,
            changeGroupMemory = this@ChatService::changeGroupMemory,
        )
    }

    private val messageDispatcher: ChatMessageDispatcher by lazy {
        coordinators.createMessageDispatcher(
            sessions = sessionStore,
            turnHooks = object : MessageDispatcherTurnHooks {
                override suspend fun stopGeneration(
                    session: ConversationSession,
                    persistStoppedContent: Boolean,
                    reason: InterruptReason,
                    preserveTasks: Boolean,
                ) = stopGenerationLocked(
                    session = session,
                    persistStoppedContent = persistStoppedContent,
                    reason = reason,
                    preserveTasks = preserveTasks,
                )

                override suspend fun finishInterruptedPendingTools(conversationId: Uuid, reason: InterruptReason) =
                    this@ChatService.finishInterruptedPendingTools(conversationId, reason)

                override suspend fun beforeUserTurn(session: ConversationSession) =
                    workspaceNoticeInbox.beforeUser(session)

                override fun requestNoticeDelivery() {
                    noticeRequests.trySend(Unit)
                    workspaceNoticeInbox.request()
                }

                override suspend fun completeSingleReply(conversationId: Uuid, interactive: Boolean) =
                    handleMessageComplete(conversationId, interactive = interactive)

                override suspend fun executeQueuedGroupReply(
                    conversationId: Uuid,
                    settings: Settings,
                    group: GroupChatConfig,
                    queued: QueuedMessage,
                ) = groupDiscussionCoordinator.executeQueuedGroupReply(conversationId, settings, group, queued)

                override suspend fun bridgeScheduledMemoryApprovals(session: ConversationSession, turnOwner: String) =
                    scheduledMemory.bridge(session, turnOwner) { handleMessageComplete(it) }

                override suspend fun onGenerationDone(conversationId: Uuid) =
                    _generationDoneFlow.emit(conversationId)
            },
        )
    }

    /** 手动压缩的阶段进度（按会话 id 映射；聊天页提示条据此渲染，§4.2） */
    val compressionStates: StateFlow<Map<Uuid, CompressionProgress>>
        get() = compressionController.compressionStates

    /** 手动压缩的一次性事件（完成 toast / fork 结果 / 失败兜底） */
    val compressionEvents: SharedFlow<CompressionEvent>
        get() = compressionController.compressionEvents

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
        autoDismiss: Boolean = true,
    ) = errorReporter.addError(error, conversationId, title, solution, autoDismiss)

    fun clearErrors(conversationId: Uuid) = errorReporter.clearErrors(conversationId)

    fun dismissError(id: Uuid) = errorReporter.dismissError(id)

    fun clearAllErrors() = errorReporter.clearAllErrors()

    // 生成完成流
    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    fun cleanup() = sessionLifecycle.cleanup()

    private val workspaceNoticeInbox = WorkspaceNoticeInbox(
        database, turnTasks.observePendingTaskTerminals(), turnTasks::acknowledgeTaskTerminal,
        conversationRepo, settingsStore.settingsFlow,
        loadSession = { id -> if (ensureConversationLoaded(id)) getOrCreateSession(id) else null },
        remainingTokens = { session ->
            val settings = settingsStore.settingsFlow.value
            val conversation = session.state.value
            val assistant = settings.getAssistantById(conversation.assistantId)
            val model = settings.findModelById(assistant?.chatModelId ?: settings.chatModelId)
            val limit = model?.effectiveContextLength(settings)
                ?: settings.contextLengthOverride ?: DEFAULT_CONTEXT_LENGTH
            limit - maxOf(conversation.estimateWindowTokens(model),
                app.androidrik.rikkahub.utils.estimateTokenCount(conversation.requestWindowMessages()))
        },
        startContinuation = ::startWorkspaceContinuation,
    )

    private fun startWorkspaceContinuation(session: ConversationSession, root: String, ids: List<String>): Boolean =
        synchronized(session) {
            if (session.getJob() != null || session.processingStatus.value != null ||
                session.messageQueue.state.value.paused || session.messageQueue.state.value.messages.isNotEmpty() ||
                session.state.value.currentMessages.any { m -> m.parts.any { it is UIMessagePart.Tool && it.isPending } }
            ) return@synchronized false
            auxJobs.cancelAll(session.id)
            session.beginNewTurn()
            session.externalNoticeRootScope = root
            val job = appScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                val before = errors.value.count { it.conversationId == session.id }
                try {
                    database.externalNoticeDao().wake(ids, "started")
                    handleMessageComplete(session.id)
                    val failed = errors.value.count { it.conversationId == session.id } > before
                    val waiting = session.state.value.currentMessages.any { m -> m.parts.any { it is UIMessagePart.Tool && it.isPending } }
                    database.externalNoticeDao().wake(ids, when { failed -> "failed"; waiting -> "waiting_approval"; else -> "completed" })
                } catch (e: Throwable) {
                    withContext(NonCancellable) { database.externalNoticeDao().wake(ids, "failed") }
                    throw e
                }
            }
            session.setJob(job)
            job.start()
            true
        }

    private val noticeRequests = Channel<Unit>(Channel.CONFLATED)
    private var noticeDeliveryJob: Job? = null
    private val noticeDelivery = NoticeDelivery(
        enabled = { true },
        pending = { database.agentRunDao().observePendingDeliveries().first().filter {
            it.deliveryMode != AgentRunEntity.DELIVERY_MODE_RESUME &&
                (settingsStore.settingsFlow.value.enableBackgroundSubagent || it.deliveryMode == AgentRunEntity.DELIVERY_MODE_HANDOFF)
        } },
        orphan = { database.agentRunDao().markOrphaned(it) },
        append = { parent, runs -> appendExternalNotice(parent, runs) },
        onError = { Log.e(TAG, "Subagent notice delivery failed", it) },
    )

    /** 启动/设置变化/终态落库触发，不轮询。调用可重复。 */
    @Synchronized
    fun startNoticeDelivery() {
        if (noticeDeliveryJob?.isActive == true) return
        workspaceNoticeInbox.start(appScope)
        noticeDeliveryJob = appScope.launch {
            launch {
                combine(settingsStore.settingsFlow, database.agentRunDao().observePendingDeliveries()) { settings, runs ->
                    settings.enableBackgroundSubagent to runs
                }.collect { noticeRequests.trySend(Unit) }
            }
            for (event in noticeRequests) {
                try { noticeDelivery.flush(); workspaceNoticeInbox.request() }
                catch (error: CancellationException) { throw error }
                catch (error: Throwable) { Log.e(TAG, "Notice delivery flush failed", error) }
            }
        }
    }

    /** 会话内存先追加再持久化；消息与投递确认同事务，避免后续 saveMessageNodes 删除 notice。 */
    suspend fun appendExternalNotice(parent: String, runs: List<AgentRunEntity>): AppendNoticeResult =
        withContext(Dispatchers.Main.immediate) {
            if (!settingsStore.settingsFlow.value.enableBackgroundSubagent &&
                runs.any { it.deliveryMode != AgentRunEntity.DELIVERY_MODE_HANDOFF }) return@withContext AppendNoticeResult.BUSY
            val id = runCatching { Uuid.parse(parent) }.getOrNull() ?: return@withContext AppendNoticeResult.MISSING
            if (!ensureConversationLoaded(id)) return@withContext AppendNoticeResult.MISSING
            val session = getOrCreateSession(id)
            val settings = settingsStore.settingsFlow.value
            val original = session.state.value
            val assistant = settings.getAssistantById(original.assistantId)
            val model = settings.findModelById(assistant?.chatModelId ?: settings.chatModelId)
            val contextLength = model?.effectiveContextLength(settings)
                ?: settings.contextLengthOverride ?: DEFAULT_CONTEXT_LENGTH
            val used = maxOf(original.estimateWindowTokens(model),
                app.androidrik.rikkahub.utils.estimateTokenCount(original.requestWindowMessages()))
            try {
                app.androidrik.rikkahub.data.task.appendNoticeToSession(session, runs, contextLength, used, settings.noticeCarrier) { updated, ids ->
                    database.withTransaction {
                        if (!conversationRepo.existsConversationById(id)) throw NotFoundException("Parent conversation was deleted")
                        conversationRepo.updateConversation(updated)
                        database.agentRunDao().markDelivered(ids, System.currentTimeMillis())
                    }
                }
            } catch (error: NotFoundException) {
                AppendNoticeResult.MISSING
            }
        }

    // ---- Session 管理 ----

    @Synchronized
    private fun getOrCreateSession(conversationId: Uuid): ConversationSession =
        sessionLifecycle.getOrCreateUnderServiceLock(conversationId)

    // ---- 引用管理 ----

    fun addConversationReference(conversationId: Uuid) =
        sessionLifecycle.addConversationReference(conversationId)

    fun removeConversationReference(conversationId: Uuid) =
        sessionLifecycle.removeConversationReference(conversationId)

    /** 辅助生成（标题/建议）单飞：同键 cancel-and-replace，任务结束自动注销。 */
    private fun launchAuxJob(
        conversationId: Uuid,
        kind: AuxJobRegistry.Kind,
        block: suspend () -> Unit,
    ) {
        val job = sessionLifecycle.launchWithConversationReference(conversationId, block)
        auxJobs.replace(conversationId, kind, job)
    }

    // ---- 对话状态访问 ----

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> {
        return getOrCreateSession(conversationId).state
    }

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> {
        val session = sessions[conversationId] ?: return flowOf(null)
        return session.generationJob
    }

    /**
     * 是否有任一会话正在处理（生成 Job 活跃或处理状态非空）。
     *
     * 给设置页「切换从下一轮生效」提示用：Phone Use 的操作目标在每轮开始时冻结，
     * 轮进行中切模式不影响当前轮，需要如实告知用户。
     */
    fun isAnyTurnProcessing(): Boolean = sessionLifecycle.isAnyTurnProcessing()

    internal suspend fun refreshLanConversations(changed: Collection<Uuid>) {
        for (id in changed) {
            conversationRepo.generationFailures?.clearConversation(id)
            val session = sessions[id] ?: continue
            if (session.isGenerating) continue
            val refreshed = conversationRepo.getConversationById(id)
                ?: Conversation.ofId(id = id, assistantId = session.state.value.assistantId)
            if (!session.isGenerating) session.state.value = refreshed
        }
    }

    /** 本地离线消息改写（如历史 TikZ 缓存固化）用于跳过正在流式生成的会话，避免与增量状态互相覆盖。 */
    fun isConversationGenerating(conversationId: Uuid): Boolean = sessions[conversationId]?.isGenerating == true

    /**
     * 本地离线写库后，把已加载到内存 session 的非生成会话从 Room 重新装载，
     * 让正在展示的聊天页立即刷新，也防止后续内存态写回旧快照。
     */
    suspend fun refreshConversationsAfterLocalWrite(conversationIds: Collection<Uuid>) {
        for (id in conversationIds) {
            val session = sessions[id] ?: continue
            if (session.isGenerating) continue
            val refreshed = conversationRepo.getConversationById(id) ?: continue
            if (!session.isGenerating) session.state.value = refreshed
        }
    }

    /**
     * 该会话**当前轮次**的后台任务归属令牌（P0.5 定时取消的 Job 归属判据）；无 session → null。
     *
     * 为什么需要：`getGenerationJobStateFlow` 只回答「有没有 Job」，不回答「是谁的 Job」。
     * 定时注入的消息排在用户当前轮次之后时，此刻的 Job 属于**用户那一轮**——取消定时任务
     * 绝不能顺手把用户的生成停掉（那正是 `stopGeneration` 语义，本文刻意不用）。
     * 归属令牌随队列项带入（[QueuedMessage.turnOwner]），`beginNewTurn` 在派发那一刻写好。
     */
    fun getTurnOwner(conversationId: Uuid): String? =
        sessions[conversationId]?.backgroundTaskOwner

    fun getActiveTurnOwners(): Map<String, Uuid> = buildMap {
        sessions.forEach { (id, session) ->
            put(session.backgroundTaskOwner, id)
            session.externalNoticeRootScope?.takeIf { it.isNotBlank() }?.let { put(it, id) }
        }
    }

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> {
        val session = sessions[conversationId] ?: return MutableStateFlow(null)
        return session.processingStatus
    }

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        getOrCreateSession(conversationId).replyMessageId

    internal fun getReplyViewportFlow(conversationId: Uuid): StateFlow<ReplyViewport?> =
        getOrCreateSession(conversationId).replyViewport

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        getOrCreateSession(conversationId).generationStartedAt

    /** 待审批时可能已经没有 Job，仍须允许切后台后继续审批。 */
    fun getFloatingConversationIds(): Flow<Map<Uuid, Long>> = sessionLifecycle.getFloatingConversationIds()

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessionLifecycle.getConversationJobs()

    // ---- 初始化对话 ----

    suspend fun initializeConversation(conversationId: Uuid, assistantId: Uuid? = null) =
        historyLoader.initializeConversation(conversationId, assistantId)

    // ---- 群聊管理（P11b 已拆出至 GroupChatManager）----

    suspend fun createGroupConversation(title: String, memberIds: List<Uuid>): Uuid =
        groupChatManager.createGroupConversation(title, memberIds)

    suspend fun createGroupConversation(title: String, config: GroupChatConfig): Uuid =
        groupChatManager.createGroupConversation(title, config)

    suspend fun duplicateGroupConversation(sourceId: Uuid): Uuid =
        groupChatManager.duplicateGroupConversation(sourceId)

    suspend fun updateGroupChat(conversationId: Uuid, config: GroupChatConfig, title: String? = null) =
        groupChatManager.updateGroupChat(conversationId, config, title)

    suspend fun deleteGroupConversation(conversationId: Uuid) =
        groupChatManager.deleteGroupConversation(conversationId)

    suspend fun deleteDirectConversation(conversationId: Uuid) =
        groupChatManager.deleteDirectConversation(conversationId)

    /** Field transform on latest metadata; never writes the sanitized runtime assistant to Settings. */
    suspend fun updateGroupMemberOverrides(
        conversationId: Uuid,
        memberId: Uuid,
        transform: (GroupMemberOverrides) -> GroupMemberOverrides,
    ) = groupChatManager.updateGroupMemberOverrides(conversationId, memberId, transform)

    /** Group-owned settings never accept an assistant/global memory-store ID or a private capability object. */
    suspend fun updateGroupCapabilities(
        conversationId: Uuid,
        memoryEnabled: Boolean,
        allowed: Set<app.androidrik.rikkahub.data.model.GroupToolCapability>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupToolCapability>>,
    ) = groupChatManager.updateGroupCapabilities(conversationId, memoryEnabled, allowed, members)

    suspend fun updateGroupMcpGrants(
        conversationId: Uuid,
        grants: Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>>,
    ) = groupChatManager.updateGroupMcpGrants(conversationId, grants, members)

    suspend fun updateGroupSkillGrants(
        conversationId: Uuid,
        grants: Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>>,
    ) = groupChatManager.updateGroupSkillGrants(conversationId, grants, members)

    suspend fun updateGroupWorkspacePermissions(
        conversationId: Uuid,
        enabled: Boolean,
        permissions: Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>>,
    ) = groupChatManager.updateGroupWorkspacePermissions(conversationId, enabled, permissions, members)

    suspend fun groupLinuxImages() = groupChatManager.groupLinuxImages()
    suspend fun installGroupLinuxImage(input: java.io.InputStream) = groupChatManager.installGroupLinuxImage(input)
    suspend fun removeGroupLinuxImage(image: String) = groupChatManager.removeGroupLinuxImage(image)
    suspend fun groupLinuxImageInfo(image: String) = groupChatManager.groupLinuxImageInfo(image)
    suspend fun selectGroupLinuxImage(conversationId: Uuid, image: String?) =
        groupChatManager.selectGroupLinuxImage(conversationId, image)
    suspend fun listGroupWorkspaceFiles(id: Uuid) = groupChatManager.listGroupWorkspaceFiles(id)
    suspend fun readGroupWorkspaceFile(id: Uuid, path: String) = groupChatManager.readGroupWorkspaceFile(id, path)
    suspend fun writeGroupWorkspaceFile(id: Uuid, path: String, content: String?, expected: String?) =
        groupChatManager.writeGroupWorkspaceFile(id, path, content, expected)
    suspend fun exportGroupWorkspace(id: Uuid, output: java.io.OutputStream) =
        groupChatManager.exportGroupWorkspace(id, output)

    internal suspend fun changeGroupMemory(
        conversationId: Uuid,
        change: app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange,
        actor: app.androidrik.rikkahub.data.model.GroupChatContext? = null,
    ): app.androidrik.rikkahub.data.model.GroupMemoryEntry? =
        groupChatManager.changeGroupMemory(conversationId, change, actor)

    suspend fun restoreGroupMemory(conversationId: Uuid, eventId: Uuid, expectedCurrentRevision: Long?) =
        groupChatManager.restoreGroupMemory(conversationId, eventId, expectedCurrentRevision)

    /** Selection can change for the next send while the active/queued rounds retain their frozen plans. */
    suspend fun updateGroupReplySelection(conversationId: Uuid, selection: GroupChatConfig) =
        groupChatManager.updateGroupReplySelection(conversationId, selection)

    /** Explicit user request without inventing a user message in the transcript. */
    fun requestGroupReply(conversationId: Uuid, speakerId: Uuid) =
        groupDiscussionCoordinator.requestGroupReply(conversationId, speakerId)

    /**
     * 定时任务「专属新会话 / 每轮新建」用：按**指定助手**新建一条会话，返回它的 id。
     *
     * 与 [initializeConversation] 的差别只有一点：助手由调用方给（定时任务选中的那个），
     * 不读「当前助手」指针——后台执行时那个指针属于用户正在看的会话，任务没有资格改它。
     *
     * 三步顺序刻意固定：**先落库、再建内存 session**。只建 session 不落库的话，后续
     * `ensureConversationLoaded` 会判定会话不存在（TARGET_GONE），而生成结束的
     * `saveConversation` 也没有行可写，回复会丢。助手预设消息随会话一起落库（与新建对话同款）。
     *
     * @return null 表示助手已不存在（调用方记 ASSISTANT_GONE）
     */
    suspend fun createTaskConversation(assistantId: Uuid, title: String): Uuid? {
        val settings = awaitSettings()
        val assistant = settings.assistants.find { it.id == assistantId } ?: return null
        val conversationId = Uuid.random()
        // 隐形会话（design-proactive-task-management.md §二）：任务会话默认隐藏——
        // 不刷会话列表，只能从任务详情页/完成通知直达；用户可从会话内横幅「移出隐藏」收养。
        val conversation = Conversation.ofId(
            id = conversationId,
            assistantId = assistant.id,
            newConversation = true,
        )
            .mergeGenerationMessages(assistant.presetMessages)
            .copy(title = title, hidden = true)
        conversationRepo.insertConversation(conversation)
        updateConversation(conversationId, conversation)
        Log.i(TAG, "createTaskConversation: $conversationId assistant=${assistant.name} title=$title")
        return conversationId
    }

    /** 后台入口只恢复缺失会话或空占位。会话行已删除时返回 false。 */
    suspend fun ensureConversationLoaded(conversationId: Uuid): Boolean =
        historyLoader.ensureConversationLoaded(conversationId)

    /**
     * 冷启动安全的设置读取（`settingsFlow` 起手是 `Settings.dummy()`）。
     *
     * 不加这道等待时，后台入口在进程刚起来的几百毫秒内拿到的是全默认配置：
     * `providers` 为空 ⇒ 生成侧 `findModelById` 恒 null；`assistants` 是内置默认助手 ⇒
     * 会话助手指针也跟着错。表现不是「用错模型」，而是**整轮静默不动**（定时任务真机复现）。
     *
     * 超时兜底：DataStore 持续读失败时不能把发送/生成协程挂死；超时退回 dummy，让下游
     * 以**可见错误**收尾（见 [handleMessageComplete] 的模型缺失分支）。
     */
    private suspend fun awaitSettings(): Settings = settingsStore.awaitSettingsOrCurrent()

    suspend fun hydrateNodes(conversationId: Uuid, nodeIds: Collection<Uuid>) =
        historyLoader.hydrateNodes(conversationId, nodeIds)

    suspend fun loadEarlierMessages(conversationId: Uuid, limit: Int = 80) =
        historyLoader.loadEarlierMessages(conversationId, limit)

    suspend fun hydrateAll(conversationId: Uuid) = historyLoader.hydrateAll(conversationId)

    suspend fun loadNodeTreeInfo(conversationId: Uuid) = historyLoader.loadNodeTreeInfo(conversationId)

    // ---- 发送消息 ----

    /**
     * **插队发送**：打断当前轮次，立刻发这条。
     *
     * ## 语义（2026-10-13 用户拍板）
     *
     * 与 [sendMessage] 相反——那里是「生成期间不打断、只排队」。这里三件事一次做完：
     * 1. **打断当前轮次**：复用 [stopGeneration]（`reason = QueueJumped`），它已经是用户点
     *    「停止」时跑的同一套（取消 jobs → join → 收尾待审批 → **半截落库**）；
     * 2. **待审批工具默认拒绝**：`finishInterruptedPendingTools` 会把未执行的那些写成
     *    `Denied("插队发送，本轮让路，未执行该工具")` 并把审批闸门放开（否则
     *    `dispatchNextQueuedMessage` 会因 pending 工具挡着而发不出去）；
     * 3. **半截回复落草稿**：即 `persistStoppedGeneration` 的既有行为——半截作为该节点的
     *    可编辑候选留在会话里，**不回填输入框**（用户明确要求；否则会和这条插队消息打架）。
     *
     * **不做二次确认**（用户明确）：半截会落库、并非真丢，与「停止」保持一致；
     * 没有可打断的东西时它自然退化成一次普通入队。
     *
     * 打断必须**在入队之前完成**：`dispatchNextQueuedMessage` 会检查 `getJob() != null` 与
     * pending 工具，先入队就会因为闸门还没放开而派发失败。
     */
    fun sendInterrupting(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        /**
         * pending 收尾理由：生成中插队 = [InterruptReason.QueueJumped]（既有语义）；
         * ask_user/审批待答时跳过 = [InterruptReason.SkippedQuestion]
         * （design-ask-user-interrupt §3.1，工具结果 status=skipped）。
         */
        reason: InterruptReason = InterruptReason.QueueJumped,
        allowPhoneUse: Boolean = true,
    ) = messageDispatcher.sendInterrupting(conversationId, content, answer, annotations, reason, allowPhoneUse)

    /** Yield the parent reply; already-started independent tasks retain their original ownership. */
    fun sendRetainingTasks(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        allowPhoneUse: Boolean = true,
    ) = messageDispatcher.sendRetainingTasks(conversationId, content, answer, annotations, allowPhoneUse)

    fun sendMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        /**
         * 收尾闸门（design-deliverable-gate.md §三）。**默认 null = 不挂闸**——聊天 UI、
         * web/API、重生成等一切用户发起的路径都不传；只有定时任务执行层为「有明确任务、
         * 无人盯着」的轮次显式传入。闸门随队列项走（见 [QueuedMessage.loopGate]）。
         */
        loopGate: LoopGateConfig? = null,
        /**
         * 本轮后台任务归属令牌的显式覆盖（P0.5 定时取消，design-agent-task-runtime §5.2.4）。
         * **默认 null = 由 session 在派发时换新令牌**——聊天 UI、web/API、插队、语音等一切
         * 用户发起的路径都不传，行为不变；只有定时任务执行层传 `sched:<runId>`，使「只知道
         * runId」的取消入口能停掉这一轮起的东西（见 [QueuedMessage.turnOwner]）。
         */
        turnOwner: String? = null,
        /**
         * Phone Use 来源门控（design-phone-use.md §2.3）：App 交互回合默认 true；
         * Web/API 与定时任务执行层传 false，装配期不提供 `phone_use`。
         */
        allowPhoneUse: Boolean = true,
    ) = messageDispatcher.sendMessage(conversationId, content, answer, annotations, loopGate, turnOwner, allowPhoneUse)

    /**
     * 轮中引导：入队并标记为 `steer = true`。
     * - 当前正在生成时，活跃生成循环会在下一个安全步骤边界将其落为正式 USER 消息节点并继续生成；
     * - 若当前已无活跃生成（例如刚结束的竞态窗口），则由 [dispatchNextQueuedMessage] 立即按常规发送。
     */
    fun sendSteeringMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        annotations: List<UIMessageAnnotation> = emptyList(),
        allowPhoneUse: Boolean = true,
    ) = messageDispatcher.sendSteeringMessage(conversationId, content, annotations, allowPhoneUse)

    /** 切换待发队列中某条消息的「轮中引导」状态。 */
    fun setQueuedMessageSteer(conversationId: Uuid, messageId: Uuid, steer: Boolean) =
        messageDispatcher.setQueuedMessageSteer(conversationId, messageId, steer)

    /** Proactive turns never resume a stopped queue or compete with a user's draft. */
    suspend fun memoryFollowUpBlocked(conversationId: Uuid): Boolean =
        messageDispatcher.memoryFollowUpBlocked(conversationId)

    fun trySendMemoryFollowUp(
        conversationId: Uuid,
        prompt: String,
        annotation: UIMessageAnnotation.ScheduledTrigger,
        turnOwner: String,
    ): Boolean = messageDispatcher.trySendMemoryFollowUp(conversationId, prompt, annotation, turnOwner)

    /** 语音模式：立即入队，返回的 Deferred 在本轮生成完成后 resolve 为新增的 assistant 文本。 */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> =
        messageDispatcher.enqueueVoiceMessage(conversationId, text)

    fun getMessageQueueFlow(conversationId: Uuid): StateFlow<MessageQueueState> =
        messageDispatcher.getMessageQueueFlow(conversationId)

    fun removeQueuedMessage(conversationId: Uuid, messageId: Uuid) =
        messageDispatcher.removeQueuedMessage(conversationId, messageId)

    /**
     * 按**归属令牌**撤下待发消息（P0.5 定时取消，design-agent-task-runtime §5.2.4）。
     *
     * 定时注入的消息可能排在用户当前轮次之后（FIFO）；此时 registry 里还没有 generation Job
     * 可取消——只把取消标记写下来，那条消息仍会在用户轮次结束后被派发、照样烧一轮钱。
     * 取消入口拿不到队列项 id，只能靠 [QueuedMessage.turnOwner] 认领，故这里按令牌过滤。
     *
     * 只动 **null 之外**的令牌（`sched:<runId>`），用户发起的队列项 turnOwner 恒为 null，
     * 不会误伤。撤下后照常推进队列（与 [removeQueuedMessage] 一致）。
     *
     * @return 实际撤下的条数（0 = 已派发或已不在队列里，调用方自行处理 Job 侧取消）
     */
    fun removeQueuedMessagesOfTurn(conversationId: Uuid, turnOwner: String): Int =
        messageDispatcher.removeQueuedMessagesOfTurn(conversationId, turnOwner)

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        messageDispatcher.beginEditQueuedMessage(conversationId, messageId)

    /**
     * 把某条待发消息**置顶**（下一条就发它）。只改队列顺序，**不打断**当前轮次——
     * 想立刻发走 [sendInterrupting]。
     *
     * 没派发失败也要调一次 `dispatchNextQueuedMessage`：置顶的常见场景正是「队列还没在跑」
     * （比如上一轮刚结束、队列因某条卡住而停），这时得靠它把队列重新推起来。
     * 与 [removeQueuedMessage] 不同，这里**不清理附件**——消息只是换了位置，仍被队列引用着。
     */
    fun moveQueuedMessageToFront(conversationId: Uuid, messageId: Uuid) =
        messageDispatcher.moveQueuedMessageToFront(conversationId, messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null,
        annotations: List<UIMessageAnnotation>? = null,
    ) = messageDispatcher.finishEditQueuedMessage(conversationId, messageId, parts, annotations)

    fun resumeMessageQueue(conversationId: Uuid) =
        messageDispatcher.resumeMessageQueue(conversationId)

    private fun cleanupQueuedAttachments(previous: QueuedMessage) =
        messageDispatcher.cleanupQueuedAttachments(previous)

    /** 当前无生成任务且无待审批工具时才派发下一条（与审批串行化天然对齐）。返回派发的 Job（供语音模式观测）。 */
    private fun dispatchNextQueuedMessage(conversationId: Uuid): Job? =
        messageDispatcher.dispatchNextQueuedMessage(conversationId)

    private val scheduledEvidence = ScheduledMemoryEvidence { id, state, receipts ->
        database.scheduledTaskDao().updateMemoryEvidence(id, state, receipts)
    }

    private val scheduledMemory = ScheduledMemoryCoordinator(
        sessions = sessionStore,
        createNotifications = { scheduledMemoryNotifications(context, settingsStore) },
        onLimit = { id ->
            addError(IllegalStateException("Scheduled memory approval limit reached"), id,
                title = context.getString(R.string.error_title_generation))
        },
    )

    // ---- 重新生成消息 ----

    /**
     * 重生成的作用范围（与消息角色**无关**——用户编辑后既可能想"只修正这一段"，
     * 也可能想"从这里重做"，见 `docs/design/design-regenerate-scope.md` §一/§三）。
     */
    enum class RegenerateScope {
        /** 仅本条与对应回复：不删下游。**非破坏**，无需确认。 */
        THIS_ONLY,

        /**
         * 含后续所有对话：**非破坏分支**（树形分支 P1）——旧回复与下游保留在旧兄弟子树，
         * 新回复开新时间线。数据零丢失，无需确认（确认弹窗降级为告知）。
         */
        INCLUDE_FOLLOWING,
    }

    /**
     * 重生成消息。
     *
     * 目标节点（新回复归属的节点）：**用户消息重做的是它的回复**（下一个节点），
     * **助手消息重做的是自身**——两者的共同点是"基线不含目标节点"。
     *
     * @param scope [RegenerateScope.THIS_ONLY] 新回复落成目标节点的**候选**（下游共享）；
     *   [RegenerateScope.INCLUDE_FOLLOWING] **非破坏分支**（树形分支 P1，设计稿 §四.2）：
     *   激活叶子收回到分支点，新回复经 [mergeGenerationMessages] 开出新子树——旧回复与其下游
     *   留在旧兄弟子树，数据零丢失（因此无需警告确认、无需撤销机制）。
     *   默认 [RegenerateScope.INCLUDE_FOLLOWING]（web/API 调用方保持默认；UI 总是显式传入）。
     */
    fun regenerateAtMessage(
        conversationId: Uuid,
        message: UIMessage,
        scope: RegenerateScope = RegenerateScope.INCLUDE_FOLLOWING,
        interactive: Boolean = false,
    ) {
        val session = getOrCreateSession(conversationId)
        if (groupCompressionBlocksHistory(session)) return
        session.getJob()?.cancel()
        // 重新生成：上一轮的标题/建议在飞请求一并作废（连点不再叠并发、不白烧 token）
        auxJobs.cancelAll(conversationId)

        // 重新生成 = 用户发起的**新一轮尝试**（往往正是因为上一轮卡住/不满意）：
        // 护栏历史一并清空，让新尝试从干净的额度开始，避免上一轮的重复记录误伤本次。
        // 含换新后台任务归属令牌：被顶掉的那一轮若起过后台任务，它的取消回调用旧令牌收尾。
        session.beginNewTurn()
        // 用户在 App 里手动重生成 = App 交互回合：与发送同权装配 phone_use。
        // 否则工具表缺 phone_use 而旧候选的历史里带着调用，模型模仿重发只会拿到
        // 「Tool not available」错误结果（design-phone-use.md §2.3 的重生成豁免修正）。
        session.phoneUseAllowedForTurn = true

        val job = appScope.launch {
            try {
                val conversation = session.state.value
                val nodeIndex = conversation.nodeIndexOfMessage(message.id)
                    ?: throw NotFoundException("Message not found")
                val replyNodeIndex = regenerateReplyNodeIndex(
                    nodeIndex = nodeIndex,
                    isUserMessage = message.role == MessageRole.USER,
                )

                // scope B：把激活叶子收回到分支点（路径上目标节点的前一个）。
                // 之后基线 = 收短后的全量路径，流式新回复经 id 合并超出路径尾部 →
                // 新建节点挂到分支点之下 = 旧回复的兄弟，旧子树原样保留。
                // replyNodeIndex == 0（助手消息在根的极角落）无法表达「空路径」，
                // 退化为候选追加（下游共享，数据不丢；见设计稿实施笔记）。
                val branchRoot = scope == RegenerateScope.INCLUDE_FOLLOWING && replyNodeIndex > 0
                if (branchRoot) {
                    val branchParentId = conversation.pathNodes().getOrNull(replyNodeIndex - 1)?.id
                    saveConversation(conversationId, conversation.copy(activeLeafNodeId = branchParentId))
                }

                // THIS_ONLY：基线不含目标节点 → 新回复作为该节点的候选追加；
                // scope B（已收短路径）：全量基线（允许自动压缩），新回复开新子树。
                handleMessageComplete(
                    conversationId,
                    interactive = interactive && (branchRoot || nodeIndex == conversation.pathNodes().lastIndex),
                    groupSpeakerId = if (conversation.groupChat != null) requireNotNull(conversation.pathNodes().getOrNull(replyNodeIndex)?.currentMessage?.groupSpeakerId) { "群聊回复缺少发言者身份" } else null,
                    messageRange = if (branchRoot) {
                        null
                    } else {
                        regenerateBaselineRange(
                            replyNodeIndex,
                            getConversationFlow(conversationId).value.pathNodes().size,
                        )
                    },
                )

                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                addError(e, conversationId, title = context.getString(R.string.error_title_regenerate_message))
            }
        }

        session.setJob(job)
    }

    /**
     * 手动「继续生成」：把一条**输出不完整**的助手消息接着写下去。
     *
     * 与 [regenerateAtMessage] 的区别（为什么不能复用它）：重生成是「重开一个候选」，会把原内容
     * 丢到候选列表里；续写是「同一条消息往下写」——基线取到那条消息为止（末尾就是它），
     * 流式新增文本由 `StreamChunkHandler` 按同角色追加规则拼进**同一条**消息。
     *
     * 提示词按结束状态选（与自动续写同一套判定）：裸断流用 [CONTINUE_INCOMPLETE_HINT]，
     * 撞输出上限用 [CONTINUE_TRUNCATED_HINT]。
     */
    fun continueMessage(conversationId: Uuid) {
        val session = getOrCreateSession(conversationId)
        if (groupCompressionBlocksHistory(session)) return
        session.getJob()?.cancel()
        // 续写是用户发起的**新一轮尝试**（与重生成同理）：护栏额度重置 + 换新归属令牌。
        // 必须在 launch 之前同步执行（`setJob` 注册取消回调时要捕获令牌，见 beginNewTurn）。
        session.beginNewTurn()
        // 与重生成同理：App 交互回合装配 phone_use（历史里的旧调用会被模型模仿重发）
        session.phoneUseAllowedForTurn = true

        val job = appScope.launch {
            try {
                val conversation = session.state.value
                val last = conversation.currentMessages.lastOrNull()
                if (last == null || last.role != MessageRole.ASSISTANT) {
                    throw IllegalStateException("No assistant message to continue")
                }

                handleMessageComplete(
                    conversationId,
                    groupSpeakerId = if (conversation.groupChat != null) requireNotNull(last.groupSpeakerId) { "群聊回复缺少发言者身份" } else null,
                    initialRecoveryHint = if (isOutputLimitTruncation(last.finishReason)) {
                        CONTINUE_TRUNCATED_HINT
                    } else {
                        CONTINUE_INCOMPLETE_HINT
                    },
                )
                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                addError(e, conversationId, title = context.getString(R.string.error_title_regenerate_message))
            }
        }

        session.setJob(job)
    }

    // ---- 处理工具调用审批 ----

    /**
     * 待批的 Phone Use 超过 60s 无人处理：按拒绝落地。
     * 用户在此之前批准/拒绝时，计时到点会看到「已不再是 Pending」而自动作废。
     */
    private fun schedulePhoneUseApprovalTimeout(conversationId: Uuid, toolCallId: String) {
        appScope.launch {
            kotlinx.coroutines.delay(PHONE_USE_APPROVAL_TIMEOUT_MS.inWholeMilliseconds)
            val session = sessions[conversationId] ?: return@launch
            val stillPending = session.state.value.currentMessages.any { message ->
                message.getTools().any {
                    it.toolCallId == toolCallId && it.isPending && it.toolName == PHONE_USE_TOOL_NAME
                }
            }
            if (stillPending) {
                handleToolApproval(
                    conversationId = conversationId,
                    toolCallId = toolCallId,
                    approved = false,
                    reason = PHONE_USE_APPROVAL_TIMEOUT_REASON,
                )
            }
        }
    }

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
        /**
         * 跳过（design-ask-user-interrupt §6）：工具结果直接写 `status=skipped` 的
         * 合成输出（与 `cancelToolByUser` 同形态），卡片置为 Denied(用户已跳过此步骤)。
         * output 已填 ⇒ isExecuted=true ⇒ 续跑时不再执行该工具，直接带结果推进。
         */
        skip: Boolean = false,
    ) {
        val session = getOrCreateSession(conversationId)
        // 等待前一份审批保存之前捕获目标。重复点击不能批准续跑后新出现的同 ID 调用。
        val target = pendingApprovalCalls(session.state.value.currentMessages).singleOrNull { it.tool.toolCallId == toolCallId }
            ?: return
        val owner = session.backgroundTaskOwner
        if (owner.startsWith("sched:") && session.getJob() != null && isMemoryTool(target.tool.toolName) && answer == null) {
            scheduledMemory.resolve(session, target.queueKey(owner), approved && !skip)
            return
        }
        val previousJob = session.getJob()

        val job = appScope.launch {
            try {
                // 串行化审批落地：等前任决策保存完成后再应用本决策——连续审批不互相打断
                //（55506496 修复：旧实现 setJob 会 cancel 前任 → 连续工具审批丢失）。
                afterPreviousGeneration(previousJob) {
                    val conversation = session.state.value
                    val pending = conversation.resolveApprovalTarget(target) ?: return@afterPreviousGeneration
                    // Phone Use：批准 = 本轮后续动作也不再问；拒绝 = 本轮后续变更动作不再装配。
                    if (pending.tool.toolName == PHONE_USE_TOOL_NAME) {
                        if (approved && !skip) {
                            session.phoneUseApprovedForTurn = true
                        } else {
                            session.phoneUseDeniedForTurn = true
                        }
                    }
                    val decidedConversation = conversation.withToolDecision(pending, approved, reason, answer, skip)

                    // 持久化移 IO 线程：Room 写 + 深拷贝不在主线程执行
                    withContext(Dispatchers.IO) {
                        saveConversation(conversationId, decidedConversation)
                    }

                    // Check if there are still pending tools（用批量决策后的树：同批 phone_use 已一并落地）
                    val hasPendingTools = decidedConversation.currentMessages.any { message ->
                        message.parts.any { part ->
                            part is UIMessagePart.Tool && part.isPending
                        }
                    }

                    // Only continue generation when all pending tools are handled
                    if (!hasPendingTools) {
                        // β: yield 让出主线程，先让"批准状态更新 → Compose 重组"完成渲染，
                        // 再重启生成，避免状态更新与生成首帧双重组在同一帧竞争主线程（交互卡顿）
                        yield()
                        resumeAfterGroupApproval(conversationId, pending.groupSpeakerId, approved && !skip)
                    }

                    _generationDoneFlow.emit(conversationId)
                }
            } catch (e: Exception) {
                addError(e, conversationId, title = context.getString(R.string.error_title_tool_approval))
            }
        }

        session.setJob(job, cancelPrevious = false)
    }

    /** 拼装预览与预热（由 [chatServiceModule] 装配）。 */
    fun prewarmPromptTokenCounts(conversationId: Uuid, labels: PromptInspectionLabels) =
        promptInspection.prewarmPromptTokenCounts(conversationId, labels)

    suspend fun inspectPromptAssembly(
        conversationId: Uuid,
        labels: PromptInspectionLabels,
        onPartial: ((PromptInspection) -> Unit)? = null,
        caller: String = "unknown",
    ): PromptInspection? =
        promptInspection.inspectPromptAssembly(conversationId, labels, onPartial, caller)

    private companion object {
        /** Phone Use 首次变更动作的审批等待上限：无人应答自动拒绝，避免挂住生成 */
        val PHONE_USE_APPROVAL_TIMEOUT_MS = 60.seconds
        const val PHONE_USE_APPROVAL_TIMEOUT_REASON =
            "Phone Use approval timed out after 60 seconds. Ask the user before operating the phone again."
    }

    /** 极轻量的预览头信息：只读会话快照的条数，不触发任何组装/分词。 */
    fun promptInspectMessageCount(conversationId: Uuid): Int? =
        runCatching { getConversationFlow(conversationId).value.currentMessages.size }.getOrNull()

    // ---- 处理消息补全 ----

    /**
     * 批量批准当前所有待批准的工具调用（方案 C：减少逐条批准次数，缓解大量命令场景下的 ANR）。
     */
    fun handleApproveAllPending(conversationId: Uuid) {
        val session = getOrCreateSession(conversationId)
        val owner = session.backgroundTaskOwner
        if (owner.startsWith("sched:") && session.getJob() != null) {
            val pending = pendingScheduledMemoryTools(session.state.value.currentMessages, owner)
            if (pending.isNotEmpty()) {
                pending.forEach { scheduledMemory.resolve(session, it.toolCallId, true) }
                return
            }
        }
        session.getJob()?.cancel()

        val job = appScope.launch {
            try {
                val batch = session.state.value.approveAllPendingTools {
                    session.phoneUseApprovedForTurn = true
                } ?: return@launch
                withContext(Dispatchers.IO) {
                    saveConversation(conversationId, batch.conversation)
                }

                // 批量批准后没有 pending，继续生成
                // β: yield 让出主线程，先完成"批量批准状态 → 重组"渲染，再重启生成
                yield()
                resumeAfterGroupApproval(conversationId, batch.groupSpeakerId)
                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                addError(e, conversationId, title = context.getString(R.string.error_title_tool_approval))
            }
        }

        session.setJob(job)
    }

    private suspend fun resumeAfterGroupApproval(conversationId: Uuid, speakerId: Uuid?, approved: Boolean = true) {
        val session = getOrCreateSession(conversationId)
        if (session.state.value.groupChat == null) {
            handleMessageComplete(conversationId, resumeToolApproval = true)
            return
        }
        groupDiscussionCoordinator.resumeAfterGroupApproval(conversationId, speakerId, approved)
    }

    private val generationRunner by lazy {
        ChatGenerationRunner(
            toolApprovalReviewer = toolApprovalReviewer,
            sessionStore = sessionStore,
            generationHandler = generationHandler,
            generationRequestFactory = generationRequestFactory,
            workspaceNoticeInbox = workspaceNoticeInbox,
            schedulePhoneUseApprovalTimeout = ::schedulePhoneUseApprovalTimeout,
            consumeSteering = { session, owner, live ->
                messageDispatcher.consumeMidTurnSteeringAtStep(session, owner, live)
            },
            context = context,
            scheduledEvidence = scheduledEvidence,
            appEventBus = appEventBus,
            errorReporter = errorReporter,
            checkpointGeneratingNode = conversationRepo::checkpointGeneratingNode,
        )
    }

    private val generationCompletion by lazy {
        ChatGenerationCompletion(
            sessions = sessionStore,
            suppressNotices = workspaceNoticeInbox::suppress,
            emitFallback = { appEventBus.tryEmit(it) },
            convertInlineImage = sessionFiles::convertBase64ImagePartToLocalFile,
            errors = errorReporter,
            string = context::getString,
            launchTitle = { id, conversation ->
                launchAuxJob(id, AuxJobRegistry.Kind.TITLE) { generateTitle(id, conversation) }
            },
            launchSuggestion = { id, conversation ->
                launchAuxJob(id, AuxJobRegistry.Kind.SUGGESTION) { generateSuggestion(id, conversation) }
            },
        )
    }

    /** Only complete the unchanged, unanswered input. Never cancel another job or re-enqueue the user. */
    internal fun retryGenerationFailure(record: app.androidrik.rikkahub.data.repository.GenerationFailure) {
        val session = sessions[record.conversationId] ?: return
        val store = conversationRepo.generationFailures ?: return
        synchronized(session) {
            if (!store.isCurrent(record) || !session.canRetryFailure(record)) return
            auxJobs.cancelAll(session.id)
            session.beginNewTurn()
            session.phoneUseAllowedForTurn = true
            val job = appScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                if (!store.isCurrent(record) || !session.canRetryFailure(record, coroutineContext[Job])) return@launch
                handleMessageComplete(session.id, interactive = true)
                _generationDoneFlow.emit(session.id)
            }
            session.setJob(job)
            job.start()
        }
    }

    private suspend fun handleMessageComplete(
        conversationId: Uuid,
        messageRange: ClosedRange<Int>? = null,
        /** 首轮续写/补救提示（手动「继续生成」用；见 [continueMessage]） */
        initialRecoveryHint: String? = null,
        groupSpeakerId: Uuid? = null,
        groupParameters: GroupTurnParameters? = null,
        resumeGroupTools: Boolean = false,
        resumeToolApproval: Boolean = false,
        groupDecisionAnnotation: UIMessageAnnotation.GroupTurnDecision? = null,
        groupTurnGuidance: String? = null,
        groupMaxStepsOverride: Int? = null,
        groupRequestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver? = null,
        interactive: Boolean = false,
    ) {
        val activeSession = getOrCreateSession(conversationId)
        val turn = activeSession.currentTurn
        if (interactive) turn.interactiveReply = true
        val attempt = if (interactive || (resumeToolApproval && turn.interactiveReply)) {
            GenerationFailureAttempt.begin(conversationRepo.generationFailures, activeSession)
        } else null
        activeSession.replyMessageId.value = null
        val viewportJob = activeSession.getJob()
        activeSession.replyViewport.value = null
        val options = ChatGenerationOptions(
            messageRange = messageRange,
            initialRecoveryHint = initialRecoveryHint,
            groupSpeakerId = groupSpeakerId,
            groupParameters = groupParameters,
            resumeGroupTools = resumeGroupTools,
            resumeToolApproval = resumeToolApproval,
            groupDecisionAnnotation = groupDecisionAnnotation,
            groupTurnGuidance = groupTurnGuidance,
            groupMaxStepsOverride = groupMaxStepsOverride,
        )
        val base = generationRequestFactory.prepareBase(conversationId, activeSession, options) ?: return
        val settings = base.settings
        val groupContext = base.groupContext
        val model = base.model
        val senderName = base.senderName

        // 主线程分段计时（诊断 ANR 用）：AppScope 是 Dispatchers.Main，这条链路上的准备阶段
        // （读设置 / 载记忆 / 装工具 / 组装上下文）与逐块处理**都在主线程**。
        // 真机上出过一次 5 秒无响应，而现场只能说明"在数 token"（实测毫秒级），
        // 所以把各段耗时打进日志，让下一次复现能直接点名谁吃掉了主线程。
        val prepStartedAt = SystemClock.elapsedRealtime()

        runCatching {
            generationRequestFactory.preparePreCompression(conversationId, base)

            // 自动压缩（design §4.2 两层分工）：占用达阈值时先把早期历史摘要为检查点，
            // 再按发送窗口组装上下文。失败静默（不影响本次发送，limitContext 仍作兜底）。
            // 重生成历史消息时跳过（走完整轨迹，压缩不改变重生成语义）。
            val autoCompressAt = SystemClock.elapsedRealtime()
            if (!base.assistant.pureRequest && messageRange == null && groupContext == null) {
                maybeAutoCompress(conversationId, settings, model)
            }

            // start generating
            val session = getOrCreateSession(conversationId)
            val prepared = generationRequestFactory.prepareContext(
                conversationId = conversationId,
                session = session,
                base = base,
                options = options,
                prepStartedAt = prepStartedAt,
                autoCompressAt = autoCompressAt,
                viewportJob = viewportJob,
            )

            // ---- 中途自动压缩（上游 bcc649abc；本仓落点）----
            // 状态放在**本轮**（本函数调用）的作用域里：一次 handleMessageComplete = 一轮。
            // 与 loopGuard 等「挂 session、跨审批续跑累积」的护栏口径不同——这里要表达的是
            // 「本轮内不再重复压缩」，审批续跑(=新一轮调用)重新给次数更简单也更安全。
            val turnCompression = TurnCompression(
                conversationId = conversationId,
                settings = settings,
                model = model,
                processingStatus = session.processingStatus,
                compressingLabel = { context.getString(R.string.chat_page_compressing) },
                checkpoint = { request ->
                    compressToCheckpoint(
                        conversationId = conversationId,
                        windowTokens = request.windowTokens,
                        targetTokens = settings.autoCompressTargetTokens,
                        retainRatio = settings.autoCompressRetainPercent / 100.0,
                        keepRecentMessages = request.keepRecentMessages,
                        followModel = request.followModel,
                        midTurn = true,
                        compressAll = request.compressAll,
                        midTurnMessages = request.messages,
                    )
                },
                onFailure = { error ->
                    addError(
                        error = error,
                        conversationId = conversationId,
                        title = context.getString(R.string.error_title_compress_conversation),
                        autoDismiss = false,
                    )
                },
            )
            generationRunner.run(session, base, options, prepared, turnCompression, groupRequestObserver, attempt)
        }.onFailure {
            generationCompletion.failure(conversationId, senderName, groupRequestObserver != null, it, attempt)
        }.onSuccess {
            if (generationCompletion.success(conversationId, group = groupContext != null)) attempt?.success()
        }
    }

    private suspend fun finishInterruptedPendingTools(conversationId: Uuid, reason: InterruptReason) =
        sessionStore.finishInterruptedPendingTools(conversationId, reason)

    // ---- 生成标题 / 建议（P9 已拆出至 ChatAuxiliaryGenerator）----

    suspend fun generateTitle(
        conversationId: Uuid,
        conversation: Conversation,
        force: Boolean = false
    ): Boolean = auxiliaryGenerator.generateTitle(conversationId, conversation, force)

    suspend fun generateSuggestion(conversationId: Uuid, conversation: Conversation) =
        auxiliaryGenerator.generateSuggestion(conversationId, conversation)

    // ---- 上下文压缩（P10b 已拆出至 ChatCompressionController）----

    suspend fun previewCompressionPlan(
        conversationId: Uuid,
        windowTokens: Int,
        retainRatio: Double = COMPRESS_RETAIN_RATIO,
        keepRecentMessages: Int = 0,
    ): CompressionPreview? = compressionController.previewCompressionPlan(
        conversationId = conversationId,
        windowTokens = windowTokens,
        retainRatio = retainRatio,
        keepRecentMessages = keepRecentMessages,
    )

    suspend fun compressToCheckpoint(
        conversationId: Uuid,
        windowTokens: Int,
        additionalPrompt: String = "",
        targetTokens: Int = COMPRESS_TARGET_TOKENS,
        retainRatio: Double = COMPRESS_RETAIN_RATIO,
        keepRecentMessages: Int = 0,
        followModel: Model? = null,
        midTurn: Boolean = false,
        midTurnMessages: List<UIMessage>? = null,
        compressAll: Boolean = true,
        onProgress: (CompressionProgress) -> Unit = {},
        onSavings: ((CompressionSavings) -> Unit)? = null,
        groupRoundStart: Boolean = false,
        onRequestFinished: ((TokenUsage?) -> Unit)? = null,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver? = null,
    ): Result<CompressionSummary?> = compressionController.compressToCheckpoint(
        conversationId = conversationId,
        windowTokens = windowTokens,
        additionalPrompt = additionalPrompt,
        targetTokens = targetTokens,
        retainRatio = retainRatio,
        keepRecentMessages = keepRecentMessages,
        followModel = followModel,
        midTurn = midTurn,
        midTurnMessages = midTurnMessages,
        compressAll = compressAll,
        onProgress = onProgress,
        onSavings = onSavings,
        groupRoundStart = groupRoundStart,
        onRequestFinished = onRequestFinished,
        requestObserver = requestObserver,
    )

    suspend fun updateCompressionSummaryContent(
        conversationId: Uuid,
        summaryId: Long,
        content: String,
    ): Boolean = compressionController.updateCompressionSummaryContent(
        conversationId = conversationId,
        summaryId = summaryId,
        content = content,
    )

    suspend fun deleteCompressionCheckpoint(
        conversationId: Uuid,
        summaryId: Long,
    ): Boolean = compressionController.deleteCompressionCheckpoint(
        conversationId = conversationId,
        summaryId = summaryId,
    )

    private suspend fun maybeAutoCompress(
        conversationId: Uuid,
        settings: Settings,
        model: Model,
    ) = compressionController.maybeAutoCompress(conversationId, settings, model)

    private suspend fun maybePreCompress(conversationId: Uuid) =
        compressionController.maybePreCompress(conversationId)

    fun startManualCompression(params: ManualCompressionParams) =
        compressionController.startManualCompression(params)

    fun cancelManualCompression(conversationId: Uuid) =
        compressionController.cancelManualCompression(conversationId)

    private fun groupCompressionBlocksHistory(session: ConversationSession): Boolean =
        compressionController.groupCompressionBlocksHistory(session)

    // ---- 对话状态更新 ----

    private fun updateConversation(conversationId: Uuid, conversation: Conversation) {
        if (conversation.id != conversationId) return
        val session = getOrCreateSession(conversationId)
        if (conversation === session.state.value) return
        sessionFiles.checkFilesDelete(conversation, session.state.value)
        session.state.value = conversation
    }

    /** 流式生成高频更新专用：只刷新内存状态流，跳过全树文件差集扫描。 */
    private fun updateConversationStreaming(conversationId: Uuid, conversation: Conversation) {
        if (conversation.id != conversationId) return
        val session = getOrCreateSession(conversationId)
        if (conversation === session.state.value) return
        session.state.value = conversation
    }

    fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) {
        val current = getConversationFlow(conversationId).value
        updateConversation(conversationId, update(current))
    }

    suspend fun setConversationWorkspaceCwd(conversationId: Uuid, cwd: String?) =
        metadataEditor.setConversationWorkspaceCwd(conversationId, cwd)

    /** Update only an imported snapshot; never replace live message nodes while generating. */
    suspend fun updateConversationUpstreamConfig(
        conversationId: Uuid,
        update: (app.androidrik.rikkahub.data.model.UpstreamConversationConfig) ->
            app.androidrik.rikkahub.data.model.UpstreamConversationConfig,
    ) =
        metadataEditor.updateConversationUpstreamConfig(conversationId, update)

    /**
     * 元数据编辑的**统一落地入口**（置顶 / 移动助手 / **自动标题 / 聊天建议**等）。
     *
     * 为什么必须走这里而不是「读 DB → 改字段 → `saveConversation` 整对象写回」：
     * 后者对**活跃 session** 会用 DB 里的旧快照覆盖内存态 ⇒ 生成中途打星标/切助手
     * 会把已在流式接收的内容换掉（与「停止生成丢内容」同族，见 `ConversationSession.updateMetadata` 的说明）。
     * 自动标题与聊天建议是**数秒的网络请求**、且每轮自动触发——旧写法「生成完重新读 DB 再整对象
     * 写回」等于把请求发出那一刻的快照盖到内存态上，标题回来时在途正文消失。
     *
     * 三条约束：
     * - [update] 作用在**当前内存值**上（不接收外部快照）；
     * - [persist] 只写对应列（单列 UPDATE），不整对象写回；
     * - 会话**没有活跃 session 时**直接从 DB 读一次作为基线（此时内存态不存在，无覆盖之虞）。
     *
     * 决策本身在 [updateMetadataSafely]（顶层函数，便于单测覆盖「生成中回写不动消息」）。
     */
    private suspend fun updateConversationMetadata(
        conversationId: Uuid,
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) = updateMetadataSafely(
        session = sessions[conversationId],
        loadCurrent = { conversationRepo.getConversationById(conversationId) },
        update = update,
        persist = persist,
    )

    /**
     * goal 连跑（design-minechat-round2-adoption.md 批次 1）：`goal_set`/`goal_complete`
     * 工具的目标文本落地（统一元数据入口：单列 UPDATE + 内存态同步）。生成中经工具
     * execute 调用——`update` 作用在当前内存值上，在途正文不丢（见 [updateMetadataSafely]）。
     */
    suspend fun setConversationGoal(conversationId: Uuid, goal: String?) =
        metadataEditor.setConversationGoal(conversationId, goal)

    /**
     * goal 连跑运行态的可观察流（design-minechat-round2-adoption.md 批次 1，聊天页状态 dock 用）。
     * 无活跃 session 时返回恒 null 的流（dock 不显示）；session 空闲回收后状态随之消失。
     */
    fun observeGoalRunState(conversationId: Uuid): StateFlow<GoalRunController.State?> =
        sessions[conversationId]?.goalRun?.state ?: MutableStateFlow(null)

    /** G07 群聊讨论运行态（仅内存，重启清空，用于 ChatStatusDock 实时进度与停止/结束说明）。 */
    fun observeGroupDiscussionState(conversationId: Uuid): StateFlow<GroupDiscussionState?> =
        groupDiscussionCoordinator.observeGroupDiscussionState(conversationId)

    fun dismissGroupDiscussionState(conversationId: Uuid) =
        groupDiscussionCoordinator.dismissGroupDiscussionState(conversationId)

    /**
     * 切换会话置顶状态。
     *
     * 走统一元数据入口：`update` 作用在内存最新态（在途内容不丢），`persist` 只写 `is_pinned` 单列
     * ——避免历史上「只改 DB 单列、内存仍旧值，随后被整对象保存覆盖回旧值」的星标静默丢失。
     */
    suspend fun togglePinStatus(conversationId: Uuid) =
        metadataEditor.togglePinStatus(conversationId)

    /**
     * **手动**改标题（Web/API 入口）。
     *
     * 与 [generateTitle] 共用同一个落地入口 [updateConversationMetadata]：
     * `update` 作用在**当前内存值**上（生成中的在途正文原样保留），`persist` 只写 `title` 一列。
     *
     * 历史写法是 Web 路由自己「读 DB 整对象 → 改标题 → `saveConversation`」：
     * 对活跃 session 那等于用 DB 旧快照覆盖内存态（在途正文消失），而且内存里仍是旧标题，
     * 下一次整对象保存还会把刚改好的标题**再写回去**（内存/库各持一版，静默回退）。
     */
    suspend fun setConversationTitle(conversationId: Uuid, title: String) =
        metadataEditor.setConversationTitle(conversationId, title)

    /**
     * **手动**改会话级提示词注入绑定（Web/API 入口；同 [setConversationTitle] 的理由）。
     *
     * 两列由同一次编辑决定 ⇒ 内存态一次换好、库里一条语句写两列（[ConversationRepository.updateConversationInjections]）。
     */
    suspend fun setConversationInjections(
        conversationId: Uuid,
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
    ) =
        metadataEditor.setConversationInjections(conversationId, modeInjectionIds, lorebookIds)

    /**
     * 安全写入对话级系统提示词（Batch B2）：
     * - 已落库（含正在流式生成）会话：仅单列更新 `custom_system_prompt`，保留在途正文；
     * - 未落库空会话且设置非空提示词：`affected == 0` 时退回 `saveConversation(..., force = true)` 建行。
     */
    suspend fun setConversationSystemPrompt(
        conversationId: Uuid,
        prompt: String?,
    ) {
        val normalized = prompt?.ifBlank { null }
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(customSystemPrompt = normalized) },
            persist = { updated ->
                val affected = conversationRepo.updateConversationCustomSystemPrompt(
                    conversationId = conversationId,
                    prompt = updated.customSystemPrompt,
                )
                if (affected == 0 && !updated.customSystemPrompt.isNullOrBlank()) {
                    saveConversation(conversationId, updated, force = true)
                }
            },
        )
    }

    /**
     * 切换会话级「不使用记忆」（隐身对话；见 `docs/design/design-memory-discipline.md` §4.4）。
     *
     * 与 [togglePinStatus] 同款：内存态与库各写一次、用同一个新值。
     * 生效面 = **不注入记忆（含清单层）+ 不装配记忆工具**（下一次请求起）。
     */
    suspend fun setConversationMemoryDisabled(conversationId: Uuid, disabled: Boolean) =
        metadataEditor.setConversationMemoryDisabled(conversationId, disabled)

    /**
     * 切换隐藏会话（隐形会话的手动开关；`docs/design/design-proactive-task-management.md` §二.3）。
     *
     * 与 [setConversationMemoryDisabled] 同款：内存态与库各写一次、用同一个新值。
     * 「移出隐藏」（false）= 收养进列表；「移入隐藏」（true）数据层支持，v1 UI 只露出移出。
     */
    suspend fun setConversationHidden(conversationId: Uuid, hidden: Boolean) =
        metadataEditor.setConversationHidden(conversationId, hidden)

    /**
     * 设置**本会话**的导出显示覆盖（`null` = 恢复跟随全局设置；只影响 PNG/Markdown/HTML 渲染）。
     *
     * 与 [setConversationHidden] 同款：走统一元数据原语，内存态与库各写一次、用同一个值。
     * 只写单列的原因是列表轻投影不带该列 —— 见 `ConversationDAO.updateExportDisplayConfig`。
     */
    suspend fun setConversationExportDisplayConfig(
        conversationId: Uuid,
        config: ExportDisplayConfig?,
    ) =
        metadataEditor.setConversationExportDisplayConfig(conversationId, config)

    /**
     * 设置**按消息覆盖的导出显示**（`messageId → config` 整张 map 替换；空 map = 全部清除）。
     *
     * 多选设置/清除都以整张 map 一次写入：要么全生效、要么全不生效，不会留下「半套覆盖」。
     * 优先级仍是 消息覆盖 > 会话覆盖 > 全局（见 `data/export/ExportDisplayLabel.kt`）。
     */
    suspend fun setConversationExportDisplayOverrides(
        conversationId: Uuid,
        overrides: Map<String, ExportDisplayConfig>,
    ) =
        metadataEditor.setConversationExportDisplayOverrides(conversationId, overrides)

    /** 单聊会话级配置覆写（`null` = 恢复继承助手默认）。 */
    suspend fun setConversationSessionOverrides(
        conversationId: Uuid,
        overrides: app.androidrik.rikkahub.data.model.SessionOverrides?,
    ) =
        metadataEditor.setConversationSessionOverrides(conversationId, overrides)

    /** 会话锁内读取最新覆写后原子变换写回，避免连续点击覆盖前一次修改。 */
    suspend fun updateConversationSessionOverrides(
        conversationId: Uuid,
        transform: (app.androidrik.rikkahub.data.model.SessionOverrides) -> app.androidrik.rikkahub.data.model.SessionOverrides,
    ) =
        metadataEditor.updateConversationSessionOverrides(conversationId, transform)

    /**
     * 设置会话级权限三档（空会话与群聊在服务层强制锁档）。
     * 降档立即终止在跑生成轮次（保留已提交输出，不强杀已起后台进程，但后续禁新起）。
     */
    suspend fun setConversationPermissionMode(
        conversationId: Uuid,
        mode: app.androidrik.rikkahub.data.model.SessionPermissionMode,
    ) {
        val session = sessions[conversationId] ?: return
        session.immediateSendMutex.withLock {
            if (session.deleting || sessions[conversationId] !== session) return
            session.withRefSuspend {
                val current = session.state.value
                if (current.messageNodes.isEmpty() || current.groupChat != null || current.permissionMode == mode) return
                // 与发消息共用锁，避免等待落库期间换轮后误停新任务。
                val downgrade = current.permissionMode.isDowngradeTo(mode)
                if (downgrade) session.taskHandoffInProgress = true
                try {
                    if (downgrade) stopCoordinator.stopForPermissionDowngradeLocked(session)
                    metadataEditor.setConversationPermissionMode(conversationId, mode)
                } finally {
                    // 停止流程会触发后台结果投递。等工具回执和新权限都落地后再处理它们。
                    if (downgrade) {
                        session.taskHandoffInProgress = false
                        workspaceNoticeInbox.request()
                    }
                }
            }
        }
    }

    /** 刷新该助手全部会话的记忆锚点，返回更新的会话数。传递实时视图，读取记忆后再遍历。 */
    suspend fun refreshFrozenAnchorsForAssistant(assistantId: Uuid): Int =
        anchorManager.refreshFrozenAnchorsForAssistant(assistantId, sessions)

    /** 只固化当前对话，返回写入的锚点条数。 */
    suspend fun freezeAnchorsForConversation(conversationId: Uuid, assistantId: Uuid): Int =
        anchorManager.freezeAnchorsForConversation(conversationId, assistantId)

    suspend fun moveConversationsToAssistant(
        ids: Collection<Uuid>,
        targetAssistantId: Uuid,
    ): AssistantMoveResult = organizer.moveConversationsToAssistant(ids, targetAssistantId)

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) =
        organizer.moveConversationToAssistant(conversationId, assistantId)

    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) =
        organizer.moveConversationToFolder(conversationId, folderId)

    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean =
        organizer.hasGeneratingConversationInFolder(folderId, sessions.values)

    suspend fun deleteFolder(folderId: Uuid) = organizer.deleteFolder(folderId, sessions.values)

    suspend fun saveConversation(conversationId: Uuid, conversation: Conversation, force: Boolean = false) {
        val exists = conversationRepo.existsConversationById(conversation.id)
        if (!force && !exists && conversation.title.isBlank() && conversation.messageNodes.isEmpty()) {
            return // 新会话且为空时不保存
        }

        val updatedConversation = conversation.copy()

        // 节点移除时清理对应收藏（#2299 同构，上游 3733bac8f）：用内存态 previous/current
        // 差集，删消息、压缩截断、重新生成截断等所有经 saveConversation 的移除路径都覆盖。
        // 重新生成的撤销恢复虽会把节点写回，但收藏已随移除清理（上游同语义）。
        val previousNodes = getConversationFlow(conversationId).value.messageNodes
        val removedNodeIds = if (previousNodes.isEmpty()) {
            emptyList()
        } else {
            val currentNodeIds = conversation.messageNodes.mapTo(HashSet()) { it.id }
            previousNodes.map { it.id }.filterNot { it in currentNodeIds }
        }
        if (removedNodeIds.isNotEmpty()) {
            conversationRepo.deleteNodeFavorites(conversation.id, removedNodeIds)
        }

        updateConversation(conversationId, updatedConversation)

        if (!exists) {
            conversationRepo.insertConversation(updatedConversation)
        } else {
            // 阶段 3：删除只来自本处显式差集；repo 不再用「库 − 内存」推导，
            // 否则稀疏加载后未加载的前缀会被误删。
            conversationRepo.updateConversation(updatedConversation, removedNodeIds)
        }
        // Only explicit removals from the loaded window. Switching candidates is not a deletion.
        conversationRepo.generationFailures?.takeIf { it.mayHaveRecords(conversationId) }?.let { store ->
            val removed = removedFailureMessageIds(previousNodes, updatedConversation.messageNodes)
            if (removed.isNotEmpty()) store.removeMessages(conversationId, removed)
        }
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) = translationController.translateMessage(conversationId, message, targetLanguage)

    // ---- 消息操作 ----

    /**
     * 编辑消息（树形分支 P1，设计稿 §四.4）。
     *
     * @param keepFollowing 「保留后续」开关（仅激活路径上有下游时 UI 才显示）：
     *   **true（默认）** = 现 `editMessage` 语义，编辑落成所在节点的**候选**追加，下游共享（容忍错配）；
     *   **false** = **纯分支**——新建被编辑节点的**兄弟节点**承载新版本并切换激活叶子过去，
     *   下游归旧版本（独立时间线）。与 scope B 共用「兄弟化」原语；下游计数为 0 时退化为候选追加
     *   （叶子编辑无下游可保留，两种路由等价）。
     */
    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>,
        keepFollowing: Boolean = true,
    ) = messageEditor.editMessage(conversationId, messageId, parts, keepFollowing)

    /** [fromLastCheckpoint] 为 true 时不带最近一次压缩之前的消息 */
    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
        fromLastCheckpoint: Boolean = false,
    ): Conversation = messageEditor.forkConversationAtMessage(conversationId, messageId, fromLastCheckpoint)

    /**
     * 「压缩后在新会话继续」（过渡措施）：把当前压缩窗口（摘要 + 边界之后的原文）整体复制成
     * 一个新会话，旧会话原样保留为归档。
     *
     * 与 [forkConversationAtMessage] 的差别：复制的是窗口尾巴而非路径前缀，并在根部落一条
     * 真正的检查点消息节点（[UIMessage.isContextCheckpoint]），新会话节点数从 N 降到
     * 「尾巴 + 1」，旧会话的 7000 条历史不参与新会话的加载与路径计算。
     *
     * 返回 null 表示当前没有有效压缩窗口或边界后没有可保留原文。
     */
    suspend fun forkConversationFromCompressionWindow(conversationId: Uuid): Conversation? =
        messageEditor.forkConversationFromCompressionWindow(conversationId)

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) = messageEditor.selectMessageNode(conversationId, nodeId, selectIndex)

    /**
     * 分支切换（时间线切换，树形分支 P1 设计稿 §五.1/§7.2）：把激活叶子切到 [nodeId]
     * 子树的「最近更新叶子」（沿后代消息 createdAt 取 max，无额外状态）——整条下游随之换新。
     * 候选选择仍走 [selectMessageNode]（selectIndex，同一节点内）。
     */
    suspend fun switchMessageBranch(
        conversationId: Uuid,
        nodeId: Uuid,
    ) = messageEditor.switchMessageBranch(conversationId, nodeId)

    /**
     * 树内分叉（树形分支 P2，设计稿 §7.3/§四.2）：在 [messageId] 所在节点处**开新时间线**。
     * 变换见 `Conversation.withBranchForkAt`（可单测）；零文件拷贝，区别于
     * [forkConversationAtMessage] 的整会话复制。
     */
    suspend fun forkBranchAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
    ) = messageEditor.forkBranchAtMessage(conversationId, messageId)

    /**
     * 剪枝指定节点及整个子树（树形分支 P2，设计稿 §7.3 树视图入口）：节点内全部候选一并移除，
     * 激活叶子在子树内时由 `pruneSubtree` 收回。破坏性——UI 层负责确认弹窗。
     */
    suspend fun deleteNodeSubtree(
        conversationId: Uuid,
        nodeId: Uuid,
    ) = messageEditor.deleteNodeSubtree(conversationId, nodeId)

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) = messageEditor.deleteMessage(conversationId, messageId, failIfMissing)

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) = messageEditor.deleteMessage(conversationId, message)

    fun clearTranslationField(conversationId: Uuid, messageId: Uuid) =
        translationController.clearTranslationField(conversationId, messageId)

    /**
     * #1929 编辑思考过程：按 messageId + Reasoning part 的创建时刻**原地**替换推理文本。
     *
     * 刻意**不复用** [editMessage]——它有三个对「只改推理」而言错误的副作用：新建分支、
     * 跑 USER 作用域预处理（正则）、按 `MAX_USER_INPUT_CHARS` 截断（助手长推理会被悄悄剪短）。
     * 这里与 [withMessageTranslation] 同样保留原有候选结构。
     * - **原地改**：分支结构与 `selectIndex` 不动；
     * - 只替换目标 Reasoning part 的文本，**createdAt/finishedAt 保留**（“思考了 X 秒”不失真）；
     * - 其余 part 一个不动；
     * - 目标消息/part 找不到时是**无操作**（不是错误——界面与数据并发变化时的兜底）。
     *
     * 代价（有意识接受）：编辑会改动已发送历史的某个前缀 ⇒ 该处之后的 prompt cache
     * 失效。用户主动动作、可接受。
     */
    suspend fun updateMessageReasoning(
        conversationId: Uuid,
        messageId: Uuid,
        reasoningCreatedAt: kotlin.time.Instant,
        reasoningText: String,
    ) = messageEditor.updateMessageReasoning(conversationId, messageId, reasoningCreatedAt, reasoningText)

    private fun killBackgroundTasksOfCancelledTurn(owner: String) {
        workspaceNoticeInbox.suppress(owner)
        turnTasks.killBackgroundTasksOfCancelledTurn(owner)
    }

    private val stopCoordinator: GenerationStopCoordinator by lazy {
        GenerationStopCoordinator(
            sessions = sessionStore,
            turnTasks = turnTasks,
            suppressNotices = workspaceNoticeInbox::suppress,
            suppressAndPersist = workspaceNoticeInbox::suppressAndPersist,
            requestNoticeDelivery = { noticeRequests.trySend(Unit) },
            killBackgroundTasksOfCancelledTurn = ::killBackgroundTasksOfCancelledTurn,
            interruptionNotice = { context.getString(R.string.chat_generation_interrupted_notice) },
            convertInlineImage = sessionFiles::convertBase64ImagePartToLocalFile,
        )
    }

    // 停止当前会话生成任务（不清理会话缓存）
    //
    // @param persistStoppedContent 停止后是否把**已生成的部分**落库（默认 true）。
    //   调用方若紧接着会自己写库（如撤销截断要覆盖成 restored），传 false 免一次多余写入。
    // @param reason 谁打断了这一轮（2026-10-13 用户拍板：**两条路径都写 `Denied`**，只是理由不同）。
    //   默认 `UserCancelled` 保持「点停止」的既有语义；插队发送走 `QueueJumped`。
    //   ⚠️ 注意这与历史行为**有意不同**：`cancelToolByUser` 原先注释写明「不再标 Denied」，
    //   结果是审批卡片静默收掉、只留 `status:"cancelled"` 的工具结果；现在会显示成「已拒绝 + 理由」。
    suspend fun stopGeneration(
        conversationId: Uuid,
        persistStoppedContent: Boolean = true,
        reason: InterruptReason = InterruptReason.UserCancelled,
        preserveTasks: Boolean = false,
    ) {
        val session = sessions[conversationId] ?: return
        session.immediateSendMutex.withLock {
            if (session.deleting || sessions[conversationId] !== session) return
            session.withRefSuspend {
                stopGenerationLocked(session, persistStoppedContent, reason, preserveTasks)
            }
        }
    }

    // 插队、删除及手动停止共用同一把非重入锁，保护整个停止流程（含待审批工具落库）。
    private suspend fun stopGenerationLocked(
        session: ConversationSession,
        persistStoppedContent: Boolean,
        reason: InterruptReason = InterruptReason.UserCancelled,
        preserveTasks: Boolean = false,
    ) = stopCoordinator.stopGenerationLocked(session, persistStoppedContent, reason, preserveTasks)
}
