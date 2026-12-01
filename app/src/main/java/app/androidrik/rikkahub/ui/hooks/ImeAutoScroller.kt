package app.androidrik.rikkahub.ui.hooks

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ImeLazyListAutoScroller(
    lazyListState: LazyListState,
    imeInsets: WindowInsets = WindowInsets.ime,
    onScrollStateChange: (Boolean) -> Unit = {},
    canScroll: (delta: Int) -> Boolean = { true },
) {
    val localDensity = LocalDensity.current
    var imeHeight by remember(lazyListState) { mutableIntStateOf(0) }
    val currentCanScroll by rememberUpdatedState(canScroll)
    val currentOnScrollStateChange by rememberUpdatedState(onScrollStateChange)
    val currentImeInsets by rememberUpdatedState(imeInsets)
    LaunchedEffect(lazyListState, localDensity) {
        snapshotFlow {
            currentImeInsets.getBottom(localDensity)
        }.collect { keyboardHeight ->
            // Snapshot apply notifications (including test interceptors) can resume a collector
            // on an IO thread. LazyList scrolling may synchronously measure the Android owner.
            withContext(Dispatchers.Main.immediate) {
                val delta = keyboardHeight - imeHeight
                // Even blocked/fully hidden frames become the next baseline. Never replay
                // their accumulated distance when an anchor releases or the IME reopens.
                imeHeight = keyboardHeight
                if (delta != 0 && currentCanScroll(delta)) {
                    currentOnScrollStateChange(true)
                    try {
                        lazyListState.scrollBy(delta.toFloat())
                    } finally {
                        currentOnScrollStateChange(false)
                    }
                }
            }
        }
    }
}
