package app.androidrik.rikkahub.ui.components.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StreamingTextPacerTest {
    @Test fun finalPacketDrainsWithoutAJumpOrAnIdleTail() {
        for (prefix in listOf("", "x".repeat(4500), "x".repeat(16_000))) {
            val pacer = StreamingTextPacer(prefix)
            val start = prefix + "字".repeat(96)
            pacer.advance(start, 0)
            val last = pacer.advance(start, 32)
            val end = start + "末".repeat(180)
            val samples = (48L..208L step 16L).map { pacer.advance(end, it, finishing = true) }
            // Finishing shortens long documents' display interval to 48 ms. Pending
            // letters of the first packet may appear, but the new packet starts at zero.
            val control = StreamingTextPacer(prefix)
            control.advance(start, 0)
            control.advance(start, 32)
            assertEquals(control.advance(start, 48, finishing = true), samples.first())
            assertTrue(samples.first() in last..start.length)
            assertTrue(samples.zipWithNext().all { (a, b) -> b >= a })
            assertTrue(samples.zipWithNext().all { (a, b) -> b - a < (end.length - last) / 2 })
            assertTrue(samples.distinct().size >= 4)
            assertEquals(end.length, samples.last())
            assertFalse(pacer.pending)
        }
    }

    @Test fun sparseSmallPacketsCatchUpQuicklyAndFinishingDoesNotRestartPlayback() {
        val pacer = StreamingTextPacer("")
        assertEquals(1, pacer.advance("a", 0))
        pacer.advance("abc", 208)
        assertEquals(3, pacer.advance("abc", 304))
        val burst = "abc" + "b".repeat(200)
        pacer.advance(burst, 384)
        val before = pacer.advance(burst, 544)
        assertTrue(pacer.advance(burst, 560, finishing = true) >= before)
        assertEquals(burst.length, pacer.advance(burst, 720, finishing = true))
        assertEquals(1, pacer.advance("x", 736))
    }

    @Test fun slowBurstSlowHasBoundedStepsAndNoBacktracking() {
        val arrivals = mapOf(0 to 1, 192 to 2, 352 to 80, 400 to 80, 448 to 80, 544 to 2, 688 to 1)
        val pacer = StreamingTextPacer("")
        var source = ""
        val received = mutableListOf<Int>()
        val shown = mutableListOf<Int>()
        for (ms in 0..1056 step 16) {
            source += "字".repeat(arrivals[ms] ?: 0)
            received += source.length
            val end = pacer.advance(source, ms.toLong())
            assertTrue(end in (shown.lastOrNull() ?: 0)..source.length)
            shown += end
        }
        assertEquals(1, shown.first())
        assertEquals(received.last(), shown.last())
        assertFalse(pacer.pending)
        val steps = shown.zipWithNext { a, b -> b - a }
        assertTrue(steps.max() < 48)
        assertTrue(steps.count { it > 0 } >= 12)
        // Compare 64 ms windows rather than individual frames; display cadence is capped.
        fun peakChange(samples: List<Int>) = samples.chunked(4).map { it.last() }
            .zipWithNext { a, b -> b - a }.zipWithNext { a, b -> abs(b - a) }.max()
        assertTrue(peakChange(shown) < peakChange(received) / 2)
        // Even while new packets arrive, snapshots older than the buffer must be visible.
        for (i in 20..shown.lastIndex) assertTrue(shown[i] >= received[i - 20])
    }

    @Test fun pauseDrainsAndResumeDoesNotSpendAccumulatedTime() {
        val pacer = StreamingTextPacer("已有内容")
        val first = "已有内容" + "快".repeat(180)
        val start = pacer.advance(first, 0)
        assertEquals(5, start)
        assertTrue(pacer.advance(first, 96) in (start + 1) until first.length)
        assertEquals(first.length, pacer.advance(first, 500))
        assertFalse(pacer.pending)
        val resumed = first + "续".repeat(120)
        assertEquals(first.length + 1, pacer.advance(resumed, 10_000))
        assertEquals(resumed.length, pacer.advance(resumed, 10_320))
    }

    @Test fun editingRetryAndTruncationDiscardQueuedCharacters() {
        val pacer = StreamingTextPacer("abc")
        assertEquals(3, pacer.advance("abc", 0))
        pacer.advance("abc" + "x".repeat(120), 32)
        assertTrue(pacer.pending)
        assertEquals(4, pacer.advance("abcZ", 48))
        assertFalse(pacer.pending)
        assertEquals(1, pacer.advance("A", 80))
        assertEquals(1, pacer.advance("A", 600))
        assertEquals(0, pacer.advance("", 700))
    }

    @Test fun intermediatePrefixesRespectGraphemeBoundaries() {
        val clusters = listOf("中", "🍊", "e\u0301", "👨‍👩‍👧‍👧", "👍🏽", "🇨🇳", "\r\n", "末")
        val text = clusters.joinToString("")
        val ends = clusters.runningFold(0) { n, s -> n + s.length }
        val pacer = StreamingTextPacer("")
        val seen = (0..350 step 16).map { pacer.advance(text, it.toLong()) }
        assertTrue("boundaries=$seen", seen.all { it in ends })
        assertEquals(text.length, seen.last())
    }

    @Test fun sustainedLongReplyHasBoundedLagAndReducedParseRate() {
        val initial = "甲".repeat(16_000)
        val pacer = StreamingTextPacer(initial)
        var text = initial
        var last = text.length
        var draws = 0
        for (ms in 0..4000 step 8) {
            if (ms % 120 == 0) text += "乙".repeat(60)
            val end = pacer.advance(text, ms.toLong())
            if (end > last) draws++
            assertTrue(end in last..text.length)
            assertTrue(text.length - end <= 180)
            last = end
        }
        assertTrue("draws=$draws", draws in 30..45)
        assertEquals(text.length, pacer.advance(text, 4400))
    }
}
