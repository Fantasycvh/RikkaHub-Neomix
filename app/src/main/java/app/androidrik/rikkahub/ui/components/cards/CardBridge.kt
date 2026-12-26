package app.androidrik.rikkahub.ui.components.cards

import androidx.compose.runtime.staticCompositionLocalOf
import app.androidrik.rikkahub.data.cards.CardStateStore
import app.androidrik.rikkahub.data.cards.CardStateWrite
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val CARD_BRIDGE_MAX_REQUESTS_PER_SECOND = 20
internal const val CARD_BRIDGE_MAX_IN_FLIGHT = 20
internal const val CARD_BRIDGE_MAX_PAYLOAD_BYTES = 64 * 1024
internal const val CARD_BRIDGE_MAX_BRACKET_DEPTH = 18
internal const val CARD_BRIDGE_TIMEOUT_MILLIS = 10_000L
internal const val CARD_CHAT_MESSAGE_LIMIT = 20
internal const val CARD_CHAT_MESSAGE_MAX_CHARS = 2_000
internal const val CARD_TOAST_MAX_CHARS = 500

internal data class CardChatEntry(
    val role: String,
    val text: String,
)

/**
 * Page-level services a card can reach (package 4 §7.2).
 *
 * Provided once per chat page by `ChatPage`; the card layer never touches the ViewModel,
 * the input state or the repository directly.
 */
internal interface CardChatHost {
    val conversationId: String
    val stateStore: CardStateStore
    val enableCommunityCompat: Boolean

    fun isGenerating(): Boolean

    fun toast(message: String)

    fun fillInput(text: String, replace: Boolean)

    fun sendText(text: String)

    fun recentChatMessages(limit: Int): List<CardChatEntry>
}

internal val LocalCardChatHost = staticCompositionLocalOf<CardChatHost?> { null }

/** UI-only actions owned by the card host composable. */
internal interface CardBridgeUi {
    fun expandCard()

    fun requestSend(text: String)
}

/** Everything a single card instance needs to expose the bridge (null = bridge disabled). */
internal data class CardInteractionSpec(
    val host: CardChatHost,
    val cardStateId: String,
    val allowExternalResources: Boolean,
    val enableCommunityCompat: Boolean,
    val ui: CardBridgeUi,
)

/** Payload too deeply nested to be worth parsing; checked before `JSON.parse` in JS-land. */
internal fun maxJsonBracketDepth(raw: String): Int {
    var depth = 0
    var max = 0
    var inString = false
    var escaped = false
    for (ch in raw) {
        if (inString) {
            when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == '"' -> inString = false
            }
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{', '[' -> {
                depth++
                if (depth > max) max = depth
            }

            '}', ']' -> if (depth > 0) depth--
        }
    }
    return max
}

/**
 * Guarded dispatcher behind `window.RikkaCard` / `window.TavernHelper`.
 *
 * All entry points are fail-closed: unknown methods, oversized payloads, deeply nested
 * JSON, rate-limit overflow and side effects without a fresh physical tap are rejected with
 * a readable error. Responses are dropped when the card document was reloaded or the card
 * left the screen ([isAlive]).
 */
