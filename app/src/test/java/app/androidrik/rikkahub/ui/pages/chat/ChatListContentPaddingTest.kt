package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.ui.components.cards.VerticalBounds
import app.androidrik.rikkahub.ui.components.cards.cardViewport
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListContentPaddingTest {
    @Test
    fun `construction is lazy and keeps the chat margin independent of scaffold side insets`() {
        var reads = 0
        val scaffold = object : PaddingValues by PaddingValues(horizontal = 20.dp) {
            override fun calculateTopPadding() = 15.dp.also { reads++ }
            override fun calculateBottomPadding() = 48.dp.also { reads++ }
        }
        val padding = ChatListContentPadding(scaffold, 12.dp)
        for (direction in LayoutDirection.entries) {
            assertEquals(12.dp, padding.calculateLeftPadding(direction))
            assertEquals(12.dp, padding.calculateRightPadding(direction))
        }
        assertEquals(0, reads)
        assertEquals(27.dp, padding.calculateTopPadding())
        assertEquals(92.dp, padding.calculateBottomPadding())
    }

    @Test
    fun `IME changes the observed viewport even when the host does not move`() = runBlocking {
        val bottom = mutableStateOf(48.dp)
        val scaffold = object : PaddingValues by PaddingValues(top = 15.dp) {
            override fun calculateBottomPadding() = bottom.value
        }
        val padding = ChatListContentPadding(scaffold, 12.dp)
        val host = VerticalBounds(10f, 1010f)
        val density = Density(2f)
        val observed = async(start = CoroutineStart.UNDISPATCHED) {
            snapshotFlow { host.cardViewport(padding, density) }.take(2).toList()
        }
        Snapshot.withMutableSnapshot { bottom.value = 300.dp }
        assertEquals(
            listOf(VerticalBounds(64f, 826f), VerticalBounds(64f, 322f)),
            withTimeout(5_000L) { observed.await() },
        )
        // When the keyboard covers the entire host, preserve the pool’s original full-bounds fallback.
        val shortHost = VerticalBounds(10f, 100f)
        assertEquals(shortHost, shortHost.cardViewport(padding, density))
    }
}
