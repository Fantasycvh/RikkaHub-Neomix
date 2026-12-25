package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.appEntryProvider
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.spaceReturnChatMetadata
import app.androidrik.rikkahub.ui.pages.chat.resolveActiveTaskConversationIds
import app.androidrik.workspace.WorkspaceTaskSnapshot
import app.androidrik.workspace.WorkspaceTaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class HomePhase3PolicyTest {

    @Test
    fun `home has four tabs and only conversations or assistants show new chat button`() {
        assertEquals(
            listOf(HomeTab.Conversations, HomeTab.Assistants, HomeTab.Hub, HomeTab.Me),
            HomeTab.entries,
        )
        assertTrue(HomeTab.Conversations.showsNewChatButton())
        assertTrue(HomeTab.Assistants.showsNewChatButton())
        assertFalse(HomeTab.Hub.showsNewChatButton())
        assertFalse(HomeTab.Me.showsNewChatButton())
    }

    @Test
    fun `spaceReturnChatMetadata preserves detailPane and attaches transition metadata`() {
        val detailKeys = ListDetailSceneStrategy.detailPane().keys

        val animated = spaceReturnChatMetadata(reduceMotion = false)
        assertTrue(animated.keys.containsAll(detailKeys))
        assertTrue("Animated metadata must add transition specs", animated.size > detailKeys.size)

        val reduced = spaceReturnChatMetadata(reduceMotion = true)
        assertTrue(reduced.keys.containsAll(detailKeys))
        assertTrue("Reduced metadata must add instant transition specs", reduced.size > detailKeys.size)
        assertEquals(animated.keys, reduced.keys)

        val provider = appEntryProvider(imMode = true, reduceMotion = false)
        val homeEntry = provider(Screen.Home)
        val profileEntry = provider(Screen.Profile)
        val chatEntry = provider(Screen.Chat(id = Uuid.random().toString()))
        assertTrue(homeEntry.metadata.keys.containsAll(ListDetailSceneStrategy.listPane().keys))
        assertTrue(profileEntry.contentKey.toString().isNotEmpty())
        assertTrue(chatEntry.metadata.keys.containsAll(detailKeys))
    }

    @Test
    fun `resolveActiveTaskConversationIds includes active runs and run-owned shells while ignoring invalid or terminal rows`() {
        val activeConv = Uuid.random()
        val shellConv = Uuid.random()
        val doneConv = Uuid.random()

        fun run(id: String, status: String, parentId: String?) = AgentRunEntity(
            id = id,
            entryPoint = AgentRunEntity.ENTRY_POINT_CHAT,
            status = status,
            profileAssistantId = Uuid.random().toString(),
            profileName = "Worker",
            modelId = null,
            modelName = null,
            goal = "test",
            toolEnvelope = "[]",
            transcript = "[]",
            resultSummary = null,
            error = null,
            parentConversationId = parentId,
            createdAt = 1L,
            startedAt = 1L,
            finishedAt = null,
        )

        fun shell(id: String, status: WorkspaceTaskStatus, owner: String?) = WorkspaceTaskSnapshot(
            id = id,
            root = "ws",
            command = "sleep 5",
            cwd = "/",
            status = status,
            exitCode = if (status == WorkspaceTaskStatus.EXITED) 0 else null,
            stdout = "",
            stderr = "",
            stdoutTotalChars = 0L,
            stderrTotalChars = 0L,
            outputTruncated = false,
            startedAtMillis = 1L,
            finishedAtMillis = null,
            owner = owner,
        )

        val runs = listOf(
            run("r-active", AgentRunEntity.STATUS_RUNNING, activeConv.toString()),
            run("r-shell", AgentRunEntity.STATUS_COMPLETED, shellConv.toString()),
            run("r-done", AgentRunEntity.STATUS_COMPLETED, doneConv.toString()),
            run("r-bad", AgentRunEntity.STATUS_RUNNING, "not-a-uuid"),
            run("r-none", AgentRunEntity.STATUS_RUNNING, null),
        )
        val shells = listOf(
            shell("s-live", WorkspaceTaskStatus.RUNNING, "run:r-shell"),
            shell("s-done", WorkspaceTaskStatus.EXITED, "run:r-done"),
            shell("s-orphan", WorkspaceTaskStatus.RUNNING, "run:missing"),
        )

        val activeIds = resolveActiveTaskConversationIds(runs, shells)
        assertEquals(setOf(activeConv, shellConv), activeIds)
    }

    @Test
    fun `resolveActiveTaskConversationIds maps direct-chat turn owners and completed run scopeTokens`() {
        val liveTurnConv = Uuid.random()
        val doneTurnConv = Uuid.random()
        val completedRunScopeConv = Uuid.random()

        fun shell(id: String, status: WorkspaceTaskStatus, owner: String?) = WorkspaceTaskSnapshot(
            id = id,
            root = "ws",
            command = "sleep 5",
            cwd = "/",
            status = status,
            exitCode = if (status == WorkspaceTaskStatus.EXITED) 0 else null,
            stdout = "",
            stderr = "",
            stdoutTotalChars = 0L,
            stderrTotalChars = 0L,
            outputTruncated = false,
            startedAtMillis = 1L,
            finishedAtMillis = null,
            owner = owner,
        )

        val completedRunWithScope = AgentRunEntity(
            id = "r-scoped",
            entryPoint = AgentRunEntity.ENTRY_POINT_CHAT,
            status = AgentRunEntity.STATUS_COMPLETED,
            profileAssistantId = Uuid.random().toString(),
            profileName = "Worker",
            modelId = null,
            modelName = null,
            goal = "test",
            toolEnvelope = "[]",
            transcript = "[]",
            resultSummary = "ok",
            error = null,
            parentConversationId = completedRunScopeConv.toString(),
            createdAt = 1L,
            startedAt = 1L,
            finishedAt = 2L,
            scopeToken = "turn:old-run-scope",
        )

        val directOnlyIds = resolveActiveTaskConversationIds(
            runs = emptyList(),
            shells = listOf(
                shell("s-direct-live", WorkspaceTaskStatus.RUNNING, "turn:live"),
                shell("s-direct-done", WorkspaceTaskStatus.EXITED, "turn:done"),
            ),
            turnOwners = mapOf(
                "turn:live" to liveTurnConv,
                "turn:done" to doneTurnConv,
            ),
        )
        assertEquals(setOf(liveTurnConv), directOnlyIds)

        val activeIds = resolveActiveTaskConversationIds(
            runs = listOf(completedRunWithScope),
            shells = listOf(
                shell("s-direct-live", WorkspaceTaskStatus.RUNNING, "turn:live"),
                shell("s-direct-done", WorkspaceTaskStatus.EXITED, "turn:done"),
                shell("s-scoped-live", WorkspaceTaskStatus.RUNNING, "turn:old-run-scope"),
            ),
            turnOwners = mapOf(
                "turn:live" to liveTurnConv,
                "turn:done" to doneTurnConv,
            ),
        )
        assertEquals(setOf(liveTurnConv, completedRunScopeConv), activeIds)
    }
}