internal class CardBridgeDispatcher(
    private val conversationId: String,
    private val cardStateId: String,
    private val allowExternalResources: Boolean,
    private val stateStore: CardStateStore,
    private val host: CardChatHost,
    private val ui: CardBridgeUi,
    private val authorization: CardClickAuthorization,
    private val cooldown: CardActionCooldown,
    private val isGenerating: () -> Boolean,
    private val isAttached: () -> Boolean,
    private val documentGeneration: () -> Long,
    private val scope: CoroutineScope,
    private val responder: (requestId: String, ok: Boolean, payloadJson: String?) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val requestTimes = ArrayDeque<Long>()
    private var inFlight = 0

    @Volatile
    private var detached = false

    /** Card left the screen: drop in-flight responses and refuse new requests. */
    fun detach() {
        detached = true
        authorization.onDetached()
        cooldown.reset()
    }

    /** Card is on screen again (pool wake / re-attach). */
    fun attach() {
        detached = false
    }

    fun handle(requestId: String, method: String, payload: String?) {
        val generation = documentGeneration()
        val alive = { !detached && isAttached() && documentGeneration() == generation }
        if (!alive()) {
            respond(requestId, ok = false, message = "card is not active")
            return
        }
        if (!allowRequest(clock())) {
            respond(requestId, ok = false, message = "too many card requests")
            return
        }
        if (payload != null) {
            if (payload.toByteArray(Charsets.UTF_8).size > CARD_BRIDGE_MAX_PAYLOAD_BYTES) {
                respond(requestId, ok = false, message = "payload is too large")
                return
            }
            if (maxJsonBracketDepth(payload) > CARD_BRIDGE_MAX_BRACKET_DEPTH) {
                respond(requestId, ok = false, message = "payload is nested too deeply")
                return
            }
        }
        inFlight++
        scope.launch(ioDispatcher) {
            val result = runCatching {
                withTimeout(CARD_BRIDGE_TIMEOUT_MILLIS) { execute(method, payload, alive) }
            }
            inFlight--
            val response = if (!alive()) {
                BridgeResponse(ok = false, payload = JsonPrimitive("card is not active").toString())
            } else {
                result.getOrElse { failure ->
                    BridgeResponse(
                        ok = false,
                        payload = JsonPrimitive(failure.message ?: "card bridge error").toString(),
                    )
                }
            }
            responder(requestId, response.ok, response.payload)
        }
    }

    private suspend fun execute(
        method: String,
        rawPayload: String?,
        alive: () -> Boolean,
    ): BridgeResponse {
        val payload = rawPayload?.let { raw ->
            runCatching { json.parseToJsonElement(raw) }.getOrNull()
        }
        val response = when (method) {
            "getState" -> getState()
            "setState" -> setState(payload)
            "toast" -> toast(payload)
            "expand" -> requireUserAction(alive) { withContext(mainDispatcher) { ui.expandCard() } }
            "compose" -> compose(payload, alive)
            "requestSend" -> requestSend(payload, alive)
            "getVars" -> getVars()
            "setVars" -> setVars(payload)
            "getChatMessages" -> getChatMessages(payload)
            "triggerSlash" -> triggerSlash(payload, alive)
            else -> reject("unsupported card method: $method")
        }
        return response
    }

    private fun getState(): BridgeResponse {
        val state = stateStore.cardState(conversationId, effectiveCardId()) ?: buildJsonObject { }
        return BridgeResponse(ok = true, payload = state.toString())
    }

    private fun setState(payload: JsonElement?): BridgeResponse {
        if (payload !is JsonObject) return reject("setState expects a JSON object")
        return when (val result = stateStore.setCardState(conversationId, effectiveCardId(), payload)) {
            is CardStateWrite.Success -> BridgeResponse(ok = true, payload = "true")
            is CardStateWrite.Rejected -> reject(result.reason)
        }
    }

    private suspend fun toast(payload: JsonElement?): BridgeResponse {
        val message = payload.stringField("text").take(CARD_TOAST_MAX_CHARS)
        if (message.isBlank()) return reject("toast requires a message")
        withContext(mainDispatcher) { host.toast(message) }
        return BridgeResponse(ok = true, payload = "true")
    }

    private suspend fun compose(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val text = payload.stringField("text")
        if (text.isBlank()) return reject("compose requires text")
        val replace = payload.boolField("replace", default = true)
        return requireUserAction(alive) { withContext(mainDispatcher) { host.fillInput(text, replace) } }
    }

    private suspend fun requestSend(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val text = payload.stringField("text")
        if (text.isBlank()) return reject("requestSend requires text")
        if (isGenerating()) return reject("cannot send while the assistant is responding")
        return requireUserAction(alive) { withContext(mainDispatcher) { ui.requestSend(text) } }
    }

    private fun getVars(): BridgeResponse {
        privacyLock()?.let { return it }
        return BridgeResponse(ok = true, payload = stateStore.vars(conversationId).toString())
    }

    private fun setVars(payload: JsonElement?): BridgeResponse {
        privacyLock()?.let { return it }
        val vars = payload?.jsonObject?.get("vars") as? JsonObject
            ?: return reject("setVars expects {vars: {...}}")
        val replace = payload.boolField("replace", default = false)
        return when (val result = stateStore.updateVars(conversationId, vars, replace)) {
            is CardStateWrite.Success -> BridgeResponse(ok = true, payload = "true")
            is CardStateWrite.Rejected -> reject(result.reason)
        }
    }

    private suspend fun getChatMessages(payload: JsonElement?): BridgeResponse {
        privacyLock()?.let { return it }
        val requested = payload.intField("limit", default = CARD_CHAT_MESSAGE_LIMIT)
            .coerceIn(1, CARD_CHAT_MESSAGE_LIMIT)
        val entries = withContext(mainDispatcher) { host.recentChatMessages(requested) }
        val array = buildJsonArray {
            entries.take(requested).forEach { entry ->
                add(
                    buildJsonObject {
                        put("role", JsonPrimitive(entry.role))
                        put("text", JsonPrimitive(entry.text.take(CARD_CHAT_MESSAGE_MAX_CHARS)))
                    },
                )
            }
        }
        return BridgeResponse(ok = true, payload = array.toString())
    }

    private suspend fun triggerSlash(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val raw = payload.stringField("command")
        if (raw.isBlank()) return reject("triggerSlash requires a command")
        val commands = try {
            CardSlashParser.parse(raw)
        } catch (error: CardSlashException) {
            return reject(error.message ?: "invalid slash command")
        }
        if (allowExternalResources && commands.any { it.name in CardSlashParser.VARIABLE_COMMANDS }) {
            return reject("chat variables are unavailable while external card resources are enabled")
        }
        val output = mutableListOf<String>()
        for (command in commands) {
            when (command.name) {
                "echo" -> {
                    val text = command.argument.take(CARD_TOAST_MAX_CHARS)
                    withContext(mainDispatcher) { host.toast(text) }
                    output += text
                }

                "send" -> {
                    if (isGenerating()) return reject("cannot send while the assistant is responding")
                    val restricted = requireUserAction(alive) {
                        withContext(mainDispatcher) { ui.requestSend(command.argument) }
                    }
                    if (!restricted.ok) return restricted
                    output += "send requested"
                }

                "setinput" -> {
                    val restricted = requireUserAction(alive) {
                        withContext(mainDispatcher) { host.fillInput(command.argument, true) }
                    }
                    if (!restricted.ok) return restricted
                    output += "input filled"
                }

                "getvar" -> {
                    val value = stateStore.vars(conversationId)[command.argument]
                    output += value?.let(::stringify) ?: ""
                }

                "setvar" -> {
                    stateStore.updateVars(conversationId, mapOf(command.variableName to parseValue(command.valueExpression)))
                    output += command.valueExpression
                }

                "addvar" -> {
                    val current = stateStore.vars(conversationId)[command.variableName]
                        ?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val delta = command.valueExpression.toDoubleOrNull()
                        ?: return reject("/addvar requires a numeric delta")
                    val result = current + delta
                    val stored: JsonElement = if (result % 1.0 == 0.0 && kotlin.math.abs(result) < 9e15) {
                        JsonPrimitive(result.toLong())
                    } else {
                        JsonPrimitive(result)
                    }
                    stateStore.updateVars(
                        conversationId,
                        mapOf(command.variableName to stored),
                    )
                    output += stringify(stored)
                }
            }
        }
        return BridgeResponse(ok = true, payload = JsonPrimitive(output.joinToString("\n")).toString())
    }

    private suspend fun requireUserAction(alive: () -> Boolean, action: suspend () -> Unit): BridgeResponse {
        if (!alive()) return reject("card is not active")
        if (!authorization.consume()) return reject("action requires a tap on the card")
        if (!cooldown.tryAcquire()) return reject("action is cooling down")
        action()
        return BridgeResponse(ok = true, payload = "true")
    }

    private fun privacyLock(): BridgeResponse? {
        if (!allowExternalResources) return null
        return reject("chat data is unavailable while external card resources are enabled")
    }

    /** `ext:` keeps externally-loaded cards from reading state written by offline cards. */
    private fun effectiveCardId(): String =
        if (allowExternalResources) "ext:$cardStateId" else cardStateId

    private fun allowRequest(now: Long): Boolean {
        requestTimes.addLast(now)
        while (requestTimes.isNotEmpty() && now - requestTimes.first() > 1_000L) {
            requestTimes.removeFirst()
        }
        return requestTimes.size <= CARD_BRIDGE_MAX_REQUESTS_PER_SECOND && inFlight < CARD_BRIDGE_MAX_IN_FLIGHT
    }

    private fun respond(requestId: String, ok: Boolean, message: String) {
        responder(requestId, ok, JsonPrimitive(message).toString())
    }

    private fun reject(message: String): BridgeResponse =
        BridgeResponse(ok = false, payload = JsonPrimitive(message).toString())

    private fun stringify(element: JsonElement): String = when (element) {
        is JsonPrimitive -> element.content
        else -> element.toString()
    }

    private fun parseValue(raw: String): JsonElement {
        raw.toLongOrNull()?.let { return JsonPrimitive(it) }
        raw.toDoubleOrNull()?.let { return JsonPrimitive(it) }
        if (raw == "true" || raw == "false") return JsonPrimitive(raw.toBooleanStrict())
        return JsonPrimitive(raw)
    }

    private data class BridgeResponse(val ok: Boolean, val payload: String?)
}

private fun JsonElement?.stringField(name: String): String {
    val element = this as? JsonObject ?: return this?.jsonPrimitive?.contentOrNull ?: ""
    val value = element[name]
    return when (value) {
        is JsonPrimitive -> value.content
        is JsonArray -> value.joinToString("") { it.jsonPrimitive.contentOrNull ?: "" }
        else -> ""
    }
}

private fun JsonElement?.boolField(name: String, default: Boolean): Boolean {
    val element = this as? JsonObject ?: return default
    return element[name]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: default
}

private fun JsonElement?.intField(name: String, default: Int): Int {
    val element = this as? JsonObject ?: return default
    return element[name]?.jsonPrimitive?.intOrNull ?: default
}

private val JsonPrimitive.contentOrNull: String?
    get() = runCatching { content }.getOrNull()
