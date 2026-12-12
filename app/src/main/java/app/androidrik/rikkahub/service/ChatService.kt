package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.ai.forMemoryResume
import app.androidrik.rikkahub.data.ai.memoryContext
import app.androidrik.rikkahub.data.ai.hasScheduledMemoryTrigger
import app.androidrik.rikkahub.data.ai.SharedMemoryChanged
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTiming
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState

import android.app.Application
import androidx.room.withTransaction
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.task.AppendNoticeResult
import app.androidrik.rikkahub.data.task.NoticeDelivery
import app.androidrik.ai.ui.messagesForAuxGeneration
import app.androidrik.ai.ui.semanticRole
import kotlinx.coroutines.channels.Channel
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlin.time.Duration.Companion.seconds
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.ui.appendInterruptionNotice
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.ai.ui.isProviderSigned
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.canResumeToolExecution
import app.androidrik.ai.ui.finishPendingTools
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.ai.ui.isEmptyInputMessage
import app.androidrik.common.android.Logging
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.CONTINUE_TRUNCATED_HINT
import app.androidrik.rikkahub.data.ai.CONTINUE_INCOMPLETE_HINT
import app.androidrik.rikkahub.data.ai.ContextBudgetGuard
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.ai.GenerationNotice
import app.androidrik.rikkahub.data.ai.isTerminalStop
import app.androidrik.rikkahub.data.ai.GenerationPartialFailureException
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.ContextOverflowRecoveryRequest
import app.androidrik.rikkahub.data.ai.Redactor
import app.androidrik.rikkahub.data.ai.coalesceMessageUpdates
import app.androidrik.rikkahub.data.ai.collectCredentials
import app.androidrik.rikkahub.data.ai.contextOverflowProtectedStart
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.LoopGateConfig
import app.androidrik.rikkahub.data.ai.MidTurnCompressionOutcome
import app.androidrik.rikkahub.data.ai.MidTurnCompressionRequest
import app.androidrik.rikkahub.data.ai.withProviderErrorHint
import app.androidrik.rikkahub.data.ai.parseLoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.loopGuardConfiguration
import app.androidrik.rikkahub.data.ai.parseRuleReminderSensitivity
import app.androidrik.rikkahub.data.ai.PromptInspection
import app.androidrik.rikkahub.data.ai.refineTokens
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.ai.anchorIdsOf
import app.androidrik.rikkahub.data.ai.fileAnchorIds
import app.androidrik.rikkahub.data.ai.fileAnchorSnapshot
import app.androidrik.rikkahub.data.ai.frozenFileAnchorIds
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.inspectPrompt
import app.androidrik.rikkahub.data.ai.WorkspaceTurnBudget
import app.androidrik.rikkahub.data.ai.shouldGenerateTitle
import app.androidrik.rikkahub.data.ai.ThinkingDegenerationGuard
import app.androidrik.rikkahub.data.ai.UsageRecorder
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import app.androidrik.rikkahub.data.ai.mcp.McpManager
import app.androidrik.rikkahub.data.ai.tools.ChatToolFactory
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerUse
import app.androidrik.rikkahub.data.ai.transformers.defaultTransformerChainRegistry
import app.androidrik.rikkahub.data.ai.transformers.WorkspaceReminderTransformer
import app.androidrik.rikkahub.data.ai.prompts.MID_TURN_COMPRESS_INSTRUCTION
import app.androidrik.rikkahub.data.ai.prompts.buildCompactionCheckpointText
import app.androidrik.rikkahub.data.ai.prompts.compactionCheckpointBody
import app.androidrik.rikkahub.data.model.applyGenerationChunk
import app.androidrik.rikkahub.data.model.taskAnchorSuffix
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.datastore.resolveCompressionModel
import app.androidrik.rikkahub.data.datastore.resolveCompressionRefineModel
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.plugin.api.PluginCapability
import app.androidrik.plugin.manager.PluginManager
import app.androidrik.rikkahub.utils.DEFAULT_CONTEXT_LENGTH
import app.androidrik.rikkahub.utils.conversationTokenTexts
import app.androidrik.rikkahub.utils.countTokensInParallel
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateWindowTokens
import app.androidrik.rikkahub.utils.estimateTokenCount
import app.androidrik.rikkahub.data.ai.compression.shouldAutoCompress
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_RETAIN_RATIO
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_SINGLE_STEP_MAX_CHARS
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionProgressStage
import app.androidrik.rikkahub.data.ai.compression.CompressionSavings
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS
import app.androidrik.rikkahub.data.ai.compression.ANCHOR_EXTRACTION_INSTRUCTION
import app.androidrik.rikkahub.data.ai.compression.CompressionTier
import app.androidrik.rikkahub.data.ai.compression.RollingCompressionResult
import app.androidrik.rikkahub.data.ai.compression.attachTraceSection
import app.androidrik.rikkahub.data.ai.compression.buildRollingAdditionalContext
import app.androidrik.rikkahub.data.ai.compression.buildTruncatedFallback
import app.androidrik.rikkahub.data.ai.compression.chunkTokenBudget
import app.androidrik.rikkahub.data.ai.compression.effectiveMinKeep
import app.androidrik.rikkahub.data.ai.compression.MidTurnCompressionDecision
import app.androidrik.rikkahub.data.ai.compression.decideMidTurnCompression
import app.androidrik.rikkahub.data.ai.compression.formatMessageForCompression
import app.androidrik.rikkahub.data.ai.compression.midTurnCompressionPlan
import app.androidrik.rikkahub.data.ai.compression.estimateCompressionPlan
import app.androidrik.rikkahub.data.ai.compression.runCompressionLadder
import app.androidrik.rikkahub.data.ai.compression.runRefinePass
import app.androidrik.rikkahub.data.ai.compression.runRollingCompression
import app.androidrik.rikkahub.data.ai.compression.singleMessageTokenCap
import app.androidrik.rikkahub.data.ai.compression.splitIntoChunks
import app.androidrik.rikkahub.data.ai.compression.stripAnchorsSection
import app.androidrik.rikkahub.data.ai.compression.stripTraceSection
import app.androidrik.rikkahub.data.ai.compression.CompressionPlan
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.model.markGeneratingNodeIncompleteById
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.service.QueuedMessage
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.data.model.localFileUrls
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.pendingToolCalls
import app.androidrik.rikkahub.data.model.contextFor
import app.androidrik.rikkahub.data.model.withGroupReplyPlaceholder
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.forGroupChat
import app.androidrik.rikkahub.data.model.resolveMember
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.model.capturePlan
import app.androidrik.rikkahub.data.model.captureParameters
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.ai.compression.publicGroupMessages
import app.androidrik.rikkahub.data.ai.compression.groupSummaryEnvelope
import app.androidrik.rikkahub.data.ai.compression.GROUP_COMPRESS_INSTRUCTION
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.ai.compression.editGroupSummary
import app.androidrik.rikkahub.data.ai.compression.groupSummaryBody
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.toolsFor
import app.androidrik.rikkahub.data.model.groupPublicSources
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupDiscussionConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.buildModeratorPromptMessages
import app.androidrik.ai.core.TokenUsage
import app.androidrik.rikkahub.utils.estimateTokenCount
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.transformers.buildActionRegexMacroResolver
import app.androidrik.rikkahub.data.ai.transformers.buildDisplayRegexMacroResolver
import app.androidrik.rikkahub.data.ai.transformers.replaceRegexesGuarded
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.nodeIndexOfMessage
import app.androidrik.rikkahub.data.model.regenerateBaselineRange
import app.androidrik.rikkahub.data.model.regenerateReplyNodeIndex
import app.androidrik.rikkahub.data.model.pruneSubtree
import app.androidrik.rikkahub.data.model.withBranchForkAt
import app.androidrik.rikkahub.data.model.withoutEmptyGenerationCandidate
import app.androidrik.rikkahub.data.model.latestLeafIdOfSubtree
import app.androidrik.rikkahub.data.model.runAssistantRegexes
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.FolderRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.web.BadRequestException
import app.androidrik.rikkahub.web.NotFoundException
import app.androidrik.rikkahub.utils.applyPlaceholders
import java.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

/** 用户消息单点最大字符数：超长消息存库膨胀 + 上下文爆表 + API 413 */
private const val MAX_USER_INPUT_CHARS = 200_000

/**
 * 流式生成检查点的最小落库间隔。
 *
 * 为什么不每个 chunk 都落库：一个 chunk 一次事务在高速流（>50 chunk/s）下会把 IO 打满，
 * 也是 ANR 风险（与上下文占用估算那次同类的「高频 × 单次成本」乘积问题）。2 秒是
 * 「崩溃最多丢 2 秒内容」与「写放大可忽略」的折中。
 */
private const val STREAM_CHECKPOINT_INTERVAL_MS = 2_000L
internal const val STREAM_CHECKPOINT_LARGE_CHARS = 32_000
internal const val STREAM_CHECKPOINT_LARGE_INTERVAL_MS = 4_000L

internal fun streamCheckpointIntervalMs(message: UIMessage?): Long {
    if (message == null) return STREAM_CHECKPOINT_INTERVAL_MS
    val chars = message.parts.sumOf { part ->
        when (part) {
            is UIMessagePart.Text -> part.text.length
            is UIMessagePart.Reasoning -> part.reasoning.length
            else -> 0
        }
    }
    return if (chars >= STREAM_CHECKPOINT_LARGE_CHARS) {
        STREAM_CHECKPOINT_LARGE_INTERVAL_MS
    } else {
        STREAM_CHECKPOINT_INTERVAL_MS
    }
}

