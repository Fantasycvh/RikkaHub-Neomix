package app.androidrik.rikkahub.ui.components.cards

import androidx.compose.runtime.staticCompositionLocalOf
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.common.text.truncateSafely
import app.androidrik.rikkahub.data.cards.CardStateStore
import app.androidrik.rikkahub.data.cards.CardStateWrite
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /**
     * 历史 TikZ「转为卡片」入口：默认只把提示词填入输入框（不自动发送）。
     * 聊天页可覆写以记录回填上下文，在新卡片生成后提供「原位替换 / 撤销」动作。
     */
    fun requestTikzConvert(text: String, tikzCode: String) {
        fillInput(text, false)
    }

    fun sendText(text: String)

    fun recentChatMessages(limit: Int): List<CardChatEntry>
}

internal val LocalCardChatHost = staticCompositionLocalOf<CardChatHost?> { null }

/** Expose only the visible conversation roles, never system instructions, tool output or synthetic turns. */
internal fun recentCardMessages(messages: List<UIMessage>, limit: Int): List<CardChatEntry> =
    messages.asReversed().asSequence()
        .filter { !it.isSynthetic && (it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT) }
        .take(limit.coerceIn(1, CARD_CHAT_MESSAGE_LIMIT))
        .mapNotNull { message ->
            val text = message.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }.trim()
            if (text.isBlank()) null else CardChatEntry(
                role = message.role.name.lowercase(),
                text = text.truncateSafely(CARD_CHAT_MESSAGE_MAX_CHARS),
            )
        }.toList().asReversed()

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
    private val serial = Mutex()
    private var inFlight = 0

    @Volatile
    private var detached = false

    /** Card left the screen: drop in-flight responses and refuse new requests. */
    fun detach() {
        detached = true
        authorization.onDetached()
        cooldown.reset()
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
        // handle() runs on Main. Admit in call order, including setState followed by getState.
        // Keep accounting and delivery on the same thread as detach and document replacement.
        scope.launch(mainDispatcher) {
            try {
                val response = runCatching {
                    withTimeout(CARD_BRIDGE_TIMEOUT_MILLIS) {
                        serial.withLock {
                            withContext(ioDispatcher) {
                                check(alive()) { "card is not active" }
                                execute(method, payload, alive)
                            }
                        }
                    }
                }.getOrElse { failure ->
                    reject(failure.message ?: "card bridge error")
                }
                if (alive()) responder(requestId, response.ok, response.payload)
            } finally {
                inFlight--
            }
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
            "toast" -> toast(payload, alive)
            "expand" -> requireUserAction(alive) { ui.expandCard() }
            "compose" -> compose(payload, alive)
            "requestSend" -> requestSend(payload, alive)
            "getVars" -> getVars()
            "setVars" -> setVars(payload)
            "getChatMessages" -> getChatMessages(payload, alive)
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

    private suspend fun toast(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val message = payload.stringField("text").take(CARD_TOAST_MAX_CHARS)
        if (message.isBlank()) return reject("toast requires a message")
        withContext(mainDispatcher) { if (alive()) host.toast(message) }
        return BridgeResponse(ok = true, payload = "true")
    }

    private suspend fun compose(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val text = payload.stringField("text")
        if (text.isBlank()) return reject("compose requires text")
        val replace = payload.boolField("replace", default = true)
        return requireUserAction(alive) { host.fillInput(text, replace) }
    }

    private suspend fun requestSend(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        val text = payload.stringField("text")
        if (text.isBlank()) return reject("requestSend requires text")
        if (isGenerating()) return reject("cannot send while the assistant is responding")
        return requireUserAction(alive) { ui.requestSend(text) }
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

    private suspend fun getChatMessages(payload: JsonElement?, alive: () -> Boolean): BridgeResponse {
        privacyLock()?.let { return it }
        val requested = payload.intField("limit", default = CARD_CHAT_MESSAGE_LIMIT)
            .coerceIn(1, CARD_CHAT_MESSAGE_LIMIT)
        val entries = withContext(mainDispatcher) { if (alive()) host.recentChatMessages(requested) else emptyList() }
        val array = buildJsonArray {
            entries.take(requested).forEach { entry ->
                add(
                    buildJsonObject {
                        put("role", JsonPrimitive(entry.role))
                        put("text", JsonPrimitive(entry.text.truncateSafely(CARD_CHAT_MESSAGE_MAX_CHARS)))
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
            if (!alive()) return reject("card is not active")
            when (command.name) {
                "echo" -> {
                    val text = command.argument.take(CARD_TOAST_MAX_CHARS)
                    withContext(mainDispatcher) { if (alive()) host.toast(text) }
                    output += text
                }

                "send" -> {
                    if (isGenerating()) return reject("cannot send while the assistant is responding")
                    val restricted = requireUserAction(alive) {
                        ui.requestSend(command.argument)
                    }
                    if (!restricted.ok) return restricted
                    output += "send requested"
                }

                "setinput" -> {
                    val restricted = requireUserAction(alive) {
                        host.fillInput(command.argument, true)
                    }
                    if (!restricted.ok) return restricted
                    output += "input filled"
                }

                "getvar" -> {
                    val value = stateStore.vars(conversationId)[command.argument]
                    output += value?.let(::stringify) ?: ""
                }

                "setvar" -> {
                    val write = stateStore.updateVars(conversationId, mapOf(command.variableName to parseValue(command.valueExpression)))
                    if (write is CardStateWrite.Rejected) return reject(write.reason)
                    output += command.valueExpression
                }

                "addvar" -> {
                    val delta = command.valueExpression.toDoubleOrNull()
                        ?: return reject("/addvar requires a numeric delta")
                    val stored = stateStore.incrementVariable(conversationId, command.variableName, delta)
                    output += stringify(stored)
                }
            }
        }
        return BridgeResponse(ok = true, payload = JsonPrimitive(output.joinToString("\n")).toString())
    }

    private suspend fun requireUserAction(alive: () -> Boolean, action: () -> Unit): BridgeResponse =
        withContext(mainDispatcher) {
            if (!alive()) return@withContext reject("card is not active")
            if (!authorization.consume()) return@withContext reject("action requires a tap on the card")
            if (!cooldown.tryAcquire()) return@withContext reject("action is cooling down")
            action()
            BridgeResponse(ok = true, payload = "true")
        }

    private fun privacyLock(): BridgeResponse? {
        if (!allowExternalResources) return null
        return reject("chat data is unavailable while external card resources are enabled")
    }

    /** `ext:` keeps externally-loaded cards from reading state written by offline cards. */
    private fun effectiveCardId(): String =
        if (allowExternalResources) "ext:$cardStateId" else cardStateId

    private fun allowRequest(now: Long): Boolean {
        while (requestTimes.isNotEmpty() && now - requestTimes.first() > 1_000L) {
            requestTimes.removeFirst()
        }
        if (requestTimes.size >= CARD_BRIDGE_MAX_REQUESTS_PER_SECOND || inFlight >= CARD_BRIDGE_MAX_IN_FLIGHT) return false
        requestTimes.addLast(now)
        return true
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
