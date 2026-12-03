package app.androidrik.rikkahub.service

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_MODERATED
import app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_MODERATED_SUMMARY
import app.androidrik.rikkahub.data.model.GROUP_DECISION_MODE_ROUND_ROBIN
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupDiscussionBudget
import app.androidrik.rikkahub.data.model.GroupDiscussionConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupDiscussionRunnerTest {
    @Test
    fun liveAccountingIncludesPreparationAndDoesNotDoubleChargeOutcomes() = runBlocking {
        val session = GroupDiscussionSession(GroupReplyMode.ROUND_ROBIN,
            GroupDiscussionConfig(roundRobinCycles = 1, budget = GroupDiscussionBudget(maxRequests = 2)),
            listOf(alice), mapOf(alice.assistantId to params(alice)), accountProviderRequestsLive = true)
        val observer = GroupDiscussionRequestObserver(session.ledger)
        val result = runGroupDiscussion(session, onStateChanged = {},
            prepareContext = { observer.beforeRequest(); observer.afterRequest(null, 300) },
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ ->
                observer.beforeRequest(); observer.afterRequest(null, 500)
                GroupMemberTurnOutcome.Completed(1, 500)
            })
        assertEquals(2, result.requestsUsed)
        assertEquals(800, result.tokensUsed)
        assertEquals(1, result.turnsCompleted)
    }

    @Test
    fun activeDeadlineCancelsPreparationModeratorCompressionAndMember() = runTest {
        for (stage in listOf("prepare", "moderator", "compress", "member")) {
            val session = GroupDiscussionSession(
                mode = if (stage == "moderator") GroupReplyMode.MODERATED else GroupReplyMode.ROUND_ROBIN,
                config = GroupDiscussionConfig(budget = GroupDiscussionBudget(maxDurationSeconds = 15)),
                roster = listOf(alice, bob),
                parametersByMember = listOf(alice, bob).associate { it.assistantId to params(it) },
                clockMs = { testScheduler.currentTime },
            )
            var interrupted = false
            suspend fun longCall() {
                try { delay(17_000) } finally { interrupted = true }
                fail("$stage should be cancelled at the active deadline")
            }
            val startedAt = testScheduler.currentTime
            val result = runGroupDiscussion(
                session = session,
                onStateChanged = {},
                prepareContext = { if (stage == "prepare") longCall() },
                ensureContextFits = { _, _ ->
                    if (stage == "compress") longCall()
                    GroupContextCheckOutcome.Fits
                },
                routeModerator = { _, _, _ ->
                    longCall()
                    error("unreachable")
                },
                speakMember = { _, _, _, _, _ ->
                    longCall()
                    error("unreachable")
                },
            )
            assertEquals(stage, GroupDiscussionStopReason.DURATION_LIMIT_REACHED, result.stopReason)
            assertFalse(result.active)
            assertTrue(interrupted)
            assertEquals(15_000L, testScheduler.currentTime - startedAt)
        }
    }

    @Test
    fun approvalResumePreservesOneRequestSlotAndStopsWhenNoneRemain() = runBlocking {
        for (maxRequests in listOf(1, 2)) {
            val session = GroupDiscussionSession(
                mode = GroupReplyMode.ROUND_ROBIN,
                config = GroupDiscussionConfig(roundRobinCycles = 1, budget = GroupDiscussionBudget(maxRequests = maxRequests)),
                roster = listOf(alice),
                parametersByMember = mapOf(alice.assistantId to params(alice)),
            )
            runGroupDiscussion(session, onStateChanged = {},
                ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
                routeModerator = { _, _, _ -> error("unused") },
                speakMember = { _, _, _, _, _ -> GroupMemberTurnOutcome.PendingApproval(1, 100) })
            var resumes = 0
            val result = runGroupDiscussion(session, resumeFirst = true, onStateChanged = {},
                ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
                routeModerator = { _, _, _ -> error("unused") },
                speakMember = { _, _, _, resume, steps ->
                    resumes++
                    assertTrue(resume)
                    assertEquals(2, steps) // One tool-only iteration, then the remaining model request.
                    GroupMemberTurnOutcome.Completed(1, 100)
                })
            assertEquals(maxRequests - 1, resumes)
            assertEquals(if (maxRequests == 1) GroupDiscussionStopReason.REQUEST_LIMIT_REACHED else GroupDiscussionStopReason.COMPLETED, result.stopReason)
        }
    }

    @Test
    fun malformedModeratorFieldsGetOnlyOneCorrectionAndUnexpectedFailureFinishesState() = runBlocking {
        val session = GroupDiscussionSession(GroupReplyMode.MODERATED, GroupDiscussionConfig(), listOf(alice, bob),
            listOf(alice, bob).associate { it.assistantId to params(it) })
        var routes = 0
        val result = runGroupDiscussion(session, onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, hint ->
                if (routes++ > 0) assertNotNull(hint)
                GroupModeratorCallOutcome.Success("""{"action":{},"reason":"bad"}""", 100)
            },
            speakMember = { _, _, _, _, _ -> error("must not speak") })
        assertEquals(2, routes)
        assertEquals(GroupDiscussionStopReason.MODERATOR_ERROR, result.stopReason)
        assertFalse(result.active)

        val failedSession = GroupDiscussionSession(GroupReplyMode.ROUND_ROBIN, GroupDiscussionConfig(), listOf(alice),
            mapOf(alice.assistantId to params(alice)))
        var lastState: GroupDiscussionState? = null
        runGroupDiscussion(failedSession, onStateChanged = { lastState = it },
            ensureContextFits = { _, _ -> error("unexpected context failure") },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ -> error("unused") })
        assertEquals(false, lastState?.active)
        assertEquals(GroupDiscussionPhase.FINISHED, lastState?.phase)
    }
    private val alice = GroupChatMember(Uuid.random(), "Alice")
    private val bob = GroupChatMember(Uuid.random(), "Bob")
    private val carol = GroupChatMember(Uuid.random(), "Carol")

    private fun params(member: GroupChatMember) = GroupTurnParameters(
        assistantId = member.assistantId,
        modelId = Uuid.random(),
        reasoningLevel = ReasoningLevel.AUTO,
        reasoningPresetId = null,
        reasoningPreset = null,
        requiresReasoningCapability = false,
    )

    @Test
    fun roundRobinCompletesPlannedCyclesAndRecordsDecisions() = runBlocking {
        val roster = listOf(alice, bob)
        val session = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(
                roundRobinCycles = 2,
                budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 10, maxTotalTokens = 50_000, maxDurationSeconds = 120),
            ),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        val spoken = mutableListOf<Pair<Uuid, UIMessageAnnotation.GroupTurnDecision>>()
        val states = mutableListOf<GroupDiscussionState>()

        val result = runGroupDiscussion(
            session = session,
            onStateChanged = { states += it },
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("Round-robin must not invoke moderator") },
            speakMember = { speaker, decision, _, _, _ ->
                spoken += speaker.assistantId to decision
                GroupMemberTurnOutcome.Completed(requestsUsed = 1, tokensUsed = 500)
            },
        )

        assertEquals(GroupDiscussionStopReason.COMPLETED, result.stopReason)
        assertFalse(result.active)
        assertEquals(4, result.turnsCompleted)
        assertEquals(4, result.requestsUsed)
        assertEquals(2_000, result.tokensUsed)
        assertEquals(listOf(alice.assistantId, bob.assistantId, alice.assistantId, bob.assistantId), spoken.map { it.first })
        assertTrue(spoken.all { it.second.mode == GROUP_DECISION_MODE_ROUND_ROBIN })
        assertEquals(listOf(1, 1, 2, 2), spoken.map { it.second.roundIndex })
    }

    @Test
    fun moderatedDiscussionRoutesExplainsPreventsSelfLoopAndSupportsClosingSummary() = runBlocking {
        val roster = listOf(alice, bob, carol)
        val session = GroupDiscussionSession(
            mode = GroupReplyMode.MODERATED,
            config = GroupDiscussionConfig(
                moderatorId = alice.assistantId,
                moderatorCanSpeak = true,
                moderatorClosingSummary = true,
                budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 16, maxTotalTokens = 80_000, maxDurationSeconds = 180),
            ),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        val candidateSnapshots = mutableListOf<List<Uuid>>()
        val spoken = mutableListOf<Triple<Uuid, UIMessageAnnotation.GroupTurnDecision, String?>>()
        val modReplies = ArrayDeque(
            listOf(
                """{"action":"speak","next_speaker_id":"${bob.assistantId}","reason":"请 Bob 先提出设计","focus":"聚焦接口设计"}""",
                """{"action":"speak","next_speaker_id":"${carol.assistantId}","reason":"请 Carol 审查边界条件","focus":"关注错误回退"}""",
                """{"action":"finish","reason":"设计与审查要点均已覆盖"}""",
            ),
        )

        val result = runGroupDiscussion(
            session = session,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, candidates, _ ->
                candidateSnapshots += candidates
                GroupModeratorCallOutcome.Success(modReplies.removeFirst(), tokensUsed = 300)
            },
            speakMember = { speaker, decision, guidance, _, _ ->
                spoken += Triple(speaker.assistantId, decision, guidance)
                GroupMemberTurnOutcome.Completed(requestsUsed = 1, tokensUsed = 1_000)
            },
        )

        assertEquals(GroupDiscussionStopReason.MODERATOR_FINISHED, result.stopReason)
        assertEquals(3, result.turnsCompleted)
        // 3 moderator calls + 2 speaker turns + 1 closing summary = 6 requests
        assertEquals(6, result.requestsUsed)
        assertEquals(3_900, result.tokensUsed)
        assertEquals(listOf(bob.assistantId, carol.assistantId, alice.assistantId), spoken.map { it.first })
        assertEquals(GROUP_DECISION_MODE_MODERATED, spoken[0].second.mode)
        assertEquals("请 Bob 先提出设计", spoken[0].second.reason)
        assertEquals("聚焦接口设计", spoken[0].third)
        assertEquals(GROUP_DECISION_MODE_MODERATED_SUMMARY, spoken[2].second.mode)
        // After Bob speaks, Bob is excluded from the next candidate pool (maxConsecutiveSameSpeaker = 1)
        assertFalse(bob.assistantId in candidateSnapshots[1])
        assertTrue(carol.assistantId in candidateSnapshots[1])
    }

    @Test
    fun moderatorInvalidJsonRetriesOnceThenFailsClosedWithoutWakingMembers() = runBlocking {
        val roster = listOf(alice, bob)
        val session = GroupDiscussionSession(
            mode = GroupReplyMode.MODERATED,
            config = GroupDiscussionConfig(
                moderatorId = alice.assistantId,
                budget = GroupDiscussionBudget(maxTurns = 4, maxRequests = 10, maxTotalTokens = 50_000, maxDurationSeconds = 120),
            ),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        var moderatorCalls = 0
        var speakerCalls = 0
        val hints = mutableListOf<String?>()

        val result = runGroupDiscussion(
            session = session,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, hint ->
                moderatorCalls += 1
                hints += hint
                GroupModeratorCallOutcome.Success("not valid json", tokensUsed = 200)
            },
            speakMember = { _, _, _, _, _ ->
                speakerCalls += 1
                GroupMemberTurnOutcome.Completed(1, 500)
            },
        )

        assertEquals(GroupDiscussionStopReason.MODERATOR_ERROR, result.stopReason)
        assertEquals(2, moderatorCalls)
        assertNull(hints[0])
        assertNotNull(hints[1])
        assertEquals(0, speakerCalls)
        assertEquals(2, result.requestsUsed)
    }

    @Test
    fun tokenAndRequestLimitsStopDiscussionCleanly() = runBlocking {
        val roster = listOf(alice, bob)
        val tokenSession = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(
                roundRobinCycles = 3,
                budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 16, maxTotalTokens = 4_000, maxDurationSeconds = 120),
            ),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        var tokenTurns = 0
        val tokenResult = runGroupDiscussion(
            session = tokenSession,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ ->
                tokenTurns += 1
                GroupMemberTurnOutcome.Completed(requestsUsed = 1, tokensUsed = 2_500)
            },
        )
        assertEquals(GroupDiscussionStopReason.TOKEN_LIMIT_REACHED, tokenResult.stopReason)
        assertEquals(2, tokenTurns)
        assertEquals(5_000, tokenResult.tokensUsed)
    }

    @Test
    fun approvalPauseResumesSameSpeakerAndDenialTerminatesWholeDiscussion() = runBlocking {
        var nowMs = 1_000L
        val roster = listOf(alice, bob)
        val session = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(
                roundRobinCycles = 1,
                budget = GroupDiscussionBudget(maxTurns = 4, maxRequests = 8, maxTotalTokens = 40_000, maxDurationSeconds = 30),
            ),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
            clockMs = { nowMs },
        )
        val events = mutableListOf<String>()

        val paused = runGroupDiscussion(
            session = session,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { speaker, _, _, resume, _ ->
                nowMs += 5_000L
                events += "${speaker.assistantId}:resume=$resume"
                GroupMemberTurnOutcome.PendingApproval(requestsUsed = 1, tokensUsed = 600)
            },
        )
        assertTrue(paused.active)
        assertEquals(GroupDiscussionPhase.AWAITING_APPROVAL, paused.phase)

        // Long approval wait must not expire duration budget
        nowMs += 120_000L

        val resumed = runGroupDiscussion(
            session = session,
            resumeFirst = true,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { speaker, _, _, resume, _ ->
                nowMs += 3_000L
                events += "${speaker.assistantId}:resume=$resume"
                GroupMemberTurnOutcome.Completed(requestsUsed = 1, tokensUsed = 700)
            },
        )
        assertEquals(GroupDiscussionStopReason.COMPLETED, resumed.stopReason)
        assertEquals(2, resumed.turnsCompleted)
        assertEquals(3, resumed.requestsUsed)
        // 5s before approval pause + 3s resumed Alice + 3s Bob = 11s (120s approval wait excluded)
        assertEquals(11, resumed.elapsedSeconds)
        assertEquals(
            listOf("${alice.assistantId}:resume=false", "${alice.assistantId}:resume=true", "${bob.assistantId}:resume=false"),
            events,
        )

        // Tool denial stops the entire discussion after the current speaker wraps up
        val denySession = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(roundRobinCycles = 2),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        runGroupDiscussion(
            session = denySession,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ -> GroupMemberTurnOutcome.PendingApproval(1, 500) },
        )
        denySession.stopAfterCurrent = true
        denySession.stopAfterCurrentReason = GroupDiscussionStopReason.TOOL_DENIED
        var resumeSpeakers = 0
        val deniedResult = runGroupDiscussion(
            session = denySession,
            resumeFirst = true,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ ->
                resumeSpeakers += 1
                GroupMemberTurnOutcome.Completed(1, 400)
            },
        )
        assertEquals(GroupDiscussionStopReason.TOOL_DENIED, deniedResult.stopReason)
        assertEquals(1, resumeSpeakers)
        assertEquals(1, deniedResult.turnsCompleted)
    }

    @Test
    fun memberFailureAndCancellationImmediatelyTerminateDiscussion() = runBlocking {
        val roster = listOf(alice, bob)
        val failSession = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(roundRobinCycles = 2),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        var calls = 0
        val failed = runGroupDiscussion(
            session = failSession,
            onStateChanged = {},
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ ->
                calls += 1
                GroupMemberTurnOutcome.Failed("HTTP 500", requestsUsed = 1, tokensUsed = 100)
            },
        )
        assertEquals(GroupDiscussionStopReason.MEMBER_ERROR, failed.stopReason)
        assertEquals(1, calls)

        // Cancellation stops entire discussion
        val cancelSession = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(roundRobinCycles = 2),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        val started = CompletableDeferred<Unit>()
        var lastState: GroupDiscussionState? = null
        val job = launch {
            runGroupDiscussion(
                session = cancelSession,
                onStateChanged = { lastState = it },
                ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
                routeModerator = { _, _, _ -> error("unused") },
                speakMember = { _, _, _, _, _ ->
                    started.complete(Unit)
                    kotlinx.coroutines.awaitCancellation()
                },
            )
        }
        started.await()
        job.cancelAndJoin()
        assertEquals(GroupDiscussionStopReason.USER_STOPPED, lastState?.stopReason)
        assertEquals(false, lastState?.active)

        // If external stopGeneration already finished the session, a trailing Failed outcome must not overwrite USER_STOPPED.
        val externalStopSession = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(roundRobinCycles = 2),
            roster = roster,
            parametersByMember = roster.associate { it.assistantId to params(it) },
        )
        val emitted = mutableListOf<GroupDiscussionState>()
        runGroupDiscussion(
            session = externalStopSession,
            onStateChanged = { emitted += it },
            ensureContextFits = { _, _ -> GroupContextCheckOutcome.Fits },
            routeModerator = { _, _, _ -> error("unused") },
            speakMember = { _, _, _, _, _ ->
                externalStopSession.finished = true
                GroupMemberTurnOutcome.Failed("cancelled tail", requestsUsed = 1, tokensUsed = 50)
            },
        )
        assertTrue(emitted.none { it.stopReason == GroupDiscussionStopReason.MEMBER_ERROR })
    }

    @Test
    fun messageQueueFreezesReplyModeAndDiscussionPolicyAtEnqueueTime() {
        val queue = MessageQueue()
        val frozenDiscussion = GroupDiscussionConfig(
            moderatorId = alice.assistantId,
            budget = GroupDiscussionBudget(maxTurns = 4, maxRequests = 10, maxTotalTokens = 40_000, maxDurationSeconds = 90),
        )
        queue.enqueue(
            parts = listOf(UIMessagePart.Text("开始讨论")),
            groupSpeakers = listOf(alice.assistantId, bob.assistantId),
            groupReplyMode = GroupReplyMode.MODERATED,
            groupDiscussion = frozenDiscussion,
        )
        val taken = requireNotNull(queue.takeNext())
        assertEquals(GroupReplyMode.MODERATED, taken.groupReplyMode)
        assertEquals(frozenDiscussion, taken.groupDiscussion)
    }
}
