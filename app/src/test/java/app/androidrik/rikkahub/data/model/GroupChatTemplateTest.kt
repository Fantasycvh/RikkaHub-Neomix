package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.ReasoningLevel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class GroupChatTemplateTest {

    private val idA = Uuid.random()
    private val idB = Uuid.random()
    private val idC = Uuid.random()
    private val digest = "a".repeat(64)

    private fun assistants() = listOf(
        Assistant(id = idA, name = "Alpha"),
        Assistant(id = idB, name = "Beta"),
        Assistant(id = idC, name = "Gamma"),
    )

    private fun richGroupConfig(): GroupChatConfig = GroupChatConfig(
        members = listOf(
            GroupChatMember(
                assistantId = idA,
                name = "OldAlpha",
                overrides = GroupMemberOverrides(
                    model = GroupModelOverride(Uuid.random()),
                    reasoning = GroupReasoningOverride(ReasoningLevel.HIGH),
                    temperature = GroupFloatOverride(0.4f),
                ),
                allowedTools = setOf(GroupToolCapability.MEMORY_WRITE, GroupToolCapability.TIME),
                mcpGrants = setOf(GroupMcpGrant(Uuid.random(), "fetch", digest)),
                skillGrants = setOf(GroupSkillGrant("skill-x", digest)),
                workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE),
            ),
            GroupChatMember(
                assistantId = idB,
                name = "OldBeta",
                allowedTools = setOf(GroupToolCapability.TIME),
            ),
            GroupChatMember(
                assistantId = idC,
                name = "OldGamma",
            ),
        ),
        selectedSpeakerId = idB,
        replyMode = GroupReplyMode.CUSTOM,
        replyOrder = listOf(idC, idA),
        memory = GroupMemoryBank(
            enabled = true,
            revision = 1L,
            entries = listOf(GroupMemoryEntry(content = "secret", revision = 1L, updatedAt = 1L)),
        ),
        allowedTools = setOf(GroupToolCapability.MEMORY_WRITE),
        mcpGrants = setOf(GroupMcpGrant(Uuid.random(), "srv", digest)),
        skillGrants = setOf(GroupSkillGrant("skill-y", digest)),
        workspaceEnabled = true,
        workspacePermissions = setOf(GroupWorkspacePermission.READ),
        discussion = GroupDiscussionConfig(
            moderatorId = idC,
            participants = listOf(idA, idB, idC),
            roundRobinCycles = 3,
        ),
        linuxImageId = digest,
    )

    @Test
    fun `template round-trip preserves roster, order and model overrides while stripping sensitive grants`() {
        val list = assistants()
        val template = richGroupConfig().toTemplate("  Code Team  ", list)
        assertEquals("Code Team", template.name)

        val restored = template.toGroupChatConfig(list)
        assertEquals(listOf("Alpha", "Beta", "Gamma"), restored.members.map { it.name })
        assertEquals(idB, restored.selectedSpeakerId)
        assertEquals(GroupReplyMode.CUSTOM, restored.replyMode)
        assertEquals(listOf(idC, idA), restored.replyOrder)
        assertEquals(0.4f, restored.members[0].overrides.temperature?.value)

        // 敏感/有状态授权一律剥离
        assertFalse(restored.memory.enabled)
        assertTrue(restored.memory.entries.isEmpty())
        assertTrue(restored.allowedTools.isEmpty())
        assertTrue(restored.mcpGrants.isEmpty())
        assertTrue(restored.skillGrants.isEmpty())
        assertFalse(restored.workspaceEnabled)
        assertTrue(restored.workspacePermissions.isEmpty())
        assertNull(restored.linuxImageId)
        restored.members.forEach { member ->
            assertTrue(member.allowedTools.isEmpty())
            assertTrue(member.mcpGrants.isEmpty())
            assertTrue(member.skillGrants.isEmpty())
            assertTrue(member.workspacePermissions.isEmpty())
        }
    }

    @Test
    fun `template falls back replyMode safely when referenced assistant is removed`() {
        val template = richGroupConfig().copy(
            replyMode = GroupReplyMode.MODERATED,
            discussion = GroupDiscussionConfig(moderatorId = idC, participants = listOf(idA, idB, idC)),
        ).toTemplate("Moderated", assistants())

        // 删掉主持人 idC，仍剩 2 人 -> 安全回退 SELECTED
        val restored = template.toGroupChatConfig(assistants().filterNot { it.id == idC })
        assertEquals(2, restored.members.size)
        assertEquals(GroupReplyMode.SELECTED, restored.replyMode)
        assertNull(restored.discussion.moderatorId)

        // 少于 2 位有效成员 -> 拒绝还原
        val tooFew = runCatching {
            template.toGroupChatConfig(listOf(Assistant(id = idA, name = "Alpha")))
        }.exceptionOrNull()
        assertTrue(tooFew is IllegalArgumentException)
    }

    @Test
    fun `duplicateSanitized strips all grants and keeps member overrides`() {
        val duplicated = richGroupConfig().duplicateSanitized(assistants())
        assertFalse(duplicated.memory.enabled)
        assertTrue(duplicated.memory.entries.isEmpty())
        assertTrue(duplicated.allowedTools.isEmpty())
        assertTrue(duplicated.mcpGrants.isEmpty())
        assertTrue(duplicated.skillGrants.isEmpty())
        assertFalse(duplicated.workspaceEnabled)
        assertTrue(duplicated.workspacePermissions.isEmpty())
        assertNull(duplicated.linuxImageId)
        assertEquals(0.4f, duplicated.members[0].overrides.temperature?.value)
        assertEquals(GroupReplyMode.CUSTOM, duplicated.replyMode)
    }

    @Test
    fun `template empty json compatibility holds`() {
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString(GroupChatTemplate.serializer(), "{}")
        assertEquals("", decoded.name)
        assertTrue(decoded.memberIds.isEmpty())
    }
}
