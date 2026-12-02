package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.messagesForRequest
import app.androidrik.ai.ui.handleTextGenerationResult
import app.androidrik.ai.ui.isGroupChatProjection
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.VertexInteractionCheckpoint
import app.androidrik.rikkahub.data.ai.transformers.transformGroupReply
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.service.MessageQueue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupChatTest {
    private val a = GroupChatMember(Uuid.random(), "Alice")
    private val b = GroupChatMember(Uuid.random(), "Bob")
    @Test fun customRecipientsUseTheirOwnOrderWithoutChangingRosterOrSelectedMember() {
        val c = GroupChatMember(Uuid.random(), "Carol")
        val group = GroupChatConfig(listOf(a, b, c), selectedSpeakerId = a.assistantId,
            replyMode = GroupReplyMode.CUSTOM, replyOrder = listOf(c.assistantId, b.assistantId))
        assertEquals(listOf(c.assistantId, b.assistantId), group.replyPlan())
        assertEquals(listOf(a, b, c), group.members)
        assertEquals(listOf(a.assistantId), group.copy(replyMode = GroupReplyMode.SELECTED).replyPlan())
        assertEquals(listOf(a.assistantId, b.assistantId, c.assistantId), group.copy(replyMode = GroupReplyMode.IN_ORDER).replyPlan())
        assertThrows(IllegalArgumentException::class.java) { group.copy(replyOrder = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { group.copy(replyOrder = listOf(b.assistantId, b.assistantId)) }
        assertThrows(IllegalArgumentException::class.java) { group.copy(replyOrder = listOf(Uuid.random())) }
    }

    @Test fun rosterEditsPruneRemovedRecipientsAndNeverAddNewOnesToCustomPlan() {
        val c = GroupChatMember(Uuid.random(), "Carol")
        val d = GroupChatMember(Uuid.random(), "Dana")
        val group = GroupChatConfig(listOf(a, b, c), replyMode = GroupReplyMode.CUSTOM,
            replyOrder = listOf(c.assistantId, b.assistantId))
        assertEquals(listOf(c.assistantId, b.assistantId), group.withMembers(listOf(c, b, a)).replyPlan())
        val edited = group.withMembers(listOf(a, c, d))
        assertEquals(listOf(c.assistantId), edited.replyPlan())
        assertEquals(GroupReplyMode.CUSTOM, edited.replyMode)
        val removedAll = group.withMembers(listOf(a, d))
        assertEquals(GroupReplyMode.SELECTED, removedAll.replyMode)
        assertEquals(listOf(a.assistantId), removedAll.replyPlan())
        assertTrue(removedAll.replyOrder.isEmpty())
    }

    @Test fun customOrderSurvivesArchiveAndQueueEditingButDoesNotFollowLaterSelection() {
        val group = GroupChatConfig(listOf(a, b), replyMode = GroupReplyMode.CUSTOM,
            replyOrder = listOf(b.assistantId, a.assistantId))
        val c = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        assertEquals(group, ConversationSerializer.parse(ConversationSerializer.toJson(c)).remapForImport(b.assistantId).groupChat)
        val queue = MessageQueue()
        queue.enqueue(listOf(UIMessagePart.Text("question")), groupSpeakers = group.replyPlan())
        val id = queue.state.value.messages.single().id
        queue.beginEdit(id)
        queue.finishEdit(id, listOf(UIMessagePart.Text("edited")))
        val later = group.copy(replyOrder = listOf(a.assistantId))
        assertEquals(listOf(a.assistantId), later.replyPlan())
        assertEquals(listOf(b.assistantId, a.assistantId), queue.takeNext()!!.groupSpeakers)
    }
    @Test fun validatesMembersAndPlansOneOrderedRound() {
        val group = GroupChatConfig(listOf(a, b))
        assertEquals(listOf(a.assistantId), group.replyPlan())
        assertEquals(listOf(a.assistantId, b.assistantId), group.copy(replyMode = GroupReplyMode.IN_ORDER).replyPlan())
        assertEquals(listOf(b.assistantId), group.copy(selectedSpeakerId = b.assistantId).replyPlan())
        assertThrows(IllegalArgumentException::class.java) { GroupChatConfig(listOf(a, a)) }
        assertThrows(IllegalArgumentException::class.java) { GroupChatConfig(listOf(a)) }
        assertThrows(IllegalArgumentException::class.java) { group.copy(selectedSpeakerId = Uuid.random()) }
    }
    @Test fun foreignReplyIsPublicQuotedDataAndOriginalRemainsIntact() {
        val foreign = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = a.assistantId, groupSpeakerName = a.name,
            annotations = listOf(app.androidrik.ai.ui.UIMessageAnnotation.InvokedSkill("old-skill", "private skill instructions")),
            parts = listOf(UIMessagePart.Reasoning(reasoning = "private reasoning"), UIMessagePart.Text("public answer")))
        val own = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = b.assistantId, groupSpeakerName = b.name,
            parts = listOf(UIMessagePart.Text("my answer")))
        val projected = GroupChatContext(b, listOf(a, b)).project(listOf(foreign, own))
        assertEquals(MessageRole.USER, projected[0].role)
        assertTrue(projected[0].annotations.isEmpty())
        assertTrue(projected[0].isGroupChatProjection)
        assertFalse(projected[0].isExternalNotice)
        assertFalse(projected.messagesForRequest()[0].toText().contains("<system-reminder>"))
        val engine = io.pebbletemplates.pebble.PebbleEngine.Builder().build()
        val templated = app.androidrik.rikkahub.data.ai.transformers.applyTemplates(projected,
            engine.getLiteralTemplate("member template: {{ message }}"), engine.getLiteralTemplate("system template: {{ message }}"))
        assertEquals(projected[0], templated[0])
        assertEquals(projected.last(), templated.last())
        assertTrue(projected[0].toText()!!.contains("public answer"))
        assertTrue(projected[0].toText()!!.contains(a.assistantId.toString()))
        assertFalse(projected[0].toText()!!.contains("private reasoning"))
        assertEquals(own, projected[1])
        assertEquals(MessageRole.USER, projected.last().role)
        assertEquals(2, foreign.parts.size)
        assertEquals(MessageRole.ASSISTANT, foreign.role)
    }
    @Test fun personasAreRetainedWhilePrivateCapabilitiesAreDisabled() {
        val assistant = Assistant(id = a.assistantId, systemPrompt = "my persona", enableMemory = true,
            enableWebSearch = true, workspaceId = Uuid.random(), mcpServers = setOf(Uuid.random()))
        val effective = assistant.forGroupChat(GroupChatContext(a, listOf(a, b)))
        assertTrue(effective.systemPrompt.startsWith("my persona"))
        assertFalse(effective.enableMemory)
        assertFalse(effective.enableWebSearch)
        assertNull(effective.workspaceId)
        assertTrue(effective.mcpServers.isEmpty())
        assertTrue(effective.localTools.isEmpty())
        val wrapper = UpstreamConversationConfig(groupChat = GroupChatConfig(listOf(a, b)))
        assertEquals(assistant, wrapper.applyTo(assistant))
        val model = app.androidrik.ai.provider.Model(modelId = "built-in-search",
            tools = setOf(app.androidrik.ai.provider.BuiltInTools.Search))
        assertTrue(wrapper.applyToModel(model).tools.isEmpty())
        assertNull(Json.decodeFromString<Assistant>(Json.encodeToString(effective)).groupChatContext)
    }
    @Test fun configAndIdentitySurviveJsonRoundTripAndRename() {
        val config = UpstreamConversationConfig(groupChat = GroupChatConfig(listOf(a, b)))
        assertEquals(config, Json.decodeFromString<UpstreamConversationConfig>(Json.encodeToString(config)))
        val message = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = a.assistantId, groupSpeakerName = "original name",
            parts = listOf(UIMessagePart.Text("reply")),
            createdAt = kotlinx.datetime.LocalDateTime(2026, 12, 1, 12, 0, 0))
        val json = Json { encodeDefaults = true }
        assertEquals(message, json.decodeFromString<UIMessage>(json.encodeToString(message)))
        assertNull(Json.decodeFromString<UIMessage>("""{"role":"assistant","parts":[]}""").groupSpeakerId)
    }
    @Test fun actualAssemblyDoesNotInjectPrivateMemoryAndKeepsForeignReplyQuoted() {
        val model = app.androidrik.ai.provider.Model(modelId = "shared-model")
        val persona = Assistant(id = b.assistantId, name = b.name, systemPrompt = "Bob persona", enableMemory = true)
            .forGroupChat(GroupChatContext(b, listOf(a, b)))
        val foreign = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = a.assistantId, groupSpeakerName = a.name,
            parts = listOf(UIMessagePart.Text("Alice public reply")))
        val result = app.androidrik.rikkahub.data.ai.buildInternalMessages(persona,
            app.androidrik.rikkahub.data.datastore.Settings.dummy(), model,
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("shared question"))), foreign),
            listOf(AssistantMemory(id = "1", content = "PRIVATE_MEMORY_SENTINEL")),
            emptyList(), null, null)
        assertFalse(result.joinToString { it.toText().orEmpty() }.contains("PRIVATE_MEMORY_SENTINEL"))
        assertTrue(result.any { it.role == MessageRole.USER && it.toText().orEmpty().contains("Alice public reply") })
        assertFalse(result.any { it.role == MessageRole.ASSISTANT && it.toText().orEmpty().contains("Alice public reply") })
        assertTrue(result.first().toText().orEmpty().contains("Bob persona"))
    }
    @Test fun streamedAndNonStreamedRepliesDoNotMergeAcrossSpeakers() {
        val model = app.androidrik.ai.provider.Model(modelId = "same-model")
        val first = UIMessage(role = MessageRole.ASSISTANT, modelId = model.id,
            groupSpeakerId = a.assistantId, groupSpeakerName = a.name, parts = listOf(UIMessagePart.Text("A")))
        val prepared = listOf(first).withGroupReplyPlaceholder(GroupChatContext(b, listOf(a, b)), model)
        val result = prepared.handleTextGenerationResult(app.androidrik.ai.provider.TextGenerationResult(
            message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("B")))), model)
        assertEquals(listOf("A", "B"), result.map { it.toText() })
        assertEquals(b.assistantId, result.last().groupSpeakerId)
        assertEquals(model.id, result.last().modelId)
        val handler = app.androidrik.ai.ui.StreamChunkHandler(model)
        var streamed = handler.handle(prepared, app.androidrik.ai.ui.StreamChunk.TextStart("reply"))
        streamed = handler.handle(streamed, app.androidrik.ai.ui.StreamChunk.TextDelta("reply", "B stream"))
        streamed = handler.handle(streamed, app.androidrik.ai.ui.StreamChunk.TextEnd("reply"))
        assertEquals(listOf("A", "B stream"), streamed.map { it.toText() })
        assertEquals(b.assistantId, streamed.last().groupSpeakerId)
    }
    @Test fun oneMembersOutputRulesCannotRewriteAnEarlierSpeaker() = kotlinx.coroutines.runBlocking {
        val first = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = a.assistantId,
            parts = listOf(UIMessagePart.Text("A original")))
        val second = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = b.assistantId,
            parts = listOf(UIMessagePart.Text("B original")))
        val assistant = Assistant(id = b.assistantId).forGroupChat(GroupChatContext(b, listOf(a, b)))
        val transformed = listOf(first, second).transformGroupReply(assistant) { input ->
            input.map { it.copy(parts = listOf(UIMessagePart.Text("B output rule"))) }
        }
        assertEquals(first, transformed.first())
        assertEquals("B output rule", transformed.last().toText())
    }
    @Test fun missingSpeakerNeverFallsBackToTheConversationOwner() {
        val group = GroupChatConfig(listOf(a, b))
        assertThrows(IllegalArgumentException::class.java) { group.contextFor(b.assistantId, listOf(Assistant(id = a.assistantId))) }
    }
    @Test fun consecutiveSpeakersRemainSeparateNodesWithSameModel() {
        val modelId = Uuid.random()
        val user = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("question")))
        val first = UIMessage(role = MessageRole.ASSISTANT, modelId = modelId,
            groupSpeakerId = a.assistantId, groupSpeakerName = a.name, parts = listOf(UIMessagePart.Text("A")))
        val second = first.copy(id = Uuid.random(), groupSpeakerId = b.assistantId, groupSpeakerName = b.name,
            parts = listOf(UIMessagePart.Text("B")))
        val initial = Conversation(assistantId = a.assistantId, messageNodes = emptyList())
        val afterFirst = initial.mergeGenerationMessages(listOf(user, first))
        val afterSecond = afterFirst.mergeGenerationMessages(listOf(user, first, second))
        assertEquals(listOf(user, first, second), afterSecond.currentMessages)
        val partial = second.copy(parts = listOf(UIMessagePart.Text("B continued")))
        assertEquals(3, afterSecond.mergeGenerationMessages(listOf(user, first, partial)).pathNodes().size)
    }
    @Test fun queuedRecipientsAreFrozenBeforeLaterSelection() {
        val ids = mutableListOf(a.assistantId, b.assistantId)
        val queue = MessageQueue()
        queue.enqueue(listOf(UIMessagePart.Text("one round")), groupSpeakers = ids)
        ids.reverse()
        assertEquals(listOf(a.assistantId, b.assistantId), queue.takeNext()!!.groupSpeakers)
    }

    @Test fun v01CrossProviderReasoningSignaturesAndModelSwitchIsolation() {
        val modelA1 = Uuid.random()
        val modelA2 = Uuid.random()
        val modelB = Uuid.random()
        val aReplyWithSignature = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = modelA1,
            modelNameSnapshot = "deepseek-v4.1-pro",
            groupSpeakerId = a.assistantId,
            groupSpeakerName = a.name,
            parts = listOf(
                UIMessagePart.Reasoning(
                    reasoning = "ALICE_PRIVATE_COT_SECRET",
                    metadata = buildJsonObject {
                        put("thoughtSignature", "SIG_ALICE_001")
                        put("signature", "ANTHROPIC_SIG_001")
                    },
                ),
                UIMessagePart.Text("Alice public point"),
            ),
            vertexInteraction = VertexInteractionCheckpoint(
                id = "vx-alice-1",
                contextHash = "ctx-a",
                inputHash = "in-a",
                answerHash = "ans-a",
                expiresAtMillis = Long.MAX_VALUE,
            ),
        )
        val bReplyWithSignature = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = modelB,
            modelNameSnapshot = "gemini-3.7-flash",
            groupSpeakerId = b.assistantId,
            groupSpeakerName = b.name,
            parts = listOf(
                UIMessagePart.Reasoning(
                    reasoning = "BOB_PRIVATE_COT_SECRET",
                    metadata = buildJsonObject {
                        put("thoughtSignature", "SIG_BOB_002")
                    },
                ),
                UIMessagePart.Text("Bob public point"),
            ),
            vertexInteraction = VertexInteractionCheckpoint(
                id = "vx-bob-2",
                contextHash = "ctx-b",
                inputHash = "in-b",
                answerHash = "ans-b",
                expiresAtMillis = Long.MAX_VALUE,
            ),
        )
        // When Bob speaks, Alice's reasoning, signatures, and vertexInteraction must never appear
        val forBob = GroupChatContext(b, listOf(a, b)).project(listOf(aReplyWithSignature, bReplyWithSignature))
        val projectedAlice = forBob[0]
        assertEquals(MessageRole.USER, projectedAlice.role)
        assertNull(projectedAlice.vertexInteraction)
        assertTrue(projectedAlice.parts.none { it is UIMessagePart.Reasoning })
        val aliceSerialized = Json.encodeToString(projectedAlice)
        assertFalse(aliceSerialized.contains("ALICE_PRIVATE_COT_SECRET"))
        assertFalse(aliceSerialized.contains("SIG_ALICE_001"))
        assertFalse(aliceSerialized.contains("ANTHROPIC_SIG_001"))
        assertFalse(aliceSerialized.contains("vx-alice-1"))
        assertTrue(aliceSerialized.contains("Alice public point"))
        // Bob's own message remains untouched
        assertEquals(bReplyWithSignature, forBob[1])

        // When Alice switches from modelA1 to modelA2 and speaks again, Alice's prior turn stays compatible while Bob's is isolated
        val aSwitchedReply = UIMessage(
            role = MessageRole.ASSISTANT,
            modelId = modelA2,
            modelNameSnapshot = "glm-5.3-flash",
            groupSpeakerId = a.assistantId,
            groupSpeakerName = a.name,
            parts = listOf(UIMessagePart.Text("Alice after model switch")),
        )
        val forAliceAfterSwitch = GroupChatContext(a, listOf(a, b)).project(listOf(aReplyWithSignature, bReplyWithSignature, aSwitchedReply))
        assertEquals(aReplyWithSignature, forAliceAfterSwitch[0])
        assertEquals(MessageRole.USER, forAliceAfterSwitch[1].role)
        assertNull(forAliceAfterSwitch[1].vertexInteraction)
        assertFalse(Json.encodeToString(forAliceAfterSwitch[1]).contains("BOB_PRIVATE_COT_SECRET"))
        assertFalse(Json.encodeToString(forAliceAfterSwitch[1]).contains("SIG_BOB_002"))
        assertEquals(aSwitchedReply, forAliceAfterSwitch[2])
    }

    @Test fun v02ArchiveRoundTripPreservesMembersBranchesAndRefusesNameOnlyRebinding() {
        val c = GroupChatMember(Uuid.random(), "Carol")
        val group = GroupChatConfig(
            members = listOf(b, a, c),
            selectedSpeakerId = c.assistantId,
            replyMode = GroupReplyMode.IN_ORDER,
        )
        val userNode = MessageNode(
            messages = listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("topic")))),
        )
        val branchA1 = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = a.assistantId,
            groupSpeakerName = "Alice Snapshot v1",
            parts = listOf(UIMessagePart.Text("branch 1")),
        )
        val branchA2 = UIMessage(
            role = MessageRole.ASSISTANT,
            groupSpeakerId = a.assistantId,
            groupSpeakerName = "Alice Snapshot v2",
            parts = listOf(UIMessagePart.Text("branch 2")),
        )
        val replyNodeA = MessageNode(
            parentId = userNode.id,
            messages = listOf(branchA1, branchA2),
            selectIndex = 1,
        )
        val replyNodeB = MessageNode(
            parentId = replyNodeA.id,
            messages = listOf(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    groupSpeakerId = b.assistantId,
                    groupSpeakerName = "Bob Snapshot",
                    parts = listOf(UIMessagePart.Text("Bob follows branch 2")),
                ),
            ),
        )
        val original = Conversation(
            assistantId = b.assistantId,
            title = "V02 Archive Group",
            messageNodes = listOf(userNode, replyNodeA, replyNodeB),
            activeLeafNodeId = replyNodeB.id,
            upstreamConfig = UpstreamConversationConfig(groupChat = group),
        )

        val json = ConversationSerializer.toJson(original)
        val parsed = ConversationSerializer.parse(json)
        val targetOwner = Uuid.random()
        val imported = parsed.remapForImport(targetOwner)

        // Conversation/node/message IDs remapped, but group membership, order, snapshots and branches preserved
        assertNotEquals(original.id, imported.id)
        assertEquals(targetOwner, imported.assistantId)
        val importedGroup = requireNotNull(imported.groupChat)
        assertEquals(listOf(b, a, c), importedGroup.members)
        assertEquals(c.assistantId, importedGroup.selectedSpeakerId)
        assertEquals(GroupReplyMode.IN_ORDER, importedGroup.replyMode)
        assertEquals(3, imported.messageNodes.size)
        val importedNodeA = imported.messageNodes[1]
        assertEquals(1, importedNodeA.selectIndex)
        assertEquals(2, importedNodeA.messages.size)
        assertEquals(listOf("Alice Snapshot v1", "Alice Snapshot v2"), importedNodeA.messages.map { it.groupSpeakerName })
        assertEquals(listOf(a.assistantId, a.assistantId), importedNodeA.messages.map { it.groupSpeakerId })
        assertEquals("Bob Snapshot", imported.messageNodes[2].currentMessage.groupSpeakerName)
        assertEquals(b.assistantId, imported.messageNodes[2].currentMessage.groupSpeakerId)

        // Having another assistant with the SAME name ("Alice") but different UUID must NOT auto-bind
        val sameNameImpostor = Assistant(id = Uuid.random(), name = a.name)
        val ex = assertThrows(IllegalArgumentException::class.java) {
            importedGroup.contextFor(a.assistantId, listOf(Assistant(id = b.assistantId, name = b.name), sameNameImpostor))
        }
        assertTrue(ex.message.orEmpty().contains("已删除"))
    }
}
