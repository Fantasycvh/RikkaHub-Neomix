package app.androidrik.rikkahub.data.ai.worldbook

/**
 * One request's stable timing clock and mutable effect snapshot.
 * The same instance is reused for every tool-loop request in a turn, so timing
 * does not advance between intermediate tool calls.
 */
class WorldBookTimingSession(
    val clock: List<WorldBookClockMessage>,
    initialState: WorldBookTimingState = WorldBookTimingState(),
    private val onStateChanged: ((WorldBookTimingState?) -> Unit)? = null,
) {
    private var persistedState: WorldBookTimingState? = initialState.takeIf { it.effects.isNotEmpty() }

    val state: WorldBookTimingState
        get() = persistedState ?: WorldBookTimingState()

    fun evaluate(candidates: List<WorldBookTimingCandidate>): WorldBookTimingResult {
        val result = WorldBookTiming.evaluate(candidates, clock, persistedState)
        if (result.state != persistedState) {
            persistedState = result.state
            onStateChanged?.invoke(result.state)
        }
        return result
    }
}
