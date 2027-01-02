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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            FilterChip(lane == null, { lane = null }, { Text("全部待办 ${tasks.values.sumOf { it.size }}") })
            BoardLane.entries.forEach { column ->
                FilterChip(lane == column, { lane = column },
                    { Text("${column.label} ${tasks[column].orEmpty().size}") },
                    modifier = Modifier.testTag("board_lane_${column.name}"))
            }
        }
        if (tasks.none { lane == null || it.key == lane }) {
            val filtered = hasFilter || lane != null
            BoardEmpty(if (filtered) "没有符合筛选的待办" else "还没有待办，添加后可按期限查看。",
                filtered, { lane = null; actions.clear() }, actions)
            return@Column
        }
        key(lane) {
            LazyColumn(Modifier.fillMaxSize().testTag("memory_board"), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("create") {
                    AppTextButton(onClick = { actions.edit(AssistantMemory(kind = MemoryKind.TASK)) }) {
                        Text("新建待办")
                    }
                }
                for (column in BoardLane.entries) {
                    if (lane != null && lane != column) continue
                    val group = tasks[column] ?: continue
                    item("heading:${column.name}") {
                        Text("${column.label} · ${group.size}", style = MaterialTheme.typography.titleMedium)
                    }
                    items(group, key = { "task:${it.memory.id}" }) { item ->
                        val id = item.memory.id
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().testTag("board_item_$id").clickable(
                                onClickLabel = if (expanded == id) "收起" else "查看待办",
                            ) { expanded = if (expanded == id) null else id }.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        }) { Text(if (filtered) "清除筛选" else "添加待办") }
    }
}

@Composable
internal fun BoardMetadata(item: BoardItem, zone: ZoneId) {
    val format = remember(zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone) }
    val text = buildList {
        item.lane?.let { add(it.label) }
        if (item.memory.kind == MemoryKind.TASK && item.memory.dueAt > 0) {
            add("截止 ${format.format(Instant.ofEpochMilli(item.memory.dueAt))}")
        }
        if (item.related > 0) add("${item.related} 条关系")
    }
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodySmall
    if (text.isNotEmpty()) Text(text.joinToString(" · "), style = style,
        color = if (item.lane == BoardLane.LATE) colors.error else colors.onSurfaceVariant)
    if (item.open && item.dependencies.isNotEmpty()) {
        Text("前置未完成 ${item.dependencies.size} 项 · ${item.dependencies.first().relationTitle}",
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = style, color = colors.tertiary)
    }
    if (item.task != null) {
        val label = if (item.task.enabled && item.scheduledAt == null) "无有效跟进时段" else followUpLabel(item.task)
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
            AppTextButton(onClick = { actions.edit(dependency) }) {
                val state = if (dependency.taskStatus == MemoryTaskStatus.DROPPED) "已取消" else "待完成"
                Text("前置 · $state · ${dependency.relationTitle}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val pending = confirm
        if (pending == null) {
            FlowRow {
                AppTextButton({ actions.edit(memory) }, Modifier.testTag("board_edit_$id")) { Text("编辑") }
                AppTextButton({ actions.evidence(memory) }, Modifier.testTag("board_evidence_$id")) { Text("证据") }
                if (item.open) {
                    AppTextButton({ actions.follow(memory) }, Modifier.testTag("board_follow_$id")) { Text("跟进") }
                    AppTextButton({ confirm = MemoryTaskStatus.DONE }, Modifier.testTag("board_done_$id")) {
                        Text("完成")
                    }
                    AppTextButton({ confirm = MemoryTaskStatus.DROPPED }, Modifier.testTag("board_drop_$id")) {
                        Text("取消待办")
                    }
                } else if (memory.kind == MemoryKind.TASK) {
                    AppTextButton({ confirm = MemoryTaskStatus.OPEN }, Modifier.testTag("board_reopen_$id")) {
                        Text("重开")
                    }
                }
                item.task?.takeIf { it.lastRunAt != null }?.let { task ->
                    AppTextButton(onClick = { actions.runs(task.id) }) { Text("执行记录") }
                }
            }
        } else {
            val verb = when (pending) {
                MemoryTaskStatus.DONE -> "完成"
                MemoryTaskStatus.DROPPED -> "取消待办"
                MemoryTaskStatus.OPEN -> "重开"
            }
            Text(if (pending == MemoryTaskStatus.OPEN) "重开不会恢复旧的持续跟进授权。"
                else "确认$verb？如有持续跟进，将同时终止。")
            Row {
                AppTextButton(onClick = { confirm = null }) { Text("返回") }
                AppTextButton({ confirm = null; actions.status(memory, pending) },
                    Modifier.testTag("board_confirm_$id")) { Text("确认$verb") }
            }
        }
    }
}
