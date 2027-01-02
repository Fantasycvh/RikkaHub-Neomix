package app.androidrik.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.toJavaLocalDateTime
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.toQuotedMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit01
import me.rerere.hugeicons.stroke.FavouriteCircle
import me.rerere.hugeicons.stroke.GitBranch
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.QuoteUp
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.StopCircle
import me.rerere.hugeicons.stroke.TextSelection
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.hugeicons.stroke.WebDesign01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.RikkaConfirmDialog
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.data.scheduled.followUpText
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.chat.LocalChatFollowUp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Lucide
import app.androidrik.rikkahub.ui.context.LocalTTSState
import app.androidrik.rikkahub.utils.extractQuotedContentAsText
import app.androidrik.rikkahub.utils.removeBracketedContent
import app.androidrik.rikkahub.utils.toLocalString
import app.androidrik.rikkahub.utils.toMessageTimeString
import java.util.Locale

@Composable
fun ColumnScope.ChatMessageActionButtons(
    message: UIMessage,
    node: MessageNode,
    onUpdate: (MessageNode) -> Unit,
    onRegenerate: () -> Unit,
    onOpenActionSheet: () -> Unit,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
) {
    val context = LocalContext.current
    val settings = LocalSettings.current
    var isPendingDelete by remember { mutableStateOf(false) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    val copyMessage = rememberMessageCopy(message)
    val pinnable = LocalPinnableContainer.current
    DisposableEffect(showTranslateDialog, pinnable) {
        val pin = if (showTranslateDialog) pinnable?.pin() else null
        onDispose { pin?.release() }
    }

    LaunchedEffect(isPendingDelete) {
        if (isPendingDelete) {
            delay(3000) // 3秒后自动取消
            isPendingDelete = false
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val actionIconColor = MaterialTheme.colorScheme.onSurfaceVariant

        InlineMessageActionIcon(
            imageVector = HugeIcons.Copy01,
            contentDescription = stringResource(R.string.copy),
            tint = actionIconColor,
            onClick = { copyMessage() },
        )

        InlineMessageActionIcon(
            imageVector = HugeIcons.Refresh03,
            contentDescription = stringResource(R.string.regenerate),
            tint = actionIconColor,
            // scope 选择与（仅 scope B 的）确认由页面层负责——见 RegenerateScopeDialog
            onClick = { onRegenerate() },
        )

        if (message.role == MessageRole.ASSISTANT) {
            val tts = LocalTTSState.current
            val isSpeaking by tts.isSpeaking.collectAsState()
            val isAvailable by tts.isAvailable.collectAsState()
            InlineMessageActionIcon(
                imageVector = if (isSpeaking) HugeIcons.StopCircle else HugeIcons.VolumeHigh,
                contentDescription = stringResource(R.string.tts),
                tint = if (isAvailable) actionIconColor else actionIconColor.copy(alpha = 0.38f),
                enabled = isAvailable,
                onClick = {
                    if (!isSpeaking) {
                        val text = message.toText()
                        var textToSpeak = text
                        if (settings.displaySetting.ttsOnlyReadQuoted) {
                            textToSpeak = textToSpeak.extractQuotedContentAsText() ?: textToSpeak
                        }
                        if (settings.displaySetting.ttsOnlyReadOutsideBrackets) {
                            textToSpeak = textToSpeak.removeBracketedContent() ?: textToSpeak
                        }
                        tts.speak(textToSpeak)
                    } else {
                        tts.stop()
                    }
                },
            )

            // Translation button
            if (onTranslate != null) {
                InlineMessageActionIcon(
                    imageVector = HugeIcons.Translate,
                    contentDescription = stringResource(R.string.translate),
                    tint = actionIconColor,
                    onClick = { showTranslateDialog = true },
                )
            }
        }

        InlineMessageActionIcon(
            imageVector = HugeIcons.MoreVertical,
            contentDescription = stringResource(R.string.more_options),
            tint = actionIconColor,
            onClick = { onOpenActionSheet() },
        )

        ChatMessageBranchSelector(
            node = node,
            onUpdate = onUpdate,
        )

        if (settings.displaySetting.showDateTimeInMessage) {
            Text(
                text = message.createdAt.toJavaLocalDateTime().toMessageTimeString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
            )
        }
    }

    // Translation dialog
    if (showTranslateDialog && onTranslate != null) {
        LanguageSelectionDialog(
            onLanguageSelected = { language ->
                showTranslateDialog = false
                onTranslate(message, language)
            },
            onClearTranslation = {
                showTranslateDialog = false
                onClearTranslation(message)
            },
            onDismissRequest = {
                showTranslateDialog = false
            },
        )
    }

}

internal val MessageActionHeight = 36.dp

@Composable
private fun InlineMessageActionIcon(
    imageVector: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(width = 38.dp, height = MessageActionHeight)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = tint,
        )
    }
}

