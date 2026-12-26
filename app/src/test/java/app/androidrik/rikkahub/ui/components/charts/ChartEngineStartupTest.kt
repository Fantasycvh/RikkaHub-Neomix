package app.androidrik.rikkahub.ui.components.charts

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class ChartEngineStartupTest {
    @Test
    fun simultaneousChartsShareOneProviderStart() {
        val engine = ChartEngineStartup()
        val count = AtomicInteger()
        val gate = CountDownLatch(1)
        val workers = List(8) {
            thread {
                gate.await()
                engine.begin { done ->
                    count.incrementAndGet()
                    done(true)
                }
            }
        }
        gate.countDown()
        workers.forEach { it.join() }
        assertEquals(1, count.get())
        assertTrue(engine.ready)
        engine.retryFailed()
        engine.begin { error("Already initialized") }
        assertTrue(engine.ready)
    }

    @Test
    fun leavingThePageDoesNotCancelAnotherChartsStartup() = runTest {
        val engine = ChartEngineStartup()
        lateinit var complete: (Boolean) -> Unit
        engine.begin { complete = it }
        val pending = requireNotNull(engine.result)
        val waiter = launch { pending.await() }
        testScheduler.runCurrent()
        waiter.cancelAndJoin()
        engine.begin { error("Duplicate startup") }
        assertSame(pending, engine.result)
        assertFalse(engine.ready)
        complete(true)
        assertTrue(pending.await())
        assertTrue(engine.ready)
    }

    @Test
    fun providerErrorsAreBoundedAndOnlyManualRetryCanReplaceAFailure() = runTest {
        val engine = ChartEngineStartup()
        engine.begin { throw IllegalStateException("provider missing") }
        assertFalse(requireNotNull(engine.result).await())
        engine.begin { it(true) }
        assertFalse(engine.ready)
        engine.retryFailed()
        engine.begin { throw NoClassDefFoundError("provider missing") }
        assertFalse(requireNotNull(engine.result).await())
        engine.retryFailed()
        lateinit var old: (Boolean) -> Unit
        engine.begin { old = it }
        old(false)
        engine.retryFailed()
        engine.begin { it(true) }
        old(false)
        assertTrue(engine.ready)
    }

    @Test
    fun timeoutAllowsRetryWithoutLettingLateCallbacksReplaceIt() = runTest {
        val engine = ChartEngineStartup()
        lateinit var late: (Boolean) -> Unit
        engine.begin { late = it }
        val expired = requireNotNull(engine.result)
        engine.expire(expired)
        assertFalse(expired.await())
        engine.retryFailed()
        lateinit var finish: (Boolean) -> Unit
        engine.begin { finish = it }
        late(true)
        engine.expire(expired)
        assertFalse(requireNotNull(engine.result).isCompleted)
        finish(true)
        assertTrue(engine.ready)
    }

    @Test
    fun invalidHistoryDoesNotStartAnEngineAndExportsDoNotWarmIt() {
        val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved") { "Series $it" }
        val raw = """{"style":"line","series":[{"values":[1,2]}]}"""
        var starts = 0
        prepareChart("broken", labels, "slot") { starts++ }
        prepareChart(raw, labels)
        assertEquals(0, starts)
        val prepared = prepareChart(raw, labels, "slot") { starts++ }
        assertEquals(1, starts)
        assertTrue(prepared.body != null)
    }
}
