package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.data.ai.isNaturalInvitation
import app.androidrik.rikkahub.data.scheduled.canReceiveNaturalContact
import app.androidrik.rikkahub.data.scheduled.allowsNaturalModel
import app.androidrik.ai.ui.canResumeToolExecution
import app.androidrik.rikkahub.data.ai.tools.attachedDocuments
import app.androidrik.ai.ui.semanticRole
import app.androidrik.rikkahub.data.ai.ContextBudgetGuard
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.SharedMemorySession
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.ai.forMemoryResume
import app.androidrik.rikkahub.data.ai.forChatRequest
import app.androidrik.rikkahub.data.ai.hasScheduledMemoryTrigger
import app.androidrik.rikkahub.data.ai.memoryContext
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.ai.tools.GroupToolAccess
import app.androidrik.rikkahub.data.ai.tools.PluginToolsRejectedListener
import app.androidrik.rikkahub.data.ai.tools.restoreGroupToolEvidence
import app.androidrik.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import app.androidrik.rikkahub.data.ai.transformers.TransformerChains
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTiming
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.GroupMemoryEntry
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.MemoryChatSource
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.resolveEffectiveSessionConfig
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.model.withGroupReplyPlaceholder
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.workspace.ExecutionScope
import app.androidrik.workspace.WorkspaceTaskNoticeTarget
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

internal data class ChatGenerationOptions(
    val messageRange: ClosedRange<Int>? = null,
    val initialRecoveryHint: String? = null,
    val groupSpeakerId: Uuid? = null,
    val groupParameters: GroupTurnParameters? = null,
    val resumeGroupTools: Boolean = false,
    val resumeToolApproval: Boolean = false,
    val groupDecisionAnnotation: UIMessageAnnotation.GroupTurnDecision? = null,
    val groupTurnGuidance: String? = null,
    val groupMaxStepsOverride: Int? = null,
) {
    // THIS_ONLY retains downstream nodes. Decide the request policy from the same prefix sent to the model.
    fun promptMessages(conversation: Conversation): List<UIMessage> {
        val messages = conversation.currentMessages
        val range = messageRange ?: return messages
        return messages.subList(range.start, range.endInclusive + 1)
    }
}

internal data class PreparedGenerationBase(
    val settings: Settings,
    val initialConversation: Conversation,
    val groupContext: GroupChatContext?,
    val assistant: Assistant,
    val model: Model,
    val scheduled: Boolean,
    val senderName: String,
    val useExternalWebSearch: Boolean,
    val permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
    val naturalContact: Boolean = false,
)

internal data class ToolAssemblyRequest(
    val sharedMemory: SharedMemorySession?,
    val imageMessages: List<UIMessage>,
    val settings: Settings,
    val assistant: Assistant,
    val model: Model,
    val workspaceCwd: String?,
    val conversationId: String,
    val turnOwner: ExecutionScope?,
    val workspaceNoticeTarget: WorkspaceTaskNoticeTarget?,
    val awaitBackgroundTasks: suspend () -> List<String>,
    val memoryDisabled: Boolean,
    val allowPhoneUse: Boolean,
    val goalRun: GoalRunController,
    val onGoalPersist: suspend (String?) -> Unit,
    val onPluginToolsRejected: PluginToolsRejectedListener,
    val groupAccess: GroupToolAccess?,
    val permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
    /** 本轮可见历史里的附件（未按压缩检查点裁剪）：read_document 只能读到这些附件 */
    val documents: List<app.androidrik.ai.ui.UIMessagePart.Document> = emptyList(),
    val chatSource: MemoryChatSource? = null,
)

internal class PreparedChatGeneration(
    val conversation: Conversation,
    val promptMessages: List<UIMessage>,
    val generationMessages: List<UIMessage>,
    val generationTurn: ConversationTurn,
    val loadedMemories: List<AssistantMemory>,
    val sharedMemory: SharedMemorySession?,
    val assembledTools: List<Tool>,
    val frozenAnchorIds: Set<String>?,
    val worldBookTimingSession: WorldBookTimingSession?,
    val transformerChains: TransformerChains,
    val compressionWindow: Conversation.CompressionWindow?,
    val contextGuard: ContextBudgetGuard,
    val maxSteps: Int,
    val mayNeedScheduledMemorySync: Boolean,
    val scheduledMemorySyncAvailable: Boolean,
    val permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
) {
    val generationOwner: String
        get() = generationTurn.owner
}

