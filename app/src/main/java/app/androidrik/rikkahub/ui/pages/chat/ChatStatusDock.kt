package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.tools.local.TodoEntry
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.formatCompactTokens
import app.androidrik.rikkahub.data.model.pathNodes
import androidx.compose.ui.platform.testTag
import app.androidrik.rikkahub.ui.components.message.PlanBar
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChatQuestion
import kotlin.uuid.Uuid

internal sealed interface ChatStatusDockItem {
    data class PendingInteraction(val count: Int, val targetNodeId: Uuid) : ChatStatusDockItem
    data class Compressing(val progress: CompressionProgress) : ChatStatusDockItem

    /** G07 群聊有界讨论状态（轮询/主持人模式，运行态在 session 内存，进程重启即清空） */
    data class GroupDiscussion(val state: GroupDiscussionState) : ChatStatusDockItem

    /** goal 连跑（批次 1）：运行态在 session 内存（GoalRunController），进程重启即消失 */
    data class GoalRunning(val state: GoalRunController.State) : ChatStatusDockItem
    data class Plan(val todos: List<TodoEntry>) : ChatStatusDockItem
}

internal data class ChatStatusDockModel(
    val items: List<ChatStatusDockItem>,
) {
    val primary: ChatStatusDockItem? get() = items.firstOrNull()
    val secondary: List<ChatStatusDockItem> get() = if (items.size > 1) items.drop(1) else emptyList()
    val hiddenCount: Int get() = secondary.size
}

/** 扫描当前激活路径上等待用户确认/回答的交互数与最近节点 id。 */
internal fun findPendingInteractionSummary(conversation: Conversation): Pair<Int, Uuid?> {
    var count = 0
    var targetNodeId: Uuid? = null
    for (node in conversation.pathNodes()) {
        val message = node.messages.getOrNull(node.selectIndex) ?: continue
        val pendingInMessage = message.parts.count { it is UIMessagePart.Tool && it.isPending }
        if (pendingInMessage > 0) {
            count += pendingInMessage
            targetNodeId = node.id
        }
    }
    return count to targetNodeId
}

/**
 * 输入栏上方多状态条归约（参考 dock_stack 模式）：
 * 按「待确认交互 > 后台压缩 > Todo 计划」排序；多条并存时默认折叠次要条，防止挤占聊天视口。
 */
internal fun resolveChatStatusDock(
    pendingInteractionCount: Int,
    pendingTargetNodeId: Uuid?,
    compressionProgress: CompressionProgress?,
    todos: List<TodoEntry>,
    goalRun: GoalRunController.State? = null,
    groupDiscussion: GroupDiscussionState? = null,
): ChatStatusDockModel {
    val items = buildList {
        if (pendingInteractionCount > 0 && pendingTargetNodeId != null) {
            add(ChatStatusDockItem.PendingInteraction(pendingInteractionCount, pendingTargetNodeId))
        }
        if (compressionProgress != null) {
            add(ChatStatusDockItem.Compressing(compressionProgress))
        }
        if (groupDiscussion != null) {
            add(ChatStatusDockItem.GroupDiscussion(groupDiscussion))
        }
        if (goalRun != null) {
            add(ChatStatusDockItem.GoalRunning(goalRun))
        }
        if (todos.isNotEmpty()) {
            add(ChatStatusDockItem.Plan(todos))
        }
    }
    return ChatStatusDockModel(items = items)
}

@Composable
internal fun ChatStatusDock(
    model: ChatStatusDockModel,
    onJumpToPending: (Uuid) -> Unit,
    onCancelCompression: () -> Unit,
    renderCompressionBar: @Composable (CompressionProgress, () -> Unit) -> Unit,
    onStopGroupDiscussion: () -> Unit = {},
    onDismissGroupDiscussion: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val primary = model.primary ?: return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val motion = LocalMotionTokens.current

    // 次要项归零时自动复位展开态，避免下次多条出现时意外全展开
    LaunchedEffect(model.hiddenCount) {
        if (model.hiddenCount == 0 && expanded) {
            expanded = false
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (model.hiddenCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = if (expanded) {
                            stringResource(R.string.chat_status_dock_collapse)
                        } else {
                            stringResource(R.string.chat_status_dock_more, model.hiddenCount)
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(motion.collapseMs)) + fadeIn(tween(motion.quickMs)),
                exit = shrinkVertically(tween(motion.collapseMs)) + fadeOut(tween(motion.quickMs)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    model.secondary.forEach { item ->
                        ChatStatusDockEntry(
                            item = item,
                            onJumpToPending = onJumpToPending,
                            onCancelCompression = onCancelCompression,
                            renderCompressionBar = renderCompressionBar,
                            onStopGroupDiscussion = onStopGroupDiscussion,
                            onDismissGroupDiscussion = onDismissGroupDiscussion,
                        )
                    }
                }
            }
        }
        ChatStatusDockEntry(
            item = primary,
            onJumpToPending = onJumpToPending,
            onCancelCompression = onCancelCompression,
            renderCompressionBar = renderCompressionBar,
            onStopGroupDiscussion = onStopGroupDiscussion,
            onDismissGroupDiscussion = onDismissGroupDiscussion,
        )
    }
}

