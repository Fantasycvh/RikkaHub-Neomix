package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.PromptInspection
import app.androidrik.rikkahub.data.ai.SubagentApprovalQueue
import app.androidrik.rikkahub.data.db.dao.AgentRunDAO
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.SessionOverrides
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.task.ConversationTaskSnapshot
import app.androidrik.rikkahub.data.task.ConversationTaskTree
import app.androidrik.rikkahub.data.task.TaskCancelResult
import app.androidrik.rikkahub.data.task.TaskCard
import app.androidrik.rikkahub.data.task.TaskCenter
import app.androidrik.rikkahub.data.task.TaskKey
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.components.ai.ContextUsage
import app.androidrik.rikkahub.ui.components.message.tools.localizedToolDisplayName
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.promptinspect.buildPromptInspectionLabels
import app.androidrik.rikkahub.ui.pages.taskcenter.taskStateLabel
import app.androidrik.rikkahub.utils.CONTEXT_USAGE_WARNING_RATIO
import app.androidrik.rikkahub.utils.formatContextLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

private enum class RuntimeConsoleTab {
    SHELL,
    AGENTS,
    PROMPT,
}

private data class PromptRefreshKey(
    val conversationId: Uuid,
    val messageCount: Int,
    val permissionMode: SessionPermissionMode,
    val sessionOverrides: SessionOverrides?,
)

/**
 * 对话内嵌运行态控制台（Round 5 §1.3）：
 * - 顶部：单聊权限三档切换（含空会话锁档与升档风险确认）；
 * - 三段视图：后台作业 / 子代理 / 请求构成（对齐 Yuihub RequestBreakdown 与本仓 PromptInspector）。
 *
 * 复用 `ConversationTaskTree` / `TaskCenter` / `SubagentApprovalQueue` / `PromptInspector`，
 * 不复制第二套运行态数据流；原 `ConversationTasksSheet` 保留不删以确保向后兼容。
 */
