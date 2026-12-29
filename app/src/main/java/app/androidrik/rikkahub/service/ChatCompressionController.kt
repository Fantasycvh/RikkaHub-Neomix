package app.androidrik.rikkahub.service

import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.ai.ui.messagesForAuxGeneration
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_RETAIN_RATIO
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_TARGET_TOKENS
import app.androidrik.rikkahub.data.ai.compression.CompressionPlan
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionProgressStage
import app.androidrik.rikkahub.data.ai.compression.CompressionSavings
import app.androidrik.rikkahub.data.ai.compression.SignedToolKind
import app.androidrik.rikkahub.data.ai.compression.ThinkingContextLockedException
import app.androidrik.rikkahub.data.ai.compression.editGroupSummary
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.ai.compression.groupSummaryBody
import app.androidrik.rikkahub.data.ai.compression.pendingSignedToolKind
import app.androidrik.rikkahub.data.ai.compression.shouldAutoCompress
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.datastore.resolveCompressionModel
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.repository.PrefixPruneResult
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateWindowTokens
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface CompressionStrings {
    val compressErrorTitle: String
    val compressing: String get() = "正在压缩上下文…"
    fun compressRetrying(attempt: Int, maxRetries: Int, reason: String?): String =
        "压缩请求中断，正在重试 ($attempt/$maxRetries)${reason?.let { "：$it" }.orEmpty()}".take(140)
    val notEnoughMessages: String
    val notEnoughMessagesKeepRecent: String
    val thinkingContextLockedAnthropic: String
    val thinkingContextLockedGemini: String
}

internal interface CompressionCheckpointPersistence {
    suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary
    suspend fun trimCompressionCheckpoints(conversationId: Uuid)
    suspend fun pruneCompressedPrefix(
        conversationId: Uuid,
        boundaryNodeId: Uuid,
        activeLeafNodeId: Uuid?,
        nodeBodies: List<MessageNode>,
    ): PrefixPruneResult?
    suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String): Boolean
    suspend fun deleteCompressionCheckpoint(summaryId: Long): Boolean
}

/**
 * 上下文压缩控制器（第四轮 P10b 从 [ChatService] 拆出）：
 * 统一维护会话压缩互斥锁、预压缩与手动后台任务状态、窗口规划及检查点提交/编辑/撤回时序。
 */