class ChatService(
    private val context: Application,
    private val database: AppDatabase,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val memoryRepository: MemoryRepository,
    private val sharedMemories: SharedMemoryRepository,
    private val generationHandler: GenerationHandler,
    templateTransformer: TemplateTransformer,
    /** 转换链装配与预览失效检测共用的插件状态真相源。 */
    private val pluginManager: PluginManager,
    private val providerManager: ProviderManager,
    private val chatToolFactory: ChatToolFactory,
    private val chatMediaGeneration: app.androidrik.rikkahub.data.media.ChatMediaGeneration,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val workspaceRepository: WorkspaceRepository,
    private val folderRepository: FolderRepository,
    /** 标题 / 建议 / 压缩这些不走 GenerationHandler 的请求，在这里包一层记用量流水 */
    private val usageRecorder: UsageRecorder,
    private val taskHandoffs: TaskHandoffRegistry = TaskHandoffRegistry(),
    private val memoryFiles: MemoryFileRepository,
    private val chatDraftStore: app.androidrik.rikkahub.data.draft.ChatDraftStore? = null,
    private val worldBookTimingRepository: WorldBookTimingRepository? = null,
) {
    // App-scope FIFO writes survive turn cancellation; the next send/preview waits before reading.
    private val worldBookTimingWrites = ConcurrentHashMap<Uuid, Job>()

    private suspend fun loadWorldBookTimingState(id: Uuid): WorldBookTimingState {
        worldBookTimingWrites[id]?.join()
        return try {
            worldBookTimingRepository?.read(id.toString()) ?: WorldBookTimingState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "worldbook timing read failed; starting empty", error)
            WorldBookTimingState()
        }
    }

    private fun persistWorldBookTimingState(id: Uuid, state: WorldBookTimingState?) {
        val repository = worldBookTimingRepository ?: return
        val job = worldBookTimingWrites.compute(id) { _, previous ->
            appScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                previous?.join()
                try {
                    if (state == null) repository.delete(id.toString()) else repository.save(id.toString(), state)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Includes deletion while queued: never stop generation.
                    Log.w(TAG, "worldbook timing write failed; continuing generation", error)
                }
            }
        }!!
        job.invokeOnCompletion { worldBookTimingWrites.remove(id, job) }
        job.start()
    }

    private val transformerRegistry = defaultTransformerChainRegistry(
        templateTransformer, WorkspaceReminderTransformer(workspaceRepository),
    )

    /**
     * 标题 / 建议生成的单飞注册表（借鉴 rikkahub-agent `AuxJobRegistry`）：
     * 同会话同类型只保留最新一个，连点「停止→重发→重新生成」不再叠并发请求、
     * 也不再把本地后端的 prompt cache 顶掉。
     */
    private val auxJobs = AuxJobRegistry()

    // 统一会话管理
    private val sessions = ConcurrentHashMap<Uuid, ConversationSession>()

    /** 每会话的后台预压缩任务（自动压缩提前化；与发送路径的自动压缩串行） */
    private val preCompressJobs = ConcurrentHashMap<Uuid, Job>()

    /**
     * 手动压缩的后台任务注册与进度状态（design-manual-compress-background §4.1）。
     * 任务跑在 [appScope]，与页面/VM 生命周期解耦。**有意不复用 [auxJobs]**：auxJobs.cancelAll
     * 在新生成前清场（同槽位语义），而压缩与生成是不同槽位——压缩期间照常聊天、不排队
     * 不禁发送（§4.4 竞态分析），不能被发送路径误杀。同会话重复发起 = cancel-and-replace 单飞。
     */
    private val manualCompressRegistry = ManualCompressionRegistry()

    /** 手动压缩的阶段进度（按会话 id 映射；聊天页提示条据此渲染，§4.2） */
    val compressionStates: StateFlow<Map<Uuid, CompressionProgress>> = manualCompressRegistry.states

    /** 手动压缩的一次性事件（完成 toast / fork 结果 / 失败兜底） */
    private val _compressionEvents = MutableSharedFlow<CompressionEvent>(extraBufferCapacity = 8)
    val compressionEvents: SharedFlow<CompressionEvent> = _compressionEvents.asSharedFlow()

    /** 同一会话的压缩串行化：后台预压缩与手动/自动压缩不会并发改写检查点 */
    private val compressionMutexes = ConcurrentHashMap<Uuid, Mutex>()
    private val _sessionsVersion = MutableStateFlow(0L)

    // 错误状态
    /** 错误卡状态与上报（批次 8 拆出，见 [ChatErrorReporter]）。 */
    private val errorReporter = ChatErrorReporter()
    val errors: StateFlow<List<ChatError>> get() = errorReporter.errors

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
    ) = errorReporter.addError(error, conversationId, title, solution)

    fun dismissError(id: Uuid) = errorReporter.dismissError(id)

    fun clearAllErrors() = errorReporter.clearAllErrors()

    private fun addConfigErrorOnce(
        conversationId: Uuid,
        error: Throwable,
        title: String,
        solution: ChatErrorSolution,
    ) = errorReporter.addConfigErrorOnce(conversationId, error, title, solution)

    // 生成完成流
    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    fun cleanup() = runCatching {
        sessions.values.forEach { it.cleanup() }
        sessions.clear()
    }

    private val workspaceNoticeInbox = WorkspaceNoticeInbox(
        database, workspaceRepository.observePendingTaskTerminals(), workspaceRepository::acknowledgeTaskTerminal,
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
    private fun getOrCreateSession(conversationId: Uuid): ConversationSession {
        sessions[conversationId]?.let { return it }
        val session = sessions.computeIfAbsent(conversationId) { id ->
            val settings = settingsStore.settingsFlow.value
            ConversationSession(
                id = id,
                initial = Conversation.ofId(
                    id = id,
                    assistantId = settings.getCurrentAssistant().id
                ),
                scope = appScope,
                loopGuardSensitivity = parseLoopGuardSensitivity(settings.loopGuardSensitivity),
                loopGuardRepeatLimit = settings.loopGuardRepeatLimit,
                loopGuardConfigurationProvider = { settingsStore.settingsFlow.value.loopGuardConfiguration() },
                ruleReminderEnabled = settings.ruleReminderEnabled,
                ruleReminderSensitivity = parseRuleReminderSensitivity(settings.ruleReminderSensitivity),
                turnBudgetChars = settings.workspaceTurnBudgetChars,
                turnBudgetSteps = settings.workspaceTurnMaxSteps,
                phoneUseTurnMaxSteps = settings.phoneUseTurnMaxSteps,
                onIdle = { removeSession(it) },
                onTurnCancelled = { owner -> killBackgroundTasksOfCancelledTurn(owner) },
                onGenerationFinished = { sessionId, cause ->
                    val session = sessions[sessionId]
                    // 取消只来自停止（stopGeneration 已自行暂停）或删除会话，这里再暂停会
                    // 盖掉停止后用户发送时恢复的队列（同上游 281c9525a）
                    if (cause != null && cause !is CancellationException) session?.messageQueue?.pause()
                    // 本轮停在工具审批：语音模式的 reply 等待者等不到文本，直接失败提示
                    if (session?.state?.value?.currentMessages?.any { message ->
                            message.parts.any { it is UIMessagePart.Tool && it.isPending }
                        } == true) {
                        session.messageQueue.failReplyWaiters(
                            context.getString(R.string.chat_page_voice_tool_approval)
                        )
                    }
                    appScope.launch {
                        dispatchNextQueuedMessage(sessionId)
                        noticeRequests.trySend(Unit)
                        // 自动压缩提前化：本轮正常结束后若已过阈值，先在后台压好，
                        // 下一次发送不再把压缩耗时算进等待里
                        if (cause == null) maybePreCompress(sessionId)
                    }
                }
            )
        }
        // Publish only after computeIfAbsent inserted it: background flow collectors need the new session.
        _sessionsVersion.value++
        Log.i(TAG, "createSession: $conversationId (total: ${sessions.size})")
        return session
    }

    private fun removeSession(conversationId: Uuid) {
        val session = sessions[conversationId] ?: return
        if (session.isInUse) {
            Log.d(TAG, "removeSession: skipped $conversationId (still in use)")
            return
        }
        if (sessions.remove(conversationId, session)) {
            session.cleanup()
            _sessionsVersion.value++
            Log.i(TAG, "removeSession: $conversationId (remaining: ${sessions.size})")
        }
    }

    // ---- 引用管理 ----

    fun addConversationReference(conversationId: Uuid) {
        getOrCreateSession(conversationId).acquire()
        noticeRequests.trySend(Unit)
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessions[conversationId]?.release()
    }

    private fun launchWithConversationReference(
        conversationId: Uuid,
        block: suspend () -> Unit
    ): Job = appScope.launch {
        addConversationReference(conversationId)
        try {
            block()
        } finally {
            removeConversationReference(conversationId)
        }
    }

    /** 辅助生成（标题/建议）单飞：同键 cancel-and-replace，任务结束自动注销。 */
    private fun launchAuxJob(
        conversationId: Uuid,
        kind: AuxJobRegistry.Kind,
        block: suspend () -> Unit,
    ) {
        val job = launchWithConversationReference(conversationId, block)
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
    fun isAnyTurnProcessing(): Boolean = sessions.values.any { session ->
        session.getJob()?.isActive == true || session.processingStatus.value != null
    }

    internal suspend fun refreshLanConversations(changed: Collection<Uuid>) {
        for (id in changed) {
            val session = sessions[id] ?: continue
            if (session.isGenerating) continue
            val refreshed = conversationRepo.getConversationById(id)
                ?: Conversation.ofId(id = id, assistantId = session.state.value.assistantId)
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

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> {
        val session = sessions[conversationId] ?: return MutableStateFlow(null)
        return session.processingStatus
    }

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        getOrCreateSession(conversationId).replyMessageId

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        getOrCreateSession(conversationId).generationStartedAt

    /** 待审批时可能已经没有 Job，仍须允许切后台后继续审批。 */
    fun getFloatingConversationIds(): Flow<Map<Uuid, Long>> = _sessionsVersion.flatMapLatest {
        val current = sessions.values.toList()
        if (current.isEmpty()) flowOf(emptyMap()) else combine(current.map { session ->
            combine(session.generationJob, session.state, session.turnRevision) { job, conversation, turn ->
                (session.id to turn).takeIf {
                    job != null || conversation.currentMessages.any { message ->
                        message.parts.any { it is UIMessagePart.Tool && it.isPending }
                    }
                }
            }
        }) { ids -> ids.filterNotNull().toMap() }
    }

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> {
        return _sessionsVersion.flatMapLatest {
            val currentSessions = sessions.values.toList()
            if (currentSessions.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(currentSessions.map { s ->
                    s.generationJob.map { job -> s.id to job }
                }) { pairs ->
                    pairs.filter { it.second != null }.toMap()
                }
            }
        }
    }

    // ---- 初始化对话 ----

    suspend fun initializeConversation(conversationId: Uuid) {
        val session = getOrCreateSession(conversationId) // 确保 session 存在
        // 阶段 4：存在有效压缩检查点时只载入边界之后的窗口（摘要全量），其余情况回退全量。
        val conversation = conversationRepo.getConversationByIdSparse(conversationId)
        if (session.isGenerating) {
            // **加载守卫**（b1273a72 同族）：生成中的会话内存态比 DB 新——流式内容只走
            // updateConversation 纯内存，落库点仅在轮次结束/取消收尾。此时无条件用 DB
            // 覆盖内存会把半截内容静默抹掉（web 路由的消息/编辑/分叉/删除/分支切换等
            // 入口、以及重开会话页都会走到这里）。只保证 session 存在与「当前助手」
            // 指针，不覆盖内容；生成结束后再初始化会走下面的正常加载。
            if (conversation != null && conversation.groupChat == null) settingsStore.updateAssistant(conversation.assistantId)
            Log.i(TAG, "initializeConversation: $conversationId is generating, skip DB overwrite")
            return
        }
        if (conversation != null) {
            updateConversation(conversationId, conversation)
            if (conversation.groupChat == null) settingsStore.updateAssistant(conversation.assistantId)
        } else {
            // 新建对话, 并添加预设消息
            val currentSettings = settingsStore.settingsFlowRaw.first()
            val assistant = currentSettings.getCurrentAssistant()
            val newConversation = Conversation.ofId(
                id = conversationId,
                assistantId = assistant.id,
                newConversation = true
            ).mergeGenerationMessages(assistant.presetMessages)
            updateConversation(conversationId, newConversation)
        }
    }

    suspend fun createGroupConversation(title: String, memberIds: List<Uuid>): Uuid {
        val settings = awaitSettings()
        val members = memberIds.map { id ->
            val member = requireNotNull(settings.getAssistantById(id)) { "群成员已删除，请重新选择" }
            GroupChatMember(id, member.name.ifBlank { "未命名助手" })
        }
        val group = GroupChatConfig(members)
        val conversation = Conversation.ofId(Uuid.random(), members.first().assistantId, newConversation = true).copy(
            title = title.trim().ifBlank { "群聊 · ${members.joinToString("、") { it.name }}" },
            memoryDisabled = true,
            upstreamConfig = app.androidrik.rikkahub.data.model.UpstreamConversationConfig(groupChat = group),
        )
        conversationRepo.insertConversation(conversation)
        updateConversation(conversation.id, conversation)
        return conversation.id
    }

    suspend fun updateGroupChat(conversationId: Uuid, config: GroupChatConfig, title: String? = null) {
        val session = getOrCreateSession(conversationId)
        require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请先停止生成并处理待发消息" }
        val settings = awaitSettings()
        require(config.members.all { settings.getAssistantById(it.assistantId) != null }) { "请先移除已删除的助手" }
        updateConversationMetadata(conversationId,
            update = { current ->
                require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请先停止生成并处理待发消息" }
                require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
                val existing = requireNotNull(current.groupChat) { "请新建空白群聊，不会直接共享私聊历史" }
                // Roster controls do not own parameter fields; a stale frame must not undo a just-saved override.
                val roster = existing.withMembers(config.members.map { member ->
                    existing.members.find { it.assistantId == member.assistantId }?.let {
                        member.copy(overrides = it.overrides, allowedTools = it.allowedTools, mcpGrants = it.mcpGrants, skillGrants = it.skillGrants,
                            workspacePermissions = it.workspacePermissions)
                    } ?: member.copy(allowedTools = emptySet(), mcpGrants = emptySet(), skillGrants = emptySet(), workspacePermissions = emptySet())
                }).copy(
                    selectedSpeakerId = config.selectedSpeakerId,
                    replyMode = config.replyMode,
                    replyOrder = config.replyOrder,
                    discussion = config.discussion,
                )
                current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = roster),
                    title = title?.trim()?.takeIf { it.isNotBlank() } ?: current.title)
            }, persist = { updated -> database.withTransaction {
                conversationRepo.updateConversationUpstreamConfig(conversationId, updated.upstreamConfig)
                if (title != null) conversationRepo.updateTitle(conversationId, updated.title)
            } })
    }

    /**
     * 删除群聊：先校验未处于手动压缩中与群聊类型，再撤空并暂停待发队列、取消辅助任务、
     * 停止在途生成/讨论（不回写中断内容）、执行仓库级删除，最后清空内存会话节点并回收队列附件。
     */
    suspend fun deleteGroupConversation(conversationId: Uuid) {
        require(!manualCompressRegistry.isActive(conversationId)) {
            context.getString(R.string.group_delete_busy_compressing)
        }
        val existing = conversationRepo.getConversationById(conversationId)
        if (existing != null) {
            require(existing.groupChat != null) {
                context.getString(R.string.group_delete_not_group)
            }
        } else {
            sessions[conversationId]?.state?.value?.let { inMemory ->
                if (inMemory.messageNodes.isNotEmpty() && inMemory.groupChat == null) {
                    throw IllegalArgumentException(context.getString(R.string.group_delete_not_group))
                }
            }
        }
        auxJobs.cancelAll(conversationId)
        val session = sessions[conversationId]
        synchronized(session ?: this) { session?.deleting = true }
        val preCompress = preCompressJobs.remove(conversationId)
        preCompress?.cancel()
        preCompress?.join()
        val clearedQueue = session?.let(::drainSessionForDeletion).orEmpty()
        stopGeneration(conversationId, persistStoppedContent = false)
        val target = conversationRepo.getConversationById(conversationId) ?: existing
        if (target != null) {
            require(target.groupChat != null) {
                context.getString(R.string.group_delete_not_group)
            }
            conversationRepo.deleteConversation(target, deleteFiles = true)
        }
        sessions[conversationId]?.let { session ->
            resetDeletedSessionState(session, target?.assistantId ?: Uuid.random())
        }
        clearedQueue.forEach(::cleanupQueuedAttachments)
        errorReporter.errors.value
            .filter { it.conversationId == conversationId }
            .forEach { dismissError(it.id) }
        removeSession(conversationId)
    }

    /** Field transform on latest metadata; never writes the sanitized runtime assistant to Settings. */
    suspend fun updateGroupMemberOverrides(
        conversationId: Uuid,
        memberId: Uuid,
        transform: (GroupMemberOverrides) -> GroupMemberOverrides,
    ) {
        val settings = awaitSettings()
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat) { "群聊已删除或不存在" }
            require(group.members.any { it.assistantId == memberId }) { "群成员已移除" }
            val updated = group.copy(members = group.members.map { member ->
                if (member.assistantId == memberId) member.copy(overrides = transform(member.overrides)) else member
            })
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated)).also {
                it.resolveGroupMember(settings, memberId)
            }
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }

    private fun captureGroupParameters(session: ConversationSession): List<GroupTurnParameters> =
        session.state.value.groupChat?.capturePlan(settingsStore.settingsFlow.value).orEmpty()

    /** Group-owned settings never accept an assistant/global memory-store ID or a private capability object. */
    suspend fun updateGroupCapabilities(
        conversationId: Uuid, memoryEnabled: Boolean,
        allowed: Set<app.androidrik.rikkahub.data.model.GroupToolCapability>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupToolCapability>>,
    ) {
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
            val updated = group.copy(memory = group.memory.copy(enabled = memoryEnabled), allowedTools = allowed.toSet(),
                members = group.members.map { it.copy(allowedTools = members[it.assistantId].orEmpty().toSet()) })
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated),
                memoryDisabled = if (memoryEnabled != group.memory.enabled) !memoryEnabled else current.memoryDisabled)
        }, persist = { updated -> database.withTransaction {
            conversationRepo.updateConversationUpstreamConfig(conversationId, updated.upstreamConfig)
            conversationRepo.updateConversationMemoryDisabled(conversationId, updated.memoryDisabled)
        } })
    }

    suspend fun updateGroupMcpGrants(conversationId: Uuid,
        grants: Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>>,
    ) {
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
            val servers = settingsStore.settingsFlow.value.mcpServers
            fun validate(added: Set<app.androidrik.rikkahub.data.model.GroupMcpGrant>) {
                require(added.all { app.androidrik.rikkahub.data.model.availableGroupMcpTools(servers, setOf(it)).size == 1 }) {
                    "MCP 工具或服务已变化，请重新打开后授权"
                }
            }
            validate(grants - group.mcpGrants)
            group.members.forEach { validate(members[it.assistantId].orEmpty() - it.mcpGrants) }
            val updated = group.copy(mcpGrants = grants.toSet(), members = group.members.map {
                it.copy(mcpGrants = members[it.assistantId].orEmpty().toSet())
            })
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = updated))
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }

    suspend fun updateGroupSkillGrants(conversationId: Uuid,
        grants: Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>>,
    ) {
        val requested = grants + members.values.flatten()
        require(requested.size <= 16 * 9) { "技能授权过多" }
        val available = requested.associateWith {
            try { chatToolFactory.readGroupSkill(it.name)?.grant == it }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
        }
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
            fun validate(added: Set<app.androidrik.rikkahub.data.model.GroupSkillGrant>) {
                require(added.all { available[it] == true }) { "技能缺失、过大或内容已变化，请重新授权" }
            }
            validate(grants - group.skillGrants)
            group.members.forEach { validate(members[it.assistantId].orEmpty() - it.skillGrants) }
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(skillGrants = grants.toSet(),
                members = group.members.map { it.copy(skillGrants = members[it.assistantId].orEmpty().toSet()) })))
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }

    suspend fun updateGroupWorkspacePermissions(conversationId: Uuid, enabled: Boolean,
        permissions: Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>,
        members: Map<Uuid, Set<app.androidrik.rikkahub.data.model.GroupWorkspacePermission>>,
    ) {
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            require(members.keys.all { id -> group.members.any { it.assistantId == id } }) { "群成员已变更，请重新打开" }
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(
                workspaceEnabled = enabled, workspacePermissions = permissions.toSet(), members = group.members.map {
                    it.copy(workspacePermissions = members[it.assistantId].orEmpty().toSet())
                })))
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }

    private suspend fun requireGroupFileOwner(id: Uuid) {
        require(getConversationFlow(id).value.groupChat != null && conversationRepo.existsConversationById(id)) { "群聊不存在" }
    }
    suspend fun groupLinuxImages() = requireNotNull(chatToolFactory.groupLinuxImages).states()
    suspend fun installGroupLinuxImage(input: java.io.InputStream) = requireNotNull(chatToolFactory.groupLinuxImages).install(input)
    suspend fun removeGroupLinuxImage(image: String) = requireNotNull(chatToolFactory.groupLinuxImages).remove(image)
    suspend fun groupLinuxImageInfo(image: String) = requireNotNull(chatToolFactory.groupLinuxImages).withInstalled(image) {
        it.read("sources.json").decodeToString() + "\n\n" + it.read("NOTICE.txt").decodeToString()
    }
    suspend fun selectGroupLinuxImage(conversationId: Uuid, image: String?) {
        if (image != null) requireNotNull(chatToolFactory.groupLinuxImages).withInstalled(image) { }
        updateConversationMetadata(conversationId, update = { current ->
            val group = requireNotNull(current.groupChat)
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(linuxImageId = image)))
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }
    suspend fun listGroupWorkspaceFiles(id: Uuid) = chatToolFactory.groupWorkspaces.list(id) { requireGroupFileOwner(id) }
    suspend fun readGroupWorkspaceFile(id: Uuid, path: String) = chatToolFactory.groupWorkspaces.read(id, path) { requireGroupFileOwner(id) }
    suspend fun writeGroupWorkspaceFile(id: Uuid, path: String, content: String?, expected: String?) =
        chatToolFactory.groupWorkspaces.write(id, path, content, expected) { requireGroupFileOwner(id) }
    suspend fun exportGroupWorkspace(id: Uuid, output: java.io.OutputStream) =
        chatToolFactory.groupWorkspaces.export(id, output) { requireGroupFileOwner(id) }

    internal suspend fun changeGroupMemory(
        conversationId: Uuid, change: app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange,
        actor: app.androidrik.rikkahub.data.model.GroupChatContext? = null,
    ): app.androidrik.rikkahub.data.model.GroupMemoryEntry? {
        var result: app.androidrik.rikkahub.data.model.GroupMemoryEntry? = null
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            if (actor != null) {
                val write = app.androidrik.rikkahub.data.model.GroupToolCapability.MEMORY_WRITE
                require(actor.conversationId == current.id && group.memory.enabled && actor.publicMemory.enabled && !current.memoryDisabled)
                require(write in actor.allowedTools && write in group.toolsFor(actor.speaker.assistantId)) { "群记忆写入权限已撤销" }
                require(settingsStore.settingsFlow.value.getAssistantById(actor.speaker.assistantId) != null) { "记忆写入成员已删除" }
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
            val bank = group.memory.change(change.id, change.content, change.expectedRevision, sources,
                actor?.speaker?.assistantId, actor?.speaker?.name ?: "用户", System.currentTimeMillis())
            result = if (change.content != null) bank.entries.last() else null
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(memory = bank)))
        }, persist = { updated -> conversationRepo.updateConversationUpstreamConfig(conversationId, updated.upstreamConfig) })
        return result
    }

    suspend fun restoreGroupMemory(conversationId: Uuid, eventId: Uuid, expectedCurrentRevision: Long?) {
        updateConversationMetadata(conversationId, update = { current ->
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val group = requireNotNull(current.groupChat)
            current.copy(upstreamConfig = requireNotNull(current.upstreamConfig).copy(groupChat = group.copy(
                memory = group.memory.restore(eventId, expectedCurrentRevision, System.currentTimeMillis()))))
        }, persist = { updated -> conversationRepo.updateConversationUpstreamConfig(conversationId, updated.upstreamConfig) })
    }

    /** Selection can change for the next send while the active/queued rounds retain their frozen plans. */
    suspend fun updateGroupReplySelection(conversationId: Uuid, selection: GroupChatConfig) {
        updateConversationMetadata(conversationId, update = { current ->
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
        }, persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) })
    }

    /** Explicit user request without inventing a user message in the transcript. */
    fun requestGroupReply(conversationId: Uuid, speakerId: Uuid) {
        val session = getOrCreateSession(conversationId)
        synchronized(session) {
            require(session.state.value.groupChat?.members?.any { it.assistantId == speakerId } == true) { "发言者已不在群中" }
            require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请等待当前轮次结束" }
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            val currentSettings = settingsStore.settingsFlow.value
            val parameters = if (currentSettings.init) null else requireNotNull(session.state.value.groupChat).captureParameters(currentSettings, speakerId)
            session.beginNewTurn()
            session.messageQueue.resume()
            val job = appScope.launch {
                try {
                    val settings = awaitSettings()
                    val turnParameters = parameters ?: requireNotNull(session.state.value.groupChat).captureParameters(settings, speakerId)
                    prepareGroupRound(conversationId, settings, listOf(turnParameters))
                    runGroupRound(conversationId, GroupReplyRound(listOf(turnParameters)))
                    _generationDoneFlow.emit(conversationId)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { addError(failure, conversationId, title = "群聊发言失败") }
            }
            session.setJob(job)
        }
    }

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

    /**
     * 后台入口（定时任务）用：**session 尚未存在时**才从 DB 载入会话。
     *
     * 为什么不能直接复用 [initializeConversation]：那条路径会无条件用 DB 覆盖内存态，而
     * 「待审批工具」时 session 的 job 可能为 null（[initializeConversation] 的生成中守卫挡不住），
     * 覆盖会把内存里的待审批状态抹掉。定时任务是**非用户发起**的入口，没有资格重置用户
     * 正在看的会话，所以只在 session 缺席时载入——这正是后台冷启动的形状（进程被 WorkManager
     * 拉起，内存里没有任何会话）。
     *
     * 不载入的后果（2026-10-30 真机事故的一半）：`getOrCreateSession` 会给一个磁盘中不存在的
     * 空 `Conversation.ofId`，注入后的 `saveConversation` 再按这个空内存态整行写回 ⇒ 目标
     * 会话的历史消息、标题、工作区、注入绑定一起被抹掉。
     *
     * @return false 表示会话行已不存在（调用方据此记 TARGET_GONE）
     */
    suspend fun ensureConversationLoaded(conversationId: Uuid): Boolean {
        val stored = conversationRepo.getConversationByIdSparse(conversationId) ?: return false
        val session = sessions[conversationId]
        if (session == null) {
            updateConversation(conversationId, stored)
            Log.i(TAG, "ensureConversationLoaded: $conversationId (nodes=${stored.messageNodes.size})")
            return true
        }
        // 已有 session：**只在内存态明显未初始化时**才用 DB 覆盖。判据取最保守的一侧——
        // 内存里一条消息都没有、DB 有内容、且没有在途生成/排队。这样既兜住「别处用
        // getConversationFlow 顺手建了个空 session」的漏洞，又不会覆盖用户正在看的会话
        // （待审批工具时内存有节点、生成中有守卫、队列非空说明有发起方）。
        val memory = session.state.value
        val uninitialized = memory.messageNodes.isEmpty() &&
            stored.messageNodes.isNotEmpty() &&
            !session.isGenerating &&
            session.messageQueue.state.value.messages.isEmpty()
        if (uninitialized) {
            updateConversation(conversationId, stored)
            Log.i(TAG, "ensureConversationLoaded: $conversationId (recover empty in-memory, nodes=${stored.messageNodes.size})")
        }
        return true
    }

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
    private suspend fun awaitSettings(): Settings =
        withTimeoutOrNull(SETTINGS_AWAIT_TIMEOUT) { settingsStore.awaitLoaded() }
            ?: settingsStore.settingsFlow.value

    // ---- 稀疏加载的按需 hydrate（阶段 4）----

    /**
     * 把指定节点的正文补进内存（已加载的忽略）。稀疏模式下路径/发送窗口据此扩展。
     *
     * 只在内存态替换 messageNodes（保留 nodeSummaries），不落库——hydrate 是读路径。
     */
    suspend fun hydrateNodes(conversationId: Uuid, nodeIds: Collection<Uuid>) {
        val current = sessions[conversationId]?.state?.value ?: return
        if (!current.isSparse) return
        val missing = nodeIds.filter { id -> current.messageNodes.none { it.id == id } }
        if (missing.isEmpty()) return
        val loaded = conversationRepo.loadNodesByIds(conversationId, missing)
        if (loaded.isEmpty()) return
        updateConversationState(conversationId) { latest ->
            val order = latest.nodeSummaries
                .mapIndexed { index, summary -> summary.id to index }
                .toMap()
            val merged = (latest.messageNodes + loaded)
                .distinctBy { it.id }
                .sortedBy { order[it.id] ?: Int.MAX_VALUE }
            latest.copy(messageNodes = merged)
        }
    }

    /**
     * 「加载更早」：按摘要路径向前补一页正文（不越过路径起点）。
     *
     * 用摘要路径而非 `node_index` 区间：分支会话里创建序含 off-path 节点，按创建序取页会把
     * 旁支正文也拉进内存（占预算且不出现在激活路径上）。
     */
    suspend fun loadEarlierMessages(conversationId: Uuid, limit: Int = 80) {
        val current = sessions[conversationId]?.state?.value ?: return
        if (!current.isSparse) return
        val loadedIds = current.messageNodes.mapTo(HashSet()) { it.id }
        val pathIds = current.summaryPathNodeIds()
        val firstLoaded = pathIds.indexOfFirst { it in loadedIds }
        if (firstLoaded <= 0) return
        val start = (firstLoaded - limit).coerceAtLeast(0)
        hydrateNodes(conversationId, pathIds.subList(start, firstLoaded))
    }

    /**
     * 全量补齐：把稀疏会话换回完整节点集（树面板/分支切换/剪枝/分叉等需要整棵树的入口）。
     *
     * 生成中不动内存态（DL 路径的守卫同款）——此时后续保存会以内存为唯一权威，
     * 换掉它等于丢弃在途内容。
     */
    suspend fun hydrateAll(conversationId: Uuid) {
        val session = sessions[conversationId] ?: return
        if (!session.state.value.isSparse || session.isGenerating) return
        // 全量载入的解码/映射在 Default 上跑：入口多在 Main（树面板、压缩、分叉），不卸载会卡 UI
        val full = withContext(Dispatchers.Default) {
            conversationRepo.getConversationById(conversationId)
        } ?: return
        updateConversation(conversationId, full)
    }

    /** 树面板：稀疏会话的轻量树信息（不解码正文）。 */
    suspend fun loadNodeTreeInfo(conversationId: Uuid) = conversationRepo.loadNodeTreeInfo(conversationId)

    /**
     * 需要完整节点集的操作入口：稀疏且 [available] 不成立时先全量补齐，再返回最新内存态。
     */
    private suspend fun conversationWithFullNodesIfNeeded(
        conversationId: Uuid,
        available: (Conversation) -> Boolean,
    ): Conversation {
        val current = getConversationFlow(conversationId).value
        if (!current.isSparse || available(current)) return current
        hydrateAll(conversationId)
        return getConversationFlow(conversationId).value
    }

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
     * 3. **半截回复落草稿**：即 [persistStoppedGeneration] 的既有行为——半截作为该节点的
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
    ) {
        if (content.isEmptyInputMessage()) return

        val session = getOrCreateSession(conversationId)
        appScope.launch {
            session.immediateSendMutex.withLock {
                // 先打断（含半截落库与待审批收尾），完成后再入队派发
                stopGeneration(
                    conversationId = conversationId,
                    persistStoppedContent = true,
                    reason = reason,
                )
                synchronized(session) {
                    if (session.deleting) return@withLock
                    if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
                    session.messageQueue.enqueue(
                        content,
                        answer,
                        annotations = annotations,
                        allowPhoneUse = allowPhoneUse,
                        groupSpeakers = session.state.value.groupChat?.replyPlan().orEmpty(),
                        groupParameters = captureGroupParameters(session),
                        groupReplyMode = session.state.value.groupChat?.replyMode,
                        groupDiscussion = session.state.value.groupChat?.discussion,
                    )
                    dispatchNextQueuedMessage(conversationId)
                }
            }
        }
    }

    /** Yield the parent reply; already-started independent tasks retain their original ownership. */
    fun sendRetainingTasks(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        allowPhoneUse: Boolean = true,
    ) {
        if (content.isEmptyInputMessage()) return
        val session = getOrCreateSession(conversationId)
        appScope.launch {
            session.immediateSendMutex.withLock {
                session.withRefSuspend {
                    session.taskHandoffInProgress = true
                    try {
                        synchronized(session) {
                            if (session.deleting) return@synchronized
                            session.messageQueue.enqueueFirst(
                                content,
                                answer,
                                annotations,
                                allowPhoneUse = allowPhoneUse,
                                groupSpeakers = session.state.value.groupChat?.replyPlan().orEmpty(),
                                groupParameters = captureGroupParameters(session),
                                groupReplyMode = session.state.value.groupChat?.replyMode,
                                groupDiscussion = session.state.value.groupChat?.discussion,
                            )
                        }
                        stopGeneration(conversationId, reason = InterruptReason.QueueJumped, preserveTasks = true)
                        synchronized(session) {
                            session.messageQueue.resume()
                            session.taskHandoffInProgress = false
                            dispatchNextQueuedMessage(conversationId)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Input remains in the paused queue if durable handoff cannot be completed.
                        addError(e, conversationId)
                    } finally {
                        session.taskHandoffInProgress = false
                        noticeRequests.trySend(Unit)
                        workspaceNoticeInbox.request()
                    }
                }
            }
        }
    }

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
    ) {
        if (content.isEmptyInputMessage()) return

        val session = getOrCreateSession(conversationId)
        synchronized(session) {
            if (session.deleting) return
            // 生成期间不打断当前轮次——入队，等当前轮次（含待审批工具）结束后自动派发
            //
            // **这是「普通发送」的有意语义**（2026-10-13 留档）：想打断当前轮次立刻发，走
            // [sendInterrupting]（生成中 + 输入框非空时 UI 会多给一个「插队发送」入口）。
            // 两条路径分开而不是让这条路自己判断，是因为「排队等」和「打断」对用户的含义不同，
            // 不该由「当时有没有在生成」这种状态悄悄替用户决定。
            // 队列内重排（把某条挪到队首）仍未做，属未立项。
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            session.messageQueue.enqueue(
                content,
                answer,
                annotations = annotations,
                loopGate = loopGate,
                turnOwner = turnOwner,
                allowPhoneUse = allowPhoneUse,
                groupSpeakers = session.state.value.groupChat?.replyPlan().orEmpty(),
                groupParameters = captureGroupParameters(session),
                groupReplyMode = session.state.value.groupChat?.replyMode,
                groupDiscussion = session.state.value.groupChat?.discussion,
            )
            dispatchNextQueuedMessage(conversationId)
        }
    }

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
    ) {
        if (content.isEmptyInputMessage()) return
        val session = getOrCreateSession(conversationId)
        synchronized(session) {
            if (session.deleting) return
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            session.messageQueue.enqueue(
                parts = content,
                answer = true,
                annotations = annotations,
                allowPhoneUse = allowPhoneUse,
                groupSpeakers = session.state.value.groupChat?.replyPlan().orEmpty(),
                groupParameters = captureGroupParameters(session),
                groupReplyMode = session.state.value.groupChat?.replyMode,
                groupDiscussion = session.state.value.groupChat?.discussion,
                steer = true,
            )
            dispatchNextQueuedMessage(conversationId)
        }
    }

    /** 切换待发队列中某条消息的「轮中引导」状态。 */
    fun setQueuedMessageSteer(conversationId: Uuid, messageId: Uuid, steer: Boolean) {
        sessions[conversationId]?.messageQueue?.setSteer(messageId, steer)
    }

    /**
     * 在安全步骤边界消费轮中引导消息，合并并立即持久化为正式 USER 消息节点。
     * 返回追加后的 live 消息列表；无待引导消息或状态不满足时原样返回 [live]。
     */
    private suspend fun consumeMidTurnSteeringAtStep(
        session: ConversationSession,
        generationOwner: String,
        live: List<UIMessage>,
    ): List<UIMessage> = withContext(Dispatchers.Main.immediate) {
        if (session.backgroundTaskOwner != generationOwner ||
            session.messageQueue.state.value.paused ||
            session.state.value.groupChat != null ||
            live.any { m -> m.parts.any { it is UIMessagePart.Tool && (it.isPending || it.canResumeExecution) } }
        ) {
            return@withContext live
        }
        val settings = awaitSettings()
        val assistant = settings.getAssistantById(session.state.value.assistantId) ?: settings.getCurrentAssistant()
        val steering = session.messageQueue.takeSteering()
        if (steering.isEmpty()) return@withContext live
        val updated = appendMidTurnSteeringMessages(
            live = live,
            steering = steering,
            assistant = assistant,
            macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
            promptPresets = settings.promptPresets,
        )
        val merged = session.state.value.mergeGenerationMessages(updated)
        updateConversationStreaming(session.id, merged)
        session.replyMessageId.value = null
        withContext(NonCancellable) {
            runCatching { saveConversation(session.id, merged) }
                .onFailure { Log.w(TAG, "Failed to persist mid-turn steering message", it) }
        }
        updated
    }

    /** Proactive turns never resume a stopped queue or compete with a user's draft. */
    suspend fun memoryFollowUpBlocked(conversationId: Uuid): Boolean {
        if (chatDraftStore?.get(conversationId)?.isEmpty == false) return true
        val session = getOrCreateSession(conversationId)
        return synchronized(session) { memoryFollowUpBlockedNow(session) }
    }

    private fun memoryFollowUpBlockedNow(session: ConversationSession): Boolean =
        session.getJob() != null || session.submittingMessage != null ||
            session.messageQueue.state.value.let { it.paused || it.messages.isNotEmpty() } ||
            session.state.value.pendingToolCalls.isNotEmpty() ||
            chatDraftStore?.getImmediate(session.id)?.isEmpty == false

    fun trySendMemoryFollowUp(
        conversationId: Uuid,
        prompt: String,
        annotation: UIMessageAnnotation.ScheduledTrigger,
        turnOwner: String,
    ): Boolean {
        val session = getOrCreateSession(conversationId)
        return synchronized(session) {
            if (memoryFollowUpBlockedNow(session)) false else {
                sendMessage(conversationId, listOf(UIMessagePart.Text(prompt)),
                    annotations = listOf(annotation), turnOwner = turnOwner, allowPhoneUse = false)
                true
            }
        }
    }

    /** 语音模式：立即入队，返回的 Deferred 在本轮生成完成后 resolve 为新增的 assistant 文本。 */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = getOrCreateSession(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            if (session.deleting) { reply.complete(null); return reply }
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.messageQueue.state.value.paused || session.messageQueue.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(session.state.value.currentMessages.none { message ->
                message.parts.any { it is UIMessagePart.Tool && it.isPending }
            }) { context.getString(R.string.chat_page_voice_tools_before_resume) }
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            session.messageQueue.enqueue(
                listOf(UIMessagePart.Text(text)),
                reply = reply,
                groupSpeakers = session.state.value.groupChat?.replyPlan().orEmpty(),
                groupParameters = captureGroupParameters(session),
                groupReplyMode = session.state.value.groupChat?.replyMode,
                groupDiscussion = session.state.value.groupChat?.discussion,
            )
            dispatchNextQueuedMessage(conversationId)
        }
        return reply
    }

    fun getMessageQueueFlow(conversationId: Uuid): StateFlow<MessageQueueState> =
        getOrCreateSession(conversationId).messageQueue.state

    fun removeQueuedMessage(conversationId: Uuid, messageId: Uuid) {
        sessions[conversationId]?.messageQueue?.remove(messageId)?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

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
    fun removeQueuedMessagesOfTurn(conversationId: Uuid, turnOwner: String): Int {
        if (turnOwner.isBlank()) return 0
        val session = sessions[conversationId] ?: return 0
        val ids = session.messageQueue.state.value.messages
            .filter { it.turnOwner == turnOwner }
            .map { it.id }
        ids.forEach { id -> session.messageQueue.remove(id)?.let(::cleanupQueuedAttachments) }
        if (ids.isNotEmpty()) dispatchNextQueuedMessage(conversationId)
        return ids.size
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessions[conversationId]?.messageQueue?.beginEdit(messageId)

    /**
     * 把某条待发消息**置顶**（下一条就发它）。只改队列顺序，**不打断**当前轮次——
     * 想立刻发走 [sendInterrupting]。
     *
     * 没派发失败也要调一次 `dispatchNextQueuedMessage`：置顶的常见场景正是「队列还没在跑」
     * （比如上一轮刚结束、队列因某条卡住而停），这时得靠它把队列重新推起来。
     * 与 [removeQueuedMessage] 不同，这里**不清理附件**——消息只是换了位置，仍被队列引用着。
     */
    fun moveQueuedMessageToFront(conversationId: Uuid, messageId: Uuid) {
        sessions[conversationId]?.messageQueue?.moveToFront(messageId)
        dispatchNextQueuedMessage(conversationId)
    }

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null,
        annotations: List<UIMessageAnnotation>? = null,
    ) {
        sessions[conversationId]?.messageQueue?.finishEdit(messageId, parts, annotations)
            ?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

    fun resumeMessageQueue(conversationId: Uuid) {
        sessions[conversationId]?.messageQueue?.resume()
        dispatchNextQueuedMessage(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences = buildSet {
                    for (candidate in candidates) {
                        if (conversationRepo.hasFileReference(candidate)) add(candidate)
                    }
                }
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessions.values.toList()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.messageQueue.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences - chatDraftStore?.allReferencedLocalFileUrls().orEmpty()
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                Log.w(TAG, "Failed to clean queued attachments", e)
            }
        }
    }

    /** 当前无生成任务且无待审批工具时才派发下一条（与审批串行化天然对齐）。返回派发的 Job（供语音模式观测）。 */
    private fun dispatchNextQueuedMessage(conversationId: Uuid): Job? {
        val session = sessions[conversationId] ?: return null
        synchronized(session) {
            if (session.deleting || (session.state.value.groupChat != null && manualCompressRegistry.isActive(conversationId)) || session.getJob() != null || session.state.value.currentMessages.any { message ->
                    message.parts.any { it is UIMessagePart.Tool && it.isPending }
                }) return null
            val next = session.messageQueue.takeNext() ?: return null
            session.submittingMessage = next
            return sendQueuedMessage(session, next)
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        // 新一轮开始：上一轮还在飞的标题/建议直接作废（用户已经在发新消息，旧结果没有意义）
        auxJobs.cancelAll(conversationId)
        val content = queued.parts
        val answer = queued.answer
        val previousAssistantIds = session.state.value.currentMessages.map { it.id }.toSet()
        // 新一轮开始（新的用户消息）：重置三个护栏 + 换新后台任务归属令牌。
        // 这是「轮」的真正边界——工具审批的续跑不走这里，故护栏的历史跨审批保留。
        // **必须在这里同步调用**（不能挪进下面的生成协程体）：`setJob` 注册取消回调时要捕获
        // 令牌，而协程体可能晚于 `session.setJob(job)` 才开始执行。
        // 归属令牌随队列项带入（P0.5 定时取消）：`sched:<runId>` 让取消入口只凭 runId 就能停；
        // 用户路径恒为 null ⇒ 换新随机令牌，与过去逐位一致。
        session.beginNewTurn(queued.turnOwner)
        // 闸门随本轮队列项带入（beginNewTurn 已清空，这里覆盖；用户发起的轮次恒为 null）
        session.turnLoopGate = queued.loopGate
        // Phone Use 来源门控随本轮队列项带入：只有 App 交互回合允许。重生成/续写在各自
        // 入口同样置 true（用户手动发起），后台工作区续跑保持 false。
        session.phoneUseAllowedForTurn = queued.allowPhoneUse
        val job = appScope.launch {
            try {
                // 派发新消息前的兜底收尾：正常情况下闸门（getJob() != null / pending 工具）已经保证
                // 不该有残留 pending，这里防的是「gate 检查之后、派发之前」新出现的。
                // 用默认理由（UserCancelled）——这类残留不是插队造成的。
                finishInterruptedPendingTools(conversationId, InterruptReason.UserCancelled)

                val settings = awaitSettings()
                workspaceNoticeInbox.beforeUser(session)
                val currentConversation = session.state.value
                // 冷启动（尤其后台进程刚被拉起）时 settingsFlow 仍是 dummy：用 awaitSettings 等真实配置
                val assistant = settings.getAssistantById(currentConversation.assistantId)
                    ?: settings.getCurrentAssistant()
                val proactive = queued.annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>()
                    .any { it.proactive }
                val processedContent = if (proactive || currentConversation.groupChat != null) {
                    content
                } else {
                    preprocessUserInputParts(
                        parts = content,
                        assistant = assistant,
                        macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
                        promptPresets = settings.promptPresets,
                    )
                }

                // 添加消息：挂到**激活叶子**之下（树形分支 P1——不是列表尾，而是路径尾），
                // 并把激活叶子推进到新节点（路径延伸）
                val pathTailId = currentConversation.pathNodes().lastOrNull()?.id
                    ?: currentConversation.activeLeafNodeId?.takeIf { it in currentConversation.missingNodeParents }
                val userNode = UIMessage(
                    role = if (proactive) MessageRole.SYSTEM else MessageRole.USER,
                    isSynthetic = queued.annotations.any { it is UIMessageAnnotation.ScheduledTrigger },
                    parts = processedContent,
                    // #1906：引用随队列项一起落地成注解（展开成请求文本在 QuoteTransformer）
                    annotations = queued.annotations,
                ).toMessageNode().copy(parentId = pathTailId)
                val newConversation = currentConversation.copy(
                    messageNodes = currentConversation.messageNodes + userNode,
                    activeLeafNodeId = userNode.id,
                )
                saveConversation(conversationId, newConversation)
                session.submittingMessage = null

                // 开始补全
                if (answer) {
                    val group = currentConversation.groupChat
                    if (group == null) handleMessageComplete(conversationId)
                    else {
                        val effectiveMode = queued.groupReplyMode ?: group.replyMode
                        val effectiveDiscussion = queued.groupDiscussion ?: group.discussion
                        val effectiveGroup = group.copy(replyMode = effectiveMode, discussion = effectiveDiscussion)
                        val plan = queued.groupSpeakers.ifEmpty { effectiveGroup.replyPlan() }
                        val parameters = queued.groupParameters.ifEmpty { plan.map { effectiveGroup.captureParameters(settings, it) } }
                        require(parameters.map { it.assistantId } == plan) { "群聊轮次参数与成员顺序不匹配" }
                        if (effectiveMode == GroupReplyMode.ROUND_ROBIN || effectiveMode == GroupReplyMode.MODERATED) {
                            val liveRoster = group.members.map { member ->
                                settings.getAssistantById(member.assistantId)?.let {
                                    member.copy(name = it.name.ifBlank { "未命名助手" })
                                } ?: member
                            }
                            val discussionSession = GroupDiscussionSession(
                                mode = effectiveMode,
                                config = effectiveDiscussion,
                                roster = liveRoster,
                                parametersByMember = parameters.associateBy { it.assistantId },
                                clockMs = { SystemClock.elapsedRealtime() },
                                accountProviderRequestsLive = true,
                            )
                            runGroupDiscussionTurn(conversationId, discussionSession, resumeFirst = false)
                        } else {
                            prepareGroupRound(conversationId, settings, parameters)
                            runGroupRound(conversationId, GroupReplyRound(parameters))
                        }
                    }
                    if (queued.turnOwner?.startsWith("sched:") == true) bridgeScheduledMemoryApprovals(session, queued.turnOwner)
                }

                _generationDoneFlow.emit(conversationId)
                // 语音模式：等本轮生成真正落库后，把新增的 assistant 文本 resolve 给 reply。
                queued.reply?.completeWith(runCatching {
                    val messages = session.state.value.currentMessages
                    check(!session.messageQueue.state.value.paused) {
                        context.getString(R.string.chat_page_voice_generation_failed)
                    }
                    check(messages.none { message ->
                        message.parts.any { it is UIMessagePart.Tool && it.isPending }
                    }) { context.getString(R.string.chat_page_voice_tool_approval) }
                    messages
                        .filter { it.id !in previousAssistantIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
            } catch (e: Exception) {
                e.printStackTrace()
                if (e is CancellationException) throw e
                session.messageQueue.pause()
                addError(e, conversationId, title = context.getString(R.string.error_title_send_message))
            }
        }
        job.invokeOnCompletion { cause ->
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
            }
            if (cause != null) queued.reply?.completeExceptionally(cause)
            if (!session.deleting) appScope.launch { dispatchNextQueuedMessage(conversationId) }
        }
        session.setJob(job)
        return job
    }

    private suspend fun recordScheduledMemorySync(session: ConversationSession, messages: List<UIMessage>, available: Boolean, owner: String) {
        if (session.backgroundTaskOwner != owner) return
        val trigger = messages.lastOrNull { it.semanticRole == MessageRole.USER }?.annotations
            ?.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>()?.lastOrNull()
        val runId = if (owner.startsWith("sched:")) owner.removePrefix("sched:") else trigger?.runId ?: return
        val evidence = app.androidrik.rikkahub.data.scheduled.captureRunEvidence(runId, messages, available, finished = false)
        if (evidence.memorySync != session.lastScheduledMemoryState || evidence.receipts != session.lastScheduledMemoryReceipts) {
            database.scheduledTaskDao().updateMemoryEvidence(runId, evidence.memorySync, evidence.receipts)
            session.lastScheduledMemoryState = evidence.memorySync
            session.lastScheduledMemoryReceipts = evidence.receipts
        }
    }

    private suspend fun bridgeScheduledMemoryApprovals(session: ConversationSession, owner: String) {
        val notifications = RunNotifications(context)
        val approvals = SubagentApprovalNotifications(context, settingsStore, notifications)
        val started = SystemClock.elapsedRealtime()
        app.androidrik.rikkahub.data.task.bridgeScheduledMemoryApprovals(
            pending = {
                if (session.backgroundTaskOwner != owner) emptyList()
                else app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools(session.state.value.currentMessages)
            },
            decide = { tools ->
                val early = tools.mapNotNull { tool -> session.scheduledMemoryDecisions[tool.toolCallId]?.let {
                    tool.toolCallId to if (it) ToolApprovalState.Approved else ToolApprovalState.Denied(app.androidrik.rikkahub.data.ai.USER_DENIED_REASON)
                } }.toMap()
                val waiting = tools.filterNot { it.toolCallId in early }
                try {
                early + if (waiting.isEmpty()) emptyMap() else app.androidrik.rikkahub.data.task.awaitRunApproval(
                    owner, "定时任务记忆写入", waiting, session.id.toString(), true,
                    (SubagentRunner.APPROVAL_TIMEOUT_MS - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(1L),
                    routeAvailable = notifications::approvalRouteAvailable,
                    postNotification = {
                        waiting.forEach { tool -> session.scheduledMemoryDecisions[tool.toolCallId]?.let {
                            app.androidrik.rikkahub.data.ai.SubagentApprovalQueue.resolve(tool.toolCallId, it)
                        } }
                        approvals.postApprovalNotification(owner, "定时任务记忆写入", waiting, session.id.toString())
                    },
                    cancelNotification = { approvals.cancelApprovalNotification(owner) },
                )
                } catch (e: CancellationException) {
                    // Scheduled cancellation must release pending tools without pausing unrelated user input.
                    withContext(NonCancellable) {
                        if (session.backgroundTaskOwner == owner) finishInterruptedPendingTools(session.id, InterruptReason.UserCancelled)
                    }
                    throw e
                }
            },
            apply = { decisions ->
                if (session.backgroundTaskOwner == owner) {
                    val current = session.state.value
                    val pendingIds = app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools(current.currentMessages).map { it.toolCallId }.toSet()
                    val safe = decisions.filterKeys { it in pendingIds }
                    saveConversation(session.id, current.mergeGenerationMessages(
                        app.androidrik.rikkahub.data.ai.applyApprovalDecisions(current.currentMessages, safe)))
                }
            },
            resume = { if (session.backgroundTaskOwner == owner) handleMessageComplete(session.id) },
            onLimit = { addError(IllegalStateException("Scheduled memory approval limit reached"), session.id,
                title = context.getString(R.string.error_title_generation)) },
        )
    }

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
     * Phone Use 的回合授权/拒绝要覆盖**同批所有** Pending 的 `phone_use`：
     * 模型可能一次发多个动作，批准一个后其余仍停在 Pending 会等一张不会再出现的卡。
     */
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

    private fun applyPhoneUseBatchDecision(
        conversation: Conversation,
        approved: Boolean,
        reason: String,
    ): Conversation {
        val state = if (approved) ToolApprovalState.Approved else ToolApprovalState.Denied(reason)
        var changed = false
        val nodes = conversation.messageNodes.map { node ->
            var nodeChanged = false
            val messages = node.messages.map { msg ->
                var msgChanged = false
                val parts = msg.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.isPending && part.toolName == PHONE_USE_TOOL_NAME) {
                        msgChanged = true
                        part.copy(approvalState = state)
                    } else {
                        part
                    }
                }
                if (msgChanged) {
                    nodeChanged = true
                    msg.copy(parts = parts)
                } else {
                    msg
                }
            }
            if (nodeChanged) {
                changed = true
                node.copy(messages = messages)
            } else {
                node
            }
        }
        return if (changed) conversation.copy(messageNodes = nodes) else conversation
    }

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
        /**
         * 跳过（design-ask-user-interrupt §6）：工具结果直接写 `status=skipped` 的
         * 合成输出（与 [cancelToolByUser] 同形态），卡片置为 Denied(用户已跳过此步骤)。
         * output 已填 ⇒ isExecuted=true ⇒ 续跑时不再执行该工具，直接带结果推进。
         */
        skip: Boolean = false,
    ) {
        val session = getOrCreateSession(conversationId)
        val scheduledMemory = session.backgroundTaskOwner.startsWith("sched:") && session.getJob() != null &&
            app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools(session.state.value.currentMessages).any { it.toolCallId == toolCallId }
        if (scheduledMemory && answer == null) {
            // Covers clicks arriving before notification registration as well as concurrent notification/UI decisions.
            val decision = session.scheduledMemoryDecisions.putIfAbsent(toolCallId, approved && !skip) ?: (approved && !skip)
            app.androidrik.rikkahub.data.ai.SubagentApprovalQueue.resolve(toolCallId, decision)
            return
        }
        val previousJob = session.getJob()

        val job = appScope.launch {
            try {
                // 串行化审批落地：等前任决策保存完成后再应用本决策——连续审批不互相打断
                //（55506496 修复：旧实现 setJob 会 cancel 前任 → 连续工具审批丢失）。
                afterPreviousGeneration(previousJob) {
                    val conversation = session.state.value
                    // 忽略双击与对已完成/不活跃工具的过期审批：已执行（isExecuted）或已取消
                    // 的工具不再等待审批，直接跳过本次落地。
                    if (conversation.currentMessages.none { message ->
                            message.getTools().any { it.toolCallId == toolCallId && it.isPending }
                        }) return@afterPreviousGeneration
                    // 以下几处都限定「尚未执行」的同 id 调用：部分中转每轮都从 call_0 重新编号，
                    // 上一轮已执行的同 id 旧调用不能被这次审批改写（skip 分支会直接覆盖 output）。
                    val groupApprovalSpeaker = conversation.currentMessages.firstOrNull { message ->
                        message.parts.any {
                            it is UIMessagePart.Tool && it.toolCallId == toolCallId && !it.isExecuted
                        }
                    }?.groupSpeakerId
                    // Phone Use：批准 = 本轮后续动作也不再问；拒绝 = 本轮后续变更动作不再装配。
                    val phoneUseApproval = conversation.currentMessages.any { message ->
                        message.getTools().any {
                            it.toolCallId == toolCallId && !it.isExecuted && it.toolName == PHONE_USE_TOOL_NAME
                        }
                    }
                    if (phoneUseApproval) {
                        if (approved && !skip) {
                            session.phoneUseApprovedForTurn = true
                        } else {
                            session.phoneUseDeniedForTurn = true
                        }
                    }
                    val skipped = InterruptReason.SkippedQuestion
                    val newApprovalState = when {
                        answer != null -> ToolApprovalState.Answered(answer)
                        approved -> ToolApprovalState.Approved
                        else -> ToolApprovalState.Denied(reason)
                    }

                    // 内存态更新：短路重建，只有包含目标 tool 的分支才深拷贝，
                    // 避免每次批准都全量重建整棵消息树（大量命令批准时主线程累积阻塞 → ANR）。
                    val updatedNodes = conversation.messageNodes.map { node ->
                        val targetMsgIndex = node.messages.indexOfFirst { msg ->
                            msg.parts.any {
                                it is UIMessagePart.Tool && it.toolCallId == toolCallId && !it.isExecuted
                            }
                        }
                        if (targetMsgIndex < 0) {
                            node
                        } else {
                            val targetMsg = node.messages[targetMsgIndex]
                            val updatedParts = targetMsg.parts.map { part ->
                                if (part is UIMessagePart.Tool && part.toolCallId == toolCallId && !part.isExecuted) {
                                    if (skip) {
                                        part.copy(
                                            output = listOf(
                                                UIMessagePart.Text(
                                                    """{"status":"${skipped.toolStatus}","error":"${skipped.toolOutputError}"}"""
                                                )
                                            ),
                                            approvalState = ToolApprovalState.Denied(reason = skipped.approvalReason),
                                        )
                                    } else {
                                        part.copy(approvalState = newApprovalState)
                                    }
                                } else {
                                    part
                                }
                            }
                            node.copy(
                                messages = node.messages.mapIndexed { i, msg ->
                                    if (i == targetMsgIndex) msg.copy(parts = updatedParts) else msg
                                }
                            )
                        }
                    }
                    // 同批可能还有别的 phone_use 在 Pending：本轮授权/拒绝要一并落地，
                    // 否则批准后它们继续等一张不会再出现的卡（工具已从本轮装配里移除）。
                    val decidedConversation = if (phoneUseApproval) {
                        applyPhoneUseBatchDecision(
                            conversation = conversation.copy(messageNodes = updatedNodes),
                            approved = approved && !skip,
                            reason = reason,
                        )
                    } else {
                        conversation.copy(messageNodes = updatedNodes)
                    }

                    // 持久化移 IO 线程：Room 写 + 深拷贝不在主线程执行
                    withContext(Dispatchers.IO) {
                        saveConversation(conversationId, decidedConversation)
                    }

                    // Check if there are still pending tools（用批量决策后的树：同批 phone_use 已一并落地）
                    val hasPendingTools = decidedConversation.messageNodes.any { node ->
                        node.currentMessage.parts.any { part ->
                            part is UIMessagePart.Tool && part.isPending
                        }
                    }

                    // Only continue generation when all pending tools are handled
                    if (!hasPendingTools) {
                        // β: yield 让出主线程，先让"批准状态更新 → Compose 重组"完成渲染，
                        // 再重启生成，避免状态更新与生成首帧双重组在同一帧竞争主线程（交互卡顿）
                        yield()
                        resumeAfterGroupApproval(conversationId, groupApprovalSpeaker, approved && !skip)
                    }

                    _generationDoneFlow.emit(conversationId)
                }
            } catch (e: Exception) {
                addError(e, conversationId, title = context.getString(R.string.error_title_tool_approval))
            }
        }

        session.setJob(job, cancelPrevious = false)
    }

    /** 拼装预览与预热（批次 8 拆出，见 [PromptInspectionController]）。 */
    private val promptInspection = PromptInspectionController(
        context = context,
        appScope = appScope,
        settingsStore = settingsStore,
        pluginManager = pluginManager,
        mcpManager = mcpManager,
        transformerRegistry = transformerRegistry,
        chatToolFactory = chatToolFactory,
        memoryRepository = memoryRepository,
        sharedMemories = sharedMemories,
        isScheduled = { sessions[it]?.backgroundTaskOwner?.startsWith("sched:") == true },
        memoryFiles = memoryFiles,
        conversationFlow = { getConversationFlow(it) },
        loadWorldBookTimingState = { loadWorldBookTimingState(it) },
    )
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
        const val PERF_TAG = "PromptInspectionPerf"

        /**
         * 冷启动等设置落盘的兜底上限（见 [awaitSettings]）。正常 DataStore 首读是百毫秒级；
         * 超时说明读链异常，此时退回 dummy 并让下游报「未配置模型」的可见错误，而不是挂死。
         */
        val SETTINGS_AWAIT_TIMEOUT = 15.seconds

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
        session.getJob()?.cancel()

        val job = appScope.launch {
            try {
                val conversation = session.state.value
                // 找到所有 pending tools，统一置 Approved
                var approvedCount = 0
                val updatedNodes = conversation.messageNodes.map { node ->
                    var nodeChanged = false
                    val updatedMessages = node.messages.map { msg ->
                        val updatedParts = msg.parts.map { part ->
                            if (part is UIMessagePart.Tool && part.isPending) {
                                nodeChanged = true
                                approvedCount++
                                if (part.toolName == PHONE_USE_TOOL_NAME) {
                                    session.phoneUseApprovedForTurn = true
                                }
                                part.copy(approvalState = ToolApprovalState.Approved)
                            } else {
                                part
                            }
                        }
                        if (nodeChanged) msg.copy(parts = updatedParts) else msg
                    }
                    if (nodeChanged) node.copy(messages = updatedMessages) else node
                }
                if (approvedCount == 0) return@launch // 没有待批准工具，无需处理

                val groupApprovalSpeaker = conversation.currentMessages.lastOrNull { message -> message.getTools().any { it.isPending } }?.groupSpeakerId
                val updatedConversation = conversation.copy(messageNodes = updatedNodes)
                withContext(Dispatchers.IO) {
                    saveConversation(conversationId, updatedConversation)
                }

                // 批量批准后没有 pending，继续生成
                // β: yield 让出主线程，先完成"批量批准状态 → 重组"渲染，再重启生成
                yield()
                resumeAfterGroupApproval(conversationId, groupApprovalSpeaker)
                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                addError(e, conversationId, title = context.getString(R.string.error_title_tool_approval))
            }
        }

        session.setJob(job)
    }

    private suspend fun runGroupRound(conversationId: Uuid, round: GroupReplyRound, resumeFirst: Boolean = false) {
        val session = getOrCreateSession(conversationId)
        session.groupReplyRound = round
        var resume = resumeFirst
        try {
            while (session.groupReplyRound === round) {
                currentCoroutineContext().ensureActive()
                val parameters = round.current ?: break
                val previousId = session.state.value.currentMessages.lastOrNull()?.id
                val wasResume = resume
                val before = errors.value.filter { it.conversationId == conversationId }.toSet()
                if (!resume) {
                    // 单个发言者的回复级护栏：不能走 beginNewTurn（会清掉组轮次状态并换令牌）
                    session.beginGroupSpeakerTurn()
                }
                handleMessageComplete(conversationId, groupSpeakerId = parameters.assistantId,
                    groupParameters = parameters, resumeGroupTools = resume)
                resume = false
                if (session.state.value.pendingToolCalls.isNotEmpty()) return
                val last = session.state.value.currentMessages.lastOrNull()
                val finalText = last?.parts?.lastOrNull() as? UIMessagePart.Text
                if (session.messageQueue.state.value.paused || last?.finishIncomplete == true ||
                    last?.groupSpeakerId != parameters.assistantId || (!wasResume && last.id == previousId) || finalText?.text.isNullOrBlank() ||
                    errors.value.any { it.conversationId == conversationId && it !in before } || round.stopAfterCurrent) break
                round.index++
            }
        } catch (error: Throwable) {
            if (session.groupReplyRound === round) session.groupReplyRound = null
            throw error
        }
        if (session.groupReplyRound === round) session.groupReplyRound = null
    }

    private suspend fun runGroupDiscussionTurn(
        conversationId: Uuid,
        discussion: GroupDiscussionSession,
        resumeFirst: Boolean,
    ) {
        val session = getOrCreateSession(conversationId)
        session.groupDiscussionSession = discussion
        val requestObserver = GroupDiscussionRequestObserver(discussion.ledger) {
            if (session.groupDiscussionSession === discussion) {
                session.groupDiscussionState.value = session.groupDiscussionState.value?.copy(
                    requestsUsed = discussion.ledger.requestsUsed,
                    tokensUsed = discussion.ledger.tokensUsed,
                    elapsedSeconds = discussion.ledger.elapsedSeconds,
                )
            }
        }
        try {
            val outcome = runGroupDiscussion(
                session = discussion,
                resumeFirst = resumeFirst,
                prepareContext = {
                    prepareGroupRound(
                        conversationId, awaitSettings(), discussion.parametersByMember.values.toList(),
                        requestObserver = requestObserver,
                    )
                },
                onStateChanged = { state ->
                    if (session.groupDiscussionSession === discussion) {
                        session.groupDiscussionState.value = state
                    }
                },
                ensureContextFits = { speakerParams, canCompress ->
                    ensureGroupDiscussionMemberContextFits(conversationId, speakerParams, canCompress, requestObserver)
                },
                routeModerator = { moderatorParams, eligibleCandidates, correctionHint ->
                    callGroupDiscussionModerator(
                        conversationId = conversationId,
                        discussion = discussion,
                        moderatorParams = moderatorParams,
                        eligibleCandidates = eligibleCandidates,
                        correctionHint = correctionHint,
                        requestObserver = requestObserver,
                    )
                },
                speakMember = { speakerParams, decision, guidance, resumeTools, maxSteps ->
                    executeGroupDiscussionSpeakerTurn(
                        conversationId = conversationId,
                        speakerParams = speakerParams,
                        decision = decision,
                        guidance = guidance,
                        resumeTools = resumeTools,
                        maxSteps = maxSteps,
                        requestObserver = requestObserver,
                    )
                },
            )
            if (!outcome.active && session.groupDiscussionSession === discussion) {
                session.groupDiscussionSession = null
            }
        } catch (error: Throwable) {
            if (session.groupDiscussionSession === discussion) {
                discussion.ledger.pauseClock()
                discussion.finished = true
                session.groupDiscussionState.value = discussion.snapshot(
                    phase = GroupDiscussionPhase.FINISHED,
                    active = false,
                    speakerName = null,
                    stopReason = if (error is CancellationException) GroupDiscussionStopReason.USER_STOPPED else GroupDiscussionStopReason.MEMBER_ERROR,
                    stopDetail = error.message,
                )
                session.groupDiscussionSession = null
            }
            throw error
        }
    }

    private suspend fun ensureGroupDiscussionMemberContextFits(
        conversationId: Uuid,
        speakerParams: GroupTurnParameters,
        canCompress: Boolean,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver,
    ): GroupContextCheckOutcome {
        val settings = awaitSettings()
        val conversation = getConversationFlow(conversationId).value
        val resolved = runCatching {
            conversation.resolveGroupMember(settings, speakerParams.assistantId, speakerParams)
        }.getOrElse { failure ->
            return GroupContextCheckOutcome.Overflow(failure.message ?: "无法解析发言成员配置")
        }
        val budget = withContext(Dispatchers.Default) {
            conversation.groupContextBudget(settings, resolved)
        }
        if (budget.inputLimit <= 0) {
            return GroupContextCheckOutcome.Overflow("成员模型窗口不足以保留回复预算，请调整模型或回复长度")
        }
        val shouldCompress = settings.autoCompressEnabled && (
            !budget.fits ||
                budget.inputTokens.toLong() * 100 >= budget.inputLimit.toLong() * settings.autoCompressThresholdPercent
            )
        if (!shouldCompress) {
            return if (budget.fits) GroupContextCheckOutcome.Fits
            else GroupContextCheckOutcome.Overflow("该成员的上下文已超出模型预算，请先压缩或调整本群模型")
        }
        if (!canCompress) {
            return if (budget.fits) GroupContextCheckOutcome.Fits
            else GroupContextCheckOutcome.Overflow("剩余预算不足以执行压缩且上下文已超限")
        }
        val session = getOrCreateSession(conversationId)
        val previous = session.processingStatus.value
        session.processingStatus.value = "正在压缩群公开历史"
        val result = try {
            compressToCheckpoint(
                conversationId = conversationId,
                windowTokens = budget.inputLimit,
                targetTokens = minOf(settings.autoCompressTargetTokens, (budget.inputLimit / 4).coerceAtLeast(1)),
                retainRatio = settings.autoCompressRetainPercent / 100.0,
                followModel = resolved.model,
                groupRoundStart = true,
                requestObserver = requestObserver,
            )
        } finally {
            session.processingStatus.value = previous
        }
        if (result.isFailure) {
            val err = result.exceptionOrNull()
            if (err is CancellationException) throw err
            return if (budget.fits) GroupContextCheckOutcome.Fits
            else GroupContextCheckOutcome.Overflow(err?.message ?: "轮间群历史压缩失败")
        }
        val latest = getConversationFlow(conversationId).value
        val fitsAfter = withContext(Dispatchers.Default) { latest.groupContextBudget(settings, resolved).fits }
        if (!fitsAfter) {
            return GroupContextCheckOutcome.Overflow("群聊上下文压缩后仍超出成员模型预算，已停止讨论")
        }
        // Every actual compression attempt has already been charged, including failed attempts.
        return GroupContextCheckOutcome.Compressed(0, 0)
    }

    private suspend fun callGroupDiscussionModerator(
        conversationId: Uuid,
        discussion: GroupDiscussionSession,
        moderatorParams: GroupTurnParameters,
        eligibleCandidates: List<Uuid>,
        correctionHint: String?,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver,
    ): GroupModeratorCallOutcome {
        val settings = awaitSettings()
        val conversation = getConversationFlow(conversationId).value
        val resolvedModerator = runCatching {
            conversation.resolveGroupMember(settings, moderatorParams.assistantId, moderatorParams)
        }.getOrElse { failure ->
            return GroupModeratorCallOutcome.Failed(failure.message ?: "无法解析主持人配置", requestsUsed = 0)
        }
        val provider = resolvedModerator.model.findProvider(settings.providers)
            ?: return GroupModeratorCallOutcome.Failed("主持人的模型提供商已删除", requestsUsed = 0)
        val groupContext = requireNotNull(resolvedModerator.assistant.groupChatContext)
        val promptMessages = withContext(Dispatchers.Default) {
            buildModeratorPromptMessages(
                moderator = groupContext.speaker,
                members = discussion.roster,
                eligibleCandidateIds = eligibleCandidates,
                windowMessages = conversation.requestWindowMessages(),
                publicMemory = groupContext.publicMemory,
                memoryBudgetTokens = groupContext.memoryBudgetTokens,
                turnsCompleted = discussion.ledger.turnsCompleted,
                maxTurns = discussion.effectiveMaxTurns,
                requestsUsed = discussion.ledger.requestsUsed,
                maxRequests = discussion.config.budget.maxRequests,
                tokensUsed = discussion.ledger.tokensUsed,
                maxTotalTokens = discussion.config.budget.maxTotalTokens,
                elapsedSeconds = discussion.ledger.elapsedSeconds,
                maxDurationSeconds = discussion.config.budget.maxDurationSeconds,
                recentSpeakers = discussion.recentSpeakers,
                correctionHint = correctionHint,
            )
        }
        val estimatedInput = withContext(Dispatchers.Default) { estimateTokenCount(promptMessages) }
        val modWindow = resolvedModerator.model.effectiveContextLength(settings)
        if (estimatedInput + 256 > modWindow) {
            return GroupModeratorCallOutcome.Failed("主持人上下文已超出模型窗口，已终止讨论", requestsUsed = 0)
        }

        val session = getOrCreateSession(conversationId)
        val previousStatus = session.processingStatus.value
        session.processingStatus.value = "主持人「${groupContext.speaker.name}」正在决定下一位发言者"
        return try {
            val providerHandler = usageRecorder.wrap(
                providerManager.getProviderByType(provider),
                UsageTag(UsageSource.CHAT, assistantId = moderatorParams.assistantId, conversationId = conversationId),
                requestObserver = requestObserver,
            )
            val result = withContext(Dispatchers.IO) {
                providerHandler.generateText(
                    providerSetting = provider,
                    messages = promptMessages,
                    params = backgroundTextGenerationParams(
                        model = resolvedModerator.model,
                        reasoningLevel = resolvedModerator.parameters.reasoningLevel,
                    ).copy(sessionId = conversationId.toString()),
                )
            }
            val rawText = result.message.toText().orEmpty()
            GroupModeratorCallOutcome.Success(rawText = rawText, tokensUsed = 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Group moderator routing failed for $conversationId", failure)
            GroupModeratorCallOutcome.Failed(
                detail = failure.message?.takeIf { it.isNotBlank() } ?: "主持人请求失败",
                requestsUsed = 0,
                tokensUsed = 0,
            )
        } finally {
            session.processingStatus.value = previousStatus
        }
    }

    private suspend fun executeGroupDiscussionSpeakerTurn(
        conversationId: Uuid,
        speakerParams: GroupTurnParameters,
        decision: UIMessageAnnotation.GroupTurnDecision,
        guidance: String?,
        resumeTools: Boolean,
        maxSteps: Int,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver,
    ): GroupMemberTurnOutcome {
        val session = getOrCreateSession(conversationId)
        val previousId = session.state.value.currentMessages.lastOrNull()?.id
        val beforeErrors = errors.value.filter { it.conversationId == conversationId }.toSet()
        if (!resumeTools) {
            // 同上：发言者轮边界只清回复级护栏，用户轮状态与归属令牌保持不动
            session.beginGroupSpeakerTurn()
        }
        try {
            handleMessageComplete(
                conversationId = conversationId,
                groupSpeakerId = speakerParams.assistantId,
                groupParameters = speakerParams,
                resumeGroupTools = resumeTools,
                groupDecisionAnnotation = decision,
                groupTurnGuidance = guidance,
                groupMaxStepsOverride = maxSteps,
                groupRequestObserver = requestObserver,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            addError(failure, conversationId, title = "群聊发言失败")
            return GroupMemberTurnOutcome.Failed(
                detail = failure.message ?: "成员发言失败",
                requestsUsed = 0,
                tokensUsed = 0,
            )
        }
        currentCoroutineContext().ensureActive()
        val currentConv = session.state.value
        val last = currentConv.currentMessages.lastOrNull()
        // Production accounting happens per provider attempt rather than once per logical tool loop.
        val reqs = 0
        val tokens = 0
        if (currentConv.pendingToolCalls.isNotEmpty()) {
            return GroupMemberTurnOutcome.PendingApproval(requestsUsed = reqs, tokensUsed = tokens)
        }
        val finalText = last?.parts?.lastOrNull() as? UIMessagePart.Text
        val newError = errors.value.firstOrNull { it.conversationId == conversationId && it !in beforeErrors }
        if (session.messageQueue.state.value.paused ||
            last?.finishIncomplete == true ||
            last?.groupSpeakerId != speakerParams.assistantId ||
            (!resumeTools && last.id == previousId) ||
            finalText?.text.isNullOrBlank() ||
            newError != null
        ) {
            val detail = when {
                newError != null -> newError.error.message?.takeIf { it.isNotBlank() } ?: newError.title ?: "成员发言发生错误"
                last?.finishIncomplete == true -> "成员回复因连接中断未完成"
                finalText?.text.isNullOrBlank() -> "成员未返回有效正文"
                else -> "成员回复未能正常完成"
            }
            return GroupMemberTurnOutcome.Failed(detail = detail, requestsUsed = reqs, tokensUsed = tokens)
        }
        return GroupMemberTurnOutcome.Completed(requestsUsed = reqs, tokensUsed = tokens)
    }

    private suspend fun resumeAfterGroupApproval(conversationId: Uuid, speakerId: Uuid?, approved: Boolean = true) {
        val session = getOrCreateSession(conversationId)
        if (session.state.value.groupChat == null) {
            handleMessageComplete(conversationId, resumeToolApproval = true)
            return
        }
        requireNotNull(speakerId) { "群工具缺少发起成员，无法继续" }
        val discussion = session.groupDiscussionSession?.takeIf { it.currentSpeaker?.assistantId == speakerId }
        if (discussion != null) {
            if (!approved) {
                discussion.stopAfterCurrent = true
                discussion.stopAfterCurrentReason = GroupDiscussionStopReason.TOOL_DENIED
            }
            runGroupDiscussionTurn(conversationId, discussion, resumeFirst = true)
            return
        }
        val round = session.groupReplyRound?.takeIf { it.current?.assistantId == speakerId }
        if (round != null) {
            if (!approved) round.stopAfterCurrent = true
            runGroupRound(conversationId, round, resumeFirst = true)
        } else handleMessageComplete(conversationId, groupSpeakerId = speakerId, resumeGroupTools = true)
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
    ) {
        val activeSession = getOrCreateSession(conversationId)
        activeSession.replyMessageId.value = null
        // 冷启动安全的设置读取：起手值是 Settings.dummy()，直接 first() 会拿到空 providers /
        // 随机 chatModelId ⇒ 下面的模型解析必然失败（2026-10-30 定时任务真机事故）
        val settings = awaitSettings()
        val initialConversation = getConversationFlow(conversationId).value
        val group = initialConversation.groupChat
        val pendingGroupSpeaker = initialConversation.currentMessages.lastOrNull()?.takeIf { message ->
            message.role == MessageRole.ASSISTANT && message.getTools().any { !it.isExecuted }
        }?.groupSpeakerId
        val rawResolvedGroup = if (group != null) initialConversation.resolveGroupMember(settings,
            groupSpeakerId ?: pendingGroupSpeaker ?: group.selectedSpeakerId, groupParameters,
            speakerNameSnapshot = if (resumeGroupTools) initialConversation.currentMessages.lastOrNull()?.groupSpeakerName else null) else null
        val resolvedGroup = rawResolvedGroup?.let { resolved ->
            val baseContext = requireNotNull(resolved.assistant.groupChatContext)
            val context = if (groupTurnGuidance.isNullOrBlank()) baseContext else baseContext.copy(turnGuidance = groupTurnGuidance)
            if (resumeGroupTools) initialConversation.currentMessages.lastOrNull()?.getTools()
                ?.filter { !it.isExecuted && (it.toolName.startsWith("gmcp_") || it.toolName in setOf("group_use_skill", "group_workspace", "group_shell", "group_linux")) }?.forEach {
                    app.androidrik.rikkahub.data.ai.tools.restoreGroupToolEvidence(it, context)
                }
            val memoryCall = if (resumeGroupTools) initialConversation.currentMessages.lastOrNull()?.getTools()
                ?.firstOrNull { it.toolName == "group_memory" && !it.isExecuted } else null
            val enrichedContext = if (memoryCall == null) context else context.copy(
                writeEvidence = app.androidrik.rikkahub.data.ai.tools.restoreGroupToolEvidence(memoryCall, context),
            )
            resolved.copy(assistant = resolved.assistant.copy(groupChatContext = enrichedContext))
        }
        if (resolvedGroup != null) {
            require(!manualCompressRegistry.isActive(conversationId)) { "请等待本群压缩完成" }
            // Multi-member sends already prepared the whole plan; this check never moves a boundary.
            if (messageRange == null) require(withContext(Dispatchers.Default) {
                initialConversation.groupContextBudget(settings, resolvedGroup).fits
            }) { "该成员的上下文已超出模型预算，请先压缩或调整本群模型；剩余成员未启动" }
        }
        val groupContext = resolvedGroup?.assistant?.groupChatContext
        val baseAssistant = if (groupContext != null) requireNotNull(settings.getAssistantById(groupContext.speaker.assistantId))
            else settings.getAssistantById(initialConversation.assistantId) ?: settings.getCurrentAssistant()
        val configuredAssistant = initialConversation.upstreamConfig?.applyTo(baseAssistant) ?: baseAssistant
        val assistant = resolvedGroup?.assistant ?: if (messageRange == null) {
            configuredAssistant.forMemoryResume(initialConversation.currentMessages.lastOrNull(), initialConversation.memoryDisabled)
        } else {
            configuredAssistant
        }
        val baseModel = resolvedGroup?.model ?: settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
        if (baseModel == null) {
            // **不能静默 return**：这一轮的 job 会秒结、无错误、队列空，调用方（定时任务执行层）
            // 会把「什么都没发生」判成 OK，用户看到的就是「后台触发了却没有回复」。
            // 报成错误卡（并让定时任务据 errors 记 FAILED）才是可诊断的收尾。
            Log.w(TAG, "handleMessageComplete: no model for conversation=$conversationId (settings.init=${settings.init})")
            addError(
                IllegalStateException(context.getString(R.string.agent_run_error_no_model)),
                conversationId,
                title = context.getString(R.string.error_title_generation),
            )
            return
        }
        val configuredModel = initialConversation.upstreamConfig?.applyToModel(baseModel) ?: baseModel
        val scheduled = app.androidrik.workspace.ExecutionScope.parse(activeSession.backgroundTaskOwner).scheduledRunId() != null
        val model = if (scheduled) configuredModel.copy(tools = configuredModel.tools - BuiltInTools.ImageGeneration)
            else configuredModel

        val senderName = if (groupContext != null) {
            "${initialConversation.title.ifBlank { "群聊" }} · ${groupContext.speaker.name}"
        } else if (assistant.useAssistantAvatar) {
            assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
        } else {
            model.displayName
        }

        // 模型自带内置搜索时不注册外挂搜索（上游 #1666）：工具注册与「工具不可用」告警同口径
        val useExternalWebSearch = shouldUseExternalWebSearch(assistant, model, model.findProvider(settings.providers))

        // 流式检查点节流时间戳（见 STREAM_CHECKPOINT_INTERVAL_MS）
        var lastCheckpointAt = 0L

        // 主线程分段计时（诊断 ANR 用）：AppScope 是 Dispatchers.Main，这条链路上的准备阶段
        // （读设置 / 载记忆 / 装工具 / 组装上下文）与逐块处理**都在主线程**。
        // 真机上出过一次 5 秒无响应，而现场只能说明"在数 token"（实测毫秒级），
        // 所以把各段耗时打进日志，让下一次复现能直接点名谁吃掉了主线程。
        val prepStartedAt = SystemClock.elapsedRealtime()

        runCatching {

            // reset suggestions
            updateConversation(conversationId, initialConversation.copy(chatSuggestions = emptyList()))

            // memory tool
            if (groupContext == null && !model.abilities.contains(ModelAbility.TOOL)) {
                if (useExternalWebSearch || mcpManager.getAllAvailableTools().isNotEmpty()) {
                    addError(
                        IllegalStateException(context.getString(R.string.tools_warning)),
                        conversationId,
                        title = context.getString(R.string.error_title_tool_unavailable)
                    )
                }
            }

            // check invalid messages
            checkInvalidMessages(conversationId)

            // 自动压缩（design §4.2 两层分工）：占用达阈值时先把早期历史摘要为检查点，
            // 再按发送窗口组装上下文。失败静默（不影响本次发送，limitContext 仍作兜底）。
            // 重生成历史消息时跳过（走完整轨迹，压缩不改变重生成语义）。
            val autoCompressAt = SystemClock.elapsedRealtime()
            if (messageRange == null && groupContext == null) {
                maybeAutoCompress(conversationId, settings, model)
            }

            val liveConversation = getConversationFlow(conversationId).value
            val newUserMessage = liveConversation.currentMessages.lastOrNull()
                ?.takeIf { messageRange == null && it.role == MessageRole.USER && it.memoryContext == null }
            val conversation = if (newUserMessage == null) {
                liveConversation
            } else {
                val tagged = newUserMessage.copy(memoryContext = assistant.memoryContext(liveConversation.memoryDisabled))
                liveConversation.mergeGenerationMessages(listOf(tagged)).also { updateConversation(conversationId, it) }
            }.let { chatMediaGeneration.snapshot(it) }
            val afterCompressAt = SystemClock.elapsedRealtime()

            // start generating
            val session = getOrCreateSession(conversationId)
            val memoriesAt = SystemClock.elapsedRealtime()
            // 提到局部变量只为一件事：**分段计时**（AppScope=Main，这一段全在主线程上）
            val loadedMemories = if (groupContext != null || conversation.memoryDisabled || assistant.memoryMode == MemoryMode.FILES) {
                // 隐身对话：不加载记忆（注入侧另有 memoryDisabled 门控，这里省掉一次查询）
                emptyList()
            } else {
                // 与两个手动固化入口共用同一口径（见 currentMemoriesFor）
                currentMemoriesFor(assistant)
            }
            // 回写基线保留全量消息，防止检查点合成消息落盘或覆盖历史节点。
            // 重生成历史时只取指定范围，定时任务判断也不能读到目标轮次之后的新用户消息。
            val promptMessages = if (messageRange == null) conversation.currentMessages else
                conversation.currentMessages.subList(messageRange.start, messageRange.endInclusive + 1)
            val sharedMemory = sharedMemories.openSession(
                assistant = assistant,
                disabled = groupContext != null || conversation.memoryDisabled || conversation.assistantId != assistant.id,
                scheduled = scheduled || promptMessages.hasScheduledMemoryTrigger(),
                ownPublicIds = loadedMemories.mapTo(hashSetOf()) { it.id },
                stillEnabled = {
                    val latest = session.state.value
                    !latest.memoryDisabled && latest.groupChat == null && latest.assistantId == assistant.id
                },
            )
            val loadedMemoriesAt = SystemClock.elapsedRealtime()
            val assembledTools = chatToolFactory.createTools(
                sharedMemory = sharedMemory,
                imageMessages = if (messageRange == null) conversation.requestWindowMessages() else promptMessages,
                settings = settings,
                assistant = assistant,
                model = model,
                workspaceCwd = conversation.workspaceCwd,
                conversationId = conversationId.toString(),
                // 后台任务归属 = 本轮 scope（本轮被取消时按它精确收掉这一轮起的进程）
                turnOwner = app.androidrik.workspace.ExecutionScope.parse(session.backgroundTaskOwner),
                workspaceNoticeTarget = run {
                    conversation.currentMessages.lastOrNull { it.role == MessageRole.USER }?.let { anchor ->
                        app.androidrik.workspace.WorkspaceTaskNoticeTarget(
                            conversationId.toString(), conversation.assistantId.toString(), assistant.workspaceId?.toString().orEmpty(),
                            anchor.id.toString(), session.externalNoticeRootScope ?: session.backgroundTaskOwner,
                            (session.externalNoticeRootScope ?: session.backgroundTaskOwner).startsWith("turn:"),
                            deliveryEnabled = settings.workspaceTaskNoticeEnabled,
                        )
                    }
                },
                awaitBackgroundTasks = {
                    val root = session.externalNoticeRootScope ?: session.backgroundTaskOwner
                    check(database.externalNoticeDao().wakeCount(root) < 8) {
                        "Automatic continuation limit reached. Summarize available results and let the user continue explicitly."
                    }
                    val live = session.lastCommittedMessages.value ?: session.state.value.currentMessages
                    val runs = app.androidrik.rikkahub.data.task.selectedSubagentRunIds(live)
                    val events = app.androidrik.rikkahub.data.task.selectedWorkspaceCompletionEvents(live)
                    buildList {
                        for (id in runs) {
                            val run = database.agentRunDao().getRun(id)
                            if (run?.parentConversationId == conversationId.toString() && run.finishedAt == null &&
                                run.deliveryMode == AgentRunEntity.DELIVERY_MODE_RESUME && run.noticeTarget?.let {
                                    app.androidrik.rikkahub.utils.JsonInstant.decodeFromString<app.androidrik.rikkahub.data.task.AgentNoticeTarget>(it).rootScope == root
                                } == true) add("run:$id")
                        }
                        workspaceRepository.observeBackgroundTasks().first().filter {
                            it.isRunning && it.noticeEventId in events && it.noticeRootScope == root
                        }.forEach { add("task:${it.id}") }
                    }
                },
                memoryDisabled = conversation.memoryDisabled,
                // Phone Use：只有 App 交互回合、且本轮没有被用户拒绝过才装配
                allowPhoneUse = session.phoneUseAllowedForTurn && !session.phoneUseDeniedForTurn,
                // goal 连跑（批次 1）：session 上的运行态 + 统一元数据入口的单列持久化；
                // 装配与否仍由助手 LocalToolOption.Goal 开关在工厂侧决定
                goalRun = session.goalRun,
                onGoalPersist = { goal -> setConversationGoal(conversationId, goal) },
                // 插件工具与内置/MCP 段重名 → 该插件段拒绝装配（P2a 拍板 1），这里落成用户可见错误
                onPluginToolsRejected = { pluginId, conflicting ->
                    addError(
                        IllegalStateException("plugin=$pluginId tools=$conflicting"),
                        conversationId,
                        title = "插件工具名称冲突，该插件的工具本轮未启用",
                    )
                },
                groupAccess = groupContext?.let { scope -> app.androidrik.rikkahub.data.ai.tools.GroupToolAccess(
                    current = {
                        require(settingsStore.settingsFlow.value.getAssistantById(scope.speaker.assistantId) != null) { "工具发起成员已删除" }
                        session.state.value
                    },
                    writeMemory = { change -> changeGroupMemory(conversationId, change, scope) },
                    settings = { settingsStore.settingsFlow.value },
                ) },
            )
            Log.i(
                TAG,
                "turn prep phases on ${Thread.currentThread().name}: " +
                    "pre=${memoriesAt - prepStartedAt}ms " +
                    "compress=${afterCompressAt - autoCompressAt}ms " +
                    "memories=${loadedMemoriesAt - memoriesAt}ms " +
                    "tools=${SystemClock.elapsedRealtime() - loadedMemoriesAt}ms",
            )
            // L1 锚点：**会话开始冻结一次**（设计稿 §5）。首次生成时把当前锚点渲染成快照落库，
            // 此后本会话内锚点怎么改都不再漂移（手动刷新点 = 记忆页的「固化为锚点」，
            // 见 refreshFrozenAnchorsForAssistant）。为什么值得这么做：L1 在 system（位置 0），
            // 它一变其后整段前缀全部重算——真机实测命中率 98% → 0%（设计稿 §2）。
            val frozenAnchorIds = if (groupContext == null && assistant.memoryMode == MemoryMode.ENTRIES) {
                ensureFrozenAnchors(conversationId, conversation, loadedMemories)
            } else {
                null
            }
            val worldBookTimingOwner = session.backgroundTaskOwner
            val worldBookTimingSession = if (groupContext == null) {
                session.worldBookTimingForTurn {
                    val timingState = loadWorldBookTimingState(conversationId)
                    WorldBookTimingSession(
                        clock = if (resumeToolApproval) {
                            WorldBookTiming.clockForToolResume(promptMessages, timingState)
                        } else WorldBookTiming.clockFor(promptMessages),
                        initialState = timingState,
                        onStateChanged = { state ->
                            if (session.backgroundTaskOwner == worldBookTimingOwner) {
                                persistWorldBookTimingState(conversationId, state)
                            }
                        },
                    )
                }
            } else null
            val generationMessages = if (groupContext != null && initialRecoveryHint == null && !resumeGroupTools)
                promptMessages.withGroupReplyPlaceholder(groupContext, model, annotations = listOfNotNull(groupDecisionAnnotation))
            else promptMessages
            // Group members start a fresh reply even after an ASSISTANT tail. Track that new ID
            // before its first token, so stopping the next member cannot interrupt the previous one.
            session.replyMessageId.value = generationMessages.lastOrNull()
                ?.takeIf { it.role == MessageRole.ASSISTANT }?.id
            // 新一轮生成：清掉上一轮遗留的「未确认回填」快照（见 ConversationSession.lastCommittedMessages）。
            // 不清的话，本轮若在**任何工具回填之前**被取消，停止路径会把上一轮的旧快照并进内存态。
            session.lastCommittedMessages.value = null
            session.interruptedStreamMessages.value = null
            val generationOwner = session.backgroundTaskOwner
            val transformerChains = transformerRegistry.snapshot(pluginManager.plugins.value)

            // ---- 中途自动压缩（上游 bcc649abc；本仓落点）----
            // 状态放在**本轮**（本函数调用）的作用域里：一次 handleMessageComplete = 一轮。
            // 与 loopGuard 等「挂 session、跨审批续跑累积」的护栏口径不同——这里要表达的是
            // 「本轮内不再重复压缩」，审批续跑(=新一轮调用)重新给次数更简单也更安全。
            var midTurnCompressedReplyId: Uuid? = null // 已试过压缩的回复 id（成功/失败都记）
            var midTurnAwaitingFirstCheck = false // 压缩成功后还没做过占用检查（防抖判据）
            var midTurnCompressionUseless = false // 本轮不再压缩（摘要自身就超窗）
            // 判定/执行闭包：由 GenerationHandler 在一批工具全部回填后调用（见 generateText 的 midTurnCompress 参数）。
            // 这里只管取数、判定、写库；时机与「压完新开一条回复」由生成循环负责。
            val compressMidTurn: suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome =
                compress@{ request ->
                    if (!settings.autoCompressEnabled) return@compress MidTurnCompressionOutcome.NotNeeded
                    val decision = decideMidTurnCompression(
                        usedTokens = request.usedTokens,
                        windowTokens = request.windowTokens,
                        thresholdPercent = settings.autoCompressThresholdPercent,
                        replyAlreadyTried = request.replyMessageId == midTurnCompressedReplyId,
                        compressionUseless = midTurnCompressionUseless,
                        // 防抖判据用布尔「压缩后还没检查过」而不是 stepsExecuted 差值：
                        // 生成器压缩后会把步数归零（新回复重新计数），拿绝对值相减会得到负数、
                        // 在压缩点较深时把后续几次合法的检查也误判成「刚压完」。
                        stepsSinceCompression = if (midTurnAwaitingFirstCheck) 1 else null,
                    )
                    // 本次就是「压缩后的第一次检查」：判定完立刻销掉标记（无论结论是放弃还是继续）
                    midTurnAwaitingFirstCheck = false
                    if (decision == MidTurnCompressionDecision.GiveUp) {
                        // 防抖：压缩后的第一次占用检查仍超阈值 ⇒ 摘要 + 系统提示词自身就装不下窗口，
                        // 本轮不再压（再压只会把摘要越压越薄）。交给优雅停止/硬限去收尾。
                        midTurnCompressionUseless = true
                        Log.w(
                            TAG,
                            "mid-turn compression given up for this turn " +
                                "(${request.usedTokens}/${request.windowTokens} tokens, step=${request.stepsExecuted})",
                        )
                        return@compress MidTurnCompressionOutcome.NotNeeded
                    }
                    if (decision != MidTurnCompressionDecision.Compress) {
                        return@compress MidTurnCompressionOutcome.NotNeeded
                    }
                    // 先记「这条回复已试过」：压缩失败时本轮照常接着原回复写，同一回复不再重试
                    // （否则下一批工具执行完又会再发一次压缩请求，每批白烧一次摘要 token）。
                    midTurnCompressedReplyId = request.replyMessageId
                    Log.i(
                        TAG,
                        "mid-turn compress triggered: ${request.usedTokens}/${request.windowTokens} tokens, " +
                            "step=${request.stepsExecuted} (conv=$conversationId)",
                    )
                    // 状态栏文案（上游同款）：压缩可能跑几百毫秒到数秒，期间用户看不到流式输出，
                    // 不给提示会像卡死。**恢复原值**而不是直接置 null——上层可能正挂着别的状态
                    //（重试/OCR 等），清掉会把它们的提示一并抹了。
                    val previousStatus = session.processingStatus.value
                    session.processingStatus.value = context.getString(R.string.chat_page_compressing)
                    val result = try {
                        compressToCheckpoint(
                            conversationId = conversationId,
                            windowTokens = request.windowTokens,
                            targetTokens = settings.autoCompressTargetTokens,
                            retainRatio = settings.autoCompressRetainPercent / 100.0,
                            followModel = model,
                            midTurn = true,
                            midTurnMessages = request.messages,
                        )
                    } finally {
                        session.processingStatus.value = previousStatus
                    }
                    when {
                        result.isFailure -> {
                            val error = result.exceptionOrNull()
                            // 用户点停止：取消必须继续传播（runCatching 会吞掉 CancellationException），
                            // 否则会被当成「压缩失败」报一条假错误，还让已取消的循环多跑一步。
                            if (error is CancellationException) throw error
                            // 失败不崩回合：报一条可见错误，接着原回复继续（同一条回复不重试，见上）
                            Log.w(TAG, "mid-turn compress failed for $conversationId", error)
                            addError(
                                error ?: IllegalStateException("mid-turn compression failed"),
                                conversationId,
                                title = context.getString(R.string.error_title_compress_conversation),
                            )
                            MidTurnCompressionOutcome.Failed
                        }
                        result.getOrNull() == null -> {
                            // 窗口里没有可压缩内容：不是错误，按「不需要」处理
                            midTurnCompressionUseless = true
                            MidTurnCompressionOutcome.NotNeeded
                        }
                        else -> {
                            midTurnAwaitingFirstCheck = true
                            MidTurnCompressionOutcome.Compressed
                        }
                    }
                }
            // 重新生成走「候选分支」语义：基线不含目标节点，而中途压缩要改写压缩边界，
            // 与分支回退/候选替换互相干扰。本仓的重生成一律走 messageRange，故整体关掉
            // （轮前自动压缩同样已跳过，见上面的 maybeAutoCompress 调用处）。
            val midTurnCompress: (suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome)? =
                if (messageRange != null || groupContext != null) null else compressMidTurn
            // ---- 输入超窗反应式兜底（design-context-boundaries-and-overflow-recovery §3.1）----
            // 判定/执行闭包：由 GenerationHandler 在 provider 报「上下文超限」且零增量时调用。
            // 检查点**立即落盘**（2026-11-21 拍板）：复用 midTurn 提交机制（快照回写 + NonCancellable），
            // 重试再失败时历史已压缩是净收益，原错误照常透传——不做「请求期投影」。
            // 闸门沿用 autoCompressEnabled（预应式自动压缩是主路径，本兜底只是最后防线）；
            // 重新生成不启用（与 midTurnCompress 同款理由）。
            val recoverContextOverflow: suspend (ContextOverflowRecoveryRequest) -> Boolean = recover@{ request ->
                if (!settings.autoCompressEnabled) return@recover false
                // 保护区：最后一个真实 USER 轮起点起的全部消息（当前输入 + 已执行工具结果 +
                // 待审批批）留在原文侧，压的是较早历史。无 USER 轮 ⇒ 无从保护区，放弃恢复。
                val protectedStart = contextOverflowProtectedStart(request.messages) ?: return@recover false
                val protectedCount = request.messages.size - protectedStart
                Log.w(
                    TAG,
                    "context overflow recovery (${request.trigger}): compressing history, protecting last " +
                        "$protectedCount messages (conv=$conversationId, step=${request.stepsExecuted})"
                )
                // 状态栏文案：与中途压缩同款——恢复要发一次独立摘要请求，不给提示会像卡死
                val previousStatus = session.processingStatus.value
                session.processingStatus.value = context.getString(R.string.chat_page_compressing)
                val result = try {
                    compressToCheckpoint(
                        conversationId = conversationId,
                        windowTokens = request.windowTokens,
                        targetTokens = settings.autoCompressTargetTokens,
                        retainRatio = settings.autoCompressRetainPercent / 100.0,
                        keepRecentMessages = protectedCount,
                        followModel = settings.findModelById(request.modelId),
                        midTurn = true,
                        compressAll = false,
                        midTurnMessages = request.messages,
                    )
                } finally {
                    session.processingStatus.value = previousStatus
                }
                when {
                    result.isFailure -> {
                        val error = result.exceptionOrNull()
                        // 用户点停止：取消必须继续传播（吞掉会被当成「恢复失败」还多跑一步）
                        if (error is CancellationException) throw error
                        // 恢复失败不崩回合：原超窗错误由生成器透传，这里只记日志
                        Log.w(TAG, "context overflow recovery compress failed for $conversationId", error)
                        false
                    }
                    result.getOrNull() == null -> {
                        // 无可压缩（保护区自身占满窗口 / 进度闸拦下）⇒ 无收益，透传原错误
                        Log.w(TAG, "context overflow recovery: no beneficial compression (conv=$conversationId)")
                        false
                    }
                    else -> true
                }
            }
            val mayNeedScheduledMemorySync = generationOwner.startsWith("sched:") ||
                promptMessages.any {
                    it.semanticRole == MessageRole.USER &&
                        it.annotations.any { ann -> ann is UIMessageAnnotation.ScheduledTrigger }
                }
            val scheduledMemorySyncAvailable = assistant.enableMemory && !conversation.memoryDisabled && ModelAbility.TOOL in model.abilities

            // 会话状态与前台编辑共用 Main 串行执行；生成/转换仍由 generateText.flowOn(IO)
            // 承担，检查点另起 IO。不能在 Default 上读旧会话再整对象回写。
            withContext(Dispatchers.Main.immediate) {
                coroutineScope {
                    var checkpointJob: Job? = null
                    var lastCheckpointedMessage: UIMessage? = null
                    try {
                        generationHandler.generateText(
                            settings = settings,
                            model = model,
                            debugKey = conversationId.toString(),
                            // 提示缓存/账号类提供商的会话键（对齐上游 #2186 的 prompt_cache_key 语义）
                            sessionId = conversationId.toString(),
                            // Phone Use 回合授权：同一轮跨审批续跑时不再弹卡
                            phoneUseApprovedForTurn = session.phoneUseApprovedForTurn,
                            onPhoneUseApprovalPending = { toolCallId ->
                                schedulePhoneUseApprovalTimeout(conversationId, toolCallId)
                            },
                            processingStatus = session.processingStatus,
                            // 护栏取自 session（不是在此处新建）：一次「轮」会跨多次 generateText——
                            // 工具审批让循环 break 等用户，批准后是新的调用续跑同一轮。挂在 session 上才能
                            // 跨审批累积，并在新一轮用户消息/重新生成时由本类 reset（见 ToolCallLoopGuard）。
                            loopGuard = session.toolLoopGuard,
                            ruleEngine = session.ruleEngine,
                            workspaceBudget = session.workspaceTurnBudget,
                            // Phone Use 单轮步数：与 workspace 同款挂 session，跨审批续跑累积
                            phoneUseBudget = session.phoneUseTurnBudget,
                            // goal 连跑（批次 1）：与护栏家族同款挂 session，跨审批续跑累积；
                            // 轮末自唤醒与上限判定在 GenerationHandler 的唯一自然出口
                            goalRun = session.goalRun,
                            // 思考退化护栏（家族第四员）：同上取 session 上的实例，跨审批续跑累积
                            thinkingGuard = session.thinkingGuard,
                            // 上下文预算守卫（design-tool-context-gate §6）：无累积状态，调用点直接新建。
                            // 自动压缩/条数上限仍是第一道线；本守卫只管工具循环内部增长撞到
                            // 「剩余 <4K」的优雅停止（与 B 闸 90% 硬限互补：B 管请求前，C 管执行中）
                            contextGuard = ContextBudgetGuard(
                                windowTokens = model.effectiveContextLength(settings),
                                minReplyTokens = settings.toolContextBudget.effectiveReplyReserve,
                                warningRatio = settings.toolContextBudget.policy.highRatio,
                            ),
                            // 回写基线：**全量**消息（与 messageNodes 索引对齐，updateCurrentMessages 依赖此对齐）；
                            // 重生成历史时取指定范围。注意不要把「发送窗口」当基线——检查点合成消息会被误持久化，
                            // 且窗口与 messageNodes 索引错位会覆盖边界内的历史节点。
                            messages = generationMessages,
                            worldBookTimingSession = worldBookTimingSession,
                            // 发送窗口：压缩时 = 检查点合成消息 + 边界后原文（design §4.1 三边界对齐）；
                            // 重生成历史时传 null（= 与 messages 相同）——保持原始轨迹，压缩不改变重生成语义。
                            // 传「可重算的窗口描述」而非冻结列表：生成循环内每步对 live messages 重算，
                            // 本回合工具调用的结果才能进入上下文（否则模型重复调用同一工具）。
                            // 重生成历史时传 null（走完整轨迹，压缩不改变重生成语义）。
                            compressionWindow = if (messageRange != null) {
                                null
                            } else {
                                conversation.compressionWindow()
                            },
                            // 中途自动压缩（上游 bcc649abc）：普通发送路径才启用，重生成一律 null（见闭包定义）。
                            midTurnCompress = midTurnCompress,
                            // 输入超窗反应式兜底（§3.1）：普通发送路径才启用，重生成一律 null（同款理由）
                            contextOverflowRecover = if (messageRange != null || groupContext != null) null else recoverContextOverflow,
                            // 压缩成功后检查点边界变了：窗口按会话内存态重算（压缩的提交段是同步写：
                            // updateConversationState 已生效，故这里一定拿得到新检查点）。null 时框架保留旧窗口。
                            refreshCompressionWindow = if (messageRange != null) {
                                null
                            } else {
                                { getConversationFlow(conversationId).value.compressionWindow() }
                            },
                            assistant = assistant,
                            conversationSystemPrompt = conversation.customSystemPrompt,
                            conversationModeInjectionIds = conversation.modeInjectionIds,
                            conversationLorebookIds = conversation.lorebookIds,
                            workspaceCwd = conversation.workspaceCwd,
                            // 收尾闸门：随本轮队列项带入（sendQueuedMessage），用户发起的轮次恒为 null
                            loopGate = session.turnLoopGate,
                            memoryDisabled = conversation.memoryDisabled,
                            frozenAnchorIds = frozenAnchorIds,
                            frozenFileAnchorIds = if (assistant.memoryMode == MemoryMode.FILES &&
                                assistant.enableMemory && !conversation.memoryDisabled
                            ) ensureFrozenFileAnchors(conversation, assistant.memoryId()) else null,
                            // GenerationHandler logs the actual shared plan; no second selection/tokenization for logs.
                            memories = loadedMemories + sharedMemory?.entries.orEmpty(),
                            sharedMemory = sharedMemory,
                            inputTransformers = transformerChains.inputTransformers,
                            outputTransformers = transformerChains.outputTransformers,
                            // 工具装配集中到 ChatToolFactory（记忆 + 搜索 + 本地 + 对话 + 工作区 + 技能 + MCP）；
                            // 已在上面取好并计时（assembledTools）
                            tools = assembledTools,
                            maxSteps = if (groupContext != null) {
                                val baseSteps = if (assembledTools.isEmpty()) 1 else 8 + if (resumeGroupTools) 1 else 0
                                minOf(baseSteps, groupMaxStepsOverride ?: baseSteps).coerceAtLeast(1)
                            } else 256,
                            initialRecoveryHint = initialRecoveryHint,
                            // 已完成工具结果的**取消安全落点**（见 GenerationHandler 的 `onMessagesCommitted`）：
                            // emit 走 flow/flowOn，生成协程一被取消就送不到本方法的 collect 端
                            // ⇒ 把「已回填」的快照先记在 session 上，停止路径能补进内存态。
                            consumeStepNotices = if (messageRange == null && groupContext == null) ({ live -> if (session.backgroundTaskOwner == generationOwner) workspaceNoticeInbox.atStep(session, live) else live }) else null,
                            consumeMidTurnSteering = if (messageRange == null && groupContext == null) ({ live -> consumeMidTurnSteeringAtStep(session, generationOwner, live) }) else null,
                            onMessagesCommitted = { committed ->
                                session.lastCommittedMessages.value = committed
                            },
                            onStreamInterrupted = { interrupted ->
                                session.interruptedStreamMessages.value = interrupted
                            },
                            // 用量流水的归属：聊天主流程（含工具调用的每一步、每次重试）
                            usageTag = UsageTag(
                                UsageSource.CHAT,
                                assistantId = assistant.id,
                                conversationId = conversationId,
                            ),
                            emitIncrementalUpdates = true,
                            requestObserver = groupRequestObserver,
                        ).coalesceMessageUpdates(onUndelivered = { pending ->
                            // Cancellation can interrupt a 50ms display window. Preserve its complete
                            // tail synchronously before completion/stop cleanup persists the conversation.
                            val current = getConversationFlow(conversationId).value
                            updateConversationStreaming(conversationId, current.applyGenerationChunk(pending))
                        }).onCompletion { completionCause ->
                            // 上游取消安全回调已经在 Flow 子协程退出前提交；先合入再清理空候选。
                            restoreInterruptedStream(session)
                            // 可能被取消了，或者意外结束，兜底更新
                            val flowValue = getConversationFlow(conversationId).value
                            val updatedConversation = flowValue.copy(
                                messageNodes = flowValue.messageNodes.map { node ->
                                    node.copy(messages = node.messages.map { it.finishReasoning() })
                                },
                                updateAt = Instant.now()
                            )
                            // #2317 治本（B）：模型整轮零输出时空候选不落库——留着会被后续轮次当作上下文
                            // 原样发出（messagesForRequest 不过滤空消息），UI 上也是一条「隐形回复」。
                            // 摘除目标按 id 寻址（replyMessageId），守卫见 withoutEmptyGenerationCandidate；
                            // 摘除后补一条可见提示（空回复也是一次失败，不能静默）。
                            val trimmed = session.replyMessageId.value
                                ?.let { updatedConversation.withoutEmptyGenerationCandidate(it) }
                            updateConversation(conversationId, trimmed ?: updatedConversation)
                            if (trimmed != null && (groupContext == null || completionCause !is CancellationException)) {
                                addError(
                                    IllegalStateException(context.getString(R.string.chat_generation_empty_reply)),
                                    conversationId,
                                    title = context.getString(R.string.error_title_operation),
                                )
                            }

                            // 生成结束：取消 Live Update 通知，后台时发送完成通知
                            appEventBus.emit(
                                AppEvent.ChatGenerationEnded(
                                    conversationId = conversationId,
                                    senderName = senderName,
                                    contentPreview = updatedConversation.currentMessages.lastOrNull()
                                        ?.toText()?.take(50)?.trim() ?: "",
                                )
                            )
                        }.collect { chunk ->
                            val chunkStartedAt = SystemClock.elapsedRealtime()
                            try {
                            when (chunk) {
                                is GenerationChunk.Messages -> {
                                    val updatedConversation = getConversationFlow(conversationId).value
                                        .applyGenerationChunk(chunk)
                                    updateConversationStreaming(conversationId, updatedConversation)
                                    if (mayNeedScheduledMemorySync) {
                                        val syncMessages = if (chunk.isDelta) {
                                            updatedConversation.currentMessages
                                        } else {
                                            chunk.messages
                                        }
                                        recordScheduledMemorySync(session, syncMessages, scheduledMemorySyncAvailable, generationOwner)
                                    }
                                    val latestMessage = chunk.messages.lastOrNull()
                                    session.replyMessageId.value = latestMessage
                                        ?.takeIf { it.role == MessageRole.ASSISTANT }?.id

                                    // 流式检查点：单飞异步 IO + 按消息体量自适应节流，不阻塞收集协程与主线程。
                                    val now = System.currentTimeMillis()
                                    if (latestMessage != null &&
                                        latestMessage != lastCheckpointedMessage &&
                                        checkpointJob?.isActive != true &&
                                        now - lastCheckpointAt >= streamCheckpointIntervalMs(latestMessage)
                                    ) {
                                        lastCheckpointAt = now
                                        lastCheckpointedMessage = latestMessage
                                        val generatingNodeId = updatedConversation.getMessageNodeByMessageId(latestMessage.id)?.id
                                        if (generatingNodeId != null) {
                                            checkpointJob = launch(Dispatchers.IO) {
                                                runCatching {
                                                    conversationRepo.checkpointGeneratingNode(
                                                        conversation = updatedConversation.markGeneratingNodeIncompleteById(generatingNodeId),
                                                        nodeId = generatingNodeId,
                                                    )
                                                }.onFailure { Log.w(TAG, "stream checkpoint failed", it) }
                                            }
                                        }
                                    }

                                    // 通知等边缘副作用由 ChatNotificationManager 消费；
                                    // tryEmit 不挂起，事件丢失只影响单次通知更新，不能反压生成链
                                    latestMessage?.let { lastMessage ->
                                        appEventBus.tryEmit(
                                            AppEvent.ChatGenerationUpdate(conversationId, lastMessage, senderName)
                                        )
                                    }
                                }

                                is GenerationChunk.Notice -> {
                                    if (chunk.notice.isTerminalStop) {
                                        workspaceNoticeInbox.suppress(session.externalNoticeRootScope ?: session.backgroundTaskOwner)
                                    }
                                    when (val notice = chunk.notice) {
                                    // 工具调用失控：本轮已**正常结束**（内容会照常落库），这里只补一条用户可见提示，
                                    // 让「为什么突然停了」有解释。用 addError 而非写进对话：后者会被持久化并在
                                    // 下一轮当上下文发给模型，变成自己教自己的噪音。
                                    is GenerationNotice.ToolLoopStopped -> {
                                        Log.w(
                                            TAG,
                                            "tool loop stopped: ${notice.toolName} ×${notice.repeats} (conv=$conversationId)",
                                        )
                                        addError(
                                            ToolCallLoopStoppedException(notice.toolName, notice.repeats),
                                            conversationId,
                                            title = context.getString(R.string.chat_tool_loop_title),
                                        )
                                    }
                                    is GenerationNotice.TooManyDenials -> {
                                        // 聊天路径不会产生（denialGuard 只由无头 run 传入）；
                                        // 分支仅为 when 穷尽，防御性记录。
                                        Log.w(TAG, "too many denials: ${notice.denials} (conv=$conversationId)")
                                        addError(
                                            IllegalStateException("Too many tool denials (${notice.denials})"),
                                            conversationId,
                                            title = context.getString(R.string.chat_tool_loop_title),
                                        )
                                    }
                                    is GenerationNotice.WorkspaceBudgetExhausted -> {
                                        Log.w(
                                            TAG,
                                            "workspace budget exhausted: ${notice.usedChars}/${notice.budgetChars} chars, " +
                                                "${notice.steps} steps (conv=$conversationId)",
                                        )
                                        addError(
                                            WorkspaceBudgetExhaustedException(
                                                usedChars = notice.usedChars,
                                                budgetChars = notice.budgetChars,
                                                steps = notice.steps,
                                                by = notice.by,
                                            ),
                                            conversationId,
                                            title = context.getString(R.string.chat_workspace_budget_title),
                                        )
                                    }
                                    is GenerationNotice.PhoneUseBudgetExhausted -> {
                                        Log.w(
                                            TAG,
                                            "phone use steps exhausted: ${notice.steps}/${notice.limit} (conv=$conversationId)",
                                        )
                                        addError(
                                            PhoneUseBudgetExhaustedException(notice.steps, notice.limit),
                                            conversationId,
                                            title = context.getString(R.string.chat_phone_use_budget_title),
                                        )
                                    }
                                    is GenerationNotice.ThinkingDegenerationStopped -> {
                                        Log.w(
                                            TAG,
                                            "thinking degeneration stopped: stalled=${notice.stalledCalls} " +
                                                "restated=${notice.restated} cut=${notice.cutRule}/${notice.repeated} " +
                                                "(conv=$conversationId)",
                                        )
                                        addError(
                                            ThinkingDegenerationStoppedException(
                                                stalledCalls = notice.stalledCalls,
                                                restated = notice.restated,
                                                cutRule = notice.cutRule,
                                                repeated = notice.repeated,
                                            ),
                                            conversationId,
                                            title = context.getString(R.string.chat_thinking_loop_title),
                                        )
                                    }
                                    is GenerationNotice.ContextBudgetExhausted -> {
                                        // 上下文预算守卫（design-tool-context-gate §6）：聊天路径也传入，
                                        // 工具循环内部增长撞到「剩余 <4K」时优雅停止并在此浮出错误条目
                                        Log.w(
                                            TAG,
                                            "context budget exhausted: ${notice.usedTokens}/${notice.windowTokens} tokens " +
                                                "(conv=$conversationId)",
                                        )
                                        addError(
                                            IllegalStateException(
                                                "Context budget exhausted (${notice.usedTokens}/${notice.windowTokens})"
                                            ),
                                            conversationId,
                                            title = context.getString(R.string.agent_run_error_context_budget),
                                        )
                                    }
                                    is GenerationNotice.GoalRoundLimitReached -> {
                                        // goal 连跑轮次上限（批次 1）：不是失败——目标挂起留用户接管
                                        // （goal 文本保留在会话上），走与护栏停止同款的错误条目通道
                                        // 让用户看到「为什么停了」。
                                        Log.w(
                                            TAG,
                                            "goal round limit reached: ${notice.rounds}/${notice.maxRounds} (conv=$conversationId)",
                                        )
                                        addError(
                                            IllegalStateException(
                                                "Goal round limit reached (${notice.rounds}/${notice.maxRounds})"
                                            ),
                                            conversationId,
                                            title = context.getString(R.string.chat_goal_round_limit_title),
                                        )
                                    }
                                    is GenerationNotice.GroupToolUnauthorized -> {
                                        Log.w(
                                            TAG,
                                            "group tool unavailable/unauthorized: tools=${notice.toolNames} (conv=$conversationId)",
                                        )
                                        addError(
                                            IllegalStateException(notice.reason),
                                            conversationId,
                                            title = context.getString(R.string.error_title_operation),
                                        )
                                    }
                                    is GenerationNotice.ToolOutputEvictedOnOverflow -> {
                                        // 非终止提示（NMoi 11-17 轮）：超窗撤回最大工具结果并同轮重发，
                                        // 状态栏给出可读提示（不记错误、不压制外部通知）。
                                        Log.w(
                                            TAG,
                                            "overflow tool eviction: tool=${notice.toolName} " +
                                                "(${notice.originalChars} -> ${notice.shrunkChars} chars, " +
                                                "attempt=${notice.attempt}, conv=$conversationId)",
                                        )
                                        session.processingStatus.value = context.getString(
                                            R.string.chat_overflow_tool_evicted,
                                            notice.toolName,
                                        )
                                    }
                                    }
                                }
                            }
                            } finally {
                                val took = SystemClock.elapsedRealtime() - chunkStartedAt
                                if (took > 200) {
                                    Log.w(
                                        TAG,
                                        "slow chunk ${chunk::class.simpleName} took ${took}ms on " +
                                            "${Thread.currentThread().name} (conv=$conversationId)",
                                    )
                                }
                            }
                        }
                        checkpointJob?.join()
                    } catch (t: Throwable) {
                        withContext(NonCancellable) {
                            checkpointJob?.cancelAndJoin()
                        }
                        throw t
                    }
                }
            }
        }.onFailure {
            sessions[conversationId]?.let { session ->
                workspaceNoticeInbox.suppress(session.externalNoticeRootScope ?: session.backgroundTaskOwner)
            }
            // 兜底取消 Live Update 通知（生成开始前失败时 onCompletion 不会执行）
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))

            // Budget cancellation must reach the discussion driver even though the parent Job is still active.
            if (groupRequestObserver != null && it is CancellationException) throw it

            if (it is GenerationPartialFailureException) {
                // #1812：半截输出失败 → 保留为草稿候选并立即落库。
                // 这是失败路径的第一个写库点（正常流程只在 onSuccess 落库），
                // 同时缓解 #1820（切对话后内存态丢失）。
                // Failure skips onGenerationFinish: convert inline images before saving the draft,
                // so an oversized/invalid image cannot prevent the already generated text from persisting.
                val partialMessages = it.partialMessages.map { message ->
                    filesManager.convertBase64ImagePartToLocalFile(message.finishReasoning())
                }
                val annotated = partialMessages.mapIndexed { index, message ->
                    if (index == partialMessages.lastIndex && message.role == MessageRole.ASSISTANT) {
                        message.copy(
                            annotations = message.annotations + UIMessageAnnotation.PartialFailure
                        )
                    } else {
                        message
                    }
                }
                val updatedConversation = getConversationFlow(conversationId).value
                    .mergeGenerationMessages(annotated)
                updateConversation(conversationId, updatedConversation)
                // D1：落库防护——超大内容(>2MB blob)等写入失败时降级为可见错误，
                // 不能让草稿保存异常在 onFailure 内静默上抛
                runCatching { saveConversation(conversationId, updatedConversation) }
                    .onFailure { saveError ->
                        addError(
                            saveError,
                            conversationId,
                            title = context.getString(R.string.error_title_generation),
                        )
                        Logging.log(TAG, "handleMessageComplete: partial draft save failed: $saveError")
                    }
                Logging.log(TAG, "handleMessageComplete: partial generation kept as draft")
                return@onFailure
            }

            if (it is OutOfMemoryError) {
                // 上游 #2365（f37f66b31）：组装请求体时一次性分配上百 MB（多张大图的 base64）
                // 会 OOM。裸 OOM 栈对用户无意义；且本方法正常返回后 invokeOnCompletion 会继续
                // 派发队列里的下一条消息，下一轮再 OOM——先暂停队列止损。抛出后那块大分配
                // 已随栈展开释放，进程可以继续运行。
                sessions[conversationId]?.messageQueue?.pause()
                addError(
                    IllegalStateException(context.getString(R.string.error_generation_oom), it),
                    conversationId,
                    title = context.getString(R.string.error_title_generation),
                )
                Logging.log(TAG, "handleMessageComplete: out of memory")
                Logging.log(TAG, it.stackTraceToString())
                return@onFailure
            }

            it.printStackTrace()
            val title = if (it is SharedMemoryChanged) R.string.shared_memory_changed_retry else R.string.error_title_generation
            addError(it, conversationId, title = context.getString(title))
            Logging.log(TAG, "handleMessageComplete: $it")
            Logging.log(TAG, it.stackTraceToString())
        }.onSuccess {
            val finalConversation = getConversationFlow(conversationId).value
            // D1：落库防护——与 onFailure 半截落库同款降级，防止成功路径写入静默失败
            runCatching { saveConversation(conversationId, finalConversation) }
                .onFailure { saveError ->
                    addError(
                        saveError,
                        conversationId,
                        title = context.getString(R.string.error_title_generation),
                    )
                    Logging.log(TAG, "handleMessageComplete: save failed: $saveError")
                }

            if (groupContext == null) launchAuxJob(conversationId, AuxJobRegistry.Kind.TITLE) {
                generateTitle(conversationId, finalConversation)
            }
            if (groupContext == null) launchAuxJob(conversationId, AuxJobRegistry.Kind.SUGGESTION) {
                generateSuggestion(conversationId, finalConversation)
            }
        }
    }

    // ---- 检查无效消息 ----

    private fun checkInvalidMessages(conversationId: Uuid) {
        val conversation = getConversationFlow(conversationId).value
        var messagesNodes = conversation.messageNodes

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
        messagesNodes = messagesNodes.filter { it.messages.isNotEmpty() }

        updateConversation(conversationId, conversation.copy(messageNodes = messagesNodes))
    }

    /**
     * 把一个**尚未执行**的工具收尾成「被用户打断」。
     *
     * ## 为什么同时写 `output` 与 `approvalState = Denied`
     *
     * 两者各管一件事，缺一不可：
     * - `output` 非空 ⇒ `isExecuted = true`、`isPending = false` ⇒ **审批闸门放开**
     *   （`canResumeToolExecution()` 对 `Pending` 为假），后续消息才发得出去；
     * - `approvalState = Denied(reason)` ⇒ 审批卡片显示成「已拒绝 + 理由」。
     *
     * **与历史行为的差异（2026-10-13 用户拍板）**：原先这里不写 `Denied`，注释理由是
     * 「cancel 后 output 非空 ⇒ 不会误标成拒绝待处理」——那确实避免了误标，代价是**卡片静默消失**、
     * 用户看不出这个工具是被拒绝还是从未被请求。现在明确写 `Denied` 并带上**区分来源**的理由
     * （用户取消 / 插队发送），因为在「插队」这个新路径上，「我这个工具到底怎么了」是需要回答的问题。
     */
    private fun cancelToolByUser(
        tool: UIMessagePart.Tool,
        reason: InterruptReason,
    ): UIMessagePart.Tool {
        return tool.copy(
            output = listOf(
                UIMessagePart.Text(
                    """{"status":"${reason.toolStatus}","error":"${reason.toolOutputError}"}"""
                )
            ),
            approvalState = ToolApprovalState.Denied(reason = reason.approvalReason),
        )
    }

    private suspend fun finishInterruptedPendingTools(
        conversationId: Uuid,
        reason: InterruptReason,
        retainedRuns: List<String> = emptyList(),
        retainedShellTasks: List<app.androidrik.workspace.WorkspaceTaskSnapshot> = emptyList(),
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val lastNode = currentConversation.messageNodes.lastOrNull() ?: return
        val lastMessage = lastNode.currentMessage
        val updatedMessage = lastMessage.finishPendingTools { tool ->
            retainedSubagentToolResult(tool, retainedRuns) ?: retainedWorkspaceToolResult(tool, retainedShellTasks)
                ?: currentConversation.groupChat?.let { interruptedGroupMcpTool(tool, reason) }
                ?: currentConversation.groupChat?.let { interruptedGroupFileTool(tool, reason) }
                ?: cancelToolByUser(tool, reason)
        }
        if (updatedMessage == lastMessage) {
            return
        }

        val updatedConversation = currentConversation.copy(
            messageNodes = currentConversation.messageNodes.dropLast(1) + lastNode.copy(
                messages = lastNode.messages.map { message ->
                    if (message.id == lastMessage.id) updatedMessage else message
                }
            )
        )
        saveConversation(conversationId, updatedConversation)
    }

    // ---- 生成标题 ----

    suspend fun generateTitle(
        conversationId: Uuid,
        conversation: Conversation,
        force: Boolean = false
    ): Boolean {
        // 开关关着时不生成自动标题（判定是纯函数，见 TitleGenerationPolicy）。
        // runCatching + 默认 true：读设置失败时保持"照旧尝试"的老行为，不让读盘抖动改变语义。
        val autoTitleEnabled = runCatching { settingsStore.settingsFlow.first().enableAutoTitle }
            .getOrDefault(true)
        val shouldGenerate = shouldGenerateTitle(
            force = force,
            autoEnabled = autoTitleEnabled,
            currentTitle = conversation.title,
        )
        if (!shouldGenerate) return true

        // 「模型没配好」必须**给出反馈**（#1975）：此前这两处是静默 `return`，用户点
        // 「重新生成标题」后「app 没有任何动静」。返回 false 让调用方能再补一条即时 toast
        // （抽屉路径下错误卡被抽屉挡住，见 ChatDrawer 的 onRegenerateTitle）。
        var started = false
        runCatching {
            val settings = settingsStore.settingsFlow.first()
            val model = settings.findModelById(settings.titleModelId, fallback = settings.fastModelId)
            if (model == null) {
                Log.w(
                    TAG,
                    "generateTitle: no title model (titleModelId=${settings.titleModelId}, " +
                        "fastModelId=${settings.fastModelId}); 提示用户去配置",
                )
                addConfigErrorOnce(
                    conversationId = conversationId,
                    // 消息用**本地化**的可操作说明；技术细节（哪个 id 缺失）已在上面 Log.w
                    error = IllegalStateException(
                        context.getString(R.string.error_title_model_unconfigured_desc),
                    ),
                    title = context.getString(R.string.error_title_model_unconfigured),
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }
            val provider = model.findProvider(settings.providers)
            if (provider == null) {
                Log.w(TAG, "generateTitle: model ${model.id} has no provider; 提示用户去配置")
                addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(
                        context.getString(R.string.error_title_model_unconfigured_desc),
                    ),
                    title = context.getString(R.string.error_title_model_unconfigured),
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }

            started = true
            // 标题生成同样计费：包一层流水，source=TITLE（统计页来源拆分里单独一项）
            val providerHandler = usageRecorder.wrap(
                providerManager.getProviderByType(provider),
                UsageTag(UsageSource.TITLE, assistantId = conversation.assistantId, conversationId = conversationId),
            )
            val result = providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(
                    UIMessage.user(
                        prompt = settings.titlePrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages.messagesForAuxGeneration()
                                .takeLast(4).joinToString("\n\n") { it.summaryAsText(maxLength = 500) })
                    ),
                ),
                params = backgroundTextGenerationParams(model),
            )

            // 生成完，回写**只写 title 一列**、且基线是**当前内存值**：
            // 起名是数秒的网络请求，期间可能还在流式接收；旧写法「重新读 DB 整对象 → 改标题 →
            // saveConversation」会把请求发出那一刻的 messageNodes 盖回内存态（在途正文消失），
            // 而本入口每轮自动触发 ⇒ 是默认路径上的数据丢失。
            updateConversationMetadata(
                conversationId = conversationId,
                update = { it.copy(title = result.message.toText()?.trim().orEmpty()) },
                persist = { conversationRepo.updateTitle(conversationId, it.title) },
            )
        }.onFailure {
            it.printStackTrace()
            addError(
                error = it,
                conversationId = conversationId,
                title = context.getString(R.string.error_title_generate_title),
                solution = ChatErrorSolution.CheckTitleModelSettings,
            )
        }
        return started
    }

    // ---- 生成建议 ----

    suspend fun generateSuggestion(conversationId: Uuid, conversation: Conversation) {
        runCatching {
            val settings = settingsStore.settingsFlow.first()
            if (!settings.enableSuggestion) return
            val model = settings.findModelById(settings.suggestionModelId, fallback = settings.fastModelId)
            if (model == null) {
                // 与标题共用同一个 ChatErrorSolution ⇒ addConfigErrorOnce 会把两者的提示
                // 合成一张卡（同一轮里标题先报，这里就被去重掉），不会因为「建议每轮都试」
                // 而把用户刷屏（#1975）。
                Log.w(TAG, "generateSuggestion: no suggestion model; 已按去重规则提示用户")
                addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(
                        context.getString(R.string.error_title_model_unconfigured_desc),
                    ),
                    title = context.getString(R.string.error_title_model_unconfigured),
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }
            val provider = model.findProvider(settings.providers)
            if (provider == null) {
                Log.w(TAG, "generateSuggestion: model ${model.id} has no provider; 已按去重规则提示用户")
                addConfigErrorOnce(
                    conversationId = conversationId,
                    error = IllegalStateException(
                        context.getString(R.string.error_title_model_unconfigured_desc),
                    ),
                    title = context.getString(R.string.error_title_model_unconfigured),
                    solution = ChatErrorSolution.CheckTitleModelSettings,
                )
                return@runCatching
            }

            // 清掉旧建议：这是内存态的**字段变换**（不是整对象替换），生成中的正文不受影响；
            // 落库留到拿到新建议时一起写（旧建议在生成期间短暂留在库里的行为保持不变）。
            sessions[conversationId]?.let { session ->
                session.updateMetadata(
                    update = { it.copy(chatSuggestions = emptyList()) },
                    persist = { },
                )
            }

            // 建议生成是每轮都可能发生的后台请求，同样计入用量（source=SUGGESTION）
            val providerHandler = usageRecorder.wrap(
                providerManager.getProviderByType(provider),
                UsageTag(
                    UsageSource.SUGGESTION,
                    assistantId = conversation.assistantId,
                    conversationId = conversationId,
                ),
            )
            val result = providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(
                    UIMessage.user(
                        settings.suggestionPrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages.messagesForAuxGeneration()
                                .takeLast(8).joinToString("\n\n") { it.summaryAsText(maxLength = 500) }),
                    )
                ),
                params = backgroundTextGenerationParams(model),
            )
            val suggestions =
                result.message.toText()?.split("\n")?.map { it.trim() }
                    ?.filter { it.isNotBlank() } ?: emptyList()

            // 回写**只写 suggestions 一列**、基线是当前内存值：与 generateTitle 同款理由
            // （数秒网络请求 + 每轮自动触发 ⇒ 整对象写回会盖掉在途的流式正文）。
            val finalized = suggestions.take(10)
            updateConversationMetadata(
                conversationId = conversationId,
                update = { it.copy(chatSuggestions = finalized) },
                persist = { conversationRepo.updateChatSuggestions(conversationId, finalized) },
            )
        }.onFailure {
            it.printStackTrace()
        }
    }

    /**
     * 压缩切分公共段（#2294）：[previewCompressionPlan]（预览）与 [compressToCheckpoint]（执行）
     * 共用同一段代码——预览与执行的切分一致性由「同一确定性函数」保证（estimateCompressionPlan
     * 纯函数：相同路径/内容/预算得到相同切点），抽出来防复制漂移。
     *
     * 稀疏窗口先全量补齐：压缩要算完整区域的边界与指纹，预览同样需要完整窗口（尾巴加载
     * 会让预览条数偏少、与执行不一致）。
     *
     * 窗口切分与计划估算是纯 CPU 段，大对话（数千节点）在主线程逐节点扫会卡帧
     * （AppScope 是 Main）→ 搬 IO（上游 0cd90ef12 残件）。
     */
    private suspend fun planCompressionWindow(
        conversationId: Uuid,
        windowTokens: Int,
        retainRatio: Double,
        keepRecentMessages: Int,
        /** 执行路径透传（中途压缩/恢复压缩走不同计划）；预览路径恒 false */
        midTurn: Boolean = false,
        compressAll: Boolean = true,
    ): Pair<Conversation, CompressionPlan> {
        if (sessions[conversationId]?.state?.value?.isSparse == true) hydrateAll(conversationId)
        return withContext(Dispatchers.IO) {
            val conversation = getConversationFlow(conversationId).value
            // 只看发送窗口内的历史：边界前的旧内容已由 prior 检查点覆盖
            val effectiveWindow = conversation.compressionWindow()
            val rawWindow = effectiveWindow?.let { conversation.pathNodes().drop(it.boundaryIndex + 1) }
                ?: conversation.pathNodes()
            val window = if (conversation.groupChat == null) rawWindow else rawWindow.map { node ->
                node.copy(messages = publicGroupMessages(listOf(node.currentMessage)).ifEmpty {
                    listOf(UIMessage.user(""))
                }, selectIndex = 0)
            }
            val budget = (windowTokens * retainRatio.coerceIn(0.05, 0.9)).toInt()
            val plan = if (midTurn && compressAll) {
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
            conversation to plan
        }
    }

    /**
     * 手动压缩的范围预览（#2294 主需求）：执行前给用户确认「这次会压掉什么」——
     * 条数 / token 估算 / 起止边界消息片段。
     *
     * 与 [compressToCheckpoint] 共用 [planCompressionWindow] 同一段切分代码；只读
     * （不写库、不调模型）。片段用 [UIMessage.summaryAsText]（与真实摘要输入同源，
     * 含 role 前缀）截断到 120 字。**预览是快照**：确认后执行仍按最新会话态重切；
     * 预览与执行输入相同 ⇒ 切分一致，仅预览后消息变动才可能偏差（UI 注明「以执行时为准」）。
     *
     * @return null = 无可压缩内容（非错误，进度闸/全保留/空窗口）
     */
    suspend fun previewCompressionPlan(
        conversationId: Uuid,
        windowTokens: Int,
        retainRatio: Double = COMPRESS_RETAIN_RATIO,
        keepRecentMessages: Int = 0,
    ): CompressionPreview? = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            val (_, plan) = planCompressionWindow(
                conversationId = conversationId,
                windowTokens = windowTokens,
                retainRatio = retainRatio,
                keepRecentMessages = keepRecentMessages,
            )
            if (!plan.shouldCompress) return@withLock null
            val messages = plan.toCompress.map { it.currentMessage }
            CompressionPreview(
                toCompressCount = messages.size,
                keptCount = plan.toKeep.size,
                estimatedTokens = estimateTokenCount(messages),
                firstSnippet = messages.first().summaryAsText(maxLength = 120),
                lastSnippet = messages.last().summaryAsText(maxLength = 120),
            )
        }

    /**
     * 检查点式压缩（design-auto-compaction §4.1 三边界对齐 + §4.4 独立表）：
     *
     * 1. 保留策略 token 驱动：从尾部往前累计，预算 = 模型窗口 × [COMPRESS_RETAIN_RATIO]（至少 2 条）；
     *    用户可再指定「保留最近 N 条」作为**下限**（[keepRecentMessages]），token 预算不足时也不会少留；
     * 2. 其余发送窗口历史分块并行摘要，与旧检查点（prior）合并为单一新摘要（避免层层累积）；
     * 3. **轨迹只追加**：不改动 message_node，只往 compression_checkpoint 表追加一行
     *    （content + boundaryNodeId），并 trimToLatest 清理旧行；
     * 4. 更新内存态 conversation.compressionSummaries（发送窗口与 UI 据此生效）。
     *
     * @param windowTokens 模型上下文窗口 token 数（调用方用 effectiveContextLength 算好）
     * @param additionalPrompt 用户附加指令（与 prior 检查点拼接后注入 {additional_context}）
     * @param targetTokens 摘要目标 token（注入 {target_tokens}）
     * @param retainRatio 保留窗口占比（0.05~0.9 钳制；默认 COMPRESS_RETAIN_RATIO = 0.4）
     * @param keepRecentMessages 「保留最近 N 条」下限：这些最近节点不参与压缩、原样留在摘要之后；
     *   0 = 不额外指定（只按 [retainRatio] token 预算切分，默认下限 [COMPRESS_MIN_KEEP_MESSAGES] 条）
     * @return 成功时 Success(新检查点)，无可压缩内容时 Success(null)，失败时 Failure
     */
    suspend fun compressToCheckpoint(
        conversationId: Uuid,
        windowTokens: Int,
        additionalPrompt: String = "",
        targetTokens: Int = COMPRESS_TARGET_TOKENS,
        retainRatio: Double = COMPRESS_RETAIN_RATIO,
        keepRecentMessages: Int = 0,
        /**
         * 「跟随对话模型」时使用的模型（由调用方传入**该会话**实际的生成模型）。
         * 传 null 时回退全局当前对话模型。
         */
        followModel: Model? = null,
        /**
         * 中途压缩（一轮回复内部，上游 `bcc649abc`）：**压到当前窗口末尾为止**（含还在写的回复），
         * 且提示词追加 mid-turn 指令。
         *
         * 判据：
         * - 触发原因就是「这一批工具输出把窗口撑爆」，而输出就在当前回复里 ⇒ 必须连它一起压，
         *   否则刚撑爆的那段原样留着，压了也白压（普通 token 驱动保留策略至少留 2 条尾部节点，
         *   见 [midTurnCompressionPlan]）；
         * - 读这份摘要的是**同一条任务的下一步**（不是下一轮对话），故摘要指令要求写清
         *   「已做到哪 / 下一步做什么」。
         */
        midTurn: Boolean = false,
        /**
         * 中途压缩的数据源（生成器手里的 live 消息快照）。仅 [midTurn] 时使用。
         *
         * 判据：内存态经 `coalesceMessageUpdates` 节流，暂停点读到的最新内容可能落后于刚回填的
         * 工具结果 ⇒ 直接读会话会把上一批的旧内容压进摘要（摘要丢掉刚执行的工具结果，下一步
         * 模型重复调用同一工具）。本方法在**同一段无挂起点**里先写回快照再读回，使数据源确定；
         * 调用方不必自己同步（也不会出现「同步后又被迟到旧快照覆盖」的窗口）。
         */
        midTurnMessages: List<UIMessage>? = null,
        /**
         * 中途/恢复压缩的切分计划（仅 [midTurn] 时有意义）：
         * - `true`（默认）= [midTurnCompressionPlan]：压到窗口末尾为止（含当前回复）——
         *   中途压缩的触发原因就是这批输出撑爆了窗口，必须连它一起压；
         * - `false` = [estimateCompressionPlan]：token 驱动保留计划（[keepRecentMessages] 是
         *   保留尾部**下限**）——输入超窗恢复用：保护区尾（当前用户轮起的消息）留在原文侧，
         *   压的是较早历史（design-context-boundaries-and-overflow-recovery §3.1）。
         *   保护区自身占满窗口时进度闸判「无可压缩」⇒ 返回 null。
         */
        compressAll: Boolean = true,
        /** 压缩阶段进度（手动压缩对话框展示；自动/中途压缩用默认空实现） */
        onProgress: (CompressionProgress) -> Unit = {},
        /**
         * 压缩完成报告（OpenHands #4 轻量版）：检查点落盘后回调发送窗口的前后估算
         * （[CompressionSavings]，同口径估算）。所有路径共用：手动压缩转 toast、
         * 自动/中途/恢复路径仅 Log（§3.3）。估算失败不阻断压缩结果（回调不触发）。
         */
        onSavings: ((CompressionSavings) -> Unit)? = null,
        /** Internal round-start path; group mid-turn compression remains disabled. */
        groupRoundStart: Boolean = false,
        /** Optional callback invoked after each compression provider request finishes. */
        onRequestFinished: ((TokenUsage?) -> Unit)? = null,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver? = null,
    ): Result<CompressionSummary?> = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            runCatching {
        val groupCompression = getConversationFlow(conversationId).value.groupChat != null
        if (groupCompression) {
            require(!midTurn) { "群聊只允许在轮次开始前压缩" }
            if (!groupRoundStart) {
                val session = getOrCreateSession(conversationId)
                require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请先停止生成并处理待发消息，再压缩本群" }
            }
        }
        val settings = awaitSettings()
        // L1 已知密钥登记（Redactor §3.1）：供应商 keys + 两级 customHeaders 值。全量收集——
        // 历史里的密钥来源不限于当前助手（用户可能切换过助手/供应商后再压缩）。
        val credentials = collectCredentials(settings.providers, settings.assistants)
        // 脱敏计数归集（trace 附录审计行，§3.3）：prior 与各 chunk 的命中都并到这里
        val totalRedactionCounts = mutableMapOf<String, Int>()
        val model = settings.resolveCompressionModel(followModel)
            ?: throw IllegalStateException("No model available for compression")
        val provider = model.findProvider(settings.providers)
            ?: throw IllegalStateException("Provider not found")
        // 压缩摘要（可能被切成多块并发请求）也计入用量，source=COMPRESSION
        val providerHandler = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            UsageTag(UsageSource.COMPRESSION, conversationId = conversationId),
            onRequestFinished = onRequestFinished,
            requestObserver = requestObserver,
        )
        // 中途压缩：先把生成器的权威快照写回内存态，**紧接着**读回（两步之间无挂起点）。
        // 这样摘要的数据源就是本批工具全部回填后的内容，不会撞上 coalescer 迟到的旧快照；
        // 顺带收尾推理块（检查点切分后旧回复不会再有新推理）。
        if (midTurn && midTurnMessages != null) {
            updateConversationState(conversationId) { latest ->
                latest.mergeGenerationMessages(midTurnMessages.map { it.finishReasoning() })
            }
        }
        // 切分段与预览（#2294）共用同一段代码（planCompressionWindow，稀疏补全也在其中）
        var windowTokensBefore = 0
        val (conversation, plan) = planCompressionWindow(
            conversationId = conversationId,
            windowTokens = windowTokens,
            retainRatio = retainRatio,
            keepRecentMessages = keepRecentMessages,
            midTurn = midTurn,
            compressAll = compressAll,
        )
        // 完成报告的「前」值：压缩前的发送窗口占用（与 maybeAutoCompress 触发判断同估算器）
        windowTokensBefore = withContext(Dispatchers.Default) {
            if (groupCompression) conversation.groupContextBudget(settings, conversation.resolveGroupMember(settings)).inputTokens
            else conversation.estimateWindowTokens(model)
        }
        if (!plan.shouldCompress) return@runCatching null  // 无可压缩内容（非错误）

        val messagesToCompress = plan.toCompress.map { it.currentMessage }.let {
            if (groupCompression) it.filter { message -> message.parts.any { part -> part is UIMessagePart.Text && part.text.isNotBlank() } }
            else it.messagesForAuxGeneration()
        }
        if (messagesToCompress.isEmpty()) return@runCatching null
        onProgress(CompressionProgress(CompressionProgressStage.PREPARING))
        val priorSummary = conversation.displayCompression()?.content.orEmpty()
        // 旧检查点的**痕迹附录**不进模型视野（D296）：它是机械清单，模型看到只会原样抄进新摘要，
        // 层层压缩后叠成 N 份。摘掉后由 attachTraceSection 在代码侧接力（去重后并成一段）。
        // prior 进模型前同样过脱敏（§3.2）：历史检查点可能是本功能上线前的产物（含未脱敏密钥），
        // 已脱敏产物幂等通过；计数并入 trace 附录。
        val redactedPrior = Redactor.redact(stripTraceSection(priorSummary), credentials)
        redactedPrior.counts.forEach { (kind, n) -> totalRedactionCounts.merge(kind, n, Int::plus) }
        val priorBodyForCarry = redactedPrior.text

        // 多步压缩二期（design-multi-pass-compression §3.2 / Q5）：按压缩模型窗口算单条帽与分块 token 预算，
        // 取消旧版 2000 字符无条件截断（损失 ①），并消除 256 条无 token 上限的潜在超窗（事实 D）。
        val compressModelWindow = model.effectiveContextLength(settings)
        val perMessageTokenCap = singleMessageTokenCap(compressModelWindow)
        val perChunkTokenBudget = chunkTokenBudget(compressModelWindow)
        val localeName = Locale.getDefault().displayName

        suspend fun compressChunk(
            chunk: List<UIMessage>,
            chunkIndex: Int,
            carry: String,
            requestAnchors: Boolean,
        ): String {
            // 提示词组装是纯 CPU 段（逐条格式化 + 脱敏 + 字符串拼接），与网络请求分开搬 IO
            val prompt = withContext(Dispatchers.IO) {
                val contentToCompress = chunk.joinToString("\n\n") {
                    formatMessageForCompression(it, maxTokens = perMessageTokenCap)
                }
                // 脱敏落点在**截断之后**（§3.2）：标记不会被截断切半；
                // 用户 additionalPrompt 不脱敏（显式输入与 chat 同信任域）
                val redactedContent = Redactor.redact(contentToCompress, credentials)
                redactedContent.counts.forEach { (kind, n) -> totalRedactionCounts.merge(kind, n, Int::plus) }
                val additional = buildRollingAdditionalContext(
                    chunkIndex = chunkIndex,
                    additionalPrompt = additionalPrompt,
                    carry = carry,
                )
                buildString {
                    append(
                        if (groupCompression) "$GROUP_COMPRESS_INSTRUCTION\nTarget tokens: $targetTokens; language: $localeName\n" +
                            "Additional context / previous summary:\n$additional\nPublic source records:\n${redactedContent.text}"
                        else settings.compressPrompt.applyPlaceholders(
                            "content" to redactedContent.text,
                            "target_tokens" to targetTokens.toString(),
                            "additional_context" to additional,
                            "locale" to localeName,
                        )
                    )
                    // 中途压缩指令追加在**用户模板之后**：不改用户手改过的提示词，也不与
                    // {additional_context}（用户附加指令）抢位置。
                    if (midTurn) {
                        appendLine()
                        appendLine()
                        append(MID_TURN_COMPRESS_INSTRUCTION)
                    }
                    if (requestAnchors) {
                        appendLine()
                        appendLine()
                        append(ANCHOR_EXTRACTION_INSTRUCTION)
                    }
                }
            }
            val result = providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(UIMessage.user(prompt)),
                params = backgroundTextGenerationParams(model),
            )
            return result.message.toText()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Failed to generate compressed summary")
        }

        // 失败阶梯 C0(滚动+精炼) → C1(仅滚动) → C2(单步整体) → C4(截断兜底)（design-multi-pass-compression §3–§4）：
        // 滚动摘要串行携带 carry（消除块间失忆与 prior 重复注入）+ 输出侧退化自检（0.95 跳块）；
        // 精炼遍走 fastModelId → 压缩模型 → 对话模型，带回声/长度/不退化/fail-open 护栏。
        val sourceText = withContext(Dispatchers.IO) {
            messagesToCompress.joinToString("\n\n") {
                formatMessageForCompression(it, maxTokens = perMessageTokenCap)
            }
        }
        var latestRollingResult: RollingCompressionResult? = null
        val refineModel = if (groupCompression) null else settings.resolveCompressionRefineModel(followModel)
        val refineProvider = refineModel?.findProvider(settings.providers)
        val refineProviderHandler = if (refineModel != null && refineProvider != null) {
            if (refineModel.id == model.id && refineProvider.id == provider.id) {
                providerHandler
            } else {
                usageRecorder.wrap(
                    providerManager.getProviderByType(refineProvider),
                    UsageTag(UsageSource.COMPRESSION, conversationId = conversationId),
                    onRequestFinished = onRequestFinished,
                    requestObserver = requestObserver,
                )
            }
        } else {
            null
        }
        val ladder = runCompressionLadder(
            sourceText = sourceText,
            primaryTier = CompressionTier.ROLLING,
            chunkedSummarize = {
                val chunks = withContext(Dispatchers.IO) {
                    splitIntoChunks(messagesToCompress, maxTokens = perChunkTokenBudget)
                }
                // §3.3 观测先行：每次压缩记录块数与每块估算 token 分布
                val chunkTokens = withContext(Dispatchers.IO) {
                    chunks.map { estimateTokenCount(it) }
                }
                Log.i(
                    TAG,
                    "compressToCheckpoint: rolling chunks=${chunks.size} tokens=$chunkTokens " +
                        "budget=$perChunkTokenBudget (conv=$conversationId)",
                )
                val rolling = runRollingCompression(
                    chunks = chunks,
                    priorSummary = priorBodyForCarry,
                    summarizeChunk = { idx, chunk, carry ->
                        compressChunk(
                            chunk = chunk,
                            chunkIndex = idx,
                            carry = carry,
                            requestAnchors = refineProviderHandler != null,
                        )
                    },
                    onProgress = onProgress,
                )
                latestRollingResult = rolling
                Log.i(
                    TAG,
                    "compressToCheckpoint: rolling done anchors=${rolling.anchors.size} " +
                        "skipped=${rolling.skippedChunks} containment=${rolling.containmentScores.map { "%.2f".format(it) }} " +
                        "(conv=$conversationId)",
                )
                rolling.summaryBody
            },
            refineSummary = if (refineModel != null && refineProvider != null && refineProviderHandler != null) {
                refine@{ _ ->
                    val rolling = latestRollingResult ?: return@refine null
                    val outcome = runRefinePass(
                        sourceText = sourceText,
                        rollingResult = rolling,
                        targetTokens = targetTokens,
                        locale = localeName,
                        refineCall = { refinePrompt ->
                            val result = refineProviderHandler.generateText(
                                providerSetting = refineProvider,
                                messages = listOf(UIMessage.user(refinePrompt)),
                                params = backgroundTextGenerationParams(refineModel),
                            )
                            result.message.toText()?.trim().orEmpty()
                        },
                    )
                    Log.i(
                        TAG,
                        "compressToCheckpoint: refine refined=${outcome.refined} reason=${outcome.reason} " +
                            "facts=${"%.2f".format(outcome.scores.hardFactRatio)} " +
                            "anchors=${"%.2f".format(outcome.scores.anchorRatio)} " +
                            "confidence=${"%.2f".format(outcome.scores.combinedConfidence(outcome.refined))} " +
                            "(conv=$conversationId)",
                    )
                    if (outcome.refined) outcome.summary else null
                }
            } else {
                null
            },
            singleSummarize = if (sourceText.length <= COMPRESS_SINGLE_STEP_MAX_CHARS) {
                {
                    stripAnchorsSection(
                        compressChunk(
                            chunk = messagesToCompress,
                            chunkIndex = 0,
                            carry = priorBodyForCarry,
                            requestAnchors = false,
                        )
                    )
                }
            } else {
                null
            },
            truncatedFallback = buildTruncatedFallback(sourceText),
            onProgress = onProgress,
        )
        if (ladder.tier != CompressionTier.ROLLING_REFINED &&
            ladder.tier != CompressionTier.ROLLING &&
            ladder.tier != CompressionTier.CHUNKED
        ) {
            Log.w(TAG, "compressToCheckpoint fell to tier=${ladder.tier} for $conversationId (coverage gate / upstream failure)")
        }
        val combined = ladder.summary
        require(!groupCompression || ladder.tier != CompressionTier.TRUNCATED) { "群聊摘要生成失败或覆盖不足，未写入检查点，请重试" }
        // D296 判据（本仓落地）：摘要正文由模型「写」，本段工具/文件/媒体痕迹由代码「抄」。
        // 模型看不到被压掉的原文，摘要里漏掉的路径/句柄压完就再也回不去；附录是纯确定性提取，
        // 不调模型、不幻觉。**覆盖率闸已在阶梯里跑完**（分母 sourceText 只含原文正文），
        // 附录在此之后才拼上，不参与「硬事实逐字命中」判据；附录 token 超过摘要目标 1/4
        // 时整节不接（草稿正文永远优先，见 CompressionTraces.attachTraceSection）。
        val checkpointBody = withContext(Dispatchers.IO) {
            if (groupCompression) groupSummaryEnvelope(combined, messagesToCompress, priorSummary) else attachTraceSection(
                summary = combined,
                priorSummary = priorSummary,
                messages = messagesToCompress,
                targetTokens = targetTokens,
                redactionCounts = totalRedactionCounts,
            )
        }
        if (totalRedactionCounts.isNotEmpty()) {
            // 审计日志（§3.3）：只记 kind×次数，不出现原值
            Log.i(
                TAG,
                "compressToCheckpoint: redacted secrets " +
                    totalRedactionCounts.entries.joinToString(", ") { "${it.key}×${it.value}" } +
                    " (conv=$conversationId)",
            )
        }

        val boundaryNode = plan.toCompress.lastOrNull() ?: return@runCatching null
        val boundaryNodeId = boundaryNode.id.toString()
        // 区域指纹：记录被摘要区域（含边界）的节点/选中消息状态，供 activeCompression 检测
        // 后续改动（编辑/删除/重生成/切分支）使检查点失效。
        // 下标必须取**激活路径**（pathNodes）而非 messageNodes：后者是含旁支的扁平列表，
        // 分支会话里同一节点的两个下标不相等，用前者算出的指纹在 activeCompression 里
        // 永远校验不过 —— 压缩刚落库就被判「摘要过时」，窗口/新会话 fork 全部失效。
        val boundaryIndex = conversation.pathNodes().indexOfFirst { it.id == boundaryNode.id }
        val areaFingerprint = conversation.areaFingerprintFor(boundaryIndex)
        // 被压缩条数按「有效窗口内普通消息」计：此前若是导入的原版检查点（其正文也是被摘要区），
        // 该计入累计数；仅取 compressionSummaries 会漏掉它，导致「已压缩 N 条」显示偏少。
        val priorCount = conversation.displayCompression()?.messageCount ?: 0
        // 会话内压缩序号接力（#2294）：表经 trim 只留最新行，最新行的 seq 就是起点；
        // 0（旧数据/导入检查点）也自然从 1 起。batchCount 只记本次（messageCount 才是累计口径）。
        val nextSeq = (conversation.displayCompression()?.seq ?: 0) + 1
        val checkpoint = CompressionSummary(
            conversationId = conversationId,
            content = checkpointBody,
            messageCount = priorCount + messagesToCompress.size,
            boundaryNodeId = boundaryNodeId,
            createdAt = Instant.now(),
            areaFingerprint = areaFingerprint,
            seq = nextSeq,
            batchCount = messagesToCompress.size,
        )

        // 轨迹只追加：落库新检查点（含自增 id），清理更早的检查点行（摘要已合并）
        suspend fun commit(): CompressionSummary {
            if (groupCompression) {
                currentCoroutineContext().ensureActive()
                require(getConversationFlow(conversationId).value.areaFingerprintFor(boundaryIndex) == areaFingerprint) { "群聊历史已变化，未写入过时摘要，请重新压缩" }
            }
            var saved = conversationRepo.addCompressionCheckpoint(checkpoint)
            conversationRepo.trimCompressionCheckpoints(conversationId)
            // 阶段 6（默认关）：物理清理被摘要覆盖的前缀节点行与搜索索引。清理会按保留子树
            // 重写检查点指纹，并把内存态同步收窄为稀疏窗口——否则内存里仍是已删除的正文。
            val prune = if (settings.pruneCompressedPrefix && !groupCompression) {
                conversationRepo.pruneCompressedPrefix(
                    conversationId = conversationId,
                    boundaryNodeId = boundaryNode.id,
                    activeLeafNodeId = conversation.activeLeafNodeId,
                    nodeBodies = conversation.messageNodes,
                )
            } else null
            if (prune?.fingerprint != null && prune.deletedIds.isNotEmpty()) {
                saved = saved.copy(areaFingerprint = prune.fingerprint)
            }
            // 更新内存态：发送窗口与 UI 据此生效
            updateConversationState(conversationId) { latest ->
                if (prune == null || prune.deletedIds.isEmpty()) {
                    latest.copy(compressionSummaries = listOf(saved))
                } else {
                    latest.copy(
                        compressionSummaries = listOf(saved),
                        messageNodes = latest.messageNodes.filter { it.id !in prune.deletedIds },
                        nodeSummaries = prune.remainingSummaries,
                    )
                }
            }
            return saved
        }
        // 中途压缩跑在**生成任务**里：取消可能恰好插在「落库」与「内存态」之间，那会留下
        // DB 有检查点而内存态没有（或反之）的错位，整轮的发送窗口与 UI 对不上。只把这段
        // 毫秒级提交包进 NonCancellable，摘要的网络请求保持可取消（用户点停止要能立刻停）。
        currentCoroutineContext().ensureActive()
        val saved = if (midTurn || groupCompression) withContext(NonCancellable) { commit() } else commit()
        noticeRequests.trySend(Unit)
        // 完成报告（#4 轻量版）：前后同口径估算（estimateWindowTokens，usage 优先 + 本地兜底）；
        // 估算失败不阻断压缩结果。savedTokens 为 0 时如实报（§3.2：窗口减少与检查点写入是独立信号）
        runCatching {
            val latest = getConversationFlow(conversationId).value
            val afterTokens = withContext(Dispatchers.Default) {
                if (groupCompression) latest.groupContextBudget(settings, latest.resolveGroupMember(settings)).inputTokens
                else latest.estimateWindowTokens(model)
            }
            CompressionSavings(beforeTokens = windowTokensBefore, afterTokens = afterTokens)
        }.onSuccess { savings ->
            Log.i(
                TAG,
                "compression saved ~${savings.savedTokens} tokens " +
                    "(${savings.beforeTokens} → ${savings.afterTokens}, conv=$conversationId)",
            )
            onSavings?.invoke(savings)
        }
        saved
            }.onFailure {
                Log.e(TAG, "compressToCheckpoint failed for $conversationId", it)
            }
        }

    /**
     * 用户编辑压缩摘要正文（摘要可见可编辑，UI 从折叠行进入）。
     *
     * 只改 content 单列：指纹覆盖的是被摘要**区域**的节点序列（编辑区域内消息才失效），
     * 摘要正文不在其中——编辑后检查点继续有效，下次请求的合成检查点消息直接用新正文
     * （`compressionWindow()` 从 `activeCompression().content` 现读）。
     *
     * @return false = 该检查点已不存在（编辑期间被新压缩替换/会话清理），调用方据此提示
     */
    suspend fun updateCompressionSummaryContent(
        conversationId: Uuid,
        summaryId: Long,
        content: String,
    ): Boolean {
        val session = sessions[conversationId]
        if (session?.state?.value?.groupChat != null &&
            (session.getJob() != null || session.messageQueue.state.value.messages.isNotEmpty() || manualCompressRegistry.isActive(conversationId))) return false
        val storedContent = if (session?.state?.value?.groupChat != null) {
            val existing = session.state.value.compressionSummaries.firstOrNull { it.id == summaryId } ?: return false
            editGroupSummary(existing.content, groupSummaryBody(content) ?: content)
        } else content
        val updated = conversationRepo.updateCompressionCheckpointContent(summaryId, storedContent)
        if (!updated) {
            Log.w(TAG, "compression summary #$summaryId no longer exists (conv=$conversationId)")
            return false
        }
        updateConversationState(conversationId) { latest ->
            latest.copy(
                compressionSummaries = latest.compressionSummaries.map {
                    if (it.id == summaryId) it.copy(content = storedContent) else it
                }
            )
        }
        Log.i(TAG, "compression summary #$summaryId edited (conv=$conversationId)")
        return true
    }

    /**
     * 撤回（删除）压缩检查点（「删线即还原」，NMoi D324–D327）：
     *
     * 原始 `message_node` 行在压缩时未被改动（除非用户显式开启了 `pruneCompressedPrefix`），
     * 删除 `compression_checkpoint` 行并从内存态移除后，`activeCompression()` 自动失效或回退到
     * 更早的有效检查点，`requestWindowMessages()` / `windowNodes()` / 占用条立即恢复完整历史。
     *
     * - 与 [compressToCheckpoint] 共用会话级 [compressionMutexes]，避免与进行中的压缩竞态；
     * - 生成中拒绝撤回（防止发送窗口在流式回写中途跳变）；
     * - 稀疏会话撤回后全量 hydrate，保证恢复出来的早期消息立即可见、可发送。
     *
     * @return false = 生成中 / 该检查点已不存在
     */
    suspend fun deleteCompressionCheckpoint(
        conversationId: Uuid,
        summaryId: Long,
    ): Boolean = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            if (sessions[conversationId]?.isGenerating == true ||
                (sessions[conversationId]?.state?.value?.groupChat != null && sessions[conversationId]?.messageQueue?.state?.value?.messages?.isNotEmpty() == true)) {
                Log.w(TAG, "deleteCompressionCheckpoint rejected: generation in progress (conv=$conversationId)")
                return@withLock false
            }
            val deleted = conversationRepo.deleteCompressionCheckpoint(summaryId)
            if (!deleted) {
                Log.w(TAG, "compression summary #$summaryId no longer exists for deletion (conv=$conversationId)")
                return@withLock false
            }
            updateConversationState(conversationId) { latest ->
                latest.copy(
                    compressionSummaries = latest.compressionSummaries.filterNot { it.id == summaryId },
                )
            }
            if (sessions[conversationId]?.state?.value?.isSparse == true) {
                hydrateAll(conversationId)
            }
            Log.i(TAG, "compression summary #$summaryId deleted (reverted, conv=$conversationId)")
            true
        }

    /**
     * 自动压缩：占用达到阈值时调用 [compressToCheckpoint]。
     *
     * - 未启用（默认关）或未达阈值时不动作
     * - 失败/无可压缩内容时静默（不打断发送；`limitContext` 仍是同步兜底）
     * - 占用估算复用 [estimateWindowTokens]（usage 优先 + 本地兜底），与 UI 进度条同源
     */
    private suspend fun prepareGroupRound(
        conversationId: Uuid,
        settings: Settings,
        parameters: List<GroupTurnParameters>,
        requestObserver: app.androidrik.rikkahub.data.ai.ProviderRequestObserver? = null,
    ) {
        val conversation = getConversationFlow(conversationId).value
        val members = parameters.map { conversation.resolveGroupMember(settings, it.assistantId, it) }
        val budgets = withContext(Dispatchers.Default) { members.map { conversation.groupContextBudget(settings, it) } }
        val tightest = budgets.indices.minByOrNull { budgets[it].inputLimit } ?: return
        val budget = budgets[tightest]
        require(budget.inputLimit > 0) { "成员模型窗口不足以保留回复预算，请调整模型或回复长度" }
        if (settings.autoCompressEnabled && budgets.any {
                it.inputTokens.toLong() * 100 >= it.inputLimit.toLong() * settings.autoCompressThresholdPercent
            }) {
            val session = getOrCreateSession(conversationId)
            val previous = session.processingStatus.value
            session.processingStatus.value = "正在压缩群公开历史"
            try {
                compressToCheckpoint(
                    conversationId = conversationId,
                    windowTokens = budget.inputLimit,
                    targetTokens = minOf(settings.autoCompressTargetTokens, (budget.inputLimit / 4).coerceAtLeast(1)),
                    retainRatio = settings.autoCompressRetainPercent / 100.0,
                    followModel = members[tightest].model,
                    groupRoundStart = true,
                    requestObserver = requestObserver,
                ).getOrThrow()
            } finally { session.processingStatus.value = previous }
        }
        currentCoroutineContext().ensureActive()
        val latest = getConversationFlow(conversationId).value
        require(withContext(Dispatchers.Default) { members.all { latest.groupContextBudget(settings, it).fits } }) {
            "群聊上下文仍超出本轮成员模型预算，未启动发言；请减少保留量、调整摘要或模型"
        }
    }

    private suspend fun maybeAutoCompress(
        conversationId: Uuid,
        settings: Settings,
        model: Model,
    ) {
        if (!settings.autoCompressEnabled) return
        // 后台预压缩正在跑：等它结束再判断，避免同一会话并发两次压缩
        preCompressJobs[conversationId]?.takeIf { it.isActive }?.join()
        val conversation = getConversationFlow(conversationId).value
        // 已有检查点时仍按窗口占用判断（检查点已把边界前内容移出窗口，不会重复压缩同一段）
        val windowTokens = model.effectiveContextLength(settings)
        val usedTokens = conversation.estimateWindowTokens(model)
        if (!shouldAutoCompress(usedTokens, windowTokens, settings.autoCompressThresholdPercent)) return

        Log.i(TAG, "auto compress triggered: $usedTokens / $windowTokens tokens")
        compressToCheckpoint(
            conversationId = conversationId,
            windowTokens = windowTokens,
            targetTokens = settings.autoCompressTargetTokens,
            retainRatio = settings.autoCompressRetainPercent / 100.0,
            followModel = model,
        ).onFailure { error ->
            // 失败可见（#4 轻量版）：轮前压缩失败意味着 limitContext 将静默截断历史——
            // 用户应该知道为什么长对话突然「变短」。不打断发送（limitContext 仍兜底）。
            Log.w(TAG, "auto compress failed for $conversationId", error)
            addError(
                error,
                conversationId = conversationId,
                title = context.getString(R.string.error_title_compress_conversation),
            )
        }
    }

    /**
     * 自动压缩提前化：本轮正常结束后，若窗口占用已过阈值，立即在后台压缩。
     *
     * 与发送路径的 [maybeAutoCompress] 共用同一套阈值/参数；区别只是**触发时机**：
     * 这里在生成结束后的空闲窗口里完成，下一次发送时检查点已就绪，用户不再等待。
     * 仍要求 `autoCompressEnabled`（默认关）；生成中、已有任务时不触发。
     */
    private suspend fun maybePreCompress(conversationId: Uuid) {
        if (getConversationFlow(conversationId).value.groupChat != null) return
        val settings = settingsStore.settingsFlow.first()
        if (!settings.autoCompressEnabled) return
        val session = sessions[conversationId] ?: return
        if (session.isGenerating) return
        if (preCompressJobs[conversationId]?.isActive == true) return

        val conversation = getConversationFlow(conversationId).value
        val assistant = settings.getAssistantById(conversation.assistantId)
        val model = settings.findModelById(assistant?.chatModelId ?: settings.chatModelId)
            ?: settings.getCurrentChatModel()
            ?: return
        val windowTokens = model.effectiveContextLength(settings)
        val usedTokens = conversation.estimateWindowTokens(model)
        if (!shouldAutoCompress(usedTokens, windowTokens, settings.autoCompressThresholdPercent)) return

        Log.i(TAG, "auto pre-compress triggered: $usedTokens / $windowTokens tokens")
        val job = appScope.launch(start = CoroutineStart.LAZY) {
            try {
                compressToCheckpoint(
                    conversationId = conversationId,
                    windowTokens = windowTokens,
                    targetTokens = settings.autoCompressTargetTokens,
                    retainRatio = settings.autoCompressRetainPercent / 100.0,
                    followModel = model,
                ).onFailure {
                    Log.w(TAG, "auto pre-compress failed for $conversationId", it)
                }
            } finally {
                preCompressJobs.remove(conversationId)
            }
        }
        preCompressJobs[conversationId] = job
        job.start()
    }

    // ---- 手动压缩后台化（design-manual-compress-background §4.1）----

    /**
     * 发起手动压缩：确认即返回（弹窗关闭），任务在 [appScope] 后台执行。
     *
     * 单飞语义（与「停止→重发」同约定）：同会话重复发起时**取消旧任务、以新参数起新任务**；
     * 任务结束（完成/取消/失败）由 [ManualCompressionRegistry] 自动注销并清理进度状态。
     */
    fun startManualCompression(params: ManualCompressionParams) {
        val session = getOrCreateSession(params.conversationId)
        if (session.state.value.groupChat != null &&
            (session.getJob() != null || session.messageQueue.state.value.messages.isNotEmpty())) {
            addError(IllegalStateException("请先停止生成并处理待发消息，再压缩本群"), params.conversationId)
            return
        }
        // 幂等（§4.1）：同会话同参数且任务在飞 → 不重复起任务
        if (manualCompressRegistry.isDuplicateOfActive(params.conversationId, params)) return
        lateinit var job: Job
        job = appScope.launch(start = CoroutineStart.LAZY) {
            runManualCompression(params) { progress ->
                manualCompressRegistry.updateProgress(params.conversationId, job, progress)
            }
        }
        manualCompressRegistry.replace(params.conversationId, job, params)
        job.invokeOnCompletion { appScope.launch { dispatchNextQueuedMessage(params.conversationId) } }
        job.start()
    }

    /** 取消后台压缩任务并收起进度状态（提示条取消按钮） */
    fun cancelManualCompression(conversationId: Uuid) {
        manualCompressRegistry.cancel(conversationId)
    }

    private fun groupCompressionBlocksHistory(session: ConversationSession): Boolean {
        if (session.state.value.groupChat == null || !manualCompressRegistry.isActive(session.id)) return false
        addError(IllegalStateException("请等待本群压缩完成或先取消压缩"), session.id)
        return true
    }

    /** 手动压缩任务体：原 VM.handleCompressContext 的执行/fork/报错逻辑平移（§4.5） */
    private suspend fun runManualCompression(
        params: ManualCompressionParams,
        onProgress: (CompressionProgress) -> Unit,
    ) {
        val result = compressToCheckpoint(
            conversationId = params.conversationId,
            windowTokens = params.windowTokens,
            additionalPrompt = params.additionalPrompt,
            targetTokens = params.targetTokens,
            retainRatio = params.retainRatio,
            keepRecentMessages = params.keepRecentMessages,
            followModel = params.followModel,
            onProgress = onProgress,
            // 完成报告（OpenHands #4 轻量版）：手动压缩转 toast（页面收集事件）
            onSavings = { savings ->
                _compressionEvents.tryEmit(CompressionEvent.SavedTokens(params.conversationId, savings))
            },
        )
        result
            .onSuccess { checkpoint ->
                if (checkpoint == null) {
                    // 历史尚不足以切分（非错误）——明确提示，避免用户以为点击无效
                    val message = context.getString(
                        if (params.keepRecentMessages > 0) {
                            R.string.chat_page_compress_not_enough_messages_keep_recent
                        } else {
                            R.string.chat_page_compress_not_enough_messages
                        }
                    )
                    addError(
                        IllegalStateException(message),
                        conversationId = params.conversationId,
                        title = context.getString(R.string.error_title_compress_conversation),
                    )
                } else if (params.continueInNewWindow) {
                    // 过渡措施：压缩窗口整体复制到新会话，旧会话保留为归档。
                    // fork 结果走事件（§4.5）：页面在前台且仍是源会话 → 自动导航，否则 toast
                    val fork = forkConversationFromCompressionWindow(params.conversationId)
                    if (fork != null) {
                        _compressionEvents.tryEmit(CompressionEvent.ForkReady(params.conversationId, fork.id))
                    } else {
                        _compressionEvents.tryEmit(CompressionEvent.ForkFailed(params.conversationId))
                    }
                }
            }
            .onFailure {
                // 取消（单飞顶掉/用户取消）不算失败，原样上抛让协程正常结束
                if (it is CancellationException) throw it
                Log.w(TAG, "manual compress failed for ${params.conversationId}", it)
                addError(
                    it,
                    conversationId = params.conversationId,
                    title = context.getString(R.string.error_title_compress_conversation),
                )
                _compressionEvents.tryEmit(CompressionEvent.Failed(params.conversationId))
            }
    }

    // ---- 对话状态更新 ----

    private fun updateConversation(conversationId: Uuid, conversation: Conversation) {
        if (conversation.id != conversationId) return
        val session = getOrCreateSession(conversationId)
        if (conversation === session.state.value) return
        checkFilesDelete(conversation, session.state.value)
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
    suspend fun setConversationWorkspaceCwd(conversationId: Uuid, cwd: String?) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(workspaceCwd = cwd) },
            persist = { conversationRepo.updateConversationWorkspaceCwd(conversationId, it.workspaceCwd) },
        )
    }

    /** Update only an imported snapshot; never replace live message nodes while generating. */
    suspend fun updateConversationUpstreamConfig(
        conversationId: Uuid,
        update: (app.androidrik.rikkahub.data.model.UpstreamConversationConfig) ->
            app.androidrik.rikkahub.data.model.UpstreamConversationConfig,
    ) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { current -> current.copy(upstreamConfig = current.upstreamConfig?.let(update)) },
            persist = { conversationRepo.updateConversationUpstreamConfig(conversationId, it.upstreamConfig) },
        )
    }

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
    suspend fun setConversationGoal(conversationId: Uuid, goal: String?) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(goal = goal) },
            persist = { conversationRepo.updateConversationGoal(it) },
        )
    }

    /**
     * goal 连跑运行态的可观察流（design-minechat-round2-adoption.md 批次 1，聊天页状态 dock 用）。
     * 无活跃 session 时返回恒 null 的流（dock 不显示）；session 空闲回收后状态随之消失。
     */
    fun observeGoalRunState(conversationId: Uuid): StateFlow<GoalRunController.State?> =
        sessions[conversationId]?.goalRun?.state ?: MutableStateFlow(null)

    /** G07 群聊讨论运行态（仅内存，重启清空，用于 ChatStatusDock 实时进度与停止/结束说明）。 */
    fun observeGroupDiscussionState(conversationId: Uuid): StateFlow<GroupDiscussionState?> =
        getOrCreateSession(conversationId).groupDiscussionState.asStateFlow()

    fun dismissGroupDiscussionState(conversationId: Uuid) {
        val session = sessions[conversationId] ?: return
        if (session.groupDiscussionState.value?.active == false) {
            session.groupDiscussionState.value = null
        }
    }

    /**
     * 切换会话置顶状态。
     *
     * 走统一元数据入口：`update` 作用在内存最新态（在途内容不丢），`persist` 只写 `is_pinned` 单列
     * ——避免历史上「只改 DB 单列、内存仍旧值，随后被整对象保存覆盖回旧值」的星标静默丢失。
     */
    suspend fun togglePinStatus(conversationId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updateConversationPinStatus(conversationId, it.isPinned) },
        )
    }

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
    suspend fun setConversationTitle(conversationId: Uuid, title: String) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, it.title) },
        )
    }

    /**
     * **手动**改会话级提示词注入绑定（Web/API 入口；同 [setConversationTitle] 的理由）。
     *
     * 两列由同一次编辑决定 ⇒ 内存态一次换好、库里一条语句写两列（[ConversationRepository.updateConversationInjections]）。
     */
    suspend fun setConversationInjections(
        conversationId: Uuid,
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
    ) {
        updateConversationMetadata(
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
    suspend fun setConversationMemoryDisabled(conversationId: Uuid, disabled: Boolean) {
        if (getConversationFlow(conversationId).value.groupChat?.memory?.enabled == false && !disabled) return
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(memoryDisabled = disabled) },
            persist = { conversationRepo.updateConversationMemoryDisabled(conversationId, disabled) },
        )
    }

    /**
     * 切换隐藏会话（隐形会话的手动开关；`docs/design/design-proactive-task-management.md` §二.3）。
     *
     * 与 [setConversationMemoryDisabled] 同款：内存态与库各写一次、用同一个新值。
     * 「移出隐藏」（false）= 收养进列表；「移入隐藏」（true）数据层支持，v1 UI 只露出移出。
     */
    suspend fun setConversationHidden(conversationId: Uuid, hidden: Boolean) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(hidden = hidden) },
            persist = { conversationRepo.updateConversationHidden(conversationId, hidden) },
        )
    }

    /**
     * 设置**本会话**的导出显示覆盖（`null` = 恢复跟随全局设置；只影响 PNG/Markdown/HTML 渲染）。
     *
     * 与 [setConversationHidden] 同款：走统一元数据原语，内存态与库各写一次、用同一个值。
     * 只写单列的原因是列表轻投影不带该列 —— 见 `ConversationDAO.updateExportDisplayConfig`。
     */
    suspend fun setConversationExportDisplayConfig(
        conversationId: Uuid,
        config: ExportDisplayConfig?,
    ) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(exportDisplayConfig = config) },
            persist = { conversationRepo.updateConversationExportDisplayConfig(conversationId, config) },
        )
    }

    /**
     * 设置**按消息覆盖的导出显示**（`messageId → config` 整张 map 替换；空 map = 全部清除）。
     *
     * 多选设置/清除都以整张 map 一次写入：要么全生效、要么全不生效，不会留下「半套覆盖」。
     * 优先级仍是 消息覆盖 > 会话覆盖 > 全局（见 `data/export/ExportDisplayLabel.kt`）。
     */
    suspend fun setConversationExportDisplayOverrides(
        conversationId: Uuid,
        overrides: Map<String, ExportDisplayConfig>,
    ) {
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(exportDisplayOverrides = overrides) },
            persist = { conversationRepo.updateConversationExportDisplayOverrides(conversationId, overrides) },
        )
    }

    /**
     * **L1 锚点集合：会话开始冻结**（`docs/design/design-memory-injection-tiering.md` §5）。
     *
     * 已冻结（非 null）⇒ 原样返回，本会话内不再漂移；未冻结（null）⇒ 记下当前的锚点 id、
     * 落库并返回。调用点在首次生成之前（[handleMessageComplete]），因此**首次请求就用到的
     * 集合**与写进库的是同一份。
     *
     * 为什么值得冻结：L1 在 system（位置 0），它一变、其后整段前缀全部重算——真机实测
     * 命中率 98% → 0%（设计稿 §2）。冻结把这份代价从「每次改锚点」压到「每个会话一次」。
     *
     * **冻的是 id 集合、不是渲染好的文本**（`Conversation.frozenAnchors` 的注释里有完整理由）：
     * 记忆库有做梦整理与上限淘汰两条**自动**删除路径，冻文本会让已删的记忆永远留在 system 里。
     *
     * 为什么没有锚点也要写 `""` 而不是留 null：`null` 是「未冻结」的**有效取值**，留 null 会让
     * 下一轮再冻一次（每轮重算）且语义上永远"没冻过"。空串 = 已冻结且当时无锚点
     * ⇒ 不产生 system 块（不变式：无锚点 ⇒ 无块），输出与加 L1 之前逐字节一致。
     */
    private suspend fun ensureFrozenAnchors(
        conversationId: Uuid,
        conversation: Conversation,
        memories: List<AssistantMemory>,
    ): Set<String> {
        conversation.frozenAnchorIds?.let { return it }
        val ids = anchorIdsOf(memories)
        val frozen = ids.joinToString(",")
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(frozenAnchors = frozen) },
            persist = { conversationRepo.updateConversationFrozenAnchors(conversationId, frozen) },
        )
        return ids.toSet()
    }

    private suspend fun ensureFrozenFileAnchors(conversation: Conversation, storeId: String): Set<String> {
        conversation.frozenFileAnchorIds(storeId)?.let { return it }
        val ids = fileAnchorIds(memoryFiles.list(storeId))
        val frozen = fileAnchorSnapshot(storeId, ids)
        updateConversationMetadata(
            conversationId = conversation.id,
            update = { it.copy(frozenFileAnchors = frozen) },
            persist = { conversationRepo.updateConversationFrozenFileAnchors(conversation.id, frozen) },
        )
        return ids
    }

    /**
     * **L1 锚点集合：助手指级的手动刷新点** —— 记忆页的「固化记忆」按钮。
     *
     * 作用域 = 该助手的**全部会话**，一条批量 UPDATE 换档（+ 同步活跃 session 的内存态）。
     * 与 [freezeAnchorsForConversation]（会话级）是**两个都显式**的入口，分工：
     * 这里一次改完所有，代价是该助手每条会话下次回来各吃一次前缀 miss；
     * 那里只让你选中的那一条付代价。
     *
     * **改锚点本身不再顺带刷新任何已有会话**（这一点是刻意的）：静默地作废一批会话的
     * 前缀缓存，正是这套分层设计要消灭的东西。改锚点只影响**新会话**——它们开始时按
     * 当时的集合冻结；已有会话要采纳就得有人**按下**这两个按钮之一。
     *
     * 两件事必须**一起**做，否则会分叉成「库已换档、内存态仍旧」：
     * 1. 先同步**活跃 session** 的内存态（沿用 [moveConversationToFolder] 的教训：只改库，
     *    内存里那份 `Conversation` 仍是旧快照，预览读的就是它）；
     * 2. 再一条批量 UPDATE 覆盖没有活跃 session 的会话。
     *
     * 顺序不能反：先写库的话，这中间任何一次整对象保存都会用内存里的旧值把库盖回去。
     *
     * @return 更新到的会话数（UI 用它给用户一个"作用面"的反馈——否则这个按钮看起来什么也没做）
     */
    suspend fun refreshFrozenAnchorsForAssistant(assistantId: Uuid): Int {
        val settings = settingsStore.settingsFlow.first()
        val assistant = settings.getAssistantById(assistantId) ?: return 0
        if (assistant.memoryMode == MemoryMode.FILES) {
            val storeId = assistant.memoryId()
            val frozen = fileAnchorSnapshot(storeId, fileAnchorIds(memoryFiles.list(storeId)))
            sessions.forEach { (conversationId, session) ->
                if (session.state.value.assistantId != assistantId) return@forEach
                session.updateMetadata(
                    update = { it.copy(frozenFileAnchors = frozen) },
                    persist = { conversationRepo.updateConversationFrozenFileAnchors(conversationId, frozen) },
                )
            }
            return conversationRepo.updateFrozenFileAnchorsForAssistant(assistantId, frozen)
        }
        val frozen = anchorIdsOf(currentMemoriesFor(assistant)).joinToString(",")
        sessions.forEach { (conversationId, session) ->
            if (session.state.value.assistantId != assistantId) return@forEach
            session.updateMetadata(
                update = { it.copy(frozenAnchors = frozen) },
                persist = { conversationRepo.updateConversationFrozenAnchors(conversationId, frozen) },
            )
        }
        return conversationRepo.updateFrozenAnchorsForAssistant(assistantId, frozen)
    }

    /**
     * **L1 锚点集合：会话级的手动刷新点** —— 会话菜单的「本对话固化记忆」。
     *
     * 只让**这一条**会话采纳当前锚点集合：一次单列 UPDATE + 同步该会话的内存态。
     * 代价被限制在「你主动选中的那一条」上——这是与 [refreshFrozenAnchorsForAssistant]
     * 的关键差别（后者让该助手每条会话在下次回来时各吃一次前缀 miss，而那往往是冷启动、
     * 最需要命中的时刻）。
     *
     * @param assistantId 该会话所属助手（调用方从会话上取；本方法不自己去查会话，
     *   避免为了拿一个字段而把 session 建起来）
     * @return 固化进去的**锚点条数**（给用户的作用面反馈；0 = 该会话此后不含锚点块）
     */
    suspend fun freezeAnchorsForConversation(conversationId: Uuid, assistantId: Uuid): Int {
        if (getConversationFlow(conversationId).value.groupChat != null) return 0
        val settings = settingsStore.settingsFlow.first()
        val assistant = settings.getAssistantById(assistantId) ?: return 0
        if (assistant.memoryMode == MemoryMode.FILES) {
            val storeId = assistant.memoryId()
            val ids = fileAnchorIds(memoryFiles.list(storeId))
            val frozen = fileAnchorSnapshot(storeId, ids)
            updateConversationMetadata(
                conversationId = conversationId,
                update = { it.copy(frozenFileAnchors = frozen) },
                persist = { conversationRepo.updateConversationFrozenFileAnchors(conversationId, frozen) },
            )
            return ids.size
        }
        val ids = anchorIdsOf(currentMemoriesFor(assistant))
        val frozen = ids.joinToString(",")
        updateConversationMetadata(
            conversationId = conversationId,
            update = { it.copy(frozenAnchors = frozen) },
            persist = { conversationRepo.updateConversationFrozenAnchors(conversationId, frozen) },
        )
        return ids.size
    }

    /**
     * 该助手锚点层的记忆来源（全局记忆助手看全局库）。
     *
     * **三处调用点共用它**：会话开始冻结（[handleMessageComplete]）、会话级固化
     * （[freezeAnchorsForConversation]）、助手指级固化（[refreshFrozenAnchorsForAssistant]）。
     * 抽出来是为了让「同一口径」是**结构上**成立的——否则同一个助手在不同入口下可能固化出
     * 不同的集合，而且是静默的。
     */
    private suspend fun currentMemoriesFor(assistant: Assistant): List<AssistantMemory> =
        if (assistant.useGlobalMemory) {
            memoryRepository.getGlobalMemories()
        } else {
            memoryRepository.getMemoriesOfAssistant(assistant.id.toString())
        }

    /**
     * 把会话（单条或批量）移动到另一个助手。
     *
     * 文件夹跟随（设计稿 `design-conversation-batch-assistant-migration.md` D1）：文件夹隶属助手，
     * folderId 不能跨助手字面保留（会话会在新助手抽屉里不可见），也不能一刀切清空（丢组织）。
     * 解析出目标 folderId 后走 [moveConversationToFolder] 落库——它同时同步活跃 session 的
     * 内存 folderId，防止后续整对象保存把旧值覆盖回去。
     *
     * 逐条走 [updateConversationMetadata] 原语（活跃 session 在途内容不丢），不打包整批事务；
     * 已属于目标助手的会话整条跳过（D3）；冻结锚点照旧清空（D4，跨助手串味防回归）。
     */
    suspend fun moveConversationsToAssistant(
        ids: Collection<Uuid>,
        targetAssistantId: Uuid,
    ): AssistantMoveResult {
        val settings = settingsStore.settingsFlow.first()
        // 迁移写库必须显式失败：getAssistantById 的「回落首个助手」在这里等于把会话迁错人
        if (settings.assistants.none { it.id == targetAssistantId }) {
            return AssistantMoveResult(moved = 0, skipped = ids.size)
        }
        val resolver = FolderFollowResolver(
            loadSourceFolder = { folderRepository.getFolderById(it) },
            findTargetByName = { name ->
                folderRepository.getFoldersOfAssistant(targetAssistantId)
                    .first()
                    .find { it.name == name }?.id
            },
            createTargetFolder = { name -> folderRepository.createFolder(targetAssistantId, name).id },
        )
        var moved = 0
        var skipped = 0
        for (id in ids) {
            val current = conversationRepo.getConversationById(id)
            if (current == null || current.groupChat != null || current.assistantId == targetAssistantId) {
                skipped++
                continue
            }
            updateConversationMetadata(
                conversationId = id,
                // 换助手 ⇒ 锚点来源换了人：一并清空冻结快照，下一次生成按**新助手**的锚点重新冻结。
                // 不清空就会把上一个助手的锚点继续当成本会话的「既定事实」（跨助手串味）。
                update = { it.copy(assistantId = targetAssistantId, frozenAnchors = null, frozenFileAnchors = null) },
                persist = { conversationRepo.updateConversationAssistant(id, it.assistantId) },
            )
            // 冻结快照单独清（同一原语：内存态上面已置 null，库侧单列补齐）
            conversationRepo.updateConversationFrozenAnchors(id, null)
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
        val current = sessions[conversationId]?.state?.value ?: conversationRepo.getConversationById(conversationId)
        require(current?.groupChat == null) { "请在独立群聊列表中管理群聊" }
        if (sessions.containsKey(conversationId)) {
            updateConversationState(conversationId) { it.copy(folderId = folderId) }
        }
        conversationRepo.updateConversationFolderId(conversationId, folderId)
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessions.values.any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     *
     * 先把内存中归属该文件夹的活跃 session folderId 置空，再删库：
     * 否则 clearFolder 只改了数据库，而活跃 session 内存态仍指向该文件夹，
     * 后续整对象保存会写回一个已被删除的 folder_id，导致会话在列表中悬空。
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessions.values
            .filter { it.state.value.folderId == folderId }
            .forEach { updateConversationState(it.id) { c -> c.copy(folderId = null) } }
        folderRepository.deleteFolder(folderId)
    }

    private fun checkFilesDelete(newConversation: Conversation, oldConversation: Conversation) {
        val newFiles = newConversation.files
        val oldFiles = oldConversation.files
        val deletedFiles = oldFiles.filter { file ->
            newFiles.none { it == file } &&
                chatDraftStore?.referencesLocalFile(file.toString(), filesManager.getFilesDir()) != true
        }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "checkFilesDelete: $deletedFiles")
        }
    }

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
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            try {
                val settings = settingsStore.settingsFlow.first()

                val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                    .trim()

                if (messageText.isBlank()) return@launch

                // Set loading state for translation
                val loadingText = context.getString(R.string.translating)
                updateTranslationField(conversationId, message.id, loadingText)

                generationHandler.translateText(
                    settings = settings,
                    sourceText = messageText,
                    targetLanguage = targetLanguage
                ) { translatedText ->
                    // Update translation field in real-time
                    updateTranslationField(conversationId, message.id, translatedText)
                }.collect { /* Final translation already handled in onStreamUpdate */ }

                // Save the conversation after translation is complete
                saveConversation(conversationId, getConversationFlow(conversationId).value)
            } catch (e: Exception) {
                // Clear translation field on error
                clearTranslationField(conversationId, message.id)
                addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
            }
        }
    }

    private fun updateTranslationField(
        conversationId: Uuid,
        messageId: Uuid,
        translationText: String
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.messages.any { it.id == messageId }) {
                val updatedMessages = node.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(translation = translationText)
                    } else {
                        msg
                    }
                }
                node.copy(messages = updatedMessages)
            } else {
                node
            }
        }

        updateConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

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
    ) {
        if (parts.isEmptyInputMessage()) return

        // 稀疏加载：目标消息可能在未加载窗口里（引用/搜索/树面板入口）——先补齐整棵树，
        // 编辑/重新生成要写节点，绝不能只拿窗口当全量。
        val currentConversation = conversationWithFullNodesIfNeeded(conversationId) { conv ->
            conv.messageNodes.any { node -> node.messages.any { it.id == messageId } }
        }
        val settings = settingsStore.settingsFlow.first()
        val assistant = settings.getAssistantById(currentConversation.assistantId)
            ?: settings.getCurrentAssistant()

        val targetNode = currentConversation.messageNodes.firstOrNull { node ->
            node.messages.any { it.id == messageId }
        } ?: return

        val macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname)
        val processedParts = if (currentConversation.groupChat != null) {
            parts
        } else {
            preprocessEditedMessageParts(
                parts = parts,
                role = targetNode.role,
                assistant = assistant,
                macroResolver = macroResolver,
                promptPresets = settings.promptPresets,
            )
        }

        // 被编辑的那条（而非 node.currentMessage——编辑候选时别串到别的分支）
        val editedSource = targetNode.messages.find { it.id == messageId }
        val editedMessage = UIMessage(
            role = targetNode.role,
            parts = processedParts,
            annotations = editedSource?.annotations.orEmpty(),
        ).let { base ->
            // #1991 现象 B：编辑只改**内容**，不改**来源**——新分支必须继承「谁生成的」，
            // 否则切到该分支时模型名/图标全空（上游实测，fork 同款）。
            // 刻意**不继承** usage / finishedAt：它们描述的是被替换掉的那次生成，
            // 套在用户手改后的文本上会把「手动编辑」误报成模型产出。
            editedSource?.let { source ->
                base.copy(
                    modelId = source.modelId,
                    modelNameSnapshot = source.modelNameSnapshot,
                    providerNameSnapshot = source.providerNameSnapshot,
                    createdAt = source.createdAt,
                )
            } ?: base
        }

        val hasFollowing = currentConversation.nodeIndexOfMessage(messageId)
            ?.let { it < currentConversation.pathNodes().lastIndex } == true
        // 纯分支需建兄弟节点；根节点无父、兄弟根不可表达（会破坏 heal 的「null 父 = 遗留线性」
        // 前提），故在根处退化为候选追加（数据不丢，下游共享——同 scope B 的根角落，见实施笔记）
        if (!keepFollowing && hasFollowing && targetNode.parentId != null) {
            // 纯分支：兄弟节点承载新版本，激活叶子切过去；旧节点与其下游原样保留
            val branchNode = MessageNode(
                id = Uuid.random(),
                parentId = targetNode.parentId,
                messages = listOf(editedMessage),
                selectIndex = 0,
            )
            saveConversation(
                conversationId,
                currentConversation.copy(
                    messageNodes = currentConversation.messageNodes + branchNode,
                    activeLeafNodeId = branchNode.id,
                ),
            )
            return
        }

        // 候选追加（保留后续 / 无下游）：原语义逐字节不变
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.id != targetNode.id) {
                node
            } else {
                node.copy(
                    messages = node.messages + editedMessage,
                    selectIndex = node.messages.size
                )
            }
        }

        // 编辑区域内的消息后，检查点由 activeCompression 的指纹校验自动失效（无需显式处理）
        saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid
    ): Conversation {
        // 分叉复制的是激活路径前缀：稀疏窗口只有尾巴，必须全量补齐，否则新会话丢历史。
        if (getConversationFlow(conversationId).value.isSparse) hydrateAll(conversationId)
        val currentConversation = getConversationFlow(conversationId).value
        // 分叉复制的是**激活路径前缀**（树形分支 P1：列表序 = 创建序 ≠ 路径序，
        // 用列表前缀会把 off-path 兄弟子树也带进新会话）
        val path = currentConversation.pathNodes()
        val targetNodeIndex = path.indexOfFirst { node ->
            node.messages.any { it.id == messageId }
        }
        if (targetNodeIndex == -1) {
            throw NotFoundException("Message not found")
        }

        val copiedNodes = path
            .subList(0, targetNodeIndex + 1)
            .map { node ->
                node.copy(
                    id = Uuid.random(),
                    // 新会话是独立线性链：旧父 id 在新会话中不存在（悬空），清空后
                    // 由 healMissingParents 按序补链（与迁移/导入同口径）
                    parentId = null,
                    messages = node.messages.map { message ->
                        message.copy(
                            parts = message.parts.map { part ->
                                part.copyWithForkedFileUrl()
                            }
                        )
                    }
                )
            }

        // 标题避让：取该助手下已有会话的标题集合，让分叉标题拿到第一个空出的序号。
        // 注意作用域是**助手**而非「所有会话」——分叉不改变 assistantId，同助手内唯一即可
        // （与上游 458c16df 同口径）。
        val existingTitles = conversationRepo.getTitlesOfAssistant(currentConversation.assistantId)
        val forkConversation = createForkConversation(currentConversation, copiedNodes, existingTitles)

        saveConversation(forkConversation.id, forkConversation)
        return forkConversation
    }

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
    suspend fun forkConversationFromCompressionWindow(conversationId: Uuid): Conversation? {
        // 稀疏会话的路径只有尾巴，边界下标/累计条数都算不出来——先补齐整条路径再分叉。
        if (getConversationFlow(conversationId).value.isSparse) hydrateAll(conversationId)
        val source = getConversationFlow(conversationId).value
        val window = source.compressionWindow() ?: return null
        val summary = source.displayCompression() ?: return null
        val path = source.pathNodes()
        if (window.boundaryIndex !in path.indices) return null
        val tail = path.drop(window.boundaryIndex + 1)
        if (tail.isEmpty()) return null

        val tailMessages = tail.map { it.currentMessage }
        val checkpointMessage = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text(
                    buildCompactionCheckpointText(compactionCheckpointBody(summary.content)) +
                        taskAnchorSuffix(tailMessages)
                )
            ),
            isSynthetic = true,
            isContextCheckpoint = true,
        )
        val checkpointNode = MessageNode(messages = listOf(checkpointMessage))

        val copiedTail = mutableListOf<MessageNode>()
        var parentId = checkpointNode.id
        tail.forEach { node ->
            val copied = node.copy(
                id = Uuid.random(),
                parentId = parentId,
                messages = node.messages.map { message ->
                    message.copy(parts = message.parts.map { it.copyWithForkedFileUrl() })
                },
            )
            copiedTail += copied
            parentId = copied.id
        }

        val existingTitles = conversationRepo.getTitlesOfAssistant(source.assistantId)
        val base = createForkConversation(source, listOf(checkpointNode) + copiedTail, existingTitles)
            .copy(
                activeLeafNodeId = copiedTail.last().id,
                upstreamConfig = source.upstreamConfig,
                customSystemPrompt = source.customSystemPrompt,
                modeInjectionIds = source.modeInjectionIds,
                lorebookIds = source.lorebookIds,
                workspaceCwd = source.workspaceCwd,
                folderId = source.folderId,
                goal = source.goal,
                memoryDisabled = source.memoryDisabled,
                frozenAnchors = source.frozenAnchors,
                frozenFileAnchors = source.frozenFileAnchors,
                exportDisplayConfig = source.exportDisplayConfig,
                exportDisplayOverrides = source.exportDisplayOverrides.filterKeys { key ->
                    copiedTail.any { node -> node.messages.any { it.id.toString() == key } }
                },
                lastMessageAt = tailMessages.lastOrNull()?.let {
                    Instant.ofEpochMilli(
                        it.createdAt.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
                    )
                },
            )

        saveConversation(base.id, base)

        // 摘要随检查点节点迁移：boundary 指向根检查点节点并重算区域指纹，
        // 折叠行才能继续显示原累计条数（见 Conversation.displayCompression）。
        val carriedCount = summary.messageCount.takeIf { it > 0 }
            ?: path.take(window.boundaryIndex).count { !it.currentMessage.isContextCheckpoint }
        val checkpoint = CompressionSummary(
            conversationId = base.id,
            content = compactionCheckpointBody(summary.content),
            messageCount = carriedCount,
            boundaryNodeId = checkpointNode.id.toString(),
            createdAt = Instant.now(),
            areaFingerprint = base.areaFingerprintFor(0),
        )
        val saved = conversationRepo.addCompressionCheckpoint(checkpoint)
        val fork = base.copy(compressionSummaries = listOf(saved))
        updateConversation(fork.id, fork)
        return fork
    }

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        val currentConversation = conversationWithFullNodesIfNeeded(conversationId) { conversation ->
            conversation.messageNodes.any { it.id == nodeId }
        }
        val targetNode = currentConversation.messageNodes.firstOrNull { it.id == nodeId }
            ?: throw NotFoundException("Message node not found")

        if (selectIndex !in targetNode.messages.indices) {
            throw BadRequestException("Invalid selectIndex")
        }

        if (targetNode.selectIndex == selectIndex) {
            return
        }

        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.id == nodeId) {
                node.copy(selectIndex = selectIndex)
            } else {
                node
            }
        }

        saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
        workspaceNoticeInbox.request()
    }

    /**
     * 分支切换（时间线切换，树形分支 P1 设计稿 §五.1/§7.2）：把激活叶子切到 [nodeId]
     * 子树的「最近更新叶子」（沿后代消息 createdAt 取 max，无额外状态）——整条下游随之换新。
     * 候选选择仍走 [selectMessageNode]（selectIndex，同一节点内）。
     */
    suspend fun switchMessageBranch(
        conversationId: Uuid,
        nodeId: Uuid,
    ) {
        // 分支切换要算「子树最近更新叶子」，必须看到完整子树。稀疏会话先判断目标子树是否
        // 整体在内存窗口内（如点击窗口内节点）：在就直接用内存树，避免无谓的全量载入。
        val state = getConversationFlow(conversationId).value
        if (state.isSparse && !state.isSubtreeFullyLoaded(nodeId)) hydrateAll(conversationId)
        val currentConversation = getConversationFlow(conversationId).value
        val node = currentConversation.messageNodes.firstOrNull { it.id == nodeId }
            ?: throw NotFoundException("Message node not found")

        val leafId = currentConversation.messageNodes.latestLeafIdOfSubtree(node.id) ?: node.id
        if (currentConversation.activeLeafNodeId == leafId) {
            return
        }

        saveConversation(conversationId, currentConversation.copy(activeLeafNodeId = leafId))
        workspaceNoticeInbox.request()
    }

    /**
     * 树内分叉（树形分支 P2，设计稿 §7.3/§四.2）：在 [messageId] 所在节点处**开新时间线**。
     * 变换见 [Conversation.withBranchForkAt]（可单测）；零文件拷贝，区别于
     * [forkConversationAtMessage] 的整会话复制。
     */
    suspend fun forkBranchAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
    ) {
        // 树内分叉要落兄弟节点并切叶子：稀疏窗口先补齐（父链/叶子推进依赖完整树元数据）。
        if (getConversationFlow(conversationId).value.isSparse) hydrateAll(conversationId)
        val currentConversation = getConversationFlow(conversationId).value
        val updated = currentConversation.withBranchForkAt(messageId)
        if (updated !== currentConversation) {
            saveConversation(conversationId, updated)
            workspaceNoticeInbox.request()
        }
    }

    /**
     * 剪枝指定节点及整个子树（树形分支 P2，设计稿 §7.3 树视图入口）：节点内全部候选一并移除，
     * 激活叶子在子树内时由 [pruneSubtree] 收回。破坏性——UI 层负责确认弹窗。
     */
    suspend fun deleteNodeSubtree(
        conversationId: Uuid,
        nodeId: Uuid,
    ) {
        // 剪枝必须看到整棵子树，否则会漏删未加载的后代（库中孤儿，不可逆）。
        if (getConversationFlow(conversationId).value.isSparse) hydrateAll(conversationId)
        val currentConversation = getConversationFlow(conversationId).value
        val updated = currentConversation.pruneSubtree(nodeId) ?: return
        saveConversation(conversationId, updated)
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        // 删除走「删候选 → 候选空则剪枝子树」，与剪枝同款：稀疏窗口先补齐整棵树。
        if (getConversationFlow(conversationId).value.isSparse) hydrateAll(conversationId)
        val currentConversation = getConversationFlow(conversationId).value
        val updatedConversation = buildConversationAfterMessageDelete(currentConversation, messageId)

        if (updatedConversation == null) {
            if (failIfMissing) {
                throw NotFoundException("Message not found")
            }
            return
        }

        // 删除区域内的消息后，检查点由 activeCompression 的指纹校验自动失效（无需显式处理）
        saveConversation(conversationId, updatedConversation)
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    /**
     * 消息删除（树形分支 P1，设计稿 §四.2 删除语义）：
     * - 节点还有其它候选 → 只删该候选（selectIndex 夹取）；
     * - 候选删空 → **剪枝子树**（该节点 + 全部后代移除，破坏性——UI 层负责确认）。
     *   激活叶子在子树内时由 [pruneSubtree] 收回（父节点/剩余森林最新叶）。
     */
    private fun buildConversationAfterMessageDelete(
        conversation: Conversation,
        messageId: Uuid,
    ): Conversation? {
        val targetNode = conversation.messageNodes.firstOrNull { node ->
            node.messages.any { it.id == messageId }
        } ?: return null

        val nextMessages = targetNode.messages.filterNot { it.id == messageId }
        if (nextMessages.isNotEmpty()) {
            val nextSelectIndex = targetNode.selectIndex.coerceAtMost(nextMessages.lastIndex)
            return conversation.copy(
                messageNodes = conversation.messageNodes.map { node ->
                    if (node.id == targetNode.id) {
                        node.copy(messages = nextMessages, selectIndex = nextSelectIndex)
                    } else {
                        node
                    }
                }
            )
        }

        return conversation.pruneSubtree(targetNode.id)
    }

    private fun UIMessagePart.copyWithForkedFileUrl(): UIMessagePart {
        fun copyLocalFileIfNeeded(url: String): String {
            if (!url.startsWith("file:")) return url
            val copied = filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()
            return copied?.toString() ?: url
        }

        return when (this) {
            is UIMessagePart.Image -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Document -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Video -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Audio -> copy(url = copyLocalFileIfNeeded(url))
            else -> this
        }
    }

    fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        val currentConversation = getConversationFlow(conversationId).value
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.messages.any { it.id == messageId }) {
                val updatedMessages = node.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(translation = null)
                    } else {
                        msg
                    }
                }
                node.copy(messages = updatedMessages)
            } else {
                node
            }
        }

        updateConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    /**
     * #1929 编辑思考过程：按 messageId + Reasoning part 的创建时刻**原地**替换推理文本。
     *
     * 刻意**不复用** [editMessage]——它有三个对「只改推理」而言错误的副作用：新建分支、
     * 跑 USER 作用域预处理（正则）、按 [MAX_USER_INPUT_CHARS] 截断（助手长推理会被悄悄剪短）。
     * 这里（照 `updateTranslationField` 模板）：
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
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val settings = settingsStore.settingsFlow.first()
        val assistant = settings.getAssistantById(currentConversation.assistantId)
            ?: settings.getCurrentAssistant()
        val effectiveReasoningText = if (currentConversation.groupChat != null) {
            reasoningText
        } else {
            applyEditReasoningRegex(
                reasoningText = reasoningText,
                assistant = assistant,
                macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
                promptPresets = settings.promptPresets,
            )
        }
        val updatedNodes = updateMessageReasoningInNodes(
            nodes = currentConversation.messageNodes,
            messageId = messageId,
            reasoningCreatedAt = reasoningCreatedAt,
            reasoningText = effectiveReasoningText,
        ) ?: return
        updateConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
        saveConversation(conversationId, getConversationFlow(conversationId).value)
    }

    /**
     * 收掉「被打断的那一轮」起的后台任务（挂点见 `ConversationSession.onTurnCancelled`）。
     *
     * **为什么必须收**：`workspace_run_background` 的契约是「比一轮对话活得久」，所以它没有
     * 命令级超时；本轮被取消后模型再也拿不到它的输出、也不会再轮询，进程却在设备上继续跑
     * （吃 CPU/网络、继续写文件），最长要等 30 分钟时长看门狗才停。取消的语义是「这一轮停」，
     * 本轮起的进程属于这一轮，就该一起停。
     *
     * **只按 owner 收**：更早轮次起的任务（已经写进对话、模型还在 `workspace_task_status`
     * 轮询的）不受影响——那正是后台任务存在的意义。归属在任务启动那一刻记下，因此也覆盖
     * 「进程已启动、工具结果还没回填就被取消」这个靠 taskId 覆盖不到的窗口。
     */
    private fun killBackgroundTasksOfCancelledTurn(owner: String) {
        workspaceNoticeInbox.suppress(owner)
        // 回调层仍传 wire 字符串（ConversationSession 还承载 forced turn owner 的历史格式），
        // 到控制面边界才还原成 ExecutionScope；解析失败=无归属，宁可不动手。
        val scope = app.androidrik.workspace.ExecutionScope.parse(owner) ?: return
        appScope.launch {
            runCatching { workspaceRepository.killBackgroundTasksByScope(scope) }
                .onSuccess { count ->
                    if (count > 0) {
                        Log.i(TAG, "cancelled turn killed $count background task(s) of ${scope.wire}")
                    }
                }
                .onFailure { Logging.log(TAG, "killBackgroundTasksOfCancelledTurn failed: $it") }
        }
    }

    /**
     * 最后一个节点里是否还有待审批工具（= 本轮停在审批上、且**没有活跃生成协程**）。
     *
     * 口径与 [finishInterruptedPendingTools] 一致（待审批工具总是挂在最后一步的回填上）。
     * 只服务 [stopGeneration] 的一个判断：这种状态下取消 Job 是空操作，本轮起的后台任务
     * 只能靠这条分支收掉。
     */
    private fun hasPendingToolApproval(conversationId: Uuid): Boolean =
        getConversationFlow(conversationId).value.messageNodes.lastOrNull()
            ?.currentMessage?.parts?.any { it is UIMessagePart.Tool && it.isPending } == true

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
        session.groupReplyRound = null
        val activeDiscussion = session.groupDiscussionSession
        session.groupDiscussionSession = null
        if (activeDiscussion != null && !activeDiscussion.finished) {
            activeDiscussion.ledger.pauseClock()
            activeDiscussion.finished = true
            session.groupDiscussionState.value = activeDiscussion.snapshot(
                phase = GroupDiscussionPhase.FINISHED,
                active = false,
                speakerName = null,
                stopReason = GroupDiscussionStopReason.USER_STOPPED,
                stopDetail = GroupDiscussionStopReason.USER_STOPPED.label,
            )
        }
        session.phoneUseTurnBudget.closeDisplay()
        // 「停在工具审批上」也是被打断的一轮，但它**没有活跃 Job**（等用户决定时生成协程已经
        // 正常结束）⇒ 取消回调不会触发。这个状态要在收尾之前判定，收尾之后就看不到了。
        val stoppedRoot = session.externalNoticeRootScope ?: session.backgroundTaskOwner
        val stoppedOwner = session.backgroundTaskOwner
        workspaceNoticeInbox.suppress(stoppedRoot)
        val awaitingApproval = hasPendingToolApproval(conversationId)
        var retainedRuns = emptyList<String>()
        val jobs = synchronized(session) {
            // 停止 = 用户介入，队列有意暂停（「继续发送」按钮兜底）。此前这个暂停靠
            // onGenerationFinished 的取消路径「顺便」实现；那里改为不因取消暂停后
            // （同上游 281c9525a），必须在这里显式补上，否则停止后队列会继续自动派发。
            session.messageQueue.pause()
            if (preserveTasks) retainedRuns = taskHandoffs.retain(stoppedOwner)
            session.cancelJobs(preserveTasks)
        }
        workspaceNoticeInbox.suppressAndPersist(stoppedRoot)
        if (jobs.isNotEmpty()) {
            jobs.forEach { it.join() }
        }
        val retainedShellTasks = if (preserveTasks) {
            database.agentRunDao().retainScopeRuns(stoppedOwner)
            val tasks = app.androidrik.workspace.ExecutionScope.parse(stoppedOwner)?.let {
                workspaceRepository.retainBackgroundTaskNotices(it)
            }.orEmpty()
            noticeRequests.trySend(Unit)
            tasks
        } else emptyList()
        // 已完成、但没送达 collect 端的工具结果（见 GenerationHandler 的 `onMessagesCommitted`）：
        // 回填走的是 `emit` → flow/flowOn 的 channel → collect 端，而这三段都在被取消的
        // 生成 job 里 ⇒ 取消那一下正在回填的那一份结果会从内存态里消失。
        // 这里在**取消之后、落库之前**把快照里**已完成的结果**补进内存态（只补 output，
        // 不覆盖正文——快照与内存态可能各有胜负，见 withRestoredToolOutputs）；
        // 不补的话下面 persistStoppedGeneration 落库的就是缺了最后一个工具结果的旧内容。
        val pendingCommit = session.lastCommittedMessages.value
        session.lastCommittedMessages.value = null
        pendingCommit?.let { committed ->
            val current = getConversationFlow(conversationId).value
            val restored = current.withRestoredToolOutputs(committed)
            if (restored !== current) updateConversation(conversationId, restored)
        }
        restoreInterruptedStream(session)
        // 注意：不因 jobs 为空而早退——生成可能刚结束而收尾保存尚未落库，
        // 此时同样需要下面的持久化（见 persistStoppedGeneration 的说明）。
        val receiptedEvents = app.androidrik.rikkahub.data.task.selectedWorkspaceCompletionEvents(
            getConversationFlow(conversationId).value.currentMessages)
        if (preserveTasks) {
            val receiptedRuns = app.androidrik.rikkahub.data.task.selectedSubagentRunIds(
                getConversationFlow(conversationId).value.currentMessages)
            retainedRuns = (retainedRuns + database.agentRunDao().observeRunsByScope(stoppedOwner).first()
                .filter { it.deliveryMode in setOf(AgentRunEntity.DELIVERY_MODE_NOTICE,
                    AgentRunEntity.DELIVERY_MODE_HANDOFF, AgentRunEntity.DELIVERY_MODE_RESUME) }
                .map { it.id }).distinct().filter { it !in receiptedRuns }
        }
        finishInterruptedPendingTools(conversationId, reason, retainedRuns,
            retainedShellTasks.filter { it.noticeEventId !in receiptedEvents })
        // 审批中被放弃的这一轮同样收掉它起的后台任务（有活跃 Job 时取消回调已经收过了，
        // 这里只补「没有 Job 可取消」的那条路径；两次都调也安全——killByOwner 幂等）。
        if (!preserveTasks && jobs.isEmpty() && awaitingApproval) {
            killBackgroundTasksOfCancelledTurn(session.backgroundTaskOwner)
        }
        // 用户主动停止：把**已生成的部分**落库（吸收上游 4a3eefc1 的 finishGeneration 语义）。
        //
        // 为什么必需：流式内容只走 updateConversation（**纯内存**），落库点只有两处——
        // onSuccess（正常完成）与 GenerationPartialFailureException（#1812，重试耗尽且配置门控）。
        // 取消走的是 onFailure，拿到的 CancellationException 被 addError 直接 return，
        // 于是**没有任何写库**；而 session 在离开页面 5s 后即被回收，
        // 再次打开时 initializeConversation 会无条件用 DB 覆盖内存 ⇒ 半截内容静默消失。
        //
        // 真机复现（2026-09-20）：生成中途停止，内存里是新的半截内容（屏幕可见），
        // DB 仍是上一次的旧内容；退到桌面再进入，界面回到旧内容。
        // 修复后同一操作：DB 里 node 1 的候选数 1→2、select_index 指向新候选，内容保留。
        //
        // 必须放在 finishInterruptedPendingTools 之后：那一步把 pending 工具标记为「已取消」，
        // 若先落库会把未执行工具原样持久化。
        if (persistStoppedContent) persistStoppedGeneration(conversationId, preserveTasks)
    }

    /**
     * 把当前内存态落库。
     *
     * `NonCancellable`：调用方（UI / undo / web）的 scope 可能同时被取消，
     * 不能因「取消在飞」把这次写入一并丢掉——那正是本方法要修的问题。
     */
    /**
     * 给「被打断的那条消息」追加可见提示（见 [appendInterruptionNotice]）。
     *
     * **替换选中分支而不再追加一条消息**：`MessageNode.messages` 是**同节点的多个候选分支**
     * （重新生成产生），push 一条新消息会凭空多出一个分支；正确做法是把 `selectIndex` 指向的
     * 那条原地替换成「原文 + 提示」。
     */
    private fun messageNodesWithInterruptionNotice(
        nodes: List<MessageNode>,
        preserveTasks: Boolean = false,
        targetMessageId: Uuid? = null,
    ): List<MessageNode> {
        val lastIndex = if (targetMessageId == null) nodes.lastIndex
            else nodes.indexOfFirst { it.currentMessage.id == targetMessageId }
        if (lastIndex < 0) return nodes
        val node = nodes[lastIndex]
        val selected = node.messages.getOrNull(node.selectIndex) ?: return nodes
        val (updated, appended) = listOf(selected)
            .appendInterruptionNotice(if (preserveTasks) "本轮已让路，已启动的子代理和后台任务继续运行，结果稍后送达。"
                else context.getString(R.string.chat_generation_interrupted_notice))
        if (!appended) return nodes
        val newMessages = node.messages.toMutableList().also { it[node.selectIndex] = updated.first() }
        return nodes.toMutableList().also { it[lastIndex] = node.copy(messages = newMessages) }
    }

    private fun restoreInterruptedStream(session: ConversationSession) {
        session.interruptedStreamMessages.value?.let { interrupted ->
            updateConversation(session.id, session.state.value.applyGenerationChunk(
                GenerationChunk.Messages(interrupted, isDelta = true),
            ))
            session.interruptedStreamMessages.value = null
        }
    }

    private suspend fun persistStoppedGeneration(conversationId: Uuid, preserveTasks: Boolean = false) {
        val conversation = getConversationFlow(conversationId).value
        withContext(NonCancellable) {
            runCatching {
                // 收尾未结束的推理块（与正常完成的 onCompletion 一致）：用户停止时推理块常常
                // 还带 finishedAt=null，落库后重进会话，思考卡片会按「进行中」渲染并在一条
                // 已死的消息上永远走计时器（每 50ms 自增）。
                // 生成被打断：给半截回复追加**可见**提示（幂等）——否则回看时那段戛然而止的
                // 回复看起来就像「卡住了」，用户无从判断是模型抽风、网络断了还是自己点了停止。
                // 提示带 uiNotice 元数据 ⇒ 发请求前会被过滤掉，不污染模型上下文。
                val withNotice = if (conversation.groupChat == null) {
                    messageNodesWithInterruptionNotice(conversation.messageNodes, preserveTasks)
                } else {
                    conversation.groupInterruptionTarget(sessions[conversationId]?.replyMessageId?.value)
                        ?.let { messageNodesWithInterruptionNotice(conversation.messageNodes, preserveTasks, it) }
                        ?: conversation.messageNodes
                }
                saveConversation(
                    conversationId,
                    conversation.copy(
                        messageNodes = withNotice.map { node ->
                            node.copy(messages = node.messages.map {
                                filesManager.convertBase64ImagePartToLocalFile(it.finishReasoning())
                            })
                        },
                    ),
                )
            }.onFailure { Logging.log(TAG, "persistStoppedGeneration failed: $it") }
        }
    }
}