@Composable
internal fun ChatRuntimeConsoleSheet(
    conversation: Conversation,
    contextUsage: ContextUsage,
    onSelectPermissionMode: (SessionPermissionMode) -> Unit,
    onInspectPrompt: suspend () -> PromptInspection?,
    onDismiss: () -> Unit,
) {
    val dao = koinInject<AgentRunDAO>()
    val workspace = koinInject<WorkspaceRepository>()
    val chat = koinInject<ChatService>()
    val center = koinInject<TaskCenter>()
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    val flow = remember(conversation.id, dao, workspace) {
        ConversationTaskTree(dao, workspace).observe(conversation.id.toString()) {
            chat.getTurnOwner(conversation.id)
        }
    }
    val snapshot by flow.collectAsStateWithLifecycle(ConversationTaskSnapshot())
    val cancelUnavailable = stringResource(R.string.conversation_tasks_cancel_unavailable)
    val approvalStale = stringResource(R.string.conversation_tasks_approval_stale)

    var tab by rememberSaveable(conversation.id) { mutableStateOf(RuntimeConsoleTab.SHELL) }
    var promptInspection by remember(conversation.id) { mutableStateOf<PromptInspection?>(null) }
    var promptLoading by remember(conversation.id) { mutableStateOf(false) }
    var loadedKey by remember(conversation.id) { mutableStateOf<PromptRefreshKey?>(null) }
    val promptKey = PromptRefreshKey(
        conversationId = conversation.id,
        messageCount = conversation.messageNodes.size,
        permissionMode = conversation.permissionMode,
        sessionOverrides = conversation.sessionOverrides,
    )

    LaunchedEffect(tab, promptKey) {
        if (tab == RuntimeConsoleTab.PROMPT && loadedKey != promptKey) {
            promptLoading = true
            try {
                promptInspection = onInspectPrompt()
                loadedKey = promptKey
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                promptInspection = null
                loadedKey = promptKey
            } finally {
                promptLoading = false
            }
        }
    }

    val containerHeightPx = LocalWindowInfo.current.containerSize.height
    val maxHeight = with(LocalDensity.current) { (containerHeightPx * 0.72f).toDp() }
    val scrollState = rememberScrollState()

    val onCancel: (TaskKey) -> Unit = { key ->
        scope.launch {
            if (center.cancel(key) != TaskCancelResult.REQUESTED) {
                toaster.show(cancelUnavailable)
            }
        }
    }

    AppModalBottomSheet(onDismissRequest = onDismiss) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_runtime_console_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            if (conversation.groupChat == null) {
                SessionPermissionModeCard(
                    mode = conversation.permissionMode,
                    isEmptySession = conversation.messageNodes.isEmpty(),
                    onSelectMode = onSelectPermissionMode,
                )
            }

            SegmentedPill(
                options = RuntimeConsoleTab.entries,
                selectedOption = tab,
                onOptionSelected = { tab = it },
                optionToString = { current ->
                    when (current) {
                        RuntimeConsoleTab.SHELL -> stringResource(R.string.chat_runtime_console_tab_shell)
                        RuntimeConsoleTab.AGENTS -> stringResource(R.string.chat_runtime_console_tab_agents)
                        RuntimeConsoleTab.PROMPT -> stringResource(R.string.chat_runtime_console_tab_prompt)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            when (tab) {
                RuntimeConsoleTab.SHELL -> ShellJobsSection(snapshot = snapshot, onCancel = onCancel)
                RuntimeConsoleTab.AGENTS -> SubagentsSection(
                    snapshot = snapshot,
                    onOpenRun = { runId ->
                        onDismiss()
                        navController.navigate(Screen.AgentRunDetail(runId))
                    },
                    onCancel = onCancel,
                    onDecision = { request, approved ->
                        if (!SubagentApprovalQueue.resolve(request, approved)) {
                            toaster.show(approvalStale)
                        }
                    },
                )
                RuntimeConsoleTab.PROMPT -> PromptBreakdownSection(
                    inspection = promptInspection,
                    loading = promptLoading,
                    windowTokens = contextUsage.windowTokens,
                    onOpenFullPreview = {
                        onDismiss()
                        navController.navigate(Screen.PromptInspect(conversation.id.toString()))
                    },
                )
            }
        }
    }
}

@Composable
private fun ShellJobsSection(
    snapshot: ConversationTaskSnapshot,
    onCancel: (TaskKey) -> Unit,
) {
    val allCommands = remember(snapshot) {
        snapshot.commands + snapshot.runs.flatMap { it.commands }
    }
    if (allCommands.isEmpty()) {
        ConsoleEmptyHint(stringResource(R.string.chat_runtime_console_shell_empty))
        return
    }
    CardGroup {
        allCommands.forEach { task ->
            item(
                headlineContent = {
                    Text(task.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        task.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            text = taskStateLabel(task.state),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                trailingContent = if (task.canCancel) {
                    {
                        AppTextButton(onClick = { onCancel(task.key) }) {
                            Text(stringResource(R.string.conversation_tasks_stop))
                        }
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun SubagentsSection(
    snapshot: ConversationTaskSnapshot,
    onOpenRun: (String) -> Unit,
    onCancel: (TaskKey) -> Unit,
    onDecision: (SubagentApprovalQueue.Request, Boolean) -> Unit,
) {
    if (snapshot.runs.isEmpty()) {
        ConsoleEmptyHint(stringResource(R.string.chat_runtime_console_agents_empty))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        snapshot.runs.forEach { branch ->
            val task = branch.task
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = appSkinRoundedShape(16f),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ConsoleTaskRow(
                        task = task,
                        onOpen = { onOpenRun((task.key as TaskKey.Agent).runId) },
                        onCancel = { onCancel(task.key) },
                    )
                    if (branch.tools.isNotEmpty()) {
                        val toolNames = branch.tools.map { localizedToolDisplayName(it) }
                        Text(
                            text = stringResource(R.string.conversation_tasks_tools, toolNames.joinToString(" → ")),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    branch.approvals.forEach { request ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.conversation_tasks_pending_approval,
                                    localizedToolDisplayName(request.tool.toolName),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = request.tool.input.take(1000),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppTextButton(onClick = { onDecision(request, true) }) {
                                    Text(stringResource(R.string.conversation_tasks_approve))
                                }
                                AppTextButton(onClick = { onDecision(request, false) }) {
                                    Text(stringResource(R.string.conversation_tasks_deny))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleTaskRow(
    task: TaskCard,
    onOpen: (() -> Unit)? = null,
    onCancel: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        task.subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = taskStateLabel(task.state),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
            )
            if (onOpen != null) {
                AppTextButton(onClick = onOpen) {
                    Text(stringResource(R.string.conversation_tasks_detail))
                }
            }
            if (task.canCancel) {
                AppTextButton(onClick = onCancel) {
                    Text(stringResource(R.string.conversation_tasks_stop))
                }
            }
        }
    }
}

@Composable
private fun PromptBreakdownSection(
    inspection: PromptInspection?,
    loading: Boolean,
    windowTokens: Int,
    onOpenFullPreview: () -> Unit,
) {
    when {
        loading -> ConsoleEmptyHint(stringResource(R.string.chat_runtime_console_prompt_loading))
        inspection == null -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConsoleEmptyHint(stringResource(R.string.chat_runtime_console_prompt_empty))
                AppOutlinedButton(onClick = onOpenFullPreview, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.chat_runtime_console_prompt_open_full))
                }
            }
        }
        else -> {
            val total = inspection.totalTokens
            val denom = windowTokens.takeIf { it > 0 } ?: total.coerceAtLeast(1)
            val fraction = (total.toFloat() / denom.toFloat()).coerceIn(0f, 1f)
            val isWarning = windowTokens > 0 && fraction >= CONTEXT_USAGE_WARNING_RATIO
            val grouped = remember(inspection) {
                inspection.segments
                    .groupBy { it.label }
                    .mapValues { (_, list) -> list.sumOf { it.tokens } }
                    .entries
                    .sortedByDescending { it.value }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = appSkinRoundedShape(16f),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.chat_runtime_console_prompt_total,
                                formatContextLength(total),
                                formatContextLength(windowTokens.takeIf { it > 0 } ?: total),
                                (fraction * 100f).roundToInt(),
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                        AppLinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                CardGroup {
                    grouped.forEach { (label, tokens) ->
                        val ratio = if (total > 0) (tokens * 100f / total).roundToInt() else 0
                        item(
                            headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = {
                                Text(
                                    text = "${stringResource(R.string.chat_runtime_console_prompt_tokens, formatContextLength(tokens))} · $ratio%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
                AppOutlinedButton(onClick = onOpenFullPreview, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.chat_runtime_console_prompt_open_full))
                }
            }
        }
    }
}

@Composable
private fun ConsoleEmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun rememberRuntimeConsoleInspectCallback(vm: ChatVM): suspend () -> PromptInspection? {
    return remember(vm) {
        { vm.inspectPromptAssembly(caller = "runtime_console") }
    }
}
