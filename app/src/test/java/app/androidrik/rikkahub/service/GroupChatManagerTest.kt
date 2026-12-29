package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.files.GroupWorkspaceManager
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatContext
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupFloatOverride
import app.androidrik.rikkahub.data.model.GroupMcpGrant
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupMemoryBank
import app.androidrik.rikkahub.data.model.GroupMemoryEntry
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.GroupSkillGrant
import app.androidrik.rikkahub.data.model.GroupToolCapability
import app.androidrik.rikkahub.data.model.GroupWorkspacePermission
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.groupPublicSources
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** design-chatservice-responsibility-refactoring-2026-12-13 P11b · service/ChatService.kt */
class GroupChatManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val model = Model(modelId = "chat-model", displayName = "Chat", contextLength = 10_000)
    private val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "k")
    private val memberA = Uuid.random()
    private val memberB = Uuid.random()
    private val memberC = Uuid.random()

    private fun testSettings(): Settings = Settings(
        chatModelId = model.id,
        providers = listOf(provider),
        assistants = listOf(
            Assistant(id = memberA, name = "Alpha", chatModelId = model.id),
            Assistant(id = memberB, name = "Beta", chatModelId = model.id),
            Assistant(id = memberC, name = "", chatModelId = model.id),
        ),
    )

    private class Harness(
        val settings: Settings,
        workspaceDir: java.io.File,
        private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    ) {
        val db = linkedMapOf<Uuid, Conversation>()
        val sessions = linkedMapOf<Uuid, ConversationSession>()
        val events = mutableListOf<String>()
        val manualCompressRegistry = ManualCompressionRegistry()
        val auxJobs = AuxJobRegistry()
        val errorReporter = ChatErrorReporter()
        var failBeforeDelete = false
        var failAfterDelete = false
        var activeTitlePersistCalls = 0
        var lastPersistedTitle: String? = null

        fun setManualCompressing(conversationId: Uuid, active: Boolean) {
            if (active) {
                manualCompressRegistry.replace(conversationId, Job(), ManualCompressionParams(conversationId, 1_000))
            } else {
                manualCompressRegistry.cancel(conversationId)
            }
        }

        val manager = GroupChatManager(
            awaitSettings = { settings },
            currentSettings = { settings },
            conversations = FakeChatSessionStore(
                db = db,
                sessions = sessions,
                sessionScope = scope,
                onRemoveSession = { events += "removeSession" },
            ),
            persistence = object : GroupConversationPersistence {
                override suspend fun insertConversation(conversation: Conversation) {
                    db[conversation.id] = conversation
                }
                override suspend fun getConversationById(conversationId: Uuid): Conversation? {
                    events += "getConversationById"
                    return db[conversationId]
                }
                override suspend fun existsConversationById(conversationId: Uuid) = conversationId in db
                override suspend fun updateUpstreamConfig(conversationId: Uuid, upstreamConfig: UpstreamConversationConfig?) {
                    db[conversationId] = db.getValue(conversationId).copy(upstreamConfig = upstreamConfig)
                }
                override suspend fun updateUpstreamConfigAndTitle(
                    conversationId: Uuid,
                    upstreamConfig: UpstreamConversationConfig?,
                    titleToPersist: String?,
                ) {
                    val base = db.getValue(conversationId).copy(upstreamConfig = upstreamConfig)
                    if (titleToPersist != null) {
                        activeTitlePersistCalls++
                        lastPersistedTitle = titleToPersist
                        db[conversationId] = base.copy(title = titleToPersist)
                    } else {
                        db[conversationId] = base
                    }
                }
                override suspend fun updateUpstreamConfigAndMemoryDisabled(
                    conversationId: Uuid,
                    upstreamConfig: UpstreamConversationConfig?,
                    memoryDisabled: Boolean,
                ) {
                    db[conversationId] = db.getValue(conversationId).copy(
                        upstreamConfig = upstreamConfig,
                        memoryDisabled = memoryDisabled,
                    )
                }
                override suspend fun deleteConversation(conversation: Conversation, deleteFiles: Boolean) {
                    events += "deleteConversation(deleteFiles=$deleteFiles)"
                    if (failBeforeDelete) error("delete failed")
                    db.remove(conversation.id)
                    if (failAfterDelete) error("attachment cleanup failed")
                }
            },
            deletionHooks = object : GroupDeletionHooks {
                override suspend fun cancelAndJoinPreCompress(conversationId: Uuid) {
                    val deletingFlag = sessions[conversationId]?.deleting == true
                    events += "cancelAndJoinPreCompress(deleting=$deletingFlag)"
                }
                override suspend fun stopGenerationWithoutPersist(session: ConversationSession) {
                    assertTrue(session.immediateSendMutex.isLocked)
                    assertTrue(session.deleting)
                    events += "stopGenerationWithoutPersist"
                }
                override fun cleanupQueuedAttachments(message: QueuedMessage) {
                    events += "cleanupQueuedAttachments"
                }
            },
            workspaceManager = GroupWorkspaceManager(workspaceDir),
            strings = object : GroupChatStrings {
                override val deleteBusyCompressing: String get() = busyCompressingString
                override val deleteNotGroup: String get() = notGroupString
            },
            manualCompressRegistry = manualCompressRegistry,
            auxJobs = auxJobs,
            errorReporter = errorReporter,
            clockMs = { 12_345L },
        )

        var busyCompressingString: String = "busy compressing"
        var notGroupString: String = "not group"
    }

    @Test
    fun `createGroupConversation builds default title, sets memoryDisabled, and rejects missing assistant`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("w1"))

        val createdId = harness.manager.createGroupConversation("", listOf(memberA, memberC))
        val saved = harness.db.getValue(createdId)
        assertTrue(saved.memoryDisabled)
        assertEquals("群聊 · Alpha、未命名助手", saved.title)
        assertEquals(listOf(memberA, memberC), saved.groupChat?.members?.map { it.assistantId })

        val missingErr = runCatching {
            harness.manager.createGroupConversation("bad", listOf(memberA, Uuid.random()))
        }.exceptionOrNull()
        assertTrue(missingErr is IllegalArgumentException)
    }

    @Test
    fun `updateGroupChat and updateGroupReplySelection preserve member overrides and honor title guard`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val harness = Harness(testSettings(), temp.newFolder("w2"), scope)
        val convId = harness.manager.createGroupConversation("Room", listOf(memberA, memberB))

        harness.manager.updateGroupMemberOverrides(convId, memberA) {
            GroupMemberOverrides(temperature = GroupFloatOverride(0.25f))
        }
        harness.manager.updateGroupCapabilities(
            conversationId = convId,
            memoryEnabled = true,
            allowed = setOf(GroupToolCapability.TIME),
            members = mapOf(memberA to setOf(GroupToolCapability.MEMORY_WRITE)),
        )
        assertFalse(harness.db.getValue(convId).memoryDisabled)

        // Busy session rejects updateGroupChat
        val busyJob: Job = scope.launch { awaitCancellation() }
        harness.sessions.getValue(convId).setJob(busyJob)
        assertTrue(runCatching {
            harness.manager.updateGroupChat(
                convId,
                GroupChatConfig(listOf(GroupChatMember(memberA, "Alpha"), GroupChatMember(memberB, "Beta"))),
                title = "Blocked",
            )
        }.isFailure)
        busyJob.cancel()

        // Updating roster without title leaves persisted title untouched and preserves member overrides & grants
        harness.manager.updateGroupChat(
            convId,
            GroupChatConfig(
                members = listOf(GroupChatMember(memberA, "Alpha"), GroupChatMember(memberB, "Beta"), GroupChatMember(memberC, "Gamma")),
                selectedSpeakerId = memberB,
                replyMode = GroupReplyMode.IN_ORDER,
            ),
            title = null,
        )
        assertEquals(0, harness.activeTitlePersistCalls)
        val updatedGroup = harness.db.getValue(convId).groupChat!!
        assertEquals(0.25f, updatedGroup.members.first { it.assistantId == memberA }.overrides.temperature?.value)
        assertEquals(setOf(GroupToolCapability.MEMORY_WRITE), updatedGroup.members.first { it.assistantId == memberA }.allowedTools)
        assertEquals(memberB, updatedGroup.selectedSpeakerId)

        // Supplying title persists title
        harness.manager.updateGroupChat(convId, updatedGroup, title = "Renamed Room")
        assertEquals(1, harness.activeTitlePersistCalls)
        assertEquals("Renamed Room", harness.db.getValue(convId).title)

        // updateGroupReplySelection only updates selection, ignoring altered roster/overrides in snapshot
        val spoofedSnapshot = GroupChatConfig(
            members = listOf(
                GroupChatMember(memberA, "Tampered", overrides = GroupMemberOverrides(temperature = GroupFloatOverride(1.9f))),
                GroupChatMember(memberC, "Gamma"),
            ),
            selectedSpeakerId = memberC,
            replyMode = GroupReplyMode.CUSTOM,
            replyOrder = listOf(memberC, memberA),
        )
        harness.manager.updateGroupReplySelection(convId, spoofedSnapshot)
        val afterSelection = harness.db.getValue(convId).groupChat!!
        assertEquals(3, afterSelection.members.size)
        assertEquals(0.25f, afterSelection.members.first { it.assistantId == memberA }.overrides.temperature?.value)
        assertEquals(GroupReplyMode.CUSTOM, afterSelection.replyMode)
        assertEquals(listOf(memberC, memberA), afterSelection.replyOrder)
    }

    @Test
    fun `changeGroupMemory and restoreGroupMemory enforce permissions, evidence, and compression lock`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("w3"))
        val convId = harness.manager.createGroupConversation("Mem", listOf(memberA, memberB))
        val sourceMsg = UIMessage.user("Important shared decision")
        val sourceNode = sourceMsg.toMessageNode()
        val withMsg = harness.db.getValue(convId).copy(
            messageNodes = listOf(sourceNode),
            activeLeafNodeId = sourceNode.id,
        )
        harness.db[convId] = withMsg
        harness.sessions.getValue(convId).state.value = withMsg

        harness.manager.updateGroupCapabilities(
            conversationId = convId,
            memoryEnabled = true,
            allowed = setOf(GroupToolCapability.TIME, GroupToolCapability.MEMORY_WRITE),
            members = mapOf(memberA to setOf(GroupToolCapability.TIME, GroupToolCapability.MEMORY_WRITE)),
        )

        val currentConv = harness.sessions.getValue(convId).state.value
        val validSources = currentConv.groupPublicSources()
        assertEquals(1, validSources.size)
        val actorCtx = GroupChatContext(
            speaker = GroupChatMember(memberA, "Alpha"),
            members = currentConv.groupChat!!.members,
            conversationId = convId,
            publicMemory = currentConv.groupChat!!.memory,
            publicSources = validSources,
            writeEvidence = validSources,
            allowedTools = setOf(GroupToolCapability.MEMORY_WRITE),
        )

        // Stale evidence rejection
        val badSourceErr = runCatching {
            harness.manager.changeGroupMemory(
                convId,
                GroupMemoryChange(content = "Fact", sourceMessageIds = listOf(Uuid.random())),
                actor = actorCtx,
            )
        }.exceptionOrNull()
        assertTrue(badSourceErr is IllegalArgumentException)

        // Valid write
        val entry = harness.manager.changeGroupMemory(
            convId,
            GroupMemoryChange(content = "Agreed architecture", sourceMessageIds = listOf(sourceMsg.id)),
            actor = actorCtx,
        )
        assertNotNull(entry)
        assertEquals(1, harness.db.getValue(convId).groupChat!!.memory.entries.size)

        // Delete & restore via event history
        val revisionAfterAdd = harness.db.getValue(convId).groupChat!!.memory.revision
        val deleted = harness.manager.changeGroupMemory(
            convId,
            GroupMemoryChange(id = entry!!.id, content = null, expectedRevision = revisionAfterAdd),
        )
        assertNull(deleted)
        assertTrue(harness.db.getValue(convId).groupChat!!.memory.entries.isEmpty())

        val deleteEventId = harness.db.getValue(convId).groupChat!!.memory.history.last().id
        // Deleted entry has old == null so expectedCurrentRevision must be null
        harness.manager.restoreGroupMemory(convId, deleteEventId, expectedCurrentRevision = null)
        assertEquals(1, harness.db.getValue(convId).groupChat!!.memory.entries.size)

        // Manual compression blocks memory mutation
        harness.setManualCompressing(convId, true)
        assertTrue(runCatching {
            harness.manager.restoreGroupMemory(convId, deleteEventId, null)
        }.isFailure)
        harness.setManualCompressing(convId, false)
    }

    @Test(timeout = 10_000)
    fun `deletion waits for an in-flight interrupt save and then removes the last snapshot`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("in-flight"))
        val id = harness.manager.createGroupConversation("Pending", listOf(memberA, memberB))
        val session = harness.sessions.getValue(id)
        session.immediateSendMutex.lock()
        val deletion = launch(start = CoroutineStart.UNDISPATCHED) { harness.manager.deleteGroupConversation(id) }
        try {
            assertFalse(deletion.isCompleted)
            assertTrue(id in harness.db)
            harness.db[id] = session.state.value.copy(title = "last stop write")
        } finally {
            session.immediateSendMutex.unlock()
        }
        deletion.join()
        assertTrue(session.deleting)
        assertNull(harness.db[id])
        assertNull(harness.sessions[id])
    }

    @Test
    fun `failed deletion only reopens the session if its database row survived`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("failed-delete"))
        val id = harness.manager.createGroupConversation("Group", listOf(memberA, memberB))
        val session = harness.sessions.getValue(id)

        harness.failBeforeDelete = true
        assertEquals("delete failed", runCatching { harness.manager.deleteGroupConversation(id) }.exceptionOrNull()?.message)
        assertFalse(session.deleting)
        assertTrue(id in harness.db)

        harness.failBeforeDelete = false
        harness.failAfterDelete = true
        val error = runCatching { harness.manager.deleteGroupConversation(id) }.exceptionOrNull()
        assertEquals("attachment cleanup failed", error?.message)
        assertTrue(session.deleting)
        assertNull(session.state.value.groupChat)
        assertNull(harness.db[id])
    }

    @Test
    fun `direct deletion stops the live session before deleting and cannot delete a group`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("direct-delete"))
        val group = harness.manager.createGroupConversation("Group", listOf(memberA, memberB))
        assertTrue(runCatching { harness.manager.deleteDirectConversation(group) }.isFailure)
        assertTrue(group in harness.db)

        val id = Uuid.random()
        val chat = Conversation.ofId(id, memberA)
        harness.db[id] = chat
        val session = ConversationSession(id, chat, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), {})
        harness.sessions[id] = session
        session.messageQueue.enqueue(parts = listOf(UIMessagePart.Text("queued")))
        harness.events.clear()
        harness.manager.deleteDirectConversation(id)
        assertEquals(
            listOf(
                "getConversationById", "cancelAndJoinPreCompress(deleting=true)",
                "stopGenerationWithoutPersist", "getConversationById", "deleteConversation(deleteFiles=true)",
                "cleanupQueuedAttachments", "removeSession",
            ),
            harness.events,
        )
        assertTrue(session.messageQueue.state.value.messages.isEmpty())
        assertNull(harness.db[id])
        assertNull(harness.sessions[id])
    }

    @Test
    fun `deleteGroupConversation guards state and preserves exact 12-step deletion order`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("w4"))
        val convId = harness.manager.createGroupConversation("Del", listOf(memberA, memberB))
        val session = harness.sessions.getValue(convId)
        val userNode = UIMessage.user("hello").toMessageNode()
        val loadedConv = harness.db.getValue(convId).copy(messageNodes = listOf(userNode), activeLeafNodeId = userNode.id)
        harness.db[convId] = loadedConv
        session.state.value = loadedConv
        session.messageQueue.enqueue(parts = listOf(UIMessagePart.Text("queued 1")))

        val activeAuxJob = Job().apply {
            invokeOnCompletion { harness.events += "cancelAuxJobs" }
        }
        harness.auxJobs.replace(convId, AuxJobRegistry.Kind.TITLE, activeAuxJob)
        val unrelatedConvId = Uuid.random()
        harness.errorReporter.addError(IllegalStateException("group error"), conversationId = convId)
        harness.errorReporter.addError(IllegalStateException("other error"), conversationId = unrelatedConvId)

        // Busy compression rejected before touching anything
        harness.setManualCompressing(convId, true)
        val busyErr = runCatching { harness.manager.deleteGroupConversation(convId) }.exceptionOrNull()
        assertEquals("busy compressing", busyErr?.message)
        assertFalse(activeAuxJob.isCancelled)
        assertFalse("cancelAuxJobs" in harness.events)
        harness.setManualCompressing(convId, false)
        harness.events.clear()

        // Non-group rejected
        val privateId = Uuid.random()
        harness.db[privateId] = Conversation.ofId(privateId)
        val nonGroupErr = runCatching { harness.manager.deleteGroupConversation(privateId) }.exceptionOrNull()
        assertEquals("not group", nonGroupErr?.message)
        harness.events.clear()

        // Execute real 12-step deletion
        harness.manager.deleteGroupConversation(convId)

        assertTrue(activeAuxJob.isCancelled)
        assertEquals(listOf(unrelatedConvId), harness.errorReporter.errors.value.map { it.conversationId })
        assertEquals(
            listOf(
                "getConversationById",
                "cancelAuxJobs",
                "cancelAndJoinPreCompress(deleting=true)",
                "stopGenerationWithoutPersist",
                "getConversationById",
                "deleteConversation(deleteFiles=true)",
                "cleanupQueuedAttachments",
                "removeSession",
            ),
            harness.events,
        )
        assertNull(harness.db[convId])
        assertNull(harness.sessions[convId])
        assertTrue(session.state.value.messageNodes.isEmpty())
    }

    @Test
    fun `createGroupConversation with config and duplicateGroupConversation strip grants and history`() = runBlocking {
        val harness = Harness(testSettings(), temp.newFolder("w5"))
        val digest = "b".repeat(64)
        val rawConfig = GroupChatConfig(
            members = listOf(
                GroupChatMember(
                    assistantId = memberA,
                    name = "OldA",
                    overrides = GroupMemberOverrides(temperature = GroupFloatOverride(0.6f)),
                    allowedTools = setOf(GroupToolCapability.MEMORY_WRITE),
                    mcpGrants = setOf(GroupMcpGrant(Uuid.random(), "tool", digest)),
                    skillGrants = setOf(GroupSkillGrant("skill", digest)),
                    workspacePermissions = setOf(GroupWorkspacePermission.READ),
                ),
                GroupChatMember(assistantId = memberB, name = "OldB"),
            ),
            replyMode = GroupReplyMode.IN_ORDER,
            memory = GroupMemoryBank(
                enabled = true,
                revision = 1L,
                entries = listOf(GroupMemoryEntry(content = "private", revision = 1L, updatedAt = 1L)),
            ),
            allowedTools = setOf(GroupToolCapability.TIME),
            mcpGrants = setOf(GroupMcpGrant(Uuid.random(), "srv", digest)),
            skillGrants = setOf(GroupSkillGrant("sk", digest)),
            workspaceEnabled = true,
            workspacePermissions = setOf(GroupWorkspacePermission.READ),
            linuxImageId = digest,
        )

        val createdId = harness.manager.createGroupConversation("From Template", rawConfig)
        val created = harness.db.getValue(createdId)
        val createdGroup = created.groupChat!!
        assertTrue(created.memoryDisabled)
        assertEquals(GroupReplyMode.IN_ORDER, createdGroup.replyMode)
        assertEquals(0.6f, createdGroup.members[0].overrides.temperature?.value)
        assertFalse(createdGroup.memory.enabled)
        assertTrue(createdGroup.allowedTools.isEmpty())
        assertTrue(createdGroup.mcpGrants.isEmpty())
        assertTrue(createdGroup.skillGrants.isEmpty())
        assertFalse(createdGroup.workspaceEnabled)
        assertNull(createdGroup.linuxImageId)

        // 模拟已有历史和授权后复制群聊：不带历史消息、不带敏感授权
        val userNode = UIMessage.user("history line").toMessageNode()
        harness.db[createdId] = created.copy(
            messageNodes = listOf(userNode),
            activeLeafNodeId = userNode.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = rawConfig),
            memoryDisabled = false,
        )
        val duplicatedId = harness.manager.duplicateGroupConversation(createdId)
        val duplicated = harness.db.getValue(duplicatedId)
        val duplicatedGroup = duplicated.groupChat!!
        assertEquals("From Template（副本）", duplicated.title)
        assertTrue(duplicated.messageNodes.isEmpty())
        assertTrue(duplicated.memoryDisabled)
        assertEquals(GroupReplyMode.IN_ORDER, duplicatedGroup.replyMode)
        assertEquals(0.6f, duplicatedGroup.members[0].overrides.temperature?.value)
        assertFalse(duplicatedGroup.memory.enabled)
        assertTrue(duplicatedGroup.allowedTools.isEmpty())
        assertTrue(duplicatedGroup.mcpGrants.isEmpty())
        assertTrue(duplicatedGroup.skillGrants.isEmpty())
        assertFalse(duplicatedGroup.workspaceEnabled)
        assertTrue(duplicatedGroup.workspacePermissions.isEmpty())
        assertNull(duplicatedGroup.linuxImageId)
    }
}
