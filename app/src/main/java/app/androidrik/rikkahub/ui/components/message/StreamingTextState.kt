package app.androidrik.rikkahub.ui.components.message

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import app.androidrik.rikkahub.ui.components.motion.rememberVisualWorkActive

/**
 * One clock per active tail. Reading the state is deferred to the text host or document
 * collector so a display tick never invalidates the conversation or its action callbacks.
 */
@Composable
internal fun rememberStreamingText(
    source: String,
    identity: Any?,
    enabled: Boolean,
): State<String>? {
    if (!enabled || !rememberVisualWorkActive()) return null

    // A null slot while waiting for the assistant lets us pace even a large first packet.
    // Mounting mid-answer (including resuming from the background) keeps existing text.
    val initialSlot = remember { identity }
    if (identity == null) return null
    val latest = rememberUpdatedState(source)
    val shown = remember(identity) { mutableStateOf(if (identity == initialSlot) source else "") }
    LaunchedEffect(shown) {
        val pacer = StreamingTextPacer(shown.value)
        snapshotFlow { latest.value }.collect {
            if (latest.value == shown.value) return@collect
            do {
                val now = withFrameNanos { it / 1_000_000L }
                val text = latest.value
                val end = pacer.advance(text, now)
                if (end != shown.value.length || end == text.length) {
                    shown.value = text.substring(0, end)
                }
            } while (pacer.pending)
        }
    }
    // A retry, branch rewrite or truncation must hide the old suffix in this very composition.
    return remember(shown, latest) {
        derivedStateOf {
            val current = latest.value
            shown.value.takeIf { current.startsWith(it) } ?: current
        }
    }
}
