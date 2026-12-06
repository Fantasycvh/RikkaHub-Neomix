package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.GroupMcpGrant
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupMemoryBank
import app.androidrik.rikkahub.data.model.GroupModelOverride
import app.androidrik.rikkahub.data.model.GroupReasoningOverride
import app.androidrik.rikkahub.data.model.GroupSkillGrant
import app.androidrik.rikkahub.data.model.GroupToolCapability
import app.androidrik.rikkahub.data.model.GroupWorkspacePermission
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class GroupConfigSheetPolicyTest {

    private fun baseGroup(): GroupChatConfig = GroupChatConfig(
        members = listOf(
            GroupChatMember(assistantId = Uuid.random(), name = "Alice"),
            GroupChatMember(assistantId = Uuid.random(), name = "Bob"),
        ),
    )

    @Test
    fun `default group config has no overrides`() {
        assertFalse(hasGroupConfigOverrides(baseGroup()))
    }

    @Test
    fun `member model or reasoning or permission override sets override dot`() {
        val base = baseGroup()
        val withModel = base.copy(
            members = listOf(
                base.members[0].copy(
                    overrides = GroupMemberOverrides(model = GroupModelOverride(Uuid.random()))
                ),
                base.members[1],
            ),
        )
        assertTrue(hasGroupConfigOverrides(withModel))

        val withReasoning = base.copy(
            members = listOf(
                base.members[0].copy(
                    overrides = GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH))
                ),
                base.members[1],
            ),
        )
        assertTrue(hasGroupConfigOverrides(withReasoning))

        val withMemberWorkspace = base.copy(
            members = listOf(
                base.members[0].copy(workspacePermissions = setOf(GroupWorkspacePermission.READ)),
                base.members[1],
            ),
        )
        assertTrue(hasGroupConfigOverrides(withMemberWorkspace))
    }

    @Test
    fun `group level memory, tools, grants or workspace sets override dot`() {
        val base = baseGroup()
        val digest = "a".repeat(64)
        assertTrue(hasGroupConfigOverrides(base.copy(memory = GroupMemoryBank(enabled = true))))
        assertTrue(hasGroupConfigOverrides(base.copy(allowedTools = setOf(GroupToolCapability.MEMORY_WRITE))))
        assertTrue(hasGroupConfigOverrides(base.copy(mcpGrants = setOf(GroupMcpGrant(Uuid.random(), "search", digest)))))
        assertTrue(hasGroupConfigOverrides(base.copy(skillGrants = setOf(GroupSkillGrant("skill-a", digest)))))
        assertTrue(hasGroupConfigOverrides(base.copy(workspaceEnabled = true)))
    }
}
