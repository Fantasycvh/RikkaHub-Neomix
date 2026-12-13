package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.prompts.buildCompactionCheckpointText
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.export.ExportModelLabelMode
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.NodeSummary
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.taskAnchorSuffix
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.web.BadRequestException
import app.androidrik.rikkahub.web.NotFoundException
import java.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** design-chatservice-responsibility-refactoring-2026-12-13 P12 · service/ChatService.kt */
class ChatMessageEditorTest {

    private val assistantId = Uuid.random()

    private class Harness(
        initial: Conversation,
        private val hydratedConversation: Conversation = initial,
        private val settings: Settings = Settings(assistants = listOf(Assistant(id = initial.assistantId))),
        private val titlesByAssistant: Map<Uuid, Set<String>> = emptyMap(),
        private val fileCopies: Map<String, String> = emptyMap(),
    ) {
        val db = linkedMapOf(initial.id to initial)
        val memory = linkedMapOf(initial.id to initial)
        val events = mutableListOf<String>()
        var branchNotices = 0
        var savedCheckpointId = 42L

        val editor = ChatMessageEditor(
            latestSettings = { settings },
            conversations = object : MessageEditorConversationAccess {
                override fun currentConversation(conversationId: Uuid): Conversation =
                    memory.getValue(conversationId)

                override suspend fun hydrateAll(conversationId: Uuid) {
                    events += "hydrateAll:$conversationId"
                    memory[conversationId] = hydratedConversation
                }

                override fun putConversation(conversationId: Uuid, conversation: Conversation) {
                    events += "putConversation:$conversationId"
                    memory[conversationId] = conversation
                }

                override suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) {
                    events += "saveConversation:$conversationId"
                    memory[conversationId] = conversation
                    db[conversationId] = conversation
                }
            },
            persistence = object : MessageEditorPersistence {
                override suspend fun getTitlesOfAssistant(assistantId: Uuid): Set<String> {
                    events += "getTitlesOfAssistant"
                    return titlesByAssistant[assistantId].orEmpty()
                }

                override suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary {
                    events += "addCompressionCheckpoint"
                    return checkpoint.copy(id = savedCheckpointId++)
                }

                override fun copyLocalFile(url: String): String? {
                    events += "copyLocalFile:$url"
                    return fileCopies[url]
                }
            },
            onBranchStructureChanged = {
                branchNotices++
                events += "branchNotice"
            },
        )
    }

    @Test
    fun `editMessage ignores empty input, hydrates sparse when needed, inherits attribution, and respects group vs regex`() = runBlocking {
        val convId = Uuid.random()
        val olderTime = kotlin.time.Instant.fromEpochMilliseconds(1_700_000_000_000).toLocalDateTime(TimeZone.currentSystemDefault())
        val modelId = Uuid.random()
        val candidate0 = UIMessage.assistant("cand0").copy(
            modelId = modelId,
            modelNameSnapshot = "gpt-test",
            providerNameSnapshot = "prov-test",
            createdAt = olderTime,
            usage = TokenUsage(promptTokens = 10, completionTokens = 20),
            finishReason = "stop",
            finishIncomplete = true,
            annotations = listOf(UIMessageAnnotation.PartialFailure),
        )
        val candidate1 = UIMessage.assistant("cand1")
        val targetNode = MessageNode(messages = listOf(candidate0, candidate1), selectIndex = 1)
        val tailNode = UIMessage.user("tail").toMessageNode().copy(parentId = targetNode.id)
        val full = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(targetNode, tailNode),
            activeLeafNodeId = tailNode.id,
        )
        val sparse = full.copy(
            messageNodes = listOf(tailNode),
            nodeSummaries = listOf(
                NodeSummary(targetNode.id, null, 0, 1, candidate1.id.toString(), 10L),
                NodeSummary(tailNode.id, targetNode.id, 1, 0, tailNode.currentMessage.id.toString(), 10L),
            ),
        )
        val editRegex = AssistantRegex(
            findRegex = "raw",
            replaceString = "CLEAN",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            runOnEdit = true,
        )
        val settings = Settings(assistants = listOf(Assistant(id = assistantId, regexes = listOf(editRegex))))
        val harness = Harness(initial = sparse, hydratedConversation = full, settings = settings)

        // Empty input does nothing and avoids hydration
        harness.editor.editMessage(convId, candidate0.id, listOf(UIMessagePart.Text("   ")))
        assertTrue(harness.events.isEmpty())

        // Editing candidate0 (not currently selected candidate1) hydrates sparse and preserves source attribution only
        harness.editor.editMessage(convId, candidate0.id, listOf(UIMessagePart.Text("raw body")), keepFollowing = true)
        assertTrue("hydrateAll:$convId" in harness.events)
        val savedNode = harness.db.getValue(convId).messageNodes.first { it.id == targetNode.id }
        assertEquals(2, savedNode.selectIndex)
        val edited = savedNode.messages.last()
        assertEquals("CLEAN body", (edited.parts.single() as UIMessagePart.Text).text)
        assertEquals(modelId, edited.modelId)
        assertEquals("gpt-test", edited.modelNameSnapshot)
        assertEquals("prov-test", edited.providerNameSnapshot)
        assertEquals(olderTime, edited.createdAt)
        assertEquals(candidate0.annotations, edited.annotations)
        assertNull(edited.usage)
        assertNull(edited.finishReason)
        assertFalse(edited.finishIncomplete)

        // Group chat bypasses edit regexes and does not hydrate when target node is already loaded
        val groupMsg = UIMessage.assistant("raw group")
        val groupNode = groupMsg.toMessageNode()
        val groupConv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(groupNode),
            activeLeafNodeId = groupNode.id,
            upstreamConfig = UpstreamConversationConfig(
                groupChat = GroupChatConfig(
                    members = listOf(
                        GroupChatMember(assistantId, "Alpha"),
                        GroupChatMember(Uuid.random(), "Beta"),
                    )
                )
            ),
        )
        val groupHarness = Harness(initial = groupConv, settings = settings)
        groupHarness.editor.editMessage(convId, groupMsg.id, listOf(UIMessagePart.Text("raw group edited")))
        assertFalse("hydrateAll:$convId" in groupHarness.events)
        val groupEdited = groupHarness.db.getValue(convId).messageNodes.single().currentMessage
        assertEquals("raw group edited", (groupEdited.parts.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `editMessage branch creation respects keepFollowing, downstream, and root fallback`() = runBlocking {
        val convId = Uuid.random()
        val rootUser = UIMessage.user("u0")
        val rootNode = rootUser.toMessageNode()
        val midAssistant = UIMessage.assistant("a1")
        val midNode = midAssistant.toMessageNode().copy(parentId = rootNode.id)
        val leafUser = UIMessage.user("u2")
        val leafNode = leafUser.toMessageNode().copy(parentId = midNode.id)
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(rootNode, midNode, leafNode),
            activeLeafNodeId = leafNode.id,
        )

        // Non-root with following messages and keepFollowing = false creates a sibling branch and moves activeLeafNodeId
        val branchHarness = Harness(conv)
        branchHarness.editor.editMessage(convId, midAssistant.id, listOf(UIMessagePart.Text("a1-alt")), keepFollowing = false)
        val afterBranch = branchHarness.db.getValue(convId)
        assertEquals(4, afterBranch.messageNodes.size)
        val branchNode = afterBranch.messageNodes.last()
        assertEquals(rootNode.id, branchNode.parentId)
        assertEquals(branchNode.id, afterBranch.activeLeafNodeId)
        assertEquals(0, branchNode.selectIndex)
        assertEquals(1, afterBranch.messageNodes.first { it.id == midNode.id }.messages.size)

        // Root node (parentId == null) with keepFollowing = false degrades to candidate append on rootNode
        val rootHarness = Harness(conv)
        rootHarness.editor.editMessage(convId, rootUser.id, listOf(UIMessagePart.Text("u0-alt")), keepFollowing = false)
        val afterRootEdit = rootHarness.db.getValue(convId)
        assertEquals(3, afterRootEdit.messageNodes.size)
        assertEquals(leafNode.id, afterRootEdit.activeLeafNodeId)
        val updatedRoot = afterRootEdit.messageNodes.first { it.id == rootNode.id }
        assertEquals(2, updatedRoot.messages.size)
        assertEquals(1, updatedRoot.selectIndex)
    }

    @Test
    fun `forkConversationAtMessage copies active path prefix only, rewrites file urls, and deduplicates titles`() = runBlocking {
        val convId = Uuid.random()
        val n0 = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text("look"),
                UIMessagePart.Image("file:///a.png"),
                UIMessagePart.Document("file:///missing.pdf", "missing.pdf"),
                UIMessagePart.Video("https://example.com/v.mp4"),
                UIMessagePart.Audio("file:///a.mp3"),
            ),
        ).toMessageNode()
        val n1Active = UIMessage.assistant("active").toMessageNode().copy(parentId = n0.id)
        val n1OffPath = UIMessage.assistant("off-path").toMessageNode().copy(parentId = n0.id)
        val n2Leaf = UIMessage.user("after target").toMessageNode().copy(parentId = n1Active.id)
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            title = "Chat(1)",
            messageNodes = listOf(n0, n1Active, n1OffPath, n2Leaf),
            activeLeafNodeId = n2Leaf.id,
        )
        val sparse = conv.copy(
            messageNodes = listOf(n2Leaf),
            nodeSummaries = listOf(
                NodeSummary(n0.id, null, 0, 0, n0.currentMessage.id.toString(), 1L),
                NodeSummary(n1Active.id, n0.id, 1, 0, n1Active.currentMessage.id.toString(), 1L),
                NodeSummary(n2Leaf.id, n1Active.id, 2, 0, n2Leaf.currentMessage.id.toString(), 1L),
            ),
        )
        val harness = Harness(
            initial = sparse,
            hydratedConversation = conv,
            titlesByAssistant = mapOf(assistantId to setOf("Chat(1)", "Chat(2)")),
            fileCopies = mapOf(
                "file:///a.png" to "file:///copied-a.png",
                "file:///a.mp3" to "file:///copied-a.mp3",
            ),
        )

        val forked = harness.editor.forkConversationAtMessage(convId, n1Active.currentMessage.id)
        assertTrue("hydrateAll:$convId" in harness.events)
        assertEquals("Chat(3)", forked.title)
        assertEquals(2, forked.messageNodes.size)
        assertTrue(forked.messageNodes.all { it.parentId == null })
        assertEquals(
            listOf(n0.currentMessage.toText(), n1Active.currentMessage.toText()),
            forked.messageNodes.map { it.currentMessage.toText() },
        )
        val copiedParts = forked.messageNodes[0].currentMessage.parts
        assertEquals("file:///copied-a.png", (copiedParts[1] as UIMessagePart.Image).url)
        assertEquals("file:///missing.pdf", (copiedParts[2] as UIMessagePart.Document).url)
        assertEquals("https://example.com/v.mp4", (copiedParts[3] as UIMessagePart.Video).url)
        assertEquals("file:///copied-a.mp3", (copiedParts[4] as UIMessagePart.Audio).url)
        assertTrue(forked.id in harness.db)

        val missingErr = runCatching {
            harness.editor.forkConversationAtMessage(convId, Uuid.random())
        }.exceptionOrNull()
        assertTrue(missingErr is NotFoundException)
    }

    @Test
    fun `forkConversationFromCompressionWindow carries metadata, checkpoint order, and filtered overrides`() = runBlocking {
        val convId = Uuid.random()
        val u1 = UIMessage.user("archived topic").toMessageNode()
        val a1 = UIMessage.assistant("archived reply").toMessageNode().copy(parentId = u1.id)
        val tailTime = kotlin.time.Instant.fromEpochMilliseconds(1_700_005_000_000).toLocalDateTime(TimeZone.currentSystemDefault())
        val u2 = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("current goal"), UIMessagePart.Image("file:///tail.png")),
        ).toMessageNode().copy(parentId = a1.id)
        val a2 = UIMessage.assistant("latest reply").copy(createdAt = tailTime).toMessageNode().copy(parentId = u2.id)

        val baseWithoutSummary = Conversation(
            id = convId,
            assistantId = assistantId,
            title = "Window",
            messageNodes = listOf(u1, a1, u2, a2),
            activeLeafNodeId = a2.id,
        )
        val summary = CompressionSummary(
            id = 7L,
            conversationId = convId,
            content = "compact summary body",
            messageCount = 2,
            boundaryNodeId = a1.id.toString(),
            createdAt = Instant.now(),
            areaFingerprint = baseWithoutSummary.areaFingerprintFor(1),
        )
        val folderId = Uuid.random()
        val modeId = Uuid.random()
        val loreId = Uuid.random()
        val full = baseWithoutSummary.copy(
            compressionSummaries = listOf(summary),
            upstreamConfig = UpstreamConversationConfig(reasoningLevel = ReasoningLevel.HIGH),
            customSystemPrompt = "sys",
            modeInjectionIds = setOf(modeId),
            lorebookIds = setOf(loreId),
            workspaceCwd = "/work",
            folderId = folderId,
            goal = "finish split",
            memoryDisabled = true,
            frozenAnchors = "1,2",
            frozenFileAnchors = "file-a",
            exportDisplayConfig = ExportDisplayConfig(mode = ExportModelLabelMode.CUSTOM),
            exportDisplayOverrides = mapOf(
                u2.currentMessage.id.toString() to ExportDisplayConfig(mode = ExportModelLabelMode.HIDDEN),
                u1.currentMessage.id.toString() to ExportDisplayConfig(mode = ExportModelLabelMode.HIDDEN),
            ),
        )

        val harness = Harness(
            initial = full,
            fileCopies = mapOf("file:///tail.png" to "file:///tail-fork.png"),
        )
        val forked = harness.editor.forkConversationFromCompressionWindow(convId)
        assertNotNull(forked)
        forked!!
        assertEquals(3, forked.messageNodes.size)
        val rootCheckpoint = forked.messageNodes[0]
        assertTrue(rootCheckpoint.currentMessage.isContextCheckpoint)
        assertTrue(rootCheckpoint.currentMessage.isSynthetic)
        assertEquals(
            buildCompactionCheckpointText("compact summary body") + taskAnchorSuffix(listOf(u2.currentMessage, a2.currentMessage)),
            rootCheckpoint.currentMessage.toText(),
        )
        assertEquals(rootCheckpoint.id, forked.messageNodes[1].parentId)
        assertEquals(forked.messageNodes[1].id, forked.messageNodes[2].parentId)
        assertEquals(forked.messageNodes[2].id, forked.activeLeafNodeId)
        assertEquals("file:///tail-fork.png", (forked.messageNodes[1].currentMessage.parts[1] as UIMessagePart.Image).url)
        assertEquals("sys", forked.customSystemPrompt)
        assertEquals(setOf(modeId), forked.modeInjectionIds)
        assertEquals(setOf(loreId), forked.lorebookIds)
        assertEquals("/work", forked.workspaceCwd)
        assertEquals(folderId, forked.folderId)
        assertEquals("finish split", forked.goal)
        assertTrue(forked.memoryDisabled)
        assertEquals("1,2", forked.frozenAnchors)
        assertEquals("file-a", forked.frozenFileAnchors)
        assertEquals(setOf(u2.currentMessage.id.toString()), forked.exportDisplayOverrides.keys)
        assertEquals(1_700_005_000_000L, forked.lastMessageAt?.toEpochMilli())

        val checkpointIdx = harness.events.indexOf("addCompressionCheckpoint")
        val saveIdx = harness.events.indexOf("saveConversation:${forked.id}")
        val putIdx = harness.events.indexOf("putConversation:${forked.id}")
        assertTrue(saveIdx in 0 until checkpointIdx)
        assertTrue(putIdx > checkpointIdx)
        assertEquals(1, forked.compressionSummaries.size)
        assertEquals(2, forked.compressionSummaries.single().messageCount)
        assertEquals(forked.areaFingerprintFor(0), forked.compressionSummaries.single().areaFingerprint)

        // Returns null without effective compression window
        val noWindowHarness = Harness(baseWithoutSummary)
        assertNull(noWindowHarness.editor.forkConversationFromCompressionWindow(convId))
    }

    @Test
    fun `selectMessageNode, switchMessageBranch, and forkBranchAtMessage handle hydration, no-ops, and notices`() = runBlocking {
        val convId = Uuid.random()
        val root = MessageNode(messages = listOf(UIMessage.user("u0"), UIMessage.user("u0-b")), selectIndex = 0)
        val branchA1 = UIMessage.assistant("a1").copy(createdAt = kotlin.time.Instant.fromEpochMilliseconds(1_000).toLocalDateTime(TimeZone.currentSystemDefault()))
            .toMessageNode().copy(parentId = root.id)
        val branchA2 = UIMessage.assistant("a2").copy(createdAt = kotlin.time.Instant.fromEpochMilliseconds(2_000).toLocalDateTime(TimeZone.currentSystemDefault()))
            .toMessageNode().copy(parentId = root.id)
        val full = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(root, branchA1, branchA2),
            activeLeafNodeId = branchA1.id,
        )
        // Sparse where branchA2 subtree IS loaded while root's other child isn't on path
        val sparseLoadedSubtree = full.copy(
            messageNodes = listOf(root, branchA2),
            nodeSummaries = listOf(
                NodeSummary(root.id, null, 0, 0, root.currentMessage.id.toString(), 1L),
                NodeSummary(branchA1.id, root.id, 1, 0, branchA1.currentMessage.id.toString(), 1L),
                NodeSummary(branchA2.id, root.id, 2, 0, branchA2.currentMessage.id.toString(), 1L),
            ),
        )
        val harness = Harness(initial = sparseLoadedSubtree, hydratedConversation = full)

        // Same selectIndex on already loaded node -> no-op
        harness.editor.selectMessageNode(convId, root.id, 0)
        assertTrue(harness.events.isEmpty())

        // Changing selectIndex persists & fires notice without hydrating because node is loaded
        harness.editor.selectMessageNode(convId, root.id, 1)
        assertFalse("hydrateAll:$convId" in harness.events)
        assertEquals(1, harness.db.getValue(convId).messageNodes.first { it.id == root.id }.selectIndex)
        assertEquals(1, harness.branchNotices)

        // Out-of-range selectIndex & missing node fail properly
        assertTrue(runCatching { harness.editor.selectMessageNode(convId, root.id, 99) }.exceptionOrNull() is BadRequestException)
        assertTrue(runCatching { harness.editor.selectMessageNode(convId, Uuid.random(), 0) }.exceptionOrNull() is NotFoundException)

        // switchMessageBranch to fully loaded subtree avoids hydrateAll even while sparse
        val switchHarness = Harness(initial = sparseLoadedSubtree, hydratedConversation = full)
        switchHarness.editor.switchMessageBranch(convId, branchA2.id)
        assertFalse("hydrateAll:$convId" in switchHarness.events)
        assertEquals(branchA2.id, switchHarness.db.getValue(convId).activeLeafNodeId)
        assertEquals(1, switchHarness.branchNotices)

        // Switching to already-active leaf is a no-op
        switchHarness.events.clear()
        switchHarness.editor.switchMessageBranch(convId, branchA2.id)
        assertTrue(switchHarness.events.isEmpty())

        // Switching to missing subtree triggers hydrateAll and throws if node truly missing
        assertTrue(runCatching { switchHarness.editor.switchMessageBranch(convId, Uuid.random()) }.exceptionOrNull() is NotFoundException)
        assertTrue("hydrateAll:$convId" in switchHarness.events)

        // forkBranchAtMessage hydrates sparse and fires notice when branch fork mutates conversation
        val forkHarness = Harness(initial = sparseLoadedSubtree, hydratedConversation = full)
        forkHarness.editor.forkBranchAtMessage(convId, branchA1.currentMessage.id)
        assertTrue("hydrateAll:$convId" in forkHarness.events)
        assertEquals(4, forkHarness.db.getValue(convId).messageNodes.size)
        assertEquals(1, forkHarness.branchNotices)
    }

    @Test
    fun `deleteNodeSubtree and deleteMessage prune subtrees, clamp selectIndex, and validate failIfMissing`() = runBlocking {
        val convId = Uuid.random()
        val m0 = UIMessage.user("u0")
        val m1a = UIMessage.assistant("a0")
        val m1b = UIMessage.assistant("a1")
        val root = m0.toMessageNode()
        val reply = MessageNode(parentId = root.id, messages = listOf(m1a, m1b), selectIndex = 1)
        val leaf = UIMessage.user("u1").toMessageNode().copy(parentId = reply.id)
        val conv = Conversation(
            id = convId,
            assistantId = assistantId,
            messageNodes = listOf(root, reply, leaf),
            activeLeafNodeId = leaf.id,
        )
        val harness = Harness(conv)

        // Deleting one of multiple candidates removes candidate and clamps selectIndex
        harness.editor.deleteMessage(convId, m1b)
        val afterFirstDelete = harness.db.getValue(convId)
        val updatedReply = afterFirstDelete.messageNodes.first { it.id == reply.id }
        assertEquals(listOf(m1a), updatedReply.messages)
        assertEquals(0, updatedReply.selectIndex)
        assertEquals(3, afterFirstDelete.messageNodes.size)

        // Deleting last candidate prunes reply subtree (reply + leaf)
        harness.editor.deleteMessage(convId, m1a.id)
        val afterSubtreePrune = harness.db.getValue(convId)
        assertEquals(listOf(root.id), afterSubtreePrune.messageNodes.map { it.id })
        assertEquals(root.id, afterSubtreePrune.activeLeafNodeId)

        // Missing message respects failIfMissing
        harness.events.clear()
        harness.editor.deleteMessage(convId, Uuid.random(), failIfMissing = false)
        assertTrue(harness.events.none { it.startsWith("saveConversation") })
        assertTrue(runCatching { harness.editor.deleteMessage(convId, Uuid.random(), failIfMissing = true) }.exceptionOrNull() is NotFoundException)

        // deleteNodeSubtree prunes subtree
        val root2 = UIMessage.user("u").toMessageNode()
        val child2 = UIMessage.assistant("a").toMessageNode().copy(parentId = root2.id)
        val subtreeHarness = Harness(Conversation(id = convId, assistantId = assistantId, messageNodes = listOf(root2, child2), activeLeafNodeId = child2.id))
        subtreeHarness.editor.deleteNodeSubtree(convId, child2.id)
        assertEquals(listOf(root2.id), subtreeHarness.db.getValue(convId).messageNodes.map { it.id })
    }

    @Test
    fun `updateMessageReasoning applies non-group regex, ignores group regex, and puts in memory before saving`() = runBlocking {
        val convId = Uuid.random()
        val t0 = kotlin.time.Instant.fromEpochMilliseconds(1_700_000_000_000)
        val t1 = kotlin.time.Instant.fromEpochMilliseconds(1_700_000_005_000)
        val msg = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Reasoning("raw thought", createdAt = t0, finishedAt = t1), UIMessagePart.Text("answer")),
        )
        val regex = AssistantRegex(
            findRegex = "raw",
            replaceString = "EDITED",
            placement = setOf(RegexPlacement.REASONING),
            runOnEdit = true,
        )
        val settings = Settings(assistants = listOf(Assistant(id = assistantId, regexes = listOf(regex))))
        val directConv = Conversation(id = convId, assistantId = assistantId, messageNodes = listOf(msg.toMessageNode()))
        val directHarness = Harness(initial = directConv, settings = settings)

        directHarness.editor.updateMessageReasoning(convId, msg.id, t0, "raw updated")
        val updatedPart = directHarness.db.getValue(convId).pathNodes().single().currentMessage.parts[0] as UIMessagePart.Reasoning
        assertEquals("EDITED updated", updatedPart.reasoning)
        assertEquals(t0, updatedPart.createdAt)
        assertEquals(t1, updatedPart.finishedAt)
        val putAt = directHarness.events.indexOf("putConversation:$convId")
        val saveAt = directHarness.events.indexOf("saveConversation:$convId")
        assertTrue(putAt in 0 until saveAt)

        // Signed reasoning cannot be edited (no put or save)
        val signedMsg = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning(
                    reasoning = "signed",
                    createdAt = t0,
                    finishedAt = t1,
                    metadata = kotlinx.serialization.json.buildJsonObject {
                        put("signature", kotlinx.serialization.json.JsonPrimitive("sig"))
                    },
                )
            ),
        )
        val signedHarness = Harness(
            initial = Conversation(id = convId, assistantId = assistantId, messageNodes = listOf(signedMsg.toMessageNode())),
            settings = settings,
        )
        signedHarness.editor.updateMessageReasoning(convId, signedMsg.id, t0, "tamper")
        assertTrue(signedHarness.events.isEmpty())

        // Group chat skips reasoning edit regex
        val groupConv = directConv.copy(
            upstreamConfig = UpstreamConversationConfig(
                groupChat = GroupChatConfig(
                    members = listOf(
                        GroupChatMember(assistantId, "Alpha"),
                        GroupChatMember(Uuid.random(), "Beta"),
                    )
                )
            )
        )
        val groupHarness = Harness(initial = groupConv, settings = settings)
        groupHarness.editor.updateMessageReasoning(convId, msg.id, t0, "raw group thought")
        val groupPart = groupHarness.db.getValue(convId).pathNodes().single().currentMessage.parts[0] as UIMessagePart.Reasoning
        assertEquals("raw group thought", groupPart.reasoning)
    }
}
