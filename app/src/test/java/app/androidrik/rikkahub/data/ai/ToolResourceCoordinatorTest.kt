package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.ToolResourceAccess
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResourceCoordinatorTest {
    private fun write(path: String) = ToolResourceAccess(writes = setOf(path))
    private fun read(path: String) = ToolResourceAccess(reads = setOf(path))

    @Test fun `same file read modify write transactions retain both edits across callers`() = runBlocking {
        val coordinator = ToolResourceCoordinator()
        var content = ""
        (1..2).map { index ->
            async {
                coordinator.withAccess(write("file/project/a")) {
                    val original = content
                    delay(30)
                    content = original + index
                }
            }
        }.awaitAll()
        assertEquals("12", content)
    }

    @Test fun `independent file writes overlap while reads share the same file`() = runBlocking {
        for (accesses in listOf(listOf(write("file/a"), write("file/b")), listOf(read("file/a"), read("file/a")))) {
            val coordinator = ToolResourceCoordinator()
            val entered = AtomicInteger()
            val ready = CompletableDeferred<Unit>()
            withTimeout(5_000) {
                accesses.map { access -> async {
                    coordinator.withAccess(access) {
                        if (entered.incrementAndGet() == 2) ready.complete(Unit)
                        ready.await()
                    }
                } }.awaitAll()
            }
        }
    }

    @Test fun `cancelled waiter releases admission and cannot block later calls`() = runBlocking {
        val coordinator = ToolResourceCoordinator()
        val release = CompletableDeferred<Unit>()
        val holder = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.withAccess(write("file/a")) { release.await() }
        }
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.withAccess(write("file/a")) { error("cancelled waiter ran") }
        }
        waiting.cancelAndJoin()
        release.complete(Unit)
        holder.join()
        withTimeout(5_000) { coordinator.withAccess(write("file/a")) { } }
    }

    @Test fun `queued writer precedes later conflicting reader without blocking independent file`() = runBlocking {
        val coordinator = ToolResourceCoordinator()
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.withAccess(read("file/a")) { release.await() }
        }
        val writer = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.withAccess(write("file/a")) { events += "write" }
        }
        val reader = launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.withAccess(read("file/a")) { events += "read" }
        }
        coordinator.withAccess(write("file/b")) { events += "independent" }
        assertEquals(listOf("independent"), events)
        release.complete(Unit)
        first.join(); writer.join(); reader.join()
        assertEquals(listOf("independent", "write", "read"), events)
    }

    @Test fun `directory conflicts respect path boundaries`() {
        assertTrue(read("file/project").conflictsWith(write("file/project/a")))
        assertFalse(read("file/project").conflictsWith(write("file/project-other/a")))
        assertFalse(read("file/a").conflictsWith(read("file/a")))
    }
}
