package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextField as TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.FullScreen
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.getQuickMessagesOfAssistant
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.SlashCommandCall
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import org.koin.compose.koinInject

/**
 * 按窗口高度与键盘态动态推导输入栏最大行数（范围 2..6）：
 * 横屏/小屏/分屏时自动收紧避免顶满视口，大屏竖屏允许最多 6 行编辑长提示词。
 */
internal fun resolveComposerMaxLines(windowHeightDp: Int, imeVisible: Boolean): Int {
    if (windowHeightDp <= 0) return 5
    val budgetDp = if (imeVisible) windowHeightDp * 0.14f else windowHeightDp * 0.18f
    return (budgetDp / 22f).roundToInt().coerceIn(2, 6)
}

@Composable
internal fun TextInputRow(
    state: ChatInputState,
    completionProviders: List<ChatCompletionProvider>,
    onExecuteSlashCommand: (SlashCommandCall) -> Unit,
    onSendMessage: () -> Unit,
    hasPendingInteraction: Boolean = false,
    imeVisible: Boolean = false,
    showEditKeepFollowing: Boolean = false,
    editKeepFollowing: Boolean = true,
    onEditKeepFollowingChange: (Boolean) -> Unit = {},
) {
    val settings = LocalSettings.current
    val filesManager: FilesManager = koinInject()
    val assistant = settings.getCurrentAssistant()
    val quickMessages = remember(settings.quickMessages, assistant.quickMessageIds) {
        settings.getQuickMessagesOfAssistant(assistant)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (state.isEditing()) {
            Surface(
                shape = appSkinRoundedShape(16f),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = stringResource(R.string.editing))
                    if (showEditKeepFollowing) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = stringResource(R.string.chat_edit_keep_following),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = editKeepFollowing,
                            onCheckedChange = onEditKeepFollowingChange,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.cancel_edit),
                        modifier = Modifier.clickable { state.exitEditingMode() }
                    )
                }
            }
        }

        var isFocused by remember { mutableStateOf(false) }
        var isFullScreen by remember { mutableStateOf(false) }
        val inlineScrollState = rememberScrollState()
        val fullScreenScrollState = rememberScrollState()
        val inputFocusRequester = remember { FocusRequester() }
        var restoreInputFocus by remember { mutableStateOf(false) }
        var inlineHeightPx by remember { mutableStateOf(0) }
        val density = LocalDensity.current
        val focusManager = LocalFocusManager.current
        val completionPopupState = rememberCompletionPopupState(
            textState = state.textContent,
            providers = completionProviders,
            active = isFocused && !isFullScreen,
        )
        val attachmentToaster = LocalToaster.current
        val receiveContentListener = remember(
            settings.displaySetting.pasteLongTextAsFile, settings.displaySetting.pasteLongTextThreshold
        ) {
            ReceiveContentListener { transferableContent ->
                when {
                    transferableContent.hasMediaType(MediaType.Image) -> {
                        transferableContent.consume { item ->
                            val uri = item.uri
                            if (uri != null) {
                                state.addImages(
                                    filesManager.createChatFilesByContents(
                                        listOf(uri), onRejected = { attachmentToaster.show(it) },
                                    )
                                )
                            }
                            uri != null
                        }
                    }

                    settings.displaySetting.pasteLongTextAsFile && transferableContent.hasMediaType(MediaType.Text) -> {
                        transferableContent.consume { item ->
                            val text = item.text?.toString()
                            if (text != null && text.length > settings.displaySetting.pasteLongTextThreshold) {
                                val document = filesManager.createChatTextFile(text)
                                state.addFiles(listOf(document))
                                true
                            } else {
                                false
                            }
                        }
                    }

                    else -> transferableContent
                }
            }
        }

        completionPopupState.list?.takeIf { it.items.isNotEmpty() }?.let { list ->
            CompletionPopup(
                completionList = list,
                onItemClick = { item ->
                    if (completionPopupState.matchesCurrent(state.textContent)) {
                        state.applyCompletion(
                            replacementRange = list.replacementRange,
                            item = item,
                            onExecuteSlashCommand = onExecuteSlashCommand,
                        )
                    }
                    completionPopupState.dismiss()
                },
            )
        }

        LaunchedEffect(isFullScreen, restoreInputFocus) {
            if (!isFullScreen && restoreInputFocus) {
                inputFocusRequester.requestFocus()
                restoreInputFocus = false
            }
        }
        val configuration = LocalConfiguration.current
        val maxInputLines = remember(configuration.screenHeightDp, imeVisible) {
            resolveComposerMaxLines(configuration.screenHeightDp, imeVisible)
        }
        // Both hosts share TextFieldState, but only one may observe/layout it at a time.
        // Keep each host's scroll state outside this branch so switching does not reset it.
        if (!isFullScreen) TextField(
            state = state.textContent,
            scrollState = inlineScrollState,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_input")
                .focusRequester(inputFocusRequester)
                .onSizeChanged { inlineHeightPx = it.height }
                .contentReceiver(receiveContentListener)
                .onFocusChanged {
                    isFocused = it.isFocused
                },
            shape = MaterialTheme.shapes.largeIncreased,
            placeholder = {
                Text(
                    stringResource(
                        if (hasPendingInteraction && !state.isEditing()) {
                            R.string.chat_input_placeholder_pending_interaction
                        } else {
                            R.string.chat_input_placeholder
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = maxInputLines),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (settings.displaySetting.sendOnEnter) ImeAction.Send else ImeAction.Default
            ),
            onKeyboardAction = {
                if (settings.displaySetting.sendOnEnter && state.canSend()) {
                    onSendMessage()
                }
            },
            colors = TextFieldDefaults.colors().copy(
                unfocusedIndicatorColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
            trailingIcon = {
                if (isFocused) {
                    IconButton(
                        modifier = Modifier.testTag("chat_input_expand"),
                        onClick = {
                            focusManager.clearFocus()
                            completionPopupState.dismiss()
                            isFullScreen = true
                        }) {
                        Icon(HugeIcons.FullScreen, null)
                    }
                }
            },
            leadingIcon = if (quickMessages.isNotEmpty()) {
                {
                    QuickMessageButton(quickMessages = quickMessages, state = state)
                }
            } else null,
        ) else Spacer(Modifier.height(with(density) { inlineHeightPx.toDp() }))
        if (isFullScreen) {
            FullScreenEditor(state = state, scrollState = fullScreenScrollState) {
                isFullScreen = false
                restoreInputFocus = true
            }
        }
    }
}
