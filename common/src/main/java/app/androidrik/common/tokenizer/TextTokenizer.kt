package app.androidrik.common.tokenizer

/** A local text tokenizer. Counts are exact for this vocabulary, not a provider's request usage. */
interface TextTokenizer {
    val vocabSize: Int
    /** Changes with both data and implementation; persistent counts must be namespaced by this key. */
    val cacheKey: String
    fun count(text: String): Int
    fun encode(text: String): IntArray
    fun decode(ids: IntArray): String
    /** Complete, contiguous pre-token boundaries, including added tokens. */
    fun forEachPiece(text: String, consume: (start: Int, end: Int) -> Unit)

    /**
     * Counts exactly while allowing callers to persistently cache stable chunks via [countStable].
     *
     * [spans] are inclusive UTF-16 ranges in [text]. Each range gets at least 16 UTF-16
     * characters of context on either side (or [minimumContextChars], if larger), clamped
     * to the text. Every complete pre-token intersecting that window is
     * volatile, including matches arbitrarily longer than the context window. A boundary
     * after whitespace is also expanded through the next non-whitespace-ending match:
     * the regex's whitespace lookahead must not see an artificial end-of-input. Consecutive
     * matches with the same classification form one chunk; no regex match is ever split.
     * Thus the sum equals [count] provided [countStable] returns this tokenizer's exact
     * count for its argument. Volatile chunks bypass the callback and are counted here.
     *
     * Empty, reversed, negative or out-of-bounds ranges fall back to [count] for the whole
     * text, without invoking [countStable]. No spans means the whole nonempty text is stable.
     */
    fun countWithVolatileSpans(
        text: String,
        spans: List<IntRange>,
        minimumContextChars: Int = 16,
        /** Diagnostics only: (stableChars, volatileChars, chunks, splitNanos, countNanos) — no text. */
        onStats: ((Int, Int, Int, Long, Long) -> Unit)? = null,
        countStable: (String) -> Int,
    ): Int {
        if (spans.any { it.isEmpty() || it.first < 0 || it.last >= text.length }) {
            onStats?.invoke(-1, text.length, 0, 0L, 0L)
            return count(text)
        }
        if (text.isEmpty()) return 0
        if (spans.isEmpty()) {
            onStats?.invoke(text.length, 0, 1, 0L, 0L)
            return countStable(text)
        }

        val splitStarted = System.nanoTime()
        val context = minimumContextChars.coerceAtLeast(16).toLong()
        // Long arithmetic also makes Int.MAX_VALUE context safe. Merge overlapping windows
        // so a single forward scan of matches and windows suffices, even for unsorted spans.
        val windows = ArrayList<IntRange>()
        for (span in spans.sortedBy { it.first }) {
            val start = (span.first.toLong() - context).coerceAtLeast(0).toInt()
            val end = (span.last.toLong() + context).coerceAtMost(text.lastIndex.toLong()).toInt()
            val previous = windows.lastOrNull()
            if (previous != null && start.toLong() <= previous.last.toLong() + 1) {
                windows[windows.lastIndex] = previous.first..maxOf(previous.last, end)
            } else {
                windows += start..end
            }
        }

        val chunkStarts = ArrayList<Int>()
        val chunkEnds = ArrayList<Int>()
        val chunkVolatileFlags = ArrayList<Boolean>()

        fun appendChunk(start: Int, end: Int, volatile: Boolean) {
            val last = chunkStarts.lastIndex
            if (last >= 0 && chunkVolatileFlags[last] == volatile && chunkEnds[last] == start) {
                chunkEnds[last] = end
            } else {
                chunkStarts += start
                chunkEnds += end
                chunkVolatileFlags += volatile
            }
        }

        // Single streaming pass: classify each match against the volatile windows, fold
        // whitespace-lookahead groups, and accumulate chunk boundaries directly. Materialising
        // every MatchResult first (tens of thousands of objects for a 128KB prompt) was pure
        // overhead on top of the scan that already dominates the cost.
        var windowIndex = 0
        var groupStart = -1
        var groupEnd = -1
        var groupVolatile = false
        var previousEndsWithWhitespace = false
        forEachPiece(text) { matchStart, matchEnd ->
            while (windowIndex < windows.size && windows[windowIndex].last < matchStart) {
                windowIndex++
            }
            val volatile = windowIndex < windows.size && windows[windowIndex].first <= matchEnd - 1
            if (groupStart < 0) {
                groupStart = matchStart
                groupEnd = matchEnd
                groupVolatile = volatile
            } else if (previousEndsWithWhitespace) {
                groupEnd = matchEnd
                groupVolatile = groupVolatile || volatile
            } else {
                appendChunk(groupStart, groupEnd, groupVolatile)
                groupStart = matchStart
                groupEnd = matchEnd
                groupVolatile = volatile
            }
            val last = text.codePointBefore(matchEnd)
            previousEndsWithWhitespace = Character.isWhitespace(last) || Character.isSpaceChar(last) || last == 0x85
        }
        if (groupStart >= 0) appendChunk(groupStart, groupEnd, groupVolatile)

        val splitNanos = System.nanoTime() - splitStarted
        val countingStarted = System.nanoTime()
        var total = 0
        var stableChars = 0
        var volatileChars = 0
        for (index in chunkStarts.indices) {
            val chunk = text.substring(chunkStarts[index], chunkEnds[index])
            total += if (chunkVolatileFlags[index]) count(chunk) else countStable(chunk)
            if (chunkVolatileFlags[index]) volatileChars += chunk.length else stableChars += chunk.length
        }
        onStats?.invoke(stableChars, volatileChars, chunkStarts.size, splitNanos, System.nanoTime() - countingStarted)
        return total
    }

}