internal interface GenerationMemoryGateway {
    suspend fun loadMemories(assistant: Assistant): List<AssistantMemory>
    suspend fun openSharedMemory(
        assistant: Assistant,
        disabled: Boolean,
        scheduled: Boolean,
        ownPublicIds: Set<String>,
        stillEnabled: () -> Boolean,
    ): SharedMemorySession?

    suspend fun ensureFrozenAnchors(
        conversationId: Uuid,
        conversation: Conversation,
        memories: List<AssistantMemory>,
    ): Set<String>

    suspend fun ensureFrozenFileAnchors(conversation: Conversation, storeId: String): Set<String>
    suspend fun loadWorldBookTimingState(conversationId: Uuid): WorldBookTimingState
    fun persistWorldBookTimingState(conversationId: Uuid, state: WorldBookTimingState?)
}

internal interface GenerationToolGateway {
    fun hasAvailableMcpTools(enabledServerIds: Set<Uuid>? = null): Boolean
    fun snapshotTransformers(): TransformerChains
    suspend fun assembleTools(request: ToolAssemblyRequest): List<Tool>
    suspend fun collectAwaitableBackgroundTasks(conversationId: Uuid, session: ConversationSession): List<String>
    suspend fun persistGoal(conversationId: Uuid, goal: String?)
    suspend fun changeGroupMemory(
        conversationId: Uuid,
        change: GroupMemoryChange,
        actor: GroupChatContext,
    ): GroupMemoryEntry?
}

internal interface GenerationRequestStrings {
    val noModelError: String
    val generationErrorTitle: String
    val defaultAssistantName: String
    val toolsWarning: String
    val toolUnavailableTitle: String
    val pluginToolConflictTitle: String
}

/**
 * 生成请求的两阶段制备工厂（P13 从 `ChatService` 拆出）：
 * 1. [prepareBase] 与 [preparePreCompression] 在自动压缩前解析助手/模型并清理无效消息；
 * 2. [prepareContext] 在 `maybeAutoCompress` 之后重读最新会话，装配记忆、工具、锚点与上下文守卫。
 */
