package app.androidrik.rikkahub.service

import android.os.SystemClock
import android.util.Log
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.model.buildModeratorPromptMessages
import app.androidrik.rikkahub.data.model.captureParameters
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.pendingToolCalls
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateTokenCount
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ChatService"

internal interface GroupDiscussionSessionAccess {
    fun sessionOrNull(conversationId: Uuid): ConversationSession?
    fun getOrCreateSession(conversationId: Uuid): ConversationSession
    fun currentConversation(conversationId: Uuid): Conversation
}

internal fun interface GroupModeratorCompleter {
    suspend fun complete(
        conversationId: Uuid,
        assistantId: Uuid,
        provider: ProviderSetting,
        model: Model,
        reasoningLevel: ReasoningLevel,
        messages: List<UIMessage>,
        requestObserver: ProviderRequestObserver,
    ): TextGenerationResult
}

internal fun interface GroupMemberTurnExecutor {
    suspend fun completeMemberTurn(
        conversationId: Uuid,
        groupSpeakerId: Uuid?,
        groupParameters: GroupTurnParameters?,
        resumeGroupTools: Boolean,
        groupDecisionAnnotation: UIMessageAnnotation.GroupTurnDecision?,
        groupTurnGuidance: String?,
        groupMaxStepsOverride: Int?,
        groupRequestObserver: ProviderRequestObserver?,
    )
}

internal fun interface GroupRoundCompressor {
    suspend fun compressForGroupRound(
        conversationId: Uuid,
        windowTokens: Int,
        targetTokens: Int,
        retainRatio: Double,
        followModel: Model,
        requestObserver: ProviderRequestObserver?,
    ): Result<CompressionSummary?>
}

/**
 * 群聊发言轮次、主持人路由、轮间上下文裁剪与工具审批续跑协调器（第四轮 P11c 从 [ChatService] 拆出）。
 */
