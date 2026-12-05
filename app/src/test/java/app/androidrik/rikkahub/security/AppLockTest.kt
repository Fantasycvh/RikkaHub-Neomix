package app.androidrik.rikkahub.security

import app.androidrik.rikkahub.data.datastore.MAX_UI_SCALE
import app.androidrik.rikkahub.data.datastore.MIN_UI_SCALE
import app.androidrik.rikkahub.data.datastore.coerceUiScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {

    @Test
    fun `pin validation enforces digit-only length bounds`() {
        assertFalse(isValidAppLockPin(""))
        assertFalse(isValidAppLockPin("123"))
        assertFalse(isValidAppLockPin("12ab"))
        assertFalse(isValidAppLockPin("1234567890123"))
        assertTrue(isValidAppLockPin("1234"))
        assertTrue(isValidAppLockPin("000000"))
        assertTrue(isValidAppLockPin("123456789012"))
    }

    @Test
    fun `salted pin hash verifies matching pin and rejects wrong pin`() {
        val setting = createAppLockSetting(pin = "2580", timeoutSeconds = 60, salt = "fixed-salt-a")
        assertTrue(setting.isActive)
        assertTrue(setting.isConfigured)
        assertNotEquals("2580", setting.pinHash)
        assertTrue(verifyAppLockPin("2580", setting))
        assertFalse(verifyAppLockPin("2581", setting))
        assertFalse(verifyAppLockPin("", setting))

        val differentSalt = createAppLockSetting(pin = "2580", salt = "fixed-salt-b")
        assertNotEquals(setting.pinHash, differentSalt.pinHash)
        assertTrue(verifyAppLockPin("2580", differentSalt))
    }

    @Test
    fun `shouldLockOnResume respects enabled state, cold start, timeout grace, and clock rollback`() {
        val disabled = AppLockSetting(enabled = false)
        assertFalse(shouldLockOnResume(disabled, null, 10_000L))

        val active = createAppLockSetting(pin = "1234", timeoutSeconds = 60, salt = "salt")
        // Cold start (no prior background timestamp) locks immediately
        assertTrue(shouldLockOnResume(active, null, 10_000L))
        // Within grace period -> stays unlocked
        assertFalse(shouldLockOnResume(active, 10_000L, 69_999L))
        // Exactly at timeout -> locks
        assertTrue(shouldLockOnResume(active, 10_000L, 70_000L))
        // Immediate lock (timeout = 0)
        val immediate = active.copy(timeoutSeconds = 0)
        assertTrue(shouldLockOnResume(immediate, 10_000L, 10_000L))
        // Clock rolled backwards -> conservative lock
        assertTrue(shouldLockOnResume(active, 20_000L, 19_000L))
    }

    @Test
    fun `session state transitions cleanly across cold start, unlock, background grace, and disable`() {
        val active = createAppLockSetting(pin = "4321", timeoutSeconds = 60, salt = "s")
        val session = AppLockSessionState()

        session.syncSetting(active)
        assertTrue("Cold start must lock", session.isLocked)

        session.unlock()
        assertFalse(session.isLocked)
        assertTrue(session.hasUnlockedOnce)

        // Short background trip (< 60s) keeps app unlocked
        session.onBackground(active, 1_000L)
        session.onForeground(active, 30_000L)
        assertFalse(session.isLocked)

        // Long background trip (>= 60s) re-locks app
        session.onBackground(active, 50_000L)
        session.onForeground(active, 110_000L)
        assertTrue(session.isLocked)

        // Disabling setting immediately clears lock
        session.syncSetting(AppLockSetting(enabled = false))
        assertFalse(session.isLocked)
    }

    @Test
    fun `coerceUiScale clamps extreme and non-finite values safely`() {
        assertEquals(MIN_UI_SCALE, coerceUiScale(0.2f), 0.0001f)
        assertEquals(MAX_UI_SCALE, coerceUiScale(3.0f), 0.0001f)
        assertEquals(1.0f, coerceUiScale(Float.NaN), 0.0001f)
        assertEquals(1.0f, coerceUiScale(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(1.1f, coerceUiScale(1.1f), 0.0001f)
    }
}
