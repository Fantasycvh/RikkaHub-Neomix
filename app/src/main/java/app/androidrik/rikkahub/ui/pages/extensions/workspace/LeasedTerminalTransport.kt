package app.androidrik.rikkahub.ui.pages.extensions.workspace

import com.termux.terminal.TerminalTransport

/** Keep an isolated task alive even when its terminal page is no longer visible. */
internal class LeasedTerminalTransport(
    private val delegate: TerminalTransport,
    private val lease: AutoCloseable,
) : TerminalTransport by delegate {
    private val released = java.util.concurrent.atomic.AtomicBoolean()
    private val state = java.util.concurrent.atomic.AtomicInteger(0)
    private fun release() { if (released.compareAndSet(false, true)) lease.close() }
    override fun start(columns: Int, rows: Int) {
        if (!state.compareAndSet(0, 1)) throw java.io.IOException("Terminal was closed before starting")
        try { delegate.start(columns, rows) } catch (error: Throwable) { release(); throw error }
    }
    override fun kill() {
        if (state.compareAndSet(0, 2)) {
            // A tab can be closed before TerminalView ever creates its emulator/runner thread.
            try { delegate.kill() } finally { close() }
        } else if (state.get() == 1) delegate.kill()
    }
    override fun waitFor(): Int = try { delegate.waitFor() } finally { release() }
    override fun close() { state.set(2); try { delegate.close() } finally { release() } }
}
