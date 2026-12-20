package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ClaudeReasoningMetadata
import app.androidrik.ai.ui.GoogleInteractionsMetadata
import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.toMetadata
import app.androidrik.rikkahub.data.ai.compression.SignedToolKind
import app.androidrik.rikkahub.data.ai.compression.ThinkingContextLockedException
import app.androidrik.rikkahub.data.ai.compression.pendingSignedToolKind
import app.androidrik.rikkahub.data.ai.compression.CompressionSavings
import app.androidrik.rikkahub.data.ai.compression.TRACE_SECTION_HEADER
import app.androidrik.rikkahub.data.ai.compression.groupSummaryBody
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.data.repository.PrefixPruneResult
import java.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-responsibility-refactoring-2026-12-13 P10b · service/ChatService.kt */
class ChatCompressionControllerTest {

    private val model = Model(modelId = "comp-model", displayName = "Comp", contextLength = 10_000)
    private val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "k")
    private val assistantId = Uuid.random()
    private val assistantId2 = Uuid.random()

    private inner class Harness(
        initialConversation: Conversation,
        private val scope: CoroutineScope,
        private var settings: Settings,
        private val runnerBlock: suspend (CompressionSummaryRequest) -> String = { "Summary of early turns with word-alpha." },
        private val forkWindow: suspend (Uuid) -> Conversation? = { null },
        private val onManualFinished: (Uuid) -> Unit = {},
    ) {
        val events = mutableListOf<String>()
        val sessions = mutableMapOf<Uuid, ConversationSession>()
        val errorReporter = ChatErrorReporter()
        var persistedSummaryId = 100L
        var updateContentResult = true
        var deleteCheckpointResult = true

        private val strings = object : CompressionStrings {
            override val compressErrorTitle = "compress error"
            override val notEnoughMessages = "not enough messages"
            override val notEnoughMessagesKeepRecent = "not enough messages keep recent"
            override val thinkingContextLockedAnthropic = "locked-anthropic"
            override val thinkingContextLockedGemini = "locked-gemini"
        }

        private val convAccess: FakeChatSessionStore = FakeChatSessionStore(
            db = linkedMapOf(initialConversation.id to initialConversation),
            sessions = sessions,
            sessionFactory = { id, _ ->
                ConversationSession(id = id, initial = initialConversation, scope = scope, onIdle = {})
            },
            onUpdateConversationState = { events += "updateConversationState" },
            onHydrateAll = { id ->
                events += "hydrateAll"
                convAccess.updateConversationState(id) { it.copy(nodeSummaries = emptyList()) }
            },
        )

        private val checkpointPersistence = object : CompressionCheckpointPersistence {
            override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary {
                events += "addCompressionCheckpoint"
                return checkpoint.copy(id = persistedSummaryId++)
            }

            override suspend fun trimCompressionCheckpoints(conversationId: Uuid) {
                events += "trimCompressionCheckpoints"
            }

            override suspend fun pruneCompressedPrefix(
                conversationId: Uuid,
                boundaryNodeId: Uuid,
                activeLeafNodeId: Uuid?,
                nodeBodies: List<MessageNode>,
            ): PrefixPruneResult? {
                events += "pruneCompressedPrefix"
                val keepIds = nodeBodies.takeLast(1).map { it.id }.toSet()
                val deleted = nodeBodies.map { it.id }.filterNot { it in keepIds }.toSet()
                return PrefixPruneResult(deletedIds = deleted, fingerprint = "pruned-fp", remainingSummaries = emptyList())
            }

            override suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String): Boolean {
                events += "updateCompressionCheckpointContent:$content"
                return updateContentResult
            }

            override suspend fun deleteCompressionCheckpoint(summaryId: Long): Boolean {
                events += "deleteCompressionCheckpoint"
                return deleteCheckpointResult
            }
        }

        private val runner = CompressionSummaryRunner { _, _, _, _ ->
            CompressionTextHandler { _, messages, _ ->
                val body = runnerBlock(
                    CompressionSummaryRequest(
                        conversationId = initialConversation.id,
                        settings = settings,
                        model = model,
                        provider = provider,
                        followModel = null,
                        messagesToCompress = messages,
                        priorSummary = "",
                        additionalPrompt = "",
                        targetTokens = 256,
                        midTurn = false,
                        groupCompression = false,
                    )
                )
                TextGenerationResult(message = UIMessage.assistant(body))
            }
        }

        val controller = ChatCompressionController(
            appScope = scope,
            awaitSettings = { settings },
            latestSettings = { settings },
            conversations = convAccess,
            checkpoints = checkpointPersistence,
            summaryRunner = runner,
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = errorReporter,
            strings = strings,
            notifyNoticeDelivery = { events += "notifyNoticeDelivery" },
            forkFromCompressionWindow = forkWindow,
            onManualCompressionFinished = { id ->
                events += "onManualCompressionFinished"
                onManualFinished(id)
            },
        )
    }

    private fun multiTurnConversation(
        id: Uuid = Uuid.random(),
        turns: Int = 6,
        groupChat: GroupChatConfig? = null,
    ): Conversation {
        val nodes = (1..turns).map { idx ->
            val msg = if (idx % 2 == 1) {
                UIMessage.user("Question $idx " + "alpha ".repeat(80))
            } else {
                UIMessage.assistant("Answer $idx " + "beta ".repeat(80))
            }
            msg.toMessageNode()
        }
        return Conversation.ofId(id, assistantId).copy(
            messageNodes = nodes,
            activeLeafNodeId = nodes.last().id,
            upstreamConfig = groupChat?.let { UpstreamConversationConfig(groupChat = it) },
        )
    }

    @Test
    fun `compressToCheckpoint preserves midTurn merge, commit, prune, state update, notice, and savings order`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val conv = multiTurnConversation()
        val settings = Settings(
            compressModelId = model.id,
            providers = listOf(provider),
            pruneCompressedPrefix = true,
        )
        val harness = Harness(conv, scope, settings)
        val liveTail = conv.currentMessages.dropLast(1) + UIMessage.assistant("Live tool output tail " + "word-alpha ".repeat(40))
        var reportedSavings: CompressionSavings? = null

        val result = harness.controller.compressToCheckpoint(
            conversationId = conv.id,
            windowTokens = 1_200,
            midTurn = true,
            midTurnMessages = liveTail,
            compressAll = true,
            onSavings = { reportedSavings = it },
        )

        assertTrue(result.isSuccess)
        val saved = result.getOrThrow()!!
        assertEquals("pruned-fp", saved.areaFingerprint)
        assertTrue(reportedSavings != null)
        // Exact execution order: midTurn merge -> add -> trim -> prune -> update state -> notifyNoticeDelivery
        assertEquals(
            listOf(
                "updateConversationState",
                "addCompressionCheckpoint",
                "trimCompressionCheckpoints",
                "pruneCompressedPrefix",
                "updateConversationState",
                "notifyNoticeDelivery",
            ),
            harness.events,
        )
    }

    @Test
    fun `cancellation during summary skips commit while cancellation during midTurn commit finishes under NonCancellable`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val conv = multiTurnConversation()
        val settings = Settings(compressModelId = model.id, providers = listOf(provider))

        val networkGate = CompletableDeferred<Unit>()
        val cancellingHarness = Harness(
            conv, scope, settings,
            runnerBlock = {
                networkGate.complete(Unit)
                awaitCancellation()
            },
        )
        val job1 = launch {
            cancellingHarness.controller.compressToCheckpoint(conv.id, windowTokens = 1_200)
        }
        networkGate.await()
        job1.cancel()
        job1.join()
        assertFalse("commit must NOT run when summary request is cancelled", "addCompressionCheckpoint" in cancellingHarness.events)

        val commitEntered = CompletableDeferred<Unit>()
        val allowFinishCommit = CompletableDeferred<Unit>()
        val commitHarness = Harness(conv, scope, settings)
        // Wrap controller with slow addCompressionCheckpoint to prove NonCancellable protects midTurn commit
        val customController = ChatCompressionController(
            appScope = scope,
            awaitSettings = { settings },
            latestSettings = { settings },
            conversations = FakeChatSessionStore(
                db = linkedMapOf(conv.id to conv),
                sessions = commitHarness.sessions,
                sessionFactory = { id, _ -> ConversationSession(id, conv, scope, {}) },
                onUpdateConversationState = { commitHarness.events += "stateUpdated" },
            ),
            checkpoints = object : CompressionCheckpointPersistence {
                override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary {
                    commitEntered.complete(Unit)
                    allowFinishCommit.await()
                    commitHarness.events += "added"
                    return checkpoint.copy(id = 1L)
                }
                override suspend fun trimCompressionCheckpoints(conversationId: Uuid) {
                    commitHarness.events += "trimmed"
                }
                override suspend fun pruneCompressedPrefix(
                    conversationId: Uuid,
                    boundaryNodeId: Uuid,
                    activeLeafNodeId: Uuid?,
                    nodeBodies: List<MessageNode>,
                ): PrefixPruneResult? = null
                override suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String) = true
                override suspend fun deleteCompressionCheckpoint(summaryId: Long) = true
            },
            summaryRunner = CompressionSummaryRunner { _, _, _, _ ->
                CompressionTextHandler { _, _, _ -> TextGenerationResult(message = UIMessage.assistant("mid-turn summary")) }
            },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = ChatErrorReporter(),
            strings = object : CompressionStrings {
                override val compressErrorTitle = "err"
                override val notEnoughMessages = "short"
                override val notEnoughMessagesKeepRecent = "short-keep"
                override val thinkingContextLockedAnthropic = "locked-anthropic"
                override val thinkingContextLockedGemini = "locked-gemini"
            },
            notifyNoticeDelivery = { commitHarness.events += "notified" },
            forkFromCompressionWindow = { null },
            onManualCompressionFinished = {},
        )
        val job2 = launch {
            customController.compressToCheckpoint(
                conversationId = conv.id,
                windowTokens = 1_200,
                midTurn = true,
                midTurnMessages = conv.currentMessages,
            )
        }
        commitEntered.await()
        job2.cancel()
        allowFinishCommit.complete(Unit)
        job2.join()
        assertTrue("added" in commitHarness.events)
        assertTrue("trimmed" in commitHarness.events)
        assertTrue("stateUpdated" in commitHarness.events)
    }

    @Test
    fun `group compression guards midTurn, active queue, and stale fingerprint`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val groupConfig = GroupChatConfig(
            members = listOf(
                GroupChatMember(assistantId, "Member A"),
                GroupChatMember(assistantId2, "Member B"),
            ),
        )
        val conv = multiTurnConversation(groupChat = groupConfig)
        val settings = Settings(
            compressModelId = model.id,
            providers = listOf(provider),
            assistants = listOf(
                Assistant(id = assistantId, name = "Member A", chatModelId = model.id),
                Assistant(id = assistantId2, name = "Member B", chatModelId = model.id),
            ),
        )
        val harness = Harness(conv, scope, settings)
        val session = harness.sessions.getOrPut(conv.id) { ConversationSession(conv.id, conv, scope, {}) }

        // midTurn disallowed for group chat
        val midTurnErr = harness.controller.compressToCheckpoint(conv.id, windowTokens = 1_200, midTurn = true).exceptionOrNull()
        assertTrue(midTurnErr is IllegalArgumentException)

        // non-empty queue disallowed when !groupRoundStart
        session.messageQueue.enqueue(parts = listOf(app.androidrik.ai.ui.UIMessagePart.Text("queued")))
        val queueErr = harness.controller.compressToCheckpoint(conv.id, windowTokens = 1_200, groupRoundStart = false).exceptionOrNull()
        assertTrue(queueErr is IllegalArgumentException)
        session.messageQueue.clear(paused = false)

        // Mutating conversation during summary fails group fingerprint check inside commit
        var prevId: Uuid? = null
        val groupNodes = (1..10).map { idx ->
            val msg = if (idx % 2 == 1) {
                UIMessage.user("Question $idx " + "alpha ".repeat(80))
            } else {
                UIMessage.assistant("Answer $idx " + "beta ".repeat(80)).copy(groupSpeakerId = assistantId)
            }
            msg.toMessageNode().copy(parentId = prevId).also { prevId = it.id }
        }
        val groupConv = conv.copy(messageNodes = groupNodes, activeLeafNodeId = groupNodes.last().id)
        val staleSession = ConversationSession(groupConv.id, groupConv, scope, {})
        val fpController = ChatCompressionController(
            appScope = scope,
            awaitSettings = { settings },
            latestSettings = { settings },
            conversations = FakeChatSessionStore(
                db = linkedMapOf(groupConv.id to groupConv),
                sessions = linkedMapOf(groupConv.id to staleSession),
            ),
            checkpoints = object : CompressionCheckpointPersistence {
                override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary {
                    error("must not persist stale group checkpoint")
                }
                override suspend fun trimCompressionCheckpoints(conversationId: Uuid) = Unit
                override suspend fun pruneCompressedPrefix(conversationId: Uuid, boundaryNodeId: Uuid, activeLeafNodeId: Uuid?, nodeBodies: List<MessageNode>): PrefixPruneResult? = null
                override suspend fun updateCompressionCheckpointContent(summaryId: Long, content: String) = true
                override suspend fun deleteCompressionCheckpoint(summaryId: Long) = true
            },
            summaryRunner = CompressionSummaryRunner { _, _, _, _ ->
                CompressionTextHandler { _, _, _ ->
                    // Mutate selected message ids while summary is in flight to invalidate v3 area fingerprint
                    staleSession.state.value = staleSession.state.value.copy(
                        messageNodes = staleSession.state.value.messageNodes.map { node ->
                            node.copy(
                                messages = node.messages.map {
                                    it.copy(
                                        id = Uuid.random(),
                                        parts = listOf(app.androidrik.ai.ui.UIMessagePart.Text("mutated")),
                                    )
                                }
                            )
                        }
                    )
                    TextGenerationResult(message = UIMessage.assistant("Group consensus on Question 1 alpha and Answer 2 beta (speaker_id=$assistantId)."))
                }
            },
            manualCompressRegistry = ManualCompressionRegistry(),
            errorReporter = ChatErrorReporter(),
            strings = object : CompressionStrings {
                override val compressErrorTitle = "err"
                override val notEnoughMessages = "short"
                override val notEnoughMessagesKeepRecent = "short-keep"
                override val thinkingContextLockedAnthropic = "locked-anthropic"
                override val thinkingContextLockedGemini = "locked-gemini"
            },
            notifyNoticeDelivery = {},
            forkFromCompressionWindow = { null },
            onManualCompressionFinished = {},
        )
        val fpErr = fpController.compressToCheckpoint(groupConv.id, windowTokens = 1_200, retainRatio = 0.05, groupRoundStart = true).exceptionOrNull()
        assertTrue("expected stale group fingerprint error, got=$fpErr", fpErr is IllegalArgumentException && fpErr.message?.contains("群聊历史已变化") == true)
    }

    @Test
    fun `deleteCompressionCheckpoint rejects generating session and hydrates sparse session after deletion`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val base = multiTurnConversation()
        val sparseSummaries = (base.messageNodes + UIMessage.user("archived").toMessageNode()).mapIndexed { idx, node ->
            app.androidrik.rikkahub.data.model.NodeSummary(
                id = node.id,
                parentId = node.parentId,
                nodeIndex = idx,
                messageBytes = 100L,
            )
        }
        val conv = base.copy(
            nodeSummaries = sparseSummaries,
            compressionSummaries = listOf(CompressionSummary(id = 42L, conversationId = base.id, content = "s", messageCount = 4)),
        )
        val settings = Settings(compressModelId = model.id, providers = listOf(provider))
        val harness = Harness(conv, scope, settings)
        val session = harness.sessions.getOrPut(conv.id) { ConversationSession(conv.id, conv, scope, {}) }

        val activeJob = scope.launch { awaitCancellation() }
        session.setJob(activeJob)
        assertFalse(harness.controller.deleteCompressionCheckpoint(conv.id, 42L))
        activeJob.cancel()
        activeJob.join()

        assertTrue(harness.controller.deleteCompressionCheckpoint(conv.id, 42L))
        assertTrue(session.state.value.compressionSummaries.isEmpty())
        assertFalse(session.state.value.isSparse)
        assertTrue("hydrateAll" in harness.events)
    }

    @Test
    fun `updateCompressionSummaryContent guards busy group chat and preserves group summary envelope`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val groupConfig = GroupChatConfig(
            members = listOf(
                GroupChatMember(assistantId, "A"),
                GroupChatMember(assistantId2, "B"),
            ),
        )
        val convId = Uuid.random()
        val initialEnvelope = app.androidrik.rikkahub.data.ai.compression.groupSummaryEnvelope("Old body", emptyList(), "")
        val conv = multiTurnConversation(id = convId, groupChat = groupConfig).copy(
            compressionSummaries = listOf(CompressionSummary(id = 7L, conversationId = convId, content = initialEnvelope, messageCount = 2)),
        )
        val settings = Settings(compressModelId = model.id, providers = listOf(provider))
        val harness = Harness(conv, scope, settings)
        val session = harness.sessions.getOrPut(convId) { ConversationSession(convId, conv, scope, {}) }

        session.messageQueue.enqueue(parts = listOf(app.androidrik.ai.ui.UIMessagePart.Text("queued")))
        assertFalse(harness.controller.updateCompressionSummaryContent(convId, 7L, "New body"))
        session.messageQueue.clear(paused = false)

        assertTrue(harness.controller.updateCompressionSummaryContent(convId, 7L, "New edited body"))
        val updatedContent = session.state.value.compressionSummaries.single().content
        assertEquals("New edited body", groupSummaryBody(updatedContent))
    }

    @Test
    fun `startManualCompression deduplicates identical active params, emits fork events, and notifies on completion`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val conv = multiTurnConversation()
        val forkId = Uuid.random()
        val forked = Conversation.ofId(forkId, assistantId)
        val gate = CompletableDeferred<Unit>()
        var runnerCalls = 0
        val settings = Settings(compressModelId = model.id, providers = listOf(provider))
        val harness = Harness(
            conv, scope, settings,
            runnerBlock = {
                if (++runnerCalls == 1) gate.await()
                "Manual summary"
            },
            forkWindow = { forked },
        )
        val collectedEvents = mutableListOf<CompressionEvent>()
        val collector = launch(Dispatchers.Unconfined) {
            harness.controller.compressionEvents.collect { collectedEvents += it }
        }

        val params = ManualCompressionParams(
            conversationId = conv.id,
            windowTokens = 1_200,
            continueInNewWindow = true,
        )
        harness.controller.startManualCompression(params)
        harness.controller.startManualCompression(params) // duplicate must be ignored
        assertTrue(harness.controller.isManualCompressionActive(conv.id))

        gate.complete(Unit)
        while (harness.controller.isManualCompressionActive(conv.id)) {
            delay(5)
        }
        delay(20)
        collector.cancel()

        assertEquals(1, harness.events.count { it == "addCompressionCheckpoint" })
        assertTrue(collectedEvents.any { it is CompressionEvent.SavedTokens && it.conversationId == conv.id })
        assertTrue(collectedEvents.any { it is CompressionEvent.ForkReady && it.forkId == forkId })
        assertTrue("onManualCompressionFinished" in harness.events)
        assertNull(harness.controller.compressionStates.value[conv.id])
    }

    @Test
    fun `maybeAutoCompress joins active pre-compress job before checking threshold`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val smallModel = Model(modelId = "small-comp", displayName = "Small", contextLength = 1_200)
        val smallProvider = ProviderSetting.OpenAI(models = listOf(smallModel), apiKey = "k")
        val conv = multiTurnConversation()
        val settings = Settings(
            autoCompressEnabled = true,
            autoCompressThresholdPercent = 10,
            autoCompressRetainPercent = 20,
            compressModelId = smallModel.id,
            chatModelId = smallModel.id,
            providers = listOf(smallProvider),
        )
        var compressCalls = 0
        val preGate = CompletableDeferred<Unit>()
        val harness = Harness(
            conv, scope, settings,
            runnerBlock = {
                compressCalls++
                if (compressCalls == 1) preGate.await()
                "Compressed once"
            },
        )
        val session = harness.sessions.getOrPut(conv.id) { ConversationSession(conv.id, conv, scope, {}) }
        harness.controller.maybePreCompress(conv.id)
        var autoDone = false
        // Below threshold, a missing join returns immediately instead of blocking on the compression mutex.
        val autoJob = launch(start = CoroutineStart.UNDISPATCHED) {
            harness.controller.maybeAutoCompress(conv.id, settings, smallModel.copy(contextLength = 128_000))
            autoDone = true
        }
        assertFalse("maybeAutoCompress must wait for active pre-compress job", autoDone)
        preGate.complete(Unit)
        autoJob.join()
        assertTrue(autoDone)
        assertTrue(session.state.value.compressionSummaries.isNotEmpty())
    }

    @Test(timeout = 30_000)
    fun `maybePreCompress cleanup uses ABA-safe removal so finished older job never evicts successor`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val smallModel = Model(modelId = "small-comp", displayName = "Small", contextLength = 1_200)
        val smallProvider = ProviderSetting.OpenAI(models = listOf(smallModel), apiKey = "k")
        val conv = multiTurnConversation()
        val settings = Settings(
            autoCompressEnabled = true,
            autoCompressThresholdPercent = 10,
            autoCompressRetainPercent = 20,
            compressModelId = smallModel.id,
            chatModelId = smallModel.id,
            providers = listOf(smallProvider),
        )
        var compressCalls = 0
        val job1Entered = CompletableDeferred<Unit>()
        val job1InCleanup = CompletableDeferred<Unit>()
        val job1ReleaseCleanup = CompletableDeferred<Unit>()
        val job2Entered = CompletableDeferred<Unit>()
        val job2Cancelled = CompletableDeferred<Unit>()
        val harness = Harness(
            conv, scope, settings,
            runnerBlock = {
                compressCalls++
                if (compressCalls == 1) {
                    try {
                        job1Entered.complete(Unit)
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            job1InCleanup.complete(Unit)
                            job1ReleaseCleanup.await()
                        }
                    }
                } else {
                    job2Entered.complete(Unit)
                    try {
                        awaitCancellation()
                    } catch (cancelled: CancellationException) {
                        job2Cancelled.complete(Unit)
                        throw cancelled
                    }
                }
            },
        )
        harness.sessions.getOrPut(conv.id) { ConversationSession(conv.id, conv, scope, {}) }

        harness.controller.maybePreCompress(conv.id)
        job1Entered.await()

        val cancelJob = launch { harness.controller.cancelAndJoinPreCompress(conv.id) }
        job1InCleanup.await()

        // Start successor job2 before job1 leaves its cleanup and runs finally { preCompressJobs.remove(id, job) }.
        harness.controller.maybePreCompress(conv.id)
        job1ReleaseCleanup.complete(Unit)
        cancelJob.join()
        job2Entered.await()

        // Only the registry can reach job2. Starting another compression here would mask a lost mapping.
        try {
            harness.controller.cancelAndJoinPreCompress(conv.id)
            assertTrue("old cleanup removed the successor", job2Cancelled.isCompleted)
            assertEquals(2, compressCalls)
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    private fun signedToolConversation(
        reasoningMetadata: kotlinx.serialization.json.JsonObject? = null,
        toolMetadata: kotlinx.serialization.json.JsonObject? = null,
        textMetadata: kotlinx.serialization.json.JsonObject? = null,
        executed: Boolean = false,
        finalText: String? = null,
    ): Conversation {
        val base = multiTurnConversation()
        val parts = buildList {
            if (textMetadata != null) add(UIMessagePart.Text("signed text", metadata = textMetadata))
            if (reasoningMetadata != null) add(UIMessagePart.Reasoning("thinking", metadata = reasoningMetadata))
            add(
                UIMessagePart.Tool(
                    toolCallId = "toolu_signed",
                    toolName = "device_info",
                    input = "{}",
                    output = if (executed) listOf(UIMessagePart.Text("done")) else emptyList(),
                    metadata = toolMetadata,
                )
            )
            finalText?.let { add(UIMessagePart.Text(it)) }
        }
        val node = UIMessage(role = MessageRole.ASSISTANT, parts = parts).toMessageNode()
        return base.copy(messageNodes = base.messageNodes + node, activeLeafNodeId = node.id)
    }

    @Test
    fun `compressToCheckpoint and preview reject pending signed tool round with protocol code and message`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val settings = Settings(compressModelId = model.id, providers = listOf(provider))

        val anthropicConv = signedToolConversation(
            reasoningMetadata = ClaudeReasoningMetadata(signature = "sig").toMetadata(),
        )
        val anthropicHarness = Harness(anthropicConv, scope, settings)
        val anthropicHex = pendingSignedToolKind(anthropicConv.currentMessages)
        assertEquals(SignedToolKind.ANTHROPIC, anthropicHex)
        val result = anthropicHarness.controller.compressToCheckpoint(anthropicConv.id, windowTokens = 1_200)
        val error = result.exceptionOrNull()
        assertTrue("expected lock failure, got $error", error is ThinkingContextLockedException)
        assertEquals("ANTHROPIC_THINKING_CONTEXT_LOCKED", (error as ThinkingContextLockedException).code)
        assertEquals("locked-anthropic", error.message)
        assertTrue("locked compression must not run summary/persistence", anthropicHarness.events.isEmpty())
        val previewError = runCatching {
            anthropicHarness.controller.previewCompressionPlan(anthropicConv.id, windowTokens = 1_200)
        }.exceptionOrNull()
        assertTrue(previewError is ThinkingContextLockedException)
        assertEquals("locked-anthropic", previewError?.message)

        val geminiConv = signedToolConversation(
            toolMetadata = GoogleThoughtMetadata(thoughtSignature = "gsig").toMetadata(),
        )
        val geminiHarness = Harness(geminiConv, scope, settings)
        val geminiError = geminiHarness.controller.compressToCheckpoint(geminiConv.id, windowTokens = 1_200)
            .exceptionOrNull()
        assertTrue(geminiError is ThinkingContextLockedException)
        assertEquals("GEMINI_THINKING_CONTEXT_LOCKED", (geminiError as ThinkingContextLockedException).code)
        assertEquals("locked-gemini", geminiError.message)

        val interactionsConv = signedToolConversation(
            toolMetadata = GoogleInteractionsMetadata(signature = "isig").toMetadata(),
        )
        assertEquals(SignedToolKind.GEMINI, pendingSignedToolKind(interactionsConv.currentMessages))
    }

    @Test
    fun `preview and compression succeed after a signed tool and answer share a message`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val conv = signedToolConversation(
                reasoningMetadata = ClaudeReasoningMetadata(signature = "sig").toMetadata(),
                executed = true,
                finalText = "Done",
            )
            val settings = Settings(compressModelId = model.id, providers = listOf(provider))
            val harness = Harness(conv, scope, settings)

            harness.controller.previewCompressionPlan(conv.id, windowTokens = 1_200)
            val result = harness.controller.compressToCheckpoint(conv.id, windowTokens = 1_200, compressAll = true)
            assertTrue(result.getOrThrow() != null)
            assertTrue("addCompressionCheckpoint" in harness.events)
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    @Test
    fun `maybeAutoCompress and maybePreCompress skip signed tool round quietly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val smallModel = Model(modelId = "small-signed", displayName = "Small", contextLength = 200)
        val smallProvider = ProviderSetting.OpenAI(models = listOf(smallModel), apiKey = "k")
        val settings = Settings(
            autoCompressEnabled = true,
            autoCompressThresholdPercent = 10,
            autoCompressRetainPercent = 20,
            compressModelId = smallModel.id,
            chatModelId = smallModel.id,
            providers = listOf(smallProvider),
        )
        val conv = signedToolConversation(
            reasoningMetadata = ClaudeReasoningMetadata(signature = "sig").toMetadata(),
        )
        var compressCalls = 0
        val harness = Harness(
            conv, scope, settings,
            runnerBlock = {
                compressCalls++
                "should not summarize"
            },
        )
        harness.sessions.getOrPut(conv.id) { ConversationSession(conv.id, conv, scope, {}) }

        harness.controller.maybeAutoCompress(conv.id, settings, smallModel)
        harness.controller.maybePreCompress(conv.id)

        assertEquals(0, compressCalls)
        assertTrue("skipped auto compression must not surface errors", harness.errorReporter.errors.value.isEmpty())
        assertTrue(harness.events.isEmpty())
    }
}