internal class ChatGenerationRequestFactory(
    private val awaitSettings: suspend () -> Settings,
    private val currentSettings: () -> Settings,
    private val sessions: ChatSessionStore,
    private val memories: GenerationMemoryGateway,
    private val tools: GenerationToolGateway,
    private val errorReporter: ChatErrorReporter,
    private val strings: GenerationRequestStrings,
    private val manualCompressRegistry: ManualCompressionRegistry,
    private val snapshotMedia: suspend (Conversation) -> Conversation = { it },
    private val elapsedRealtimeMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val budgetDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val logInfo: (String) -> Unit = {},
    private val logWarn: (String) -> Unit = {},
) {
    suspend fun prepareBase(
        conversationId: Uuid,
        activeSession: ConversationSession,
        options: ChatGenerationOptions,
    ): PreparedGenerationBase? {
        // 冷启动安全的设置读取：起手值是 Settings.dummy()，直接 first() 会拿到空 providers /
        // 随机 chatModelId ⇒ 下面的模型解析必然失败（2026-10-30 定时任务真机事故）
        val configured = awaitSettings()
        val initialConversation = sessions.currentConversation(conversationId)
        val natural = options.promptMessages(initialConversation).lastOrNull()?.isNaturalInvitation == true
        // Use a turn-local restricted request, never persist this as an assistant or global setting.
        val settings = if (!natural) configured else {
            check(!configured.pureRequestEnabled && initialConversation.groupChat == null &&
                !initialConversation.hidden && !initialConversation.memoryDisabled &&
                configured.getAssistantById(initialConversation.assistantId)?.canReceiveNaturalContact() == true)
            configured.copy(pureRequestEnabled = true, pureRequestKeepTools = false, fallbackChatModelId = null)
        }
        val group = initialConversation.groupChat
        val pendingGroupSpeaker = initialConversation.currentMessages.lastOrNull()?.takeIf { message ->
            message.role == MessageRole.ASSISTANT && message.getTools().any { !it.isExecuted }
        }?.groupSpeakerId
        val rawResolvedGroup = if (group != null) initialConversation.resolveGroupMember(
            settings,
            options.groupSpeakerId ?: pendingGroupSpeaker ?: group.selectedSpeakerId,
            options.groupParameters,
            speakerNameSnapshot = if (options.resumeGroupTools) {
                initialConversation.currentMessages.lastOrNull()?.groupSpeakerName
            } else {
                null
            },
        ) else null
        val resolvedGroup = rawResolvedGroup?.let { resolved ->
            val baseContext = requireNotNull(resolved.assistant.groupChatContext)
            val context = if (options.groupTurnGuidance.isNullOrBlank()) {
                baseContext
            } else {
                baseContext.copy(turnGuidance = options.groupTurnGuidance)
            }
            if (options.resumeGroupTools) initialConversation.currentMessages.lastOrNull()?.getTools()
                ?.filter {
                    !it.isExecuted &&
                        (it.toolName.startsWith("gmcp_") || it.toolName in setOf("group_use_skill", "group_workspace", "group_shell", "group_linux"))
                }?.forEach {
                    restoreGroupToolEvidence(it, context)
                }
            val memoryCall = if (options.resumeGroupTools) initialConversation.currentMessages.lastOrNull()?.getTools()
                ?.firstOrNull { it.toolName == "group_memory" && !it.isExecuted } else null
            val enrichedContext = if (memoryCall == null) context else context.copy(
                writeEvidence = restoreGroupToolEvidence(memoryCall, context),
            )
            resolved.copy(assistant = resolved.assistant.copy(groupChatContext = enrichedContext))
        }
        if (resolvedGroup != null) {
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            // Multi-member sends already prepared the whole plan; this check never moves a boundary.
            if (options.messageRange == null) require(withContext(budgetDispatcher) {
                initialConversation.groupContextBudget(settings, resolvedGroup).fits
            }) { "该成员的上下文已超出模型预算，请先压缩或调整本群模型；剩余成员未启动" }
        }
        val groupContext = resolvedGroup?.assistant?.groupChatContext
        val baseAssistant = if (groupContext != null) {
            requireNotNull(settings.getAssistantById(groupContext.speaker.assistantId))
        } else {
            settings.getAssistantById(initialConversation.assistantId) ?: settings.getCurrentAssistant()
        }
        val configuredAssistant = initialConversation.upstreamConfig?.applyTo(baseAssistant) ?: baseAssistant
        val effectiveSessionConfig = if (groupContext == null) {
            resolveEffectiveSessionConfig(
                assistant = configuredAssistant,
                conversation = initialConversation,
                validMcpServerIds = settings.mcpServers.mapTo(hashSetOf()) { it.id },
            )
        } else {
            null
        }
        val effectiveAssistant = effectiveSessionConfig?.effectiveAssistant ?: configuredAssistant
        val permissionMode = effectiveSessionConfig?.permissionMode ?: SessionPermissionMode.GUARDED
        val scheduled = ExecutionScope.parse(activeSession.backgroundTaskOwner).scheduledRunId() != null
        val assistant = if (natural) {
            effectiveAssistant.copy(fallbackChatModelId = null).forChatRequest(settings, scheduled = false)
        } else resolvedGroup?.assistant ?: if (options.messageRange == null) {
            effectiveAssistant.forMemoryResume(
                initialConversation.currentMessages.lastOrNull(),
                initialConversation.memoryDisabled,
            ).forChatRequest(settings, scheduled)
        } else {
            effectiveAssistant.forChatRequest(settings, scheduled)
        }
        val baseModel = resolvedGroup?.model ?: settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
        if (baseModel == null) {
            // **不能静默 return**：这一轮的 job 会秒结、无错误、队列空，调用方（定时任务执行层）
            // 会把「什么都没发生」判成 OK，用户看到的就是「后台触发了却没有回复」。
            // 报成错误卡（并让定时任务据 errors 记 FAILED）才是可诊断的收尾。
            logWarn("handleMessageComplete: no model for conversation=$conversationId (settings.init=${settings.init})")
            errorReporter.addError(
                IllegalStateException(strings.noModelError),
                conversationId,
                title = strings.generationErrorTitle,
            )
            return null
        }
        val configuredModel = initialConversation.upstreamConfig?.applyToModel(baseModel) ?: baseModel
        if (natural) check(configured.allowsNaturalModel(configuredModel)) { "已配置的聊天模型不可用" }
        val model = if (scheduled && !natural) {
            configuredModel.copy(tools = configuredModel.tools - BuiltInTools.ImageGeneration)
        } else {
            configuredModel.forChatRequest(assistant, settings)
        }

        val senderName = if (groupContext != null) {
            "${initialConversation.title.ifBlank { "群聊" }} · ${groupContext.speaker.name}"
        } else if (assistant.useAssistantAvatar) {
            assistant.name.ifEmpty { strings.defaultAssistantName }
        } else {
            model.displayName
        }

        // 模型自带内置搜索时不注册外挂搜索（上游 #1666）：工具注册与「工具不可用」告警同口径
        val useExternalWebSearch = shouldUseExternalWebSearch(assistant, model, model.findProvider(settings.providers))
        return PreparedGenerationBase(
            settings = settings,
            initialConversation = initialConversation,
            groupContext = groupContext,
            assistant = assistant,
            model = model,
            scheduled = scheduled,
            naturalContact = natural,
            senderName = senderName,
            useExternalWebSearch = useExternalWebSearch,
            permissionMode = permissionMode,
        )
    }

    fun preparePreCompression(conversationId: Uuid, base: PreparedGenerationBase) {
        // reset suggestions
        sessions.putConversation(conversationId, base.initialConversation.copy(chatSuggestions = emptyList()))

        // memory tool
        if (base.groupContext == null && !base.model.abilities.contains(ModelAbility.TOOL)) {
            if (base.useExternalWebSearch || (!base.assistant.pureRequest && tools.hasAvailableMcpTools(base.assistant.mcpServers))) {
                errorReporter.addError(
                    IllegalStateException(strings.toolsWarning),
                    conversationId,
                    title = strings.toolUnavailableTitle,
                )
            }
        }

        // check invalid messages
        checkInvalidMessages(conversationId)
    }

    suspend fun prepareContext(
        conversationId: Uuid,
        session: ConversationSession,
        base: PreparedGenerationBase,
        options: ChatGenerationOptions,
        prepStartedAt: Long,
        autoCompressAt: Long,
        viewportJob: Job? = session.getJob(),
    ): PreparedChatGeneration {
        val settings = base.settings
        val groupContext = base.groupContext
        val assistant = base.assistant
        val model = base.model
        val liveConversation = sessions.currentConversation(conversationId)
        val newUserMessage = liveConversation.currentMessages.lastOrNull()
            ?.takeIf { options.messageRange == null && it.role == MessageRole.USER && it.memoryContext == null }
        val conversation = if (newUserMessage == null) {
            liveConversation
        } else {
            val tagged = newUserMessage.copy(memoryContext = assistant.memoryContext(liveConversation.memoryDisabled))
            liveConversation.mergeGenerationMessages(listOf(tagged)).also {
                sessions.putConversation(conversationId, it)
            }
        }.let { snapshotMedia(it) }
        val afterCompressAt = elapsedRealtimeMs()

        // start generating
        val memoriesAt = elapsedRealtimeMs()
        // 提到局部变量只为一件事：**分段计时**（AppScope=Main，这一段全在主线程上）
        val loadedMemories = if (assistant.pureRequest || groupContext != null || conversation.memoryDisabled || assistant.memoryMode == MemoryMode.FILES) {
            // 隐身对话：不加载记忆（注入侧另有 memoryDisabled 门控，这里省掉一次查询）
            emptyList()
        } else {
            // 与两个手动固化入口共用同一口径（见 currentMemoriesFor）
            memories.loadMemories(assistant)
        }
        // 回写基线保留全量消息，防止检查点合成消息落盘或覆盖历史节点。
        // 重生成历史时只取指定范围，定时任务判断也不能读到目标轮次之后的新用户消息。
        val promptMessages = options.promptMessages(conversation)
        check(base.naturalContact == (promptMessages.lastOrNull()?.isNaturalInvitation == true)) {
            "消息已变化，请重新生成"
        }
        val sharedMemory = if (assistant.pureRequest) null else memories.openSharedMemory(
            assistant = assistant,
            disabled = groupContext != null || conversation.memoryDisabled || conversation.assistantId != assistant.id,
            scheduled = base.scheduled || promptMessages.hasScheduledMemoryTrigger(),
            ownPublicIds = loadedMemories.mapTo(hashSetOf()) { it.id },
            stillEnabled = {
                val latest = session.state.value
                !latest.memoryDisabled && latest.groupChat == null && latest.assistantId == assistant.id
            },
        )
        val loadedMemoriesAt = elapsedRealtimeMs()
        val requestWindow = if (options.messageRange == null) conversation.requestWindowMessages() else promptMessages
        val assembledTools = if (base.naturalContact) emptyList() else tools.assembleTools(
            ToolAssemblyRequest(
                sharedMemory = sharedMemory,
                imageMessages = requestWindow,
                chatSource = if (assistant.enableMemory && !assistant.pureRequest && groupContext == null &&
                    !base.scheduled && assistant.memoryMode == MemoryMode.ENTRIES && assistant.id == conversation.assistantId
                ) MemoryChatSource.forTurn(liveConversation, requestWindow) else null,
                settings = settings,
                assistant = assistant,
                model = model,
                workspaceCwd = conversation.workspaceCwd,
                conversationId = conversationId.toString(),
                // 后台任务归属 = 本轮 scope（本轮被取消时按它精确收掉这一轮起的进程）
                turnOwner = app.androidrik.workspace.ExecutionScope.parse(session.backgroundTaskOwner),
                workspaceNoticeTarget = conversation.currentMessages.lastOrNull { it.role == MessageRole.USER }?.let { anchor ->
                    WorkspaceTaskNoticeTarget(
                        conversationId.toString(),
                        conversation.assistantId.toString(),
                        assistant.workspaceId?.toString().orEmpty(),
                        anchor.id.toString(),
                        session.externalNoticeRootScope ?: session.backgroundTaskOwner,
                        (session.externalNoticeRootScope ?: session.backgroundTaskOwner).startsWith("turn:"),
                        deliveryEnabled = settings.workspaceTaskNoticeEnabled,
                    )
                },
                awaitBackgroundTasks = { tools.collectAwaitableBackgroundTasks(conversationId, session) },
                memoryDisabled = conversation.memoryDisabled,
                // Phone Use：只有 App 交互回合、且本轮没有被用户拒绝过才装配
                allowPhoneUse = session.phoneUseAllowedForTurn && !session.phoneUseDeniedForTurn,
                // goal 连跑（批次 1）：session 上的运行态 + 统一元数据入口的单列持久化；
                // 装配与否仍由助手 LocalToolOption.Goal 开关在工厂侧决定
                goalRun = session.goalRun,
                onGoalPersist = { goal -> tools.persistGoal(conversationId, goal) },
                // 插件工具与内置/MCP 段重名 → 该插件段拒绝装配（P2a 拍板 1），这里落成用户可见错误
                onPluginToolsRejected = { pluginId, conflicting ->
                    errorReporter.addError(
                        IllegalStateException("plugin=$pluginId tools=$conflicting"),
                        conversationId,
                        title = strings.pluginToolConflictTitle,
                    )
                },
                groupAccess = groupContext?.let { scope ->
                    GroupToolAccess(
                        current = {
                            require(currentSettings().getAssistantById(scope.speaker.assistantId) != null) { "工具发起成员已删除" }
                            session.state.value
                        },
                        writeMemory = { change -> tools.changeGroupMemory(conversationId, change, scope) },
                        settings = { currentSettings() },
                    )
                },
                permissionMode = base.permissionMode,
                documents = promptMessages.attachedDocuments(),
            )
        )
        logInfo(
            "turn prep phases on ${Thread.currentThread().name}: " +
                "pre=${memoriesAt - prepStartedAt}ms " +
                "compress=${afterCompressAt - autoCompressAt}ms " +
                "memories=${loadedMemoriesAt - memoriesAt}ms " +
                "tools=${elapsedRealtimeMs() - loadedMemoriesAt}ms",
        )
        // L1 锚点：**会话开始冻结一次**（设计稿 §5）。首次生成时把当前锚点渲染成快照落库，
        // 此后本会话内锚点怎么改都不再漂移（手动刷新点 = 记忆页的「固化为锚点」，
        // 见 refreshFrozenAnchorsForAssistant）。为什么值得这么做：L1 在 system（位置 0），
        // 它一变其后整段前缀全部重算——真机实测命中率 98% → 0%（设计稿 §2）。
        val frozenAnchorIds = if (!assistant.pureRequest && groupContext == null && assistant.memoryMode == MemoryMode.ENTRIES) {
            memories.ensureFrozenAnchors(conversationId, conversation, loadedMemories)
        } else {
            null
        }
        val worldBookTimingOwner = session.backgroundTaskOwner
        val worldBookTimingSession = if (groupContext == null) {
            session.worldBookTimingForTurn {
                val timingState = memories.loadWorldBookTimingState(conversationId)
                WorldBookTimingSession(
                    clock = if (options.resumeToolApproval) {
                        WorldBookTiming.clockForToolResume(promptMessages, timingState)
                    } else {
                        WorldBookTiming.clockFor(promptMessages)
                    },
                    initialState = timingState,
                    onStateChanged = { state ->
                        if (session.backgroundTaskOwner == worldBookTimingOwner) {
                            memories.persistWorldBookTimingState(conversationId, state)
                        }
                    },
                )
            }
        } else {
            null
        }
        val generationMessages = if (groupContext != null && options.initialRecoveryHint == null && !options.resumeGroupTools) {
            promptMessages.withGroupReplyPlaceholder(
                groupContext,
                model,
                annotations = listOfNotNull(options.groupDecisionAnnotation),
            )
        } else {
            promptMessages
        }
        // Group members start a fresh reply even after an ASSISTANT tail. Track that new ID
        // before its first token, so stopping the next member cannot interrupt the previous one.
        session.replyMessageId.value = generationMessages.lastOrNull()
            ?.takeIf { it.role == MessageRole.ASSISTANT }?.id
        // 群聊新发言会追加独立占位消息。只有沿用原回复 ID 才是续写，按范围重生成始终是新候选。
        if (viewportJob != null) {
            val existing = promptMessages.lastOrNull()
                ?.takeIf { options.messageRange == null && it.role == MessageRole.ASSISTANT }?.id
            session.publishReplyViewport(ReplyViewport(viewportJob, session.replyMessageId.value, existing))
        }
        // 新一轮生成：清掉上一轮遗留的「未确认回填」快照（见 ConversationSession.lastCommittedMessages）。
        // 不清的话，本轮若在**任何工具回填之前**被取消，停止路径会把上一轮的旧快照并进内存态。
        session.lastCommittedMessages.value = null
        session.interruptedStreamMessages.value = null
        val generationTurn = session.currentTurn
        val generationOwner = generationTurn.owner
        val transformerChains = tools.snapshotTransformers().forChatRequest(assistant)
        val compressionWindow = if (options.messageRange != null) null else conversation.compressionWindow()
        val contextGuard = ContextBudgetGuard(
            windowTokens = model.effectiveContextLength(settings),
            minReplyTokens = settings.toolContextBudget.effectiveReplyReserve,
            warningRatio = settings.toolContextBudget.policy.highRatio,
        )
        val maxSteps = if (base.naturalContact) 1 else if (groupContext != null) {
            val baseSteps = if (assembledTools.isEmpty()) 1 else 8 + if (options.resumeGroupTools) 1 else 0
            minOf(baseSteps, options.groupMaxStepsOverride ?: baseSteps).coerceAtLeast(1)
        } else {
            256
        }
        val mayNeedScheduledMemorySync = generationOwner.startsWith("sched:") ||
            promptMessages.any {
                it.semanticRole == MessageRole.USER &&
                    it.annotations.any { ann -> ann is UIMessageAnnotation.ScheduledTrigger }
            }
        val scheduledMemorySyncAvailable = assistant.enableMemory &&
            !conversation.memoryDisabled &&
            ModelAbility.TOOL in model.abilities

        return PreparedChatGeneration(
            conversation = conversation,
            promptMessages = promptMessages,
            generationMessages = generationMessages,
            generationTurn = generationTurn,
            loadedMemories = loadedMemories,
            sharedMemory = sharedMemory,
            assembledTools = assembledTools,
            frozenAnchorIds = frozenAnchorIds,
            worldBookTimingSession = worldBookTimingSession,
            transformerChains = transformerChains,
            compressionWindow = compressionWindow,
            contextGuard = contextGuard,
            maxSteps = maxSteps,
            mayNeedScheduledMemorySync = !base.naturalContact && mayNeedScheduledMemorySync,
            scheduledMemorySyncAvailable = scheduledMemorySyncAvailable,
            permissionMode = base.permissionMode,
        )
    }

    // 文件读取会挂起，等本轮恢复状态与转换器快照就绪后，在 generateText 调用处冻结。
    suspend fun freezeFileAnchors(assistant: Assistant, conversation: Conversation): Set<String>? {
        if (assistant.memoryMode != MemoryMode.FILES || !assistant.enableMemory || conversation.memoryDisabled) return null
        return memories.ensureFrozenFileAnchors(conversation, assistant.memoryId())
    }

    // ---- 检查无效消息 ----

    private fun checkInvalidMessages(conversationId: Uuid) {
        val conversation = sessions.currentConversation(conversationId)
        val filteredNodes = filterInvalidMessageNodes(conversation.messageNodes)
        sessions.putConversation(conversationId, conversation.copy(messageNodes = filteredNodes))
    }
}

