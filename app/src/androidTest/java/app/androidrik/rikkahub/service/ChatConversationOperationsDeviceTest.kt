package app.androidrik.rikkahub.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import java.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.junit.Test

/** P17–P19 · design-chatservice-business-boundaries-2026-12-16. Exercise the original ChatService API. */
@RunWith(AndroidJUnit4::class)
class ChatConversationOperationsDeviceTest {
    private val koin get() = org.koin.core.context.GlobalContext.get()
    private val repo get() = koin.get<ConversationRepository>()
    private val chat get() = koin.get<ChatService>()
    private val sessions get() = koin.get<ChatSessionStore>()

    private fun isolated(row: Conversation, test: suspend (Uuid) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(timeoutMs = 30_000))
        withTimeout(30_000) { koin.get<SettingsStore>().awaitLoaded() }
        repo.insertConversation(row)
        try {
            withTimeout(30_000) { test(row.id) }
        } finally {
            sessions.removeSession(row.id)
            repo.deleteConversation(row)
        }
    }

    private suspend fun load(id: Uuid) = withContext(Dispatchers.Main) {
        assertTrue(chat.ensureConversationLoaded(id))
        sessions.currentConversation(id)
    }

    private suspend fun stored(id: Uuid) = requireNotNull(repo.getConversationById(id))

    @Test
    fun fieldWritesKeepLiveNodesOutOfRoomAndPreserveUnrelatedMetadata() = isolated(
        Conversation(assistantId = Uuid.random(), messageNodes = emptyList(), upstreamConfig = UpstreamConversationConfig())
    ) { id ->
        chat.setConversationTitle(id, "unloaded")
        assertNull(sessions.sessionOrNull(id))
        assertEquals("unloaded", load(id).title)
        val node = MessageNode(messages = listOf(UIMessage.assistant("streaming")))
        chat.updateConversationState(id) { it.copy(messageNodes = listOf(node)) }
        val modes = setOf(Uuid.random())
        val books = setOf(Uuid.random())
        val display = ExportDisplayConfig(customTemplate = "fixture")
        val overrides = mapOf("fixture" to display)
        chat.setConversationTitle(id, "title")
        chat.togglePinStatus(id)
        chat.setConversationInjections(id, modes, books)
        chat.setConversationWorkspaceCwd(id, "workspace")
        chat.updateConversationUpstreamConfig(id) { it.copy(enableWebSearch = true) }
        chat.setConversationGoal(id, "goal")
        chat.setConversationMemoryDisabled(id, true)
        chat.setConversationHidden(id, true)
        chat.setConversationExportDisplayConfig(id, display)
        chat.setConversationExportDisplayOverrides(id, overrides)
        chat.setConversationSystemPrompt(id, "   ")
        val current = sessions.currentConversation(id)
        val saved = stored(id)
        for (row in listOf(current, saved)) {
            assertEquals("title", row.title)
            assertTrue(row.isPinned)
            assertEquals(modes, row.modeInjectionIds)
            assertEquals(books, row.lorebookIds)
            assertEquals("workspace", row.workspaceCwd)
            assertEquals(true, row.upstreamConfig?.enableWebSearch)
            assertEquals("goal", row.goal)
            assertTrue(row.memoryDisabled)
            assertTrue(row.hidden)
            assertEquals(display, row.exportDisplayConfig)
            assertEquals(overrides, row.exportDisplayOverrides)
            assertNull(row.customSystemPrompt)
        }
        assertEquals(node.id, current.messageNodes.single().id)
        assertTrue(saved.messageNodes.isEmpty())
    }

    @Test
    fun groupWithDisabledMemoryCannotEnableItThroughConversationSetting() = isolated(
        Conversation(
            assistantId = Uuid.random(), messageNodes = emptyList(), memoryDisabled = true,
            upstreamConfig = UpstreamConversationConfig(
                groupChat = GroupChatConfig(listOf(GroupChatMember(Uuid.random(), "a"), GroupChatMember(Uuid.random(), "b"))),
            ),
        )
    ) { id ->
        val settings = koin.get<SettingsStore>()
        val selected = settings.settingsFlowRaw.first().assistantId
        withContext(Dispatchers.Main) { chat.initializeConversation(id) }
        assertEquals(selected, settings.settingsFlowRaw.first().assistantId)
        assertEquals(stored(id).assistantId, sessions.currentConversation(id).assistantId)
        chat.setConversationMemoryDisabled(id, false)
        assertTrue(sessions.currentConversation(id).memoryDisabled)
        assertTrue(stored(id).memoryDisabled)
    }

    @Test
    fun clearingTranslationOnlyTouchesTheRequestedCandidateInMemory() {
        val selected = UIMessage.assistant("selected").copy(translation = "keep")
        val alternative = UIMessage.assistant("alternative").copy(translation = "clear")
        val node = MessageNode(messages = listOf(selected, alternative), selectIndex = 0)
        isolated(Conversation(assistantId = Uuid.random(), messageNodes = listOf(node))) { id ->
            load(id)
            chat.clearTranslationField(id, alternative.id)
            val live = sessions.currentConversation(id).messageNodes.single()
            assertEquals(0, live.selectIndex)
            assertEquals("keep", live.messages.first().translation)
            assertNull(live.messages.last().translation)
            assertEquals("clear", stored(id).messageNodes.single().messages.last().translation)
        }
    }

    @Test
    fun sparseHistoryPagesInPathOrderWithoutReplacingLiveContent() {
        val nodes = mutableListOf<MessageNode>()
        repeat(5) { index ->
            nodes += MessageNode(parentId = nodes.lastOrNull()?.id, messages = listOf(UIMessage.user("row $index")))
        }
        isolated(Conversation(assistantId = Uuid.random(), messageNodes = nodes, activeLeafNodeId = nodes.last().id)) { id ->
            repo.addCompressionCheckpoint(
                CompressionSummary(
                    conversationId = id, content = "summary", messageCount = 3,
                    boundaryNodeId = nodes[2].id.toString(), createdAt = Instant.now(),
                )
            )
            val missing = Uuid.random()
            assertFalse(withContext(Dispatchers.Main) { chat.ensureConversationLoaded(missing) })
            assertNull(sessions.sessionOrNull(missing))
            val ids = nodes.map { it.id }
            assertEquals(ids.drop(3), load(id).messageNodes.map { it.id })
            chat.updateConversationState(id) { it.copy(title = "live") }
            chat.loadEarlierMessages(id, limit = 1)
            assertEquals(ids.drop(2), sessions.currentConversation(id).messageNodes.map { it.id })
            chat.hydrateNodes(id, listOf(ids[3], ids[0], ids[0]))
            val partial = sessions.currentConversation(id)
            assertEquals(ids.filterIndexed { i, _ -> i != 1 }, partial.messageNodes.map { it.id })
            assertEquals("live", partial.title)
            assertEquals(5, chat.loadNodeTreeInfo(id).size)
            chat.hydrateAll(id)
            assertFalse(sessions.currentConversation(id).isSparse)
            assertEquals(ids, sessions.currentConversation(id).messageNodes.map { it.id })
        }
    }
}
