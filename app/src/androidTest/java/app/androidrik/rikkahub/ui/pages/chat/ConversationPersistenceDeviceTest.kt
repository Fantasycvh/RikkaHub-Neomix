package app.androidrik.rikkahub.ui.pages.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.repository.ConversationRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ConversationPersistenceDeviceTest {
    @Test fun goalAndUnicodeSurviveCheckpointFinalSaveAndColumnUpdates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val repo = GlobalContext.get().get<ConversationRepository>()
        val empty = Conversation(assistantId = Uuid.random(), messageNodes = emptyList(), goal = "start")
        try {
            repo.updateConversationGoal(empty)
            assertEquals("start", repo.getConversationById(empty.id)?.goal)
            val node = MessageNode(messages = listOf(UIMessage.assistant("👜n x\uD83DZ")))
            val current = empty.copy(messageNodes = listOf(node), activeLeafNodeId = node.id)
            repo.checkpointGeneratingNode(current, node.id)
            repo.updateConversation(current)
            repo.updateConversationGoal(empty.copy(goal = "next"))
            repo.updateChatSuggestions(empty.id, listOf("next\uD83D"))
            repo.updateConversationUpstreamConfig(empty.id, UpstreamConversationConfig(enabledSkills = setOf("skill\uD83D")))
            val stored = requireNotNull(repo.getConversationById(empty.id))
            assertEquals("next", stored.goal)
            assertEquals("👜n x�Z", (stored.messageNodes.single().messages.single().parts.single() as UIMessagePart.Text).text)
            assertEquals(listOf("next�"), stored.chatSuggestions)
            assertEquals(setOf("skill�"), stored.upstreamConfig?.enabledSkills)
        } finally {
            repo.deleteConversation(empty, deleteFiles = false)
        }
    }
}
