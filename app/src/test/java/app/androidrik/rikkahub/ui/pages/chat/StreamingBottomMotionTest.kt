package app.androidrik.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingBottomMotionTest {
    @Test fun burstyLayoutGrowthKeepsMovingBetweenParserSamples() {
        // Varying heights and irregular intervals, including a table and a missed frame.
        val growth = mapOf(0 to 212, 64 to 128, 96 to 48, 160 to 48, 240 to 106, 304 to 154, 432 to 272)
        for (interval in listOf(8, 16)) {
            val motion = StreamingBottomMotion()
            var gap = 0
            var movingFrames = 0
            for (time in 0..720 step interval) {
                gap += growth[time] ?: 0
                val step = motion.step(gap, interval * 1_000_000L)
                assertTrue(step in 0..gap)
                assertTrue("Jumped by $step at $time", step < 90)
                if (step > 0) movingFrames++
                gap -= step
            }
            assertTrue(movingFrames >= 30)
            assertEquals(0, gap)
        }
    }

    @Test fun changingTargetPreservesSpeedButNeverOvershootsOrUsesIdleTime() {
        val motion = StreamingBottomMotion()
        val first = motion.step(180, 16_000_000L)
        assertTrue(motion.step(180, 16_000_000L) > first)
        assertEquals(2, motion.step(2, 16_000_000L))
        assertEquals(0, motion.step(-10, 16_000_000L))
        assertEquals(first, motion.step(180, 16_000_000L))
        assertTrue(motion.step(180, 1_000_000_000L) in 1..120)
        assertEquals(1, motion.step(1, 8_000_000L))
    }

    @Test fun pacedFollowerStopsWhenTailOwnershipChanges() {
        assertTrue(usePacedTailFollow(pacedTail = true, hasSlicedTail = true))
        assertTrue(!usePacedTailFollow(pacedTail = false, hasSlicedTail = true))
        assertTrue(!usePacedTailFollow(pacedTail = true, hasSlicedTail = false))
    }
}