/**
 * 把「回填快照」里**已完成**的工具结果并回当前会话——**只补 `output`，绝不覆盖正文**。
 *
 * 这是取消安全落点的消费端（`stopGeneration` 用）：工具结果回填后本来要靠 `emit` →
 * `flow`/`flowOn` 的 channel → collect 端才进内存态，而生成协程被取消时这条链必断
 * ⇒「工具已算完、随即被取消」的那一份结果会消失。停止路径用本函数把它补回来。
 *
 * 为什么是「只补」而不是整份替换（`updateCurrentMessages`）：快照可能与内存态**各有胜负**——
 * 快照有最新回填的工具结果，内存里可能有快照之后才收到的流式正文。整份替换会拿旧正文盖掉
 * 新正文（另一种丢内容）；按消息 ID 和工具序号只补「当前还没执行、快照里已完成」的那些，
 * 两个方向都不会丢：
 * - 当前已执行的工具：一律保留当前值（当前更新）；
 * - 当前未执行、快照已执行：补上快照的结果（这正是要救的那份）；
 * - 正文/推理等其它 part：一个字都不动。
 *
 * 无可补时返回**同一个实例**（`===` 可判「没变化」，调用方据此跳过写回）。**纯函数**，便于单测。
 */
internal fun Conversation.withRestoredToolOutputs(committed: List<UIMessage>): Conversation {
    val snapshots = committed.associateBy { it.id }
    if (snapshots.isEmpty()) return this

    var changed = false
    val restoredNodes = messageNodes.map { node ->
        var nodeChanged = false
        val messages = node.messages.map messageLoop@{ message ->
            if (message.parts.none { it is UIMessagePart.Tool && !it.isExecuted }) return@messageLoop message
            // 正文/思考的视觉转换可能改变绝对下标。计入所有工具（包括未执行的），不跨消息补位。
            val tools = snapshots[message.id]?.getTools() ?: return@messageLoop message
            var ordinal = 0
            var messageChanged = false
            val parts = message.parts.map partLoop@{ part ->
                if (part !is UIMessagePart.Tool) return@partLoop part
                val result = tools.getOrNull(ordinal++)
                if (part.isExecuted || result == null || !result.isExecuted ||
                    result.toolCallId != part.toolCallId || result.toolName != part.toolName || result.input != part.input
                ) return@partLoop part
                messageChanged = true
                result
            }
            if (messageChanged) {
                nodeChanged = true
                message.copy(parts = parts)
            } else {
                message
            }
        }
        if (nodeChanged) {
            changed = true
            node.copy(messages = messages)
        } else {
            node
        }
    }
    return if (changed) copy(messageNodes = restoredNodes) else this
}

