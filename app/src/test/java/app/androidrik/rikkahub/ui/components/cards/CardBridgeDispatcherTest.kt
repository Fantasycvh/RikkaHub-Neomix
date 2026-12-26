package app.androidrik.rikkahub.ui.components.cards

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.cards.CardStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardBridgeDispatcherTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class FakeHost(
        override val stateStore: CardStateStore,
        var generating: Boolean = false,
    ) : CardChatHost {
        override val conversationId: String = "conv"
        override val enableCommunityCompat: Boolean = true
        val sent = mutableListOf<String>()
        val toasts = mutableListOf<String>()
        val filled = mutableListOf<Pair<String, Boolean>>()

        override fun isGenerating(): Boolean = generating

        override fun toast(message: String) {
            toasts += message
        }

        override fun fillInput(text: String, replace: Boolean) {
            filled += text to replace
        }

        override fun sendText(text: String) {
            sent += text
        }

        override fun recentChatMessages(limit: Int): List<CardChatEntry> =
            listOf(CardChatEntry(role = "assistant", text = "hello"))
    }

    private class FakeUi : CardBridgeUi {
        var expanded = false
        val sendRequests = mutableListOf<String>()

        override fun expandCard() {
            expanded = true
        }

        override fun requestSend(text: String) {
            sendRequests += text
        }
    }

    private class Harness(
        val dispatcher: CardBridgeDispatcher,
        val responses: MutableMap<String, Pair<Boolean, String?>>,
        val host: FakeHost,
        val ui: FakeUi,
        val authorization: CardClickAuthorization,
        val store: CardStateStore,
    ) {
        var now = 1_000L
    }

    private fun TestScope.harness(
        allowExternal: Boolean = false,
        deferIo: Boolean = false,
        generation: () -> Long = { 1L },
    ): Harness {
        val io = UnconfinedTestDispatcher(testScheduler)
        val store = CardStateStore(temp.newFolder())
        val host = FakeHost(store)
        val ui = FakeUi()
        val responses = LinkedHashMap<String, Pair<Boolean, String?>>()
        val harnessRef = arrayOfNulls<Harness>(1)
        val clock = { harnessRef[0]?.now ?: 1_000L }
        val authorization = CardClickAuthorization(touchSlopPx = 8f, clock = clock)
        val cooldown = CardActionCooldown(clock = clock)
        val dispatcher = CardBridgeDispatcher(
            conversationId = host.conversationId,
            cardStateId = "card",
            allowExternalResources = allowExternal,
            stateStore = store,
            host = host,
            ui = ui,
            authorization = authorization,
            cooldown = cooldown,
            isGenerating = { host.isGenerating() },
            isAttached = { true },
            documentGeneration = generation,
            scope = CoroutineScope(io),
            responder = { id, ok, payload -> responses[id] = ok to payload },
            ioDispatcher = if (deferIo) StandardTestDispatcher(testScheduler) else io,
            mainDispatcher = io,
            clock = clock,
        )
        return Harness(dispatcher, responses, host, ui, authorization, store).also {
            harnessRef[0] = it
        }
    }

    private fun Harness.tap() {
        authorization.onDown(1f, 1f)
        authorization.onUp(1f, 1f)
    }

    @Test
    fun `recent chat only includes user and assistant text and preserves surrogate pairs`() {
        fun message(role: MessageRole, text: String) =
            UIMessage(role = role, parts = listOf(UIMessagePart.Text(text)))
        val long = "a".repeat(CARD_CHAT_MESSAGE_MAX_CHARS - 1)
        val messages = listOf(
            message(MessageRole.USER, "hi"),
            message(MessageRole.ASSISTANT, long + "🙂"),
            message(MessageRole.TOOL, "result"),
            message(MessageRole.USER, "synthetic").copy(isSynthetic = true),
            message(MessageRole.SYSTEM, "system"),
        )
        assertEquals(listOf(CardChatEntry("user", "hi"), CardChatEntry("assistant", long)), recentCardMessages(messages, 2))
    }

    @Test
    fun `queued requests cannot mutate state or dispatch actions after replacement or detach`() = runTest {
        var generation = 1L
        val h = harness(deferIo = true, generation = { generation })
        h.dispatcher.handle("1", "setState", """{"old":1}""")
        h.tap()
        h.dispatcher.handle("2", "compose", """{"text":"old"}""")
        generation++
        h.dispatcher.handle("3", "getState", null)
        testScheduler.advanceUntilIdle()
        assertEquals(mapOf("3" to (true to "{}")), h.responses)
        assertTrue(h.host.filled.isEmpty())
        h.dispatcher.handle("4", "setState", """{"old":2}""")
        h.dispatcher.detach()
        testScheduler.advanceUntilIdle()
        assertEquals(null, h.store.cardState("conv", "card"))
        assertFalse(h.responses.containsKey("4"))
    }

    @Test
    fun `slash writes propagate rejection without overwriting text or poisoning keys`() = runTest {
        val h = harness()
        h.dispatcher.handle("1", "triggerSlash", """{"command":"/setvar constructor 1"}""")
        h.dispatcher.handle("2", "triggerSlash", """{"command":"/setvar score abc"}""")
        h.dispatcher.handle("3", "triggerSlash", """{"command":"/addvar score 1"}""")
        assertFalse(h.responses.getValue("1").first)
        assertTrue(h.responses.getValue("2").first)
        assertFalse(h.responses.getValue("3").first)
        assertEquals("""{"score":"abc"}""", h.store.vars("conv").toString())
    }

    @Test
    fun `state round trip through the bridge`() = runTest {
        val h = harness()
        h.dispatcher.handle("1", "getState", null)
        assertEquals("{}", h.responses["1"]!!.second)
        assertTrue(h.responses["1"]!!.first)

        h.dispatcher.handle("2", "setState", """{"step":2}""")
        assertTrue(h.responses["2"]!!.first)

        h.dispatcher.handle("3", "getState", null)
        assertEquals("""{"step":2}""", h.responses["3"]!!.second)
    }

    @Test
    fun `compose requires a physical tap`() = runTest {
        val h = harness()
        h.dispatcher.handle("1", "compose", """{"text":"hello"}""")
        assertFalse(h.responses["1"]!!.first)
        assertTrue(h.host.filled.isEmpty())

        h.tap()
        h.dispatcher.handle("2", "compose", """{"text":"hello"}""")
        assertTrue(h.responses["2"]!!.first)
        assertEquals(listOf("hello" to true), h.host.filled)
    }

    @Test
    fun `requestSend is rejected while the assistant is generating`() = runTest {
        val h = harness()
        h.host.generating = true
        h.tap()
        h.dispatcher.handle("1", "requestSend", """{"text":"go on"}""")
        assertFalse(h.responses["1"]!!.first)
        assertTrue(h.ui.sendRequests.isEmpty())

        h.host.generating = false
        h.tap()
        h.dispatcher.handle("2", "requestSend", """{"text":"go on"}""")
        assertTrue(h.responses["2"]!!.first)
        assertEquals(listOf("go on"), h.ui.sendRequests)
    }

    @Test
    fun `external resources lock chat data and isolate state ids`() = runTest {
        val h = harness(allowExternal = true)
        h.dispatcher.handle("1", "getVars", null)
        assertFalse(h.responses["1"]!!.first)
        assertTrue(h.responses["1"]!!.second!!.contains("external"))

        h.dispatcher.handle("2", "setState", """{"a":1}""")
        assertTrue(h.responses["2"]!!.first)
        assertNotNull(h.store.cardState("conv", "ext:card"))
        assertEquals(null, h.store.cardState("conv", "card"))
    }

    @Test
    fun `oversized payload is rejected before parsing`() = runTest {
        val h = harness()
        val huge = "x".repeat(CARD_BRIDGE_MAX_PAYLOAD_BYTES)
        h.dispatcher.handle("1", "setState", """{"blob":"$huge"}""")
        assertFalse(h.responses["1"]!!.first)
    }

    @Test
    fun `cooldown blocks immediate repeat actions`() = runTest {
        val h = harness()
        h.tap()
        h.dispatcher.handle("1", "compose", """{"text":"a"}""")
        assertTrue(h.responses["1"]!!.first)

        h.tap()
        h.dispatcher.handle("2", "compose", """{"text":"b"}""")
        assertFalse(h.responses["2"]!!.first)

        h.now += CARD_ACTION_COOLDOWN_MILLIS
        h.tap()
        h.dispatcher.handle("3", "compose", """{"text":"c"}""")
        assertTrue(h.responses["3"]!!.first)
    }

    @Test
    fun `rate limit rejects bursts beyond twenty requests per second`() = runTest {
        val h = harness()
        repeat(CARD_BRIDGE_MAX_REQUESTS_PER_SECOND + 5) { index ->
            h.dispatcher.handle("r$index", "getState", null)
        }
        val rejected = h.responses.count { !it.value.first }
        assertEquals(5, rejected)
    }

    @Test
    fun `triggerSlash writes variables and returns values`() = runTest {
        val h = harness()
        h.dispatcher.handle("1", "triggerSlash", """{"command":"/setvar hp 3 | /getvar hp"}""")
        assertTrue(h.responses["1"]!!.first)
        val text = Json.parseToJsonElement(h.responses["1"]!!.second!!).jsonPrimitive.content
        assertEquals("3\n3", text)
        assertEquals("3", h.store.vars("conv")["hp"]!!.jsonPrimitive.content)
    }
}
