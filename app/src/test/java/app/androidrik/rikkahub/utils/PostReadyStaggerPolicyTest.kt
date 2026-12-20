package app.androidrik.rikkahub.utils

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PostReadyStaggerPolicyTest {

    @Test
    fun `runs preload tier at 1500ms and maintenance tier at 3000ms in order`() = runTest {
        val log = mutableListOf<String>()
        schedulePostReadyStaggered(
            scope = this,
            preloadTasks = listOf(
                "p1" to { log.add("p1") },
                "p2" to { log.add("p2") },
            ),
            maintenanceTasks = listOf(
                "m1" to { log.add("m1") },
                "m2" to { log.add("m2") },
            ),
        )

        runCurrent()
        assertTrue(log.isEmpty())

        advanceTimeBy(1_499L)
        runCurrent()
        assertTrue(log.isEmpty())

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(listOf("p1", "p2"), log)

        advanceTimeBy(1_499L)
        runCurrent()
        assertEquals(listOf("p1", "p2"), log)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(listOf("p1", "p2", "m1", "m2"), log)
    }

    @Test
    fun `task failure is isolated and does not block remaining tasks`() = runTest {
        val log = mutableListOf<String>()
        val errors = mutableListOf<String>()
        schedulePostReadyStaggered(
            scope = this,
            preloadTasks = listOf(
                "boom" to { error("failed") },
                "after_boom" to { log.add("after_boom") },
            ),
            maintenanceTasks = listOf(
                "m_boom" to { error("m failed") },
                "m_after" to { log.add("m_after") },
            ),
            onError = { name, _ -> errors.add(name) },
        )

        advanceTimeBy(POST_READY_MAINTENANCE_DELAY_MS)
        runCurrent()

        assertEquals(listOf("boom", "m_boom"), errors)
        assertEquals(listOf("after_boom", "m_after"), log)
    }
}
