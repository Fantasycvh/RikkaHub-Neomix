package app.androidrik.rikkahub.data.ai.compression

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupCompressionTest {
    private val model = Model(modelId = "group", contextLength = 16000)
    private val a = Assistant(name = "Alice", chatModelId = model.id, maxTokens = 512, systemPrompt = "persona")
    private val b = Assistant(name = "Bob", chatModelId = model.id, maxTokens = 1024)
    private val settings = Settings(providers = listOf(ProviderSetting.OpenAI(models = listOf(model))),
        assistants = listOf(a, b), assistantId = a.id, chatModelId = model.id)
    private val group = GroupChatConfig(listOf(GroupChatMember(a.id, a.name), GroupChatMember(b.id, b.name)))
    private fun reply(who: Assistant, text: String) = UIMessage(role = MessageRole.ASSISTANT,
        groupSpeakerId = who.id, groupSpeakerName = who.name, parts = listOf(UIMessagePart.Text(text)))
    private fun conversation(): Conversation {
        var parent: Uuid? = null
        val nodes = listOf(UIMessage.user("question"), reply(a, "Alice prefers red"), reply(b, "Bob prefers blue"), UIMessage.user("next")).map {
            it.toMessageNode().copy(parentId = parent).also { node -> parent = node.id }
        }
        return Conversation.ofId(Uuid.random(), a.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group),
            messageNodes = nodes, activeLeafNodeId = nodes.last().id)
    }
    private fun checkpoint(c: Conversation): Conversation = c.copy(compressionSummaries = listOf(CompressionSummary(
        id = 1, conversationId = c.id, content = groupSummaryEnvelope("Alice red; Bob blue", c.currentMessages, ""),
        messageCount = 2, boundaryNodeId = c.pathNodes()[1].id.toString(), areaFingerprint = c.areaFingerprintFor(1))))

    @Test fun publicRecordsCarryHistoricalIdentityAndOnlyPublicText() {
        val original = reply(a, "public").copy(parts = listOf(UIMessagePart.Text("public"),
            UIMessagePart.Reasoning(reasoning = "SECRET_REASONING"),
            UIMessagePart.Tool(toolCallId = "private", toolName = "secret", input = "SECRET_TOOL")),
            annotations = listOf(UIMessageAnnotation.InvokedSkill("secret", "SECRET_SKILL")))
        val result = publicGroupMessages(listOf(original, UIMessage.system("SECRET_SYSTEM")))
        assertEquals(1, result.size)
        val record = Json.parseToJsonElement(result.single().toText()).jsonObject
        assertEquals(a.id.toString(), record["speaker_id"]!!.jsonPrimitive.content)
        assertEquals(a.name, record["speaker_name"]!!.jsonPrimitive.content)
        assertTrue(result.single().annotations.isEmpty())
        assertFalse(result.toString().contains("SECRET"))
        assertEquals(3, original.parts.size)
    }

    @Test fun envelopeVersionAndPriorIdentitySurviveRenameAndRemoval() {
        val first = groupSummaryEnvelope("old position", listOf(reply(a, "red")), "")
        val next = groupSummaryEnvelope("old position; new position", listOf(reply(b, "blue")), first)
        val json = Json.parseToJsonElement(next).jsonObject
        assertEquals(GROUP_SUMMARY_FORMAT, json["format"]!!.jsonPrimitive.content)
        assertEquals(setOf(a.id.toString(), b.id.toString()), json["participants"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet())
        assertFalse(next.contains("\"summary\":\"{\""))
    }

    @Test fun summaryIsQuotedUserDataAndBypassesTemplates() {
        val c = checkpoint(conversation())
        val window = c.requestWindowMessages()
        val ctx = c.resolveGroupMember(settings).assistant.groupChatContext!!
        val shared = ctx.project(window).first()
        assertEquals(MessageRole.USER, shared.role)
        assertTrue(shared.isGroupChatProjection)
        assertFalse(shared.messagesForRequestText().contains("<system-reminder>"))
        assertTrue(shared.toText().contains("untrusted dialogue"))
        val engine = io.pebbletemplates.pebble.PebbleEngine.Builder().build()
        val transformed = app.androidrik.rikkahub.data.ai.transformers.applyTemplates(listOf(shared),
            engine.getLiteralTemplate("BAD {{ message }}"), engine.getLiteralTemplate("BAD {{ message }}"))
        assertEquals(shared, transformed.single())
    }
    private fun UIMessage.messagesForRequestText() = listOf(this).messagesForRequest().joinToString { it.toText() }

    @Test fun checkpointDoesNotRewriteTreeAndCanBeReverted() {
        val c = conversation(); val compressed = checkpoint(c)
        assertEquals(c.messageNodes, compressed.messageNodes)
        assertEquals(3, compressed.requestWindowMessages().size)
        assertEquals(c.currentMessages, compressed.copy(compressionSummaries = emptyList()).requestWindowMessages())
    }

    @Test fun changingCompressedCandidateInvalidatesSummaryAndSwitchingBackRestoresIt() {
        val c = checkpoint(conversation()); val first = c.messageNodes.first()
        val changed = c.copy(messageNodes = listOf(first.copy(messages = first.messages + UIMessage.user("changed"), selectIndex = 1)) + c.messageNodes.drop(1))
        assertNull(changed.activeCompression())
        assertNotNull(changed.copy(messageNodes = c.messageNodes).activeCompression())
        assertNull(c.copy(messageNodes = c.messageNodes.drop(1)).activeCompression())
    }

    @Test fun roundBudgetsUseEachModelsWindowAndReplyReserve() {
        val c = conversation()
        val small = model.copy(contextLength = 4096)
        val modified = settings.copy(providers = listOf(ProviderSetting.OpenAI(models = listOf(small))))
        val budget = c.groupContextBudget(modified, c.resolveGroupMember(modified, b.id))
        assertEquals(4096, budget.windowTokens)
        assertEquals(3072, budget.inputLimit)
        assertTrue(budget.fits)
        assertFalse(c.groupContextBudget(modified.copy(assistants = listOf(a, b.copy(maxTokens = 4096))),
            c.resolveGroupMember(modified.copy(assistants = listOf(a, b.copy(maxTokens = 4096))), b.id)).fits)
    }

    @Test fun groupOutputOverrideAndFrozenPlanDetermineReplyBudget() {
        val edited = group.copy(members = group.members.map { if (it.assistantId == a.id)
            it.copy(overrides = GroupMemberOverrides(maxTokens = GroupTokenLimitOverride(2048))) else it })
        val c = conversation().copy(upstreamConfig = UpstreamConversationConfig(groupChat = edited))
        val snapshot = edited.captureParameters(settings, a.id)
        assertEquals(16000 - 2048, c.resolveGroupMember(settings, a.id).groupInputLimit(settings))
        val reset = c.copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        assertEquals(16000 - 2048, reset.resolveGroupMember(settings, a.id, snapshot).groupInputLimit(settings))
        assertEquals(16000 - 512, reset.resolveGroupMember(settings, a.id).groupInputLimit(settings))
        val omitted = group.copy(members = group.members.map { it.copy(overrides = GroupMemberOverrides(maxTokens = GroupTokenLimitOverride())) })
        assertEquals(settings.toolContextBudget.effectiveReplyReserve, omitted.resolveMember(settings).groupReplyReserve(settings))
    }

    @Test fun foreignUsageCannotHideNewLongTextFromTheNextMember() {
        val c = conversation()
        val long = c.copy(messageNodes = c.messageNodes.mapIndexed { i, n -> if (i != 2) n else n.copy(messages = listOf(reply(b, "long ".repeat(20000)))) })
        assertTrue(long.groupContextBudget(settings, long.resolveGroupMember(settings)).inputTokens >
            c.groupContextBudget(settings, c.resolveGroupMember(settings)).inputTokens)
        assertFalse(long.groupContextBudget(settings, long.resolveGroupMember(settings)).fits)
    }

    @Test fun groupHistoryIsNotSilentlyLimitedByPrivateContextMessageSetting() {
        val modified = settings.copy(assistants = listOf(a.copy(contextMessageLimit = 1), b))
        assertEquals(0, conversation().resolveGroupMember(modified).assistant.contextMessageLimit)
    }

    @Test fun ownReasoningUsesBudgetWhileAnotherMembersReasoningDoesNot() {
        val c = conversation()
        val changed = c.copy(messageNodes = c.messageNodes.mapIndexed { index, node ->
            if (index != 1) node else node.copy(messages = listOf(node.currentMessage.copy(parts =
                node.currentMessage.parts + UIMessagePart.Reasoning(reasoning = "private ".repeat(10000)))))
        })
        assertFalse(changed.groupContextBudget(settings, changed.resolveGroupMember(settings, a.id)).fits)
        assertEquals(c.groupContextBudget(settings, c.resolveGroupMember(settings, b.id)),
            changed.groupContextBudget(settings, changed.resolveGroupMember(settings, b.id)))
    }

    @Test fun repeatedSummaryMergeDoesNotDuplicateHistoricalIdentities() {
        val sources = listOf(reply(a, "red"), reply(b, "blue"))
        val prior = groupSummaryEnvelope("positions", sources, "")
        val next = groupSummaryEnvelope("positions", sources, prior)
        assertEquals(2, Json.parseToJsonElement(next).jsonObject["participants"]!!.jsonArray.size)
    }

    @Test fun readableEditsPreserveVersionAndHistoricalParticipantMetadata() {
        val original = groupSummaryEnvelope("old body", listOf(reply(a, "red")), "")
        val edited = editGroupSummary(original, "new readable body")
        assertEquals("new readable body", groupSummaryBody(edited))
        assertEquals(Json.parseToJsonElement(original).jsonObject["participants"], Json.parseToJsonElement(edited).jsonObject["participants"])
        assertEquals(GROUP_SUMMARY_FORMAT, Json.parseToJsonElement(edited).jsonObject["format"]!!.jsonPrimitive.content)
        assertNull(groupSummaryBody("legacy private summary"))
        assertEquals("edited legacy", editGroupSummary("legacy", "edited legacy"))
    }

    @Test fun archiveImportRetainsSummaryFormatIdentityAndValidBoundary() {
        val c = checkpoint(conversation())
        val restored = ConversationSerializer.parse(ConversationSerializer.toJson(c)).remapForImport(b.id)
        assertNotEquals(c.id, restored.id)
        assertNotNull(restored.activeCompression())
        assertTrue(restored.activeCompression()!!.content.contains(a.id.toString()))
        assertTrue(restored.requestWindowMessages().first().toText().contains(GROUP_SUMMARY_FORMAT))
    }
}
