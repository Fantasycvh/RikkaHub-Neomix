package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.message.editedFile
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceSelectionTest {
    private val local = Uuid.random()
    private val ssh = Uuid.random()
    private val assistant = Assistant(workspaceId = local, extraWorkspaceIds = setOf(ssh))

    @Test fun `only a new primary clears the conversation cwd`() {
        val conversation = Conversation.ofId(Uuid.random(), assistant.id).copy(workspaceCwd = "src")
        val assistantChanges = mutableListOf<Assistant>()
        val cwdChanges = mutableListOf<String?>()
        fun select(selection: Assistant) = applyWorkspaceSelection(
            assistant, conversation, selection, { assistantChanges += it }, { cwdChanges += it.workspaceCwd },
        )
        select(assistant)
        select(assistant.copy(extraWorkspaceIds = emptySet()))
        assertEquals(1, assistantChanges.size)
        assertEquals(0, cwdChanges.size)
        select(assistant.copy(workspaceId = ssh, extraWorkspaceIds = emptySet()))
        assertEquals(ssh, assistantChanges.last().workspaceId)
        assertEquals(listOf<String?>(null), cwdChanges)
    }

    @Test fun `same path on two hosts retains its actual destination and never falls back after unbinding`() {
        fun write(id: Uuid) = UIMessagePart.Tool(
            "call", "workspace_write_file",
            """{"workspace":"host#${id.toString().take(8)}","path":"/app/test.txt"}""",
            listOf(UIMessagePart.Text("""{"workspaceId":"$id"}""")),
        )
        assertEquals(local.toString(), editedFile(write(local), assistant)?.workspaceId)
        assertEquals(ssh.toString(), editedFile(write(ssh), assistant)?.workspaceId)
        assertNull(editedFile(write(ssh), assistant.copy(extraWorkspaceIds = emptySet())))
        assertNull(editedFile(write(ssh).copy(output = write(local).output), assistant))
        assertNull(editedFile(write(ssh).copy(output = listOf(UIMessagePart.Text("failed"))), assistant))
    }
}
