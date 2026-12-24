package app.androidrik.rikkahub.ui.components.message

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.roundToInt

/**
 * UI-only playback of append-only snapshots. Each new span contributes a short, eased ramp
 * to the visible length. Overlapping ramps add their velocities, so a new packet neither
 * restarts an animation nor pushes back the deadline for text we already have.
 */
internal class StreamingTextPacer(initial: String) {
    private class Span(val size: Int, val startMs: Long, val durationMs: Long)

    private val spans = ArrayDeque<Span>()
    private val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT)
    private var target = initial
    private var settled = initial.length
    private var visible = initial.length
    private var lastArrival: Long? = null
    private var interval = 65.0
    private var lastDraw: Long? = null

    val pending: Boolean get() = visible < target.length

    /** Existing content is never replayed. Any replacement invalidates all old queued spans. */
    fun advance(text: String, nowMs: Long): Int {
        val minFrameMs = when {
            text.length >= 16_000 -> 96
            text.length >= 4_000 -> 64
            else -> 32
        }
        if (text !== target && text != target) {
            if (!text.startsWith(target)) {
                spans.clear()
                lastArrival = null
                interval = 65.0
                lastDraw = null
                target = text
                visible = text.length
                settled = visible
                return visible
            }
            val gap = lastArrival?.let { nowMs - it } ?: MAX_DELAY_MS
            val resume = gap >= MAX_DELAY_MS
            interval = if (resume) 65.0 else interval + (gap.coerceIn(16L, 180L) - interval) * 0.25
            val added = text.length - target.length
            target = text
            boundaries.setText(text)
            // Slow single-token output should not wait for a full buffer after an idle period.
            val immediate = if (resume && spans.isEmpty()) minOf(added, 1) else 0
            settled += immediate
            if (added > immediate) {
                // Reserve one display interval for the final sample. Forcing a second draw at
                // each packet's deadline would defeat the long-document cadence limit.
                val duration = (110 + interval * 1.25 + minOf(added, 96)).toLong()
                    .coerceAtMost(MAX_DELAY_MS - minFrameMs)
                spans.addLast(Span(added - immediate, nowMs, duration))
            }
            lastArrival = nowMs
        }

        // Preserve the long-document parser's reduced update frequency. On a missed frame
        // jump to elapsed time rather than scheduling catch-up renders.
        if (lastDraw?.let { nowMs - it < minFrameMs } == true && spans.isNotEmpty()) return visible

        var progress = settled.toDouble()
        val iterator = spans.iterator()
        while (iterator.hasNext()) {
            val span = iterator.next()
            val elapsed = nowMs - span.startMs
            if (elapsed >= span.durationMs) {
                settled += span.size
                progress += span.size
                iterator.remove()
            } else {
                val t = elapsed.toDouble() / span.durationMs
                progress += span.size * t * t * (3 - 2 * t)
            }
        }
        val end = progress.roundToInt().coerceIn(visible, target.length)
        val safeEnd = if (end == target.length || end == visible || boundaries.isBoundary(end)) end
            else boundaries.preceding(end).coerceAtLeast(visible)
        if (safeEnd > visible) {
            lastDraw = nowMs
            visible = safeEnd
        }
        // Rounding may reach the final character slightly before the last ramp expires.
        if (!pending) {
            spans.clear()
            settled = visible
        }
        return visible
    }

    private companion object {
        const val MAX_DELAY_MS = 320L
    }
}
