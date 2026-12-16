package app.androidrik.rikkahub.service

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.draft.ChatDraft
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.repository.ConversationRepository
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** design-chatservice-session-stop-2026-12-17 P22–P23 · 生产装配、Room 与隔离文件目录。 */
@RunWith(AndroidJUnit4::class)
class ChatSessionLifecycleDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()

    @Before
    fun requireIsolatedProfile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        withTimeout(30_000) { koin.get<SettingsStore>().awaitLoaded() }
        Unit
    }

    @Test
    fun storeFirstPlaceholderHydratesAndPendingApprovalSurvivesQuickReopen() = runBlocking {
        val sessions = koin.get<ChatSessionStore>()
        assertSame(sessions, koin.get<ChatSessionReadAccess>())
        val id = Uuid.random()
        assertNull(sessions.sessionOrNull(id))
        val service = koin.get<ChatService>()
        val repo = koin.get<ConversationRepository>()
        val assistant = koin.get<SettingsStore>().settingsFlow.value.getCurrentAssistant()
        val pending = UIMessagePart.Tool("id", "name", "{}", approvalState = ToolApprovalState.Pending)
        val message = UIMessage.assistant("").copy(parts = listOf(pending))
        val stored = Conversation.ofId(id, assistant.id, listOf(MessageNode.of(message)))
        repo.insertConversation(stored)
        try {
            withTimeout(20_000) {
                val snapshot = sessions.allSessions()
                assertTrue(sessions.currentConversation(id).messageNodes.isEmpty())
                val original = sessions.getOrCreateSession(id)
                assertSame(original.state, service.getConversationFlow(id))
                assertFalse(snapshot.any { it.id == id })
                service.addConversationReference(id)
                try {
                    assertTrue(withContext(Dispatchers.Main) { service.ensureConversationLoaded(id) })
                    assertEquals(assistant.id, original.state.value.assistantId)
                    assertEquals(message.id, original.state.value.currentMessages.single().id)
                    assertNull(original.getJob())
                    assertTrue(id in service.getFloatingConversationIds().first())
                } finally {
                    service.removeConversationReference(id)
                }
                service.addConversationReference(id)
                try {
                    assertSame(original, sessions.sessionOrNull(id))
                } finally {
                    service.removeConversationReference(id)
                }
                while (sessions.sessionOrNull(id) != null) delay(50)
                assertFalse(id in service.getFloatingConversationIds().first())
                assertTrue(withContext(Dispatchers.Main) { service.ensureConversationLoaded(id) })
                assertNotSame(original, sessions.sessionOrNull(id))
                assertEquals(message.id, sessions.currentConversation(id).currentMessages.single().id)
            }
        } finally {
            sessions.removeSession(id)
            repo.deleteConversation(stored)
        }
    }

    @Test
    fun serviceFirstStreamingSkipsCleanupAndNormalUpdateProtectsDraftFiles() = runBlocking {
        val service = koin.get<ChatService>()
        val sessions = koin.get<ChatSessionStore>()
        val drafts = koin.get<ChatDraftStore>()
        val id = Uuid.random()
        val dir = File(koin.get<FilesManager>().getFilesDir(), "upload").apply { mkdirs() }
        val file = File(dir, "session-$id.png")
        val image = UIMessagePart.Image(file.toUri().toString())
        val message = UIMessage.user("image").copy(parts = listOf(image))
        val empty = sessions.currentConversation(id)
        val attached = empty.copy(messageNodes = listOf(MessageNode.of(message)))
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            sessions.putConversation(id, attached)
            assertSame(attached, service.getConversationFlow(id).value)
            sessions.putStreamingConversation(id, empty)
            assertSame(empty, service.getConversationFlow(id).value)
            assertTrue(file.exists())
            drafts.save(id, ChatDraft(attachments = listOf(image)), immediate = true)
            sessions.putConversation(id, attached)
            sessions.putConversation(id, empty)
            assertTrue(file.exists())
            drafts.remove(id)
            sessions.putConversation(id, attached)
            sessions.putConversation(id, empty)
            assertFalse(file.exists())
        } finally {
            drafts.remove(id)
            sessions.removeSession(id)
            file.delete()
        }
        Unit
    }

    @Test
    fun emptyNewConversationRequiresForceAndWindowSavePreservesUnloadedPrefix() = runBlocking {
        val service = koin.get<ChatService>()
        val sessions = koin.get<ChatSessionStore>()
        val repo = koin.get<ConversationRepository>()
        val id = Uuid.random()
        val empty = sessions.currentConversation(id)
        try {
            service.saveConversation(id, empty)
            assertFalse(repo.existsConversationById(id))
            service.saveConversation(id, empty, force = true)
            assertTrue(repo.existsConversationById(id))
            val prefix = MessageNode.of(UIMessage.user("prefix"))
            val last = MessageNode.of(UIMessage.assistant("tail"))
            val full = empty.copy(messageNodes = listOf(prefix, last))
            service.saveConversation(id, full)
            val window = full.copy(messageNodes = listOf(last))
            sessions.putConversation(id, window)
            service.saveConversation(id, window.copy(title = "window"))
            assertEquals(setOf(prefix.id, last.id), repo.getConversationById(id)!!.messageNodes.map { it.id }.toSet())
        } finally {
            sessions.removeSession(id)
            repo.deleteConversation(empty)
        }
    }
}
