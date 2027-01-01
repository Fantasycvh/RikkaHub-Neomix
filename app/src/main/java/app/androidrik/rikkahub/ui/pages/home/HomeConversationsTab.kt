package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupAlignment
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.modifier.conversationTitleMarquee
import app.androidrik.rikkahub.ui.pages.chat.ConversationListItem
import app.androidrik.rikkahub.utils.toLocalString
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Users
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.PinOff
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Settings03
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.uuid.Uuid

/** IM 首页会话 Tab：跨助手全量时间流（含群聊统一时间流与筛选芯片）。 */
@Composable
internal fun HomeConversationsTab(
    conversations: LazyPagingItems<ConversationListItem>,
    hasGroupChats: Boolean,
    filter: HomeConversationFilter,
    onFilterChange: (HomeConversationFilter) -> Unit,
    generatingIds: Set<Uuid>,
    draftConversationIds: Set<Uuid>,
    draftPreviews: Map<Uuid, String>,
    activeTaskCount: Int = 0,
    showRuntimeCapsule: Boolean = false,
    onOpenTaskCenter: () -> Unit = {},
    selectedId: String?,
    settings: Settings,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onClick: (Conversation) -> Unit,
    onTogglePinned: (Conversation) -> Unit,
    onRegenerateTitle: (Conversation) -> Unit,
    onOpenGroupDetails: (Conversation) -> Unit,
    onRequestDelete: (Conversation) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (showRuntimeCapsule && activeTaskCount > 0) {
            Surface(
                onClick = onOpenTaskCenter,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("home_runtime_capsule"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary),
                    )
                    Text(
                        text = stringResource(R.string.home_runtime_capsule_active, activeTaskCount),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        if (hasGroupChats) {
            HomeFilterRow(
                selected = filter,
                onSelect = onFilterChange,
            )
        }

        if (conversations.itemCount == 0 && conversations.loadState.refresh is LoadState.NotLoading) {
            EmptyConversations(contentPadding = contentPadding)
            return@Column
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            contentPadding = contentPadding,
        ) {
            items(
                count = conversations.itemCount,
                key = conversations.itemKey { item ->
                    when (item) {
                        is ConversationListItem.PinnedHeader -> "pinned_header"
                        is ConversationListItem.DateHeader -> "date_${item.date}"
                        is ConversationListItem.Item -> item.conversation.id.toString()
                    }
                },
                contentType = conversations.itemContentType { it::class },
            ) { index ->
                when (val item = conversations[index]) {
                    is ConversationListItem.PinnedHeader -> GroupHeader(
                        label = stringResource(R.string.pinned_chats),
                        icon = HugeIcons.Pin,
                        first = index == 0,
                        modifier = Modifier.animateItem(fadeOutSpec = null),
                    )

                    is ConversationListItem.DateHeader -> GroupHeader(
                        label = item.label,
                        first = index == 0,
                        modifier = Modifier.animateItem(fadeOutSpec = null),
                    )

                    is ConversationListItem.Item -> {
                        val conv = item.conversation
                        ConversationRow(
                            conversation = conv,
                            settings = settings,
                            generating = conv.id in generatingIds,
                            hasDraft = conv.id in draftConversationIds,
                            draftPreview = draftPreviews[conv.id],
                            selected = conv.id.toString() == selectedId,
                            onClick = { onClick(conv) },
                            onTogglePinned = { onTogglePinned(conv) },
                            onRegenerateTitle = { onRegenerateTitle(conv) },
                            onOpenGroupDetails = { onOpenGroupDetails(conv) },
                            onDelete = { onRequestDelete(conv) },
                            modifier = Modifier.animateItem(fadeOutSpec = null),
                        )
                    }

                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun HomeFilterRow(
    selected: HomeConversationFilter,
    onSelect: (HomeConversationFilter) -> Unit,
) {
    val entries = remember {
        listOf(
            HomeConversationFilter.ALL to R.string.home_page_filter_all,
            HomeConversationFilter.DIRECT to R.string.home_page_filter_direct,
            HomeConversationFilter.GROUP to R.string.home_page_filter_groups,
        )
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.first.name }) { (value, labelRes) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(stringResource(labelRes)) },
            )
        }
    }
}

@Composable
private fun GroupHeader(
    label: String,
    first: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = if (first) 4.dp else 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    conversation: Conversation,
    settings: Settings,
    generating: Boolean,
    hasDraft: Boolean,
    draftPreview: String?,
    selected: Boolean,
    onClick: () -> Unit,
    onTogglePinned: () -> Unit,
    onRegenerateTitle: () -> Unit,
    onOpenGroupDetails: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isGroup = conversation.groupChat != null
    val group = conversation.groupChat
    val assistant = if (!isGroup) settings.getAssistantById(conversation.assistantId) else null
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    val assistantName = assistant?.name?.ifBlank { defaultAssistantName } ?: defaultAssistantName
    val title = conversation.title.ifBlank {
        stringResource(if (isGroup) R.string.group_chats_unnamed else R.string.chat_page_new_chat)
    }
    val memberNames = if (isGroup) {
        group?.members.orEmpty().map { entry ->
            settings.assistants.find { it.id == entry.assistantId }?.name?.ifBlank { entry.name }
                ?: stringResource(R.string.group_chats_member_deleted, entry.name)
        }.joinToString(", ")
    } else ""
    val fallbackSubtitle = if (isGroup) {
        val count = group?.members?.size ?: 0
        val meta = stringResource(R.string.group_chats_meta_members, count)
        if (memberNames.isNotBlank()) "$meta · $memberNames" else meta
    } else {
        assistantName
    }
    val draftBadge = stringResource(R.string.conversation_draft_badge)
    val displayTime = (conversation.lastMessageAt ?: conversation.updateAt).toConversationTime(conversation.isPinned)
    val rowShape = appSkinRoundedShape(14f)
    var showMenu by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(rowShape),
    ) {
        ListItem(
            modifier = Modifier
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showMenu = true },
                ),
            colors = ListItemDefaults.colors(
                containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            ),
            leadingContent = {
                if (isGroup) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(appSkinRoundedShape(14f))
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.Users,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                } else {
                    UIAvatar(
                        name = assistantName,
                        value = assistant?.avatar ?: app.androidrik.rikkahub.data.model.Avatar.Dummy,
                        shape = assistant?.homeAvatarShape(),
                        loading = generating,
                        onClick = onClick,
                        modifier = Modifier.size(48.dp),
                    )
                }
            },
            headlineContent = {
                Text(
                    text = title,
                    modifier = Modifier.conversationTitleMarquee(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                val nameColor = MaterialTheme.colorScheme.onSurface
                val generatingColor = MaterialTheme.colorScheme.primary
                val draftColor = MaterialTheme.colorScheme.error
                val replyingText = stringResource(R.string.home_page_replying)
                val previewText = conversation.preview?.takeIf { it.isNotBlank() }
                val subtitle = remember(
                    isGroup,
                    assistantName,
                    previewText,
                    fallbackSubtitle,
                    generating,
                    hasDraft,
                    draftPreview,
                    draftBadge,
                    replyingText,
                    nameColor,
                    generatingColor,
                    draftColor,
                ) {
                    buildAnnotatedString {
                        when {
                            generating -> {
                                if (!isGroup) {
                                    withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Medium)) {
                                        append(assistantName)
                                        append(": ")
                                    }
                                }
                                withStyle(SpanStyle(color = generatingColor)) {
                                    append(replyingText)
                                }
                            }
                            hasDraft -> {
                                withStyle(SpanStyle(color = draftColor, fontWeight = FontWeight.Medium)) {
                                    append("[$draftBadge] ")
                                }
                                append(draftPreview ?: previewText ?: fallbackSubtitle)
                            }
                            previewText != null -> {
                                if (!isGroup) {
                                    withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Medium)) {
                                        append(assistantName)
                                        append(": ")
                                    }
                                }
                                append(previewText)
                            }
                            else -> append(fallbackSubtitle)
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = {
                Text(
                    text = displayTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            },
        )

        ExpressivePopup(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            alignment = ExpressivePopupAlignment.End,
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (conversation.isPinned) R.string.history_page_unpin else R.string.history_page_pin
                        )
                    )
                },
                leadingIcon = {
                    Icon(if (conversation.isPinned) HugeIcons.PinOff else HugeIcons.Pin, contentDescription = null)
                },
                onClick = {
                    showMenu = false
                    onTogglePinned()
                },
            )
            if (isGroup) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.group_chats_action_details)) },
                    leadingIcon = { Icon(HugeIcons.Settings03, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onOpenGroupDetails()
                    },
                )
            } else {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_page_regenerate_title)) },
                    leadingIcon = { Icon(HugeIcons.Refresh01, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onRegenerateTitle()
                    },
                )
            }
            val errorColor = MaterialTheme.colorScheme.error
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_page_delete), color = errorColor) },
                leadingIcon = { Icon(HugeIcons.Delete01, contentDescription = null, tint = errorColor) },
                onClick = {
                    showMenu = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun EmptyConversations(contentPadding: PaddingValues) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, MaterialShapes.Cookie9Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HugeIcons.BubbleChat,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.chat_page_no_conversations),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.home_page_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun Instant.toConversationTime(pinned: Boolean): String {
    val dateTime = atZone(ZoneId.systemDefault())
    val date = dateTime.toLocalDate()
    val today = LocalDate.now()
    return if (pinned && date != today) {
        date.toLocalString(includeYear = date.year != today.year)
    } else {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()).format(dateTime)
    }
}
