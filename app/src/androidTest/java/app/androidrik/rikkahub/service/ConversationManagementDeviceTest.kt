package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.ai.anchorIdsOf
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.FolderRepository
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** P15–P16 · design-chatservice-business-boundaries-2026-12-16. Exercise the public facade with Room. */
@RunWith(AndroidJUnit4::class)
class ConversationManagementDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()
    private val chat get() = koin.get<ChatService>()
    private val repo get() = koin.get<ConversationRepository>()
    private val folders get() = koin.get<FolderRepository>()
    private val sessions get() = koin.get<ChatSessionStore>()
    private val source = Assistant(name = "P15 source", useGlobalMemory = true)
    private val target = Assistant(name = "P15 target")
    private val files = Assistant(name = "P16 files", memoryMode = MemoryMode.FILES)
    private val created = mutableListOf<Conversation>()

    private fun isolatedTest(block: suspend () -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        val organizer = koin.get<ConversationOrganizer>()
        val anchors = koin.get<ConversationAnchorManager>()
        assertSame(chat, koin.get<ChatService>())
        assertSame(organizer, koin.get<ConversationOrganizer>())
        assertSame(anchors, koin.get<ConversationAnchorManager>())
        val store = koin.get<SettingsStore>()
        // Application boot can finish before SettingsStore has replaced its initial placeholder.
        withTimeout(30_000) { store.awaitLoaded() }
        val fixtures = listOf(source, target, files)
        val ids = fixtures.map { it.id }
        try {
            store.update { it.copy(assistants = it.assistants + fixtures) }
            withTimeout(30_000) {
                store.settingsFlow.first { settings -> settings.assistants.map { it.id }.containsAll(ids) }
                block()
            }
        } finally {
            created.forEach {
                sessions.removeSession(it.id)
                repo.deleteConversation(it)
            }
            ids.forEach { id ->
                folders.getFoldersOfAssistant(id).first().forEach { folders.deleteFolder(it.id) }
            }
            koin.get<AppDatabase>().memoryDao().deleteMemoriesOfAssistant(target.id.toString())
            koin.get<MemoryFileRepository>().deleteStore(files.id.toString())
            store.update { settings -> settings.copy(assistants = settings.assistants.filterNot { it.id in ids }) }
        }
    }

    private suspend fun insert(assistant: Assistant, folder: Uuid? = null, group: Boolean = false): Uuid {
        val conversation = Conversation(
            assistantId = assistant.id, messageNodes = emptyList(), folderId = folder,
            frozenAnchors = "old", frozenFileAnchors = "old:files",
            upstreamConfig = if (group) UpstreamConversationConfig(
                groupChat = GroupChatConfig(listOf(source, target).map { GroupChatMember(it.id, it.name) }),
            ) else null,
        )
        created += conversation
        repo.insertConversation(conversation)
        return conversation.id
    }

    private suspend fun load(id: Uuid) = withContext(Dispatchers.Main) {
        assertTrue(chat.ensureConversationLoaded(id))
        sessions.currentConversation(id)
    }

    private suspend fun stored(id: Uuid) = requireNotNull(repo.getConversationById(id))

    @Test
    fun moveBatchPreservesFolderNameSkipsInvalidRowsAndClearsBothAnchors() = isolatedTest {
        val from = folders.createFolder(source.id, "shared")
        val to = folders.createFolder(target.id, "shared")
        val active = insert(source, from.id)
        val inactive = insert(source, from.id)
        val group = insert(source, group = true)
        val unchanged = insert(target)
        assertEquals(source.id, load(active).assistantId)
        val ids = listOf(active, Uuid.random(), inactive, group, unchanged)
        assertEquals(AssistantMoveResult(0, ids.size), chat.moveConversationsToAssistant(ids, Uuid.random()))
        assertEquals(AssistantMoveResult(2, 3), chat.moveConversationsToAssistant(ids, target.id))
        assertNull(sessions.sessionOrNull(inactive))
        for (row in listOf(sessions.currentConversation(active), stored(active), stored(inactive))) {
            assertEquals(target.id, row.assistantId)
            assertEquals(to.id, row.folderId)
            assertNull(row.frozenAnchors)
            assertNull(row.frozenFileAnchors)
        }
        assertEquals(source.id, stored(group).assistantId)
        assertEquals("old", stored(unchanged).frozenAnchors)
        assertTrue(runCatching { chat.moveConversationToFolder(group, to.id) }.exceptionOrNull() is IllegalArgumentException)
        assertFalse(chat.hasGeneratingConversationInFolder(to.id))
        chat.deleteFolder(to.id)
        assertNull(sessions.currentConversation(active).folderId)
        assertNull(stored(inactive).folderId)
        sessions.removeSession(active)
        assertNull(load(active).folderId)
    }

    @Test
    fun manualRefreshUpdatesLoadedAndUnloadedRowsWithoutCrossingStores() = isolatedTest {
        val active = insert(source)
        val inactive = insert(target)
        val other = insert(source)
        val group = insert(source, group = true)
        load(active)
        load(other)
        load(group)
        chat.moveConversationToAssistant(active, target.id)
        assertEquals(0, chat.freezeAnchorsForConversation(active, target.id))
        assertEquals("", stored(active).frozenAnchors)
        val publicId = Uuid.random().toString().take(8)
        koin.get<AppDatabase>().memoryDao().insertMemory(
            MemoryEntity(assistantId = target.id.toString(), content = "fixture", publicId = publicId, isAnchor = true)
        )
        assertEquals(0, chat.freezeAnchorsForConversation(group, target.id))
        assertEquals("old", stored(group).frozenAnchors)
        assertEquals(2, chat.refreshFrozenAnchorsForAssistant(target.id))
        assertEquals(publicId, sessions.currentConversation(active).frozenAnchors)
        assertEquals(publicId, stored(active).frozenAnchors)
        assertEquals(publicId, stored(inactive).frozenAnchors)
        assertEquals("old:files", stored(inactive).frozenFileAnchors)
        assertNull(sessions.sessionOrNull(inactive))
        assertEquals("old", sessions.currentConversation(other).frozenAnchors)
        val global = anchorIdsOf(koin.get<MemoryRepository>().getGlobalMemories())
        assertEquals(global.size, chat.freezeAnchorsForConversation(other, source.id))
        assertEquals(global.joinToString(","), stored(other).frozenAnchors)

        val fileId = insert(files)
        val second = insert(files)
        load(fileId)
        val store = files.id.toString()
        assertEquals(0, chat.freezeAnchorsForConversation(fileId, files.id))
        assertEquals("$store:", stored(fileId).frozenFileAnchors)
        val file = koin.get<MemoryFileRepository>().writeFile(store, "/test.md", null, pin = true) { "fixture" }
        val snapshot = "$store:${requireNotNull(file.anchorId)}"
        assertEquals(1, chat.freezeAnchorsForConversation(fileId, files.id))
        assertEquals(snapshot, stored(fileId).frozenFileAnchors)
        assertEquals(2, chat.refreshFrozenAnchorsForAssistant(files.id))
        assertEquals(snapshot, sessions.currentConversation(fileId).frozenFileAnchors)
        assertEquals(snapshot, stored(second).frozenFileAnchors)
        assertEquals("old", stored(second).frozenAnchors)
    }
}
