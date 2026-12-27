package app.androidrik.rikkahub.data.model

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.workspace.WorkspaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.uuid.Uuid

class AssistantWorkspacesTest {
    private val local = workspace("local", WorkspaceType.LOCAL)
    private val otherLocal = workspace("other", WorkspaceType.LOCAL)
    private val sshA = workspace("a", WorkspaceType.SSH)
    private val sshB = workspace("b", WorkspaceType.SSH)
    private val all = listOf(local, otherLocal, sshA, sshB)

    private fun workspace(name: String, type: WorkspaceType) = Uuid.random().toString().let { id ->
        WorkspaceEntity(id = id, name = name, root = id, createdAt = 0, updatedAt = 0, type = type.name)
    }

    private fun WorkspaceEntity.uuid() = Uuid.parse(id)

    @Test
    fun `legacy assistant json defaults to no additional grants and mixed bindings round trip`() {
        val json = app.androidrik.rikkahub.utils.JsonInstant
        val old = json.decodeFromString<Assistant>("""{"workspaceId":"${local.id}"}""")
        assertEquals(listOf(local.uuid()), old.workspaceIds)
        val mixed = old.withBoundWorkspaces(listOf(local, sshB, sshA))
        val restored = json.decodeFromString<Assistant>(json.encodeToString(mixed))
        assertEquals(listOf(local.uuid(), sshB.uuid(), sshA.uuid()), restored.workspaceIds)
        val invalid = old.copy(extraWorkspaceIds = setOf(otherLocal.uuid()))
        assertEquals(listOf(local), invalid.boundWorkspaces(all))
    }

    @Test
    fun `local workspace becomes primary when added after remotes`() {
        val remoteOnly = Assistant().withBoundWorkspaces(listOf(sshA, sshB))
        assertEquals(sshA.uuid(), remoteOnly.workspaceId)
        assertEquals(setOf(sshB.uuid()), remoteOnly.extraWorkspaceIds)

        val withLocal = remoteOnly.withBoundWorkspaces(remoteOnly.boundWorkspaces(all) + local)
        assertEquals(local.uuid(), withLocal.workspaceId)
        assertEquals(setOf(sshA.uuid(), sshB.uuid()), withLocal.extraWorkspaceIds)
    }

    @Test
    fun `at most one local workspace is kept`() {
        val assistant = Assistant().withBoundWorkspaces(listOf(local, sshA, otherLocal))
        assertEquals(listOf(local, sshA), assistant.boundWorkspaces(all))
    }

    @Test
    fun `adding a remote keeps the existing primary`() {
        // 只绑定了 SSH 的旧数据
        val assistant = Assistant(workspaceId = sshB.uuid())
        val updated = assistant.withBoundWorkspaces(assistant.boundWorkspaces(all) + sshA)
        assertEquals(listOf(sshB, sshA), updated.boundWorkspaces(all))
    }

    @Test
    fun `removing the primary promotes the next workspace`() {
        val assistant = Assistant().withBoundWorkspaces(listOf(local, sshA, sshB))

        assertEquals(listOf(sshA, sshB), assistant.withoutWorkspace(local.uuid()).boundWorkspaces(all))
        assertEquals(listOf(local, sshB), assistant.withoutWorkspace(sshA.uuid()).boundWorkspaces(all))
        assertSame(assistant, assistant.withoutWorkspace(Uuid.random()))
        assertNull(Assistant(workspaceId = local.uuid()).withoutWorkspace(local.uuid()).workspaceId)
    }
}
