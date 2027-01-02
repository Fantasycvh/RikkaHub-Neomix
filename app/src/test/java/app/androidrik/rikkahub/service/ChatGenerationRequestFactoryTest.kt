package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.SharedMemorySession
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.ai.transformers.TransformerChains
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingState
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.db.dao.SharedMemoryPath
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupMemoryEntry
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-responsibility-refactoring-2026-12-13 P13 · service/ChatService.kt */
class ChatGenerationRequestFactoryTest {

    private val assistantId = Uuid.random()
    private val secondAssistantId = Uuid.random()
    private val baseModel = Model(
        modelId = "test-model",
        displayName = "Model Display",
        contextLength = 32_000,
        abilities = listOf(ModelAbility.TOOL),
        tools = setOf(BuiltInTools.ImageGeneration),
    )

    @Test
    fun pureRequestSkipsMemoryAndKeepsOriginalSettings() = runBlocking {
        val conv = Conversation(assistantId = assistantId, messageNodes = listOf(UIMessage.user("hello").toMessageNode()))
        val settings = Settings(
            pureRequestEnabled = true,
            chatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(Assistant(id = assistantId, enableMemory = true, enableWebSearch = true)),
        )
        val harness = Harness(conv, settings)
        val session = newSession(conv)
        val options = ChatGenerationOptions()
        val base = harness.factory.prepareBase(conv.id, session, options)!!
        val prepared = harness.factory.prepareContext(conv.id, session, base, options, 0L, 0L)
        assertTrue(base.assistant.pureRequest)
        assertTrue(base.model.tools.isEmpty())
        assertFalse(base.useExternalWebSearch)
        assertTrue(settings.assistants.single().enableMemory)
        assertNull(prepared.compressionWindow)
        assertNull(prepared.sharedMemory)
        assertTrue(prepared.loadedMemories.isEmpty())
        assertTrue(harness.events.none { it in listOf("loadMemories", "openSharedMemory") || it.startsWith("ensureFrozen") })
        assertTrue("loadWorldBookTimingState" in harness.events)
    }

    @Test fun naturalTurnIsRestrictedWithoutChangingTheNextUserTurn() = runBlocking {
        val annotation = UIMessageAnnotation.ScheduledTrigger("run-42", proactive = true, naturalContact = true)
        val trigger = UIMessage.user("topic").copy(role = MessageRole.SYSTEM, isSynthetic = true,
            annotations = listOf(annotation))
        val conv = Conversation(assistantId = assistantId, messageNodes = listOf(trigger.toMessageNode()))
        val settings = Settings(chatModelId = baseModel.id, fallbackChatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(Assistant(id = assistantId, enableMemory = true, enableWebSearch = true)))
        val harness = Harness(conv, settings)
        val session = newSession(conv).apply { beginNewTurn("sched:run-42") }
        val options = ChatGenerationOptions()
        val base = harness.factory.prepareBase(conv.id, session, options)!!
        val prepared = harness.factory.prepareContext(conv.id, session, base, options, 0L, 0L)
        assertTrue(base.scheduled && base.naturalContact && base.assistant.pureRequest)
        assertNull(base.settings.fallbackChatModelId)
        assertFalse(base.useExternalWebSearch || prepared.scheduledMemorySyncAvailable)
        assertTrue(base.model.tools.isEmpty() && prepared.assembledTools.isEmpty())
        assertEquals(1, prepared.maxSteps)
        assertNull(prepared.sharedMemory)
        assertNull(prepared.frozenAnchorIds)
        assertTrue(prepared.loadedMemories.isEmpty())
        assertTrue(harness.events.none {
            it in listOf("assembleTools", "loadMemories", "openSharedMemory") || it.startsWith("ensureFrozen")
        })
        val user = UIMessage.user("reply").toMessageNode().copy(parentId = conv.messageNodes.single().id)
        val reply = conv.copy(messageNodes = conv.messageNodes + user, activeLeafNodeId = user.id)
        val next = Harness(reply, settings).factory.prepareBase(reply.id, newSession(reply), options)!!
        assertFalse(next.naturalContact || next.assistant.pureRequest)
        assertTrue(next.assistant.enableMemory)
        fun assemble(messages: List<UIMessage>) = app.androidrik.rikkahub.data.ai.buildInternalMessages(
            base.assistant, base.settings, base.model, messages, emptyList(), emptyList(), null, null,
        )
        assertTrue(assemble(listOf(trigger)).any { it.id == trigger.id })
        val history = listOf(trigger, UIMessage.assistant("hello"), UIMessage.user("reply"))
        assertFalse(assemble(history).any { it.id == trigger.id })
        assertEquals(baseModel.id, next.settings.fallbackChatModelId)
    }

