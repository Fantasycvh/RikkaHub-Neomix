package app.androidrik.rikkahub.data.ai.worldbook

import kotlinx.serialization.Serializable

/**
 * One committed user/assistant message in the worldbook timing clock.
 * System, tool, summary, and temporary messages are intentionally excluded.
 */
@Serializable
data class WorldBookClockMessage(
    val role: String,
    val messageId: String,
)

/** A persisted activation point for a timed worldbook entry. */
@Serializable
data class WorldBookTimingEffect(
    val signature: String,
    val activatedAt: Int,
)

/** Conversation-local timing state. The repository treats malformed/unsupported data as empty. */
@Serializable
data class WorldBookTimingState(
    val version: Int = CURRENT_VERSION,
    val messageCount: Int = 0,
    val historyHash: String = "",
    val effects: Map<String, WorldBookTimingEffect> = emptyMap(),
) {
    companion object {
        const val CURRENT_VERSION = 1
        const val MAX_SERIALIZED_BYTES = 256 * 1024
    }
}
