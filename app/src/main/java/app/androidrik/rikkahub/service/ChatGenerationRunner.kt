package app.androidrik.rikkahub.service

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.MidTurnCompressionOutcome
import app.androidrik.rikkahub.data.ai.MidTurnCompressionRequest
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.RuleEngine
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import app.androidrik.rikkahub.data.ai.coalesceMessageUpdates
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.withContext

private const val TAG = "ChatService"

/** Only invocation-local state belongs here. The caller owns the Job and handles the result. */
internal class ChatGenerationRunner(
    private val sessionStore: ChatSessionStore,
    private val generationHandler: GenerationHandler,
    private val generationRequestFactory: ChatGenerationRequestFactory,
    private val workspaceNoticeInbox: WorkspaceNoticeInbox,
    private val schedulePhoneUseApprovalTimeout: (Uuid, String) -> Unit,
    private val consumeSteering: suspend (ConversationSession, String, List<UIMessage>) -> List<UIMessage>,
    private val context: Context,
    private val scheduledEvidence: ScheduledMemoryEvidence,
    private val appEventBus: AppEventBus,
    private val errorReporter: ChatErrorReporter,
    private val checkpointGeneratingNode: suspend (Conversation, Uuid) -> Unit,
    private val toolApprovalReviewer: app.androidrik.rikkahub.data.ai.ToolApprovalReviewer? = null,
) {
    suspend fun run(
        session: ConversationSession,
        base: PreparedGenerationBase,
        options: ChatGenerationOptions,
        prepared: PreparedChatGeneration,
        turnCompression: TurnCompression,
        groupRequestObserver: ProviderRequestObserver?,
        attempt: GenerationFailureAttempt? = null,
    ) {
        val conversationId = session.id
        val groupContext = base.groupContext
        val senderName = base.senderName
        val generationTurn = prepared.generationTurn
        // 会话状态与前台编辑共用 Main 串行执行；生成/转换仍由 generateText.flowOn(IO)
        // 承担，检查点另起 IO。不能在 Default 上读旧会话再整对象回写。
        withStreamCheckpoints(checkpointGeneratingNode) { checkpoints ->
            val stream = ChatGenerationStream(
                sessions = sessionStore,
                session = session,
                senderName = senderName,
                syncScheduledMemory = if (prepared.mayNeedScheduledMemorySync) {
                    { messages ->
                        scheduledEvidence.recordScheduledMemorySync(
                            session, messages, prepared.scheduledMemorySyncAvailable, generationTurn,
                        )
                    }
                } else null,
                scheduleCheckpoint = { updated, latest -> checkpoints.schedule(updated, latest) },
                emitUpdate = { appEventBus.tryEmit(it) },
                suppressNotices = workspaceNoticeInbox::suppress,
                reportNotice = { errorReporter.reportGenerationNotice(it, conversationId, session, context) },
            )
            generate(session, base, options, prepared, turnCompression, groupRequestObserver, attempt)
                .coalesceMessageUpdates(onUndelivered = stream::onUndelivered)
                .onCompletion { completionCause ->
                    // 上游取消安全回调已经在 Flow 子协程退出前提交；先合入再清理空候选。
                    sessionStore.restoreInterruptedStream(session)
                    var emptyReply = false
                    val ended = stream.finish {
                        if (groupContext == null || completionCause !is CancellationException) {
                            emptyReply = true
                        }
                    }
                    if (emptyReply) {
                        val recorded = attempt?.failure(
                            completionCause ?: app.androidrik.rikkahub.data.ai.EmptyGenerationResponseException()
                        ) == true
                        errorReporter.addError(
                            IllegalStateException(context.getString(R.string.chat_generation_empty_reply)),
                            conversationId,
                            title = context.getString(R.string.error_title_operation),
                            representedLocally = recorded,
                        )
                    }
                    appEventBus.emit(ended)
                }.collect { chunk ->
                    val chunkStartedAt = SystemClock.elapsedRealtime()
                    try {
                        stream.onChunk(chunk)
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
        }
    }

    private suspend fun generate(
        session: ConversationSession,
        base: PreparedGenerationBase,
        options: ChatGenerationOptions,
        prepared: PreparedChatGeneration,
        turnCompression: TurnCompression,
        groupRequestObserver: ProviderRequestObserver?,
        attempt: GenerationFailureAttempt?,
    ): Flow<GenerationChunk> {
        val conversationId = session.id
        val conversation = prepared.conversation
        val generationOwner = prepared.generationOwner
        val messageRange = options.messageRange
        val groupContext = base.groupContext
        val assistant = base.assistant
        val allowCompression = !assistant.pureRequest && messageRange == null && groupContext == null
        // 与门面的轮前压缩保持一致。重做单条消息时范围固定，含后续的分支可能传 null。
        val midTurnCompress: (suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome)? =
            if (allowCompression) turnCompression::compressMidTurn else null

        return generationHandler.generateText(
            settings = base.settings,
            model = base.model,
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
            // 跨审批累积，并在新一轮用户消息/重新生成时由会话 reset（见 ToolCallLoopGuard）。
            loopGuard = session.toolLoopGuard,
            ruleEngine = if (assistant.pureRequest) RuleEngine() else session.ruleEngine,
            workspaceBudget = session.workspaceTurnBudget,
            // Phone Use 单轮步数：与 workspace 同款挂 session，跨审批续跑累积
            phoneUseBudget = session.phoneUseTurnBudget,
            // goal 连跑（批次 1）：与护栏家族同款挂 session，跨审批续跑累积；
            // 轮末自唤醒与上限判定在 GenerationHandler 的唯一自然出口
            goalRun = session.goalRun.takeUnless { assistant.pureRequest },
            // 思考退化护栏（家族第四员）：同上取 session 上的实例，跨审批续跑累积
            thinkingGuard = session.thinkingGuard,
            // 上下文预算守卫（design-tool-context-gate §6）：无累积状态，调用点直接新建。
            // 自动压缩/条数上限仍是第一道线；本守卫只管工具循环内部增长撞到
            // 「剩余 <4K」的优雅停止（与 B 闸 90% 硬限互补：B 管请求前，C 管执行中）
            contextGuard = prepared.contextGuard,
            // 回写基线必须与激活路径或指定范围对齐，不能把检查点合成消息持久化到历史节点。
            messages = prepared.generationMessages,
            worldBookTimingSession = prepared.worldBookTimingSession,
            // 发送窗口按每一步的实时消息重算，保留刚回填的工具结果。指定范围时由请求工厂传 null。
            compressionWindow = prepared.compressionWindow,
            midTurnCompress = midTurnCompress,
            contextOverflowRecover = if (allowCompression) turnCompression::recoverContextOverflow else null,
            // 压缩成功后检查点边界变了：窗口按会话内存态重算（压缩的提交段是同步写：
            // updateConversationState 已生效，故这里一定拿得到新检查点）。null 时框架保留旧窗口。
            refreshCompressionWindow = if (!allowCompression) {
                null
            } else {
                { sessionStore.currentConversation(conversationId).compressionWindow() }
            },
            assistant = assistant,
            conversationSystemPrompt = conversation.customSystemPrompt,
            permissionMode = prepared.permissionMode,
            conversationModeInjectionIds = conversation.modeInjectionIds,
            conversationLorebookIds = conversation.lorebookIds,
            workspaceCwd = conversation.workspaceCwd,
            // 收尾闸门：随本轮队列项带入（sendQueuedMessage），用户发起的轮次恒为 null
            loopGate = session.turnLoopGate.takeUnless { assistant.pureRequest },
            memoryDisabled = conversation.memoryDisabled,
            frozenAnchorIds = prepared.frozenAnchorIds,
            frozenFileAnchorIds = generationRequestFactory.freezeFileAnchors(assistant, conversation),
            // GenerationHandler logs the actual shared plan; no second selection/tokenization for logs.
            memories = prepared.loadedMemories + prepared.sharedMemory?.entries.orEmpty(),
            sharedMemory = prepared.sharedMemory,
            toolApprovalReviewer = toolApprovalReviewer,
            inputTransformers = prepared.transformerChains.inputTransformers,
            outputTransformers = prepared.transformerChains.outputTransformers,
            // 工具已在请求工厂按原顺序装配并计时。
            tools = prepared.assembledTools,
            maxSteps = prepared.maxSteps,
            initialRecoveryHint = options.initialRecoveryHint,
            consumeStepNotices = if (!assistant.pureRequest && messageRange == null && groupContext == null) {
                { live -> if (session.backgroundTaskOwner == generationOwner) workspaceNoticeInbox.atStep(session, live) else live }
            } else null,
            consumeMidTurnSteering = if (messageRange == null && groupContext == null) {
                { live -> consumeSteering(session, generationOwner, live) }
            } else null,
            // 取消可能阻断 flowOn 的交付。先在生产协程登记快照，供停止和流收尾恢复。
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
            onToolBatchStarted = attempt?.let { current -> { current.toolBatchStarted = true } },
        )
    }
}

/** Scope each writer to one collection. A failed or cancelled flow cannot race its final save. */
internal suspend fun withStreamCheckpoints(
    save: suspend (Conversation, Uuid) -> Unit,
    collect: suspend (StreamCheckpointWriter) -> Unit,
) {
    withContext(Dispatchers.Main.immediate) {
        coroutineScope {
            val checkpoints = StreamCheckpointWriter(this, save)
            try {
                collect(checkpoints)
                checkpoints.join()
            } catch (t: Throwable) {
                withContext(NonCancellable) {
                    checkpoints.cancelAndJoin()
                }
                throw t
            }
        }
    }
}
