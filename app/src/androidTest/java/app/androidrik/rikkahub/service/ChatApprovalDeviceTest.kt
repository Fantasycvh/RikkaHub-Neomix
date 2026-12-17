package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.task.AgentNoticeTarget
import app.androidrik.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** P20 · design-chatservice-business-boundaries-2026-12-16. Exercise the public API and real Room writes. */
@RunWith(AndroidJUnit4::class)
class ChatApprovalDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()
    private val chat get() = koin.get<ChatService>()
    private val repo get() = koin.get<ConversationRepository>()

    private fun pending(id: String, name: String = "ask_user") = UIMessagePart.Tool(
        toolCallId = id, toolName = name, input = "{}", approvalState = ToolApprovalState.Pending,
    )

    private fun isolated(vararg tools: UIMessagePart.Tool, block: suspend (ConversationSession) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        withTimeout(30_000) { koin.get<SettingsStore>().awaitLoaded() }
        // Missing speaker prevents a provider request even if an approval unexpectedly resumes generation.
        val group = GroupChatConfig(listOf(GroupChatMember(Uuid.random(), "a"), GroupChatMember(Uuid.random(), "b")))
        val message = UIMessage.assistant("").copy(parts = tools.toList())
        val row = Conversation(
            assistantId = Uuid.random(),
            upstreamConfig = UpstreamConversationConfig(groupChat = group),
            messageNodes = listOf(MessageNode(messages = listOf(message))),
        )
        val sessions = koin.get<ChatSessionStore>()
        repo.insertConversation(row)
        try {
            withTimeout(30_000) {
                withContext(Dispatchers.Main) {
                    assertTrue(chat.ensureConversationLoaded(row.id))
                    assertEquals(row.assistantId, sessions.currentConversation(row.id).assistantId)
                    block(checkNotNull(sessions.sessionOrNull(row.id)))
                }
            }
        } finally {
            sessions.sessionOrNull(row.id)?.cancelJobs()?.joinAll()
            sessions.removeSession(row.id)
            koin.get<ChatErrorReporter>().dismissByConversation(row.id)
            repo.deleteConversation(row)
        }
    }

    private suspend fun saved(id: Uuid) = checkNotNull(repo.getConversationById(id)).currentMessages.single().getTools()

    /** design-chatservice-generation-scheduled-memory-2026-12-17 P28 · 提前点击只通知原 Job。 */
    @Test
    fun scheduledDecisionsStayWithTheWaiterAndFirstClickWins() = isolated(
        pending("first", "memory_tool"), pending("second", "memory_tool"), pending("ordinary"),
    ) { session ->
        val owner = "sched:${Uuid.random()}"
        session.beginNewTurn(owner)
        val waiter = Job()
        session.setJob(waiter)
        try {
            chat.handleToolApproval(session.id, "first", approved = true, skip = true)
            chat.handleToolApproval(session.id, "first", approved = true)
            chat.handleApproveAllPending(session.id)
            assertTrue(waiter.isActive && session.getJob() === waiter)
            val message = session.state.value.currentMessages.single()
            assertEquals(mapOf("$owner:${message.id}:0" to false, "$owner:${message.id}:1" to true),
                session.scheduledMemoryDecisions.toMap())
            assertTrue(saved(session.id).all { it.isPending })
            assertFalse(session.messageQueue.state.value.paused)
        } finally {
            waiter.cancel()
        }
    }

    /** design-chatservice-generation-scheduled-memory-2026-12-17 P28 · 原 Job 收到决定，Room 提交后才续跑。 */
    @Test
    fun scheduledBridgeResumesAfterSavingOriginalToolId() = isolated(pending("provider", "memory_tool")) { session ->
        coroutineScope {
            val owner = "sched:${Uuid.random()}"
            session.beginNewTurn(owner)
            val posted = CompletableDeferred<String>()
            val cancelled = CompletableDeferred<String>()
            val coordinator = ScheduledMemoryCoordinator(koin.get(), {
                ScheduledMemoryNotifications({ true }, { _, _, tools, _ ->
                    posted.complete(tools.single().toolCallId)
                }, { cancelled.complete(it) })
            }, { error("unexpected limit") })
            var resumes = 0
            val job = launch(start = CoroutineStart.LAZY) {
                coordinator.bridge(session, owner) { id ->
                    assertTrue(session.getJob() === coroutineContext[Job])
                    assertEquals(owner, cancelled.await())
                    val tool = saved(id).single()
                    assertEquals("provider", tool.toolCallId)
                    assertEquals(ToolApprovalState.Approved, tool.approvalState)
                    assertTrue(session.scheduledMemoryDecisions.isEmpty())
                    resumes++
                }
            }
            session.setJob(job)
            job.start()
            assertTrue(posted.await().startsWith("$owner:"))
            chat.handleToolApproval(session.id, "provider", approved = true)
            job.join()
            assertEquals(1, resumes)
            assertFalse(session.messageQueue.state.value.paused)
        }
    }

    /** design-chatservice-session-stop-2026-12-17 P24 · 无 Job 时仍要单独保存审批收尾。 */
    @Test
    fun stopWithoutFinalPersistStillSavesPendingToolsAndRestoresCommittedOutput() = isolated(
        pending("committed"), pending("skip"),
    ) { session ->
        val live = session.state.value.currentMessages.single()
        val done = live.getTools().first().copy(output = listOf(UIMessagePart.Text("result")))
        session.lastCommittedMessages.value = listOf(live.copy(parts = listOf(done)))
        chat.stopGeneration(session.id, persistStoppedContent = false, reason = InterruptReason.SkippedQuestion)
        val tools = saved(session.id)
        assertEquals(done.output, tools.first().output)
        assertEquals(ToolApprovalState.Denied(InterruptReason.SkippedQuestion.approvalReason), tools.last().approvalState)
        assertTrue(session.messageQueue.state.value.paused)
        assertTrue(session.lastCommittedMessages.value == null)
    }

    /** design-chatservice-session-stop-2026-12-17 P26 · 模拟审批写入仍在收尾，停止须在原锁内等待。 */
    @Test
    fun stopWaitsForApprovalCommitBeforeReadingSnapshot() = isolated(pending("late")) { session ->
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val live = session.state.value.currentMessages.single()
            val done = live.getTools().single().copy(output = listOf(UIMessagePart.Text("late result")))
            val worker = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        started.complete(Unit)
                        release.await()
                        session.lastCommittedMessages.value = listOf(live.copy(parts = listOf(done)))
                    }
                }
            }
            session.setJob(worker)
            val stop = async { chat.stopGeneration(session.id) }
            try {
                started.await()
                assertTrue(session.immediateSendMutex.isLocked)
                assertFalse(stop.isCompleted)
            } finally {
                release.complete(Unit)
            }
            stop.await()
            assertTrue(worker.isCompleted)
            assertEquals(done.output, saved(session.id).single().output)
            assertFalse(session.immediateSendMutex.isLocked)
        }
    }

    /** design-chatservice-session-stop-2026-12-17 P25 · 交接只作用于 owner，已回执的 run 不再注入。 */
    @Test
    fun retainedRunsUseOwnerInsteadOfNoticeRootAndSkipExistingReceipts() = isolated(
        pending("seen", "dispatch_subagent"), pending("new", "dispatch_subagent"),
    ) { session ->
        val dao = koin.get<AppDatabase>().agentRunDao()
        val owner = session.backgroundTaskOwner
        val root = "turn:${Uuid.random()}"
        session.externalNoticeRootScope = root
        fun run(scope: String) = AgentRunEntity(
            id = Uuid.random().toString(), entryPoint = AgentRunEntity.ENTRY_POINT_CHAT,
            status = AgentRunEntity.STATUS_RUNNING, profileAssistantId = "test", profileName = "test",
            modelId = null, modelName = null, goal = "handoff", toolEnvelope = "[]", transcript = "[]",
            resultSummary = null, error = null, parentConversationId = session.id.toString(),
            createdAt = System.currentTimeMillis(), startedAt = null, finishedAt = null, scopeToken = scope,
        )
        val seen = run(owner)
        val fresh = run(owner)
        val other = run(root)
        val runs = listOf(seen, fresh, other)
        try {
            runs.forEach { dao.insertRun(it) }
            val live = session.state.value.currentMessages.single()
            val receipt = requireNotNull(retainedSubagentToolResult(live.getTools().first(), listOf(seen.id)))
            session.lastCommittedMessages.value = listOf(live.copy(parts = listOf(receipt)))
            chat.stopGeneration(session.id, reason = InterruptReason.QueueJumped, preserveTasks = true)
            assertEquals(AgentRunEntity.DELIVERY_MODE_HANDOFF, dao.getRun(fresh.id)?.deliveryMode)
            assertEquals(AgentRunEntity.DELIVERY_MODE_AWAIT, dao.getRun(other.id)?.deliveryMode)
            val tools = saved(session.id)
            assertEquals(receipt.output, tools.first().output)
            assertEquals(retainedSubagentToolResult(live.getTools().last(), listOf(fresh.id))!!.output, tools.last().output)
        } finally {
            runs.forEach { dao.deleteRun(it.id) }
        }
    }

    /** P25 · 查询使用通知 root 与最新提交快照，排除不同 root、父会话和已结束任务。 */
    @Test
    fun awaitableRunsFollowTheCommittedPathAndNoticeRoot() = isolated(
        pending("await", "dispatch_subagent"),
    ) { session ->
        val dao = koin.get<AppDatabase>().agentRunDao()
        val root = "turn:${Uuid.random()}"
        session.externalNoticeRootScope = root
        val live = session.state.value.currentMessages.single()
        val target = AgentNoticeTarget(session.id.toString(), session.state.value.assistantId.toString(),
            "workspace", live.id.toString(), root, allowWake = true)
        val run = AgentRunEntity(
            id = Uuid.random().toString(), entryPoint = AgentRunEntity.ENTRY_POINT_CHAT,
            status = AgentRunEntity.STATUS_RUNNING, profileAssistantId = "test", profileName = "test",
            modelId = null, modelName = null, goal = "await", toolEnvelope = "[]", transcript = "[]",
            resultSummary = null, error = null, parentConversationId = session.id.toString(),
            createdAt = System.currentTimeMillis(), startedAt = null, finishedAt = null,
            scopeToken = session.backgroundTaskOwner, deliveryMode = AgentRunEntity.DELIVERY_MODE_RESUME,
            noticeTarget = JsonInstant.encodeToString(target),
        )
        val runs = listOf(
            run, run.copy(id = Uuid.random().toString(), finishedAt = 1L),
            run.copy(id = Uuid.random().toString(), parentConversationId = Uuid.random().toString()),
            run.copy(id = Uuid.random().toString(), deliveryMode = AgentRunEntity.DELIVERY_MODE_AWAIT),
            run.copy(id = Uuid.random().toString(),
                noticeTarget = JsonInstant.encodeToString(target.copy(rootScope = session.backgroundTaskOwner))),
        )
        try {
            runs.forEach { dao.insertRun(it) }
            val tasks = koin.get<ChatTurnTasks>()
            assertTrue(tasks.collectAwaitableBackgroundTasks(session.id, session).isEmpty())
            val tool = requireNotNull(retainedSubagentToolResult(live.getTools().single(), runs.map { it.id }))
            session.lastCommittedMessages.value = listOf(live.copy(parts = listOf(tool)))
            assertEquals(listOf("run:${run.id}"), tasks.collectAwaitableBackgroundTasks(session.id, session))
        } finally {
            session.lastCommittedMessages.value = null
            runs.forEach { dao.deleteRun(it.id) }
        }
    }

    /** P25–P26 · 真实 Koin 注册表必须在取消等待协程之前收到交接标记。 */
    @Test
    fun handoffMarksTheSharedRegistryBeforeCancellingTheWaiter() = isolated(
        pending("wait", "dispatch_subagent"),
    ) { session ->
        coroutineScope {
            val workers = this
            val release = CompletableDeferred<Unit>()
            val retained = CompletableDeferred<Unit>()
            val runId = Uuid.random().toString()
            val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
                koin.get<TaskHandoffRegistry>().await(session.backgroundTaskOwner, runId, workers,
                    onRetained = { retained.complete(Unit) }) { release.await() }
            }
            session.setJob(waiter)
            try {
                chat.stopGeneration(session.id, reason = InterruptReason.QueueJumped, preserveTasks = true)
                assertTrue(waiter.isCancelled)
                assertTrue(retained.isCompleted)
                val tool = saved(session.id).single()
                assertEquals(retainedSubagentToolResult(tool, listOf(runId))!!.output, tool.output)
            } finally {
                release.complete(Unit)
            }
        }
    }

    /** design-chatservice-session-stop-2026-12-17 P26 · 删除入口已经持锁且标记 deleting。 */
    @Test
    fun groupDeleteDrainsQueueCancelsJobAndLeavesNoRoomRow() = isolated(pending("delete")) { session ->
        val active = Job()
        session.setJob(active)
        session.messageQueue.enqueue(listOf(UIMessagePart.Text("later")))
        chat.deleteGroupConversation(session.id)
        assertTrue(active.isCancelled)
        assertTrue(session.messageQueue.state.value.messages.isEmpty())
        assertTrue(session.messageQueue.state.value.paused)
        assertFalse(repo.existsConversationById(session.id))
        assertTrue(koin.get<ChatSessionStore>().sessionOrNull(session.id) == null)
    }

    @Test
    fun consecutiveDecisionsWaitForPredecessorAndSaveWithoutResumingWhileBlocked() = isolated(
        pending("answer"), pending("skip"), pending("hold"),
    ) { session ->
        val gate = Job()
        session.setJob(gate)
        chat.handleToolApproval(session.id, "answer", approved = false, answer = "yes")
        chat.handleToolApproval(session.id, "skip", approved = true, skip = true)
        assertTrue(gate.isActive)
        assertTrue(saved(session.id).all { it.isPending })
        gate.complete()
        session.getJob()?.join()
        val tools = saved(session.id)
        assertEquals(ToolApprovalState.Answered("yes"), tools[0].approvalState)
        assertEquals(ToolApprovalState.Denied("用户已跳过此步骤"), tools[1].approvalState)
        assertEquals(
            """{"status":"skipped","error":"User skipped this step without providing a result."}""",
            (tools[1].output.single() as UIMessagePart.Text).text,
        )
        assertTrue(tools[2].isPending)
        assertTrue(chat.errors.value.none { it.conversationId == session.id })
    }

    @Test
    fun changedToolWithSameIdIsNotApprovedAfterWait() = isolated(
        pending("same", "phone_use"), pending("hold"),
    ) { session ->
        val gate = Job()
        session.setJob(gate)
        chat.handleToolApproval(session.id, "same", approved = true)
        val node = session.state.value.messageNodes.single()
        val updated = node.messages.single().copy(parts = listOf(pending("same", "phone_use").copy(input = "new"), pending("hold")))
        chat.updateConversationState(session.id) { it.copy(messageNodes = listOf(node.copy(messages = listOf(updated)))) }
        gate.complete()
        session.getJob()?.join()
        assertFalse(session.phoneUseApprovedForTurn)
        assertEquals(updated, session.state.value.currentMessages.single())
        assertEquals("{}", saved(session.id).first().input)
    }

    @Test
    fun phoneDenialCoversOtherPendingPhoneCallsOnly() = isolated(
        pending("p1", "phone_use"), pending("hold"), pending("p2", "phone_use"),
    ) { session ->
        chat.handleToolApproval(session.id, "p1", approved = false, reason = "no")
        session.getJob()?.join()
        assertTrue(session.phoneUseDeniedForTurn)
        assertFalse(session.phoneUseApprovedForTurn)
        val tools = saved(session.id)
        assertEquals(ToolApprovalState.Denied("no"), tools[0].approvalState)
        assertTrue(tools[1].isPending)
        assertEquals(ToolApprovalState.Denied("no"), tools[2].approvalState)
        assertTrue(chat.errors.value.none { it.conversationId == session.id })
    }

    @Test
    fun approveAllCancelsPreviousJobAndPersistsBeforeGroupResumeFails() = isolated(
        pending("one"), pending("two", "phone_use"),
    ) { session ->
        val previous = Job()
        session.setJob(previous)
        chat.handleApproveAllPending(session.id)
        assertTrue(previous.isCancelled)
        session.getJob()?.join()
        assertTrue(session.phoneUseApprovedForTurn)
        assertTrue(saved(session.id).all { it.approvalState == ToolApprovalState.Approved })
        val error = chat.errors.value.single { it.conversationId == session.id }
        assertEquals("群工具缺少发起成员，无法继续", error.error.message)
    }
}
