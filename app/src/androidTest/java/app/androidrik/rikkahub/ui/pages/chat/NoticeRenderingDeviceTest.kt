package app.androidrik.rikkahub.ui.pages.chat

import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.withRoleplayStage
import app.androidrik.rikkahub.data.model.toChatAppearance
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.perf.BaselineAsr
import app.androidrik.rikkahub.perf.BaselineTts
import app.androidrik.rikkahub.ui.components.ai.TextInputRow
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.components.message.ChatMessageSlice
import app.androidrik.rikkahub.ui.components.message.LocalRoleplayInnerBubbles
import app.androidrik.rikkahub.ui.context.LocalASRState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalTTSState
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import com.dokar.sonner.rememberToasterState
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Exercise both production renderers with synthetic messages only. */
class NoticeRenderingDeviceTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: SketchTestHostActivity
    private val settings = Settings()
    private val messages = listOf(
        UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Notice("task", "TASK_RESULT"))),
        UIMessage(role = MessageRole.USER, parts = listOf(
            UIMessagePart.Tool("call", "LOCAL_TOOL", "{}"),
            UIMessagePart.ServerTool("remote", "SERVER_TOOL"),
            UIMessagePart.Reasoning("IMPORTED_REASONING"),
        )),
    )
    private val conversation = Conversation(assistantId = Uuid.random(), messageNodes = messages.map { MessageNode.of(it) })

    @Before fun ready() {
        val context = instrumentation.targetContext
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check(runBlocking { (context.applicationContext as RikkaHubApp).awaitBootReady(30_000) })
        // Same explicit launch as SettingsRoundBAcceptanceDeviceTest on MIUI.
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
            "am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
        )).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>().last()
        }
    }

    @After fun close() {
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.finish() }
        rule.waitForIdle()
    }

    private fun setContent(content: @Composable () -> Unit) {
        instrumentation.runOnMainSync { activity.setContent(content = content) }
        rule.waitForIdle()
    }

    private fun assertVisibleRecords() {
        for (label in listOf("TASK_RESULT", "LOCAL_TOOL", "SERVER_TOOL")) {
            rule.onNodeWithText(label, substring = true).assertIsDisplayed()
        }
    }

    private fun showChat(content: @Composable () -> Unit) {
        val navigator = Navigator(mutableListOf())
        setContent {
            CompositionLocalProvider(
                LocalSettings provides settings,
                LocalNavController provides navigator,
                LocalToaster provides rememberToasterState(),
                LocalTTSState provides BaselineTts,
                LocalASRState provides BaselineAsr,
            ) {
                MaterialTheme(content = content)
            }
        }
    }

    @Test fun cancelEditButtonRestoresPendingDraft() {
        val input = ChatInputState()
        input.setMessageText("UNSENT_DRAFT")
        input.addPendingSkill("draft-skill")
        val original = input.toDraft()
        input.editingMessage = Uuid.random()
        input.setContents(listOf(UIMessagePart.Text("HISTORY")))
        showChat {
            TextInputRow(input, emptyList(), onExecuteSlashCommand = {}, onSendMessage = {})
        }
        rule.onNodeWithContentDescription(activity.getString(R.string.cancel_edit)).performClick()
        rule.runOnIdle { assertEquals(original, input.toDraft()) }
        rule.onNodeWithText("UNSENT_DRAFT").assertIsDisplayed()
    }

    @Test fun expandCitationsIgnoresPlaceholdersAndPreservesPercentTitle() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("CITATION_BODY")),
            annotations = listOf(
                UIMessageAnnotation.UrlCitation("", ""),
                UIMessageAnnotation.UrlCitation("C++ 100%", "https://example.invalid/test"),
            ),
        )
        showChat {
            ChatMessage(node = MessageNode.of(message), onFork = {}, onRegenerate = {}, onEdit = {},
                onShare = {}, onDelete = {}, onUpdate = {})
        }
        rule.onNodeWithText(activity.getString(R.string.citations_count, 1)).performClick()
        rule.onNodeWithText("C++ 100%", substring = true).assertIsDisplayed()
    }

    @Test fun longReplyKeepsSeparateBubblesAndOneExpandableCitationList() {
        val display = settings.displaySetting.withRoleplayStage(true)
        val message = UIMessage.assistant("line\n\n".repeat(1400) + "end").copy(
            annotations = listOf(UIMessageAnnotation.UrlCitation("SOURCE_TITLE", "https://example.invalid/page")),
        )
        val node = MessageNode.of(message)
        val input = StaticMessageInput(node.id, message, null, false, "", splitParagraphs = true)
        val document = runBlocking { prepareStaticMessage(input, 1) }
        val rows = buildChatRenderIndex(
            listOf(node), StaticDocuments(listOf(input), mapOf(node.id to document), emptySet()),
            display.toChatAppearance(), false, emptyList(),
        ).rows
        val slices = rows.mapNotNull { it.slice as? ChatMessageSlice.Markdown }
        assertEquals(1401, slices.count { it.first && it.last })
        val tail = rows.filter { it.slice is ChatMessageSlice.Markdown || it.slice is ChatMessageSlice.Citations }
        showChat {
            CompositionLocalProvider(LocalSettings provides settings.copy(displaySetting = display)) {
                Column {
                    for (row in tail.takeLast(3)) {
                        ChatMessage(node = node, slice = row.slice, onFork = {}, onRegenerate = {}, onEdit = {},
                            onShare = {}, onDelete = {}, onUpdate = {})
                    }
                }
            }
        }
        rule.onNodeWithText(activity.getString(R.string.citations_count, 1)).performClick()
        rule.onNodeWithText("SOURCE_TITLE", substring = true).assertIsDisplayed()
    }

    @Test fun immersiveThinkingFollowsTheShowThinkingSetting() {
        val show = mutableStateOf(false)
        val reasoning = UIMessagePart.Reasoning((1..32).joinToString("\n\n") { "thought $it" })
        val node = MessageNode.of(UIMessage.assistant("").copy(parts = listOf(reasoning)))
        showChat {
            val display = settings.displaySetting.withRoleplayStage(true).copy(
                showThinkingContent = show.value, enableGenerationSizeAnimation = false,
            )
            CompositionLocalProvider(
                LocalSettings provides settings.copy(displaySetting = display),
                LocalRoleplayInnerBubbles provides true,
            ) {
                ChatMessage(node = node, loading = true, onFork = {}, onRegenerate = {}, onEdit = {},
                    onShare = {}, onDelete = {}, onUpdate = {})
            }
        }
        val expand = activity.getString(R.string.roleplay_inner_bubbles_expand_more, 10)
        rule.onNodeWithText(expand).assertDoesNotExist()
        rule.runOnIdle { show.value = true }
        rule.onNodeWithText(expand).assertExists()
    }

    @Test fun chatShowsNoticeAndImportedSteps() {
        showChat {
            Column {
                conversation.messageNodes.forEach { node ->
                    ChatMessage(node = node, onFork = {}, onRegenerate = {}, onEdit = {},
                        onShare = {}, onDelete = {}, onUpdate = {})
                }
            }
        }
        assertVisibleRecords()
        rule.onNodeWithText("IMPORTED_REASONING").assertIsDisplayed()
    }

    @Test fun imageExportKeepsNoticeAndRespectsReasoningVisibility() {
        val expanded = mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                ExportedChatImage(emptyMap(), conversation, messages, displayConfig = settings.exportDisplayConfig,
                    options = ImageExportOptions(expandReasoning = expanded.value))
            }
        }
        assertVisibleRecords()
        rule.onNodeWithText("IMPORTED_REASONING").assertDoesNotExist()
        rule.runOnIdle { expanded.value = true }
        assertVisibleRecords()
        rule.onNodeWithText("IMPORTED_REASONING").assertIsDisplayed()
    }
}
