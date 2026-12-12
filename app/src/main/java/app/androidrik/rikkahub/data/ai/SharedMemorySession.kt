package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.semanticRole
import app.androidrik.rikkahub.data.ai.tools.SHARED_RESULT_IDS
import app.androidrik.rikkahub.data.db.dao.SharedMemoryPath
import app.androidrik.rikkahub.data.model.AssistantMemory
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

internal class SharedMemoryChanged : IllegalStateException(
    "Shared memory access changed during this reply. Please retry.",
)

/** A restarted approval or a regenerated historical turn can outlive its in-memory scheduled owner. */
internal fun List<UIMessage>.hasScheduledMemoryTrigger(): Boolean {
    for (message in asReversed()) {
        if (message.annotations.any { it is UIMessageAnnotation.ScheduledTrigger }) return true
        if (!message.isSynthetic && !message.isContextCheckpoint && message.semanticRole == MessageRole.USER) return false
    }
    return false
}

/**
 * One ordinary chat generation or prompt inspection. Never shared across assistants or turns.
 * Membership and grant nonces prevent leave/rejoin or revoke/regrant from reviving old tool output.
 */
class SharedMemorySession internal constructor(
    internal val entries: List<AssistantMemory>,
    paths: List<SharedMemoryPath>,
    private val refresh: suspend () -> List<SharedMemoryPath>,
) {
    private val byId = entries.associateBy { it.id }
    private val initial = paths.groupBy({ it.publicId }, { it.token() })
    private var allowed = initial
    private val replayed = mutableSetOf<Map<String, List<String>>>()
    internal var used = false
        private set

    init {
        require(entries.all { it.sharedReadOnly } && byId.size == entries.size && initial.keys == byId.keys)
    }

    internal fun markUsed() {
        used = true
    }

    internal fun allowsReplay(access: Map<String, List<String>>): Boolean =
        access.isNotEmpty() && access.all { (id, tokens) ->
            val live = allowed[id] ?: return@all false
            tokens.any { it in live }
        }

    internal fun recordReplay(access: Map<String, List<String>>) {
        replayed += access
        markUsed()
    }

    /** The assembled prompt may contain old text. Never dispatch it after the last valid path disappears. */
    internal suspend fun verify() {
        val live = refresh().groupBy({ it.publicId }, { it.token() })
        allowed = initial.mapValues { (id, tokens) -> tokens.intersect(live[id].orEmpty().toSet()).toList() }
        if (allowed.values.any { it.isEmpty() } || replayed.any { !allowsReplay(it) }) throw SharedMemoryChanged()
    }

    internal suspend fun read(id: String): AssistantMemory? {
        val entry = byId[id] ?: return null
        verify()
        return entry
    }

    internal suspend fun search(owned: List<AssistantMemory>, query: String, limit: Int): List<AssistantMemory> {
        verify()
        return rankMemoriesForSearch(owned + entries, memoryQueryTokens(query), limit)
    }

    internal fun isShared(id: String?) = id in byId

    /** Consume the typed local receipt before the normal tool budget can truncate the result. */
    internal fun bind(
        tool: UIMessagePart.Tool,
        output: List<UIMessagePart>,
    ): Pair<UIMessagePart.Tool, List<UIMessagePart>> {
        if (tool.toolName != ENTRY_MEMORY_TOOL) return tool to output
        val text = output.singleOrNull() as? UIMessagePart.Text ?: return tool to output
        val receipt = text.metadata?.get(SHARED_RESULT_IDS) ?: return tool to output
        val access = receipt.jsonArray.associate { token ->
            val id = token.jsonPrimitive.content
            id to allowed.getValue(id)
        }
        check(allowsReplay(access))
        markUsed()
        return tool.copy(sharedMemoryAccess = access) to listOf(text.copy(metadata = null))
    }
}
