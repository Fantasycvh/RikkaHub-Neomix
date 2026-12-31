package app.androidrik.rikkahub.utils

import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class NavStatsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newFile(): File = File(tmp.root, "nav_stats.json")

    @After
    fun finishWritesBeforeDeletingTempDirectory() {
        NavStats.flush()
    }

    /** Pause the first write after snapshot capture without relying on thread scheduling or disk speed. */
    private class PausedFile(path: File) : File(path.path) {
        private val first = AtomicBoolean(true)
        val writing = CountDownLatch(1)
        val resume = CountDownLatch(1)

        override fun getParentFile(): File? {
            if (first.compareAndSet(true, false)) {
                writing.countDown()
                check(resume.await(10, TimeUnit.SECONDS))
            }
            return super.getParentFile()
        }
    }

    private fun duringFirstWrite(change: () -> Unit): File {
        val target = newFile()
        val file = PausedFile(target)
        NavStats.init(file)
        NavStats.recordPageEnter("Chat")
        try {
            assertTrue("background write did not start", file.writing.await(5, TimeUnit.SECONDS))
            change()
        } finally {
            file.resume.countDown()
        }
        return target
    }

    @Test
    fun `a change after snapshot capture is written without another event or explicit flush`() {
        val file = duringFirstWrite {
            NavStats.recordPageEnter("Setting")
            NavStats.recordPageEnter("Chat")
        }
        val expected = NavStats.snapshot()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            if (file.isFile && Json.decodeFromString<NavStatsData>(Files.readString(file.toPath())) == expected) return
            Thread.sleep(10)
        }
        assertEquals(expected, Json.decodeFromString<NavStatsData>(file.readText()))
    }

    @Test
    fun `synchronous flush waits for an older write and publishes the latest snapshot`() {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val flush = FutureTask {
            started.countDown()
            NavStats.flush()
            finished.countDown()
        }
        val file = duringFirstWrite {
            NavStats.recordPageEnter("Setting")
            Thread(flush, "nav-stats-sync-test").apply { isDaemon = true }.start()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse("flush overtook the blocked writer", finished.await(100, TimeUnit.MILLISECONDS))
        }
        flush.get(5, TimeUnit.SECONDS)
        assertEquals(NavStats.snapshot(), Json.decodeFromString<NavStatsData>(file.readText()))
    }

    @Test
    fun `reinitializing drains reset and later counts to the original file only`() {
        val original = duringFirstWrite {
            NavStats.reset()
            NavStats.recordPageEnter("AfterReset")
        }
        val other = File(tmp.root, "other.json")
        NavStats.init(other)
        assertTrue(NavStats.snapshot().pageCounts.isEmpty())
        NavStats.recordPageEnter("Other")
        NavStats.flush()
        assertEquals(mapOf("Other" to 1L), Json.decodeFromString<NavStatsData>(other.readText()).pageCounts)
        NavStats.init(original)
        assertEquals(mapOf("AfterReset" to 1L), NavStats.snapshot().pageCounts)
        assertTrue(NavStats.snapshot().transitions.isEmpty())
    }

    @Test
    fun `record counts page enters and transitions`() {
        NavStats.init(newFile())
        NavStats.recordPageEnter("Chat")
        NavStats.recordPageEnter("Setting")
        NavStats.recordPageEnter("SettingProvider")
        NavStats.recordPageEnter("Setting") // 返回设置 = 新一次进入

        val stats = NavStats.snapshot()
        assertEquals(1L, stats.pageCounts["Chat"])
        assertEquals(2L, stats.pageCounts["Setting"])
        assertEquals(1L, stats.pageCounts["SettingProvider"])
        assertEquals(1L, stats.transitions["Chat>Setting"])
        assertEquals(1L, stats.transitions["Setting>SettingProvider"])
        assertEquals(1L, stats.transitions["SettingProvider>Setting"])
        assertEquals(3, stats.transitions.size)
    }

    @Test
    fun `same page consecutive enters are deduped`() {
        NavStats.init(newFile())
        NavStats.recordPageEnter("Chat")
        NavStats.recordPageEnter("Chat")
        NavStats.recordPageEnter("Chat")

        val stats = NavStats.snapshot()
        assertEquals(1L, stats.pageCounts["Chat"])
        assertTrue(stats.transitions.isEmpty())
    }

    @Test
    fun `null or blank page is ignored`() {
        NavStats.init(newFile())
        NavStats.recordPageEnter(null)
        NavStats.recordPageEnter("")

        assertTrue(NavStats.snapshot().pageCounts.isEmpty())
    }

    @Test
    fun `flush persists and init reloads`() {
        val file = newFile()
        NavStats.init(file)
        NavStats.recordPageEnter("Chat")
        NavStats.recordPageEnter("Setting")
        NavStats.flush()

        // 新实例语义：重新 init 等价于进程重启后的加载
        NavStats.init(file)
        NavStats.recordPageEnter("Setting") // 与上次会话最后一页同名：init 重置 lastPage 后仍计一次

        val stats = NavStats.snapshot()
        assertEquals(1L, stats.pageCounts["Chat"])
        assertEquals(2L, stats.pageCounts["Setting"])
        assertEquals(1L, stats.transitions["Chat>Setting"])
    }

    @Test
    fun `corrupt file is discarded on init`() {
        val file = newFile()
        file.writeText("not a json {{{")
        NavStats.init(file)
        NavStats.recordPageEnter("Chat")
        NavStats.flush()

        NavStats.init(file)
        val stats = NavStats.snapshot()
        assertEquals(1L, stats.pageCounts["Chat"])
        assertNull(stats.pageCounts["Setting"])
    }

    @Test
    fun `reset clears counts and transitions`() {
        NavStats.init(newFile())
        NavStats.recordPageEnter("Chat")
        NavStats.recordPageEnter("Setting")
        NavStats.reset()
        NavStats.recordPageEnter("Setting")

        val stats = NavStats.snapshot()
        assertEquals(1L, stats.pageCounts["Setting"])
        assertNull(stats.pageCounts["Chat"])
        assertTrue(stats.transitions.isEmpty())
    }
}
