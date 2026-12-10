package app.androidrik.rikkahub.data.ai.worldbook

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isExternalNotice

/** A reduced worldbook entry input for the pure timing state machine. */
data class WorldBookTimingCandidate(
    val key: String,
    val signature: String,
    val sticky: Int = 0,
    val cooldown: Int = 0,
    val delay: Int = 0,
    val constantActive: Boolean = false,
    val keywordMatched: Boolean = false,
)

enum class WorldBookTimingDecision {
    INACTIVE,
    KEYWORD,
    CONSTANT,
    STICKY,
    COOLDOWN,
}

data class WorldBookTimingResult(
    val decisions: Map<String, WorldBookTimingDecision>,
    /** Null means there are no effects to persist. */
    val state: WorldBookTimingState?,
    val branchReset: Boolean,
)

/** Pure timing state machine. It performs no I/O and never mutates its inputs. */
object WorldBookTiming {
    fun evaluate(
        candidates: List<WorldBookTimingCandidate>,
        clock: List<WorldBookClockMessage>,
        previous: WorldBookTimingState?,
    ): WorldBookTimingResult {
        val count = clock.size
        val currentHash = historyHash(clock)
        val branchReset = previous != null && (
            previous.version != WorldBookTimingState.CURRENT_VERSION ||
                previous.messageCount < 0 || previous.messageCount > count ||
                historyHash(clock.take(previous.messageCount)) != previous.historyHash
            )
        val candidateByKey = candidates.associateBy { it.key }
        val effects = (if (branchReset) emptyMap() else previous?.effects.orEmpty())
            .filter { (key, effect) ->
                val candidate = candidateByKey[key] ?: return@filter false
                val elapsed = count.toLong() - effect.activatedAt.toLong()
                candidate.signature == effect.signature &&
                    !candidate.constantActive &&
                    (candidate.sticky > 0 || candidate.cooldown > 0) &&
                    effect.activatedAt >= 0 && elapsed >= 0 &&
                    elapsed <= candidate.sticky.coerceAtLeast(0).toLong() + candidate.cooldown.coerceAtLeast(0).toLong()
            }
            .toMutableMap()
        val decisions = LinkedHashMap<String, WorldBookTimingDecision>(candidates.size)

        candidates.forEach { candidate ->
            val sticky = candidate.sticky.coerceAtLeast(0).toLong()
            val cooldown = candidate.cooldown.coerceAtLeast(0).toLong()
            val effect = effects[candidate.key]

            if (candidate.constantActive) {
                // D5: delay remains the activation gate; constant entries never create effects.
                effects.remove(candidate.key)
                decisions[candidate.key] = if (candidate.delay <= 0 || count >= candidate.delay) {
                    WorldBookTimingDecision.CONSTANT
                } else {
                    WorldBookTimingDecision.INACTIVE
                }
                return@forEach
            }

            if (effect != null) {
                val elapsed = count.toLong() - effect.activatedAt.toLong()
                decisions[candidate.key] = when {
                    elapsed <= sticky -> WorldBookTimingDecision.STICKY
                    elapsed <= sticky + cooldown -> WorldBookTimingDecision.COOLDOWN
                    else -> WorldBookTimingDecision.INACTIVE
                }
                return@forEach
            }

            // delay gates only a fresh activation. Existing effects never re-check it.
            if (candidate.delay > 0 && count < candidate.delay) {
                decisions[candidate.key] = WorldBookTimingDecision.INACTIVE
            } else if (candidate.keywordMatched) {
                if (sticky > 0 || cooldown > 0) {
                    effects[candidate.key] = WorldBookTimingEffect(candidate.signature, count)
                }
                decisions[candidate.key] = WorldBookTimingDecision.KEYWORD
            } else {
                decisions[candidate.key] = WorldBookTimingDecision.INACTIVE
            }
        }

        val state = if (effects.isEmpty()) {
            null
        } else {
            WorldBookTimingState(
                version = WorldBookTimingState.CURRENT_VERSION,
                messageCount = count,
                historyHash = currentHash,
                effects = effects.toSortedMap(),
            )
        }
        return WorldBookTimingResult(decisions = decisions, state = state, branchReset = branchReset)
    }

    /** Build the full timing clock from committed text messages only. */
    fun clockFor(messages: List<UIMessage>): List<WorldBookClockMessage> = messages
        .asSequence()
        .filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }
        .filterNot { it.isSynthetic || it.isExternalNotice }
        .filter { message -> message.parts.any { it is UIMessagePart.Text && it.text.isNotBlank() } }
        .map { message -> WorldBookClockMessage(message.role.name.lowercase(), message.id.toString()) }
        .toList()

    /** Recover the frozen clock when an approval outlives its in-memory session. */
    fun clockForToolResume(
        messages: List<UIMessage>,
        previous: WorldBookTimingState,
    ): List<WorldBookClockMessage> {
        val clock = clockFor(messages)
        val throughLastUser = clock.indexOfLast { it.role == "user" } + 1
        // After session eviction/process recreation, a valid persisted prefix is the last frozen clock.
        val prefix = clock.take(previous.messageCount.coerceAtLeast(0))
        if (previous.version == WorldBookTimingState.CURRENT_VERSION &&
            previous.messageCount in throughLastUser..clock.size && historyHash(prefix) == previous.historyHash
        ) return prefix
        // No timed effects were persisted: omit the unfinished assistant/tool tail of this user turn.
        val lastUser = messages.indexOfLast { it.role == MessageRole.USER && !it.isSynthetic && !it.isExternalNotice }
        return clockFor(if (lastUser >= 0) messages.take(lastUser + 1) else emptyList())
    }

    /** SHA-256 of role + ":" + message id pairs in clock order. */
    fun historyHash(clock: List<WorldBookClockMessage>): String = sha256(
        clock.joinToString("\n") { it.role + ":" + it.messageId }
    )

    /** Stable signature helper for the entry fields that affect timing decisions. */
    fun signature(vararg fields: String): String = sha256(
        buildString {
            fields.forEach { field ->
                append(field.length)
                append(':')
                append(field)
                append(';')
            }
        }
    )

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
}
