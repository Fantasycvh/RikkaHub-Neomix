package app.androidrik.ai.provider

import app.androidrik.ai.core.TokenUsage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class ProviderGuardTest {

    private fun providerWith(guard: ProviderGuardConfig?) = ProviderSetting.OpenAI(
        name = "TestOpenAI",
        apiKey = "sk-test",
        guardOption = guard,
    )

    @Test
    fun `parseHourMinute and time window handle daytime, overnight, and invalid inputs`() {
        assertEquals(0, parseHourMinute("00:00"))
        assertEquals(9 * 60 + 30, parseHourMinute("09:30"))
        assertEquals(23 * 60 + 59, parseHourMinute("23:59"))
        assertNull(parseHourMinute("24:00"))
        assertNull(parseHourMinute("12:60"))
        assertNull(parseHourMinute("abc"))
        assertNull(parseHourMinute(""))

        // Daytime 09:00..18:00
        assertTrue(isWithinTimeWindow(9 * 60, 9 * 60, 18 * 60))
        assertTrue(isWithinTimeWindow(17 * 60 + 59, 9 * 60, 18 * 60))
        assertFalse(isWithinTimeWindow(18 * 60, 9 * 60, 18 * 60))
        assertFalse(isWithinTimeWindow(8 * 60 + 59, 9 * 60, 18 * 60))

        // Overnight 22:00..06:00
        assertTrue(isWithinTimeWindow(23 * 60, 22 * 60, 6 * 60))
        assertTrue(isWithinTimeWindow(2 * 60, 22 * 60, 6 * 60))
        assertFalse(isWithinTimeWindow(12 * 60, 22 * 60, 6 * 60))
        assertFalse(isWithinTimeWindow(6 * 60, 22 * 60, 6 * 60))

        // Equal start and end means unrestricted
        assertTrue(isWithinTimeWindow(12 * 60, 9 * 60, 9 * 60))
    }

    @Test
    fun `disabled or absent guard allows requests freely`() = runBlocking {
        val guard = ProviderGuard()
        val p1 = providerWith(null)
        val p2 = providerWith(ProviderGuardConfig(enabled = false, maxRpm = 1, lockedUntilEpochMs = Long.MAX_VALUE))
        guard.beforeRequest(p1)
        guard.beforeRequest(p2)
        guard.beforeRequest(p2)
    }

    @Test
    fun `scheduled lock blocks until deadline and allows afterwards`() = runBlocking {
        val clock = AtomicLong(1_000_000L)
        val guard = ProviderGuard(nowMillis = { clock.get() })
        val provider = providerWith(
            ProviderGuardConfig(
                enabled = true,
                lockedUntilEpochMs = 1_060_000L,
            ),
        )

        val err = runCatching { guard.beforeRequest(provider) }.exceptionOrNull()
        assertTrue(err is ProviderGuardBlockedException)
        assertEquals(ProviderGuardBlockReason.SCHEDULED_LOCK, (err as ProviderGuardBlockedException).reason)

        clock.set(1_060_000L)
        guard.beforeRequest(provider)
    }

    @Test
    fun `time window blocks outside allowed hours and allows inside`() = runBlocking {
        var minuteOfDay = 8 * 60
        val guard = ProviderGuard(localMinuteOfDay = { minuteOfDay })
        val provider = providerWith(
            ProviderGuardConfig(
                enabled = true,
                allowedWindowStart = "09:00",
                allowedWindowEnd = "18:00",
            ),
        )

        val err = runCatching { guard.beforeRequest(provider) }.exceptionOrNull()
        assertTrue(err is ProviderGuardBlockedException)
        assertEquals(ProviderGuardBlockReason.OUTSIDE_TIME_WINDOW, (err as ProviderGuardBlockedException).reason)

        minuteOfDay = 10 * 60
        guard.beforeRequest(provider)
    }

    @Test
    fun `rpm limit blocks immediately when waitOnRateLimit is false and resets after 60s`() = runBlocking {
        val clock = AtomicLong(100_000L)
        val guard = ProviderGuard(nowMillis = { clock.get() })
        val provider = providerWith(
            ProviderGuardConfig(
                enabled = true,
                maxRpm = 2,
                waitOnRateLimit = false,
            ),
        )

        guard.beforeRequest(provider)
        clock.addAndGet(10_000L)
        guard.beforeRequest(provider)

        val err = runCatching { guard.beforeRequest(provider) }.exceptionOrNull()
        assertTrue(err is ProviderGuardBlockedException)
        assertEquals(ProviderGuardBlockReason.RPM_LIMIT, (err as ProviderGuardBlockedException).reason)

        // Advance past 60s from first request (100_000 + 60_000 = 160_000)
        clock.set(160_001L)
        guard.beforeRequest(provider)
    }

    @Test
    fun `rpm limit sleeps exact window remainder when waitOnRateLimit is true`() = runBlocking {
        val clock = AtomicLong(100_000L)
        val slept = mutableListOf<Long>()
        val guard = ProviderGuard(
            nowMillis = { clock.get() },
            sleep = { ms ->
                slept += ms
                clock.addAndGet(ms)
            },
        )
        val provider = providerWith(
            ProviderGuardConfig(
                enabled = true,
                maxRpm = 1,
                waitOnRateLimit = true,
            ),
        )

        guard.beforeRequest(provider)
        clock.addAndGet(25_000L) // t = 125_000, 35_000ms remaining
        guard.beforeRequest(provider)

        assertEquals(listOf(35_000L), slept)
        assertEquals(160_000L, clock.get())
    }

    @Test
    fun `tpm limit blocks or waits based on recorded sliding window usage`() = runBlocking {
        val clock = AtomicLong(200_000L)
        val slept = mutableListOf<Long>()
        val guard = ProviderGuard(
            nowMillis = { clock.get() },
            sleep = { ms ->
                slept += ms
                clock.addAndGet(ms)
            },
        )
        val blockingProvider = providerWith(
            ProviderGuardConfig(
                enabled = true,
                maxTpm = 1_000,
                waitOnRateLimit = false,
            ),
        )

        guard.beforeRequest(blockingProvider)
        guard.recordUsage(blockingProvider.id, TokenUsage(promptTokens = 800, completionTokens = 300))

        val err = runCatching { guard.beforeRequest(blockingProvider) }.exceptionOrNull()
        assertTrue(err is ProviderGuardBlockedException)
        assertEquals(ProviderGuardBlockReason.TPM_LIMIT, (err as ProviderGuardBlockedException).reason)

        // With waitOnRateLimit = true, sleeps until the token event expires
        val waitingProvider = blockingProvider.copy(
            guardOption = blockingProvider.guardOption!!.copy(waitOnRateLimit = true),
        )
        clock.set(220_000L) // 40_000ms left before token event at 200_000 expires
        guard.beforeRequest(waitingProvider)
        assertEquals(listOf(40_000L), slept)
    }
}
