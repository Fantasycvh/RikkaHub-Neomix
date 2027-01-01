package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.util.HttpException
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.repository.GenerationFailureStore
import app.androidrik.rikkahub.service.ConversationSession
import app.androidrik.rikkahub.service.GenerationFailureAttempt
import app.androidrik.rikkahub.service.matches
import app.androidrik.rikkahub.ui.components.ui.ErrorCardsDisplay
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.Navigator
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GenerationFailureCardDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test fun reopenedFailureStaysVisibleUntilDismissedAndRetryUsesOriginalAttempt() {
        val context = rule.activity
        val dir = File(context.noBackupFilesDir, "test-failure-${Uuid.random()}").apply { mkdirs() }
        val input = MessageNode.of(UIMessage.user("synthetic input"))
        val chat = Conversation(assistantId = Uuid.random(), messageNodes = listOf(input), activeLeafNodeId = input.id)
        val initial = runBlocking {
            val session = ConversationSession(chat.id, chat, scope = this, onIdle = {})
            val writer = GenerationFailureStore(dir)
            val attempt = requireNotNull(GenerationFailureAttempt.begin(writer, session))
            assertTrue(attempt.failure(HttpException("synthetic private response", 429)))
            writer.observe(chat.id).first().single()
        }
        val reader = GenerationFailureStore(dir)
        val text = context.getString(R.string.chat_failure_http, 429)
        var clicked: Uuid? = null
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNavController provides remember { Navigator(mutableListOf()) }) {
                    val scope = rememberCoroutineScope()
                    val records by remember { reader.observe(chat.id) }.collectAsState(emptyList())
                    ErrorCardsDisplay(
                        errors = records.filter { it.matches(chat) }.map { record ->
                            record.toFailureCard(context, idle = true) { clicked = it.attemptId }
                        },
                        onDismissError = { id -> scope.launch { reader.dismiss(chat.id, id) } },
                        onClearAllErrors = { error("only one error expected") },
                    )
                }
            }
        }
        rule.waitUntil(5_000) { reader.isCurrent(initial) }
        rule.mainClock.advanceTimeBy(6_000)
        rule.onNodeWithText(text).assertIsDisplayed()
        rule.onNodeWithText("synthetic private response").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.chat_failure_retry)).performClick()
        rule.runOnIdle { assertEquals(initial.attemptId, clicked) }
        rule.onNodeWithContentDescription(context.getString(R.string.chat_page_dismiss_error)).performClick()
        rule.waitUntil(5_000) { !reader.isCurrent(initial) }
        rule.waitForIdle()
        rule.onNodeWithText(text).assertDoesNotExist()
        runBlocking { assertTrue(GenerationFailureStore(dir).observe(chat.id).first().isEmpty()) }
        dir.delete()
    }
}
