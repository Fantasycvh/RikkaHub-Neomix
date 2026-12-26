package app.androidrik.rikkahub.data.cards

import app.androidrik.rikkahub.data.files.FileFolders
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.buildJsonObject

/** Per-card state ceiling (Yueby 实测限额). */
const val MAX_CARD_STATE_BYTES = 64 * 1024

/** Conversation-level `vars` ceiling. */
const val MAX_CARD_SESSION_VARS_BYTES = 128 * 1024

/** Whole `card_states/<conversationId>.json` ceiling. */
const val MAX_CARD_STATE_FILE_BYTES = 512 * 1024

/** Cards kept per conversation; older entries are evicted LRU-style. */
const val MAX_TRACKED_CARDS = 64

/** Maximum nesting accepted from card-provided JSON. */
const val MAX_CARD_STATE_JSON_DEPTH = 16

private const val FILE_VERSION = 1

/** Keys that can poison `Object.prototype` when the JSON reaches a JS runtime. */
internal val CARD_STATE_FORBIDDEN_KEYS = setOf("__proto__", "constructor", "prototype")

/** Result of a write into [CardStateStore]; [Rejected.reason] is shown to card authors. */
sealed interface CardStateWrite {
    data object Success : CardStateWrite

    data class Rejected(val reason: String) : CardStateWrite
}

/**
 * Persistent state for interactive HTML/SVG cards (package 4).
 *
 * One JSON document per conversation under `files/card_states/<conversationId>.json`:
 * `{"version":1,"cards":{"<cardId>":{"updatedAt":ms,"state":{...}}},"vars":{...}}`.
 *
 * Security posture (mirrors the bridge whitelist): every value read from a card is
 * size-limited, depth-limited and stripped of prototype-poisoning keys; writes go through
 * an atomic temp-file rename; a corrupt or oversized document is quarantined as `.corrupt`
 * instead of being silently overwritten.
 */
class CardStateStore(private val filesDir: File) {
    private val rootDir = File(filesDir, FileFolders.CARD_STATES)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun cardState(conversationId: String, cardId: String): JsonObject? = synchronized(lock) {
        load(conversationId).cards[cardId]?.state as? JsonObject
    }

    fun setCardState(conversationId: String, cardId: String, state: JsonElement): CardStateWrite =
        synchronized(lock) {
            if (state !is JsonObject) return CardStateWrite.Rejected("card state must be a JSON object")
            val sanitized = runCatching { CardStateJson.sanitize(state) }
                .getOrElse { return CardStateWrite.Rejected(it.message ?: "invalid card state") }
            sanitized as? JsonObject
                ?: return CardStateWrite.Rejected("card state must be a JSON object")
            val text = sanitized.toString()
            if (CardStateJson.byteSize(text) > MAX_CARD_STATE_BYTES) {
                return CardStateWrite.Rejected("card state exceeds $MAX_CARD_STATE_BYTES bytes")
            }
            val document = load(conversationId)
            val cards = document.cards.toMutableMap()
            cards[cardId] = StoredCard(updatedAt = System.currentTimeMillis(), state = sanitized)
            evictCards(cards)
            save(conversationId, document.copy(cards = cards))
        }

    fun vars(conversationId: String): JsonObject = synchronized(lock) {
        CardStateJson.toJsonObject(load(conversationId).vars)
    }

    /**
     * Merge (default) or replace conversation variables.
     *
     * Names are validated at this boundary: anything outside `[A-Za-z0-9_.-]{1,128}` is
     * rejected rather than silently stored under an unusable key.
     */
    fun updateVars(
        conversationId: String,
        patch: Map<String, JsonElement>,
        replace: Boolean = false,
    ): CardStateWrite = synchronized(lock) {
        writeVars(conversationId, load(conversationId), patch, replace)
    }