internal class ChatCompressionController(
    private val appScope: CoroutineScope,
    private val awaitSettings: suspend () -> Settings,
    private val latestSettings: suspend () -> Settings,
    private val conversations: ChatSessionStore,
    private val checkpoints: CompressionCheckpointPersistence,
    private val summaryRunner: CompressionSummaryRunner,
    private val errorReporter: ChatErrorReporter,
    private val strings: CompressionStrings,
    private val notifyNoticeDelivery: () -> Unit,
    private val forkFromCompressionWindow: suspend (Uuid) -> Conversation?,
    private val onManualCompressionFinished: (Uuid) -> Unit,
    private val manualCompressRegistry: ManualCompressionRegistry,
    private val logInfo: (String) -> Unit = {},
    private val logWarn: (String, Throwable?) -> Unit = { _, _ -> },
    private val logError: (String, Throwable) -> Unit = { _, _ -> },
) {
    /** 每会话的后台预压缩任务（自动压缩提前化；与发送路径的自动压缩串行） */
    private val preCompressJobs = ConcurrentHashMap<Uuid, Job>()

    /** 手动压缩的阶段进度（按会话 id 映射；聊天页提示条据此渲染，§4.2） */
    val compressionStates: StateFlow<Map<Uuid, CompressionProgress>> = manualCompressRegistry.states

    /** 手动压缩的一次性事件（完成 toast / fork 结果 / 失败兜底） */
    private val _compressionEvents = MutableSharedFlow<CompressionEvent>(extraBufferCapacity = 8)
    val compressionEvents: SharedFlow<CompressionEvent> = _compressionEvents.asSharedFlow()

    /** 同一会话的压缩串行化：后台预压缩与手动/自动压缩不会并发改写检查点 */
    private val compressionMutexes = ConcurrentHashMap<Uuid, Mutex>()

    fun isManualCompressionActive(conversationId: Uuid): Boolean =
        manualCompressRegistry.isActive(conversationId)

    private fun lockedException(kind: SignedToolKind): ThinkingContextLockedException =
        ThinkingContextLockedException(
            code = kind.code,
            message = when (kind) {
                SignedToolKind.ANTHROPIC -> strings.thinkingContextLockedAnthropic
                SignedToolKind.GEMINI -> strings.thinkingContextLockedGemini
            },
        )

    suspend fun cancelAndJoinPreCompress(conversationId: Uuid) {
        val preCompress = preCompressJobs.remove(conversationId)
        preCompress?.cancel()
        preCompress?.join()
    }

    /**
     * 压缩切分公共段（#2294）：[previewCompressionPlan]（预览）与 [compressToCheckpoint]（执行）
     * 共用同一段代码——预览与执行的切分一致性由「同一确定性函数」保证。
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
        if (conversations.sessionOrNull(conversationId)?.state?.value?.isSparse == true) {
            conversations.hydrateAll(conversationId)
        }
        return withContext(Dispatchers.IO) {
            val conversation = conversations.currentConversation(conversationId)
            val plan = conversation.compressionPlanForWindow(
                windowTokens = windowTokens,
                retainRatio = retainRatio,
                keepRecentMessages = keepRecentMessages,
                midTurn = midTurn,
                compressAll = compressAll,
            )
            conversation to plan
        }
    }

    /**
     * 手动压缩的范围预览（#2294 主需求）：执行前给用户确认「这次会压掉什么」。
     */
    suspend fun previewCompressionPlan(
        conversationId: Uuid,
        windowTokens: Int,
        retainRatio: Double = COMPRESS_RETAIN_RATIO,
        keepRecentMessages: Int = 0,
    ): CompressionPreview? = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            val (conversation, plan) = planCompressionWindow(
                conversationId = conversationId,
                windowTokens = windowTokens,
                retainRatio = retainRatio,
                keepRecentMessages = keepRecentMessages,
            )
            // 带签名的工具回合未收尾：预览同样禁用并给出锁定原因
            pendingSignedToolKind(conversation.currentMessages)?.let { throw lockedException(it) }
            plan.toCompressionPreview()
        }

    /**
     * 检查点式压缩（design-auto-compaction §4.1 三边界对齐 + §4.4 独立表）。
     */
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
        requestObserver: ProviderRequestObserver? = null,
    ): Result<CompressionSummary?> = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            runCatching {
                val groupCompression = conversations.currentConversation(conversationId).groupChat != null
                if (groupCompression) {
                    require(!midTurn) { "群聊只允许在轮次开始前压缩" }
                    if (!groupRoundStart) {
                        val session = conversations.getOrCreateSession(conversationId)
                        require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) {
                            "请先停止生成并处理待发消息，再压缩本群"
                        }
                    }
                }
                val settings = awaitSettings()
                val model = settings.resolveCompressionModel(followModel)
                    ?: throw IllegalStateException("No model available for compression")
                val provider = model.findProvider(settings.providers)
                    ?: throw IllegalStateException("Provider not found")
                // 中途压缩：先把生成器的权威快照写回内存态，紧接着读回（两步之间无挂起点）。
                if (midTurn && midTurnMessages != null) {
                    conversations.updateConversationState(conversationId) { latest ->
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
                // 带签名的工具回合未收尾：手动/自动路径都在此锁定（自动路径前置跳过，不产生错误卡）
                val guardMessages = midTurnMessages ?: conversation.currentMessages
                pendingSignedToolKind(guardMessages)?.let { kind -> throw lockedException(kind) }
                // 完成报告的「前」值：压缩前的发送窗口占用（与 maybeAutoCompress 触发判断同估算器）
                windowTokensBefore = withContext(Dispatchers.Default) {
                    if (groupCompression) conversation.groupContextBudget(settings, conversation.resolveGroupMember(settings)).inputTokens
                    else conversation.estimateWindowTokens(model)
                }
                if (!plan.shouldCompress) return@runCatching null

                val messagesToCompress = plan.toCompress.map { it.currentMessage }.let {
                    if (groupCompression) it.filter { message -> message.parts.any { part -> part is UIMessagePart.Text && part.text.isNotBlank() } }
                    else it.messagesForAuxGeneration()
                }
                if (messagesToCompress.isEmpty()) return@runCatching null
                onProgress(CompressionProgress(CompressionProgressStage.PREPARING))
                val priorSummary = conversation.displayCompression()?.content.orEmpty()
                // 开始重试压缩时清掉上次常驻失败卡：成功不该留着旧失败，再失败也只留最新一条（上游 26c320077）
                errorReporter.dismissCompressionErrors(conversationId)
                val statusFlow = conversations.sessionOrNull(conversationId)?.processingStatus
                val previousStatus = statusFlow?.value
                val checkpointBody = try {
                    statusFlow?.value = strings.compressing
                    summaryRunner.summarize(
                        CompressionSummaryRequest(
                            conversationId = conversationId,
                            settings = settings,
                            model = model,
                            provider = provider,
                            followModel = followModel,
                            messagesToCompress = messagesToCompress,
                            priorSummary = priorSummary,
                            additionalPrompt = additionalPrompt,
                            targetTokens = targetTokens,
                            midTurn = midTurn,
                            groupCompression = groupCompression,
                            onProgress = onProgress,
                            onRequestFinished = onRequestFinished,
                            requestObserver = requestObserver,
                            onRetry = { attempt, maxRetries, cause ->
                                logWarn("compression retry $attempt/$maxRetries (conv=$conversationId)", cause)
                                statusFlow?.value = strings.compressRetrying(attempt, maxRetries, cause.message)
                            },
                            onReceiving = { statusFlow?.value = strings.compressing },
                        )
                    )
                } finally {
                    if (statusFlow != null && statusFlow.value != previousStatus) {
                        statusFlow.value = previousStatus
                    }
                }

                val boundaryNode = plan.toCompress.lastOrNull() ?: return@runCatching null
                val (boundaryIndex, checkpoint) = conversation.prepareCompressionCheckpoint(
                    conversationId = conversationId,
                    boundaryNode = boundaryNode,
                    content = checkpointBody,
                    batchCount = messagesToCompress.size,
                )

                // 轨迹只追加：落库新检查点（含自增 id），清理更早的检查点行（摘要已合并）
                suspend fun commit(): CompressionSummary {
                    if (groupCompression) {
                        currentCoroutineContext().ensureActive()
                        require(conversations.currentConversation(conversationId).areaFingerprintFor(boundaryIndex) == checkpoint.areaFingerprint) {
                            "群聊历史已变化，未写入过时摘要，请重新压缩"
                        }
                    }
                    var saved = checkpoints.addCompressionCheckpoint(checkpoint)
                    checkpoints.trimCompressionCheckpoints(conversationId)
                    // 阶段 6（默认关）：物理清理被摘要覆盖的前缀节点行与搜索索引。
                    val prune = if (settings.pruneCompressedPrefix && !groupCompression) {
                        checkpoints.pruneCompressedPrefix(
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
                    conversations.updateConversationState(conversationId) { latest ->
                        latest.withCompressionCheckpoint(saved, prune)
                    }
                    return saved
                }
                // 只把毫秒级提交包进 NonCancellable，摘要的网络请求保持可取消。
                currentCoroutineContext().ensureActive()
                val saved = if (midTurn || groupCompression) withContext(NonCancellable) { commit() } else commit()
                notifyNoticeDelivery()
                runCatching {
                    val latest = conversations.currentConversation(conversationId)
                    val afterTokens = withContext(Dispatchers.Default) {
                        if (groupCompression) latest.groupContextBudget(settings, latest.resolveGroupMember(settings)).inputTokens
                        else latest.estimateWindowTokens(model)
                    }
                    CompressionSavings(beforeTokens = windowTokensBefore, afterTokens = afterTokens)
                }.onSuccess { savings ->
                    logInfo(
                        "compression saved ~${savings.savedTokens} tokens " +
                            "(${savings.beforeTokens} → ${savings.afterTokens}, conv=$conversationId)",
                    )
                    onSavings?.invoke(savings)
                }
                saved
            }.onFailure {
                logError("compressToCheckpoint failed for $conversationId", it)
            }
        }

    /**
     * 用户编辑压缩摘要正文（摘要可见可编辑，UI 从折叠行进入）。
     */
    suspend fun updateCompressionSummaryContent(
        conversationId: Uuid,
        summaryId: Long,
        content: String,
    ): Boolean {
        val session = conversations.sessionOrNull(conversationId)
        if (session?.state?.value?.groupChat != null &&
            (session.getJob() != null || session.messageQueue.state.value.messages.isNotEmpty() || manualCompressRegistry.isActive(conversationId))) {
            return false
        }
        val storedContent = if (session?.state?.value?.groupChat != null) {
            val existing = session.state.value.compressionSummaries.firstOrNull { it.id == summaryId } ?: return false
            editGroupSummary(existing.content, groupSummaryBody(content) ?: content)
        } else content
        val updated = checkpoints.updateCompressionCheckpointContent(summaryId, storedContent)
        if (!updated) {
            logWarn("compression summary #$summaryId no longer exists (conv=$conversationId)", null)
            return false
        }
        conversations.updateConversationState(conversationId) { latest ->
            latest.copy(
                compressionSummaries = latest.compressionSummaries.map {
                    if (it.id == summaryId) it.copy(content = storedContent) else it
                }
            )
        }
        logInfo("compression summary #$summaryId edited (conv=$conversationId)")
        return true
    }

    /**
     * 撤回（删除）压缩检查点（「删线即还原」，NMoi D324–D327）。
     */
    suspend fun deleteCompressionCheckpoint(
        conversationId: Uuid,
        summaryId: Long,
    ): Boolean = compressionMutexes
        .getOrPut(conversationId) { Mutex() }
        .withLock {
            val session = conversations.sessionOrNull(conversationId)
            if (session?.isGenerating == true ||
                (session?.state?.value?.groupChat != null && session.messageQueue.state.value.messages.isNotEmpty())) {
                logWarn("deleteCompressionCheckpoint rejected: generation in progress (conv=$conversationId)", null)
                return@withLock false
            }
            val deleted = checkpoints.deleteCompressionCheckpoint(summaryId)
            if (!deleted) {
                logWarn("compression summary #$summaryId no longer exists for deletion (conv=$conversationId)", null)
                return@withLock false
            }
            conversations.updateConversationState(conversationId) { latest ->
                latest.copy(
                    compressionSummaries = latest.compressionSummaries.filterNot { it.id == summaryId },
                )
            }
            if (conversations.sessionOrNull(conversationId)?.state?.value?.isSparse == true) {
                conversations.hydrateAll(conversationId)
            }
            logInfo("compression summary #$summaryId deleted (reverted, conv=$conversationId)")
            true
        }

    /**
     * 自动压缩：占用达到阈值时调用 [compressToCheckpoint]。
     */
    suspend fun maybeAutoCompress(
        conversationId: Uuid,
        settings: Settings,
        model: Model,
    ) {
        if (!settings.autoCompressEnabled) return
        // 后台预压缩正在跑：等它结束再判断，避免同一会话并发两次压缩
        preCompressJobs[conversationId]?.takeIf { it.isActive }?.join()
        val conversation = conversations.currentConversation(conversationId)
        val windowTokens = model.effectiveContextLength(settings)
        val usedTokens = conversation.estimateWindowTokens(model)
        if (!shouldAutoCompress(usedTokens, windowTokens, settings.autoCompressThresholdPercent)) return
        pendingSignedToolKind(conversation.currentMessages)?.let { kind ->
            logInfo("auto compress skipped: signed tool round pending (${kind.code}, conv=$conversationId)")
            return
        }

        logInfo("auto compress triggered: $usedTokens / $windowTokens tokens")
        compressToCheckpoint(
            conversationId = conversationId,
            windowTokens = windowTokens,
            targetTokens = settings.autoCompressTargetTokens,
            retainRatio = settings.autoCompressRetainPercent / 100.0,
            followModel = model,
        ).onFailure { error ->
            logWarn("auto compress failed for $conversationId", error)
            errorReporter.addError(
                error = error,
                conversationId = conversationId,
                title = strings.compressErrorTitle,
                autoDismiss = false,
            )
        }
    }

    /**
     * 自动压缩提前化：本轮正常结束后，若窗口占用已过阈值，立即在后台压缩。
     */
    suspend fun maybePreCompress(conversationId: Uuid) {
        if (conversations.currentConversation(conversationId).groupChat != null) return
        val settings = latestSettings()
        if (!settings.autoCompressEnabled) return
        val session = conversations.sessionOrNull(conversationId) ?: return
        if (settings.pureRequestEnabled &&
            app.androidrik.workspace.ExecutionScope.parse(session.backgroundTaskOwner).scheduledRunId() == null
        ) return
        if (session.isGenerating) return
        if (preCompressJobs[conversationId]?.isActive == true) return

        val conversation = conversations.currentConversation(conversationId)
        val assistant = settings.getAssistantById(conversation.assistantId)
        val model = settings.findModelById(assistant?.chatModelId ?: settings.chatModelId)
            ?: settings.getCurrentChatModel()
            ?: return
        val windowTokens = model.effectiveContextLength(settings)
        val usedTokens = conversation.estimateWindowTokens(model)
        if (!shouldAutoCompress(usedTokens, windowTokens, settings.autoCompressThresholdPercent)) return
        pendingSignedToolKind(conversation.currentMessages)?.let { kind ->
            logInfo("auto pre-compress skipped: signed tool round pending (${kind.code}, conv=$conversationId)")
            return
        }

        logInfo("auto pre-compress triggered: $usedTokens / $windowTokens tokens")
        lateinit var job: Job
        job = appScope.launch(start = CoroutineStart.LAZY) {
            try {
                compressToCheckpoint(
                    conversationId = conversationId,
                    windowTokens = windowTokens,
                    targetTokens = settings.autoCompressTargetTokens,
                    retainRatio = settings.autoCompressRetainPercent / 100.0,
                    followModel = model,
                ).onFailure {
                    logWarn("auto pre-compress failed for $conversationId", it)
                }
            } finally {
                preCompressJobs.remove(conversationId, job)
            }
        }
        preCompressJobs[conversationId] = job
        job.start()
    }

    // ---- 手动压缩后台化（design-manual-compress-background §4.1）----

    /**
     * 发起手动压缩：确认即返回（弹窗关闭），任务在 [appScope] 后台执行。
     */
    fun startManualCompression(params: ManualCompressionParams) {
        val session = conversations.getOrCreateSession(params.conversationId)
        if (session.state.value.groupChat != null &&
            (session.getJob() != null || session.messageQueue.state.value.messages.isNotEmpty())) {
            errorReporter.addError(IllegalStateException("请先停止生成并处理待发消息，再压缩本群"), params.conversationId)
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
        job.invokeOnCompletion { onManualCompressionFinished(params.conversationId) }
        job.start()
    }

    /** 取消后台压缩任务并收起进度状态（提示条取消按钮） */
    fun cancelManualCompression(conversationId: Uuid) {
        manualCompressRegistry.cancel(conversationId)
    }

    fun groupCompressionBlocksHistory(session: ConversationSession): Boolean {
        if (session.state.value.groupChat == null || !manualCompressRegistry.isActive(session.id)) return false
        errorReporter.addError(IllegalStateException("请等待本群压缩完成或先取消压缩"), session.id)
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
            onSavings = { savings ->
                _compressionEvents.tryEmit(CompressionEvent.SavedTokens(params.conversationId, savings))
            },
        )
        result
            .onSuccess { checkpoint ->
                if (checkpoint == null) {
                    val message = if (params.keepRecentMessages > 0) {
                        strings.notEnoughMessagesKeepRecent
                    } else {
                        strings.notEnoughMessages
                    }
                    errorReporter.addError(
                        IllegalStateException(message),
                        conversationId = params.conversationId,
                        title = strings.compressErrorTitle,
                    )
                } else if (params.continueInNewWindow) {
                    val fork = forkFromCompressionWindow(params.conversationId)
                    if (fork != null) {
                        _compressionEvents.tryEmit(CompressionEvent.ForkReady(params.conversationId, fork.id))
                    } else {
                        _compressionEvents.tryEmit(CompressionEvent.ForkFailed(params.conversationId))
                    }
                }
            }
            .onFailure {
                if (it is CancellationException) throw it
                logWarn("manual compress failed for ${params.conversationId}", it)
                errorReporter.addError(
                    error = it,
                    conversationId = params.conversationId,
                    title = strings.compressErrorTitle,
                    autoDismiss = false,
                )
                _compressionEvents.tryEmit(CompressionEvent.Failed(params.conversationId))
            }
    }
}