    @Test fun historicalRegenerationUsesInvitationAtEndOfRequestRangeOnly() = runBlocking {
        val trigger = UIMessage.system("topic").copy(isSynthetic = true, annotations = listOf(
            UIMessageAnnotation.ScheduledTrigger("scheduled", proactive = true, naturalContact = true),
        ))
        val settings = Settings(chatModelId = baseModel.id, fallbackChatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(Assistant(id = assistantId, enableMemory = true, enableWebSearch = true)))
        for (restricted in listOf(true, false)) {
            val user = UIMessage.user("ordinary")
            val root = (if (restricted) trigger else user).toMessageNode()
            val answer = UIMessage.assistant("hello").toMessageNode().copy(parentId = root.id)
            val tail = (if (restricted) user else trigger).toMessageNode().copy(parentId = answer.id)
            val conv = Conversation(assistantId = assistantId, messageNodes = listOf(root, answer, tail),
                activeLeafNodeId = tail.id)
            val harness = Harness(conv, settings)
            val session = newSession(conv)
            val options = ChatGenerationOptions(messageRange = 0..0)
            val base = harness.factory.prepareBase(conv.id, session, options)!!
            assertEquals(restricted, base.naturalContact)
            assertEquals(restricted, base.assistant.pureRequest)
            val prepared = harness.factory.prepareContext(conv.id, session, base, options, 0L, 0L)
            if (restricted) {
                assertEquals(1, prepared.maxSteps)
                assertTrue(prepared.assembledTools.isEmpty() && prepared.loadedMemories.isEmpty())
                assertNull(prepared.sharedMemory)
                assertNull(base.settings.fallbackChatModelId)
            } else {
                assertTrue(base.assistant.enableMemory)
                assertEquals(baseModel.id, base.settings.fallbackChatModelId)
            }
        }
    }

