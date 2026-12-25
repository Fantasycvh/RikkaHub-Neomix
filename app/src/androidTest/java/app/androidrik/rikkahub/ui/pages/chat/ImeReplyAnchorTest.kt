package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.ui.hooks.ImeLazyListAutoScroller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Drives every IME animation frame through the real scroller and LazyColumn. */
class ImeReplyAnchorTest {
    @get:Rule val compose = createAndroidComposeRule<SketchTestHostActivity>()
    private val ime = TestImeInsets()
    private val loading = mutableStateOf(false)
    private val generation = mutableIntStateOf(0)
    private val replyIndex = mutableIntStateOf(-1)
    private val blocked = mutableStateOf(false)
    private val anchoredMode = mutableStateOf(true)
    private val list = LazyListState(firstVisibleItemIndex = 20)
    private lateinit var anchor: ReplyStartAnchorState
    private val disabledTailHeights = mutableListOf<Int>()

    private fun mount() {
        compose.setContent {
            anchor = remember(generation.intValue) { ReplyStartAnchorState() }
            val enabled = anchoredMode.value && loading.value
            val tail = rememberAnchorTailMinHeight(
                listState = list, enabled = enabled, dragging = false, anchorState = anchor,
                anchorRowIndex = { replyIndex.intValue }, lastRowKey = "reply", bottomKey = "bottom",
            )
            if (!enabled) SideEffect { disabledTailHeights += tail.intValue }
            ImeLazyListAutoScroller(list, ime) { delta ->
                !blocked.value && (!enabled || anchor.allowsImeScroll(delta))
            }
            LazyColumn(Modifier.height(400.dp).windowInsetsPadding(ime), state = list) {
                items(60) { Box(Modifier.height(40.dp)) }
                item(key = "reply") { Box(Modifier.anchorTailMinHeight(tail).height(40.dp)) }
                item(key = "bottom") { Box(Modifier.height(1.dp)) }
            }
            if (enabled) {
                AnchorReplyStartEffect("chat", generation.intValue, true, false,
                    targetIndex = { replyIndex.intValue }, released = anchor.released,
                ) { list.requestScrollToItem(it) }
            }
        }
    }

    private fun imeFrame(height: Int) {
        compose.runOnIdle { ime.height.intValue = height }
        compose.waitForIdle()
    }

    @Test fun closingImeNeverMovesOrReleasesReplyAnchorIncludingFinalZeroFrame() {
        mount()
        imeFrame(300)
        compose.runOnIdle { loading.value = true; replyIndex.intValue = 60 }
        compose.waitForIdle()
        for (height in listOf(240, 180, 120, 60, 0)) {
            imeFrame(height)
            compose.runOnIdle {
                assertEquals(60, list.firstVisibleItemIndex)
                assertEquals(0, list.firstVisibleItemScrollOffset)
                assertFalse(anchor.released)
            }
        }
    }

    @Test fun blockedFramesAreNotReplayedWhenImeReopensAndCallbackChanges() {
        mount()
        compose.runOnIdle { anchoredMode.value = false; blocked.value = true }
        imeFrame(300)
        imeFrame(150)
        imeFrame(0)
        compose.runOnIdle {
            assertEquals(20, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
            blocked.value = false
        }
        imeFrame(50)
        compose.runOnIdle {
            assertEquals(20, list.firstVisibleItemIndex)
            assertEquals(50, list.firstVisibleItemScrollOffset)
        }
        imeFrame(0)
        compose.runOnIdle {
            assertEquals(20, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun replacingAnchorWithContinuationDropsPaddingBeforeTheFirstMeasure() {
        mount()
        compose.runOnIdle { loading.value = true; replyIndex.intValue = 60 }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(60, list.firstVisibleItemIndex)
            disabledTailHeights.clear()
            generation.intValue++
            anchoredMode.value = false
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(disabledTailHeights.isNotEmpty())
            assertTrue("Old reply padding reached a continuation frame", disabledTailHeights.all { it == 0 })
            assertTrue(list.firstVisibleItemIndex < 60)
        }
    }

    @Test fun releasedAnchorDoesNotStealNavigationAndNextGenerationOwnsAnchorAgain() {
        mount()
        compose.runOnIdle { loading.value = true; anchor.release() }
        imeFrame(50)
        compose.runOnIdle { replyIndex.intValue = 60 }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(20, list.firstVisibleItemIndex)
            assertTrue(anchor.released)
            generation.intValue++
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(60, list.firstVisibleItemIndex)
            assertFalse(anchor.released)
        }
        imeFrame(0)
        compose.runOnIdle { assertEquals(60, list.firstVisibleItemIndex); assertFalse(anchor.released) }
    }

    private class TestImeInsets : WindowInsets {
        val height = mutableIntStateOf(0)
        override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getTop(density: Density) = 0
        override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getBottom(density: Density) = height.intValue
    }
}
