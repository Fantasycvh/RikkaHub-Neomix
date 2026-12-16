package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.Folder
import kotlin.uuid.Uuid
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** P15 · design-chatservice-business-boundaries-2026-12-16. Preserve per-row ordering and failures. */
class ConversationOrganizerTest {
    private val sessions = FakeChatSessionStore()
    private val source = Uuid.random()
    private val folder = Folder(assistantId = source, name = "work")
    private val events = mutableListOf<String>()
    private val failure = IllegalStateException("write failed")
    private var failAt: Uuid? = null
    private val organizer = ConversationOrganizer(sessions, object : ConversationOrganizationStore {
        override suspend fun assistantExists(id: Uuid) = true

        override suspend fun getConversationById(id: Uuid): Conversation? {
            events += "read $id"
            return sessions.db[id]
        }

        override suspend fun updateConversationAssistant(id: Uuid, assistantId: Uuid) {
            events += "assistant $id"
            if (id == failAt) throw failure
            sessions.db[id] = sessions.db.getValue(id).copy(
                assistantId = assistantId, folderId = null, frozenFileAnchors = null,
            )
        }

        override suspend fun clearFrozenAnchors(id: Uuid) {
            events += "clear $id"
            sessions.db[id] = sessions.db.getValue(id).copy(frozenAnchors = null)
        }

        override fun folderResolver(targetAssistantId: Uuid) = FolderFollowResolver(
            loadSourceFolder = { events += "resolve"; folder },
            findTargetByName = { targetAssistantId },
            createTargetFolder = { error("already exists") },
        )

        override suspend fun updateConversationFolderId(id: Uuid, folderId: Uuid?) {
            events += "folder $id"
            sessions.db[id] = sessions.db.getValue(id).copy(folderId = folderId)
        }

        override suspend fun deleteFolder(id: Uuid) {
            check(sessions.sessions.values.none { it.state.value.folderId == id })
            events += "delete $id"
        }
    })

    private fun insert(): Uuid {
        val row = Conversation.ofId(Uuid.random(), source).copy(folderId = folder.id)
        sessions.db[row.id] = row
        return row.id
    }

    @Test
    fun failedRowStopsTheBatchAfterPreviousFolderWrite() = runTest {
        val first = insert()
        val second = insert()
        val third = insert()
        failAt = second
        val result = runCatching {
            organizer.moveConversationsToAssistant(listOf(first, second, third), Uuid.random())
        }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(
            listOf("read $first", "assistant $first", "clear $first", "resolve", "read $first",
                "folder $first", "read $second", "assistant $second"),
            events,
        )
        assertNull(sessions.sessionOrNull(first))
    }

    @Test
    fun targetFolderIsResolvedOncePerBatchAndDeletionClearsLiveStateFirst() = runTest {
        val a = insert()
        val b = insert()
        val c = insert()
        val target = Uuid.random()
        val other = Uuid.random()
        val active = sessions.getOrCreateSession(a)
        organizer.moveConversationsToAssistant(listOf(a, b), target)
        organizer.moveConversationToAssistant(c, other)
        assertEquals(2, events.count { it == "resolve" })
        assertEquals(target, active.state.value.folderId)
        assertEquals(target, sessions.db.getValue(b).folderId)
        assertEquals(other, sessions.db.getValue(c).folderId)
        organizer.deleteFolder(target, sessions.sessions.values)
        assertNull(active.state.value.folderId)
        assertEquals("delete $target", events.last())
    }
}
