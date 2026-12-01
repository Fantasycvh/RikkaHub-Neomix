package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.messagesForRequest
import app.androidrik.ai.ui.handleTextGenerationResult
import app.androidrik.ai.ui.isGroupChatProjection
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.transformGroupReply
import app.androidrik.rikkahub.service.MessageQueue
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupChatTest {
    private val a = GroupChatMember(Uuid.random(), "Alice")
    private val b = GroupChatMember(Uuid.random(), "Bob")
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
            parts = listOf(UIMessagePart.Text("reply")))
        assertEquals(message, Json.decodeFromString<UIMessage>(Json.encodeToString(message)))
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
}