internal class GroupDiscussionCoordinator(
    private val appScope: CoroutineScope,
    private val awaitSettings: suspend () -> Settings,
    private val currentSettings: () -> Settings,
    private val sessions: GroupDiscussionSessionAccess,
    private val isManualCompressionActive: (Uuid) -> Boolean,
    private val compressForGroupRound: GroupRoundCompressor,
    private val completeModerator: GroupModeratorCompleter,
    private val completeMemberTurn: GroupMemberTurnExecutor,
    private val errorReporter: ChatErrorReporter,
    private val onGenerationDone: suspend (Uuid) -> Unit,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    /** Explicit user request without inventing a user message in the transcript. */
    fun requestGroupReply(conversationId: Uuid, speakerId: Uuid) {
        val session = sessions.getOrCreateSession(conversationId)
        synchronized(session) {
            require(session.state.value.groupChat?.members?.any { it.assistantId == speakerId } == true) { "发言者已不在群中" }
            require(session.getJob() == null && session.messageQueue.state.value.messages.isEmpty()) { "请等待当前轮次结束" }
            require(!isManualCompressionActive(conversationId)) { "请等待本群压缩完成" }
            val currentSettingsSnapshot = currentSettings()
            val parameters = if (currentSettingsSnapshot.init) null else requireNotNull(session.state.value.groupChat).captureParameters(currentSettingsSnapshot, speakerId)
            session.beginNewTurn()
            session.messageQueue.resume()
            val job = appScope.launch {
                try {
                    val settings = awaitSettings()
                    val turnParameters = parameters ?: requireNotNull(session.state.value.groupChat).captureParameters(settings, speakerId)
                    prepareGroupRound(conversationId, settings, listOf(turnParameters))
                    runGroupRound(conversationId, GroupReplyRound(listOf(turnParameters)))
                    onGenerationDone(conversationId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    errorReporter.addError(failure, conversationId, title = "群聊发言失败")
                }
            }
            session.setJob(job)
        }
    }

    suspend fun executeQueuedGroupReply(
        conversationId: Uuid,
        settings: Settings,
        group: GroupChatConfig,
        queued: QueuedMessage,
    ) {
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
                clockMs = clockMs,
                accountProviderRequestsLive = true,
            )
            runGroupDiscussionTurn(conversationId, discussionSession, resumeFirst = false)
        } else {
            prepareGroupRound(conversationId, settings, parameters)
            runGroupRound(conversationId, GroupReplyRound(parameters))
        }
    }

    suspend fun prepareGroupRound(
        conversationId: Uuid,
        settings: Settings,
        parameters: List<GroupTurnParameters>,
        requestObserver: ProviderRequestObserver? = null,
    ) {
        val conversation = sessions.currentConversation(conversationId)
        val members = parameters.map { conversation.resolveGroupMember(settings, it.assistantId, it) }
        val budgets = withContext(Dispatchers.Default) { members.map { conversation.groupContextBudget(settings, it) } }
        val tightest = budgets.indices.minByOrNull { budgets[it].inputLimit } ?: return
        val budget = budgets[tightest]
        require(budget.inputLimit > 0) { "成员模型窗口不足以保留回复预算，请调整模型或回复长度" }
        if (settings.autoCompressEnabled && budgets.any {
                it.inputTokens.toLong() * 100 >= it.inputLimit.toLong() * settings.autoCompressThresholdPercent
            }) {
            val session = sessions.getOrCreateSession(conversationId)
            val previous = session.processingStatus.value
            session.processingStatus.value = "正在压缩群公开历史"
            try {
                compressForGroupRound.compressForGroupRound(
                    conversationId = conversationId,
                    windowTokens = budget.inputLimit,
                    targetTokens = minOf(settings.autoCompressTargetTokens, (budget.inputLimit / 4).coerceAtLeast(1)),
                    retainRatio = settings.autoCompressRetainPercent / 100.0,
                    followModel = members[tightest].model,
                    requestObserver = requestObserver,
                ).getOrThrow()
            } finally {
                session.processingStatus.value = previous
            }
        }
        currentCoroutineContext().ensureActive()
        val latest = sessions.currentConversation(conversationId)
        require(withContext(Dispatchers.Default) { members.all { latest.groupContextBudget(settings, it).fits } }) {
            "群聊上下文仍超出本轮成员模型预算，未启动发言；请减少保留量、调整摘要或模型"
        }
    }

    suspend fun runGroupRound(conversationId: Uuid, round: GroupReplyRound, resumeFirst: Boolean = false) {
        val session = sessions.getOrCreateSession(conversationId)
        session.groupReplyRound = round
        var resume = resumeFirst
        try {
            while (session.groupReplyRound === round) {
                currentCoroutineContext().ensureActive()
                val parameters = round.current ?: break
                val previousId = session.state.value.currentMessages.lastOrNull()?.id
                val wasResume = resume
                val before = errorReporter.errors.value.filter { it.conversationId == conversationId }.toSet()
                if (!resume) {
                    // 单个发言者的回复级护栏：不能走 beginNewTurn（会清掉组轮次状态并换令牌）
                    session.beginGroupSpeakerTurn()
                }
                completeMemberTurn.completeMemberTurn(
                    conversationId = conversationId,
                    groupSpeakerId = parameters.assistantId,
                    groupParameters = parameters,
                    resumeGroupTools = resume,
                    groupDecisionAnnotation = null,
                    groupTurnGuidance = null,
                    groupMaxStepsOverride = null,
                    groupRequestObserver = null,
                )
                resume = false
                if (session.state.value.pendingToolCalls.isNotEmpty()) return
                val last = session.state.value.currentMessages.lastOrNull()
                val finalText = last?.parts?.lastOrNull() as? UIMessagePart.Text
                if (session.messageQueue.state.value.paused || last?.finishIncomplete == true ||
                    last?.groupSpeakerId != parameters.assistantId || (!wasResume && last.id == previousId) || finalText?.text.isNullOrBlank() ||
                    errorReporter.errors.value.any { it.conversationId == conversationId && it !in before } || round.stopAfterCurrent) break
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
        val session = sessions.getOrCreateSession(conversationId)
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
        requestObserver: ProviderRequestObserver,
    ): GroupContextCheckOutcome {
        val settings = awaitSettings()
        val conversation = sessions.currentConversation(conversationId)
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
        val session = sessions.getOrCreateSession(conversationId)
        val previous = session.processingStatus.value
        session.processingStatus.value = "正在压缩群公开历史"
        val result = try {
            compressForGroupRound.compressForGroupRound(
                conversationId = conversationId,
                windowTokens = budget.inputLimit,
                targetTokens = minOf(settings.autoCompressTargetTokens, (budget.inputLimit / 4).coerceAtLeast(1)),
                retainRatio = settings.autoCompressRetainPercent / 100.0,
                followModel = resolved.model,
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
        val latest = sessions.currentConversation(conversationId)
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
        requestObserver: ProviderRequestObserver,
    ): GroupModeratorCallOutcome {
        val settings = awaitSettings()
        val conversation = sessions.currentConversation(conversationId)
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

        val session = sessions.getOrCreateSession(conversationId)
        val previousStatus = session.processingStatus.value
        session.processingStatus.value = "主持人「${groupContext.speaker.name}」正在决定下一位发言者"
        return try {
            val result = withContext(Dispatchers.IO) {
                completeModerator.complete(
                    conversationId = conversationId,
                    assistantId = moderatorParams.assistantId,
                    provider = provider,
                    model = resolvedModerator.model,
                    reasoningLevel = resolvedModerator.parameters.reasoningLevel,
                    messages = promptMessages,
                    requestObserver = requestObserver,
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
        requestObserver: ProviderRequestObserver,
    ): GroupMemberTurnOutcome {
        val session = sessions.getOrCreateSession(conversationId)
        val previousId = session.state.value.currentMessages.lastOrNull()?.id
        val beforeErrors = errorReporter.errors.value.filter { it.conversationId == conversationId }.toSet()
        if (!resumeTools) {
            // 同上：发言者轮边界只清回复级护栏，用户轮状态与归属令牌保持不动
            session.beginGroupSpeakerTurn()
        }
        try {
            completeMemberTurn.completeMemberTurn(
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
            errorReporter.addError(failure, conversationId, title = "群聊发言失败")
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
        val newError = errorReporter.errors.value.firstOrNull { it.conversationId == conversationId && it !in beforeErrors }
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

    suspend fun resumeAfterGroupApproval(conversationId: Uuid, speakerId: Uuid?, approved: Boolean = true) {
        val session = sessions.getOrCreateSession(conversationId)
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
        } else {
            completeMemberTurn.completeMemberTurn(
                conversationId = conversationId,
                groupSpeakerId = speakerId,
                groupParameters = null,
                resumeGroupTools = true,
                groupDecisionAnnotation = null,
                groupTurnGuidance = null,
                groupMaxStepsOverride = null,
                groupRequestObserver = null,
            )
        }
    }

    /** G07 群聊讨论运行态（仅内存，重启清空，用于 ChatStatusDock 实时进度与停止/结束说明）。 */
    fun observeGroupDiscussionState(conversationId: Uuid): StateFlow<GroupDiscussionState?> =
        sessions.getOrCreateSession(conversationId).groupDiscussionState.asStateFlow()

    fun dismissGroupDiscussionState(conversationId: Uuid) {
        val session = sessions.sessionOrNull(conversationId) ?: return
        if (session.groupDiscussionState.value?.active == false) {
            session.groupDiscussionState.value = null
        }
    }
}
