package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.LoopGateConfig
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-responsibility-refactoring-2026-12-13 P14 · service/ChatService.kt */
class ChatMessageDispatcherTest {

    private val assistantId = Uuid.random()
    private val secondAssistantId = Uuid.random()

    private inner class Harness(
        initialConversation: Conversation,
        var settings: Settings = Settings(assistants = listOf(Assistant(id = initialConversation.assistantId))),
        val dispatchImmediately: Boolean = true,
    ) {
        val sessions = linkedMapOf<Uuid, ConversationSession>()
        val db = linkedMapOf(initialConversation.id to initialConversation)
        val events = mutableListOf<String>()
        val deletedUrls = mutableListOf<String>()
        val persistedFileUrls = mutableSetOf<String>()
        val draftUrls = mutableSetOf<String>()
        var hasDraftAsync = false
        var hasDraftSync = false
        val manualCompressRegistry = ManualCompressionRegistry()
        val auxJobs = AuxJobRegistry()
        val errorReporter = ChatErrorReporter()

        fun armAuxJob(conversationId: Uuid = db.keys.first()) {
            val job = Job()
            job.invokeOnCompletion { events += "cancelAuxJobs" }
            auxJobs.replace(conversationId, AuxJobRegistry.Kind.TITLE, job)
        }

        fun setManualCompressing(conversationId: Uuid, active: Boolean) {
            if (active) {
                manualCompressRegistry.replace(conversationId, Job(), ManualCompressionParams(conversationId, 1_000))
            } else {
                manualCompressRegistry.cancel(conversationId)
            }
        }

        private val testDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                events += "scope.dispatch"
                if (dispatchImmediately) block.run()
            }
        }
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)

        var stopGenerationHook: suspend (Uuid, Boolean, InterruptReason, Boolean) -> Unit =
            { id, persist, reason, preserve ->
                events += "stopGeneration(persist=$persist,reason=$reason,preserve=$preserve)"
                val s = sessions[id]
                s?.setJob(null)
            }

        var finishPendingHook: suspend (Uuid, InterruptReason) -> Unit = { _, reason ->
            val s = sessions.values.firstOrNull()
            events += "finishInterruptedPendingTools(reason=$reason,owner=${s?.backgroundTaskOwner},gate=${s?.turnLoopGate != null},phone=${s?.phoneUseAllowedForTurn})"
        }

        var completeReplyHook: suspend (Uuid) -> Unit = { id ->
            events += "completeSingleReply"
            val cur = db.getValue(id)
            val replyNode = UIMessage.assistant("bot reply").toMessageNode()
                .copy(parentId = cur.pathNodes().lastOrNull()?.id)
            val next = cur.copy(messageNodes = cur.messageNodes + replyNode, activeLeafNodeId = replyNode.id)
            db[id] = next
            sessions[id]?.state?.value = next
        }

        var executeGroupHook: suspend (Uuid, Settings, GroupChatConfig, QueuedMessage) -> Unit =
            { id, _, _, q ->
                events += "executeQueuedGroupReply(speakers=${q.groupSpeakers.size})"
                val cur = db.getValue(id)
                val replyNode = UIMessage.assistant("group reply").toMessageNode()
                    .copy(parentId = cur.pathNodes().lastOrNull()?.id)
                val next = cur.copy(messageNodes = cur.messageNodes + replyNode, activeLeafNodeId = replyNode.id)
                db[id] = next
                sessions[id]?.state?.value = next
            }

        var noticeHook: () -> Unit = {}

        val dispatcher = ChatMessageDispatcher(
            appScope = scope,
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(
                db = db,
                sessions = sessions,
                defaultAssistantId = assistantId,
                onPutStreamingConversation = { _, _ -> events += "putStreamingConversation" },
                onSaveConversation = { _, conversation -> events += "saveConversation:${conversation.messageNodes.size}" },
            ),
            attachments = object : MessageDispatcherAttachmentStore {
                override suspend fun hasDraft(conversationId: Uuid): Boolean = hasDraftAsync
                override fun hasDraftImmediate(conversationId: Uuid): Boolean = hasDraftSync
                override suspend fun hasPersistedFileReference(url: String): Boolean = url in persistedFileUrls
                override fun allDraftReferencedLocalFileUrls(): Set<String> = draftUrls.toSet()
                override fun deleteChatFileUrls(urls: List<String>) {
                    events += "deleteChatFileUrls:${urls.size}"
                    deletedUrls += urls
                }
            },
            turnHooks = object : MessageDispatcherTurnHooks {
                override suspend fun stopGeneration(
                    session: ConversationSession,
                    persistStoppedContent: Boolean,
                    reason: InterruptReason,
                    preserveTasks: Boolean,
                ) = stopGenerationHook(session.id, persistStoppedContent, reason, preserveTasks)

                override suspend fun finishInterruptedPendingTools(conversationId: Uuid, reason: InterruptReason) =
                    finishPendingHook(conversationId, reason)

                override suspend fun beforeUserTurn(session: ConversationSession) {
                    events += "beforeUserTurn"
                }

                override fun requestNoticeDelivery() {
                    events += "requestNoticeDelivery"
                    noticeHook()
                }

                override suspend fun completeSingleReply(conversationId: Uuid, interactive: Boolean) =
                    completeReplyHook(conversationId)

                override suspend fun executeQueuedGroupReply(
                    conversationId: Uuid,
                    settings: Settings,
                    group: GroupChatConfig,
                    queued: QueuedMessage,
                ) = executeGroupHook(conversationId, settings, group, queued)

                override suspend fun bridgeScheduledMemoryApprovals(session: ConversationSession, turnOwner: String) {
                    events += "bridgeScheduledMemoryApprovals:$turnOwner"
                }

                override suspend fun onGenerationDone(conversationId: Uuid) {
                    events += "onGenerationDone"
                }
            },
            errorReporter = errorReporter,
            strings = object : MessageDispatcherStrings {
                override val voiceEmpty: String get() = voiceEmptyText
                override val voiceResumeQueue: String get() = "resume paused queue"
                override val voiceToolsBeforeResume: String get() = "approve tools first"
                override val voiceGenerationFailed: String get() = "voice failed"
                override val voiceToolApproval: String get() = "voice tool approval"
                override val sendMessageErrorTitle: String get() = "Send Error"
            },
            manualCompressRegistry = manualCompressRegistry,
            auxJobs = auxJobs,
            steeringDispatcher = Dispatchers.Unconfined,
        )

        var voiceEmptyText: String = "empty voice"

        fun session(convId: Uuid): ConversationSession =
            sessions.getOrPut(convId) {
                val initial = db[convId] ?: Conversation.ofId(convId, assistantId)
                ConversationSession(convId, initial, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), {})
            }
    }

    /** commit-refactor-audit-2027-01-01 §3 第一批 B：插队在派发前解除交接，取消也要解除并唤醒。 */
    @Test
    fun retainingTasksReleasesBeforeDispatchAndBeforeNoticeDelivery() {
        for (cancel in listOf(false, true)) {
            val id = Uuid.random()
            val harness = Harness(Conversation(id = id, assistantId = assistantId, messageNodes = emptyList()))
            val session = harness.session(id)
            val trace = mutableListOf<String>()
            harness.stopGenerationHook = { _, _, _, _ ->
                trace += "stop:${session.taskHandoffInProgress}"
                session.messageQueue.pause()
                if (cancel) throw CancellationException("handoff cancelled")
            }
            harness.finishPendingHook = { _, _ -> trace += "dispatch:${session.taskHandoffInProgress}" }
            harness.noticeHook = { trace += "notify:${session.taskHandoffInProgress}" }
            try {
                harness.dispatcher.sendRetainingTasks(id, listOf(UIMessagePart.Text("queued")))
                val expected = if (cancel) listOf("stop:true", "notify:false")
                    else listOf("stop:true", "dispatch:false", "notify:false")
                assertEquals(expected, trace)
                assertFalse(session.taskHandoffInProgress)
                assertFalse(session.immediateSendMutex.isLocked)
                assertEquals(cancel, session.messageQueue.state.value.paused)
                if (cancel) assertEquals(1, session.messageQueue.state.value.messages.size)
                assertTrue(harness.errorReporter.errors.value.isEmpty())
            } finally {
                harness.scope.cancel()
            }
        }
    }

    @Test
    fun `sendMessage prepends regex-processed node under active path tail, bridges scheduled runs, and handles exceptions`() = runBlocking {
        val convId = Uuid.random()
        val regex = AssistantRegex(
            findRegex = "raw",
            replaceString = "COOKED",
            placement = setOf(RegexPlacement.USER_INPUT),
        )
        val settings = Settings(assistants = listOf(Assistant(id = assistantId, regexes = listOf(regex))))
        val conv = Conversation(id = convId, assistantId = assistantId, messageNodes = emptyList())
        val harness = Harness(conv, settings)
        val gate = LoopGateConfig()

        // Blank input ignored completely
        harness.dispatcher.sendMessage(convId, listOf(UIMessagePart.Text("   ")))
        assertTrue(harness.events.isEmpty())

        // Scheduled send sets turnOwner & loopGate synchronously BEFORE appScope.launch and bridges memory approvals
        harness.armAuxJob(convId)
        harness.dispatcher.sendMessage(
            conversationId = convId,
            content = listOf(UIMessagePart.Text("raw prompt")),
            loopGate = gate,
            turnOwner = "sched:job-1",
            allowPhoneUse = false,
        )
        val cancelAt = harness.events.indexOf("cancelAuxJobs")
        val dispatchAt = harness.events.indexOf("scope.dispatch")
        val finishAt = harness.events.indexOfFirst { it.startsWith("finishInterruptedPendingTools(") }
        val saveAt = harness.events.indexOfFirst { it.startsWith("saveConversation:") }
        val replyAt = harness.events.indexOf("completeSingleReply")
        val bridgeAt = harness.events.indexOf("bridgeScheduledMemoryApprovals:sched:job-1")
        val doneAt = harness.events.indexOf("onGenerationDone")
        assertTrue(cancelAt in 0 until dispatchAt)
        assertTrue(dispatchAt < finishAt)
        assertTrue(finishAt < saveAt)
        assertTrue(saveAt < replyAt)
        assertTrue(replyAt < bridgeAt)
        assertTrue(bridgeAt < doneAt)
        assertEquals(
            "finishInterruptedPendingTools(reason=UserCancelled,owner=sched:job-1,gate=true,phone=false)",
            harness.events[finishAt],
        )
        val userMsg = harness.db.getValue(convId).messageNodes.first().currentMessage
        assertEquals("COOKED prompt", userMsg.toText())
        assertEquals(MessageRole.USER, userMsg.role)

        // Proactive scheduled trigger bypasses input regex and creates synthetic SYSTEM node
        val proactiveConvId = Uuid.random()
        val proactiveHarness = Harness(Conversation(id = proactiveConvId, assistantId = assistantId, messageNodes = emptyList()), settings)
        proactiveHarness.dispatcher.sendMessage(
            conversationId = proactiveConvId,
            content = listOf(UIMessagePart.Text("raw proactive")),
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runId = "p1", proactive = true)),
            turnOwner = "sched:p1",
        )
        val sysMsg = proactiveHarness.db.getValue(proactiveConvId).messageNodes.first().currentMessage
        assertEquals(MessageRole.SYSTEM, sysMsg.role)
        assertTrue(sysMsg.isSynthetic)
        assertEquals("raw proactive", sysMsg.toText())

        // Non-cancellation error pauses queue & adds error card; CancellationException does not pause queue
        val errConvId = Uuid.random()
        val errHarness = Harness(Conversation(id = errConvId, assistantId = assistantId, messageNodes = emptyList()), settings)
        errHarness.completeReplyHook = { throw IllegalStateException("boom") }
        val errSession = errHarness.session(errConvId)
        errHarness.dispatcher.sendMessage(errConvId, listOf(UIMessagePart.Text("fail me")))
        assertTrue(errSession.messageQueue.state.value.paused)
        assertEquals(1, errHarness.errorReporter.errors.value.size)

        val cancelConvId = Uuid.random()
        val cancelHarness = Harness(Conversation(id = cancelConvId, assistantId = assistantId, messageNodes = emptyList()), settings)
        cancelHarness.completeReplyHook = { throw CancellationException("cancelled") }
        val cancelSession = cancelHarness.session(cancelConvId)
        cancelHarness.dispatcher.sendMessage(cancelConvId, listOf(UIMessagePart.Text("cancel me")))
        assertFalse(cancelSession.messageQueue.state.value.paused)
        assertTrue(cancelHarness.errorReporter.errors.value.isEmpty())

        harness.scope.cancel()
        proactiveHarness.scope.cancel()
        errHarness.scope.cancel()
        cancelHarness.scope.cancel()
    }

    @Test
    fun `sendInterrupting stops generation before enqueue and sendRetainingTasks jumps to queue front and cleans handoff in finally`() = runBlocking {
        val convId = Uuid.random()
        val conv = Conversation(id = convId, assistantId = assistantId, messageNodes = emptyList())

        // sendInterrupting stops BEFORE enqueue + dispatch
        val interruptHarness = Harness(conv)
        interruptHarness.armAuxJob(convId)
        interruptHarness.dispatcher.sendInterrupting(
            conversationId = convId,
            content = listOf(UIMessagePart.Text("cut in")),
            reason = InterruptReason.SkippedQuestion,
        )
        val stopIdx = interruptHarness.events.indexOf("stopGeneration(persist=true,reason=SkippedQuestion,preserve=false)")
        val cancelIdx = interruptHarness.events.indexOf("cancelAuxJobs")
        assertTrue(stopIdx in 0 until cancelIdx)

        // sendRetainingTasks enqueuesFirst ahead of an existing item, calls stopGeneration(preserveTasks=true),
        // and clears taskHandoffInProgress + requests notice delivery even on error
        val retainConvId = Uuid.random()
        val retainHarness = Harness(Conversation(id = retainConvId, assistantId = assistantId, messageNodes = emptyList()))
        val s = retainHarness.session(retainConvId)
        s.messageQueue.enqueue(listOf(UIMessagePart.Text("existing queued")))
        val activeJob = CompletableDeferred<Unit>()
        s.setJob(activeJob) // Hold dispatch so existing item stays queued while sendRetainingTasks runs
        retainHarness.dispatcher.sendRetainingTasks(retainConvId, listOf(UIMessagePart.Text("priority handoff")))
        assertEquals("priority handoff", retainHarness.db.getValue(retainConvId).messageNodes.first().currentMessage.toText())
        assertFalse(s.taskHandoffInProgress)
        assertTrue("stopGeneration(persist=true,reason=QueueJumped,preserve=true)" in retainHarness.events)
        assertTrue("requestNoticeDelivery" in retainHarness.events)

        // Error during retain still cleans taskHandoffInProgress and calls requestNoticeDelivery in finally
        val failConvId = Uuid.random()
        val failHarness = Harness(Conversation(id = failConvId, assistantId = assistantId, messageNodes = emptyList()))
        // design-chatservice-session-stop-2026-12-17 P25 · 模拟已暂停队列后持久化交接失败。
        failHarness.stopGenerationHook = { id, _, _, _ ->
            val session = failHarness.session(id)
            check(session.immediateSendMutex.isLocked && session.taskHandoffInProgress)
            session.messageQueue.pause()
            error("stop failed")
        }
        val failSession = failHarness.session(failConvId)
        failHarness.dispatcher.sendRetainingTasks(failConvId, listOf(UIMessagePart.Text("keep safe")))
        assertFalse(failSession.taskHandoffInProgress)
        assertTrue(failSession.messageQueue.state.value.paused)
        assertTrue("requestNoticeDelivery" in failHarness.events)
        assertEquals(1, failHarness.errorReporter.errors.value.size)
        assertEquals("keep safe", failSession.messageQueue.state.value.messages.single().parts.single().let { (it as UIMessagePart.Text).text })

        interruptHarness.scope.cancel()
        retainHarness.scope.cancel()
        failHarness.scope.cancel()
    }

    @Test
    fun `sendSteeringMessage and consumeMidTurnSteeringAtStep enforce owner, paused, group, and tool guards`() = runBlocking {
        val convId = Uuid.random()
        val conv = Conversation(id = convId, assistantId = assistantId, messageNodes = emptyList())
        val harness = Harness(conv)
        val s = harness.session(convId)
        val activeJob = CompletableDeferred<Unit>()
        s.setJob(activeJob)
        s.beginNewTurn("turn-1")

        // Enqueue steering message while active job holds queue
        harness.dispatcher.sendSteeringMessage(convId, listOf(UIMessagePart.Text("steer right")))
        val queuedId = s.messageQueue.state.value.messages.single().id
        assertTrue(s.messageQueue.state.value.messages.single().steer)

        // toggle steer off and back on
        harness.dispatcher.setQueuedMessageSteer(convId, queuedId, false)
        assertFalse(s.messageQueue.state.value.messages.single().steer)
        harness.dispatcher.setQueuedMessageSteer(convId, queuedId, true)

        val live = listOf(UIMessage.user("u"), UIMessage.assistant("a"))

        // Guard 1: mismatched generationOwner -> untouched
        assertEquals(live, harness.dispatcher.consumeMidTurnSteeringAtStep(s, "wrong-owner", live))
        assertEquals(1, s.messageQueue.state.value.messages.size)

        // Guard 2: paused queue -> untouched
        s.messageQueue.pause()
        assertEquals(live, harness.dispatcher.consumeMidTurnSteeringAtStep(s, "turn-1", live))
        s.messageQueue.resume()

        // Guard 3: pending / resumable tool -> untouched
        val withPendingTool = live + UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("c1", "bash", "{}", approvalState = ToolApprovalState.Pending)),
        )
        assertEquals(withPendingTool, harness.dispatcher.consumeMidTurnSteeringAtStep(s, "turn-1", withPendingTool))

        // Valid boundary consumes steering, puts streaming state, clears replyMessageId, and persists
        s.replyMessageId.value = Uuid.random()
        val updated = harness.dispatcher.consumeMidTurnSteeringAtStep(s, "turn-1", live)
        assertEquals(3, updated.size)
        assertEquals("steer right", updated.last().toText())
        assertTrue(s.messageQueue.state.value.messages.isEmpty())
        assertNull(s.replyMessageId.value)
        assertTrue("putStreamingConversation" in harness.events)
        assertTrue(harness.events.any { it.startsWith("saveConversation:") })

        activeJob.complete(Unit)
        harness.scope.cancel()
    }

    @Test
    fun `memoryFollowUpBlocked, trySendMemoryFollowUp, and group manual compression gating work accurately`() = runBlocking {
        val convId = Uuid.random()
        val conv = Conversation(id = convId, assistantId = assistantId, messageNodes = emptyList())
        val harness = Harness(conv)
        val s = harness.session(convId)

        // Clear when idle
        assertFalse(harness.dispatcher.memoryFollowUpBlocked(convId))

        // Blocked by async/sync draft
        harness.hasDraftAsync = true
        assertTrue(harness.dispatcher.memoryFollowUpBlocked(convId))
        harness.hasDraftAsync = false

        // Blocked by paused queue, then sends when clear
        s.messageQueue.pause()
        assertFalse(harness.dispatcher.trySendMemoryFollowUp(convId, "hi", UIMessageAnnotation.ScheduledTrigger("r"), "sched:r"))
        s.messageQueue.resume()
        assertTrue(harness.dispatcher.trySendMemoryFollowUp(convId, "follow up", UIMessageAnnotation.ScheduledTrigger("r"), "sched:r"))
        assertEquals("follow up", harness.db.getValue(convId).messageNodes.first().currentMessage.toText())

        // Group chat manual compression blocks dispatchNextQueuedMessage for group chat only
        val groupConvId = Uuid.random()
        val groupConfig = GroupChatConfig(
            members = listOf(GroupChatMember(assistantId, "A"), GroupChatMember(secondAssistantId, "B")),
            replyMode = GroupReplyMode.IN_ORDER,
            selectedSpeakerId = assistantId,
        )
        val groupHarness = Harness(
            Conversation(
                id = groupConvId,
                assistantId = assistantId,
                messageNodes = emptyList(),
                upstreamConfig = UpstreamConversationConfig(groupChat = groupConfig),
            )
        )
        groupHarness.setManualCompressing(groupConvId, true)
        groupHarness.dispatcher.sendMessage(groupConvId, listOf(UIMessagePart.Text("wait for compress")))
        assertEquals(1, groupHarness.session(groupConvId).messageQueue.state.value.messages.size)
        groupHarness.setManualCompressing(groupConvId, false)
        groupHarness.dispatcher.resumeMessageQueue(groupConvId)
        assertTrue("executeQueuedGroupReply(speakers=2)" in groupHarness.events)

        harness.scope.cancel()
        groupHarness.scope.cancel()
    }

    @Test
    fun `enqueueVoiceMessage validates preconditions and resolves reply Deferred with new assistant text`() = runBlocking {
        val convId = Uuid.random()
        val oldAssistant = UIMessage.assistant("old answer")
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(oldAssistant.toMessageNode()),
            activeLeafNodeId = null,
        )
        val harness = Harness(conv)
        val s = harness.session(convId)

        // Blank voice rejected (dynamically reads current string getter after language pack change)
        val blankErr1 = runCatching { harness.dispatcher.enqueueVoiceMessage(convId, "   ") }.exceptionOrNull()
        assertEquals("empty voice", blankErr1?.message)
        harness.voiceEmptyText = "语音不能为空"
        val blankErr2 = runCatching { harness.dispatcher.enqueueVoiceMessage(convId, "   ") }.exceptionOrNull()
        assertEquals("语音不能为空", blankErr2?.message)

        // Paused non-empty queue rejected
        s.messageQueue.pause()
        s.messageQueue.enqueue(listOf(UIMessagePart.Text("stuck")))
        assertTrue(runCatching { harness.dispatcher.enqueueVoiceMessage(convId, "hello") }.isFailure)
        s.messageQueue.clear(paused = false)

        // Valid voice resolves ONLY the new assistant message ("bot reply"), excluding oldAssistant
        val deferred = harness.dispatcher.enqueueVoiceMessage(convId, "speak now")
        assertEquals("bot reply", deferred.await())

        harness.scope.cancel()
    }

    @Test
    fun `queue operations and cleanupQueuedAttachments remove only truly unreferenced local files`() = runBlocking {
        val convId = Uuid.random()
        val otherConvId = Uuid.random()
        val keptInSession = "file:///kept-session.png"
        val keptInDb = "file:///kept-db.png"
        val keptInDraft = "file:///kept-draft.png"
        val keptInQueue = "file:///kept-queue.png"
        val unreferenced = "file:///orphan.png"
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image(keptInSession))).toMessageNode()),
        )
        val harness = Harness(conv)
        harness.persistedFileUrls += keptInDb
        harness.draftUrls += keptInDraft
        val s = harness.session(convId)
        val blocker = CompletableDeferred<Unit>()
        s.setJob(blocker)

        harness.dispatcher.sendMessage(convId, listOf(UIMessagePart.Image(unreferenced), UIMessagePart.Image(keptInSession)), turnOwner = "sched:kill")
        harness.dispatcher.sendMessage(convId, listOf(UIMessagePart.Image(keptInDb), UIMessagePart.Image(keptInDraft), UIMessagePart.Image(keptInQueue)))
        harness.dispatcher.sendMessage(convId, listOf(UIMessagePart.Text("move-me")))
        val qMessages = harness.dispatcher.getMessageQueueFlow(convId).value.messages
        val secondId = qMessages[1].id
        val thirdId = qMessages[2].id

        // moveQueuedMessageToFront reorders without deleting attachments
        harness.dispatcher.moveQueuedMessageToFront(convId, thirdId)
        assertEquals(thirdId, harness.dispatcher.getMessageQueueFlow(convId).value.messages.first().id)
        assertTrue(harness.deletedUrls.isEmpty())

        // edit queue item swaps out keptInDb+keptInDraft -> nothing deleted because referenced by DB & draft
        assertNotNull(harness.dispatcher.beginEditQueuedMessage(convId, secondId))
        harness.dispatcher.finishEditQueuedMessage(convId, secondId, listOf(UIMessagePart.Image(keptInQueue)))
        assertTrue(harness.deletedUrls.isEmpty())

        // enqueue same URL in another session and remove by turnOwner -> only unreferenced orphan deleted
        harness.session(otherConvId).messageQueue.enqueue(listOf(UIMessagePart.Image(keptInQueue)))
        val removedCount = harness.dispatcher.removeQueuedMessagesOfTurn(convId, "sched:kill")
        assertEquals(1, removedCount)
        assertEquals(listOf(unreferenced), harness.deletedUrls)

        // Blank turnOwner returns 0
        assertEquals(0, harness.dispatcher.removeQueuedMessagesOfTurn(convId, "   "))

        blocker.complete(Unit)
        harness.scope.cancel()
    }

    @Test
    fun `immediate sends ignore a deleting or replaced session before stopping the active turn`() = runBlocking {
        for (replace in listOf(false, true)) {
            val id = Uuid.random()
            val harness = Harness(Conversation.ofId(id, assistantId))
            val session = harness.session(id)
            session.immediateSendMutex.lock()
            harness.dispatcher.sendInterrupting(id, listOf(UIMessagePart.Text("interrupt")))
            harness.dispatcher.sendRetainingTasks(id, listOf(UIMessagePart.Text("retain")))
            if (replace) {
                harness.sessions.remove(id)
                harness.session(id)
            } else {
                session.deleting = true
            }
            session.immediateSendMutex.unlock()
            assertFalse(harness.events.any { it.startsWith("stopGeneration") || it == "requestNoticeDelivery" })
            assertTrue(session.messageQueue.state.value.messages.isEmpty())
            assertTrue(harness.session(id).messageQueue.state.value.messages.isEmpty())
            harness.scope.cancel()
        }
    }

    @Test
    fun `sendRetainingTasks stops immediately when session is deleting before or during handoff`() = runBlocking {
        // Case 1: deleting before sendRetainingTasks -> no enqueue, no stopGeneration, no notice delivery
        val deletedConvId = Uuid.random()
        val preDeletedHarness = Harness(Conversation(id = deletedConvId, assistantId = assistantId, messageNodes = emptyList()))
        val preDeletedSession = preDeletedHarness.session(deletedConvId)
        preDeletedSession.deleting = true
        preDeletedHarness.dispatcher.sendRetainingTasks(deletedConvId, listOf(UIMessagePart.Text("ignored")))
        assertFalse(preDeletedSession.taskHandoffInProgress)
        assertTrue(preDeletedSession.messageQueue.state.value.messages.isEmpty())
        assertTrue(preDeletedHarness.events.none {
            it.startsWith("stopGeneration") || it == "requestNoticeDelivery" || it == "completeSingleReply"
        })

        // Case 2: deleting flipped while stopGeneration runs -> queue stays paused, no dispatch, no notice delivery
        val raceConvId = Uuid.random()
        val raceHarness = Harness(Conversation(id = raceConvId, assistantId = assistantId, messageNodes = emptyList()))
        val raceSession = raceHarness.session(raceConvId)
        raceSession.messageQueue.pause()
        raceHarness.stopGenerationHook = { id, _, _, _ ->
            raceHarness.events += "stopGeneration"
            raceHarness.session(id).deleting = true
        }
        raceHarness.dispatcher.sendRetainingTasks(raceConvId, listOf(UIMessagePart.Text("aborted handoff")))
        assertFalse(raceSession.taskHandoffInProgress)
        assertTrue(raceSession.messageQueue.state.value.paused)
        assertEquals(1, raceSession.messageQueue.state.value.messages.size)
        assertTrue("stopGeneration" in raceHarness.events)
        assertFalse("requestNoticeDelivery" in raceHarness.events)
        assertFalse("completeSingleReply" in raceHarness.events)

        preDeletedHarness.scope.cancel()
        raceHarness.scope.cancel()
    }
}