/**
 * 将待消费的轮中引导队列项转为正式（非合成）USER [UIMessage] 并追加到当前消息链尾部。
 * 纯函数，便于单测验证节点拓扑与消息语义。
 */
internal fun appendMidTurnSteeringMessages(
    live: List<UIMessage>,
    steering: List<QueuedMessage>,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = buildActionRegexMacroResolver(assistant, userNickname = ""),
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessage> {
    if (steering.isEmpty()) return live
    val steeringMessages = steering.map { queued ->
        UIMessage(
            role = MessageRole.USER,
            parts = preprocessUserInputParts(
                parts = queued.parts,
                assistant = assistant,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ),
            annotations = queued.annotations.toList(),
        )
    }
    return live + steeringMessages
}

/** Apply submission-time USER transforms once, for both ordinary and steering messages. */
internal fun preprocessUserInputParts(
    parts: List<UIMessagePart>,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = buildActionRegexMacroResolver(assistant, userNickname = ""),
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessagePart> =
    parts.map { part ->
        if (part is UIMessagePart.Text) part.copy(
            text = part.text.runAssistantRegexes(
                assistant = assistant,
                placement = RegexPlacement.USER_INPUT,
                isMarkdown = false,
                isPrompt = false,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ).take(MAX_USER_INPUT_CHARS)
        ) else part
    }

/** Apply edit-time (`runOnEdit = true`) regex transforms for USER or ASSISTANT messages. */
internal fun preprocessEditedMessageParts(
    parts: List<UIMessagePart>,
    role: MessageRole,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessagePart> = when (role) {
    MessageRole.USER -> parts.map { part ->
        if (part is UIMessagePart.Text) part.copy(
            text = part.text.runAssistantRegexes(
                assistant = assistant,
                placement = RegexPlacement.USER_INPUT,
                isMarkdown = false,
                isPrompt = false,
                isEdit = true,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ).take(MAX_USER_INPUT_CHARS)
        ) else part
    }

    MessageRole.ASSISTANT -> parts.map { part ->
        when (part) {
            is UIMessagePart.Text -> part.copy(
                text = replaceRegexesGuarded(part.text) {
                    it.runAssistantRegexes(
                        assistant = assistant,
                        placement = RegexPlacement.AI_OUTPUT,
                        isMarkdown = false,
                        isPrompt = false,
                        isEdit = true,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                }
            )

            is UIMessagePart.Reasoning -> part.copy(
                reasoning = replaceRegexesGuarded(part.reasoning) {
                    it.runAssistantRegexes(
                        assistant = assistant,
                        placement = RegexPlacement.REASONING,
                        isMarkdown = false,
                        isPrompt = false,
                        isEdit = true,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                }
            )

            else -> part
        }
    }

    else -> parts
}

internal fun applyEditReasoningRegex(
    reasoningText: String,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
): String = replaceRegexesGuarded(reasoningText) {
    it.runAssistantRegexes(
        assistant = assistant,
        placement = RegexPlacement.REASONING,
        isMarkdown = false,
        isPrompt = false,
        isEdit = true,
        macroResolver = macroResolver,
        promptPresets = promptPresets,
    )
}