    private class Harness(
        initialConversation: Conversation,
        var settings: Settings,
        val hasMcpTools: Boolean = false,
        val manualCompressionActive: Boolean = false,
        val loadedAssistantMemories: List<AssistantMemory> = emptyList(),
        val sharedMemorySession: SharedMemorySession? = null,
        val assembledToolsResult: List<Tool> = emptyList(),
    ) {
        val memory = linkedMapOf(initialConversation.id to initialConversation)
        val events = mutableListOf<String>()
        val infoLogs = mutableListOf<String>()
        val warnLogs = mutableListOf<String>()
        val errorReporter = ChatErrorReporter()
        val manualCompressRegistry = ManualCompressionRegistry().apply {
            if (manualCompressionActive) {
                replace(initialConversation.id, Job(), ManualCompressionParams(initialConversation.id, 1_000))
            }
        }
        var nowMs = 100L
        var lastToolRequest: ToolAssemblyRequest? = null
        var lastSharedMemoryDisabled: Boolean? = null
        var lastSharedMemoryScheduled: Boolean? = null
        var lastSharedMemoryOwnIds: Set<String>? = null
        var lastStillEnabledCheck: (() -> Boolean)? = null
        var timingPersistedCount = 0
        var onFileAnchorRead: suspend () -> Unit = {}

        val factory = ChatGenerationRequestFactory(
            awaitSettings = { settings },
            currentSettings = { settings },
            sessions = FakeChatSessionStore(
                db = memory,
                onPutConversation = { id, conv ->
                    events += "putConversation"
                    memory[id] = conv
                },
            ),
            memories = object : GenerationMemoryGateway {
                override suspend fun loadMemories(assistant: Assistant): List<AssistantMemory> {
                    events += "loadMemories"
                    return loadedAssistantMemories
                }

                override suspend fun openSharedMemory(
                    assistant: Assistant,
                    disabled: Boolean,
                    scheduled: Boolean,
                    ownPublicIds: Set<String>,
                    stillEnabled: () -> Boolean,
                ): SharedMemorySession? {
                    events += "openSharedMemory"
                    lastSharedMemoryDisabled = disabled
                    lastSharedMemoryScheduled = scheduled
                    lastSharedMemoryOwnIds = ownPublicIds
                    lastStillEnabledCheck = stillEnabled
                    return sharedMemorySession
                }

                override suspend fun ensureFrozenAnchors(
                    conversationId: Uuid,
                    conversation: Conversation,
                    memories: List<AssistantMemory>,
                ): Set<String> {
                    events += "ensureFrozenAnchors:${memories.size}"
                    return setOf("frozen-entry-1")
                }

                override suspend fun ensureFrozenFileAnchors(
                    conversation: Conversation,
                    storeId: String,
                ): Set<String> {
                    events += "ensureFrozenFileAnchors:$storeId"
                    onFileAnchorRead()
                    return setOf("frozen-file-1")
                }

                override suspend fun loadWorldBookTimingState(conversationId: Uuid): WorldBookTimingState {
                    events += "loadWorldBookTimingState"
                    return WorldBookTimingState()
                }

                override fun persistWorldBookTimingState(conversationId: Uuid, state: WorldBookTimingState?) {
                    timingPersistedCount++
                }
            },
            tools = object : GenerationToolGateway {
                override fun hasAvailableMcpTools(enabledServerIds: Set<Uuid>?): Boolean = hasMcpTools

                override fun snapshotTransformers(): TransformerChains {
                    events += "snapshotTransformers"
                    return TransformerChains(emptyList(), emptyList())
                }

                override suspend fun assembleTools(request: ToolAssemblyRequest): List<Tool> {
                    events += "assembleTools"
                    lastToolRequest = request
                    return assembledToolsResult
                }

                override suspend fun collectAwaitableBackgroundTasks(
                    conversationId: Uuid,
                    session: ConversationSession,
                ): List<String> = listOf("run:sub1")

                override suspend fun persistGoal(conversationId: Uuid, goal: String?) {
                    events += "persistGoal:$goal"
                }

                override suspend fun changeGroupMemory(
                    conversationId: Uuid,
                    change: GroupMemoryChange,
                    actor: GroupChatContext,
                ): GroupMemoryEntry? = null
            },
            errorReporter = errorReporter,
            strings = object : GenerationRequestStrings {
                override val noModelError = "No model"
                override val generationErrorTitle = "Generation Error"
                override val defaultAssistantName = "Default Assistant"
                override val toolsWarning = "Tools unavailable"
                override val toolUnavailableTitle = "Tool Unavailable"
                override val pluginToolConflictTitle = "Plugin tool conflict"
            },
            manualCompressRegistry = manualCompressRegistry,
            snapshotMedia = { conversation ->
                events += "snapshotMedia"
                conversation
            },
            elapsedRealtimeMs = {
                val cur = nowMs
                nowMs += 15L
                cur
            },
            logInfo = { infoLogs += it },
            logWarn = { warnLogs += it },
        )
    }

    private fun newSession(conv: Conversation): ConversationSession =
        ConversationSession(
            id = conv.id,
            initial = conv,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            onIdle = {},
        )

