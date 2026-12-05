package app.androidrik.rikkahub.ui.components.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetDismissControllerTest {

    @Test
    fun `dismiss waits for hide animation before invoking onDismiss`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val controller = SheetDismissController(
            hide = {
                events += "hide_start"
                gate.await()
                events += "hide_end"
            },
            onDismiss = { events += "dismiss" },
        )

        assertFalse(controller.isDismissing)
        controller.dismiss(this)
        advanceUntilIdle()
        assertTrue(controller.isDismissing)
        assertEquals(listOf("hide_start"), events)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("hide_start", "hide_end", "dismiss"), events)
    }

    @Test
    fun `rapid double dismiss invokes hide and onDismiss only once`() = runTest {
        var hideCount = 0
        var dismissCount = 0
        val controller = SheetDismissController(
            hide = { hideCount++ },
            onDismiss = { dismissCount++ },
        )

        controller.dismiss(this)
        controller.dismiss(this)
        controller.dismiss(this)
        advanceUntilIdle()

        assertEquals(1, hideCount)
        assertEquals(1, dismissCount)
    }

    @Test
    fun `onDismiss still runs when hide throws`() = runTest {
        var dismissCount = 0
        val controller = SheetDismissController(
            hide = { error("animation interrupted") },
            onDismiss = { dismissCount++ },
        )

        controller.dismiss(this)
        advanceUntilIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun `onDismiss still runs when scope is cancelled mid-hide`() = runTest {
        var dismissCount = 0
        val started = CompletableDeferred<Unit>()
        val neverFinishes = CompletableDeferred<Unit>()
        val controller = SheetDismissController(
            hide = {
                started.complete(Unit)
                neverFinishes.await()
            },
            onDismiss = { dismissCount++ },
        )

        val child = launch {
            controller.dismiss(this)
            started.await()
            cancel()
        }
        child.join()
        advanceUntilIdle()

        assertEquals(1, dismissCount)
    }
}
