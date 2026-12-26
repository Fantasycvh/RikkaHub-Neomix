package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardClickAuthorizationTest {
    private var now = 1_000L

    private fun authorization(slop: Float = 10f) = CardClickAuthorization(
        touchSlopPx = slop,
        windowMillis = CARD_CLICK_WINDOW_MILLIS,
        clock = { now },
    )

    @Test
    fun `tap inside slop authorizes exactly once`() {
        val auth = authorization()
        auth.onDown(100f, 100f)
        auth.onUp(103f, 101f)
        assertTrue(auth.consume())
        assertFalse(auth.consume())
    }

    @Test
    fun `drag beyond slop never authorizes`() {
        val auth = authorization(slop = 6f)
        auth.onDown(100f, 100f)
        auth.onMove(100f, 140f)
        auth.onUp(100f, 140f)
        assertFalse(auth.consume())
    }

    @Test
    fun `multi pointer gesture is rejected`() {
        val auth = authorization()
        auth.onDown(10f, 10f, pointerCount = 2)
        auth.onUp(10f, 10f, pointerCount = 2)
        assertFalse(auth.consume())

        auth.onDown(10f, 10f)
        auth.onMove(10f, 10f, pointerCount = 2)
        auth.onUp(10f, 10f)
        assertFalse(auth.consume())
    }

    @Test
    fun `grant expires after the window`() {
        val auth = authorization()
        auth.onDown(0f, 0f)
        auth.onUp(0f, 0f)
        now += CARD_CLICK_WINDOW_MILLIS + 1
        assertFalse(auth.consume())
    }

    @Test
    fun `cancel and detach clear a pending grant`() {
        val auth = authorization()
        auth.onDown(0f, 0f)
        auth.onCancel()
        auth.onUp(0f, 0f)
        assertFalse(auth.consume())

        auth.onDown(0f, 0f)
        auth.onUp(0f, 0f)
        auth.onDetached()
        assertFalse(auth.consume())
    }

    @Test
    fun `cooldown blocks rapid consecutive actions`() {
        val cooldown = CardActionCooldown(cooldownMillis = CARD_ACTION_COOLDOWN_MILLIS, clock = { now })
        assertTrue(cooldown.tryAcquire())
        now += 100
        assertFalse(cooldown.tryAcquire())
        now += CARD_ACTION_COOLDOWN_MILLIS
        assertTrue(cooldown.tryAcquire())
    }
}
