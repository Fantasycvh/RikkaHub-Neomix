package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupDiscussionTest {
    @Test
    fun moderatorParserRejectsAllNonStringFieldShapesWithoutThrowing() {
        for (field in listOf("action", "reason", "next_speaker_id", "focus")) {
            for (invalid in listOf("{}", "[]", "null", "true", "42")) {
                val json = """{"action":"speak","next_speaker_id":"${bob.assistantId}","$field":$invalid}"""
                val parsed = parseModeratorDecision(json, listOf(bob.assistantId))
                assertNull("$field=$invalid", parsed.decision)
                assertTrue(parsed.error.orEmpty().contains(field))
            }
        }
    }
    private val alice = GroupChatMember(Uuid.random(), "Alice")
    private val bob = GroupChatMember(Uuid.random(), "Bob")
    private val carol = GroupChatMember(Uuid.random(), "Carol")

    @Test
    fun validatesBudgetsModesAndMemberMutations() {
        val rr = GroupChatConfig(
            members = listOf(alice, bob, carol),
            replyMode = GroupReplyMode.ROUND_ROBIN,
            discussion = GroupDiscussionConfig(
                roundRobinCycles = 2,
                participants = listOf(carol.assistantId, alice.assistantId),
                budget = GroupDiscussionBudget(maxTurns = 4, maxRequests = 8, maxTotalTokens = 20_000, maxDurationSeconds = 90),
            ),
        )
        assertEquals(listOf(carol.assistantId, alice.assistantId), rr.replyPlan())

        val mod = GroupChatConfig(
            members = listOf(alice, bob, carol),
            replyMode = GroupReplyMode.MODERATED,
            discussion = GroupDiscussionConfig(
                moderatorId = alice.assistantId,
                moderatorCanSpeak = false,
                participants = listOf(bob.assistantId, carol.assistantId),
            ),
        )
        assertEquals(listOf(bob.assistantId, carol.assistantId, alice.assistantId), mod.replyPlan())
        assertEquals(listOf(bob.assistantId, carol.assistantId), mod.discussion.eligibleModeratedCandidates(mod.members))

        // Invalid budgets rejected
        assertThrows(IllegalArgumentException::class.java) {
            rr.copy(discussion = rr.discussion.copy(budget = GroupDiscussionBudget(maxTurns = 0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            rr.copy(discussion = rr.discussion.copy(budget = GroupDiscussionBudget(maxRequests = 999)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            rr.copy(discussion = rr.discussion.copy(budget = GroupDiscussionBudget(maxTotalTokens = 100)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            rr.copy(discussion = rr.discussion.copy(budget = GroupDiscussionBudget(maxDurationSeconds = 5)))
        }
        // Moderator cannot speak with no other participants rejected
        assertThrows(IllegalArgumentException::class.java) {
            mod.copy(discussion = mod.discussion.copy(participants = listOf(alice.assistantId)))
        }
        // Removing explicit moderator safely falls back to SELECTED without promoting another member
        val afterRemovingModerator = mod.withMembers(listOf(bob, carol))
        assertEquals(GroupReplyMode.SELECTED, afterRemovingModerator.replyMode)
        assertNull(afterRemovingModerator.discussion.moderatorId)

        // Removing all explicit round-robin participants falls back to SELECTED
        val afterRemovingRrParticipants = rr.withMembers(listOf(bob, GroupChatMember(Uuid.random(), "Dana")))
        assertEquals(GroupReplyMode.SELECTED, afterRemovingRrParticipants.replyMode)
        assertTrue(afterRemovingRrParticipants.discussion.participants.isEmpty())
    }

    @Test
    fun discussionConfigAndDecisionAnnotationSurviveArchiveAndLegacyDeserialization() {
        val group = GroupChatConfig(
            members = listOf(alice, bob),
            replyMode = GroupReplyMode.MODERATED,
            discussion = GroupDiscussionConfig(
                moderatorId = alice.assistantId,
                moderatorCanSpeak = true,
                moderatorClosingSummary = false,
                budget = GroupDiscussionBudget(maxTurns = 5, maxRequests = 12, maxTotalTokens = 60_000, maxDurationSeconds = 120),
            ),
        )
        val decision = UIMessageAnnotation.GroupTurnDecision(
            mode = GROUP_DECISION_MODE_MODERATED,
            turnIndex = 1,
            maxTurns = 5,
            reason = "请 Bob 给出工程可行性评估",
            decidedById = alice.assistantId,
            decidedByName = alice.name,
        )
        val reply = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = bob.assistantId,
            groupSpeakerName = bob.name,
            annotations = listOf(decision),
            parts = listOf(UIMessagePart.Text("工程评估如下")),
        )
        val conv = Conversation.ofId(Uuid.random(), alice.assistantId).copy(
            upstreamConfig = UpstreamConversationConfig(groupChat = group),
            messageNodes = listOf(reply.toMessageNode()),
        )
        val imported = ConversationSerializer.parse(ConversationSerializer.toJson(conv)).remapForImport(bob.assistantId)
        assertEquals(group, imported.groupChat)
        assertEquals(listOf(decision), imported.currentMessages.single().annotations)

        // Legacy GroupChatConfig JSON without discussion field still deserializes cleanly
        val legacyJson = buildJsonObject {
            put("members", Json.parseToJsonElement(Json.encodeToString(listOf(alice, bob))))
            put("selectedSpeakerId", alice.assistantId.toString())
            put("replyMode", "IN_ORDER")
        }.toString()
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<GroupChatConfig>(legacyJson)
        assertEquals(GroupReplyMode.IN_ORDER, decoded.replyMode)
        assertEquals(GroupDiscussionConfig(), decoded.discussion)
    }

    @Test
    fun projectionStripsDecisionAnnotationsAndIncludesAdvisoryGuidance() {
        val decision = UIMessageAnnotation.GroupTurnDecision(
            mode = GROUP_DECISION_MODE_MODERATED,
            turnIndex = 1,
            maxTurns = 6,
            reason = "先分析风险",
            decidedById = alice.assistantId,
            decidedByName = alice.name,
        )
        val own = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = bob.assistantId,
            groupSpeakerName = bob.name,
            annotations = listOf(decision),
            parts = listOf(UIMessagePart.Text("Bob previous reply")),
        )
        val projected = GroupChatContext(
            speaker = bob,
            members = listOf(alice, bob),
            turnGuidance = "请聚焦回退方案",
        ).project(listOf(own))
        assertTrue(projected.first().annotations.isEmpty())
        assertTrue(projected.last().toText().orEmpty().contains("请聚焦回退方案"))
    }

    @Test
    fun ledgerTracksAllFourLimitsAndPausesClockDuringApproval() {
        var nowMs = 1_000L
        val ledger = GroupDiscussionLedger(
            budget = GroupDiscussionBudget(
                maxTurns = 3,
                maxRequests = 4,
                maxTotalTokens = 10_000,
                maxDurationSeconds = 30,
            ),
            clockMs = { nowMs },
        )
        ledger.resumeClock()
        nowMs += 10_000L
        assertEquals(10, ledger.elapsedSeconds)
        assertNull(ledger.exhaustedReason())

        // Waiting 60s for user tool approval does NOT burn active duration
        ledger.pauseClock()
        nowMs += 60_000L
        assertEquals(10, ledger.elapsedSeconds)
        assertNull(ledger.exhaustedReason())

        ledger.resumeClock()
        ledger.recordAuxiliaryRequest(tokens = 2_000)
        ledger.recordMemberStepDelta(requestsDelta = 3, tokensDelta = 3_000)
        assertEquals(GroupDiscussionStopReason.REQUEST_LIMIT_REACHED, ledger.exhaustedReason())

        val tokenLedger = GroupDiscussionLedger(
            budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 16, maxTotalTokens = 5_000, maxDurationSeconds = 60),
            clockMs = { nowMs },
        )
        tokenLedger.recordAuxiliaryRequest(5_000)
        assertEquals(GroupDiscussionStopReason.TOKEN_LIMIT_REACHED, tokenLedger.exhaustedReason())

        val durationLedger = GroupDiscussionLedger(
            budget = GroupDiscussionBudget(maxTurns = 6, maxRequests = 16, maxTotalTokens = 50_000, maxDurationSeconds = 15),
            clockMs = { nowMs },
        )
        durationLedger.resumeClock()
        nowMs += 15_000L
        assertEquals(GroupDiscussionStopReason.DURATION_LIMIT_REACHED, durationLedger.exhaustedReason())
    }

    @Test
    fun roundRobinStepsRespectCyclesAndMaxTurnsCap() {
        val steps = buildRoundRobinSteps(listOf(alice.assistantId, bob.assistantId, carol.assistantId), cycles = 2, maxTurns = 4)
        assertEquals(4, steps.size)
        assertEquals(listOf(alice.assistantId, bob.assistantId, carol.assistantId, alice.assistantId), steps.map { it.speakerId })
        assertEquals(listOf(1, 1, 1, 2), steps.map { it.roundIndex })
        assertEquals(listOf(1, 2, 3, 4), steps.map { it.turnIndex })
        assertTrue(steps.first().reason.contains("第 1/2 轮"))
    }

    @Test
    fun moderatorParserRejectsInvalidIdsAndNameGuessesWhileAcceptingFencedJson() {
        val candidates = listOf(bob.assistantId, carol.assistantId)

        val validFenced = """
            ```json
            {"action":"speak","next_speaker_id":"${bob.assistantId}","reason":"Bob 擅长架构评审","focus":"指出潜在并发风险"}
            ```
        """.trimIndent()
        val ok = parseModeratorDecision(validFenced, candidates)
        assertNull(ok.error)
        val speak = ok.decision as GroupModeratorDecision.Speak
        assertEquals(bob.assistantId, speak.speakerId)
        assertEquals("Bob 擅长架构评审", speak.reason)
        assertEquals("指出潜在并发风险", speak.focus)

        val finish = parseModeratorDecision("""{"action":"finish","reason":"双方结论已一致"}""", candidates)
        assertEquals(GroupModeratorDecision.Finish("双方结论已一致"), finish.decision)

        // Reject name-only guess
        val byName = parseModeratorDecision("""{"action":"speak","next_speaker_id":"Bob","reason":"点名 Bob"}""", candidates)
        assertNull(byName.decision)
        assertTrue(byName.error.orEmpty().contains("UUID"))

        // Reject speaker outside eligible candidates (e.g. consecutive-repeat or non-member)
        val excluded = parseModeratorDecision("""{"action":"speak","next_speaker_id":"${alice.assistantId}","reason":"让 Alice 连说"}""", candidates)
        assertNull(excluded.decision)
        assertTrue(excluded.error.orEmpty().contains("候选"))

        // Reject garbage
        assertNull(parseModeratorDecision("我觉得 Bob 可以说", candidates).decision)
    }

    @Test
    fun moderatorPromptIsolatesPrivateReasoningAndToolInternals() {
        val secretMsg = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = bob.assistantId,
            groupSpeakerName = bob.name,
            parts = listOf(
                UIMessagePart.Reasoning(reasoning = "BOB_PRIVATE_REASONING_SECRET"),
                UIMessagePart.Tool(toolCallId = "t1", toolName = "group_shell", input = "PRIVATE_TOOL_INPUT", output = listOf(UIMessagePart.Text("PRIVATE_TOOL_OUT"))),
                UIMessagePart.Text("Bob public conclusion"),
            ),
        )
        val prompt = buildModeratorPromptMessages(
            moderator = alice,
            members = listOf(alice, bob),
            eligibleCandidateIds = listOf(bob.assistantId),
            windowMessages = listOf(UIMessage.user("请讨论方案"), secretMsg),
            publicMemory = GroupMemoryBank(
                enabled = true,
                revision = 1L,
                entries = listOf(GroupMemoryEntry(content = "公开约定：保持兼容", revision = 1L, updatedAt = 1_000L)),
            ),
            memoryBudgetTokens = 800,
            turnsCompleted = 1,
            maxTurns = 6,
            requestsUsed = 1,
            maxRequests = 16,
            tokensUsed = 1000,
            maxTotalTokens = 120_000,
            elapsedSeconds = 5,
            maxDurationSeconds = 180,
            recentSpeakers = listOf(bob),
        )
        val serialized = prompt.joinToString("\n") { it.toText().orEmpty() }
        assertTrue(serialized.contains("Bob public conclusion"))
        assertTrue(serialized.contains("公开约定：保持兼容"))
        assertFalse(serialized.contains("BOB_PRIVATE_REASONING_SECRET"))
        assertFalse(serialized.contains("PRIVATE_TOOL_INPUT"))
        assertFalse(serialized.contains("PRIVATE_TOOL_OUT"))
    }
}