@Composable
private fun ChatStatusDockEntry(
    item: ChatStatusDockItem,
    onJumpToPending: (Uuid) -> Unit,
    onCancelCompression: () -> Unit,
    renderCompressionBar: @Composable (CompressionProgress, () -> Unit) -> Unit,
    onStopGroupDiscussion: () -> Unit,
    onDismissGroupDiscussion: () -> Unit,
) {
    when (item) {
        is ChatStatusDockItem.PendingInteraction -> PendingInteractionBar(
            count = item.count,
            onView = { onJumpToPending(item.targetNodeId) },
        )
        is ChatStatusDockItem.Compressing -> renderCompressionBar(item.progress, onCancelCompression)
        is ChatStatusDockItem.GroupDiscussion -> GroupDiscussionBar(
            state = item.state,
            onStop = onStopGroupDiscussion,
            onDismiss = onDismissGroupDiscussion,
        )
        is ChatStatusDockItem.GoalRunning -> GoalRunningBar(state = item.state)
        is ChatStatusDockItem.Plan -> PlanBar(todos = item.todos)
    }
}

@Composable
private fun GroupDiscussionBar(
    state: GroupDiscussionState,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val modeLabel = stringResource(
        if (state.mode == GroupReplyMode.MODERATED) R.string.group_discussion_mode_moderated
        else R.string.group_discussion_mode_round_robin
    )
    val finishedDefault = stringResource(R.string.group_discussion_finished_default)
    val title = when {
        !state.active -> stringResource(
            R.string.group_discussion_title_ended,
            modeLabel,
            state.stopReason?.label ?: finishedDefault,
        )
        state.mode == GroupReplyMode.ROUND_ROBIN && state.currentRound != null && state.maxRounds != null ->
            stringResource(
                R.string.group_discussion_title_round,
                modeLabel,
                state.currentRound,
                state.maxRounds,
                state.turnsCompleted,
                state.maxTurns,
            )
        else -> stringResource(
            R.string.group_discussion_title_turns,
            modeLabel,
            state.turnsCompleted,
            state.maxTurns,
        )
    }
    val currentMemberFallback = stringResource(R.string.group_discussion_current_member_fallback)
    val phaseDetail = when {
        !state.active -> state.stopDetail ?: state.stopReason?.label.orEmpty()
        state.phase == GroupDiscussionPhase.ROUTING ->
            state.lastDecisionReason ?: stringResource(R.string.group_discussion_routing_default)
        state.phase == GroupDiscussionPhase.COMPRESSING ->
            stringResource(R.string.group_discussion_compressing)
        state.phase == GroupDiscussionPhase.AWAITING_APPROVAL ->
            stringResource(
                R.string.group_discussion_awaiting_approval,
                state.currentSpeakerName ?: currentMemberFallback,
            )
        else -> buildString {
            state.currentSpeakerName?.let { append(stringResource(R.string.group_discussion_speaking, it)) }
            state.lastDecisionReason?.takeIf { it.isNotBlank() }?.let { reason ->
                if (isNotEmpty()) append("：")
                append(reason)
            }
        }
    }
    val budgetSummary = stringResource(
        R.string.group_discussion_budget,
        state.requestsUsed,
        state.maxRequests,
        formatCompactTokens(state.tokensUsed),
        formatCompactTokens(state.maxTotalTokens),
        state.elapsedSeconds,
        state.maxDurationSeconds,
    )
    Surface(
        color = if (state.active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (state.active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("group_discussion_status_bar"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = budgetSummary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (phaseDetail.isNotBlank()) {
                    Text(
                        text = phaseDetail,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.active) {
                TextButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("group_discussion_stop"),
                ) { Text(stringResource(R.string.stop)) }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("group_discussion_dismiss"),
                ) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

/**
 * goal 连跑状态条（design-minechat-round2-adoption.md 批次 1）：纯展示（不可点），
 * 文案与 scheduled withGoal 自唤醒同款口径；目标全文一行放下就放下，放不下省略。
 */
@Composable
private fun GoalRunningBar(state: GoalRunController.State) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(
                text = stringResource(
                    R.string.chat_status_dock_goal_running,
                    state.round,
                    state.maxRounds,
                ),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = state.goal,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun PendingInteractionBar(
    count: Int,
    onView: () -> Unit,
) {    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(
                imageVector = HugeIcons.BubbleChatQuestion,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.chat_status_dock_pending_title, count),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onView,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_status_dock_pending_view),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