internal fun filterInvalidMessageNodes(nodes: List<MessageNode>): List<MessageNode> {
    var messagesNodes = nodes

    // 移除无效 tool (未执行的 Tool)
    messagesNodes = messagesNodes.mapIndexed { _, node ->
        // Check for Tool type with non-executed tools
        val hasPendingTools = node.currentMessage.getTools().any { !it.isExecuted }

        if (hasPendingTools) {
            // Keep messages that are ready to resume, such as approved/denied/answered tools.
            val hasResumableTool = node.currentMessage.getTools().any {
                !it.isExecuted && it.approvalState.canResumeToolExecution()
            }
            if (hasResumableTool) {
                return@mapIndexed node
            }

            // If all tools are executed, it's valid
            val allToolsExecuted = node.currentMessage.getTools().all { it.isExecuted }
            if (allToolsExecuted && node.currentMessage.getTools().isNotEmpty()) {
                return@mapIndexed node
            }

            // Remove messages that still have unresolved tool approvals.
            return@mapIndexed node.copy(
                messages = node.messages.filter { it.id != node.currentMessage.id },
                selectIndex = node.selectIndex - 1
            )
        }
        node
    }

    // 更新index
    messagesNodes = messagesNodes.map { node ->
        if (node.messages.isNotEmpty() && node.selectIndex !in node.messages.indices) {
            node.copy(selectIndex = 0)
        } else {
            node
        }
    }

    // 移除无效消息
    return messagesNodes.filter { it.messages.isNotEmpty() }
}
