package app.androidrik.rikkahub.ui.components.cards

import android.os.SystemClock
import kotlin.math.hypot

/** How long a completed tap stays usable as authorization for a bridge action. */
internal const val CARD_CLICK_WINDOW_MILLIS = 3_000L

/** Minimum spacing between two card-initiated actions. */
internal const val CARD_ACTION_COOLDOWN_MILLIS = 500L

/**
 * Physical tap provenance for card bridge actions (package 4).
 *
 * A card may only call side-effecting methods (`compose`, `requestSend`, `expand`) when the
 * user just tapped the card itself. Rules that matter:
 * - a drag beyond `touchSlop` invalidates the tap (scrolling must never authorize an action);
 * - multi-pointer gestures (pinch) invalidate it;
 * - `ACTION_CANCEL` / detach (card scrolled off-screen, WebView disposed) clears everything;
 * - one tap authorizes exactly one action ([consume] clears the grant).
 *
 * Deliberately free of Android `View` types so the whole rule set is unit-testable.
 */
internal class CardClickAuthorization(
    private val touchSlopPx: Float,
    private val windowMillis: Long = CARD_CLICK_WINDOW_MILLIS,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var valid = false
    private var grantedAt: Long? = null

    fun onDown(rawX: Float, rawY: Float, pointerCount: Int = 1) {
        grantedAt = null
        if (pointerCount > 1) {
            tracking = false
            valid = false
            return
        }
        downX = rawX
        downY = rawY
        tracking = true
        valid = true
    }

    fun onMove(rawX: Float, rawY: Float, pointerCount: Int = 1) {
        if (!tracking) return
        if (pointerCount > 1 || distance(rawX, rawY) > touchSlopPx) valid = false
    }

    fun onUp(rawX: Float, rawY: Float, pointerCount: Int = 1) {
        if (tracking && valid && pointerCount <= 1 && distance(rawX, rawY) <= touchSlopPx) {
            grantedAt = clock()
        }
        tracking = false
        valid = false
    }

    fun onCancel() {
        tracking = false
        valid = false
    }

    /** Card left the screen or its document was reloaded: no stale grant may survive. */
    fun onDetached() {
        trackReset()
        grantedAt = null
    }

    /** Returns true exactly once per valid tap inside the authorization window. */
    fun consume(): Boolean {
        val granted = grantedAt ?: return false
        grantedAt = null
        val now = clock()
        return now - granted in 0..windowMillis
    }

    private fun trackReset() {
        tracking = false
        valid = false
    }

    private fun distance(rawX: Float, rawY: Float): Float = hypot(rawX - downX, rawY - downY)
}

/** Enforces the minimum spacing between consecutive card actions. */
internal class CardActionCooldown(
    private val cooldownMillis: Long = CARD_ACTION_COOLDOWN_MILLIS,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var lastAt: Long? = null

    fun tryAcquire(): Boolean {
        val now = clock()
        val last = lastAt
        if (last != null && now - last < cooldownMillis) return false
        lastAt = now
        return true
    }

    fun reset() {
        lastAt = null
    }
}
