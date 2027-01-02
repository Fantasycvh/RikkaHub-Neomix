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
    private var unmeasuredTravel = 0

    /** Null means the tail is too far away to chase. A sliced reply ends in footer + spacer. */
    fun viewportStep(measured: Int, rowsAfter: Int, height: Int, elapsedNanos: Long): Int? {
        // Distance already travelled during continuous appends is not distance still to go.
        // Once the final body row is visible, only its overhang can justify a full-screen jump.
        if (height <= 0 || measured > height || (rowsAfter > 2 && unmeasuredTravel >= height)) return null
        val gap = if (rowsAfter == 0) measured else maxOf(measured, height / 4)
        val delta = step(gap, elapsedNanos).coerceAtMost(maxOf(1, height / 10))
        unmeasuredTravel = if (rowsAfter <= 2) 0 else unmeasuredTravel + delta
        return delta
    }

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
    while (allowed() && canScrollForward) {
        val frame = withFrameNanos { it }
        if (!allowed() || !canScrollForward) return
        val info = layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return
        val height = info.viewportSize.height
        val elapsed = if (previousFrame == 0L) 8_000_000L else frame - previousFrame
        previousFrame = frame
        val measured = last.offset + last.size + info.afterContentPadding - info.viewportEndOffset
        val rowsAfter = info.totalItemsCount - last.index - 1
        val step = motion.viewportStep(measured, rowsAfter, height, elapsed)
        if (step == null || step == 0) {
            requestScrollToItem(lastIndex())
            return
        }
        requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset + step)
    }
}