    @Test
    fun `prepareBase reports missing model, strips image generation on scheduled runs, and resolves sender names`() = runBlocking {
        val convId = Uuid.random()
        val conv = Conversation(id = convId, assistantId = assistantId, messageNodes = listOf(UIMessage.user("hi").toMessageNode()))

        // Missing model returns null, logs warning, and records visible error
        val missingModelSettings = Settings(assistants = listOf(Assistant(id = assistantId)))
        val missingHarness = Harness(conv, missingModelSettings)
        val missingResult = missingHarness.factory.prepareBase(convId, newSession(conv), ChatGenerationOptions())
        assertNull(missingResult)
        assertEquals(1, missingHarness.warnLogs.size)
        assertEquals(1, missingHarness.errorReporter.errors.value.size)

        // Scheduled turn strips BuiltInTools.ImageGeneration and honors default assistant name fallback
        val provider = ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(provider),
            assistants = listOf(
                Assistant(id = assistantId, name = "", useAssistantAvatar = true, chatModelId = baseModel.id),
            ),
        )
        val harness = Harness(conv, settings)
        val schedSession = newSession(conv).apply { beginNewTurn("sched:run-42") }
        val base = harness.factory.prepareBase(convId, schedSession, ChatGenerationOptions())
        assertNotNull(base)
        base!!
        assertTrue(base.scheduled)
        assertFalse(BuiltInTools.ImageGeneration in base.model.tools)
        assertEquals("Default Assistant", base.senderName)

