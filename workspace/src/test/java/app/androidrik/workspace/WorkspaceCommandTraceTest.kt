package app.androidrik.workspace

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WorkspaceCommandTraceTest {
    @Test fun `scope follows IO dispatch and is restored after failure`() = runBlocking {
        val trace = WorkspaceCommandTrace()
        val stage = WorkspaceCommandTrace.Stage.PATCH
        withContext(Dispatchers.IO) {
            runCatching {
                withContext(trace.contextElement()) {
                    WorkspaceCommandTrace.measure(stage) { Thread.sleep(1); error("test") }
                }
            }
            val elapsed = trace.nanos(stage)
            assertTrue(elapsed > 0)
            WorkspaceCommandTrace.measure(stage) { Thread.sleep(1) }
            assertEquals(elapsed, trace.nanos(stage))
        }
    }

    private class StubProcess : Process() {
        val exited = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun waitFor(): Int {
            try {
                exited.await()
                return 7
            } finally {
                stopped.countDown()
            }
        }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = error("Polling wait")
        override fun exitValue(): Int = if (exited.count == 0L) 7 else throw IllegalThreadStateException()
        override fun destroy() = exited.countDown()
    }

    @Test fun `reads exit status without platform timed polling`() {
        val process = StubProcess()
        process.destroy()
        val result = process.readResult(5_000)
        assertEquals(7, result.exitCode)
        assertTrue(!result.timedOut)
    }

    @Test fun `timeout cancels the waiter without abandoning process cleanup`() {
        val process = StubProcess()
        try {
            assertTrue(!process.awaitExit(150))
            assertTrue(process.stopped.await(3, TimeUnit.SECONDS))
        } finally {
            process.destroy()
        }
    }
}
