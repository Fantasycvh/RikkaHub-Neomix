package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.estimateTokens
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMemoryTest {
    private val model = Model(modelId = "fixture")
    private val a = Assistant(name = "A", chatModelId = model.id, enableMemory = true, useGlobalMemory = true)
    private val b = Assistant(name = "B", chatModelId = model.id)
    private val settings = Settings(providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), assistants = listOf(a, b))
    private val source = GroupMemorySource(Uuid.random(), a.id, a.name, "A prefers red")
    private val bank = GroupMemoryBank(enabled = true).change(null, "A prefers red", null, listOf(source), a.id, a.name, 1)
    private val group = GroupChatConfig(listOf(GroupChatMember(a.id, a.name), GroupChatMember(b.id, b.name)), memory = bank)
    private fun conversation(config: GroupChatConfig = group) = Conversation.ofId(Uuid.random(), a.id).copy(
        upstreamConfig = UpstreamConversationConfig(groupChat = config), memoryDisabled = false)

    @Test fun legacyGroupsHaveNoMemoryOrGrantedTools() {
        val old = JsonInstant.decodeFromString<GroupChatConfig>("""{"members":[{"assistantId":"${a.id}","name":"A"},{"assistantId":"${b.id}","name":"B"}]}""")
        assertFalse(old.memory.enabled); assertTrue(old.memory.entries.isEmpty()); assertTrue(old.toolsFor(a.id).isEmpty())
    }

    @Test fun groupMemoryNeverEnablesAssistantOrGlobalMemoryAndBindsOnlyToItsConversation() {
        val c = conversation()
        val actor = c.resolveGroupMember(settings).assistant
        assertFalse(actor.enableMemory)
        assertEquals(c.id, actor.groupChatContext!!.conversationId)
        val projected = actor.groupChatContext!!.project(emptyList())
        assertTrue(projected.any { it.groupPublicText().contains("A prefers red") })
        assertTrue(projected.all { it.role == MessageRole.USER })
        assertTrue(conversation(group.copy(memory = GroupMemoryBank())).resolveGroupMember(settings).assistant.groupChatContext!!.project(emptyList())
            .none { it.groupPublicText().contains("A prefers red") })
    }

    @Test fun editingAndRestoringUseCasAndKeepAnIndependentBeforeImage() {
        val first = bank.entries.single()
        val edited = bank.change(first.id, "A now prefers blue", first.revision, listOf(source), null, "用户", 2)
        assertEquals("A prefers red", edited.history.last().before!!.content)
        assertThrows(IllegalArgumentException::class.java) { edited.change(first.id, "stale", first.revision, emptyList(), null, "用户", 3) }
        val current = edited.entries.single()
        val deleted = edited.change(current.id, null, current.revision, emptyList(), null, "用户", 3)
        assertTrue(deleted.entries.isEmpty())
        val restored = deleted.restore(deleted.history.last().id, null, 4)
        assertEquals(first.id, restored.entries.single().id)
        assertEquals("A now prefers blue", restored.entries.single().content)
        assertTrue(restored.entries.single().revision > current.revision)
        assertEquals("A prefers red", bank.entries.single().content)
        assertThrows(IllegalArgumentException::class.java) { restored.restore(deleted.history.last().id, null, 5) }
    }

    @Test fun retentionContentAndPromptBudgetsAreBounded() {
        var full = GroupMemoryBank(enabled = true)
        repeat(GROUP_MEMORY_MAX_ENTRIES) { n -> full = full.change(null, "public $n " + "long ".repeat(200), null, emptyList(), null, "用户", n.toLong()) }
        assertThrows(IllegalArgumentException::class.java) { full.change(null, "overflow", null, emptyList(), null, "用户", 1000) }
        assertThrows(IllegalArgumentException::class.java) { bank.change(null, "x".repeat(GROUP_MEMORY_MAX_CONTENT + 1), null, emptyList(), null, "用户", 2) }
        assertTrue(estimateTokens(full.promptData(500)) <= 500)
        assertTrue(full.promptData(500).contains("omitted_records"))
        assertEquals("", full.promptData(0)); assertEquals("", full.copy(enabled = false).promptData(500))
        assertTrue(full.history.size <= 64)
    }

    @Test fun sourcesExcludeReasoningToolResultsNoticesAndSyntheticMessages() {
        val user = UIMessage.user("user public")
        val reply = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = a.id, groupSpeakerName = "old A",
            parts = listOf(UIMessagePart.Text("public opinion"), UIMessagePart.Reasoning(reasoning = "SECRET_REASONING"),
                UIMessagePart.Tool(toolCallId = "x", toolName = "secret", input = "SECRET_TOOL")))
        val synthetic = UIMessage.user("SECRET_SYNTHETIC").copy(isSynthetic = true)
        val c = conversation().copy(messageNodes = listOf(user, reply, synthetic).map { it.toMessageNode() })
        val sources = c.groupPublicSources()
        assertFalse(sources.toString().contains("SECRET"))
        assertTrue(sources.any { it.speakerName == "old A" && it.quote == "public opinion" })
        assertTrue(sources.any { it.speakerId == null && it.quote == "user public" })
    }

    @Test fun disabledConversationRemovesPublicMemoryFromProjection() {
        val actor = conversation().copy(memoryDisabled = true).resolveGroupMember(settings).assistant
        assertFalse(actor.groupChatContext!!.publicMemory.enabled)
        assertFalse(actor.groupChatContext!!.project(emptyList()).toString().contains("A prefers red"))
    }

    @Test fun sourceVersionIncludesChangesBeyondTheDisplayedExcerpt() {
        val message = UIMessage.user("x".repeat(500) + "red")
        val c = conversation().copy(messageNodes = listOf(message.toMessageNode()))
        val source = c.groupPublicSources().single()
        val changed = c.copy(messageNodes = c.messageNodes.map { it.copy(messages = listOf(message.copy(parts = listOf(UIMessagePart.Text("x".repeat(500) + "blue"))))) })
            .groupPublicSources().single()
        assertEquals(source.messageId, changed.messageId)
        assertEquals(source.quote, changed.quote)
        assertNotEquals(source.fingerprint, changed.fingerprint)
    }

    @Test fun capturedPermissionsCannotGainLaterGrantsAndCurrentRevocationWins() {
        val original = group.copy(allowedTools = setOf(GroupToolCapability.TIME), members = group.members.map {
            it.copy(allowedTools = setOf(GroupToolCapability.TIME, GroupToolCapability.WEB_SEARCH)) })
        val snapshot = original.captureParameters(settings, a.id)
        val granted = original.copy(allowedTools = GroupToolCapability.entries.toSet())
        assertEquals(setOf(GroupToolCapability.TIME), granted.resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.allowedTools)
        val revoked = original.copy(allowedTools = emptySet())
        assertTrue(revoked.resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.allowedTools.isEmpty())
        assertFalse(original.copy(memory = bank.copy(enabled = false)).resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.publicMemory.enabled)
    }

    @Test fun archiveCopiesRecordsRemapsEvidenceAndDropsImportedToolGrants() {
        val message = UIMessage.user("public evidence").copy(id = source.messageId)
        val configured = group.copy(allowedTools = setOf(GroupToolCapability.TIME), members = group.members.map {
            it.copy(allowedTools = setOf(GroupToolCapability.TIME)) })
        val c = conversation(configured).copy(messageNodes = listOf(message.toMessageNode()))
        val imported = ConversationSerializer.parse(ConversationSerializer.toJson(c)).remapForImport(b.id)
        val memory = imported.groupChat!!.memory
        assertEquals(bank.entries.single().content, memory.entries.single().content)
        assertEquals(imported.currentMessages.single().id, memory.entries.single().sources.single().messageId)
        assertEquals(memory.entries.single().sources, memory.history.single().after!!.sources)
        assertTrue(imported.groupChat!!.allowedTools.isEmpty())
        assertTrue(imported.groupChat!!.members.all { it.allowedTools.isEmpty() })
        val modified = memory.change(memory.entries.single().id, "only imported copy", memory.entries.single().revision, emptyList(), null, "用户", 2)
        assertNotEquals(modified.entries.single().content, bank.entries.single().content)
    }
}
