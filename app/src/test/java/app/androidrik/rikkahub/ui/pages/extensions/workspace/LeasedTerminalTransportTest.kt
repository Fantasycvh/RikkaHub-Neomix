package app.androidrik.rikkahub.ui.pages.extensions.workspace

import com.termux.terminal.TerminalTransport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class LeasedTerminalTransportTest {
    private class FakeTransport(val failStart: Boolean = false) : TerminalTransport {
        override fun start(columns: Int, rows: Int) { if (failStart) throw IOException("failed") }
        override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun setWindowSize(columns: Int, rows: Int) = Unit
        override fun waitFor() = 0
        override fun kill() = Unit
        override fun close() = Unit
    }

    @Test fun leaseRemainsHeldUntilProcessExitAndIsReleasedOnlyOnce() {
        var releases = 0
        val transport = LeasedTerminalTransport(FakeTransport(), AutoCloseable { releases++ })
        transport.start(80, 24)
        transport.kill()
        assertEquals(0, releases)
        assertEquals(0, transport.waitFor())
        transport.close()
        assertEquals(1, releases)
    }

    @Test fun failedStartAlsoReleasesTaskLease() {
        var releases = 0
        val transport = LeasedTerminalTransport(FakeTransport(true), AutoCloseable { releases++ })
        assertThrows(IOException::class.java) { transport.start(80, 24) }
        transport.close()
        assertEquals(1, releases)
    }

    @Test fun closingTabBeforeItsEmulatorStartsReleasesLeaseAndPreventsLateProcessStart() {
        var releases = 0
        val transport = LeasedTerminalTransport(FakeTransport(), AutoCloseable { releases++ })
        transport.kill()
        assertEquals(1, releases)
        assertThrows(IOException::class.java) { transport.start(80, 24) }
        transport.close()
        assertEquals(1, releases)
    }
}
