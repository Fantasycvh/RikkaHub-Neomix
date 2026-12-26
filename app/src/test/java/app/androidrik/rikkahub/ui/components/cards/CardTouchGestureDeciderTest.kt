package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardTouchGestureDeciderTest {
    @Test
    fun `range slider locks immediately to card on down`() {
        val decider = CardTouchGestureDecider(touchSlopPx = 24f)
        val zones = CardScrollZones(
            listOf(
                CardScrollZone(10f, 10f, 200f, 58f, false, false, captureTouch = true),
            ),
        )
        assertTrue(decider.onDown(40f, 30f, 120f, 90f, heightCapped = false, zones = zones))
        assertEquals(CardTouchDecision.CARD, decider.decision)
        assertTrue(
            decider.onMove(
                40f, 60f, 120f, 160f,
                heightCapped = false, zones = zones,
                canScrollHorizontally = { false }, canScrollVertically = { false },
            ),
        )
        assertEquals(CardTouchDecision.CARD, decider.decision)
    }

    @Test
    fun `static non-capped card releases immediately to parent list`() {
        val decider = CardTouchGestureDecider(touchSlopPx = 24f)
        val zones = CardScrollZones()
        assertFalse(decider.onDown(40f, 30f, 100f, 100f, heightCapped = false, zones = zones))
        assertEquals(CardTouchDecision.PARENT, decider.decision)
    }

    @Test
    fun `capped scrollable area stays undecided until threshold then single-locks without reversal`() {
        val decider = CardTouchGestureDecider(touchSlopPx = 24f) // threshold = 10.8px
        val zones = CardScrollZones(
            listOf(
                CardScrollZone(0f, 0f, 300f, 300f, canScrollUp = false, canScrollDown = true),
            ),
        )
        assertTrue(decider.onDown(50f, 50f, 100f, 200f, heightCapped = true, zones = zones))
        assertEquals(CardTouchDecision.UNDECIDED, decider.decision)

        // Small jitter below 0.45 * touchSlop stays UNDECIDED and retains disallow
        assertTrue(
            decider.onMove(
                50f, 52f, 100f, 195f,
                heightCapped = true, zones = zones,
                canScrollHorizontally = { false }, canScrollVertically = { it > 0 },
            ),
        )
        assertEquals(CardTouchDecision.UNDECIDED, decider.decision)

        // Finger drags upward (dy = -20) to scroll down -> locks CARD
        assertTrue(
            decider.onMove(
                50f, 50f, 100f, 180f,
                heightCapped = true, zones = zones,
                canScrollHorizontally = { false }, canScrollVertically = { it > 0 },
            ),
        )
        assertEquals(CardTouchDecision.CARD, decider.decision)

        // Even if canScrollVertically later becomes false mid-drag, ownership stays locked CARD
        assertTrue(
            decider.onMove(
                50f, 50f, 100f, 260f,
                heightCapped = true, zones = zones,
                canScrollHorizontally = { false }, canScrollVertically = { false },
            ),
        )
        assertEquals(CardTouchDecision.CARD, decider.decision)

        decider.reset()
        assertEquals(CardTouchDecision.UNDECIDED, decider.decision)
    }

    @Test
    fun `drag in direction with no scroll headroom locks once to parent`() {
        val decider = CardTouchGestureDecider(touchSlopPx = 20f) // threshold = 9px
        val zones = CardScrollZones()
        assertTrue(decider.onDown(50f, 50f, 100f, 100f, heightCapped = true, zones = zones))
        // Finger drags down (canScrollUp / canScrollVertically(-1) == false) -> PARENT
        assertFalse(
            decider.onMove(
                50f, 50f, 100f, 115f,
                heightCapped = true, zones = zones,
                canScrollHorizontally = { false }, canScrollVertically = { false },
            ),
        )
        assertEquals(CardTouchDecision.PARENT, decider.decision)
    }
}
