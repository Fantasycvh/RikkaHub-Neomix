package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_MODERATED
import app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_MODERATED_SUMMARY
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupDiscussionConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionLedger
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.GroupModeratorDecision
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.GroupRoundRobinStep
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.model.buildRoundRobinSteps
import app.androidrik.rikkahub.data.model.parseModeratorDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.uuid.Uuid

internal sealed interface GroupContextCheckOutcome {
    data object Fits : GroupContextCheckOutcome
    data class Compressed(val requestsUsed: Int, val tokensUsed: Int) : GroupContextCheckOutcome
    data class Overflow(val detail: String) : GroupContextCheckOutcome
}

internal sealed interface GroupModeratorCallOutcome {
    data class Success(val rawText: String, val tokensUsed: Int) : GroupModeratorCallOutcome
    data class Failed(val detail: String, val requestsUsed: Int = 1, val tokensUsed: Int = 0) : GroupModeratorCallOutcome
}

internal sealed interface GroupMemberTurnOutcome {
    data class Completed(val requestsUsed: Int, val tokensUsed: Int) : GroupMemberTurnOutcome
    data class PendingApproval(val requestsUsed: Int, val tokensUsed: Int) : GroupMemberTurnOutcome
    data class Failed(val detail: String, val requestsUsed: Int = 0, val tokensUsed: Int = 0) : GroupMemberTurnOutcome
}

/**
 * In-memory runtime for one bounded G07 group discussion (ROUND_ROBIN or MODERATED).
 * Never persisted across process restarts so discussions never silently auto-resume.
 */
internal class GroupDiscussionSession(
    val mode: GroupReplyMode,
    val config: GroupDiscussionConfig,
    val roster: List<GroupChatMember>,
    val parametersByMember: Map<Uuid, GroupTurnParameters>,
    clockMs: () -> Long = { System.currentTimeMillis() },
    val accountProviderRequestsLive: Boolean = false,
) {
    init {
        require(mode == GroupReplyMode.ROUND_ROBIN || mode == GroupReplyMode.MODERATED) {
            "GroupDiscussionSession only supports ROUND_ROBIN or MODERATED"
        }
    }

    val ledger = GroupDiscussionLedger(config.budget, clockMs)
    fun recordUsage(requests: Int, tokens: Int) {
        if (!accountProviderRequestsLive) ledger.recordMemberStepDelta(requests, tokens)
    }
    val participants: List<Uuid> = config.effectiveParticipants(roster)
    val moderatorId: Uuid? = if (mode == GroupReplyMode.MODERATED) config.effectiveModeratorId(roster) else null
    val moderatorName: String? = moderatorId?.let { id -> roster.firstOrNull { it.assistantId == id }?.name }
    val roundRobinSteps: List<GroupRoundRobinStep> = if (mode == GroupReplyMode.ROUND_ROBIN) {
        buildRoundRobinSteps(participants, config.roundRobinCycles, config.budget.maxTurns)
    } else {
        emptyList()
    }
    val roundRobinCappedByTurns: Boolean = mode == GroupReplyMode.ROUND_ROBIN &&
        participants.size * config.roundRobinCycles > config.budget.maxTurns
    val effectiveMaxTurns: Int = if (mode == GroupReplyMode.ROUND_ROBIN) roundRobinSteps.size else config.budget.maxTurns

    var roundRobinIndex: Int = 0
    var currentRound: Int? = null
    var maxRounds: Int? = if (mode == GroupReplyMode.ROUND_ROBIN) {
        roundRobinSteps.lastOrNull()?.maxRounds
    } else null

    var currentSpeaker: GroupTurnParameters? = null
    var currentDecision: UIMessageAnnotation.GroupTurnDecision? = null
    var currentGuidance: String? = null
    var pendingClosingSummary: Boolean = false
    var closingSummaryReason: String? = null

    var lastSpeakerId: Uuid? = null
    var consecutiveSameSpeaker: Int = 0
    val recentSpeakers = mutableListOf<GroupChatMember>()

    var stopAfterCurrent: Boolean = false
    var stopAfterCurrentReason: GroupDiscussionStopReason? = null
    var stopAfterCurrentDetail: String? = null
    var finished: Boolean = false

    fun memberName(id: Uuid): String = roster.firstOrNull { it.assistantId == id }?.name ?: "群成员"

    fun recordSpeakerFinished(speakerId: Uuid) {
        if (lastSpeakerId == speakerId) {
            consecutiveSameSpeaker += 1
        } else {
            lastSpeakerId = speakerId
            consecutiveSameSpeaker = 1
        }
        roster.firstOrNull { it.assistantId == speakerId }?.let { recentSpeakers += it }
        ledger.recordMemberTurnCompleted()
    }

    fun snapshot(
        phase: GroupDiscussionPhase,
        active: Boolean = phase != GroupDiscussionPhase.FINISHED,
        speakerName: String? = currentSpeaker?.assistantId?.let(::memberName),
        reason: String? = currentDecision?.reason,
        stopReason: GroupDiscussionStopReason? = null,
        stopDetail: String? = null,
    ): GroupDiscussionState = GroupDiscussionState(
        mode = mode,
        active = active,
        phase = phase,
        turnsCompleted = ledger.turnsCompleted,
        maxTurns = effectiveMaxTurns,
        currentRound = currentRound,
        maxRounds = maxRounds,
        requestsUsed = ledger.requestsUsed,
        maxRequests = config.budget.maxRequests,
        tokensUsed = ledger.tokensUsed,
        maxTotalTokens = config.budget.maxTotalTokens,
        elapsedSeconds = ledger.elapsedSeconds,
        maxDurationSeconds = config.budget.maxDurationSeconds,
        currentSpeakerName = speakerName,
        moderatorName = moderatorName,
        lastDecisionReason = reason,
        stopReason = stopReason,
        stopDetail = stopDetail,
    )
}

