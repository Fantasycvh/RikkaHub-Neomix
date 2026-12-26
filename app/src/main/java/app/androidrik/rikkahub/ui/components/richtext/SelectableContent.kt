package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import me.rerere.bettertext.text.BetterSelectionContainer
import me.rerere.bettertext.text.BetterSelectionGroup
import kotlin.uuid.Uuid

private val LocalInSelectionContainer = staticCompositionLocalOf { false }
private val LocalSharedSelectionHost = staticCompositionLocalOf { false }

/** 聊天消息内部选区分组标识，供划选引用反查源消息。 */
internal data class MessageSelectionGroup(
    val messageId: Uuid,
    val slot: String,
)

@Composable
private fun ProvideQuoteTextToolbar(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    val baseToolbar = LocalTextToolbar.current
    val view = LocalView.current
    val quoteLabel = stringResource(R.string.chat_message_quote_and_ask)
    val quoteToolbar = remember(view) { QuoteTextToolbar(view, quoteLabel) }
    SideEffect {
        quoteToolbar.quoteLabel = quoteLabel
        if (!enabled) {
            quoteToolbar.hide()
        }
    }
    DisposableEffect(quoteToolbar) {
        onDispose { quoteToolbar.hide() }
    }
    val activeToolbar = if (enabled) quoteToolbar else baseToolbar
    CompositionLocalProvider(LocalTextToolbar provides activeToolbar, content = content)
}

/**
 * 让 [content] 里的 BetterText 可以长按选择。
 *
 * 已经在一个选择容器里时直接并入外层，比如消息里的代码块，这样代码能和正文连着选；
 * 不在时（如更新日志里的代码块）自己建一个。不要在这里面再套 `BetterSelectionContainer`，
 * 里层的容器会把文字从外层拿走。
 */
@Composable
fun SelectableContent(
    group: Any? = null,
    separatorBefore: String = "\n",
    onQuoteSelection: ((String) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (LocalInSelectionContainer.current) {
        content()
    } else if (LocalSharedSelectionHost.current) {
        val key = group ?: remember { Any() }
        BetterSelectionGroup(key, separatorBefore) {
            CompositionLocalProvider(LocalInSelectionContainer provides true, content)
        }
    } else {
        val baseToolbar = LocalTextToolbar.current
        val currentOnQuote by rememberUpdatedState(onQuoteSelection)
        ProvideQuoteTextToolbar(enabled = onQuoteSelection != null) {
            BetterSelectionContainer(
                onQuoteSelection = if (onQuoteSelection != null) {
                    { _, selected ->
                        extractQuoteAndClearSelection(
                            selectedText = selected,
                            clearSelection = {},
                            onQuote = { normalized -> currentOnQuote?.invoke(normalized) },
                        )
                    }
                } else {
                    null
                },
            ) {
                CompositionLocalProvider(
                    LocalTextToolbar provides baseToolbar,
                    LocalInSelectionContainer provides true,
                    content = content,
                )
            }
        }
    }
}

/** One bounded gesture container, independent selection groups for each message/text part. */
@Composable
internal fun SharedSelectableContent(
    documentText: (Any?) -> String?,
    modifier: Modifier = Modifier,
    obscuredPadding: PaddingValues = PaddingValues(),
    onQuoteSelection: ((group: Any?, text: String) -> Unit)? = null,
    canQuoteGroup: ((group: Any?) -> Boolean)? = null,
    content: @Composable () -> Unit,
) {
    val baseToolbar = LocalTextToolbar.current
    val currentOnQuote by rememberUpdatedState(onQuoteSelection)
    ProvideQuoteTextToolbar(enabled = onQuoteSelection != null) {
        BetterSelectionContainer(
            documentText = documentText,
            modifier = modifier,
            obscuredPadding = obscuredPadding,
            onQuoteSelection = if (onQuoteSelection != null) {
                { group, selected -> currentOnQuote?.invoke(group, selected) }
            } else {
                null
            },
            canQuoteGroup = canQuoteGroup,
        ) {
            CompositionLocalProvider(
                LocalTextToolbar provides baseToolbar,
                LocalSharedSelectionHost provides true,
                LocalInSelectionContainer provides false,
                content = content,
            )
        }
    }
}
