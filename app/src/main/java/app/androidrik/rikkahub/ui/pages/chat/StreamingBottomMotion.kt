package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Critically damped approach to a moving bottom edge. Keep only velocity: measure the actual
 * remaining gap again after every layout, including reflow and removal of the loading row.
 */
internal class StreamingBottomMotion {
    private var velocity = 0.0

    fun step(gapPx: Int, elapsedNanos: Long): Int {
        if (gapPx <= 0) {
            velocity = 0.0
            return 0
        }
        // A late frame should not spend an entire pause in one jump.
        val seconds = elapsedNanos.coerceIn(1L, 32_000_000L) / 1e9
        val decay = exp(-OMEGA * seconds)
        val slope = OMEGA * gapPx - velocity
        val remaining = (gapPx + slope * seconds) * decay
        val delta = (gapPx - remaining).roundToInt().coerceIn(1, gapPx)
        velocity = if (delta == gapPx) 0.0 else ((velocity + OMEGA * slope * seconds) * decay).coerceAtLeast(0.0)
        return delta
    }

    private companion object {
        const val OMEGA = 36.0
    }
}

/** A paced tail is valid only while the streaming tail still owns the layout. */
internal fun usePacedTailFollow(pacedTail: Boolean, hasSlicedTail: Boolean): Boolean =
    pacedTail && hasSlicedTail

/**
 * Sliced messages have no shared animateContentSize host. Move the viewport once per display
 * frame instead of animating each virtualized row or restarting a scroll on each parser update.
 * requestScrollToItem keeps the follow gesture detector free for actual user input.
 */
internal suspend fun LazyListState.followStreamingBottom(
    lastIndex: () -> Int,
    allowed: () -> Boolean,
) {
    val motion = StreamingBottomMotion()
    var previousFrame = 0L
    var unmeasuredTravel = 0
    while (allowed() && canScrollForward) {
        val frame = withFrameNanos { it }
        if (!allowed() || !canScrollForward) return
        val info = layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return
        val height = info.viewportSize.height
        val elapsed = if (previousFrame == 0L) 8_000_000L else frame - previousFrame
        previousFrame = frame
        val measured = last.offset + last.size + info.afterContentPadding - info.viewportEndOffset
        val hasTail = last.index == info.totalItemsCount - 1
        // A large tool result or replacement may be screens away. Do not scroll through the
        // entire document. For ordinary paragraph bursts the spacer soon comes into view.
        if (height <= 0 || measured > height || unmeasuredTravel >= height) {
            requestScrollToItem(lastIndex())
            return
        }
        val gap = if (hasTail) measured else maxOf(measured, height / 5)
        val step = motion.step(gap, elapsed)
        if (step == 0) {
            requestScrollToItem(lastIndex())
            return
        }
        unmeasuredTravel = if (hasTail) 0 else unmeasuredTravel + step
        requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset + step)
    }
}
