package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class BoardActions(
    val edit: (AssistantMemory) -> Unit, val evidence: (AssistantMemory) -> Unit,
    val follow: (AssistantMemory) -> Unit, val runs: (String) -> Unit,
    val status: (AssistantMemory, MemoryTaskStatus) -> Unit,
    val clear: () -> Unit,
)

@Composable
internal fun MemoryBoardView(
    vm: AssistantDetailVM, assistantId: String, storeId: String, trail: Boolean,
    visible: List<AssistantMemory>, timeline: List<MemoryHistoryRecord>, tasks: Map<String, ScheduledTaskEntity>,
    hasFilter: Boolean, actions: BoardActions, modifier: Modifier = Modifier,
) {
    val owner by vm.assistant.collectAsStateWithLifecycle()
    if (owner.id.toString() != assistantId || owner.memoryId() != storeId || owner.memoryMode != MemoryMode.ENTRIES) {
        return
    }
    // A StateFlow can briefly retain rows for the previous store while flatMapLatest switches.
    val repository = koinInject<MemoryRepository>()
    val owned by remember(repository, storeId) { repository.getMemoriesOfAssistantFlow(storeId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val edges by remember(vm, storeId) { vm.relations.observe(storeId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val rows = owned ?: return LinearProgressIndicator(Modifier.fillMaxWidth())
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis()
        }
    }
    val zone = ZoneId.systemDefault()
    val items = remember(rows, visible, edges, tasks, now, zone) {
        boardItems(rows, visible.mapTo(mutableSetOf()) { it.id }, edges, tasks, storeId, assistantId, now, zone)
    }
    if (trail) {
        MemoryTrail(items, timeline, storeId, now, zone, actions, hasFilter, modifier)
    } else {
        TaskBoard(items, actions, zone, hasFilter, modifier)
    }
}

@Composable
private fun TaskBoard(
    rows: List<BoardItem>, actions: BoardActions, zone: ZoneId, hasFilter: Boolean, modifier: Modifier,
) {
    var lane by rememberSaveable { mutableStateOf<BoardLane?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val tasks = remember(rows) {
        rows.filter { it.lane != null }.sortedWith(compareBy<BoardItem> {
            if (it.open) it.memory.dueAt.takeIf { due -> due > 0 } ?: Long.MAX_VALUE else -it.memory.updatedAt
        }.thenBy { it.memory.id }).groupBy { it.lane }
    }
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                lane == null,
                { lane = null },
                { Text(stringResource(R.string.memory_board_all_tasks, tasks.values.sumOf { it.size })) },
            )
            BoardLane.entries.forEach { column ->
                FilterChip(
                    lane == column,
                    { lane = column },
                    { Text("${stringResource(column.labelRes)} ${tasks[column].orEmpty().size}") },
                    modifier = Modifier.testTag("board_lane_${column.name}"),
                )
            }
        }
        if (tasks.none { lane == null || it.key == lane }) {
            val filtered = hasFilter || lane != null
            BoardEmpty(
                stringResource(if (filtered) R.string.memory_board_empty_filtered else R.string.memory_board_empty),
                filtered,
                { lane = null; actions.clear() },
                actions,
            )
            return@Column
        }
        key(lane) {
            LazyColumn(Modifier.fillMaxSize().testTag("memory_board"), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("create") {
                    AppTextButton(onClick = { actions.edit(AssistantMemory(kind = MemoryKind.TASK)) }) {
                        Text(stringResource(R.string.memory_board_create_task))
                    }
                }
                for (column in BoardLane.entries) {
                    if (lane != null && lane != column) continue
                    val group = tasks[column] ?: continue
                    item("heading:${column.name}") {
                        Text(
                            "${stringResource(column.labelRes)} · ${group.size}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    items(group, key = { "task:${it.memory.id}" }) { item ->
                        val id = item.memory.id
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().testTag("board_item_$id").clickable(
                                    onClickLabel = stringResource(
                                        if (expanded == id) R.string.memory_board_collapse
                                        else R.string.memory_board_view_task,
                                    ),
                                ) { expanded = if (expanded == id) null else id }.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(item.memory.relationTitle, style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                BoardMetadata(item, zone)
                            }
                            if (expanded == id) BoardDetails(item, actions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BoardEmpty(text: String, filtered: Boolean, clear: () -> Unit, actions: BoardActions) {
    Column(Modifier.padding(16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        AppTextButton(onClick = {
            if (filtered) clear() else actions.edit(AssistantMemory(kind = MemoryKind.TASK))
        }) { Text(stringResource(if (filtered) R.string.memory_board_clear_filter else R.string.memory_board_add_task)) }
    }
}

@Composable
internal fun BoardMetadata(item: BoardItem, zone: ZoneId) {
    val format = remember(zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone) }
    val laneLabel = item.lane?.let { stringResource(it.labelRes) }
    val dueText = if (item.memory.kind == MemoryKind.TASK && item.memory.dueAt > 0) {
        stringResource(R.string.memory_board_due_label, format.format(Instant.ofEpochMilli(item.memory.dueAt)))
    } else null
    val relatedText = if (item.related > 0) {
        stringResource(R.string.memory_board_related_count, item.related)
    } else null
    val text = listOfNotNull(laneLabel, dueText, relatedText)
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodySmall
    if (text.isNotEmpty()) Text(text.joinToString(" · "), style = style,
        color = if (item.lane == BoardLane.LATE) colors.error else colors.onSurfaceVariant)
    if (item.open && item.dependencies.isNotEmpty()) {
        Text(
            stringResource(
                R.string.memory_board_unresolved_deps,
                item.dependencies.size,
                item.dependencies.first().relationTitle,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = style,
            color = colors.tertiary,
        )
    }
    if (item.task != null) {
        val label = if (item.task.enabled && item.scheduledAt == null) {
            stringResource(R.string.memory_board_no_valid_followup_window)
        } else {
            followUpLabel(item.task)
        }
        if (label != null) Text(label, style = style, color = colors.primary)
    }
}

@Composable
internal fun BoardDetails(item: BoardItem, actions: BoardActions) {
    val memory = item.memory
    val id = memory.id
    var confirm by remember(id, memory.revision) { mutableStateOf<MemoryTaskStatus?>(null) }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (memory.description.isNotBlank()) {
            Text(memory.content, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (item.open) item.dependencies.take(3).forEach { dependency ->
            val state = stringResource(
                if (dependency.taskStatus == MemoryTaskStatus.DROPPED) R.string.memory_board_lane_dropped
                else R.string.memory_board_dep_pending,
            )
            AppTextButton(onClick = { actions.edit(dependency) }) {
                Text(
                    stringResource(R.string.memory_board_dep_row, state, dependency.relationTitle),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val pending = confirm
        if (pending == null) {
            FlowRow {
                AppTextButton({ actions.edit(memory) }, Modifier.testTag("board_edit_$id")) {
                    Text(stringResource(R.string.edit))
                }
                AppTextButton({ actions.evidence(memory) }, Modifier.testTag("board_evidence_$id")) {
                    Text(stringResource(R.string.memory_board_action_evidence))
                }
                if (item.open) {
                    AppTextButton({ actions.follow(memory) }, Modifier.testTag("board_follow_$id")) {
                        Text(stringResource(R.string.memory_board_action_follow_up))
                    }
                    AppTextButton({ confirm = MemoryTaskStatus.DONE }, Modifier.testTag("board_done_$id")) {
                        Text(stringResource(R.string.memory_board_action_complete))
                    }
                    AppTextButton({ confirm = MemoryTaskStatus.DROPPED }, Modifier.testTag("board_drop_$id")) {
                        Text(stringResource(R.string.memory_board_action_drop))
                    }
                } else if (memory.kind == MemoryKind.TASK) {
                    AppTextButton({ confirm = MemoryTaskStatus.OPEN }, Modifier.testTag("board_reopen_$id")) {
                        Text(stringResource(R.string.memory_board_action_reopen))
                    }
                }
                item.task?.takeIf { it.lastRunAt != null }?.let { task ->
                    AppTextButton(onClick = { actions.runs(task.id) }) {
                        Text(stringResource(R.string.memory_board_action_runs))
                    }
                }
            }
        } else {
            val verb = stringResource(
                when (pending) {
                    MemoryTaskStatus.DONE -> R.string.memory_board_action_complete
                    MemoryTaskStatus.DROPPED -> R.string.memory_board_action_drop
                    MemoryTaskStatus.OPEN -> R.string.memory_board_action_reopen
                }
            )
            Text(
                if (pending == MemoryTaskStatus.OPEN) {
                    stringResource(R.string.memory_board_confirm_reopen_note)
                } else {
                    stringResource(R.string.memory_board_confirm_terminal_note, verb)
                }
            )
            Row {
                AppTextButton(onClick = { confirm = null }) { Text(stringResource(R.string.back)) }
                AppTextButton(
                    { confirm = null; actions.status(memory, pending) },
                    Modifier.testTag("board_confirm_$id"),
                ) { Text(stringResource(R.string.memory_board_confirm_action, verb)) }
            }
        }
    }
}