/**
 * Bounded multi-turn group discussion driver.
 * Enforces 4D budgets, strict moderator validation with at most 1 format retry,
 * approval pause/resume, and immediate stop on errors/denials/cancellation.
 */
internal suspend fun runGroupDiscussion(
    session: GroupDiscussionSession,
    resumeFirst: Boolean = false,
    prepareContext: suspend () -> Unit = {},
    onStateChanged: (GroupDiscussionState) -> Unit,
    ensureContextFits: suspend (speaker: GroupTurnParameters, canCompress: Boolean) -> GroupContextCheckOutcome,
    routeModerator: suspend (
        moderator: GroupTurnParameters,
        eligibleCandidates: List<Uuid>,
        correctionHint: String?,
    ) -> GroupModeratorCallOutcome,
    speakMember: suspend (
        speaker: GroupTurnParameters,
        decision: UIMessageAnnotation.GroupTurnDecision,
        guidance: String?,
        resumeTools: Boolean,
        maxSteps: Int,
    ) -> GroupMemberTurnOutcome,
): GroupDiscussionState {
    fun finish(reason: GroupDiscussionStopReason, detail: String? = null): GroupDiscussionState {
        if (session.finished) {
            return session.snapshot(
                phase = GroupDiscussionPhase.FINISHED,
                active = false,
                speakerName = null,
                stopReason = reason,
                stopDetail = detail ?: reason.label,
            )
        }
        session.ledger.pauseClock()
        session.finished = true
        val state = session.snapshot(
            phase = GroupDiscussionPhase.FINISHED,
            active = false,
            speakerName = null,
            reason = detail ?: session.currentDecision?.reason,
            stopReason = reason,
            stopDetail = detail ?: reason.label,
        )
        session.currentSpeaker = null
        session.currentDecision = null
        session.currentGuidance = null
        onStateChanged(state)
        return state
    }

    session.ledger.resumeClock()
    suspend fun runActive(): GroupDiscussionState {
        if (!resumeFirst) {
            onStateChanged(session.snapshot(phase = GroupDiscussionPhase.COMPRESSING))
            prepareContext()
        }
        if (resumeFirst) {
            session.ledger.exhaustedReason(requireTurnSlot = false)?.let { return finish(it) }
            val activeSpeaker = session.currentSpeaker
                ?: return finish(GroupDiscussionStopReason.MEMBER_ERROR, "无法恢复当前发言成员")
            val activeDecision = session.currentDecision
                ?: return finish(GroupDiscussionStopReason.MEMBER_ERROR, "缺少当前轮次调度记录")
            onStateChanged(session.snapshot(phase = GroupDiscussionPhase.SPEAKING))
            // The first resumed iteration executes the already-approved tools without a model call.
            val allowedSteps = session.ledger.remainingRequests.coerceAtMost(8) + 1
            when (val outcome = speakMember(activeSpeaker, activeDecision, session.currentGuidance, true, allowedSteps)) {
                is GroupMemberTurnOutcome.PendingApproval -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    session.ledger.pauseClock()
                    val paused = session.snapshot(phase = GroupDiscussionPhase.AWAITING_APPROVAL, active = true)
                    onStateChanged(paused)
                    return paused
                }
                is GroupMemberTurnOutcome.Failed -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    return finish(GroupDiscussionStopReason.MEMBER_ERROR, outcome.detail)
                }
                is GroupMemberTurnOutcome.Completed -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    session.recordSpeakerFinished(activeSpeaker.assistantId)
                    if (session.stopAfterCurrent) {
                        return finish(
                            session.stopAfterCurrentReason ?: GroupDiscussionStopReason.TOOL_DENIED,
                            session.stopAfterCurrentDetail,
                        )
                    }
                    if (session.pendingClosingSummary) {
                        return finish(
                            GroupDiscussionStopReason.MODERATOR_FINISHED,
                            session.closingSummaryReason ?: GroupDiscussionStopReason.MODERATOR_FINISHED.label,
                        )
                    }
                    session.currentSpeaker = null
                    session.currentDecision = null
                    session.currentGuidance = null
                }
            }
        }

        while (!session.finished) {
            currentCoroutineContext().ensureActive()

            when (session.mode) {
                GroupReplyMode.ROUND_ROBIN -> {
                    if (session.roundRobinIndex >= session.roundRobinSteps.size) {
                        val stopReason = if (session.roundRobinCappedByTurns) {
                            GroupDiscussionStopReason.TURN_LIMIT_REACHED
                        } else {
                            GroupDiscussionStopReason.COMPLETED
                        }
                        return finish(stopReason)
                    }
                    session.ledger.exhaustedReason(requireTurnSlot = true, requireRequestSlot = true)?.let { exhausted ->
                        return finish(exhausted)
                    }
                    val step = session.roundRobinSteps[session.roundRobinIndex++]
                    val params = session.parametersByMember[step.speakerId]
                        ?: return finish(GroupDiscussionStopReason.MEMBER_ERROR, "轮询成员参数缺失")
                    session.currentRound = step.roundIndex
                    session.maxRounds = step.maxRounds
                    session.currentSpeaker = params
                    session.currentDecision = step.toDecisionAnnotation()
                    session.currentGuidance = null
                }

                GroupReplyMode.MODERATED -> {
                    session.ledger.exhaustedReason(requireTurnSlot = true, requireRequestSlot = true)?.let { exhausted ->
                        return finish(exhausted)
                    }
                    if (session.ledger.turnsCompleted > 0 && session.ledger.remainingRequests < 2) {
                        return finish(
                            GroupDiscussionStopReason.REQUEST_LIMIT_REACHED,
                            "剩余请求预算不足以完成主持调度与下一次发言",
                        )
                    }
                    val modId = session.moderatorId
                        ?: return finish(GroupDiscussionStopReason.MODERATOR_ERROR, "未配置主持人")
                    val modParams = session.parametersByMember[modId]
                        ?: return finish(GroupDiscussionStopReason.MODERATOR_ERROR, "主持人参数缺失")
                    val candidates = session.config.eligibleModeratedCandidates(
                        members = session.roster,
                        lastSpeakerId = session.lastSpeakerId,
                        consecutiveSameSpeaker = session.consecutiveSameSpeaker,
                    )
                    if (candidates.isEmpty()) {
                        return finish(GroupDiscussionStopReason.MODERATOR_ERROR, "没有可发言的候选成员")
                    }

                    onStateChanged(
                        session.snapshot(
                            phase = GroupDiscussionPhase.ROUTING,
                            speakerName = session.moderatorName,
                            reason = "主持人正在决定下一位发言者…",
                        ),
                    )

                    var decision: GroupModeratorDecision? = null
                    var correctionHint: String? = null
                    for (attempt in 0..1) {
                        currentCoroutineContext().ensureActive()
                        if (attempt > 0) {
                            session.ledger.exhaustedReason(requireTurnSlot = false, requireRequestSlot = true)?.let { exhausted ->
                                return finish(exhausted)
                            }
                        }
                        when (val call = routeModerator(modParams, candidates, correctionHint)) {
                            is GroupModeratorCallOutcome.Failed -> {
                                session.recordUsage(call.requestsUsed, call.tokensUsed)
                                return finish(GroupDiscussionStopReason.MODERATOR_ERROR, call.detail)
                            }
                            is GroupModeratorCallOutcome.Success -> {
                                session.recordUsage(1, call.tokensUsed)
                                val parsed = parseModeratorDecision(call.rawText, candidates)
                                if (parsed.decision != null) {
                                    decision = parsed.decision
                                    break
                                }
                                correctionHint = parsed.error ?: "请返回合法的 JSON 决策"
                                if (attempt == 1) {
                                    return finish(GroupDiscussionStopReason.MODERATOR_ERROR, correctionHint)
                                }
                            }
                        }
                    }

                    val resolvedDecision = decision
                        ?: return finish(GroupDiscussionStopReason.MODERATOR_ERROR, "主持人未给出有效决策")

                    when (resolvedDecision) {
                        is GroupModeratorDecision.Finish -> {
                            val canSummarize = session.config.moderatorClosingSummary &&
                                session.lastSpeakerId != modId &&
                                session.ledger.exhaustedReason(requireTurnSlot = true, requireRequestSlot = true) == null
                            if (!canSummarize) {
                                return finish(GroupDiscussionStopReason.MODERATOR_FINISHED, resolvedDecision.reason)
                            }
                            session.pendingClosingSummary = true
                            session.closingSummaryReason = resolvedDecision.reason
                            session.currentSpeaker = modParams
                            session.currentDecision = UIMessageAnnotation.GroupTurnDecision(
                                mode = GROUP_DECISION_MODE_MODERATED_SUMMARY,
                                turnIndex = session.ledger.turnsCompleted + 1,
                                maxTurns = session.effectiveMaxTurns,
                                reason = resolvedDecision.reason,
                                decidedById = modId,
                                decidedByName = session.moderatorName,
                            )
                            session.currentGuidance = "请仅基于本群公开消息做一次简洁的总结收尾。结束理由：${resolvedDecision.reason}"
                        }

                        is GroupModeratorDecision.Speak -> {
                            session.ledger.exhaustedReason(requireTurnSlot = true, requireRequestSlot = true)?.let { exhausted ->
                                return finish(exhausted)
                            }
                            val speakerParams = session.parametersByMember[resolvedDecision.speakerId]
                                ?: return finish(GroupDiscussionStopReason.MODERATOR_ERROR, "主持人选择的成员参数缺失")
                            session.currentSpeaker = speakerParams
                            session.currentDecision = UIMessageAnnotation.GroupTurnDecision(
                                mode = GROUP_DECISION_MODE_MODERATED,
                                turnIndex = session.ledger.turnsCompleted + 1,
                                maxTurns = session.effectiveMaxTurns,
                                reason = resolvedDecision.reason,
                                decidedById = modId,
                                decidedByName = session.moderatorName,
                            )
                            session.currentGuidance = resolvedDecision.focus
                        }
                    }
                }

                else -> return finish(GroupDiscussionStopReason.COMPLETED)
            }

            val nextSpeaker = session.currentSpeaker
                ?: return finish(GroupDiscussionStopReason.MEMBER_ERROR, "缺少下一位发言成员")
            val nextDecision = session.currentDecision
                ?: return finish(GroupDiscussionStopReason.MEMBER_ERROR, "缺少发言调度说明")

            val canCompress = session.ledger.exhaustedReason(requireTurnSlot = false, requireRequestSlot = true) == null
            onStateChanged(session.snapshot(phase = GroupDiscussionPhase.COMPRESSING))
            when (val ctx = ensureContextFits(nextSpeaker, canCompress)) {
                is GroupContextCheckOutcome.Fits -> Unit
                is GroupContextCheckOutcome.Compressed -> {
                    session.recordUsage(ctx.requestsUsed, ctx.tokensUsed)
                    session.ledger.exhaustedReason(requireTurnSlot = true, requireRequestSlot = true)?.let { exhausted ->
                        return finish(exhausted)
                    }
                }
                is GroupContextCheckOutcome.Overflow -> {
                    return finish(GroupDiscussionStopReason.CONTEXT_OVERFLOW, ctx.detail)
                }
            }

            onStateChanged(session.snapshot(phase = GroupDiscussionPhase.SPEAKING))
            val allowedSteps = session.ledger.remainingRequests.coerceIn(1, 8)
            when (val outcome = speakMember(nextSpeaker, nextDecision, session.currentGuidance, false, allowedSteps)) {
                is GroupMemberTurnOutcome.PendingApproval -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    session.ledger.pauseClock()
                    val paused = session.snapshot(phase = GroupDiscussionPhase.AWAITING_APPROVAL, active = true)
                    onStateChanged(paused)
                    return paused
                }
                is GroupMemberTurnOutcome.Failed -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    return finish(GroupDiscussionStopReason.MEMBER_ERROR, outcome.detail)
                }
                is GroupMemberTurnOutcome.Completed -> {
                    session.recordUsage(outcome.requestsUsed, outcome.tokensUsed)
                    session.recordSpeakerFinished(nextSpeaker.assistantId)
                    if (session.stopAfterCurrent) {
                        return finish(
                            session.stopAfterCurrentReason ?: GroupDiscussionStopReason.TOOL_DENIED,
                            session.stopAfterCurrentDetail,
                        )
                    }
                    if (session.pendingClosingSummary) {
                        return finish(
                            GroupDiscussionStopReason.MODERATOR_FINISHED,
                            session.closingSummaryReason ?: GroupDiscussionStopReason.MODERATOR_FINISHED.label,
                        )
                    }
                    session.currentSpeaker = null
                    session.currentDecision = null
                    session.currentGuidance = null
                }
            }
        }

        return finish(GroupDiscussionStopReason.COMPLETED)
    }
    return try {
        withTimeoutOrNull(session.ledger.remainingActiveMs) { runActive() }
            ?: finish(GroupDiscussionStopReason.DURATION_LIMIT_REACHED)
    } catch (budget: GroupDiscussionBudgetExceeded) {
        finish(budget.reason)
    } catch (cancelled: CancellationException) {
        if (!session.finished) {
            finish(GroupDiscussionStopReason.USER_STOPPED)
        }
        throw cancelled
    } catch (failure: Exception) {
        finish(GroupDiscussionStopReason.MEMBER_ERROR, failure.message ?: "群讨论执行失败")
    }
}
