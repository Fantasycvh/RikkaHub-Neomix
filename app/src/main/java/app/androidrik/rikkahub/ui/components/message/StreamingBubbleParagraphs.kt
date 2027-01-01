package app.androidrik.rikkahub.ui.components.message

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Call under the message/part and transform keys. Only immutable strings cross dispatchers;
 * the UI owns macro/regex evaluation and shares that result with the single-bubble renderer.
 */
@Composable
internal fun rememberBubbleParagraphs(
    source: String,
    text: String,
    streaming: Boolean,
    keepFootnotesTogether: Boolean,
): BubbleParagraphs {
    // History and the final flush must reflect the exact non-streaming grammar immediately.
    if (!streaming) return remember(source, text, keepFootnotesTogether) {
        BubbleParagraphs.parse(source, text, false, keepFootnotesTogether)
    }

    val frame = remember(keepFootnotesTogether) {
        mutableStateOf(BubbleParagraphs.parse(source, text, true, keepFootnotesTogether))
    }
    val displayed = frame.value
    if (!displayed.isPrefixOf(source, text)) {
        // Discard the old worker and replace rewrites/truncations in this composition.
        val reset = remember(source, text, keepFootnotesTogether) {
            BubbleParagraphs.parse(source, text, true, keepFootnotesTogether)
        }
        LaunchedEffect(frame, reset) { frame.value = reset }
        return reset
    }

    val latest = rememberUpdatedState(source to text)
    LaunchedEffect(frame) {
        // One serial worker. While parsing, snapshotFlow coalesces updates to the newest input
        // instead of enqueueing tokens or cancelling every slow parse before it can finish.
        snapshotFlow { latest.value }.collect { (raw, processed) ->
            val previous = frame.value
            if (previous.source == raw && previous.text == processed) return@collect
            val next = withContext(Dispatchers.Default) {
                BubbleParagraphs.parse(raw, processed, true, keepFootnotesTogether, previous)
            }
            val (currentSource, currentText) = latest.value
            if (next.isPrefixOf(currentSource, currentText)) frame.value = next
        }
    }
    return displayed
}
