package app.androidrik.rikkahub.ui.components.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewProcessTimerBudgetTest {

    private class FakeTimerTarget : WebViewTimerTarget {
        var pauseCalls = 0
        var resumeCalls = 0

        override fun pauseTimers() {
            pauseCalls += 1
        }

        override fun resumeTimers() {
            resumeCalls += 1
        }
    }

    @Test
    fun singleOwnerPauseAndResumeCycle() {
        val registry = WebViewTimerLeaseRegistry()
        val owner = Any()
        val target = FakeTimerTarget()

        registry.activate(owner, target)
        assertEquals(1, registry.activeCount)
        assertFalse(registry.isPaused)
        assertEquals(0, target.pauseCalls)
        assertEquals(0, target.resumeCalls)

        registry.deactivate(owner)
        assertEquals(0, registry.activeCount)
        assertTrue(registry.isPaused)
        assertEquals(1, target.pauseCalls)

        registry.activate(owner, target)
        assertEquals(1, registry.activeCount)
        assertFalse(registry.isPaused)
        assertEquals(1, target.resumeCalls)
    }

    @Test
    fun overlappingUiAndPluginOwnersWaitUntilLastRelease() {
        val registry = WebViewTimerLeaseRegistry()
        val uiOwner = Any()
        val pluginOwner = Any()
        val target = FakeTimerTarget()

        registry.activate(uiOwner, target)
        registry.activate(pluginOwner, target)
        assertEquals(2, registry.activeCount)

        registry.deactivate(uiOwner)
        assertEquals(1, registry.activeCount)
        assertFalse(registry.isPaused)
        assertEquals(0, target.pauseCalls)

        registry.deactivate(pluginOwner)
        assertEquals(0, registry.activeCount)
        assertTrue(registry.isPaused)
        assertEquals(1, target.pauseCalls)
    }

    @Test
    fun discardDropsCrashedOwnerWithoutTouchingTarget() {
        val registry = WebViewTimerLeaseRegistry()
        val crashedOwner = Any()
        val liveOwner = Any()
        val target = FakeTimerTarget()

        registry.activate(crashedOwner, target)
        registry.discard(crashedOwner)
        assertEquals(0, registry.activeCount)
        assertFalse(registry.isPaused)
        assertEquals(0, target.pauseCalls)

        registry.activate(liveOwner, target)
        registry.deactivate(liveOwner)
        assertTrue(registry.isPaused)
        assertEquals(1, target.pauseCalls)
    }

    @Test
    fun duplicateDeactivateAndDiscardAreIdempotent() {
        val registry = WebViewTimerLeaseRegistry()
        val owner = Any()
        val target = FakeTimerTarget()

        registry.activate(owner, target)
        registry.deactivate(owner)
        registry.deactivate(owner)
        registry.discard(owner)

        assertEquals(0, registry.activeCount)
        assertTrue(registry.isPaused)
        assertEquals(1, target.pauseCalls)
    }
}