        // When useAssistantAvatar is false, senderName falls back to model displayName
        val modelAvatarSettings = settings.copy(
            assistants = listOf(Assistant(id = assistantId, name = "Alpha", useAssistantAvatar = false, chatModelId = baseModel.id))
        )
        val avatarHarness = Harness(conv, modelAvatarSettings)
        val base2 = avatarHarness.factory.prepareBase(convId, newSession(conv), ChatGenerationOptions())!!
        assertFalse(base2.scheduled)
        assertTrue(BuiltInTools.ImageGeneration in base2.model.tools)
        assertEquals("Model Display", base2.senderName)
    }

    @Test
    fun `prepareBase enforces group compression guard and budget only on full non-range runs`() = runBlocking {
        val convId = Uuid.random()
        val tinyModel = baseModel.copy(contextLength = 8_000)
        val hugeModelSettings = Settings(
            chatModelId = tinyModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(tinyModel), apiKey = "k")),
            assistants = listOf(
                Assistant(id = assistantId, name = "Alpha", chatModelId = tinyModel.id),
                Assistant(id = secondAssistantId, name = "Beta", chatModelId = tinyModel.id),
            ),
        )
        val groupConfig = GroupChatConfig(
            members = listOf(GroupChatMember(assistantId, "Alpha"), GroupChatMember(secondAssistantId, "Beta")),
            selectedSpeakerId = assistantId,
        )
        val groupConv = Conversation(
            id = convId,
            assistantId = assistantId,
            title = "Room",
            messageNodes = listOf(UIMessage.user("hello").toMessageNode()),
            upstreamConfig = UpstreamConversationConfig(groupChat = groupConfig),
        )

        val busyHarness = Harness(groupConv, hugeModelSettings, manualCompressionActive = true)
        val busyErr = runCatching {
            busyHarness.factory.prepareBase(convId, newSession(groupConv), ChatGenerationOptions())
        }.exceptionOrNull()
        assertEquals("请等待本群压缩完成", busyErr?.message)

        // Oversized message exceeds group budget when messageRange == null
        val oversizedConv = groupConv.copy(
            messageNodes = listOf(UIMessage.user("w ".repeat(12_000)).toMessageNode()),
        )
        val oversizedHarness = Harness(oversizedConv, hugeModelSettings)
        val budgetErr = runCatching {
            oversizedHarness.factory.prepareBase(convId, newSession(oversizedConv), ChatGenerationOptions())
        }.exceptionOrNull()
        assertEquals("该成员的上下文已超出模型预算，请先压缩或调整本群模型；剩余成员未启动", budgetErr?.message)

        // Group chat senderName formats as "Room · Alpha" when budget fits
        val okHarness = Harness(groupConv, hugeModelSettings)
        val okBase = okHarness.factory.prepareBase(convId, newSession(groupConv), ChatGenerationOptions())!!
        assertEquals("Room · Alpha", okBase.senderName)
        assertNotNull(okBase.groupContext)
    }

    @Test
    fun `preparePreCompression clears suggestions, warns when tool capability missing, and filters invalid tool messages`() = runBlocking {
        val convId = Uuid.random()
        val noToolModel = Model(modelId = "plain", displayName = "Plain", contextLength = 16_000, abilities = emptyList())
        val settings = Settings(
            chatModelId = noToolModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(noToolModel), apiKey = "k")),
            assistants = listOf(Assistant(id = assistantId, name = "A", enableWebSearch = true, chatModelId = noToolModel.id)),
        )
        val pendingUnresolved = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "t1",
                    toolName = "bash",
                    input = "{}",
                    approvalState = ToolApprovalState.Pending,
                )
            ),
        )
        val resumableApproved = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "t2",
                    toolName = "bash",
                    input = "{}",
                    approvalState = ToolApprovalState.Approved,
                )
            ),
        )
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            chatSuggestions = listOf("s1", "s2"),
            messageNodes = listOf(
                UIMessage.user("u").toMessageNode(),
                MessageNode(messages = listOf(UIMessage.assistant("kept"), pendingUnresolved), selectIndex = 1),
                resumableApproved.toMessageNode(),
            ),
        )
        val harness = Harness(conv, settings)
        val base = harness.factory.prepareBase(convId, newSession(conv), ChatGenerationOptions())!!
        harness.factory.preparePreCompression(convId, base)

        val cleaned = harness.memory.getValue(convId)
        assertTrue(cleaned.chatSuggestions.isEmpty())
        assertEquals(1, harness.errorReporter.errors.value.size)
        assertEquals("Tool Unavailable", harness.errorReporter.errors.value.single().title)
        assertEquals(3, cleaned.messageNodes.size)
        // Candidate 1 (pending unresolved) dropped -> selectIndex moved back to 0 ("kept")
        assertEquals(listOf("kept"), cleaned.messageNodes[1].messages.map { it.toText() })
        assertEquals(0, cleaned.messageNodes[1].selectIndex)
        // Resumable approved tool node survived intact
        assertEquals(resumableApproved.id, cleaned.messageNodes[2].currentMessage.id)
    }

    @Test
    fun `prepareContext re-reads live conversation after compression, tags user memoryContext, freezes anchors, and wires tools`() = runBlocking {
        val convId = Uuid.random()
        val provider = ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")
        val assistant = Assistant(
            id = assistantId,
            name = "Alpha",
            chatModelId = baseModel.id,
            enableMemory = true,
            memoryMode = MemoryMode.ENTRIES,
        )
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(provider),
            assistants = listOf(assistant),
            workspaceTaskNoticeEnabled = true,
        )
        val preCompressConv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(UIMessage.user("before compress").toMessageNode()),
        )
        val dummyTool = Tool(name = "sample_tool", description = "sample", execute = { emptyList() })
        val mem1 = AssistantMemory(id = "mem-1", content = "remember this")
        val sharedMem = AssistantMemory(id = "shared-1", content = "shared fact", sharedReadOnly = true)
        val sharedPath = SharedMemoryPath(
            memoryId = 1,
            sourceId = "src",
            publicId = "shared-1",
            revision = 1L,
            membershipId = "m1",
            grantId = "g1",
        )
        val sharedSession = SharedMemorySession(
            entries = listOf(sharedMem),
            paths = listOf(sharedPath),
            refresh = { listOf(sharedPath) },
        )
        val harness = Harness(
            initialConversation = preCompressConv,
            settings = settings,
            loadedAssistantMemories = listOf(mem1),
            sharedMemorySession = sharedSession,
            assembledToolsResult = listOf(dummyTool),
        )
        val session = newSession(preCompressConv).apply {
            beginNewTurn("sched:r1")
            phoneUseAllowedForTurn = true
            phoneUseDeniedForTurn = false
        }
        val base = harness.factory.prepareBase(convId, session, ChatGenerationOptions())!!

        // Simulate maybeAutoCompress mutating the live conversation before prepareContext runs!
        val postCompressUser = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("after compress")),
            annotations = listOf(UIMessageAnnotation.ScheduledTrigger(runId = "r1")),
        )
        val postCompressConv = preCompressConv.copy(
            messageNodes = preCompressConv.messageNodes + postCompressUser.toMessageNode(),
        )
        harness.memory[convId] = postCompressConv
        session.state.value = postCompressConv

        val prepared = harness.factory.prepareContext(
            conversationId = convId,
            session = session,
            base = base,
            options = ChatGenerationOptions(),
            prepStartedAt = 10L,
            autoCompressAt = 40L,
        )

        // Post-compression live conversation was read and last USER message got tagged with memoryContext
        assertEquals(2, prepared.conversation.currentMessages.size)
        assertNotNull(prepared.conversation.currentMessages.last().memoryContext)
        assertTrue("loadMemories" in harness.events)
        assertTrue("openSharedMemory" in harness.events)
        assertEquals(setOf("mem-1"), harness.lastSharedMemoryOwnIds)
        assertEquals(false, harness.lastSharedMemoryDisabled)
        assertEquals(true, harness.lastSharedMemoryScheduled)
        assertTrue(harness.lastStillEnabledCheck?.invoke() == true)

        // Tool assembly received turnOwner, notice target, allowPhoneUse, and plugin error reporter
        val toolReq = harness.lastToolRequest!!
        assertEquals("sched:r1", toolReq.turnOwner?.wire)
        assertEquals(postCompressUser.id.toString(), toolReq.workspaceNoticeTarget?.anchorMessageId)
        assertTrue(toolReq.allowPhoneUse)
        toolReq.onPluginToolsRejected("plug-x", setOf("conflict_tool"))
        assertEquals("Plugin tool conflict", harness.errorReporter.errors.value.last().title)

        // Timing log, entry anchors (no file anchors for ENTRIES), WorldBook session, maxSteps, scheduled sync flags
        assertTrue(harness.infoLogs.single().startsWith("turn prep phases on "))
        assertEquals(setOf("frozen-entry-1"), prepared.frozenAnchorIds)
        assertNull(harness.factory.freezeFileAnchors(base.assistant, prepared.conversation))
        assertNotNull(prepared.worldBookTimingSession)
        assertTrue("loadWorldBookTimingState" in harness.events)
        assertEquals(256, prepared.maxSteps)
        assertTrue(prepared.mayNeedScheduledMemorySync)
        assertTrue(prepared.scheduledMemorySyncAvailable)
        assertSame(session.currentTurn, prepared.generationTurn)
        assertEquals("sched:r1", prepared.generationOwner)
        assertSame(dummyTool, prepared.assembledTools.single())
    }

    @Test
    fun replyViewportFollowsTheActualAssistantIncludingGroupPlaceholders() = runBlocking {
        val assistant = Assistant(id = assistantId, chatModelId = baseModel.id, enableMemory = false)
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(assistant),
        )
        val reply = UIMessage.assistant("existing")
        val conv = Conversation(id = Uuid.random(), assistantId = assistantId,
            messageNodes = listOf(UIMessage.user("hi").toMessageNode(), reply.toMessageNode()))
        val harness = Harness(conv, settings)
        val session = newSession(conv)
        val job = SupervisorJob()
        session.setJob(job)
        try {
            val base = harness.factory.prepareBase(conv.id, session, ChatGenerationOptions())!!
            suspend fun prepare(options: ChatGenerationOptions, group: Boolean = false): ReplyViewport {
                val member = GroupChatMember(assistantId, "Alice")
                val context = if (group) app.androidrik.rikkahub.data.model.GroupChatContext(member, listOf(member)) else null
                harness.factory.prepareContext(conv.id, session, base.copy(groupContext = context), options, 0L, 10L)
                return requireNotNull(session.replyViewport.value).also { assertSame(job, it.job) }
            }
            assertTrue(prepare(ChatGenerationOptions(initialRecoveryHint = "continue")).continuing)
            assertTrue(prepare(ChatGenerationOptions(resumeToolApproval = true)).continuing)
            assertFalse(prepare(ChatGenerationOptions(messageRange = 0..1)).continuing)
            val speaker = prepare(ChatGenerationOptions(), group = true)
            assertFalse(speaker.continuing)
            assertTrue(speaker.messageId != null && speaker.messageId != reply.id)
            assertTrue(prepare(ChatGenerationOptions(resumeGroupTools = true), group = true).continuing)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `prepareContext captures per-turn identity across approval resume, group speaker switch, and same-owner new turn`() = runBlocking {
        val convId = Uuid.random()
        val assistant = Assistant(id = assistantId, name = "Alpha", chatModelId = baseModel.id, enableMemory = false)
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(assistant),
        )
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(UIMessage.user("run").toMessageNode()),
        )
        val harness = Harness(conv, settings)
        val session = newSession(conv)
        session.beginNewTurn("sched:same")
        val base = harness.factory.prepareBase(convId, session, ChatGenerationOptions())!!
        val preparedA = harness.factory.prepareContext(convId, session, base, ChatGenerationOptions(), 0L, 10L)
        val turnA = preparedA.generationTurn
        assertSame(session.currentTurn, turnA)

        // Approval resume and group speaker switch retain the same ConversationTurn identity.
        val preparedResume = harness.factory.prepareContext(
            convId,
            session,
            base,
            ChatGenerationOptions(resumeToolApproval = true),
            0L,
            10L,
        )
        assertSame(turnA, preparedResume.generationTurn)
        session.beginGroupSpeakerTurn()
        assertSame(turnA, session.currentTurn)

        // A new turn with the exact same owner string receives a distinct ConversationTurn.
        session.beginNewTurn("sched:same")
        val preparedB = harness.factory.prepareContext(convId, session, base, ChatGenerationOptions(), 0L, 10L)
        val turnB = preparedB.generationTurn
        assertNotSame(turnA, turnB)
        assertEquals(preparedA.generationOwner, preparedB.generationOwner)

        val writes = mutableListOf<Triple<String, String, String>>()
        val evidence = ScheduledMemoryEvidence { id, status, receipts -> writes += Triple(id, status, receipts); 1 }
        evidence.recordScheduledMemorySync(session, preparedA.generationMessages, false, preparedA.generationTurn)
        assertTrue(writes.isEmpty())
        evidence.recordScheduledMemorySync(session, preparedB.generationMessages, false, preparedB.generationTurn)
        evidence.recordScheduledMemorySync(session, preparedB.generationMessages, false, preparedB.generationTurn)
        assertEquals(listOf(Triple("same", "disabled", "[]")), writes)
    }

    @Test
    fun `cancellation during file anchor IO sees the new reply and no stale recovery snapshots`() = runBlocking {
        val assistant = Assistant(id = assistantId, chatModelId = baseModel.id,
            enableMemory = true, memoryMode = MemoryMode.FILES)
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")),
            assistants = listOf(assistant),
        )
        val reply = UIMessage.assistant("continue")
        val conv = Conversation(id = Uuid.random(), assistantId = assistantId, messageNodes = listOf(reply.toMessageNode()))
        val harness = Harness(conv, settings)
        val session = newSession(conv)
        session.lastCommittedMessages.value = listOf(UIMessage.assistant("old commit"))
        session.interruptedStreamMessages.value = listOf(UIMessage.assistant("old stream"))
        val cancelled = kotlinx.coroutines.CancellationException("cancel file read")
        harness.onFileAnchorRead = { throw cancelled }
        val options = ChatGenerationOptions()
        val base = harness.factory.prepareBase(conv.id, session, options)!!
        val error = runCatching {
            val prepared = harness.factory.prepareContext(conv.id, session, base, options, 0L, 10L)
            harness.factory.freezeFileAnchors(base.assistant, prepared.conversation)
        }.exceptionOrNull()
        assertSame(cancelled, error)
        assertEquals(reply.id, session.replyMessageId.value)
        assertNull(session.lastCommittedMessages.value)
        assertNull(session.interruptedStreamMessages.value)
        assertEquals(listOf("snapshotTransformers", "ensureFrozenFileAnchors:${assistant.memoryId()}"),
            harness.events.takeLast(2))
    }

    @Test
    fun `prepareContext freezes file anchors for FILES mode and computes group maxSteps without memories`() = runBlocking {
        val convId = Uuid.random()
        val provider = ProviderSetting.OpenAI(models = listOf(baseModel), apiKey = "k")
        val filesAssistant = Assistant(
            id = assistantId,
            name = "FilesBot",
            chatModelId = baseModel.id,
            enableMemory = true,
            memoryMode = MemoryMode.FILES,
        )
        val secondAssistant = Assistant(id = secondAssistantId, name = "Beta", chatModelId = baseModel.id)
        val settings = Settings(
            chatModelId = baseModel.id,
            providers = listOf(provider),
            assistants = listOf(filesAssistant, secondAssistant),
        )

        // Direct FILES mode conversation
        val directConv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(UIMessage.user("hi").toMessageNode(), UIMessage.assistant("old").toMessageNode()),
        )
        val filesHarness = Harness(directConv, settings)
        val filesSession = newSession(directConv)
        val filesOpts = ChatGenerationOptions(messageRange = 0..0)
        val filesBase = filesHarness.factory.prepareBase(convId, filesSession, filesOpts)!!
        val filesPrepared = filesHarness.factory.prepareContext(convId, filesSession, filesBase, filesOpts, 0L, 10L)
        assertFalse("loadMemories" in filesHarness.events)
        assertNull(filesPrepared.frozenAnchorIds)
        assertFalse(filesHarness.events.any { it.startsWith("ensureFrozenFileAnchors") })
        assertNull(filesHarness.factory.freezeFileAnchors(filesBase.assistant, directConv.copy(memoryDisabled = true)))
        assertEquals(setOf("frozen-file-1"), filesHarness.factory.freezeFileAnchors(filesBase.assistant, filesPrepared.conversation))
        assertEquals("ensureFrozenFileAnchors:${filesAssistant.memoryId()}", filesHarness.events.last())
        assertNull(filesPrepared.compressionWindow)
        assertEquals(1, filesPrepared.promptMessages.size)

        // Group chat skips memories, anchors, and worldBookTiming; caps maxSteps cleanly
        val groupConfig = GroupChatConfig(
            members = listOf(GroupChatMember(assistantId, "FilesBot"), GroupChatMember(secondAssistantId, "Beta")),
            selectedSpeakerId = assistantId,
        )
        val groupConv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(UIMessage.user("team").toMessageNode()),
            upstreamConfig = UpstreamConversationConfig(groupChat = groupConfig),
        )
        val groupHarness = Harness(
            initialConversation = groupConv,
            settings = settings,
            assembledToolsResult = listOf(Tool(name = "gtool", description = "group tool", execute = { emptyList() })),
        )
        val groupOpts = ChatGenerationOptions(
            resumeGroupTools = true,
            groupMaxStepsOverride = 5,
            groupDecisionAnnotation = UIMessageAnnotation.GroupTurnDecision("auto", 1, 3, reason = "next"),
        )
        val groupSession = newSession(groupConv)
        val groupBase = groupHarness.factory.prepareBase(convId, groupSession, groupOpts)!!
        val groupPrepared = groupHarness.factory.prepareContext(convId, groupSession, groupBase, groupOpts, 0L, 10L)
        assertFalse("loadMemories" in groupHarness.events)
        assertNull(groupPrepared.frozenAnchorIds)
        assertNull(groupPrepared.worldBookTimingSession)
        assertEquals(5, groupPrepared.maxSteps)
    }
}
