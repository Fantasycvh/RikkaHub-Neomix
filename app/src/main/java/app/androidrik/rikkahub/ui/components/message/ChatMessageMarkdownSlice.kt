package app.androidrik.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.ui.components.richtext.LocalTikzInlineSolidifyAction
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.richtext.SelectableContent
import app.androidrik.rikkahub.ui.components.richtext.TikzInlineSolidifyAction
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalWorkspaceId
import app.androidrik.rikkahub.ui.pages.chat.isDenseContinuation
import app.androidrik.rikkahub.ui.theme.ChatLayoutSection
import app.androidrik.rikkahub.ui.theme.ChatMessageLayoutHost
import app.androidrik.rikkahub.ui.theme.LocalChatFontFamily
import app.androidrik.rikkahub.ui.theme.LocalChatTextGradient
import app.androidrik.rikkahub.ui.theme.adaptiveContentColor
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.theme.rememberChatFontFamily
import kotlin.uuid.Uuid

/**
 * Ultra-lightweight, skippable host for collapsed large-block previews.
 * Takes only scalar/immutable preview parameters (never [ChatMessageSlice.Markdown] or
 * [MarkdownRenderUnit]), so background streaming growth skips the entire slice host in O(1)
 * while [preview] remains unchanged.
 */
@Composable
internal fun ChatMessageCollapsedPreviewSlice(
    unitId: Long,
    first: Boolean,
    last: Boolean,
    continuation: Boolean,
    group: Any,
    preview: String,
    nodeId: Uuid,
    role: MessageRole,
    onExpand: (Long) -> Unit,
    onOpenCopySheet: (Uuid) -> Unit,
    onEditUserMessage: ((Uuid) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current.displaySetting
    val appearance = rememberChatAppearance(settings)
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    val baseStyle = LocalTextStyle.current
    val textStyle = remember(baseStyle, appearance.typography.sizeRatio, chatFontFamily) {
        baseStyle.copy(
            fontSize = baseStyle.fontSize * appearance.typography.sizeRatio,
            lineHeight = baseStyle.lineHeight * appearance.typography.sizeRatio,
            fontFamily = chatFontFamily,
        )
    }
    val onReadFullText: () -> Unit = remember(nodeId, onOpenCopySheet) { { onOpenCopySheet(nodeId) } }
    val onExpandClick: () -> Unit = remember(unitId, onExpand) { { onExpand(unitId) } }
    val onUserClick: (() -> Unit)? = if (role == MessageRole.USER && onEditUserMessage != null) {
        remember(nodeId, onEditUserMessage) { { onEditUserMessage(nodeId) } }
    } else {
        null
    }

    CompositionLocalProvider(LocalChatTextGradient provides appearance.typography.gradient) {
        ChatMessageLayoutHost(
            layout = appearance.layout,
            isUser = role == MessageRole.USER,
            modifier = modifier,
            section = ChatLayoutSection.BODY,
            leading = {},
            header = {},
            footer = {},
            body = {
                ProvideTextStyle(textStyle) {
                    CollapsedPreviewBubble(
                        role = role,
                        first = first,
                        last = last,
                        continuation = continuation,
                        group = group,
                        unitId = unitId,
                        preview = preview,
                        appearance = appearance,
                        onExpand = onExpandClick,
                        onReadFullText = onReadFullText,
                        onUserClick = onUserClick,
                    )
                }
            },
        )
    }
}

/**
 * Lightweight, skippable host for expanded [ChatMessageSlice.Markdown] rows in [ChatList].
 * Decouples settled body slices from the mutating streaming [MessageNode] and action-sheet lambdas.
 */
@Composable
internal fun ChatMessageMarkdownSlice(
    slice: ChatMessageSlice.Markdown,
    nodeId: Uuid,
    messageId: Uuid,
    role: MessageRole,
    groupSpeakerId: Uuid?,
    groupSpeakerName: String?,
    assistant: Assistant?,
    onClickCitation: (Uuid, String) -> Unit,
    onEditUserMessage: ((Uuid) -> Unit)?,
    onCollapsePreview: ((Long) -> Unit)?,
    onSolidifyTikz: suspend (nodeId: Uuid, messageId: Uuid, code: String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val allSettings = LocalSettings.current
    val settings = allSettings.displaySetting
    val appearance = rememberChatAppearance(settings)
    val messageAssistant = if (groupSpeakerId != null) {
        remember(groupSpeakerId, groupSpeakerName, allSettings.assistants) {
            val actual = allSettings.assistants.find { it.id == groupSpeakerId }
            (actual ?: Assistant(id = groupSpeakerId)).copy(
                name = groupSpeakerName ?: actual?.name.orEmpty(),
                useAssistantAvatar = true,
                workspaceId = null,
                extraWorkspaceIds = emptySet(),
            )
        }
    } else {
        assistant
    }
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    val baseStyle = LocalTextStyle.current
    val textStyle = remember(baseStyle, appearance.typography.sizeRatio, chatFontFamily) {
        baseStyle.copy(
            fontSize = baseStyle.fontSize * appearance.typography.sizeRatio,
            lineHeight = baseStyle.lineHeight * appearance.typography.sizeRatio,
            fontFamily = chatFontFamily,
        )
    }
    val currentSolidify by rememberUpdatedState(onSolidifyTikz)
    val inlineTikzSolidify = remember(nodeId, messageId) {
        TikzInlineSolidifyAction(nodeId) { code -> currentSolidify(nodeId, messageId, code) }
    }
    val workspaceId = messageAssistant?.workspaceId?.toString()
    val uriHandler = rememberWorkspaceUriHandler(workspaceId)
    val continuation = slice.unit.isDenseContinuation
    val onUserClick: (() -> Unit)? = if (role == MessageRole.USER && onEditUserMessage != null) {
        remember(nodeId, onEditUserMessage) { { onEditUserMessage(nodeId) } }
    } else {
        null
    }

    CompositionLocalProvider(
        LocalWorkspaceId provides workspaceId,
        LocalUriHandler provides uriHandler,
        LocalTikzInlineSolidifyAction provides inlineTikzSolidify,
        LocalChatTextGradient provides appearance.typography.gradient,
    ) {
        ChatMessageLayoutHost(
            layout = appearance.layout,
            isUser = role == MessageRole.USER,
            modifier = modifier,
            section = ChatLayoutSection.BODY,
            leading = {},
            header = {},
            footer = {},
            body = {
                ProvideTextStyle(textStyle) {
                    ExpandedMarkdownSliceBubble(
                        role = role,
                        slice = slice,
                        continuation = continuation,
                        appearance = appearance,
                        messageId = messageId,
                        onClickCitation = onClickCitation,
                        onCollapsePreview = onCollapsePreview,
                        onUserClick = onUserClick,
                    )
                }
            },
        )
    }
}

@Composable
private fun CollapsedPreviewBubble(
    role: MessageRole,
    first: Boolean,
    last: Boolean,
    continuation: Boolean,
    group: Any,
    unitId: Long,
    preview: String,
    appearance: ChatAppearance,
    onExpand: () -> Unit,
    onReadFullText: () -> Unit,
    onUserClick: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val fontSize = LocalTextStyle.current.fontSize
    val spacing = when {
        continuation -> 0.dp
        fontSize.isSp -> with(density) { fontSize.toDp() }
        else -> 12.dp
    }
    val segment = BubbleSegment(first, last, spacing, group, unitId)
    val user = role == MessageRole.USER
    val baseColor = chatBubbleBaseColor(user)
    SelectableContent(
        group = group,
        separatorBefore = if (continuation) "" else "\n",
    ) {
        ChatBubbleSurface(
            style = if (user) appearance.userBubble else appearance.assistantBubble,
            defaultColor = baseColor,
            defaultContentColor = if (user) adaptiveContentColor(baseColor) else MaterialTheme.colorScheme.onSurface,
            padWhenHidden = user,
            onClick = if (user) onUserClick else null,
            tailAtEnd = user == appearance.layout.userAlignEnd,
            modifier = Modifier.fillMaxWidth(),
            segment = segment,
        ) {
            CollapsedMarkdownPreview(preview, onExpand, onReadFullText)
        }
    }
}

@Composable
private fun ExpandedMarkdownSliceBubble(
    role: MessageRole,
    slice: ChatMessageSlice.Markdown,
    continuation: Boolean,
    appearance: ChatAppearance,
    messageId: Uuid,
    onClickCitation: (Uuid, String) -> Unit,
    onCollapsePreview: ((Long) -> Unit)?,
    onUserClick: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val fontSize = LocalTextStyle.current.fontSize
    val spacing = when {
        continuation -> 0.dp
        fontSize.isSp -> with(density) { fontSize.toDp() }
        else -> 12.dp
    }
    val segment = BubbleSegment(slice.first, slice.last, spacing, slice.group, slice.unit.id)
    val user = role == MessageRole.USER
    val baseColor = chatBubbleBaseColor(user)
    val handleCitation: (String) -> Unit = remember(messageId, onClickCitation) {
        { citationId -> onClickCitation(messageId, citationId) }
    }
    SelectableContent(
        group = slice.group,
        separatorBefore = if (continuation) "" else "\n",
    ) {
        ChatBubbleSurface(
            style = if (user) appearance.userBubble else appearance.assistantBubble,
            defaultColor = baseColor,
            defaultContentColor = if (user) adaptiveContentColor(baseColor) else MaterialTheme.colorScheme.onSurface,
            padWhenHidden = user,
            onClick = if (user) onUserClick else null,
            tailAtEnd = user == appearance.layout.userAlignEnd,
            modifier = Modifier.fillMaxWidth(),
            segment = segment,
        ) {
            if (slice.preview != null && onCollapsePreview != null) {
                TextButton(onClick = { onCollapsePreview(slice.unit.id) }) {
                    Text(stringResource(R.string.chat_message_long_collapse))
                }
            }
            MarkdownBlock(
                documentKey = null,
                content = "",
                renderUnit = slice.unit,
                renderDocument = null,
                unitFootnotes = slice.footnotes,
                onClickCitation = handleCitation,
                streaming = false,
                blockFadeIn = false,
            )
        }
    }
}

/** Keeps an unchanged collapsed fallback out of the streaming tail's recomposition path. */
@Composable
internal fun CollapsedMarkdownPreview(
    preview: String,
    expandedState: MutableState<Boolean>,
    onReadFullText: (() -> Unit)?,
) {
    val onExpand: () -> Unit = remember(expandedState) { { expandedState.value = true } }
    CollapsedMarkdownPreview(preview, onExpand, onReadFullText)
}

@Composable
internal fun CollapsedMarkdownPreview(
    preview: String,
    onExpand: () -> Unit,
    onReadFullText: (() -> Unit)?,
) {
    // Keep the long, unchanged preview display list when the streaming bubble redraws.
    Column(Modifier.graphicsLayer()) {
        Text(stringResource(R.string.chat_message_long_collapsed_title), style = MaterialTheme.typography.labelLarge)
        Row {
            if (onReadFullText != null) {
                TextButton(onClick = onReadFullText) { Text(stringResource(R.string.chat_message_long_view_raw)) }
            }
            TextButton(onClick = onExpand) { Text(stringResource(R.string.chat_message_long_expand_formatted)) }
        }
        me.rerere.bettertext.text.BetterText(preview, style = LocalTextStyle.current, maxLines = 64)
    }
}
