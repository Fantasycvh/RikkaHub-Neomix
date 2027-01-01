package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Anchor
import me.rerere.hugeicons.stroke.CheckmarkCircle02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Forward02
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.PinOff
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Share01
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.appSkinPanelBackground
import app.androidrik.rikkahub.ui.theme.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.LoadState
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.modifier.conversationTitleMarquee
import app.androidrik.rikkahub.ui.theme.extendColors
import app.androidrik.rikkahub.utils.toLocalString
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

/**
 * Represents different types of items in the conversation list
 */
sealed class ConversationListItem {
    data class DateHeader(
        val date: LocalDate,
        val label: String
    ) : ConversationListItem()
    data object PinnedHeader : ConversationListItem()
    data class Item(
        val conversation: Conversation
    ) : ConversationListItem()
}

internal fun List<ConversationListItem>.matchesDrawerScope(
    assistantId: Uuid,
    folderId: Uuid?,
): Boolean {
    val firstItem = firstNotNullOfOrNull { it as? ConversationListItem.Item } ?: return true
    return firstItem.conversation.assistantId == assistantId &&
        firstItem.conversation.folderId == folderId
}

@Composable
internal fun ColumnScope.ConversationList(
    current: Conversation,
    conversations: LazyPagingItems<ConversationListItem>,
    conversationJobs: Collection<Uuid>,
    activeTaskConversationIds: Set<Uuid> = emptySet(),
    draftConversationIds: Set<Uuid> = emptySet(),
    listState: LazyListState,
    /**
     * 是否在行内显示「最近活跃」时间。
     *
     * 只在**自定义顺序**下为 true：那时日期分组头已被隐藏，这行小字是补偿；
     * 自动模式下日期头已经把时间说清楚了，行内再显示一遍是重复噪音（真机截图确认）。
     */
    showLastActive: Boolean = false,
    modifier: Modifier = Modifier,
    /** 矮屏时抽屉顶部随列表一起滚动，作为列表第一项插入（上游 9ce1ae1 / #2164） */
    header: (@Composable () -> Unit)? = null,
    onClick: (Conversation) -> Unit = {},
    onDelete: (Conversation) -> Unit = {},
    onRegenerateTitle: (Conversation) -> Unit = {},
    onPin: (Conversation) -> Unit = {},
    onMoveToAssistant: (Conversation) -> Unit = {},
    onMoveToFolder: (Conversation) -> Unit = {},
    onShare: (Conversation) -> Unit = {},
    /** 会话级「不使用记忆」（隐身对话）开关，见 docs/design/design-memory-discipline.md §4.4 */
    onToggleMemory: (Conversation) -> Unit = {},
    /**
     * 会话级「固化记忆」：让这一条会话立刻采纳当前锚点集合
     * （`docs/design/design-memory-injection-tiering.md` §5）。
     */
    onFreezeMemory: (Conversation) -> Unit = {},
    /** 多选模式：条目显示勾选框、点击改勾选、长按菜单隐藏 */
    selectionMode: Boolean = false,
    /** 多选模式下已勾选的会话 id（字符串形式的 Uuid） */
    selectedIds: Set<String> = emptySet(),
    /** 多选模式下点击条目 = 切换勾选 */
    onToggleSelect: (Conversation) -> Unit = {},
    /** 长按菜单里的「多选」入口：进入多选模式并选中该条 */
    onEnterSelect: (Conversation) -> Unit = {},
    autoScrollToCurrent: Boolean = true,
    animateChanges: Boolean = true,
    viewportRestore: ConversationViewportRestore? = null,
    retainedItems: List<ConversationListItem> = emptyList(),
    onViewportRestored: () -> Unit = {},
    expectedAssistantId: Uuid? = null,
    expectedFolderId: Uuid? = null,
    drawerVisible: Boolean = true,
) {
    // 列表顶部若放了 header，会话项在 LazyColumn 中的位置要往后挪一位。
    // 旋转使 header 插入/移出时也重新校验当前位置，避免沿用旧布局的索引。
    val headerCount = if (header != null) 1 else 0
    val rawSnapshot = conversations.itemSnapshotList.items
    val isStaleScope = expectedAssistantId != null &&
        !rawSnapshot.matchesDrawerScope(expectedAssistantId, expectedFolderId)
    val snapshot = if (isStaleScope) emptyList() else rawSnapshot
    val restoreIndex = viewportRestore?.anchor?.let { anchor ->
        snapshot.indexOfFirst { (it as? ConversationListItem.Item)?.conversation?.id == anchor.conversation.id }
    } ?: 0
    val restoreReady = !isStaleScope && viewportRestore != null && restoreIndex >= 0 &&
        conversations.loadState.refresh is LoadState.NotLoading && snapshot.none {
            it is ConversationListItem.Item && it.conversation.id in viewportRestore.removedIds
        }
    val holdingSnapshot = retainedItems.isNotEmpty() && !restoreReady
    val displayedItems = if (holdingSnapshot) retainedItems else snapshot
    if (holdingSnapshot && listState.layoutInfo.totalItemsCount == 0) {
        viewportRestore?.anchor?.let { anchor ->
            val retainedIndex = retainedItems.indexOfFirst {
                (it as? ConversationListItem.Item)?.conversation?.id == anchor.conversation.id
            }
            if (retainedIndex >= 0) {
                SideEffect { listState.requestScrollToItem(retainedIndex + headerCount, anchor.scrollOffset) }
            }
        }
    }
    if (restoreReady) {
        SideEffect {
            // Apply the new window and anchor in one measure, before a shifted frame can be drawn.
            listState.requestScrollToItem(
                restoreIndex + headerCount, viewportRestore.anchor?.scrollOffset ?: 0,
            )
            onViewportRestored()
        }
    }
    var hasScrolledToCurrent by remember(current.id, headerCount) { mutableStateOf(false) }

    LaunchedEffect(
        current.id, conversations.itemCount, headerCount,
        hasScrolledToCurrent, autoScrollToCurrent, isStaleScope,
    ) {
        if (hasScrolledToCurrent || !autoScrollToCurrent || isStaleScope) return@LaunchedEffect
        val itemIndex = snapshot.indexOfFirst {
            (it as? ConversationListItem.Item)?.conversation?.id == current.id
        }
        if (itemIndex >= 0) {
            val currentIndex = itemIndex + headerCount
            val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == currentIndex }
            if (!isVisible) {
                listState.scrollToItem(currentIndex)
            }
            hasScrolledToCurrent = true
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.clipToBounds(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (header != null) {
            item(key = "header", contentType = "header") {
                header()
            }
        }

        if (displayedItems.isEmpty() && !isStaleScope && conversations.loadState.refresh !is LoadState.Loading) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    shape = appSkinRoundedShape(8f),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = stringResource(id = R.string.chat_page_no_conversations),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        items(
            count = displayedItems.size,
            key = { index ->
                val item = displayedItems[index]
                when (item) {
                    is ConversationListItem.DateHeader -> "date_${item.date}"
                    is ConversationListItem.PinnedHeader -> "pinned_header"
                    is ConversationListItem.Item -> item.conversation.id.toString()
                }
            },
            // 日期头/置顶头/会话行三种 item 的高度与内部结构差异很大（Miffan c558e5840 族：
            // 列表行不声明 contentType 时，LazyColumn 会把它们当成同一种「槽」复用，
            // 滚动中互相顶掉测量缓存、造成跳动与额外重组）。按类型分池后各自缓存独立。
            contentType = { index ->
                when (displayedItems[index]) {
                    is ConversationListItem.DateHeader -> "date_header"
                    is ConversationListItem.PinnedHeader -> "pinned_header"
                    is ConversationListItem.Item -> "conversation"
                }
            }
        ) { index ->
            // Keep access hints for normal paging while a retained deletion snapshot stays immutable.
            if (!holdingSnapshot && index < conversations.itemCount) conversations[index]
            when (val item = displayedItems[index]) {
                is ConversationListItem.DateHeader -> {
                    DateHeaderItem(
                        label = item.label,
                        modifier = if (animateChanges) Modifier.animateItem(fadeOutSpec = null) else Modifier
                    )
                }

                is ConversationListItem.PinnedHeader -> {
                    PinnedHeader(
                        modifier = if (animateChanges) Modifier.animateItem(fadeOutSpec = null) else Modifier
                    )
                }

                is ConversationListItem.Item -> {
                    ConversationItem(
                        drawerVisible = drawerVisible,
                        conversation = item.conversation,
                        // 行内「最近活跃」：末尾消息 createdAt；旧数据无此列时退回 updateAt
                        lastActiveAt = (item.conversation.lastMessageAt ?: item.conversation.updateAt)
                            .takeIf { showLastActive },
                        selected = item.conversation.id == current.id,
                        hasDraft = item.conversation.id in draftConversationIds,
                        enabled = !holdingSnapshot,
                        loading = item.conversation.id in conversationJobs,
                        hasActiveTask = item.conversation.id in activeTaskConversationIds,
                        selectionMode = selectionMode,
                        isSelected = item.conversation.id.toString() in selectedIds,
                        onClick = if (selectionMode) onToggleSelect else onClick,
                        onEnterSelect = onEnterSelect,
                        onDelete = onDelete,
                        onRegenerateTitle = onRegenerateTitle,
                        onPin = onPin,
                        onMoveToAssistant = onMoveToAssistant,
                        onMoveToFolder = onMoveToFolder,
                        onShare = onShare,
                        onToggleMemory = onToggleMemory,
                        modifier = if (animateChanges) Modifier.animateItem(fadeOutSpec = null) else Modifier
                    )
                }

            }
        }
    }
}

/**
 * 会话行的「最近活跃」标签：**今天给时刻（HH:mm）**，更早给日期（昨天 / 9月13日）。
 *
 * 为什么不做成纯函数 + 单测：文案依赖 `stringResource`（与本页日期头同一套词），
 * 拆成纯函数反而要在调用方再拼一次；数据侧（`lastMessageAt`）的语义已有单测覆盖。
 */
@Composable
private fun lastActiveLabel(at: Instant): String {
    val zone = ZoneId.systemDefault()
    val dateTime = at.atZone(zone)
    val today = LocalDate.now(zone)
    val date = dateTime.toLocalDate()
    return when (date) {
        today -> dateTime.format(DateTimeFormatter.ofPattern("HH:mm"))
        today.minusDays(1) -> stringResource(R.string.chat_page_yesterday)
        else -> date.toLocalString(date.year != today.year)
    }
}

@Composable
private fun DateHeaderItem(
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = conversationSectionColor()
        )
    }
}

