package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.service.createForkConversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class EffectiveSessionConfigTest {

    private val mcpA = Uuid.random()
    private val mcpB = Uuid.random()
    private val mcpDeleted = Uuid.random()

    private fun sampleAssistant() = Assistant(
        name = "Base",
        enableWebSearch = false,
        reasoningLevel = ReasoningLevel.LOW,
        reasoningPresetId = "preset-base",
        localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.Clipboard),
        mcpServers = setOf(mcpA),
        enabledSkills = setOf("skill-a"),
    )

    private fun directConversation(
        assistant: Assistant,
        overrides: SessionOverrides? = null,
        permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
    ) = Conversation(
        assistantId = assistant.id,
        messageNodes = emptyList(),
        sessionOverrides = overrides,
        permissionMode = permissionMode,
    )

    @Test
    fun `reasoning controls change only this session and clearing a preset preserves inheritance`() {
        val assistant = sampleAssistant()
        val original = SessionOverrides(enableWebSearch = true, mcpServers = setOf(mcpB), localTools = emptyList())
        val selected = original.withReasoning(ReasoningLevel.HIGH, "high")
        val cleared = selected.withReasoning(null, null)
        assertEquals(original.copy(reasoningLevel = ReasoningLevel.HIGH, reasoningPresetCleared = true), cleared)
        assertEquals(null, original.withReasoning(null, null).reasoningLevel)
        assertEquals(selected, cleared.withReasoning(ReasoningLevel.HIGH, "high"))
        val direct = resolveEffectiveSessionConfig(assistant, directConversation(assistant, cleared)).effectiveAssistant
        assertEquals(null, direct.reasoningPresetId)
        assertEquals(ReasoningLevel.HIGH, direct.reasoningLevel)
        assertEquals(assistant, resolveEffectiveSessionConfig(assistant, directConversation(assistant)).effectiveAssistant)
    }

    @Test
    fun `inherits assistant defaults when session overrides are null or empty`() {
        val assistant = sampleAssistant()
        val convNull = directConversation(assistant, overrides = null)
        val convEmpty = directConversation(assistant, overrides = SessionOverrides())

        for (conv in listOf(convNull, convEmpty)) {
            val resolved = resolveEffectiveSessionConfig(assistant, conv)
            assertEquals(assistant, resolved.effectiveAssistant)
            assertEquals(SessionPermissionMode.GUARDED, resolved.permissionMode)
            assertFalse(resolved.hasAnyOverride)
            assertEquals(0, resolved.overrideCount)
            assertEquals(ConfigValueSource.INHERITED, resolved.webSearchSource)
            assertEquals(ConfigValueSource.INHERITED, resolved.reasoningSource)
            assertEquals(ConfigValueSource.INHERITED, resolved.localToolsSource)
            assertEquals(ConfigValueSource.INHERITED, resolved.mcpServersSource)
            assertEquals(ConfigValueSource.INHERITED, resolved.enabledSkillsSource)
        }
    }

    @Test
    fun `applies per-field overrides without mutating base assistant`() {
        val assistant = sampleAssistant()
        val overrides = SessionOverrides(
            enableWebSearch = true,
            reasoningLevel = ReasoningLevel.HIGH,
            reasoningPresetId = "preset-high",
            localTools = listOf(LocalToolOption.JavascriptEngine),
            mcpServers = setOf(mcpB),
            enabledSkills = setOf("skill-b"),
        )
        val conv = directConversation(assistant, overrides, SessionPermissionMode.FULL)

        val resolved = resolveEffectiveSessionConfig(assistant, conv)
        assertTrue(resolved.effectiveAssistant.enableWebSearch)
        assertEquals(ReasoningLevel.HIGH, resolved.effectiveAssistant.reasoningLevel)
        assertEquals("preset-high", resolved.effectiveAssistant.reasoningPresetId)
        assertEquals(listOf(LocalToolOption.JavascriptEngine), resolved.effectiveAssistant.localTools)
        assertEquals(setOf(mcpB), resolved.effectiveAssistant.mcpServers)
        assertEquals(setOf("skill-b"), resolved.effectiveAssistant.enabledSkills)
        assertEquals(SessionPermissionMode.FULL, resolved.permissionMode)
        assertEquals(5, resolved.overrideCount)
        assertFalse(assistant.enableWebSearch)
        assertEquals(setOf(mcpA), assistant.mcpServers)
    }

    @Test
    fun `reasoningPresetCleared explicitly clears inherited preset`() {
        val assistant = sampleAssistant()
        val conv = directConversation(
            assistant,
            SessionOverrides(reasoningPresetCleared = true),
        )

        val resolved = resolveEffectiveSessionConfig(assistant, conv)
        assertNull(resolved.effectiveAssistant.reasoningPresetId)
        assertEquals(ReasoningLevel.LOW, resolved.effectiveAssistant.reasoningLevel)
        assertEquals(ConfigValueSource.OVERRIDE, resolved.reasoningSource)
        assertEquals(1, resolved.overrideCount)
    }

    @Test
    fun `filters deleted mcp skills and reasoning presets gracefully`() {
        val assistant = sampleAssistant()
        val conv = directConversation(
            assistant,
            SessionOverrides(
                reasoningPresetId = "deleted-preset",
                mcpServers = setOf(mcpB, mcpDeleted),
                enabledSkills = setOf("skill-b", "skill-deleted"),
            ),
        )

        val resolved = resolveEffectiveSessionConfig(
            assistant = assistant,
            conversation = conv,
            validMcpServerIds = setOf(mcpA, mcpB),
            validSkillNames = setOf("skill-a", "skill-b"),
            validReasoningPresetIds = setOf("preset-base", "preset-other"),
        )
        assertEquals("preset-base", resolved.effectiveAssistant.reasoningPresetId)
        assertEquals(ConfigValueSource.INHERITED, resolved.reasoningSource)
        assertEquals(setOf(mcpB), resolved.effectiveAssistant.mcpServers)
        assertEquals(setOf("skill-b"), resolved.effectiveAssistant.enabledSkills)
        assertEquals(ConfigValueSource.OVERRIDE, resolved.mcpServersSource)
        assertEquals(ConfigValueSource.OVERRIDE, resolved.enabledSkillsSource)
        assertEquals(2, resolved.overrideCount)
    }

    @Test
    fun `group chat ignores session overrides and forces guarded mode`() {
        val assistant = sampleAssistant()
        val groupConv = Conversation(
            assistantId = assistant.id,
            messageNodes = emptyList(),
            sessionOverrides = SessionOverrides(
                enableWebSearch = true,
                mcpServers = setOf(mcpB),
            ),
            permissionMode = SessionPermissionMode.FULL,
            upstreamConfig = UpstreamConversationConfig(
                groupChat = GroupChatConfig(
                    members = listOf(
                        GroupChatMember(assistantId = assistant.id, name = "A"),
                        GroupChatMember(assistantId = Uuid.random(), name = "B"),
                    ),
                    selectedSpeakerId = assistant.id,
                ),
            ),
        )

        val resolved = resolveEffectiveSessionConfig(assistant, groupConv)
        assertEquals(assistant, resolved.effectiveAssistant)
        assertEquals(SessionPermissionMode.GUARDED, resolved.permissionMode)
        assertFalse(resolved.hasAnyOverride)
    }

    @Test
    fun `applySessionOverridesToAssistant merges overrides for sync action`() {
        val assistant = sampleAssistant()
        val conv = directConversation(
            assistant,
            SessionOverrides(enableWebSearch = true, enabledSkills = emptySet()),
        )

        val synced = applySessionOverridesToAssistant(assistant, conv)
        assertTrue(synced.enableWebSearch)
        assertEquals(emptySet<String>(), synced.enabledSkills)
        assertEquals(assistant.mcpServers, synced.mcpServers)
    }

    @Test
    fun `permission mode storage fallback and rank comparisons`() {
        assertEquals(SessionPermissionMode.PLAN, SessionPermissionMode.fromStorage("plan"))
        assertEquals(SessionPermissionMode.PLAN, SessionPermissionMode.fromStorage(" PLAN "))
        assertEquals(SessionPermissionMode.GUARDED, SessionPermissionMode.fromStorage("guarded"))
        assertEquals(SessionPermissionMode.FULL, SessionPermissionMode.fromStorage("full"))
        assertEquals(SessionPermissionMode.GUARDED, SessionPermissionMode.fromStorage(null))
        assertEquals(SessionPermissionMode.GUARDED, SessionPermissionMode.fromStorage("unknown"))

        assertTrue(SessionPermissionMode.FULL.isDowngradeTo(SessionPermissionMode.GUARDED))
        assertTrue(SessionPermissionMode.FULL.isDowngradeTo(SessionPermissionMode.PLAN))
        assertTrue(SessionPermissionMode.GUARDED.isDowngradeTo(SessionPermissionMode.PLAN))
        assertFalse(SessionPermissionMode.PLAN.isDowngradeTo(SessionPermissionMode.FULL))
        assertTrue(SessionPermissionMode.PLAN.isUpgradeTo(SessionPermissionMode.GUARDED))
        assertTrue(SessionPermissionMode.GUARDED.isUpgradeTo(SessionPermissionMode.FULL))
    }

    @Test
    fun `createForkConversation preserves sessionOverrides and resets permissionMode to guarded`() {
        val overrides = SessionOverrides(
            enableWebSearch = true,
            reasoningLevel = ReasoningLevel.HIGH,
            mcpServers = setOf(mcpB),
        )
        val source = directConversation(
            sampleAssistant(),
            overrides = overrides,
            permissionMode = SessionPermissionMode.FULL,
        )

        val forked = createForkConversation(source, emptyList())
        assertEquals(overrides, forked.sessionOverrides)
        assertEquals(SessionPermissionMode.GUARDED, forked.permissionMode)

        val planSource = directConversation(
            sampleAssistant(),
            overrides = overrides,
            permissionMode = SessionPermissionMode.PLAN,
        )
        assertEquals(SessionPermissionMode.GUARDED, createForkConversation(planSource, emptyList()).permissionMode)
    }
}