    private fun writeVars(
        conversationId: String,
        document: StoredConversation,
        patch: Map<String, JsonElement>,
        replace: Boolean,
    ): CardStateWrite {
        val invalid = patch.keys.firstOrNull { !CardStateJson.isValidVariableName(it) }
        if (invalid != null) return CardStateWrite.Rejected("invalid variable name: $invalid")
        val merged = runCatching {
            val sanitized = patch.mapValues { (_, value) -> CardStateJson.sanitize(value) }
            if (replace) sanitized else document.vars + sanitized
        }.getOrElse { return CardStateWrite.Rejected(it.message ?: "invalid variables") }
        val text = CardStateJson.toJsonObject(merged).toString()
        if (CardStateJson.byteSize(text) > MAX_CARD_SESSION_VARS_BYTES) {
            return CardStateWrite.Rejected("session vars exceed $MAX_CARD_SESSION_VARS_BYTES bytes")
        }
        return save(conversationId, document.copy(vars = merged))
    }

    /** A slash increment is a single transaction, even across different cards in the conversation. */
    internal fun incrementVariable(conversationId: String, name: String, delta: Double): JsonPrimitive =
        synchronized(lock) {
            val document = load(conversationId)
            val existing = document.vars[name]
            val current = if (existing == null) 0.0 else
                (existing as? JsonPrimitive)?.doubleOrNull ?: error("variable is not numeric")
            val result = current + delta
            require(result.isFinite()) { "variable must be finite" }
            val value = if (result % 1.0 == 0.0 && kotlin.math.abs(result) < 9e15) {
                JsonPrimitive(result.toLong())
            } else JsonPrimitive(result)
            val write = writeVars(conversationId, document, mapOf(name to value), replace = false)
            if (write is CardStateWrite.Rejected) error(write.reason)
            value
        }

    fun deleteConversation(conversationId: String) {
        synchronized(lock) {
            val file = fileFor(conversationId)
            legacyDocument(file.name)?.delete()
            File(rootDir, file.name + ".legacy").delete()
            if (file.exists()) file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
            File(file.parentFile, file.name + ".corrupt").delete()
        }
    }