@Composable
private fun PinnedHeader(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = HugeIcons.Pin,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = conversationSectionColor()
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = stringResource(R.string.pinned_chats),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = conversationSectionColor()
        )
    }
}

@Composable
private fun ConversationItem(
    drawerVisible: Boolean,
    conversation: Conversation,
    lastActiveAt: Instant?,
    selected: Boolean,
    loading: Boolean,
    hasActiveTask: Boolean = false,
    hasDraft: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** 多选模式：行首显示勾选框，长按菜单隐藏 */
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onDelete: (Conversation) -> Unit = {},
    onRegenerateTitle: (Conversation) -> Unit = {},
    onPin: (Conversation) -> Unit = {},
    onMoveToAssistant: (Conversation) -> Unit = {},
    onMoveToFolder: (Conversation) -> Unit = {},
    onShare: (Conversation) -> Unit = {},
    /** 长按菜单里的「多选」入口（浏览态才有菜单，故仅浏览态可达） */
    onEnterSelect: (Conversation) -> Unit = {},
    /** 会话级「不使用记忆」（隐身对话）开关，见 docs/design/design-memory-discipline.md §4.4 */
    onToggleMemory: (Conversation) -> Unit = {},
    /**
     * 会话级「固化记忆」：让这一条会话立刻采纳当前锚点集合
     * （`docs/design/design-memory-injection-tiering.md` §5）。
     */
    onFreezeMemory: (Conversation) -> Unit = {},
    onClick: (Conversation) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val panel = LocalAppSkin.current.skin.drawer.item
    val row = conversationRowStyle(selected)
    val itemShape = row.shape
    val itemBorder = panel.border()
    var showDropdownMenu by remember {
        mutableStateOf(false)
    }
    Box(
        modifier = modifier
            .clip(itemShape)
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { onClick(conversation) },
                onLongClick = {
                    if (selectionMode) {
                        // 多选态长按等价点击：切换勾选
                        onClick(conversation)
                    } else {
                        showDropdownMenu = true
                    }
                }
            )
            .appSkinPanelBackground(panel, MaterialTheme.colorScheme.surfaceContainerLow, row.ink, itemShape)
            .background(row.background)
            .then(if (itemBorder != null) Modifier.border(itemBorder, itemShape) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = (panel.paddingHorizontalDp ?: 12f).dp, vertical = (panel.paddingVerticalDp ?: 6f).dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 多选模式行首勾选框
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick(conversation) }
                )
            } else {
                ConversationRowIcon(selected, conversation.isPinned, row.ink)
            }
            if (hasDraft) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = appSkinRoundedShape(4f),
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.conversation_draft_badge),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = conversation.title.ifBlank { stringResource(id = R.string.chat_page_new_message) },
                color = row.ink,
                fontWeight = if (row.emphasis) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).conversationTitleMarquee(enabled = drawerVisible),
            )

            // 「最近活跃」时间（设计稿 §一.3）：仅自定义顺序下显示——那时日期分组头被隐藏，
            // 这行小字补偿"最近聊过哪条"；自动模式下日期头已表达同样信息，行内重复是噪音。
            if (lastActiveAt != null) {
                Text(
                    text = lastActiveLabel(lastActiveAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }

            // 置顶图标
            AnimatedVisibility(conversation.isPinned) {
                Icon(
                    imageVector = HugeIcons.Pin,
                    contentDescription = "Pinned",
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            AnimatedVisibility(loading) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.extendColors.green6)
                        .size(4.dp)
                        .semantics {
                            contentDescription = "Loading"
                        }
                )
            }
            AnimatedVisibility(hasActiveTask && !loading) {
                val activeTaskDesc = stringResource(R.string.chat_drawer_active_task_dot)
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary)
                        .size(6.dp)
                        .semantics {
                            contentDescription = activeTaskDesc
                        }
                )
            }
            ExpressivePopup(
                expanded = showDropdownMenu,
                onDismissRequest = { showDropdownMenu = false },
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.conversation_multi_select_enter))
                    },
                    onClick = {
                        onEnterSelect(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.CheckmarkCircle02, null)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            if (conversation.isPinned) stringResource(R.string.unpin_chat) else stringResource(R.string.pin_chat)
                        )
                    },
                    onClick = {
                        onPin(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(
                            if (conversation.isPinned) HugeIcons.PinOff else HugeIcons.Pin,
                            null
                        )
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(stringResource(id = R.string.chat_page_regenerate_title))
                    },
                    onClick = {
                        onRegenerateTitle(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.Refresh01, null)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.chat_page_move_to_assistant))
                    },
                    onClick = {
                        onMoveToAssistant(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.Forward02, null)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.chat_page_move_to_folder))
                    },
                    onClick = {
                        onMoveToFolder(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.Folder01, null)
                    }
                )

                DropdownMenuItem(
                    // 勾选态用图标前缀表达，避免再引入一件 ExpressivePopup 的选中样式
                    leadingIcon = {
                        if (conversation.memoryDisabled) {
                            Icon(HugeIcons.CheckmarkCircle02, null)
                        }
                    },
                    text = {
                        Text(
                            stringResource(R.string.chat_memory_disabled_toggle)
                        )
                    },
                    onClick = {
                        onToggleMemory(conversation)
                        showDropdownMenu = false
                    }
                )

                // 会话级「固化记忆」：只在**本对话仍使用记忆**时才出现 —— 关掉记忆的会话
                // 根本不产生锚点块，按了也没有意义。
                // 与助手指级入口（记忆页「固化记忆」）的分工见 ChatService.freezeAnchorsForConversation。
                if (!conversation.memoryDisabled) {
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(R.string.chat_memory_freeze_action))
                        },
                        onClick = {
                            onFreezeMemory(conversation)
                            showDropdownMenu = false
                        },
                        leadingIcon = {
                            Icon(HugeIcons.Anchor, null)
                        }
                    )
                }

                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.chat_page_share_conversation))
                    },
                    onClick = {
                        onShare(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.Share01, null)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(stringResource(id = R.string.chat_page_delete))
                    },
                    onClick = {
                        onDelete(conversation)
                        showDropdownMenu = false
                    },
                    leadingIcon = {
                        Icon(HugeIcons.Delete01, null)
                    }
                )
            }
        }
    }
}