@Composable
fun ChatMessageActionsSheet(
    message: UIMessage,
    model: Model?,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    /** 多文本段消息（工具轮续跑产生「文本-工具卡-文本」）按段编辑；null 时只提供整体编辑入口。 */
    onEditSegment: ((UIMessage, Int) -> Unit)? = null,
    onShare: () -> Unit,
    onFork: () -> Unit,
    /** 树内分叉（§7.3）：在该消息处开新时间线（兄弟节点，本会话内）；与 [onFork]（复制整会话）区分 */
    onForkBranch: () -> Unit = {},
    onSelectAndCopy: () -> Unit,
    onQuote: () -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onWebViewPreview: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val maxSheetHeight = LocalWindowInfo.current.containerDpSize.height * 0.65f
    val hasTextContent = remember(message) {
        message.parts.filterIsInstance<UIMessagePart.Text>().any { it.text.isNotBlank() }
    }
    val quotable = remember(message) { message.toQuotedMessage() != null }
    val textSegments = remember(message) {
        message.parts.withIndex()
            .filter { (it.value as? UIMessagePart.Text)?.text?.isNotBlank() == true }
    }
    var showEditSegments by remember { mutableStateOf(false) }

    AppModalBottomSheet(
        onDismissRequest = onDismissRequest,
        contentWindowInsets = { WindowInsets(0) },
    ) { _ ->
        // 限制内容而非外层 modifier，避免缩小 Material3 计算底部锚点时使用的窗口高度。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Tier 1: 首屏 4 列高频动作格（选段复制 / 引用 / 编辑 / 收藏）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionTile(
                    icon = HugeIcons.TextSelection,
                    label = stringResource(R.string.select_and_copy),
                    onClick = {
                        onDismissRequest()
                        onSelectAndCopy()
                    },
                    modifier = Modifier.weight(1f),
                )
                if (quotable) {
                    QuickActionTile(
                        icon = HugeIcons.QuoteUp,
                        label = stringResource(R.string.chat_message_quote),
                        onClick = {
                            onDismissRequest()
                            onQuote()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                QuickActionTile(
                    icon = HugeIcons.Edit01,
                    label = stringResource(R.string.edit),
                    selected = showEditSegments,
                    onClick = {
                        if (onEditSegment != null && textSegments.size > 1) {
                            showEditSegments = !showEditSegments
                        } else {
                            onDismissRequest()
                            onEdit()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (onToggleFavorite != null) {
                    QuickActionTile(
                        icon = HugeIcons.FavouriteCircle,
                        label = stringResource(
                            if (isFavorite) R.string.chat_message_remove_favorite
                            else R.string.chat_message_add_favorite
                        ),
                        selected = isFavorite,
                        onClick = {
                            onDismissRequest()
                            onToggleFavorite()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 多文本段消息折叠式分段选择（避免首屏铺 N 张 64dp 大卡）
            AnimatedVisibility(visible = showEditSegments && onEditSegment != null && textSegments.size > 1) {
                CardGroup {
                    textSegments.forEachIndexed { ordinal, (index, part) ->
                        val fullText = (part as UIMessagePart.Text).text.trim()
                        val snippet = if (fullText.length > 24) fullText.take(24) + "…" else fullText
                        item(
                            leadingContent = {
                                Icon(
                                    imageVector = HugeIcons.Edit01,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.chat_message_edit_segment, ordinal + 1, snippet),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                onDismissRequest()
                                onEditSegment?.invoke(message, index)
                            },
                        )
                    }
                }
            }

            val followUp = LocalChatFollowUp.current
            // Tier 2: 分支、预览与分享分组
            CardGroup {
                if (followUp != null && hasTextContent && message.followUpText().isNotBlank()) {
                    item(
                        leadingContent = { Icon(Lucide.CalendarClock, null, Modifier.size(20.dp)) },
                        headlineContent = { Text("生成跟进草稿") },
                        supportingContent = { Text("编辑待办和时间，确认后才会安排") },
                        onClick = {
                            onDismissRequest()
                            followUp(message)
                        },
                    )
                }
                item(
                    leadingContent = {
                        Icon(
                            imageVector = HugeIcons.GitFork,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.create_fork)) },
                    supportingContent = {
                        Text(stringResource(R.string.chat_message_fork_new_chat_desc))
                    },
                    onClick = {
                        onDismissRequest()
                        onFork()
                    },
                )
                item(
                    leadingContent = {
                        Icon(
                            imageVector = HugeIcons.GitBranch,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.chat_tree_fork_here)) },
                    supportingContent = {
                        Text(stringResource(R.string.chat_message_fork_branch_desc))
                    },
                    onClick = {
                        onDismissRequest()
                        onForkBranch()
                    },
                )
                if (hasTextContent) {
                    item(
                        leadingContent = {
                            Icon(
                                imageVector = HugeIcons.WebDesign01,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        headlineContent = { Text(stringResource(R.string.render_with_webview)) },
                        onClick = {
                            onDismissRequest()
                            onWebViewPreview()
                        },
                    )
                }
                item(
                    leadingContent = {
                        Icon(
                            imageVector = HugeIcons.Share04,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.share)) },
                    onClick = {
                        onDismissRequest()
                        onShare()
                    },
                )
            }

            // Tier 3: 危险区独立置底
            Card(
                onClick = {
                    onDismissRequest()
                    onDelete()
                },
                shape = appSkinRoundedShape(14f),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.Delete01,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.delete),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            // Footer: 时间与模型元数据
            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = message.createdAt.toJavaLocalDateTime().toLocalString(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (model != null) {
                        Text(
                            text = model.displayName,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = appSkinRoundedShape(14f),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