    internal fun fileFor(conversationId: String): File {
        val safe = conversationId.takeIf { CONVERSATION_ID_PATTERN.matches(it) }
            ?: MessageDigest.getInstance("SHA-256")
                .digest(conversationId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        return File(rootDir, "$safe.json")
    }

    // Only the original writer's UUID and complete v1 envelope can identify root JSON as ours.
    private fun legacyDocument(name: String): File? {
        if (!LEGACY_NAME.matches(name)) return null
        val file = File(filesDir, name)
        if (!file.isFile || Files.isSymbolicLink(file.toPath()) || file.length() > MAX_CARD_STATE_FILE_BYTES) return null
        return runCatching {
            val raw = file.readText()
            val obj = Json.parseToJsonElement(raw) as? JsonObject ?: return null
            if (obj.keys != setOf("version", "cards", "vars")) return null
            file.takeIf { Json.decodeFromString<StoredConversation>(raw).version == FILE_VERSION }
        }.getOrNull()
    }

    internal fun legacyDocuments(): List<File> = synchronized(lock) {
        filesDir.list().orEmpty().mapNotNull(::legacyDocument)
    }

    private fun migrate(legacy: File) {
        check(!Files.isSymbolicLink(rootDir.toPath()))
        rootDir.mkdirs()
        val target = File(rootDir, legacy.name)
        // Restored state wins. Retain the previous copy without replaying it over a restore.
        val destination = if (target.exists()) File(rootDir, legacy.name + ".legacy") else target
        Files.move(legacy.toPath(), destination.toPath())
    }

    internal fun migrateBeforeBackup() = synchronized(lock) {
        legacyDocuments().forEach(::migrate)
    }

    private fun load(conversationId: String): StoredConversation {
        val file = fileFor(conversationId)
        if (file.isFile) {
            val current = if (file.length() <= MAX_CARD_STATE_FILE_BYTES) runCatching {
                json.decodeFromString<StoredConversation>(file.readText(Charsets.UTF_8))
            }.getOrNull() else null
            if (current != null) return current
            quarantine(file)
        }
        val legacy = legacyDocument(file.name)
            ?: File(rootDir, file.name + ".legacy").takeIf { it.isFile && it.length() <= MAX_CARD_STATE_FILE_BYTES }
            ?: return StoredConversation()
        val recovered = runCatching {
            json.decodeFromString<StoredConversation>(legacy.readText())
        }.getOrNull() ?: return StoredConversation()
        // Reads still work on a full disk. Keep the source if a move fails.
        runCatching {
            rootDir.mkdirs()
            Files.move(legacy.toPath(), file.toPath())
        }
        return recovered
    }

    private fun save(conversationId: String, document: StoredConversation): CardStateWrite {
        val sanitized = StoredConversation(
            cards = document.cards.mapValues { (_, card) ->
                card.copy(state = runCatching { CardStateJson.sanitize(card.state) }.getOrDefault(JsonNull))
            },
            vars = document.vars.mapValues { (_, value) ->
                runCatching { CardStateJson.sanitize(value) }.getOrDefault(JsonNull)
            },
        )
        val text = json.encodeToString(StoredConversation.serializer(), sanitized)
        if (CardStateJson.byteSize(text) > MAX_CARD_STATE_FILE_BYTES) {
            return CardStateWrite.Rejected("conversation card state exceeds $MAX_CARD_STATE_FILE_BYTES bytes")
        }
        val target = fileFor(conversationId)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        return runCatching {
            temp.writeText(text, Charsets.UTF_8)
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            CardStateWrite.Success
        }.getOrElse {
            temp.delete()
            CardStateWrite.Rejected(it.message ?: "failed to persist card state")
        }
    }

    private fun evictCards(cards: MutableMap<String, StoredCard>) {
        if (cards.size <= MAX_TRACKED_CARDS) return
        cards.entries
            .sortedBy { it.value.updatedAt }
            .take(cards.size - MAX_TRACKED_CARDS)
            .forEach { cards.remove(it.key) }
    }

    private fun quarantine(file: File) {
        runCatching {
            val corrupt = File(file.parentFile, file.name + ".corrupt")
            if (corrupt.exists()) corrupt.delete()
            file.renameTo(corrupt)
        }
    }

    private companion object {
        // Serialize backup migration with the DI singleton.
        val lock = Any()
        val LEGACY_NAME = Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}[.]json")
        val CONVERSATION_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

/** Pure JSON helpers shared by the store and its tests. */
object CardStateJson {
    private val variableName = Regex("[A-Za-z0-9_.-]{1,128}")

    fun isValidVariableName(name: String): Boolean = name !in CARD_STATE_FORBIDDEN_KEYS && variableName.matches(name)

    fun byteSize(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    /** Recursively drops [CARD_STATE_FORBIDDEN_KEYS] and enforces [MAX_CARD_STATE_JSON_DEPTH]. */
    fun sanitize(element: JsonElement, depth: Int = 0): JsonElement {
        require(depth <= MAX_CARD_STATE_JSON_DEPTH) { "JSON nesting exceeds $MAX_CARD_STATE_JSON_DEPTH" }
        return when (element) {
            is JsonObject -> buildJsonObject {
                for ((key, value) in element) {
                    if (key in CARD_STATE_FORBIDDEN_KEYS) continue
                    put(key, sanitize(value, depth + 1))
                }
            }

            is kotlinx.serialization.json.JsonArray ->
                kotlinx.serialization.json.JsonArray(element.map { sanitize(it, depth + 1) })

            else -> element
        }
    }

    fun toJsonObject(map: Map<String, JsonElement>): JsonObject = JsonObject(map)
}

@Serializable
private data class StoredConversation(
    val version: Int = FILE_VERSION,
    val cards: Map<String, StoredCard> = emptyMap(),
    val vars: Map<String, JsonElement> = emptyMap(),
)

@Serializable
private data class StoredCard(
    val updatedAt: Long = 0L,
    val state: JsonElement = JsonNull,
)
