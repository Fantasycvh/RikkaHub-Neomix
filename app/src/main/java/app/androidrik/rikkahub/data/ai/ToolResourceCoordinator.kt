package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.ToolResourceAccess
import kotlinx.coroutines.CompletableDeferred

/** Short admission lock only; file IO and waiting never hold the monitor. */
internal class ToolResourceCoordinator {
    private class Request(val access: ToolResourceAccess) {
        val ready = CompletableDeferred<Unit>()
        var active = false
    }

    private val monitor = Any()
    private val requests = mutableListOf<Request>()

    suspend fun <T> withAccess(access: ToolResourceAccess, block: suspend () -> T): T {
        return acquire(access).use { block() }
    }

    suspend fun acquire(access: ToolResourceAccess): AutoCloseable {
        val request = Request(access)
        val admitted = synchronized(monitor) {
            requests += request
            admitLocked()
        }
        admitted.forEach { it.ready.complete(Unit) }
        try {
            request.ready.await()
        } catch (error: Throwable) {
            release(request)
            throw error
        }
        val closed = java.util.concurrent.atomic.AtomicBoolean()
        return AutoCloseable { if (closed.compareAndSet(false, true)) release(request) }
    }

    private fun release(request: Request) {
        val newlyAdmitted = synchronized(monitor) {
            requests.remove(request)
            admitLocked()
        }
        newlyAdmitted.forEach { it.ready.complete(Unit) }
    }

    private fun admitLocked(): List<Request> {
        val admitted = mutableListOf<Request>()
        requests.forEachIndexed { index, request ->
            if (!request.active && requests.withIndex().none { (otherIndex, other) ->
                    other !== request && (other.active || otherIndex < index) &&
                        request.access.conflictsWith(other.access)
                }) {
                request.active = true
                admitted += request
            }
        }
        return admitted
    }
}
