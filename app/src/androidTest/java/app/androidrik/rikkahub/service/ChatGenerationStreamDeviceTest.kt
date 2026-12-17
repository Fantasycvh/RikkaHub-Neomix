package app.androidrik.rikkahub.service

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isInterruptedNotice
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.scheduled.captureRunEvidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** P21b · design-chatservice-business-boundaries-2026-12-16. Real generation, event bus and Room, local provider only. */
@RunWith(AndroidJUnit4::class)
class ChatGenerationStreamDeviceTest {
    private class PausedProvider(private val failWithImage: Boolean) : Provider<ProviderSetting.OpenAI> {
        val resume = CompletableDeferred<Unit>()
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): TextGenerationResult = error("stream only")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): Flow<StreamChunk> = flow {
            emit(StreamChunk.TextStart("part"))
            emit(StreamChunk.TextDelta("part", "First half"))
            resume.await()
            if (failWithImage) {
                // 超过保留半截回复的默认 50 字符门槛，再送一个 1×1 PNG 后断流。
                emit(StreamChunk.TextDelta("part", " more".repeat(12)))
                emit(StreamChunk.TextEnd("part"))
                emit(StreamChunk.ImageStart("pixel"))
                emit(StreamChunk.ImageSnapshot("pixel",
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
                emit(StreamChunk.ImageEnd("pixel"))
                error("fixture interrupted after image")
            }
            emit(StreamChunk.TextDelta("part", " and last half"))
            emit(StreamChunk.TextEnd("part"))
            emit(StreamChunk.Finish("stop"))
        }
    }

    private class ScriptedProvider(
        private val scripts: ArrayDeque<suspend FlowCollector<StreamChunk>.() -> Unit>,
    ) : Provider<ProviderSetting.OpenAI> {
        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): TextGenerationResult = error("stream only")

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI, messages: List<UIMessage>, params: TextGenerationParams,
        ): Flow<StreamChunk> {
            val script = synchronized(scripts) { scripts.removeFirst() }
            return flow { script() }
        }
    }

    /** design-scheduled-memory-evidence-isolation-2026-12-17 P32b · 受控交错写真实 Room 与结算核对。 */
    @Test
    fun controlledInterleavingIsolatesRealRoomEvidenceAcrossTurnsAndSettlement(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        val koin = org.koin.core.context.GlobalContext.get()
        withTimeout(30_000) { koin.get<SettingsStore>().awaitLoaded() }
        val dao = koin.get<AppDatabase>().scheduledTaskDao()
        val store = koin.get<ChatSessionStore>()
        val repo = koin.get<ConversationRepository>()
        val chat = koin.get<ChatService>()
        val row = Conversation(assistantId = kotlin.uuid.Uuid.random(), messageNodes = emptyList())
        val taskId = "p32-controlled-${row.id}"
        val runA = "p32-a-${row.id}"
        val runB = "p32-b-${row.id}"
        val runC = "p32-c-${row.id}"
        val runD = "p32-d-${row.id}"
        val now = System.currentTimeMillis()
        repo.insertConversation(row)
        listOf(runA, runB, runC, runD).forEachIndexed { idx, runId ->
            dao.insertRun(
                ScheduledTaskRunEntity(
                    id = runId,
                    taskId = taskId,
                    source = ScheduledTaskRunEntity.RunSource.ALARM,
                    conversationId = row.id.toString(),
                    startedAt = now + idx,
                    memorySyncStatus = "unassessed",
                    memoryReceipts = "[]",
                )
            )
        }
        try {
            withTimeout(30_000) {
                val session = withContext(Dispatchers.Main) {
                    check(chat.ensureConversationLoaded(row.id))
                    checkNotNull(store.sessionOrNull(row.id))
                }
                val writes = mutableListOf<Triple<String, String, String>>()
                val aEntered = CompletableDeferred<Unit>()
                val aRelease = CompletableDeferred<Unit>()
                val cEntered = CompletableDeferred<Unit>()
                val cRelease = CompletableDeferred<Unit>()
                var aReturnedNormally = false
                var cReturnedNormally = false
                val evidence = ScheduledMemoryEvidence { id, state, receipts ->
                    writes += Triple(id, state, receipts)
                    dao.updateMemoryEvidence(id, state, receipts)
                    when (id) {
                        runA -> {
                            aEntered.complete(Unit)
                            aRelease.await()
                            aReturnedNormally = true
                        }
                        runC -> {
                            cEntered.complete(Unit)
                            cRelease.await()
                            cReturnedNormally = true
                        }
                    }
                }

                // 1) Missed-write check (runA -> runB)
                val turnA = withContext(Dispatchers.Main) {
                    session.beginNewTurn("sched:$runA")
                    session.currentTurn
                }
                val jobA = async {
                    evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("a")), available = false, turn = turnA)
                }
                aEntered.await()
                val turnB = withContext(Dispatchers.Main) {
                    session.beginNewTurn("sched:$runB")
                    session.currentTurn
                }
                aRelease.complete(Unit)
                jobA.await()
                assertTrue(aReturnedNormally)
                evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), available = false, turn = turnB)
                evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("b")), available = false, turn = turnB)
                assertEquals(
                    listOf(Triple(runA, "disabled", "[]"), Triple(runB, "disabled", "[]")),
                    writes.toList(),
                )
                val rowA = checkNotNull(dao.runById(runA))
                val rowB = checkNotNull(dao.runById(runB))
                assertEquals("disabled", rowA.memorySyncStatus)
                assertEquals("[]", rowA.memoryReceipts)
                assertEquals("disabled", rowB.memorySyncStatus)
                assertEquals("[]", rowB.memoryReceipts)

                // 2) Duplicate-write + settlement check (runC -> runD)
                val turnC = withContext(Dispatchers.Main) {
                    session.beginNewTurn("sched:$runC")
                    session.currentTurn
                }
                val jobC = async {
                    evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("c")), available = false, turn = turnC)
                }
                cEntered.await()
                val turnD = withContext(Dispatchers.Main) {
                    session.beginNewTurn("sched:$runD")
                    session.currentTurn
                }
                evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("d")), available = true, turn = turnD)
                cRelease.complete(Unit)
                jobC.await()
                assertTrue(cReturnedNormally)
                // Repeat D with identical unassessed/[] — must stay deduped!
                evidence.recordScheduledMemorySync(session, listOf(UIMessage.user("d")), available = true, turn = turnD)
                assertEquals(4, writes.size)
                assertEquals(listOf(runA, runB, runC, runD), writes.map { it.first })

                val dSavedMessages = listOf(
                    UIMessage.user("d").copy(annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runD))),
                    UIMessage.assistant("done").copy(
                        parts = listOf(
                            UIMessagePart.Tool(
                                toolCallId = "call-p32",
                                toolName = "memory_tool",
                                input = """{"action":"create"}""",
                                output = listOf(UIMessagePart.Text("""{"id":"m-p32","revision":1,"memory_sync":"saved"}""")),
                                approvalState = ToolApprovalState.Auto,
                            )
                        )
                    ),
                )
                evidence.recordScheduledMemorySync(session, dSavedMessages, available = true, turn = turnD)
                assertEquals(5, writes.size)
                val rowDInterim = checkNotNull(dao.runById(runD))
                assertEquals("saved", rowDInterim.memorySyncStatus)
                assertTrue(rowDInterim.memoryReceipts.orEmpty().contains("m-p32"))

                // Settlement via real captureRunEvidence + DAO finishWithEvidence
                val cMessages = listOf(
                    UIMessage.user("c").copy(annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runC))),
                    UIMessage.assistant("c-done"),
                )
                val settledC = captureRunEvidence(runC, cMessages, available = false, finished = true)
                val settledD = captureRunEvidence(runD, dSavedMessages, available = true, finished = true)
                val finishedAt = System.currentTimeMillis()
                dao.finishWithEvidence(runC, finishedAt, "OK", 0, settledC.memorySync, settledC.summary, settledC.receipts)
                dao.finishWithEvidence(runD, finishedAt + 1, "OK", 0, settledD.memorySync, settledD.summary, settledD.receipts)

                val settledRowC = checkNotNull(dao.runById(runC))
                val settledRowD = checkNotNull(dao.runById(runD))
                assertNotNull(settledRowC.finishedAt)
                assertEquals("OK", settledRowC.status)
                assertEquals("disabled", settledRowC.memorySyncStatus)
                assertEquals("[]", settledRowC.memoryReceipts)
                assertFalse(settledRowC.runSummary.isNullOrBlank())

                assertNotNull(settledRowD.finishedAt)
                assertEquals("OK", settledRowD.status)
                assertEquals("saved", settledRowD.memorySyncStatus)
                assertTrue(settledRowD.memoryReceipts.orEmpty().contains("m-p32"))
                assertFalse(settledRowD.runSummary.isNullOrBlank())

                Log.i(
                    "P32DeviceTest",
                    "controlledInterleaving: totalCalls=${writes.size} abCalls=2 cdCalls=3 " +
                        "aReturnedNormally=$aReturnedNormally cReturnedNormally=$cReturnedNormally " +
                        "rowA=${rowA.memorySyncStatus}/${rowA.memoryReceipts} rowB=${rowB.memorySyncStatus}/${rowB.memoryReceipts} " +
                        "settledC=${settledRowC.status}/${settledRowC.memorySyncStatus} " +
                        "settledD=${settledRowD.status}/${settledRowD.memorySyncStatus}",
                )
                Unit
            }
        } finally {
            store.removeSession(row.id)
            repo.deleteConversation(row)
            dao.deleteRunsOfTask(taskId)
        }
    }

    /** design-scheduled-memory-evidence-isolation-2026-12-17 P32b · 自然调度/重生成/停止续写/审批续跑真实链路回归。 */
    @Test
    fun naturalLifecycleCoversTurnSwitchRegenerateContinueCancelAndApprovalResume(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        val koin = org.koin.core.context.GlobalContext.get()
        val settings = koin.get<SettingsStore>()
        val original = withTimeout(30_000) { settings.awaitLoaded() }
        val manager = koin.get<ProviderManager>()
        val previous = manager.getProvider("openai")

        val cGate = CompletableDeferred<Unit>()
        val dGate = CompletableDeferred<Unit>()
        var cCancelled = false
        var cCompletedNormally = false
        var dCancelled = false
        var dCompletedNormally = false
        val scripts = ArrayDeque<suspend kotlinx.coroutines.flow.FlowCollector<StreamChunk>.() -> Unit>().apply {
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "Run A done"))
                emit(StreamChunk.TextEnd("p"))
                emit(StreamChunk.Finish("stop"))
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "Run B done"))
                emit(StreamChunk.TextEnd("p"))
                emit(StreamChunk.Finish("stop"))
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "First half C"))
                try {
                    cGate.await()
                    cCompletedNormally = true
                } catch (e: CancellationException) {
                    cCancelled = true
                    throw e
                }
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "Regen C done"))
                emit(StreamChunk.TextEnd("p"))
                emit(StreamChunk.Finish("stop"))
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "First half D"))
                try {
                    dGate.await()
                    dCompletedNormally = true
                } catch (e: CancellationException) {
                    dCancelled = true
                    throw e
                }
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", " and continued D"))
                emit(StreamChunk.TextEnd("p"))
                emit(StreamChunk.Finish("stop"))
            }
            add {
                emit(StreamChunk.TextStart("p"))
                emit(StreamChunk.TextDelta("p", "Resumed after approval"))
                emit(StreamChunk.TextEnd("p"))
                emit(StreamChunk.Finish("stop"))
            }
        }
        val fixture = ScriptedProvider(scripts)
        val model = Model(modelId = "p32b-local")
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:1/v1", apiKey = "fixture", models = listOf(model))
        val assistant = Assistant(name = "P32b fixture", enableMemory = false, chatModelId = model.id, streamOutput = true)
        val row = Conversation(assistantId = assistant.id, messageNodes = emptyList())
        val chat = koin.get<ChatService>()
        val store = koin.get<ChatSessionStore>()
        val repo = koin.get<ConversationRepository>()
        val dao = koin.get<AppDatabase>().scheduledTaskDao()
        val bus = koin.get<AppEventBus>()

        val taskId = "p32-natural-${row.id}"
        val runA = "p32-na-${row.id}"
        val runB = "p32-nb-${row.id}"
        val runC = "p32-nc-${row.id}"
        val runD = "p32-nd-${row.id}"
        val runApproval = "p32-napp-${row.id}"
        val now = System.currentTimeMillis()

        manager.registerProvider("openai", fixture)
        try {
            withTimeout(60_000) {
                settings.update {
                    it.copy(
                        assistants = it.assistants + assistant,
                        providers = it.providers + provider,
                        enableAutoTitle = false,
                        enableSuggestion = false,
                    )
                }
                settings.settingsFlow.first { it.assistants.any { item -> item.id == assistant.id } }
                repo.insertConversation(row)
                listOf(runA, runB, runC, runD, runApproval).forEachIndexed { idx, runId ->
                    dao.insertRun(
                        ScheduledTaskRunEntity(
                            id = runId,
                            taskId = taskId,
                            source = ScheduledTaskRunEntity.RunSource.ALARM,
                            conversationId = row.id.toString(),
                            startedAt = now + idx,
                            memorySyncStatus = "unassessed",
                            memoryReceipts = "[]",
                        )
                    )
                }

                val session = withContext(Dispatchers.Main) {
                    check(chat.ensureConversationLoaded(row.id))
                    checkNotNull(store.sessionOrNull(row.id))
                }

                // 1) Consecutive scheduled runs A -> B
                val (jobA, turnA) = withContext(Dispatchers.Main) {
                    chat.sendMessage(
                        row.id,
                        listOf(UIMessagePart.Text("prompt A")),
                        annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runA)),
                        turnOwner = "sched:$runA",
                        allowPhoneUse = false,
                    )
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                jobA.join()
                session.generationJob.first { it == null }
                assertEquals("disabled", dao.runById(runA)?.memorySyncStatus)

                val (jobB, turnB) = withContext(Dispatchers.Main) {
                    chat.sendMessage(
                        row.id,
                        listOf(UIMessagePart.Text("prompt B")),
                        annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runB)),
                        turnOwner = "sched:$runB",
                        allowPhoneUse = false,
                    )
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                assertNotSame(turnA, turnB)
                jobB.join()
                session.generationJob.first { it == null }
                assertEquals("disabled", dao.runById(runA)?.memorySyncStatus)
                assertEquals("disabled", dao.runById(runB)?.memorySyncStatus)

                val convAfterB = checkNotNull(repo.getConversationById(row.id))
                val evA = captureRunEvidence(runA, convAfterB.currentMessages, available = false, finished = true)
                val evB = captureRunEvidence(runB, convAfterB.currentMessages, available = false, finished = true)
                dao.finishWithEvidence(runA, System.currentTimeMillis(), "OK", 0, evA.memorySync, evA.summary, evA.receipts)
                dao.finishWithEvidence(runB, System.currentTimeMillis(), "OK", 0, evB.memorySync, evB.summary, evB.receipts)
                assertEquals("disabled", dao.runById(runA)?.memorySyncStatus)
                assertEquals("disabled", dao.runById(runB)?.memorySyncStatus)

                // 2) Natural mid-stream cancellation via regenerateAtMessage
                val firstC = async(start = CoroutineStart.UNDISPATCHED) {
                    bus.events.first {
                        it is AppEvent.ChatGenerationUpdate &&
                            it.conversationId == row.id &&
                            it.lastMessage.toText() == "First half C"
                    } as AppEvent.ChatGenerationUpdate
                }
                val (jobC, turnC) = withContext(Dispatchers.Main) {
                    chat.sendMessage(
                        row.id,
                        listOf(UIMessagePart.Text("prompt C")),
                        annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runC)),
                        turnOwner = "sched:$runC",
                        allowPhoneUse = false,
                    )
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                val midReply = firstC.await().lastMessage
                assertEquals("disabled", dao.runById(runC)?.memorySyncStatus)
                dao.updateMemoryEvidence(runC, "sentinel", "[]")

                val (jobRegen, turnRegen) = withContext(Dispatchers.Main) {
                    chat.regenerateAtMessage(row.id, midReply, ChatService.RegenerateScope.THIS_ONLY)
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                jobC.join()
                jobRegen.join()
                session.generationJob.first { it == null }
                assertTrue(jobC.isCancelled)
                assertTrue(cCancelled && !cCompletedNormally)
                assertNotSame(turnC, turnRegen)
                assertEquals("Regen C done", checkNotNull(repo.getConversationById(row.id)).currentMessages.last().toText())
                assertEquals("disabled", dao.runById(runC)?.memorySyncStatus)
                assertTrue(chat.errors.value.none { it.conversationId == row.id })

                // 3) Natural stopGeneration + continueMessage
                val firstD = async(start = CoroutineStart.UNDISPATCHED) {
                    bus.events.first {
                        it is AppEvent.ChatGenerationUpdate &&
                            it.conversationId == row.id &&
                            it.lastMessage.toText() == "First half D"
                    }
                }
                val (jobD, turnD) = withContext(Dispatchers.Main) {
                    chat.sendMessage(
                        row.id,
                        listOf(UIMessagePart.Text("prompt D")),
                        annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runD)),
                        turnOwner = "sched:$runD",
                        allowPhoneUse = false,
                    )
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                firstD.await()
                assertEquals("disabled", dao.runById(runD)?.memorySyncStatus)
                withContext(Dispatchers.Main) { chat.stopGeneration(row.id) }
                session.generationJob.first { it == null }
                assertTrue(jobD.isCancelled)
                assertTrue(dCancelled && !dCompletedNormally)
                assertTrue(session.messageQueue.state.value.paused)
                val replyD = checkNotNull(repo.getConversationById(row.id)).currentMessages.last()
                assertTrue(replyD.parts.last().isInterruptedNotice)
                assertEquals(
                    "First half D",
                    replyD.parts.filterIsInstance<UIMessagePart.Text>().filterNot { it.isInterruptedNotice }.joinToString("") { it.text },
                )

                dao.updateMemoryEvidence(runD, "sentinel", "[]")
                val (jobContinue, turnContinue) = withContext(Dispatchers.Main) {
                    chat.continueMessage(row.id)
                    checkNotNull(session.getJob()) to session.currentTurn
                }
                assertNotSame(turnD, turnContinue)
                jobContinue.join()
                session.generationJob.first { it == null }
                val afterContinue = checkNotNull(repo.getConversationById(row.id)).currentMessages.last()
                assertEquals(replyD.id, afterContinue.id)
                assertEquals(
                    "First half D and continued D",
                    afterContinue.parts.filterIsInstance<UIMessagePart.Text>().filterNot { it.isInterruptedNotice }.joinToString("") { it.text },
                )
                assertEquals("disabled", dao.runById(runD)?.memorySyncStatus)
                assertTrue(chat.errors.value.none { it.conversationId == row.id })

                // 4) Approval resume preserving ConversationTurn and dedup
                withContext(Dispatchers.Main) { chat.resumeMessageQueue(row.id) }
                val latestConv = checkNotNull(repo.getConversationById(row.id))
                val approvalUser = UIMessage.user("approval run").copy(
                    annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runApproval)),
                )
                val approvalReply = UIMessage.assistant("").copy(
                    parts = listOf(
                        UIMessagePart.Tool(
                            toolCallId = "ask-1",
                            toolName = "ask_user",
                            input = """{"question":"continue?"}""",
                            approvalState = ToolApprovalState.Pending,
                        )
                    ),
                )
                val withApproval = latestConv.mergeGenerationMessages(
                    latestConv.currentMessages + approvalUser + approvalReply,
                )
                withContext(Dispatchers.Main) { chat.saveConversation(row.id, withApproval) }
                val turnBefore = withContext(Dispatchers.Main) {
                    session.beginNewTurn("sched:$runApproval")
                    session.currentTurn
                }
                ScheduledMemoryEvidence { id, s, r -> dao.updateMemoryEvidence(id, s, r) }
                    .recordScheduledMemorySync(session, session.state.value.currentMessages, available = false, turn = turnBefore)
                assertEquals("disabled", dao.runById(runApproval)?.memorySyncStatus)
                dao.updateMemoryEvidence(runApproval, "sentinel", "[]")

                val resumeJob = withContext(Dispatchers.Main) {
                    chat.handleToolApproval(row.id, "ask-1", approved = false, skip = true)
                    checkNotNull(session.getJob())
                }
                resumeJob.join()
                session.generationJob.first { it == null }
                assertSame(turnBefore, session.currentTurn)
                assertEquals("sentinel", dao.runById(runApproval)?.memorySyncStatus)
                val afterApproval = checkNotNull(repo.getConversationById(row.id)).currentMessages.last()
                assertTrue(afterApproval.toText().contains("Resumed after approval"))
                assertTrue(afterApproval.getTools().single().approvalState is ToolApprovalState.Denied)
                assertTrue(chat.errors.value.none { it.conversationId == row.id })

                Log.i(
                    "P32DeviceTest",
                    "naturalLifecycle: runA=${dao.runById(runA)?.memorySyncStatus}/${dao.runById(runA)?.status} " +
                        "runB=${dao.runById(runB)?.memorySyncStatus}/${dao.runById(runB)?.status} " +
                        "regenCancelled=$cCancelled regenCompletedNormally=$cCompletedNormally runC=${dao.runById(runC)?.memorySyncStatus} " +
                        "stopCancelled=$dCancelled stopCompletedNormally=$dCompletedNormally runD=${dao.runById(runD)?.memorySyncStatus} " +
                        "approvalRunDedup=${dao.runById(runApproval)?.memorySyncStatus}",
                )
                Unit
            }
        } finally {
            cGate.cancel()
            dGate.cancel()
            try {
                withContext(Dispatchers.Main) {
                    if (store.sessionOrNull(row.id)?.isGenerating == true) chat.stopGeneration(row.id)
                }
                store.sessionOrNull(row.id)?.cancelJobs()?.joinAll()
                store.removeSession(row.id)
                koin.get<ChatErrorReporter>().dismissByConversation(row.id)
                repo.deleteConversation(row)
                dao.deleteRunsOfTask(taskId)
            } finally {
                manager.registerProvider("openai", previous)
                settings.update {
                    it.copy(
                        assistants = it.assistants.filterNot { item -> item.id == assistant.id },
                        providers = it.providers.filterNot { item -> item.id == provider.id },
                        enableAutoTitle = original.enableAutoTitle,
                        enableSuggestion = original.enableSuggestion,
                    )
                }
                withTimeout(10_000) {
                    settings.settingsFlow.first { state -> state.assistants.none { it.id == assistant.id } }
                }
            }
        }
    }

    @Test fun completionPersistsFinalSnapshotAndEmitsPreview() = exercise(stop = false)
    @Test fun stopPersistsVisibleTailAndPausesQueue() = exercise(stop = true)

    /** design-chatservice-session-stop-2026-12-17 P23 · 半截失败保留文本并先将内嵌图片转为文件。 */
    @Test fun partialFailurePersistsImageAsLocalFile() = exercise(stop = false, failWithImage = true)

    /** design-chatservice-generation-scheduled-memory-2026-12-17 P27/P31 · 增量事件前已有证据，保留前台编辑。 */
    @Test fun annotatedRunWritesEvidenceBeforeUpdateAndKeepsTitle() = exercise(stop = false, annotated = true)

    /** design-chatservice-generation-scheduled-memory-2026-12-17 P30 · 两种重生成都保留旧回复。 */
    @Test fun regenerateCandidateThenBranchKeepsBothOldReplies() = exercise(stop = false, regenerate = true)

    private fun exercise(
        stop: Boolean,
        failWithImage: Boolean = false,
        annotated: Boolean = false,
        regenerate: Boolean = false,
    ) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        val koin = org.koin.core.context.GlobalContext.get()
        val settings = koin.get<SettingsStore>()
        val original = withTimeout(30_000) { settings.awaitLoaded() }
        val manager = koin.get<ProviderManager>()
        val previous = manager.getProvider("openai")
        val fixture = PausedProvider(failWithImage)
        val model = Model(modelId = "p21b-local")
        val provider = ProviderSetting.OpenAI(baseUrl = "http://127.0.0.1:1/v1", apiKey = "fixture", models = listOf(model))
        val assistant = Assistant(name = "Stream fixture", enableMemory = false, chatModelId = model.id, streamOutput = true)
        val row = Conversation(assistantId = assistant.id, messageNodes = emptyList())
        val chat = koin.get<ChatService>()
        val store = koin.get<ChatSessionStore>()
        val repo = koin.get<ConversationRepository>()
        val dao = koin.get<AppDatabase>().scheduledTaskDao()
        val runId = row.id.toString()
        val bus = koin.get<AppEventBus>()
        val first = CompletableDeferred<Unit>()
        val preview = CompletableDeferred<String?>()
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            bus.events.collect { event ->
                when (event) {
                    is AppEvent.ChatGenerationUpdate -> if (event.conversationId == row.id && event.lastMessage.toText() == "First half") {
                        first.complete(Unit)
                    }
                    is AppEvent.ChatGenerationEnded -> if (event.conversationId == row.id) preview.complete(event.contentPreview)
                    else -> Unit
                }
            }
        }
        manager.registerProvider("openai", fixture)
        try {
            withTimeout(45_000) {
                settings.update {
                    it.copy(
                        assistants = it.assistants + assistant, providers = it.providers + provider,
                        enableAutoTitle = false, enableSuggestion = false,
                    )
                }
                settings.settingsFlow.first { it.assistants.any { item -> item.id == assistant.id } }
                repo.insertConversation(row)
                if (annotated) dao.insertRun(ScheduledTaskRunEntity(runId, runId, "fixture", runId,
                    System.currentTimeMillis(), memorySyncStatus = "unassessed"))
                val session = withContext(Dispatchers.Main) {
                    check(chat.ensureConversationLoaded(row.id))
                    chat.sendMessage(row.id, listOf(UIMessagePart.Text("prompt")),
                        annotations = if (annotated) listOf(UIMessageAnnotation.ScheduledTrigger(runId)) else emptyList())
                    checkNotNull(store.sessionOrNull(row.id))
                }
                withTimeout(25_000) { first.await() }
                assertEquals("First half", session.state.value.currentMessages.last().toText())
                val job = checkNotNull(session.getJob())
                if (annotated) {
                    assertEquals("disabled", dao.runById(runId)?.memorySyncStatus)
                    withContext(Dispatchers.Main) { chat.setConversationTitle(row.id, "edited during stream") }
                }
                if (stop) withContext(Dispatchers.Main) { chat.stopGeneration(row.id) }
                else fixture.resume.complete(Unit)
                job.join()
                val persisted = checkNotNull(repo.getConversationById(row.id))
                if (annotated) assertEquals("edited during stream", persisted.title)
                val saved = persisted.currentMessages.last()
                if (failWithImage) {
                    assertTrue(UIMessageAnnotation.PartialFailure in saved.annotations)
                    assertTrue(saved.toText().startsWith("First half" + " more".repeat(12)))
                    val url = saved.parts.filterIsInstance<UIMessagePart.Image>().single().url
                    assertTrue(url.startsWith("file:"))
                    assertTrue(java.io.File(java.net.URI(url)).length() > 0)
                    assertTrue(chat.errors.value.none { it.conversationId == row.id })
                    return@withTimeout
                }
                val expected = if (stop) "First half" else "First half and last half"
                assertEquals(expected, preview.await())
                assertEquals(stop, session.messageQueue.state.value.paused)
                assertEquals(saved.id, session.state.value.currentMessages.last().id)
                if (stop) {
                    assertTrue(saved.toText().startsWith(expected))
                    assertTrue("and last half" !in saved.toText())
                } else {
                    assertEquals(expected, saved.toText())
                }
                if (regenerate) {
                    suspend fun regenerateReply(target: UIMessage, scope: ChatService.RegenerateScope): Conversation {
                        val owner = session.backgroundTaskOwner
                        withContext(Dispatchers.Main) {
                            chat.regenerateAtMessage(row.id, target, scope)
                            checkNotNull(session.getJob())
                        }.join()
                        assertTrue(owner != session.backgroundTaskOwner)
                        return checkNotNull(repo.getConversationById(row.id))
                    }
                    val candidate = regenerateReply(saved, ChatService.RegenerateScope.THIS_ONLY)
                    val alternative = candidate.currentMessages.last()
                    assertTrue(alternative.id != saved.id)
                    assertEquals(expected, alternative.toText())
                    val originalNode = candidate.messageNodes.single { node -> node.messages.any { it.id == saved.id } }
                    assertTrue(originalNode.messages.any { it.id == alternative.id })
                    val branch = regenerateReply(alternative, ChatService.RegenerateScope.INCLUDE_FOLLOWING)
                    val reply = branch.currentMessages.last()
                    assertTrue(reply.id != alternative.id && reply.id != saved.id)
                    assertEquals(expected, reply.toText())
                    val previous = branch.messageNodes.single { it.id == originalNode.id }
                    assertEquals(originalNode.messages.map { it.id }, previous.messages.map { it.id })
                    assertTrue(branch.messageNodes.any { it.id != previous.id && it.currentMessage.id == reply.id })
                }
                assertTrue(chat.errors.value.none { it.conversationId == row.id })
            }
        } finally {
            try {
                listener.cancelAndJoin()
                withContext(Dispatchers.Main) {
                    if (store.sessionOrNull(row.id)?.isGenerating == true) chat.stopGeneration(row.id)
                }
                store.removeSession(row.id)
                koin.get<ChatErrorReporter>().dismissByConversation(row.id)
                repo.deleteConversation(row)
                if (annotated) dao.deleteRunsOfTask(runId)
            } finally {
                manager.registerProvider("openai", previous)
                settings.update {
                    it.copy(
                        assistants = it.assistants.filterNot { item -> item.id == assistant.id },
                        providers = it.providers.filterNot { item -> item.id == provider.id },
                        enableAutoTitle = original.enableAutoTitle, enableSuggestion = original.enableSuggestion,
                    )
                }
                withTimeout(10_000) {
                    settings.settingsFlow.first { state -> state.assistants.none { it.id == assistant.id } }
                }
            }
        }
    }
}
