package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.uuid.Uuid

/** Production RouteActivity, input, Room, ChatService and HTTP streaming; real system IME. */
@RunWith(AndroidJUnit4::class)
class ImeChatPageDeviceAcceptanceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val koin get() = GlobalContext.get()
    private val chat get() = koin.get<ChatService>()
    private val output get() = File(context.filesDir, "ime-chat-acceptance").apply { mkdirs() }

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command),
    ).use { it.readBytes().toString(Charsets.UTF_8) }

    private suspend fun ready() {
        check(context.packageName in setOf(
            "app.androidrik.rikkahub.nativeverification.debug",
            "app.androidrik.rikkahub.refactorverification.debug",
        ))
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        koin.get<SettingsStore>().awaitLoaded()
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        File(output, "$name.png").outputStream().use {
            requireNotNull(instrumentation.uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private suspend fun awaitCondition(message: String, predicate: () -> Boolean) = withTimeout(20_000) {
        while (!predicate()) { compose.mainClock.advanceTimeByFrame(); delay(16) }
    }

    // Compose's test clock only advances when asked; keep it in step with real IME frames.
    private suspend fun pumpUi(durationMs: Long) {
        val until = SystemClock.uptimeMillis() + durationMs
        while (SystemClock.uptimeMillis() < until) { compose.mainClock.advanceTimeByFrame(); delay(16) }
        compose.waitForIdle()
    }

    private class Plan(val delayMs: Long = 0, val long: Boolean = false, secondGrowth: Boolean = false) {
        val append = CountDownLatch(1)
        val appendAgain = if (secondGrowth) CountDownLatch(1) else null
        val finish = CountDownLatch(1)
    }

    /** No credentials or external model latency: the normal OpenAI transport reads these SSEs. */
    private class StreamFixture : AutoCloseable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port get() = server.localPort
        val plans = LinkedBlockingQueue<Plan>()
        private val active = mutableListOf<Plan>()
        @Volatile private var closed = false
        init {
            thread(isDaemon = true, name = "ime-fixture") {
                while (!closed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "ime-stream") {
                        runCatching {
                            socket.use {
                                val input = it.getInputStream().buffered()
                                fun readLine(): String = buildString {
                                    while (true) {
                                        val byte = input.read()
                                        check(byte >= 0) { "Unexpected end of fixture request" }
                                        if (byte == 10) break
                                        if (byte != 13) append(byte.toChar())
                                    }
                                }
                                var length = 0
                                while (true) {
                                    val line = readLine()
                                    if (line.isEmpty()) break
                                    if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                                }
                                repeat(length) { check(input.read() >= 0) }
                                val plan = plans.take()
                                synchronized(active) { active += plan }
                                val writer = it.getOutputStream().bufferedWriter()
                                writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                                writer.flush()
                                Thread.sleep(plan.delayMs)
                                fun chunk(text: String) {
                                    val data = buildJsonObject {
                                        put("id", "ime-fixture")
                                        putJsonArray("choices") { add(buildJsonObject {
                                            put("index", 0)
                                            putJsonObject("delta") { put("content", text) }
                                        }) }
                                    }
                                    writer.write("data: $data\n\n"); writer.flush()
                                }
                                chunk("IME_ACCEPTANCE_REPLY\n\n" + if (plan.long) (1..30).joinToString("\n\n") { n -> "Initial paragraph $n for reading and manual scrolling." } else "A short streamed reply.")
                                plan.append.await()
                                chunk("\n\n" + (1..35).joinToString("\n\n") { n -> "Appended paragraph $n keeps the stream growing below the viewport." })
                                plan.appendAgain?.let { gate ->
                                    gate.await()
                                    chunk("\n\n" + (36..70).joinToString("\n\n") { n -> "Further paragraph $n verifies resumed bottom following." })
                                }
                                plan.finish.await()
                                writer.write("data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                                writer.flush()
                            }
                        }
                    }
                }
            }
        }
        override fun close() {
            closed = true
            server.close()
            synchronized(active) { active.forEach { it.append.countDown(); it.appendAgain?.countDown(); it.finish.countDown() } }
        }
    }

    private data class Frame(val time: Long, val ime: Int, val replyTop: Float?, val firstTag: String?, val firstTop: Float?)

    private inner class Frames(private val root: SemanticsNode, private val decor: View, private val id: Uuid) : Choreographer.FrameCallback {
        val samples = mutableListOf<Frame>()
        private var running = false
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val rows = mutableListOf<Pair<String, Float>>()
            fun visit(node: SemanticsNode) {
                val tag = node.config.getOrNull(SemanticsProperties.TestTag)
                if (tag?.startsWith("chat_row:") == true && node.boundsInRoot.height > 0) rows += tag to node.positionInRoot.y
                node.children.forEach(::visit)
            }
            runCatching { visit(root) }
            val reply = chat.getConversationFlow(id).value.messageNodes.lastOrNull { it.currentMessage.role == MessageRole.ASSISTANT }
            samples += Frame(SystemClock.uptimeMillis(), imeHeight(decor), rows.firstOrNull { it.first == "chat_row:${reply?.id}" }?.second,
                rows.firstOrNull()?.first, rows.firstOrNull()?.second)
            Choreographer.getInstance().postFrameCallback(this)
        }
        fun start() = instrumentation.runOnMainSync { running = true; Choreographer.getInstance().postFrameCallback(this) }
        fun stop(name: String) {
            instrumentation.runOnMainSync { running = false; Choreographer.getInstance().removeFrameCallback(this) }
            File(output, "$name.csv").writeText("time_ms,ime_px,reply_top,first_tag,first_top\n" + samples.joinToString("\n") {
                "${it.time},${it.ime},${it.replyTop ?: ""},${it.firstTag ?: ""},${it.firstTop ?: ""}"
            })
        }
    }

    private fun imeHeight(decor: View) = ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0

    private suspend fun withChat(
        mode: ChatListScrollMode,
        volumePaging: Boolean = false,
        lastReply: UIMessage? = null,
        block: suspend (Uuid, View, StreamFixture) -> Unit,
    ) {
        ready()
        val store = koin.get<SettingsStore>()
        val repo = koin.get<ConversationRepository>()
        val before = store.settingsFlow.value
        val server = StreamFixture()
        val model = Model(modelId = "ime-test-model")
        val provider = ProviderSetting.OpenAI(name = "IME loopback fixture", baseUrl = "http://127.0.0.1:${server.port}/v1", apiKey = "fixture", models = listOf(model))
        val assistant = Assistant(name = "IME acceptance", chatModelId = model.id, streamOutput = true)
        val conversation = Conversation.ofId(Uuid.random(), assistant.id).mergeGenerationMessages(
            (0 until 18).flatMap { n -> listOf(
                UIMessage.user("History question $n"),
                if (n == 17 && lastReply != null) lastReply else UIMessage.assistant(
                    "History answer $n.\n\nA stable paragraph to scroll through during IME acceptance."
                ),
            ) },
        )
        var activity: ActivityScenario<RouteActivity>? = null
        try {
            store.update { it.copy(providers = listOf(provider), assistants = listOf(assistant), assistantId = assistant.id,
                chatModelId = model.id, fastModelId = model.id, fallbackChatModelId = null, enableAutoTitle = false, enableSuggestion = false,
                displaySetting = it.displaySetting.copy(chatListScrollMode = mode,
                    showMessageJumper = true, enableVolumeKeyScroll = volumePaging)) }
            store.settingsFlow.first { it.assistantId == assistant.id }
            repo.insertConversation(conversation)
            shell("am start -W -n ${context.packageName}/app.androidrik.rikkahub.RouteActivity --es conversationId ${conversation.id}")
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", conversation.id.toString()))
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("chat_input").fetchSemanticsNodes().isNotEmpty() }
            var decor: View? = null
            activity.onActivity { decor = it.window.decorView }
            block(conversation.id, requireNotNull(decor), server)
        } finally {
            server.close()
            withContext(Dispatchers.Main) { chat.stopGeneration(conversation.id) }
            activity?.close()
            repo.getConversationById(conversation.id)?.let { repo.deleteConversation(it) }
            store.update { before }
        }
    }

    private suspend fun sendWithIme(id: Uuid, decor: View, server: StreamFixture, plan: Plan, name: String, longUser: Boolean = false): Frames {
        server.plans.put(plan)
        compose.onNodeWithTag("chat_input").performTouchInput { click() }
        compose.onNodeWithTag("chat_input").performTextInput(if (longUser) (1..20).joinToString("\n") { "Long user line $it" } else "Send $name")
        awaitCondition("real IME did not open") { imeHeight(decor) > 100 }
        screenshot("$name-keyboard")
        val frames = Frames(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode(), decor, id)
        frames.start()
        val old = chat.getConversationFlow(id).value.currentMessages.count { it.role == MessageRole.ASSISTANT }
        compose.onNodeWithTag("chat_send_button").performTouchInput { click() }
        awaitCondition("reply did not arrive") { chat.getConversationFlow(id).value.currentMessages.count { it.role == MessageRole.ASSISTANT && it.parts.any { p -> p is UIMessagePart.Text && p.text.isNotEmpty() } } > old }
        awaitCondition("real IME did not close") { imeHeight(decor) == 0 }
        pumpUi(800)
        return frames
    }

    private fun assertStableAnchor(frames: Frames) {
        val tail = frames.samples.takeLast(20)
        assertTrue("No visible reply in display frames", tail.all { it.replyTop != null })
        val tops = tail.map { requireNotNull(it.replyTop) }
        assertTrue("Reply anchor drift: $tops", tops.max() - tops.min() <= 3f)
        val target = tops.last()
        val settled = frames.samples.indexOfFirst { it.replyTop?.let { y -> abs(y - target) <= 3 } == true }
        assertTrue("Anchor disappeared or moved again after settling", frames.samples.drop(settled).all {
            it.replyTop?.let { y -> abs(y - target) <= 3 } == true
        })
        assertTrue("No real keyboard frames captured", frames.samples.any { it.ime > 100 })
        assertTrue("No hidden keyboard frames captured", frames.samples.any { it.ime == 0 })
    }

    /** design-longfile-architecture-2026-12-13 P4 · ui/pages/chat/ChatPage.kt */
    @Test fun slashCommandsPreserveRejectedInputAndStopRunningReplies() = runBlocking {
        withChat(ChatListScrollMode.ANCHOR_START) { id, decor, server ->
            val input = compose.onNodeWithTag("chat_input")
            val send = compose.onNodeWithTag("chat_send_button")
            val messages = withContext(Dispatchers.Main) { chat.getConversationFlow(id) }
            val before = messages.first { it.currentMessages.isNotEmpty() }.currentMessages.size
            fun enter(text: String) {
                input.performTextReplacement(text)
                send.performClick()
            }
            input.performTouchInput { click() }
            awaitCondition("keyboard did not open") { imeHeight(decor) > 100 }
            val note = "/note Bearer 0123456789abcdef0123456789abcdef"
            enter(note)
            val cancel = compose.onNodeWithText(context.getString(R.string.cancel))
            awaitCondition("missing credential confirmation") {
                compose.onAllNodesWithText(context.getString(R.string.chat_credential_warning_title))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            cancel.performClick()
            input.assertTextContains(note)
            assertEquals(before, messages.value.currentMessages.size)

            enter("/note local marker")
            awaitCondition("note was not stored") { messages.value.currentMessages.last().toText() == "local marker" }
            enter("/continue")
            awaitCondition("missing continue rejection") {
                compose.onAllNodesWithText(context.getString(R.string.chat_toast_cannot_continue))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            input.assertTextContains("/continue")
            assertEquals(before + 1, messages.value.currentMessages.size)

            server.plans.put(Plan())
            enter("/retry")
            awaitCondition("retry did not stream") {
                messages.value.currentMessages.last().toText().contains("IME_ACCEPTANCE_REPLY")
            }
            val job = chat.getGenerationJobStateFlow(id).first()
            assertTrue(job?.isActive == true)
            enter("/stop")
            awaitCondition("stop did not cancel generation") { job?.isActive == false }
            assertEquals("", input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        }
    }

    private fun existingReply(pending: Boolean): UIMessage = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = buildList {
            add(UIMessagePart.Text((1..52).joinToString("\n\n") { "Existing paragraph $it for reading above the tail." }))
            if (pending) add(UIMessagePart.Tool("pending", "get_time_info", "{}", approvalState = ToolApprovalState.Pending))
        },
    )

    @Test fun continuingLongReplyNeverShowsItsStartEvenForOneFrame() = runBlocking {
        val reply = existingReply(pending = false)
        withChat(ChatListScrollMode.ANCHOR_START, lastReply = reply) { id, decor, server ->
            pumpUi(800)
            val before = requireNotNull(readingPosition().second)
            assertTrue("Fixture must start well inside the reply", before < -300f)
            val plan = Plan(delayMs = 250)
            server.plans.add(plan)
            val frames = Frames(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode(), decor, id)
            frames.start()
            try {
                withContext(Dispatchers.Main) { chat.continueMessage(id) }
                awaitCondition("continuation missing") { hasAppendedText(id, reply.id) }
                plan.append.countDown()
                pumpUi(800)
                val tops = frames.samples.mapNotNull { it.replyTop }
                assertTrue("No visible continuation frames", tops.size > 3)
                assertTrue("Reply jumped toward its start: $before -> ${tops.max()}", tops.max() <= before + 3f)
            } finally {
                frames.stop("continue-long-reply")
                plan.finish.countDown()
            }
        }
    }

    private fun hasAppendedText(id: Uuid, replyId: Uuid): Boolean =
        chat.getConversationFlow(id).value.currentMessages.lastOrNull()?.let { reply ->
            reply.id == replyId && reply.parts.any { it is UIMessagePart.Text && "IME_ACCEPTANCE_REPLY" in it.text }
        } == true

    private suspend fun verifyApprovalResume(moveAway: Boolean) {
        val reply = existingReply(pending = true)
        withChat(ChatListScrollMode.BOTTOM, lastReply = reply) { id, _, server ->
            pumpUi(800)
            compose.onNodeWithText(context.getString(R.string.chat_status_dock_pending_view)).performClick()
            pumpUi(900)
            if (moveAway) {
                compose.onNodeWithTag("chat_list").performTouchInput {
                    swipe(center, center.copy(y = center.y * 0.5f), durationMillis = 450)
                }
                pumpUi(700)
            }
            val before = readingPosition()
            val top = requireNotNull(before.second)
            if (moveAway) assertTrue("Read inside the same reply", top < -100f)
            val plan = Plan(delayMs = 250)
            server.plans.add(plan)
            try {
                withContext(Dispatchers.Main) { chat.handleToolApproval(id, "pending", approved = false, skip = true) }
                awaitCondition("approval did not resume") { hasAppendedText(id, reply.id) }
                plan.append.countDown()
                pumpUi(1000)
                val after = readingPosition()
                if (moveAway) {
                    assertEquals(before.first, after.first)
                    assertTrue("Approval stole the reading position", abs(requireNotNull(after.second) - top) <= 3)
                } else {
                    assertTrue("Dock did not restore following", requireNotNull(after.second) < top - 300f)
                    assertTrue("New tail is not visible", tailVisible("Appended paragraph 35"))
                }
            } finally {
                plan.finish.countDown()
            }
        }
    }

    @Test fun dockRestoresFollowWhenApprovalResumes() = runBlocking { verifyApprovalResume(false) }
    @Test fun readingInsideSameReplyCancelsDockFollow() = runBlocking { verifyApprovalResume(true) }

    @Test fun fastAndDelayedRepliesKeepAnchorAcrossRealKeyboardCloseAndNextRound() = runBlocking {
        withChat(ChatListScrollMode.ANCHOR_START) { id, decor, server ->
            for ((name, delay) in listOf("anchor-fast" to 0L, "anchor-delayed" to 1_200L)) {
                val plan = Plan(delayMs = delay)
                val frames = sendWithIme(id, decor, server, plan, name, longUser = true)
                try {
                    screenshot("$name-anchored")
                    assertStableAnchor(frames)
                    plan.append.countDown()
                    pumpUi(700)
                    screenshot("$name-growing")
                    assertStableAnchor(frames)
                } finally { frames.stop(name); plan.append.countDown(); plan.finish.countDown() }
                withTimeout(20_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
            }
        }
    }

    @Test fun manualDragOwnsViewportAndKeyboardCanReopenBeforeNextRound() = runBlocking {
        withChat(ChatListScrollMode.ANCHOR_START) { id, decor, server ->
            val plan = Plan(long = true)
            val frames = sendWithIme(id, decor, server, plan, "manual-drag")
            try {
                assertStableAnchor(frames)
                compose.onNodeWithTag("chat_list").performTouchInput { swipeDown() }
                pumpUi(700)
                val before = frames.samples.last()
                plan.append.countDown()
                pumpUi(700)
                val after = frames.samples.last()
                assertEquals("Stream stole manual viewport", before.firstTag, after.firstTag)
                assertTrue(abs(requireNotNull(before.firstTop) - requireNotNull(after.firstTop)) <= 3)
                screenshot("manual-drag-reading")
                compose.onNodeWithTag("chat_input").performTouchInput { click() }
                awaitCondition("IME did not reopen") { imeHeight(decor) > 100 }
                screenshot("manual-drag-keyboard-reopened")
                shell("input keyevent 4")
                awaitCondition("IME did not hide") { imeHeight(decor) == 0 }
            } finally { frames.stop("manual-drag"); plan.append.countDown(); plan.finish.countDown() }
            withTimeout(20_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
            val next = Plan()
            val nextFrames = sendWithIme(id, decor, server, next, "after-manual")
            try { assertStableAnchor(nextFrames); screenshot("after-manual-anchored") }
            finally { nextFrames.stop("after-manual"); next.append.countDown(); next.finish.countDown() }
        }
    }

    @Test fun bottomFollowsGrowthAndNoneKeepsReadingPositionWithRealIme() = runBlocking {
        for (mode in listOf(ChatListScrollMode.BOTTOM, ChatListScrollMode.NONE)) {
            withChat(mode) { id, decor, server ->
                val name = mode.name.lowercase()
                val plan = Plan()
                val frames = sendWithIme(id, decor, server, plan, name)
                try {
                    val before = frames.samples.last()
                    plan.append.countDown()
                    pumpUi(1_000)
                    screenshot("$name-grown")
                    val tail = frames.samples.takeLast(15)
                    if (mode == ChatListScrollMode.NONE) {
                        assertTrue("NONE moved during growth", tail.all { it.firstTag == before.firstTag && abs((it.firstTop ?: -10000f) - requireNotNull(before.firstTop)) <= 3 })
                    } else {
                        compose.onNodeWithText("Appended paragraph 35", substring = true).assertIsDisplayed()
                    }
                    assertTrue(frames.samples.any { it.ime > 100 })
                } finally { frames.stop(name); plan.append.countDown(); plan.finish.countDown() }
                withTimeout(20_000) { chat.getGenerationJobStateFlow(id).first { it == null } }
            }
        }
    }

    private enum class ReturnPath { FINGER, NEXT_ITEM, VOLUME, BOTTOM_BUTTON }

    private fun readingPosition(): Pair<String?, Float?> {
        var first: SemanticsNode? = null
        fun visit(node: SemanticsNode) {
            if (first != null) return
            if (node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("chat_row:") == true && node.boundsInRoot.height > 0) {
                first = node
            } else node.children.forEach(::visit)
        }
        visit(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return first?.config?.getOrNull(SemanticsProperties.TestTag) to first?.positionInRoot?.y
    }

    private fun tailVisible(marker: String) = runCatching {
        compose.onNodeWithText(marker, substring = true).isDisplayed()
    }.getOrDefault(false)

    private suspend fun tapPager(resource: Int) {
        val button = compose.onNodeWithContentDescription(context.getString(resource))
        // The toolbar hides 1.5 s after scrolling. Screenshot capture and a slow device can
        // consume that window. Reveal it by moving slightly toward history, never toward the target.
        if (!button.isDisplayed()) {
            compose.onNodeWithTag("chat_list").performTouchInput {
                swipeDown(startY = height * .4f, endY = height * .48f, durationMillis = 250)
            }
            pumpUi(300)
        }
        button.assertIsDisplayed().performClick()
        pumpUi(500)
    }

    private suspend fun fingerToBottom() {
        var previous = readingPosition()
        var unchanged = 0
        repeat(24) {
            compose.onNodeWithTag("chat_list").performTouchInput {
                swipeUp(startY = height * .75f, endY = height * .25f, durationMillis = 180)
            }
            pumpUi(160)
            val current = readingPosition()
            unchanged = if (current == previous) unchanged + 1 else 0
            previous = current
            if (unchanged >= 2 && tailVisible("Appended paragraph 35")) return
        }
        assertTrue("Finger never reached the old tail", tailVisible("Appended paragraph 35"))
    }

    private suspend fun verifyBottomReturn(path: ReturnPath) {
        withChat(ChatListScrollMode.BOTTOM, volumePaging = true) { id, decor, server ->
            val name = "bottom-return-${path.name.lowercase()}"
            val plan = Plan(long = true, secondGrowth = true)
            val frames = sendWithIme(id, decor, server, plan, name)
            try {
                compose.onNodeWithTag("chat_list").performTouchInput {
                    swipeDown(startY = height * .25f, endY = height * .8f, durationMillis = 300)
                }
                pumpUi(300)
                val paused = readingPosition()
                plan.append.countDown()
                pumpUi(800)
                val afterGrowth = readingPosition()
                assertEquals("Output stole the selected reading message", paused.first, afterGrowth.first)
                assertTrue("Output moved the selected reading offset", abs(requireNotNull(paused.second) - requireNotNull(afterGrowth.second)) <= 3)
                assertFalse("Reading history unexpectedly resumed following", tailVisible("Appended paragraph 35"))
                screenshot("$name-paused")

                when (path) {
                    ReturnPath.FINGER -> fingerToBottom()
                    ReturnPath.NEXT_ITEM -> {
                        for (step in 1..5) {
                            tapPager(R.string.scroll_down_one)
                            if (tailVisible("Appended paragraph 35")) break
                        }
                    }
                    ReturnPath.VOLUME -> repeat(24) { shell("input keyevent 25"); pumpUi(80) }
                    ReturnPath.BOTTOM_BUTTON -> tapPager(app.androidrik.rikkahub.R.string.chat_page_scroll_to_bottom)
                }
                pumpUi(500)
                assertTrue("Navigation did not reach the old tail", tailVisible("Appended paragraph 35"))
                screenshot("$name-returned")
                requireNotNull(plan.appendAgain).countDown()
                pumpUi(1000)
                screenshot("$name-resumed")
                assertTrue("$path reached the bottom but did not resume following", tailVisible("Further paragraph 70"))
            } finally {
                frames.stop(name)
                plan.append.countDown(); plan.appendAgain?.countDown(); plan.finish.countDown()
            }
        }
    }

    @Test fun fingerReturnToBottomResumesFollowing() = runBlocking { verifyBottomReturn(ReturnPath.FINGER) }
    @Test fun nextItemReturnToBottomResumesFollowing() = runBlocking { verifyBottomReturn(ReturnPath.NEXT_ITEM) }
    @Test fun volumeReturnToBottomResumesFollowing() = runBlocking { verifyBottomReturn(ReturnPath.VOLUME) }
    @Test fun bottomButtonReturnResumesFollowing() = runBlocking { verifyBottomReturn(ReturnPath.BOTTOM_BUTTON) }
}
