package app.androidrik.rikkahub.ui.components.message

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
    finishing: Boolean = false,
): State<String>? {
    if (!enabled || !rememberVisualWorkActive()) return null

    // A null slot while waiting for the assistant lets us pace even a large first packet.
    // Mounting mid-answer (including resuming from the background) keeps existing text.
    val initialSlot = remember { identity }
    if (identity == null) return null
    // Only an already active slot may drain. History, restored pages and later edits
    // must never start a new playback from a finished message.
    val live = remember(identity) { mutableStateOf(!finishing) }
    if (finishing) {
        if (!live.value || source != remember(identity) { source }) return null
    } else if (!live.value) {
        SideEffect { live.value = true }
    }
    val latest = rememberUpdatedState(source)
    val closing = rememberUpdatedState(finishing)
    val shown = remember(identity) { mutableStateOf(if (identity == initialSlot) source else "") }
    LaunchedEffect(shown) {
        val pacer = StreamingTextPacer(shown.value)
        snapshotFlow { latest.value to closing.value }.collect {
            while (latest.value != shown.value) {
                val now = withFrameNanos { it / 1_000_000L }
                val text = latest.value
                val end = pacer.advance(text, now, finishing = closing.value)
                if (end != shown.value.length || end == text.length) {
                    shown.value = text.substring(0, end)
                }
            }
            if (closing.value) live.value = false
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
