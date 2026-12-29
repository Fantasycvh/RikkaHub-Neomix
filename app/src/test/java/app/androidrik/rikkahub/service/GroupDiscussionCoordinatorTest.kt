package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupDiscussionConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.captureParameters
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.resolveDirectGroupMentions
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-responsibility-refactoring-2026-12-13 P11c · service/ChatService.kt */
class GroupDiscussionCoordinatorTest {

    private val model = Model(modelId = "group-model", displayName = "Group", contextLength = 8_000)
    private val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "k")
    private val speakerA = Uuid.random()
    private val speakerB = Uuid.random()

    private fun testSettings(autoCompress: Boolean = false): Settings = Settings(
        init = false,
        chatModelId = model.id,
        providers = listOf(provider),
        autoCompressEnabled = autoCompress,
        autoCompressThresholdPercent = 50,
        autoCompressTargetTokens = 200,
        autoCompressRetainPercent = 20,
        assistants = listOf(
            Assistant(id = speakerA, name = "Alice", chatModelId = model.id),
            Assistant(id = speakerB, name = "Bob", chatModelId = model.id),
        ),
    )

    private fun groupConversation(settings: Settings): Conversation {
        val convId = Uuid.random()
        val config = GroupChatConfig(
            members = listOf(
                GroupChatMember(speakerA, "Alice"),
                GroupChatMember(speakerB, "Bob"),
            ),
            selectedSpeakerId = speakerA,
        )
        val userNode = UIMessage.user("Please discuss this problem " + "word ".repeat(30)).toMessageNode()
        return Conversation.ofId(convId, speakerA).copy(
            messageNodes = listOf(userNode),
            activeLeafNodeId = userNode.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = config),
        )
    }

    private fun groupConversationWithHistory(settings: Settings): Conversation {
        var prevId: Uuid? = null
        val nodes = (1..10).map { idx ->
            val msg = if (idx % 2 == 1) {
                UIMessage.user("Turn $idx " + "alpha ".repeat(500))
            } else {
                UIMessage.assistant("Reply $idx " + "beta ".repeat(500)).copy(groupSpeakerId = speakerA, groupSpeakerName = "Alice")
            }
            msg.toMessageNode().copy(parentId = prevId).also { prevId = it.id }
        }
        val config = GroupChatConfig(
            members = listOf(
                GroupChatMember(speakerA, "Alice"),
                GroupChatMember(speakerB, "Bob"),
            ),
            selectedSpeakerId = speakerA,
        )
        return Conversation.ofId(Uuid.random(), speakerA).copy(
            messageNodes = nodes,
            activeLeafNodeId = nodes.last().id,
            upstreamConfig = UpstreamConversationConfig(groupChat = config),
        )
    }

    @Test
    fun `requestGroupReply enforces guards, rotates turn token before launch, runs round, and emits done`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = testSettings()
        val conv = groupConversation(settings)
        val session = ConversationSession(conv.id, conv, scope, {})
        val errorReporter = ChatErrorReporter()
        val manualCompressRegistry = ManualCompressionRegistry()
        val doneEvents = mutableListOf<Uuid>()
        val memberCalls = mutableListOf<Uuid?>()

        val coordinator = GroupDiscussionCoordinator(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(sessions = linkedMapOf(conv.id to session), sessionScope = scope),
            compressForGroupRound = GroupRoundCompressor { _, _, _, _, _, _ -> Result.success(null) },
            completeModerator = GroupModeratorCompleter { _, _, _, _, _, _, _ -> error("unused") },
            completeMemberTurn = GroupMemberTurnExecutor { _, groupSpeakerId, _, _, _, _, _, _ ->
                memberCalls += groupSpeakerId
                val replyNode = UIMessage.assistant("Alice reply").copy(groupSpeakerId = groupSpeakerId, groupSpeakerName = "Alice").toMessageNode()
                val cur = session.state.value
                session.state.value = cur.copy(
                    messageNodes = cur.messageNodes + replyNode.copy(parentId = cur.activeLeafNodeId),
                    activeLeafNodeId = replyNode.id,
                )
            },
            errorReporter = errorReporter,
            onGenerationDone = { doneEvents += it },
            manualCompressRegistry = manualCompressRegistry,
        )

        // Unknown speaker rejected
        assertTrue(runCatching { coordinator.requestGroupReply(conv.id, Uuid.random()) }.isFailure)

        // Busy session rejected
        val activeJob: Job = scope.launch { awaitCancellation() }
        session.setJob(activeJob)
        assertTrue(runCatching { coordinator.requestGroupReply(conv.id, speakerA) }.isFailure)
        activeJob.cancel()

        // Active manual compression rejected
        manualCompressRegistry.replace(conv.id, Job(), ManualCompressionParams(conv.id, 1_000))
        assertTrue(runCatching { coordinator.requestGroupReply(conv.id, speakerA) }.isFailure)
        manualCompressRegistry.cancel(conv.id)

        val ownerBefore = session.backgroundTaskOwner
        val revBefore = session.turnRevision.value
        coordinator.requestGroupReply(conv.id, speakerA)
        session.getJob()?.join()

        assertEquals(revBefore + 1, session.turnRevision.value)
        assertFalse(session.backgroundTaskOwner == ownerBefore)
        assertEquals(listOf<Uuid?>(speakerA), memberCalls)
        assertEquals(listOf(conv.id), doneEvents)
    }

    @Test
    fun `runGroupRound halts on pending tool approval and continues when resumed`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = testSettings()
        val conv = groupConversation(settings)
        val session = ConversationSession(conv.id, conv, scope, {})
        val errorReporter = ChatErrorReporter()
        val calls = mutableListOf<Pair<Uuid?, Boolean>>()
        val p1 = conv.groupChat!!.captureParameters(settings, speakerA)
        val p2 = conv.groupChat!!.captureParameters(settings, speakerB)
        var pendingOnFirst = true

        val coordinator = GroupDiscussionCoordinator(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(sessions = linkedMapOf(conv.id to session), sessionScope = scope),
            compressForGroupRound = GroupRoundCompressor { _, _, _, _, _, _ -> Result.success(null) },
            completeModerator = GroupModeratorCompleter { _, _, _, _, _, _, _ -> error("unused") },
            completeMemberTurn = GroupMemberTurnExecutor { _, speakerId, _, resumeGroupTools, _, _, _, _ ->
                calls += speakerId to resumeGroupTools
                val cur = session.state.value
                val msg = if (speakerId == speakerA && pendingOnFirst) {
                    pendingOnFirst = false
                    UIMessage(
                        role = app.androidrik.ai.core.MessageRole.ASSISTANT,
                        parts = listOf(
                            UIMessagePart.Tool(
                                toolCallId = "tc1",
                                toolName = "group_workspace",
                                input = "{}",
                                approvalState = ToolApprovalState.Pending,
                            )
                        ),
                        groupSpeakerId = speakerA,
                    )
                } else {
                    UIMessage.assistant("Completed $speakerId").copy(groupSpeakerId = speakerId)
                }
                val node = msg.toMessageNode().copy(parentId = cur.activeLeafNodeId)
                session.state.value = cur.copy(messageNodes = cur.messageNodes + node, activeLeafNodeId = node.id)
            },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = errorReporter,
            onGenerationDone = {},
        )

        val round = GroupReplyRound(listOf(p1, p2))
        coordinator.runGroupRound(conv.id, round, resumeFirst = false)
        // Paused after speakerA emitted pending tool call
        assertEquals(0, round.index)
        assertEquals(listOf<Pair<Uuid?, Boolean>>(speakerA to false), calls)
        assertNotNull(session.groupReplyRound)

        // Simulate user approving the pending tool call before resumeAfterGroupApproval
        session.state.value = session.state.value.let { cur ->
            cur.copy(
                messageNodes = cur.messageNodes.map { node ->
                    node.copy(
                        messages = node.messages.map { message ->
                            message.copy(
                                parts = message.parts.map { part ->
                                    if (part is UIMessagePart.Tool) part.copy(approvalState = ToolApprovalState.Approved)
                                    else part
                                }
                            )
                        }
                    )
                }
            )
        }
        // Resuming after approval finishes speakerA then advances to speakerB
        coordinator.resumeAfterGroupApproval(conv.id, speakerA, approved = true)
        assertNull(session.groupReplyRound)
        assertEquals(
            listOf<Pair<Uuid?, Boolean>>(
                speakerA to false,
                speakerA to true,
                speakerB to false,
            ),
            calls,
        )
    }

    @Test
    fun `resumeAfterGroupApproval stops discussion on denied tool and falls back when no active round`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = testSettings()
        val conv = groupConversation(settings)
        val session = ConversationSession(conv.id, conv, scope, {})
        val errorReporter = ChatErrorReporter()
        val calls = mutableListOf<Pair<Uuid?, Boolean>>()

        val p1 = conv.groupChat!!.captureParameters(settings, speakerA)
        val p2 = conv.groupChat!!.captureParameters(settings, speakerB)
        val discussion = GroupDiscussionSession(
            mode = GroupReplyMode.ROUND_ROBIN,
            config = GroupDiscussionConfig(),
            roster = listOf(GroupChatMember(speakerA, "Alice"), GroupChatMember(speakerB, "Bob")),
            parametersByMember = mapOf(speakerA to p1, speakerB to p2),
            clockMs = { 1_000L },
        )
        discussion.currentSpeaker = p1
        session.groupDiscussionSession = discussion

        val coordinator = GroupDiscussionCoordinator(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(sessions = linkedMapOf(conv.id to session), sessionScope = scope),
            compressForGroupRound = GroupRoundCompressor { _, _, _, _, _, _ -> Result.success(null) },
            completeModerator = GroupModeratorCompleter { _, _, _, _, _, _, _ ->
                TextGenerationResult(message = UIMessage.assistant("{}"))
            },
            completeMemberTurn = GroupMemberTurnExecutor { _, speakerId, _, resumeGroupTools, _, _, _, _ ->
                calls += speakerId to resumeGroupTools
                val cur = session.state.value
                val node = UIMessage.assistant("resumed").copy(groupSpeakerId = speakerId).toMessageNode().copy(parentId = cur.activeLeafNodeId)
                session.state.value = cur.copy(messageNodes = cur.messageNodes + node, activeLeafNodeId = node.id)
            },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = errorReporter,
            onGenerationDone = {},
        )

        // Requires non-null speakerId
        assertTrue(runCatching { coordinator.resumeAfterGroupApproval(conv.id, speakerId = null, approved = true) }.isFailure)

        // Denied tool sets stopAfterCurrent & TOOL_DENIED and resumes only the current speaker
        coordinator.resumeAfterGroupApproval(conv.id, speakerA, approved = false)
        assertTrue(discussion.stopAfterCurrent)
        assertEquals(GroupDiscussionStopReason.TOOL_DENIED, discussion.stopAfterCurrentReason)
        assertNull(session.groupDiscussionSession)

        // Fallback when neither discussion nor round is active calls completeMemberTurn directly
        calls.clear()
        coordinator.resumeAfterGroupApproval(conv.id, speakerB, approved = true)
        assertEquals(listOf<Pair<Uuid?, Boolean>>(speakerB to true), calls)
    }

    @Test
    fun `prepareGroupRound compresses on tightest budget and restores status, and state dismissal respects active flag`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = testSettings(autoCompress = true)
        val conv = groupConversationWithHistory(settings)
        val session = ConversationSession(conv.id, conv, scope, {})
        val observedStatuses = mutableListOf<String?>()
        var compressedCalled = false

        val coordinator = GroupDiscussionCoordinator(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(sessions = linkedMapOf(conv.id to session), sessionScope = scope),
            compressForGroupRound = GroupRoundCompressor { _, _, _, _, _, _ ->
                observedStatuses += session.processingStatus.value
                compressedCalled = true
                // Shrink conversation so post-compression fits check succeeds
                val last = session.state.value.messageNodes.last().let {
                    it.copy(messages = listOf(UIMessage.user("short")))
                }
                session.state.value = session.state.value.copy(messageNodes = listOf(last), activeLeafNodeId = last.id)
                Result.success(null)
            },
            completeModerator = GroupModeratorCompleter { _, _, _, _, _, _, _ -> error("unused") },
            completeMemberTurn = GroupMemberTurnExecutor { _, _, _, _, _, _, _, _ -> },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = ChatErrorReporter(),
            onGenerationDone = {},
        )

        coordinator.prepareGroupRound(
            conv.id,
            settings,
            listOf(
                conv.groupChat!!.captureParameters(settings, speakerA),
                conv.groupChat!!.captureParameters(settings, speakerB),
            ),
        )
        assertTrue(compressedCalled)
        assertEquals(listOf<String?>("正在压缩群公开历史"), observedStatuses)
        assertNull(session.processingStatus.value)

        // observeGroupDiscussionState / dismissGroupDiscussionState only dismiss when active == false
        val stateFlow = coordinator.observeGroupDiscussionState(conv.id)
        session.groupDiscussionState.value = GroupDiscussionState(
            mode = GroupReplyMode.ROUND_ROBIN,
            active = true,
            phase = GroupDiscussionPhase.SPEAKING,
            turnsCompleted = 0,
            maxTurns = 4,
            requestsUsed = 1,
            maxRequests = 10,
            tokensUsed = 100,
            maxTotalTokens = 1000,
            elapsedSeconds = 1,
            maxDurationSeconds = 60,
        )
        coordinator.dismissGroupDiscussionState(conv.id)
        assertNotNull(stateFlow.value)

        session.groupDiscussionState.value = GroupDiscussionState(
            mode = GroupReplyMode.ROUND_ROBIN,
            active = false,
            phase = GroupDiscussionPhase.FINISHED,
            turnsCompleted = 1,
            maxTurns = 4,
            requestsUsed = 1,
            maxRequests = 10,
            tokensUsed = 100,
            maxTotalTokens = 1000,
            elapsedSeconds = 1,
            maxDurationSeconds = 60,
            stopReason = GroupDiscussionStopReason.COMPLETED,
        )
        coordinator.dismissGroupDiscussionState(conv.id)
        assertNull(stateFlow.value)
    }

    @Test
    fun `queued direct mention overrides round-robin or moderated mode without mutating group config`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = testSettings()
        val discussionConfig = GroupChatConfig(
            members = listOf(
                GroupChatMember(speakerA, "Alice"),
                GroupChatMember(speakerB, "Bob"),
            ),
            selectedSpeakerId = speakerA,
            replyMode = GroupReplyMode.ROUND_ROBIN,
            discussion = GroupDiscussionConfig(roundRobinCycles = 2),
        )
        val userNode = UIMessage.user("@Bob 请直接回答").toMessageNode()
        val conv = Conversation.ofId(Uuid.random(), speakerA).copy(
            messageNodes = listOf(userNode),
            activeLeafNodeId = userNode.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = discussionConfig),
        )
        val session = ConversationSession(conv.id, conv, scope, {})
        val spokenIds = mutableListOf<Uuid?>()

        val coordinator = GroupDiscussionCoordinator(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(sessions = linkedMapOf(conv.id to session), sessionScope = scope),
            compressForGroupRound = GroupRoundCompressor { _, _, _, _, _, _ -> error("unused") },
            completeModerator = GroupModeratorCompleter { _, _, _, _, _, _, _ -> error("unused that round-robin/moderated ran") },
            completeMemberTurn = GroupMemberTurnExecutor { _, speakerId, _, _, _, _, _, _ ->
                spokenIds += speakerId
                val cur = session.state.value
                val replyNode = UIMessage.assistant("Direct reply")
                    .copy(groupSpeakerId = speakerId, groupSpeakerName = "Bob")
                    .toMessageNode()
                    .copy(parentId = cur.activeLeafNodeId)
                session.state.value = cur.copy(
                    messageNodes = cur.messageNodes + replyNode,
                    activeLeafNodeId = replyNode.id,
                )
            },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = ChatErrorReporter(),
            onGenerationDone = {},
        )

        val mentioned = resolveDirectGroupMentions(
            userNode.currentMessage.parts,
            discussionConfig.members,
            settings.assistants,
        )
        assertEquals(listOf(speakerB), mentioned)
        val queued = QueuedMessage(
            parts = userNode.currentMessage.parts,
            groupSpeakers = mentioned,
            groupParameters = mentioned.map { discussionConfig.captureParameters(settings, it) },
            groupReplyMode = GroupReplyMode.SELECTED,
            groupDiscussion = discussionConfig.discussion,
        )
        coordinator.executeQueuedGroupReply(conv.id, settings, discussionConfig, queued)

        assertEquals(listOf(speakerB), spokenIds)
        assertEquals(GroupReplyMode.ROUND_ROBIN, session.state.value.groupChat?.replyMode)
    }
}
