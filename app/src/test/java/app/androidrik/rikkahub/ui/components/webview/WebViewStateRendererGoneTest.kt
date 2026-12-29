package app.androidrik.rikkahub.ui.components.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewStateRendererGoneTest {
    @Test
    fun stalePoolViewRendererGoneDoesNotAffectCurrentState() {
        val initialData = WebContent.Data("<html><body>ok</body></html>")
        val state = WebViewState(initialContent = initialData).apply {
            isLoading = true
            loadingProgress = 0.6f
            canGoBack = true
            canGoForward = true
            lastLoadedData = initialData
        }

        val handled = state.onRendererGoneIfMatches(matchesCurrent = false)

        assertFalse(handled)
        assertFalse(state.renderProcessCrashed)
        assertTrue(state.isLoading)
        assertEquals(0.6f, state.loadingProgress, 0.001f)
        assertTrue(state.canGoBack)
        assertTrue(state.canGoForward)
        assertNotNull(state.lastLoadedData)
    }

    @Test
    fun currentViewRendererGoneResetsFlagsAndClearsLastLoadedData() {
        val initialData = WebContent.Data("<html><body>ok</body></html>")
        val state = WebViewState(initialContent = initialData).apply {
            isLoading = true
            loadingProgress = 0.4f
            canGoBack = true
            canGoForward = true
            lastLoadedData = initialData
        }

        val handled = state.onRendererGoneIfMatches(matchesCurrent = true)

        assertTrue(handled)
        assertTrue(state.renderProcessCrashed)
        assertNull(state.lastLoadedData)
        assertFalse(state.isLoading)
        assertEquals(0f, state.loadingProgress, 0.001f)
        assertFalse(state.canGoBack)
        assertFalse(state.canGoForward)
    }

    @Test
    fun reloadLoadUrlAndLoadDataClearRendererGoneFlag() {
        val state = WebViewState(initialContent = WebContent.Url("https://example.com"))

        assertTrue(state.onRendererGoneIfMatches(matchesCurrent = true))
        state.reload()
        assertFalse(state.renderProcessCrashed)
        assertTrue(state.forceReload)

        assertTrue(state.onRendererGoneIfMatches(matchesCurrent = true))
        state.loadUrl("https://example.org")
        assertFalse(state.renderProcessCrashed)

        assertTrue(state.onRendererGoneIfMatches(matchesCurrent = true))
        state.loadData("<html><body>reloaded</body></html>")
        assertFalse(state.renderProcessCrashed)
    }
}
