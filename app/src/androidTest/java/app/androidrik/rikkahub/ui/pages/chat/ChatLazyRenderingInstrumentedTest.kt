package app.androidrik.rikkahub.ui.pages.chat

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.Room
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.FilesRepository
import app.androidrik.rikkahub.perf.BaselineAsr
import app.androidrik.rikkahub.perf.BaselineTts
import app.androidrik.rikkahub.ui.components.message.*
import app.androidrik.rikkahub.ui.components.richtext.SelectableContent
import app.androidrik.rikkahub.ui.components.richtext.SharedSelectableContent
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.utils.SoundEffectPlayer
import com.dokar.sonner.rememberToasterState
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.rerere.bettertext.text.BetterText
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.uuid.Uuid

/** Isolated baseline runner, real production list and real pointer/clipboard operations. */
@RunWith(AndroidJUnit4::class)
class ChatLazyRenderingInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }
    private val scope = AppScope()
    private val settingsScope = AppScope()
    private lateinit var database: AppDatabase
    private lateinit var sound: SoundEffectPlayer
    private val assistant = Assistant()
    private val settings = mutableStateOf(Settings(assistantId = assistant.id, assistants = listOf(assistant)))
    private val conversation = mutableStateOf(Conversation.ofId(Uuid.random(), assistant.id, emptyList()))
    private val controller = ChatListScrollController()
    private val loading = mutableStateOf(false)
    private val state = LazyListState()
    private val toolbar = CapturingToolbar()
    private val clipboardBackend = CapturingClipboard()
    private val text = (0..249).joinToString("\n\n") { "paragraph_$it alpha beta gamma " + "正文与段落。".repeat(18) }

    @Before fun dependencies() {
        check(context.applicationContext.javaClass == Application::class.java)
        // This OEM can launch ActivityScenario behind the previously focused task. Semantics still
        // work there, but Android correctly denies clipboard reads. Bring the existing test task
        // forward without clearing data or recreating the activity, then verify actual focus.
        val automation = InstrumentationRegistry.getInstrumentation().getUiAutomation(android.app.UiAutomation.FLAG_DONT_USE_ACCESSIBILITY)
        automation.executeShellCommand("am start --activity-reorder-to-front --activity-single-top -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")
            .use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() } }
        val activity = compose.activity
        compose.waitUntil(10_000) { activity.window.decorView.hasWindowFocus() }
        val files = File(context.cacheDir, "p3-list-${Uuid.random()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(context) { override fun getFilesDir() = files }
        settingsScope.cancel()
        val store = SettingsStore(isolated, settingsScope, File(files, "settings.preferences_pb"))
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val manager = FilesManager(isolated, FilesRepository(database.managedFileDao()), scope, store)
        sound = SoundEffectPlayer(context)
        org.koin.core.context.startKoin { modules(org.koin.dsl.module { single { manager }; single { sound }; single { store } }) }
    }
    @After fun close() {
        org.koin.core.context.stopKoin()
        scope.cancel(); settingsScope.cancel()
        if (::sound.isInitialized) sound.release()
        if (::database.isInitialized) database.close()
    }

    private fun mountList(nodes: List<MessageNode>, restoration: StateRestorationTester? = null, internalController: Boolean = false,
        initiallyLoading: Boolean = false, expectSplit: Boolean = true,
        previewMode: State<Boolean>? = null, onJump: (MessageNode) -> Unit = {}) {
        conversation.value = Conversation.ofId(conversation.value.id, assistant.id, nodes)
        loading.value = initiallyLoading
        val content: @Composable () -> Unit = {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides settings.value,
                    LocalNavController provides Navigator(mutableListOf()), LocalToaster provides rememberToasterState(),
                    LocalTTSState provides BaselineTts, LocalASRState provides BaselineAsr, LocalTextToolbar provides toolbar,
                    LocalClipboard provides clipboardBackend) {
                    ChatList(PaddingValues(), conversation.value, state, loading = loading.value,
                        previewMode = previewMode?.value == true, onJumpToMessage = onJump,
                        settings = settings.value, hazeState = remember { HazeState() }, glassHazeState = remember { HazeState() },
                        onUpdateMessage = { updated ->
                            val current = conversation.value
                            conversation.value = current.copy(messageNodes = current.messageNodes.map { node ->
                                if (node.id == updated.id) updated else node
                            })
                        },
                        scrollController = if (internalController) null else controller)
                }
            }
        }
        if (restoration == null) compose.setContent(content) else restoration.setContent(content)
        if (expectSplit) compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > 20 }
        compose.waitForIdle()
    }
    private fun scroll(index: Int, offset: Int = 0) {
        compose.runOnIdle { scope.launch { state.scrollToItem(index, offset) } }
        compose.waitForIdle()
    }
    private fun rows() = compose.onAllNodes(SemanticsMatcher("chat rows") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("chat_row:") == true
    }, useUnmergedTree = true).fetchSemanticsNodes()
    private fun visible(marker: String) = compose.onAllNodesWithText(marker, substring = true)
        .fetchSemanticsNodes().isNotEmpty()
    private fun clipboard(): String? {
        return clipboardBackend.entry?.clipData?.getItemAt(0)?.text?.toString()
    }
    private fun awaitClipboard(expected: String) {
        try { compose.waitUntil(5_000) { clipboard() == expected } }
        catch (e: Throwable) {
            val actual = clipboard()
            val activity = compose.activity
            val diagnostic = "focus=${activity.window.decorView.hasWindowFocus()}"
            throw AssertionError("clipboard expected length=${expected.length}, actual length=${actual?.length}; $diagnostic", e)
        }
    }

    /** design-longfile-architecture-2026-12-13 P3 · ui/pages/chat/ChatList.kt */
    @Test fun previewSearchUsesFullTextAndJumpsByCheckpointOrigin() {
        val imported = UIMessage.assistant("<compressed-summary>imported_marker</compressed-summary>")
            .copy(isContextCheckpoint = true).toMessageNode()
        val boundary = UIMessage.user("boundary").toMessageNode().copy(parentId = imported.id)
        val target = UIMessage.assistant("x".repeat(400) + "DeepMatch").toMessageNode().copy(parentId = boundary.id)
        val nodes = mutableListOf(imported, boundary, target)
        repeat(50) { nodes += UIMessage.user("tail_$it").toMessageNode().copy(parentId = nodes.last().id) }
        val preview = mutableStateOf(true)
        val jumps = mutableListOf<Uuid>()
        mountList(nodes, expectSplit = false, previewMode = preview, onJump = { jumps += it.id })
        val summary = CompressionSummary(conversationId = conversation.value.id, content = "native_marker",
            messageCount = 2, boundaryNodeId = boundary.id.toString())
        compose.runOnIdle { conversation.value = conversation.value.copy(compressionSummaries = listOf(summary)) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        val search = compose.onNode(hasSetTextAction())
        search.performClick()
        search.performTextInput("deep")
        search.performTextInput("match")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("...DeepMatch").fetchSemanticsNodes().isNotEmpty()
        }
        search.assertIsFocused().assertTextContains("deepmatch")
        compose.onNodeWithText("...DeepMatch").performClick()
        search.performTextReplacement("native")
        compose.onNodeWithText("native_marker").performClick()
        search.performTextReplacement("imported")
        compose.onNodeWithText("imported_marker").performClick()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("boundary").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(target.id, target.id, imported.id), jumps)
            conversation.value = conversation.value.copy(compressionSummaries = listOf(
                summary.copy(boundaryNodeId = Uuid.random().toString())
            ))
        }
        compose.onNodeWithText("native_marker").assertDoesNotExist()
        compose.runOnIdle { preview.value = false }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { preview.value = true }
        compose.onNodeWithText("imported_marker").assertIsDisplayed()
    }

    @Test fun staticListVirtualizesKeepsReadingAnchorAndJumpsByMessage() {
        val first = UIMessage.user("first_marker").toMessageNode()
        val long = UIMessage.assistant(text).toMessageNode()
        val last = UIMessage.user("last_marker").toMessageNode()
        mountList(listOf(first, long, last))
        assertTrue(rows().size < 30)
        scroll(10)
        val key = state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key
        val offset = state.firstVisibleItemScrollOffset
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes =
            listOf(UIMessage.user("inserted").toMessageNode()) + conversation.value.messageNodes) }
        compose.waitForIdle()
        assertEquals(key, state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key)
        assertEquals(offset, state.firstVisibleItemScrollOffset)
        compose.runOnIdle { settings.value = settings.value.copy(displaySetting = settings.value.displaySetting.copy(fontSizeRatio = 1.1f)) }
        compose.waitForIdle()
        assertEquals(key, state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key)
        compose.runOnIdle { controller.scrollToMessage(last.currentMessage.id) }
        compose.waitUntil(10_000) { state.layoutInfo.visibleItemsInfo.any { it.key.toString() == last.id.toString() } }
        compose.onNodeWithText("last_marker").assertExists()
        compose.runOnIdle { controller.scrollToMessage(first.id) }
        compose.waitUntil(10_000) { state.layoutInfo.visibleItemsInfo.any { it.key.toString() == first.id.toString() } }
        compose.onNodeWithText("first_marker").assertExists()
    }

    @Test fun savedLogicalAnchorSurvivesAsyncDocumentPreparationOnRecreation() {
        val restoration = StateRestorationTester(compose)
        val node = UIMessage.assistant(text).toMessageNode()
        mountList(listOf(node, UIMessage.assistant("background output").toMessageNode()), restoration,
            internalController = true, initiallyLoading = true)
        scroll(10, 29)
        val key = state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key
        val offset = state.firstVisibleItemScrollOffset
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > 20 &&
            state.layoutInfo.visibleItemsInfo.any { it.index == state.firstVisibleItemIndex && it.key == key } }
        compose.waitForIdle()
        assertEquals(offset, state.firstVisibleItemScrollOffset)
    }

    @Test fun unevenStreamDisplaysIntermediateTextAndFlushesOnStop() {
        checkPacedBurst(firstPacket = false)
    }

    @Test fun firstAssistantPacketIsPacedAfterWaitingForReply() {
        checkPacedBurst(firstPacket = true)
    }

    @Test fun naturalFinishShowsAnIntermediateFrameBeforeTheCompleteTail() {
        val node = UIMessage.assistant("opening").toMessageNode()
        mountList(listOf(node), initiallyLoading = true, expectSplit = false)
        compose.waitUntil(10_000) { visible("opening") }
        val text = "opening middle " + "平滑收尾".repeat(42) + " complete"
        val message = node.currentMessage.copy(
            parts = listOf(UIMessagePart.Text(text)),
            finishedAt = node.currentMessage.createdAt, finishReason = "stop",
        )
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread {
                conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(message))))
                loading.value = false
            }
            compose.mainClock.advanceTimeBy(112)
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                visible("middle")
            }
            assertFalse("finish skipped directly to full text", visible("complete"))
            assertEquals(text, conversation.value.messageNodes.single().currentMessage.toText())
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitUntil(10_000) { visible("complete") }
    }

    @Test fun streamingMarkdownKeepsPartialMarkersOutOfTheVisibleReply() {
        val node = UIMessage.assistant("Intro").toMessageNode()
        mountList(listOf(node), initiallyLoading = true, expectSplit = false)
        fun show(text: String, marker: String) {
            compose.runOnIdle {
                val message = node.currentMessage.copy(parts = listOf(UIMessagePart.Text(text)))
                conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(message))))
            }
            compose.mainClock.advanceTimeBy(480)
            compose.waitUntil(10_000) { visible(marker) }
            compose.waitForIdle()
        }
        val header = "Intro\n\nLeft | Right\n--- |"
        show(header, "Right")
        assertFalse(visible("--- |"))
        val equation = header + " :---:\nA | B\n\nBeforeEquation\n\n\$\$\nx = 1\n+ 2"
        show(equation, "BeforeEquation")
        assertFalse(visible("x = 1"))
        val code = equation + "\n\$\$\n\n```text\nval answer = 42\n``"
        show(code, "val answer")
        assertFalse(visible("``"))
        show(code + "`\n\nAfterFence", "AfterFence")
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        assertTrue(visible("AfterFence"))
    }

    private fun checkPacedBurst(firstPacket: Boolean) {
        val question = UIMessage.user("question").toMessageNode()
        val node = UIMessage.assistant("start ").toMessageNode().copy(parentId = question.id)
        val initial = if (firstPacket) listOf(question) else listOf(question, node)
        mountList(initial, initiallyLoading = true, expectSplit = false)
        fun append(text: String) = compose.runOnUiThread {
            val message = node.currentMessage.copy(parts = listOf(UIMessagePart.Text(text)))
            conversation.value = conversation.value.copy(messageNodes = listOf(question, node.copy(messages = listOf(message))))
        }

        compose.waitUntil(10_000) { visible(if (firstPacket) "question" else "start") }
        val burst = "start middle " + "一段文字".repeat(36) + " tail"
        compose.mainClock.autoAdvance = false
        try {
            append(burst)
            // Drive Compose time, not wall time. The background Markdown parser may finish between frames.
            compose.mainClock.advanceTimeBy(144)
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                visible("middle")
            }
            assertFalse("the burst was shown in one step", visible("tail"))
            assertEquals(burst, conversation.value.messageNodes.last().currentMessage.toText())
            append(burst + " stopped")
            compose.runOnUiThread { loading.value = false }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitUntil(10_000) { visible("stopped") }
        assertTrue(visible("tail"))
    }

    @Test fun streamingReplyKeepsItsPrefixAndReadingAnchorThroughCompletion() {
        val node = UIMessage.assistant(text).toMessageNode()
        mountList(listOf(node), initiallyLoading = true)
        compose.runOnIdle { controller.scrollToMessage(node.id) }
        compose.waitUntil(10_000) { controller.request == null && state.firstVisibleItemIndex == 0 }
        compose.waitForIdle()
        scroll(10, 29)
        val key = state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key
        val offset = state.firstVisibleItemScrollOffset
        val appended = text + "\n\nstream_tail_marker " + "新段落。".repeat(40)
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes = listOf(
            node.copy(messages = listOf(node.currentMessage.copy(parts = listOf(UIMessagePart.Text(appended))))))) }
        compose.waitForIdle()
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        assertEquals(key, state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }.key)
        assertEquals(offset, state.firstVisibleItemScrollOffset)
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(20_000) { controller.request == null }
        compose.waitUntil(20_000) { compose.onAllNodesWithText("stream_tail_marker", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("stream_tail_marker", substring = true).assertExists()
    }

    @Test fun slicedReplyFollowsOneNewParagraphAcrossDrawnFrames() {
        val node = UIMessage.assistant(text).toMessageNode()
        mountList(listOf(node), initiallyLoading = true)
        compose.waitUntil(10_000) { !state.canScrollForward }
        val anchor = state.layoutInfo.visibleItemsInfo.first { it.index == state.firstVisibleItemIndex }
        val offsets = mutableListOf(anchor.offset)
        val decor = compose.activity.window.decorView
        val probe = android.view.ViewTreeObserver.OnPreDrawListener {
            state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == anchor.key }?.let { offsets.add(it.offset) }
            true
        }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread {
                decor.viewTreeObserver.addOnPreDrawListener(probe)
                val message = node.currentMessage.copy(parts = listOf(UIMessagePart.Text(text + "\n\nZ")))
                conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(message))))
            }
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                compose.runOnUiThread { offsets.last() < offsets.first() && !state.canScrollForward }
            }
        } finally {
            compose.runOnUiThread { decor.viewTreeObserver.removeOnPreDrawListener(probe) }
            compose.mainClock.autoAdvance = true
        }
        assertTrue("Expected intermediate positions, got $offsets", offsets.distinct().size >= 4)
        assertTrue("Follow reversed direction: $offsets", offsets.zipWithNext().all { (a, b) -> b <= a })
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
            putString("stream", "Sliced paragraph offsets: ${offsets.distinct()}\n")
        })
    }

    private fun mountSlicedTail(): String {
        // Keep a full paragraph in a separate packed row, immediately above the growing last row.
        val source = text + "\n\n" + "独立锚段。".repeat(210) + "\n\n末段开头"
        mountList(listOf(UIMessage.assistant(source).toMessageNode()), initiallyLoading = true)
        compose.waitUntil(20_000) { atSlicedTail("末段开头") }
        return source
    }

    private fun atSlicedTail(marker: String): Boolean {
        if (!visible(marker)) return false
        val info = state.layoutInfo
        return info.totalItemsCount > 20 && !state.canScrollForward &&
            info.visibleItemsInfo.lastOrNull()?.key == "ScrollBottomKey"
    }

    private fun advanceUntilDrawn(condition: () -> Boolean) {
        compose.waitUntil(20_000) {
            compose.mainClock.advanceTimeByFrame()
            // Android draws independently of the Compose test clock. Do not skip a transient layout.
            compose.waitForIdle()
            condition()
        }
    }

    private fun updateSlicedTail(source: String, stop: Boolean = false) = compose.runOnUiThread {
        val current = conversation.value
        val node = current.messageNodes.single()
        val reply = node.currentMessage.copy(
            parts = listOf(UIMessagePart.Text(source)), finishedAt = null, finishReason = null,
        )
        conversation.value = current.copy(messageNodes = listOf(node.copy(messages = listOf(reply))))
        loading.value = !stop
    }

    @Test fun slicedReplyStopsWithLastPacketWithoutDownwardRebound() {
        val source = mountSlicedTail()
        val marker = "停流已结束"
        val packet = "最后一段。".repeat(39) + marker
        val decor = compose.activity.window.decorView
        val frames = mutableListOf<Map<Pair<Any, Int>, Int>>()
        val probe = android.view.ViewTreeObserver.OnPreDrawListener {
            // Copy the coordinates now: LazyList can reuse and reposition measured items.
            frames.add(state.layoutInfo.visibleItemsInfo
                .filter { it.contentType == "md_slice" && it.size > 0 }
                .associate { (it.key to it.size) to it.offset })
            true
        }
        fun awaitDraw() {
            val previous = compose.runOnUiThread { decor.invalidate(); frames.size }
            compose.waitUntil(10_000) { compose.runOnUiThread { frames.size > previous } }
        }
        try {
            compose.runOnUiThread { decor.viewTreeObserver.addOnPreDrawListener(probe) }
            awaitDraw()
            compose.mainClock.autoAdvance = false
            try {
                // Manual stop: the same message grows by 200 chars and loses loading in the same frame.
                updateSlicedTail(source + packet, stop = true)
                advanceUntilDrawn { atSlicedTail(marker) }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            // Keep observing through any final footer remeasure, not just the first completed parse.
            compose.waitForIdle()
            assertTrue(atSlicedTail(marker))
            compose.onNodeWithText(marker, substring = true).assertIsDisplayed()
            awaitDraw()
        } finally {
            compose.runOnUiThread { decor.viewTreeObserver.removeOnPreDrawListener(probe) }
        }
        val shifts = frames.zipWithNext().flatMap { (before, after) ->
            before.mapNotNull { (row, y) -> after[row]?.minus(y) }
        }
        assertTrue("No common body row moved up: $frames", frames.first().any { (row, y) ->
            (frames.last()[row] ?: y) < y
        })
        assertTrue("No measured upward step: $shifts", shifts.any { it < 0 })
        assertTrue("Body rebounded down during stop: $shifts", shifts.none { it > 0 })
    }

    @Test fun disablingAnimationMidBurstAndReenablingAfterDragKeepsReadingPosition() {
        val source = mountSlicedTail()
        fun animate(enabled: Boolean) = compose.runOnUiThread {
            val current = settings.value
            settings.value = current.copy(
                displaySetting = current.displaySetting.copy(enableGenerationSizeAnimation = enabled),
            )
        }
        fun position() = state.layoutInfo.visibleItemsInfo.first { it.contentType == "md_slice" }
            .let { it.key to it.offset }
        val start = position()
        val burst = source + "动画中段" + "继续输出。".repeat(40) + "切换前尾部"
        compose.mainClock.autoAdvance = false
        try {
            updateSlicedTail(burst)
            advanceUntilDrawn { state.canScrollForward && position() != start && visible("动画中段") }
            assertFalse("Burst already finished before disabling animation", visible("切换前尾部"))
            animate(false)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitUntil(20_000) { atSlicedTail("切换前尾部") }
        val bottom = position()
        compose.onNodeWithTag("chat_list").performTouchInput {
            swipeDown(startY = height * .25f, endY = height * .8f, durationMillis = 400)
        }
        compose.waitForIdle()
        val reading = position()
        assertTrue("Drag did not leave the bottom", state.canScrollForward && reading != bottom)
        animate(true)
        compose.waitForIdle()
        assertEquals(reading, position())

        val resumed = burst + "\n\n" + "恢复输出。\n\n".repeat(40)
        val beforeResume = state.layoutInfo.totalItemsCount
        updateSlicedTail(resumed)
        compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > beforeResume + 2 }
        compose.waitForIdle()
        assertEquals(reading, position())
        val beforeStop = state.layoutInfo.totalItemsCount
        updateSlicedTail(resumed + "末包内容。\n\n".repeat(40) + "恢复后末尾", stop = true)
        compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > beforeStop + 2 }
        compose.waitForIdle()
        assertTrue(state.canScrollForward)
        assertEquals(reading, position())
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(20_000) { controller.request == null && atSlicedTail("恢复后末尾") }
        compose.onNodeWithText("恢复后末尾", substring = true).assertIsDisplayed()
    }

    @Test fun followingTailDoesNotFlashHeaderWhenRowsAreReplaced() {
        val source = text.take(STREAM_PREPARE_CHARS - 20)
        val node = UIMessage.assistant(source).toMessageNode()
        mountList(listOf(node), initiallyLoading = true, expectSplit = false)
        compose.waitUntil(10_000) { !state.canScrollForward && state.firstVisibleItemScrollOffset > 0 }
        val decor = compose.activity.window.decorView
        val frames = mutableListOf<Pair<Int, Int>>()
        val probe = android.view.ViewTreeObserver.OnPreDrawListener {
            state.layoutInfo.visibleItemsInfo.firstOrNull()?.let { frames.add(it.index to it.offset) }
            true
        }
        try {
            compose.runOnUiThread {
                decor.viewTreeObserver.addOnPreDrawListener(probe)
                val message = node.currentMessage.copy(parts = listOf(UIMessagePart.Text(source + "追加".repeat(40))))
                conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(message))))
            }
            compose.waitUntil(10_000) { state.layoutInfo.totalItemsCount > 5 && !state.canScrollForward }
            compose.runOnIdle {
                loading.value = false
                val current = settings.value
                settings.value = current.copy(
                    displaySetting = current.displaySetting.copy(enableLongMessageLazyRendering = false),
                )
            }
            compose.waitUntil(10_000) { state.layoutInfo.totalItemsCount == 2 && !state.canScrollForward }
            compose.waitForIdle()
        } finally {
            compose.runOnUiThread { decor.viewTreeObserver.removeOnPreDrawListener(probe) }
        }
        assertTrue("No sliced frames: $frames", frames.any { it.first > 0 })
        assertTrue("Flashed back to start: $frames", frames.none { it.first == 0 && it.second > -100 })
    }

    @Test fun dragInterruptsSlicedFollowAndLaterBurstsStayPut() {
        val node = UIMessage.assistant(text).toMessageNode()
        mountList(listOf(node), initiallyLoading = true)
        compose.waitUntil(10_000) { !state.canScrollForward }
        fun update(source: String, finish: Boolean = false) = compose.runOnUiThread {
            val message = node.currentMessage.copy(
                parts = listOf(UIMessagePart.Text(source)),
                finishedAt = if (finish) node.currentMessage.createdAt else null,
            )
            conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(message))))
            loading.value = !finish
        }
        val burst = text + "\n\n" + "追加一段。".repeat(40)
        compose.mainClock.autoAdvance = false
        try {
            update(burst)
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                state.canScrollForward
            }
            compose.onNodeWithTag("chat_list").performTouchInput {
                swipeDown(startY = height * .25f, endY = height * .8f, durationMillis = 400)
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        assertTrue(state.canScrollForward)
        val position = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        val previousCount = state.layoutInfo.totalItemsCount
        update(burst + "\n\n## 结束\n\n" + "最终一段。\n\n".repeat(40), finish = true)
        compose.waitUntil(10_000) { state.layoutInfo.totalItemsCount > previousCount + 2 }
        compose.waitForIdle()
        assertEquals(position, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(10_000) { !state.canScrollForward }
    }

    @Test fun mixedSlicedReplyFinishesWithoutShowingTheStartForOneFrame() {
        val prefix = text.take(6_000)
        val node = UIMessage.assistant(prefix).toMessageNode()
        mountList(listOf(node), initiallyLoading = true, expectSplit = false)
        compose.waitUntil(10_000) { state.layoutInfo.totalItemsCount > 5 && !state.canScrollForward }
        val decor = compose.activity.window.decorView
        val firstRows = mutableListOf<Int>()
        val probe = android.view.ViewTreeObserver.OnPreDrawListener {
            state.layoutInfo.visibleItemsInfo.firstOrNull()?.let { firstRows.add(it.index) }
            true
        }
        val warning = prefix + "\n\n## 局限\n\n> [!IMPORTANT]\n> " + "合成数据。".repeat(24)
        val table = warning + "\n\n## 术语\n\n| 名称 | 说明 |\n| --- | --- |\n" +
            (1..5).joinToString("\n") { "| 指标 $it | 这一项的说明 |" } + "\n\n表格结束"
        fun emit(body: String, finish: Boolean = false) = compose.runOnUiThread {
            val reply = node.currentMessage.copy(
                parts = listOf(UIMessagePart.Text(body)),
                finishedAt = if (finish) node.currentMessage.createdAt else null,
                finishReason = if (finish) "stop" else null,
            )
            conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(messages = listOf(reply))))
            loading.value = !finish
        }
        try {
            compose.runOnUiThread { decor.viewTreeObserver.addOnPreDrawListener(probe) }
            emit(warning)
            compose.waitUntil(10_000) { state.canScrollForward }
            emit(table)
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("表格结束", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            emit(table + "\n\n**总结** " + "这是最后一段。".repeat(24) + " final_marker", finish = true)
            compose.waitUntil(10_000) { !state.canScrollForward &&
                compose.onAllNodesWithText("final_marker", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
        } finally {
            compose.runOnUiThread { decor.viewTreeObserver.removeOnPreDrawListener(probe) }
        }
        assertTrue("Lost tail during finish: $firstRows", firstRows.isNotEmpty() && 0 !in firstRows)
        assertFalse(state.canScrollForward)
    }

    @Test fun streamingReplyFollowsTailThroughFinalLayout() {
        val node = UIMessage.assistant(text).toMessageNode()
        mountList(listOf(node), initiallyLoading = true)
        val appended = text + "\n\nfinal_follow_marker " + "追加内容。".repeat(60)
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes = listOf(
            node.copy(messages = listOf(node.currentMessage.copy(parts = listOf(UIMessagePart.Text(appended))))))) }
        compose.waitUntil(20_000) { compose.onAllNodesWithText("final_follow_marker", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        compose.waitUntil(20_000) { !state.canScrollForward &&
            state.layoutInfo.visibleItemsInfo.lastOrNull()?.key == "ScrollBottomKey" }
    }

    @Test fun firstSplitWaitsUntilReaderLeavesWholeMessageInterior() {
        // Keep the initial loading snapshot below STREAM_PREPARE_CHARS so this test starts
        // from one whole row; expectSplit=false only skips the wait and is not a layout guard.
        val short = text.take(STREAM_PREPARE_CHARS - 20)
        val node = UIMessage.assistant(short).toMessageNode()
        mountList(listOf(node), initiallyLoading = true, expectSplit = false)
        compose.runOnIdle { controller.scrollToMessage(node.id) }
        compose.waitUntil(10_000) { controller.request == null && state.firstVisibleItemIndex == 0 }
        compose.waitForIdle()
        scroll(0, 180)
        assertTrue(state.canScrollForward)
        assertEquals(180, state.firstVisibleItemScrollOffset)
        assertTrue(state.layoutInfo.totalItemsCount < 10)
        val appended = text + "\n\npromotion_marker"
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes = listOf(
            node.copy(messages = listOf(node.currentMessage.copy(parts = listOf(UIMessagePart.Text(appended))))))) }
        compose.waitUntil(20_000) { compose.onAllNodesWithText("promotion_marker", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        assertTrue(state.layoutInfo.totalItemsCount < 10)
        assertEquals(180, state.firstVisibleItemScrollOffset)
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > 20 && !state.canScrollForward }
    }

    @Test fun visibleStreamingAtomDoesNotCollapseWhenItCrossesPreviewThreshold() {
        val source = text + "\n\n```text\n" + "文".repeat(20_000)
        val node = UIMessage.assistant(source).toMessageNode()
        mountList(listOf(node), initiallyLoading = true)
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(20_000) { !state.canScrollForward }
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes = listOf(
            node.copy(messages = listOf(node.currentMessage.copy(parts = listOf(UIMessagePart.Text(source + "文".repeat(10_000)))))))) }
        compose.runOnIdle { loading.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("超长内容已折叠").assertDoesNotExist()
    }

    @Test fun giantBlockPreviewOpensOriginalAndCopiesAllOffscreenContent() {
        val source = "```text\n" + "原文".repeat(50_000) + "\n```"
        val node = UIMessage.assistant(source).toMessageNode()
        mountList(listOf(node), expectSplit = false)
        compose.waitUntil(20_000) { compose.onAllNodesWithText("超长内容已折叠").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("查看完整原文").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(context.getString(R.string.copy_all)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(context.getString(R.string.copy_all)).performClick()
        awaitClipboard(source)
    }

    @Test fun quoteJumpAndBranchCopyUseCompleteLogicalMessage() {
        val original = UIMessage.assistant(text)
        val alternate = UIMessage.assistant(text.replace("paragraph_", "alternate_"))
        val node = MessageNode(messages = listOf(original, alternate))
        val quote = UIMessage.user("quote_marker").copy(annotations = listOf(
            UIMessageAnnotation.QuotedMessage(original.id, MessageRole.ASSISTANT, "jump_marker"))).toMessageNode()
        mountList(listOf(node, quote))
        compose.runOnIdle { controller.scrollToMessage(quote.id) }
        compose.waitUntil(10_000) { state.layoutInfo.visibleItemsInfo.any { it.key.toString() == quote.id.toString() } }
        compose.onNodeWithText("jump_marker").performClick()
        compose.waitUntil(10_000) { state.firstVisibleItemIndex < 5 }
        compose.runOnIdle { conversation.value = conversation.value.copy(messageNodes = listOf(node.copy(selectIndex = 1))) }
        compose.waitUntil(20_000) { state.layoutInfo.totalItemsCount > 20 }
        compose.runOnIdle { controller.scrollToBottom() }
        compose.waitUntil(10_000) { state.layoutInfo.totalItemsCount > 20 && controller.request == null &&
            state.layoutInfo.visibleItemsInfo.any { it.key.toString() == "${node.id}:${alternate.id}:footer" } }
        compose.onNode(hasContentDescription(context.getString(R.string.copy)) and
            hasAnyAncestor(hasTestTag("chat_row:${node.id}:${alternate.id}:footer")))
            .performSemanticsAction(SemanticsActions.OnClick) { it.invoke() }
        awaitClipboard(alternate.toText())
        assertEquals(text, original.toText())
        assertTrue(rows().none { it.config.getOrNull(SemanticsProperties.TestTag)?.contains(":${original.id}:text:") == true })
    }

    @Test fun canSwitchBackFromEmptyHistoricalCandidate() {
        val original = UIMessage.assistant("Original historical reply")
        val blank = UIMessage.assistant("").copy(
            parts = emptyList(),
            usage = TokenUsage(promptTokens = 37, completionTokens = 5),
        )
        val reply = MessageNode(messages = listOf(original, blank))
        val nextTurn = UIMessage.user("Following question").toMessageNode().copy(parentId = reply.id)
        mountList(listOf(reply, nextTurn), expectSplit = false)

        compose.onNodeWithText("Original historical reply").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_branch_next_candidate)).performClick()
        compose.onNodeWithText("Original historical reply").assertDoesNotExist()
        compose.onNodeWithText("37 tokens").assertIsDisplayed()
        compose.onNodeWithText("2/2").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_branch_prev_candidate)).performClick()
        compose.onNodeWithText("1/2").assertIsDisplayed()
        compose.onNodeWithText("Original historical reply").assertIsDisplayed()
        compose.onNodeWithText("Following question").assertIsDisplayed()
    }

    @Test fun documentSelectAllCopiesOffscreenTextWithoutPinningAllItems() {
        val group = "complete_document"
        val paragraphs = (0..1999).map { "row_$it alpha beta gamma " + "文".repeat(24) }
        val full = paragraphs.joinToString("\n")
        assertTrue(full.length >= 100_000)
        compose.setContent {
            CompositionLocalProvider(LocalTextToolbar provides toolbar, LocalClipboard provides clipboardBackend) {
                SharedSelectableContent({ if (it == group) full else null }, Modifier.fillMaxSize()) {
                    LazyColumn(state = state) {
                        items(paragraphs.indices.toList(), key = { it }) { index ->
                            SelectableContent(group = group) {
                                BetterText(paragraphs[index], Modifier.fillMaxWidth().padding(8.dp).testTag("select_$index"),
                                    TextStyle(color = Color.Black, fontSize = 18.sp))
                            }
                        }
                    }
                }
            }
        }
        val before = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
        val heapBefore = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        compose.onNodeWithTag("select_0").performTouchInput { longClick(center) }
        compose.waitUntil(5_000) { toolbar.selectAll != null }
        compose.runOnIdle { toolbar.selectAll!!.invoke() }
        scroll(1000)
        compose.onNodeWithTag("select_0").assertDoesNotExist()
        compose.waitUntil(5_000) { toolbar.copy != null && toolbar.selectAll == null }
        compose.runOnIdle { toolbar.copy!!.invoke() }
        awaitClipboard(full)
        val active = compose.onAllNodes(SemanticsMatcher("selection rows") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("select_") == true
        }, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue(active < 30)
        val after = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
        val heapAfter = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
            putString("stream", "P3 select_all chars=${full.length} total_rows=${paragraphs.size} active_rows=$active " +
                "heap_before=$heapBefore heap_after=$heapAfter pss_before_kib=${before.totalPss} pss_after_kib=${after.totalPss}\n")
        })
    }

    @Test fun rawChunksCopyAcrossBoundariesWithoutInventingNewlines() {
        val group = "raw"
        compose.setContent {
            CompositionLocalProvider(LocalTextToolbar provides toolbar, LocalClipboard provides clipboardBackend) {
                SharedSelectableContent({ null }, Modifier.fillMaxSize()) {
                    Column {
                        listOf("alpha ", "beta").forEachIndexed { index, part ->
                            SelectableContent(group = group, separatorBefore = "") {
                                BetterText(part, Modifier.width(160.dp).padding(10.dp).testTag("raw_$index"),
                                    TextStyle(color = Color.Black, fontSize = 20.sp))
                            }
                        }
                    }
                }
            }
        }
        val first = compose.onNodeWithTag("raw_0").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithTag("raw_1").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(first.topLeft + androidx.compose.ui.geometry.Offset(first.width * .25f, first.height / 2))
            advanceEventTime(700)
            moveTo(last.topLeft + androidx.compose.ui.geometry.Offset(last.width - 12f, last.height / 2), 250)
            up()
        }
        compose.waitUntil(5_000) { toolbar.copy != null }
        compose.runOnIdle { toolbar.copy!!.invoke() }
        awaitClipboard("alpha beta")
    }

    @Test fun copySheetUsesLazySourceAndCopiesTheCompleteOriginal() {
        val message = UIMessage.assistant(text)
        compose.setContent { MaterialTheme { CompositionLocalProvider(LocalClipboard provides clipboardBackend) { ChatMessageCopySheet(message) {} } } }
        compose.onNodeWithTag("message_copy_list").assertExists()
        compose.onNodeWithText(context.getString(R.string.copy_all)).performClick()
        awaitClipboard(message.toText())
    }

    @Test fun selectionDragDoesNotCrossUnrelatedMessageGroups() {
        compose.setContent {
            CompositionLocalProvider(LocalTextToolbar provides toolbar, LocalClipboard provides clipboardBackend) {
                SharedSelectableContent({ null }, Modifier.fillMaxSize()) {
                    Column {
                        listOf("alpha", "beta").forEach { word ->
                            SelectableContent(group = word) {
                                BetterText(word, Modifier.width(160.dp).padding(10.dp).testTag(word),
                                    TextStyle(color = Color.Black, fontSize = 20.sp))
                            }
                        }
                    }
                }
            }
        }
        val first = compose.onNodeWithTag("alpha").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithTag("beta").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(first.topLeft + androidx.compose.ui.geometry.Offset(first.width * .25f, first.height / 2))
            advanceEventTime(700)
            moveTo(second.bottomRight - androidx.compose.ui.geometry.Offset(12f, second.height / 2), 250)
            up()
        }
        compose.waitUntil(5_000) { toolbar.copy != null }
        compose.runOnIdle { toolbar.copy!!.invoke() }
        awaitClipboard("alpha")
    }

    @Test fun solidSegmentsKeepOneBackgroundAndOnlyRoundTheOuterCorners() {
        val split = mutableStateOf(false)
        val style = ChatBubble(colorHex = "#FF0000", geometry = ChatBubbleGeometry(16f, 8f))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(160.dp).background(Color.White).testTag("bubble")) {
                    if (split.value) Column {
                        ChatBubbleSurface(style, Color.Red, Modifier.fillMaxWidth(), segment = BubbleSegment(true, false, 0.dp)) { Spacer(Modifier.height(24.dp)) }
                        ChatBubbleSurface(style, Color.Red, Modifier.fillMaxWidth(), segment = BubbleSegment(false, true, 0.dp)) { Spacer(Modifier.height(24.dp)) }
                    } else ChatBubbleSurface(style, Color.Red, Modifier.fillMaxWidth()) { Spacer(Modifier.height(48.dp)) }
                }
            }
        }
        val whole = compose.onNodeWithTag("bubble").captureToImage().toPixelMap()
        compose.runOnIdle { split.value = true }
        val parts = compose.onNodeWithTag("bubble").captureToImage().toPixelMap()
        assertEquals(whole.width, parts.width); assertEquals(whole.height, parts.height)
        for (y in 0 until whole.height) for (x in 0 until whole.width) {
            val a = whole[x, y]; val b = parts[x, y]
            // Uniform and per-corner rounded clips use different Android outline AA paths.
            val delta = maxOf(kotlin.math.abs(a.red - b.red), kotlin.math.abs(a.green - b.green), kotlin.math.abs(a.blue - b.blue))
            assertTrue("corner/edge $x,$y delta=$delta", delta <= .16f)
            if (y in whole.height / 2 - 2..whole.height / 2 + 2) assertEquals("seam $x,$y", a, b)
        }
    }

    private class CapturingToolbar : TextToolbar {
        @Volatile override var status = TextToolbarStatus.Hidden
        @Volatile var copy: (() -> Unit)? = null
        @Volatile var selectAll: (() -> Unit)? = null
        override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?,
            onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
            copy = onCopyRequested; selectAll = onSelectAllRequested; status = TextToolbarStatus.Shown
        }
        override fun hide() { status = TextToolbarStatus.Hidden; copy = null; selectAll = null }
    }
    private class CapturingClipboard : Clipboard {
        @Volatile var entry: ClipEntry? = null
        override suspend fun getClipEntry() = entry
        override suspend fun setClipEntry(clipEntry: ClipEntry?) { entry = clipEntry }
    }
}
