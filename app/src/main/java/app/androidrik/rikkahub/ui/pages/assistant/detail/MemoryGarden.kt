package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import app.androidrik.rikkahub.data.scheduled.memoryFollowUp
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.Screen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

private fun memoryDate(at: Long): String = if (at <= 0L) "时间未记录" else
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

internal fun followUpLabel(task: ScheduledTaskEntity?): String? = task?.let {
    when {
        it.enabled -> "待跟进 · ${memoryDate(it.nextRunAt)}"
        it.lastRunAt == null -> "跟进已取消"
        it.lastStatus == TaskRunStatus.OK -> "已询问 · 等待进展"
        it.lastStatus == TaskRunStatus.FOLLOW_UP_SKIPPED -> "已跳过 · 查看运行记录"
        it.lastStatus == TaskRunStatus.FOLLOW_UP_DEFERRED -> "跟进已延后"
        it.lastStatus == null -> "跟进已触发 · 查看运行记录"
        else -> "跟进未完成 · 查看运行记录"
    }
}

@Composable
internal fun MemoryGarden(assistant: Assistant, memories: List<AssistantMemory>, vm: AssistantDetailVM) {
    val storeId = assistant.memoryId()
    val timeline by vm.memoryTimeline.collectAsStateWithLifecycle()
    val tasks by vm.memoryFollowUps.collectAsStateWithLifecycle()
    val conversations by vm.followUpConversations.collectAsStateWithLifecycle()
    var view by rememberSaveable(storeId) { mutableStateOf("cards") }
    var filter by rememberSaveable(storeId) { mutableStateOf("all") }
    val starStateHolder = rememberSaveableStateHolder()
    val search = rememberTextFieldState()
    var editing by remember(storeId) { mutableStateOf<AssistantMemory?>(null) }
    var following by remember(storeId) { mutableStateOf<AssistantMemory?>(null) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    fun change(action: suspend () -> Unit) { scope.launch {
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { toaster.show(failure.message ?: "操作失败，请重试") }
    } }
    val followUps = tasks.mapNotNull { task ->
        runCatching { task.memoryFollowUp() }.getOrNull()?.takeIf { it.storeId == storeId }?.let { it.memoryId to task }
    }.toMap()
    val query = search.text.toString().trim()
    val visible = memories.filter { memory ->
        (filter == "all" || memory.kind.storage == filter) &&
            (query.isBlank() || (memory.content + " " + memory.description + " " + memory.aliases.joinToString()).contains(query, ignoreCase = true))
    }.sortedWith(compareByDescending<AssistantMemory> { it.isAnchor }.thenBy { it.displayOrder }.thenBy { it.sortKey })

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(view == "cards", { view = "cards" }, label = { Text("记忆卡片") })
            FilterChip(view == "timeline", { view = "timeline" }, label = { Text("变化时间线") })
            FilterChip(view == "stars", { view = "stars" }, label = { Text("记忆星图") })
        }
        AppTextField(state = search, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text("搜索记忆、主题或别名") })
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(filter == "all", { filter = "all" }, label = { Text("全部 ${memories.size}") })
            MemoryKind.entries.forEach { kind ->
                FilterChip(filter == kind.storage, { filter = kind.storage }, label = {
                    Text("${memoryKindLabel(kind)} ${memories.count { it.kind == kind }}")
                })
            }
        }
        if (view == "cards") {
            LazyVerticalGrid(columns = GridCells.Adaptive(280.dp), contentPadding = PaddingValues(16.dp),
                modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "overview", span = { GridItemSpan(maxLineSpan) }) {
                    MemoryGardenOverview(memories) { editing = AssistantMemory(kind = MemoryKind.TASK) }
                }
                if (visible.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(if (memories.isEmpty()) "还没有记忆。可以先记下一件想让助手跟进的事。" else "没有匹配的记忆。")
                }
                items(visible, key = { it.id }) { memory ->
                    MemoryGardenCard(memory, followUps[memory.id], onOpen = { editing = memory },
                        onFollowUp = { following = memory },
                        onDone = { change { vm.setMemoryTaskDone(storeId, memory, true) } },
                        onRuns = { followUps[memory.id]?.let { navController.navigate(Screen.SettingScheduledTaskRuns(it.id)) } })
                }
            }
        } else if (view == "stars") {
            starStateHolder.SaveableStateProvider("$storeId-stars") {
                MemoryStarMap(storeId, memories, visible, "$filter:$query",
                    onOpen = { editing = it }, onFollowUp = { following = it },
                    onAdd = { editing = AssistantMemory(kind = MemoryKind.TASK) }, modifier = Modifier.weight(1f))
            }
        } else {
            val shown = timeline.filter { record ->
                (filter == "all" || record.snapshot.kind == filter) &&
                    (query.isBlank() || (record.snapshot.content + " " + record.snapshot.description + " " + record.event.reason)
                        .contains(query, ignoreCase = true))
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "history-info") { Text("最近 300 条变化，每条记忆最多保留 20 个版本。修改与删除展示变更前快照；新增展示初始内容。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (shown.isEmpty()) item(key = "no-history") { Text("暂无匹配的记忆变化。") }
                items(shown, key = { it.event.id }) { record ->
                    MemoryTimelineCard(record, memories.firstOrNull { it.id == record.event.publicId }?.let { memory -> { editing = memory } })
                }
            }
        }
    }
    editing?.let { memory -> key(storeId, memory.id) {
        MemoryGardenEditor(memory, onDismiss = { editing = null }) { updated ->
            if (updated.id.isBlank()) vm.addMemory(updated, storeId) else vm.updateMemory(storeId, updated)
            editing = null
        }
    } }
    following?.let { memory -> key(storeId, memory.id) {
        MemoryFollowUpSheet(memory, followUps[memory.id], conversations, onDismiss = { following = null },
            onCancel = { task -> vm.cancelMemoryFollowUp(task.id); following = null },
            onSchedule = { target, at, start, end ->
                vm.scheduleMemoryFollowUp(storeId, memory, target, at, start, end)
                following = null
                toaster.show("已安排跟进，可在定时任务中查看运行记录")
            })
    } }
}

@Composable
private fun MemoryGardenOverview(memories: List<AssistantMemory>, onAdd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(colors.secondaryContainer, colors.tertiaryContainer)),
        appSkinRoundedShape(24f)).padding(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Lucide.Sparkles, null, Modifier.size(24.dp), tint = colors.onSecondaryContainer)
                Text("一点点记住你", style = MaterialTheme.typography.titleLarge, color = colors.onSecondaryContainer)
            }
            Text("${memories.size} 条记忆 · ${memories.count { it.isAnchor }} 条已固化 · ${memories.count { it.kind == MemoryKind.TASK && it.taskStatus == MemoryTaskStatus.OPEN }} 件待跟进",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSecondaryContainer)
            AppTextButton(onClick = onAdd) { Text("＋ 记下一件事") }
        }
    }
}

@Composable
private fun MemoryGardenCard(memory: AssistantMemory, task: ScheduledTaskEntity?, onOpen: () -> Unit,
    onFollowUp: () -> Unit, onDone: () -> Unit, onRuns: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val open = memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen), shape = appSkinRoundedShape(20f),
        colors = CardDefaults.cardColors(containerColor = if (open) colors.tertiaryContainer.copy(alpha = 0.45f) else colors.surfaceContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(buildString {
                append(memoryKindText(memory.kind))
                if (memory.isAnchor) append(" · 已固化")
                if (memory.kind == MemoryKind.TASK) append(when (memory.taskStatus) {
                    MemoryTaskStatus.OPEN -> " · 未完成"; MemoryTaskStatus.DONE -> " · 已完成"; MemoryTaskStatus.DROPPED -> " · 已取消"
                })
            }, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            Text(memory.description.ifBlank { memory.content }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            if (memory.description.isNotBlank()) Text(memory.content, maxLines = 4, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text("更新 ${memoryDate(memory.updatedAt)} · 聊天读取 ${memory.chatReadCount} 次",
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            if (open) {
                followUpLabel(task)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.primary) }
                if (memory.dueAt > 0) Text("截止 ${memoryDate(memory.dueAt)}", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextButton(onClick = onFollowUp) { Text(if (task?.enabled == true) "调整跟进" else "安排跟进") }
                    AppTextButton(onClick = onDone) { Text("已完成") }
                    if (task?.lastRunAt != null) AppTextButton(onClick = onRuns) { Text("运行记录") }
                }
            }
        }
    }
}

private fun memoryKindText(kind: MemoryKind): String = when (kind) {
    MemoryKind.PROFILE -> "关于你"; MemoryKind.TOPIC -> "主题记忆"; MemoryKind.TASK -> "待跟进事项"
}

@Composable
private fun MemoryTimelineCard(record: MemoryHistoryRecord, onOpen: (() -> Unit)?) {
    val label = when (record.event.operation) {
        "CREATE" -> "记住了一件事"; "TASK_STATUS" -> "事项状态变化"; "DELETE" -> "移入回收站"
        "RESTORE_TRASH" -> "从回收站恢复"; "RESTORE_REVISION" -> "恢复历史版本"; "ANCHOR" -> "固化状态变化"
        "IMPORTANCE" -> "重要度调整"; "BACKFILL" -> "补充摘要"; else -> "更新记忆"
    }
    Card(Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier),
        shape = appSkinRoundedShape(18f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${memoryDate(record.event.recordedAt)} · $label", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            Text(record.snapshot.description.ifBlank { record.snapshot.content }, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(if (record.event.operation in setOf("CREATE", "RESTORE_TRASH")) "初始内容" else "变更前快照",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(when (record.event.actor) {
                "USER" -> "由你手动保存"
                "CHAT" -> "由助手更新"
                else -> "记忆整理与恢复"
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryGardenEditor(memory: AssistantMemory, onDismiss: () -> Unit, onSave: suspend (AssistantMemory) -> Unit) {
    val content = rememberTextFieldState(memory.content)
    val description = rememberTextFieldState(memory.description)
    var kind by remember { mutableStateOf(memory.kind) }
    var dueAt by remember { mutableStateOf(memory.dueAt) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (memory.id.isBlank()) "记下一件事" else "记忆详情", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemoryKind.entries.forEach { candidate -> FilterChip(kind == candidate, { kind = candidate },
                    enabled = !saving && (candidate != MemoryKind.TASK || !memory.isAnchor), label = { Text(memoryKindText(candidate)) }) }
            }
            AppTextField(state = description, modifier = Modifier.fillMaxWidth(), label = { Text("主题摘要") })
            AppTextField(state = content, modifier = Modifier.fillMaxWidth(), label = { Text("具体内容") })
            if (kind == MemoryKind.TASK) MemoryDueDateEditor(dueAt) { dueAt = it }
            Text("只会在你安排跟进后主动询问。修改记忆会保留历史版本。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
                AppButton(enabled = !saving && content.text.isNotBlank(), onClick = {
                    saving = true
                    scope.launch {
                        try { onSave(memory.copy(content = content.text.toString(), description = description.text.toString(),
                            kind = kind, dueAt = if (kind == MemoryKind.TASK) dueAt else 0L)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { toaster.show(failure.message ?: "保存失败") }
                        finally { saving = false }
                    }
                }) { Text(if (saving) "保存中…" else "保存") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryFollowUpSheet(memory: AssistantMemory, task: ScheduledTaskEntity?, conversations: List<Conversation>,
    onDismiss: () -> Unit, onCancel: suspend (ScheduledTaskEntity) -> Unit,
    onSchedule: suspend (Uuid, Long, Int, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val initial = remember { Instant.now().atZone(ZoneId.systemDefault()) }
    val choices = remember {
        listOfNotNull(task?.takeIf { it.enabled && it.nextRunAt > System.currentTimeMillis() }?.let { "当前安排" to it.nextRunAt }) +
        listOf("一小时后" to initial.plusHours(1).toInstant().toEpochMilli(),
            "明天 19:00" to initial.plusDays(1).toLocalDate().atTime(19, 0).atZone(initial.zone).toInstant().toEpochMilli(),
            "三天后 19:00" to initial.plusDays(3).toLocalDate().atTime(19, 0).atZone(initial.zone).toInstant().toEpochMilli()) +
            listOfNotNull(memory.dueAt.takeIf { it > System.currentTimeMillis() }?.let { "截止时跟进" to it })
    }
    var at by remember { mutableStateOf(task?.nextRunAt?.takeIf { task.enabled && it > System.currentTimeMillis() }
        ?: choices.first { it.first == "明天 19:00" }.second) }
    var target by remember { mutableStateOf(task?.conversationId?.let { runCatching { Uuid.parse(it) }.getOrNull() }) }
    var allDay by remember { mutableStateOf(task?.memoryFollowUp()?.let { it.startHour == 0 && it.endHour == 24 } == true) }
    val conversationSearch = rememberTextFieldState()
    var saving by remember { mutableStateOf(false) }
    val selectedTarget = target?.takeIf { id -> conversations.any { it.id == id } }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("安排一次主动跟进", style = MaterialTheme.typography.titleLarge)
            Text(memory.description.ifBlank { memory.content }, maxLines = 4, overflow = TextOverflow.Ellipsis)
            followUpLabel(task)?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Text("什么时候", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (label, time) -> FilterChip(at == time, { at = time }, enabled = !saving, label = { Text(label) }) }
            }
            Text("允许询问时段", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!allDay, { allDay = false }, enabled = !saving, label = { Text("09:00–21:00") })
                FilterChip(allDay, { allDay = true }, enabled = !saving, label = { Text("全天") })
            }
            Text("接收会话（请选择）", style = MaterialTheme.typography.titleSmall)
            if (conversations.isEmpty()) Text("请先与该助手开始一段允许使用记忆的会话。")
            if (conversations.size > 10) AppTextField(state = conversationSearch, modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text("搜索接收会话") })
            val candidates = conversations.filter { it.title.contains(conversationSearch.text.toString(), ignoreCase = true) }
            if (candidates.size > 30) Text("显示前 30 个会话，可搜索更多。", style = MaterialTheme.typography.bodySmall)
            selectedTarget?.let { id -> Text("已选择：${conversations.first { it.id == id }.title.ifBlank { "未命名会话" }}",
                style = MaterialTheme.typography.labelMedium) }
            candidates.take(30).forEach { conversation ->
                FilterChip(selectedTarget == conversation.id, { target = conversation.id }, enabled = !saving,
                    label = { Text(conversation.title.ifBlank { "未命名会话" }, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
            Text("忙碌、有草稿或暂停时延后；每位助手每天最多成功跟进 3 次，超过预定时间 48 小时后跳过。回答后的记忆变更遵循现有审批设置。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (task?.enabled == true) AppTextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch { try { onCancel(task) } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { toaster.show(failure.message ?: "取消失败") } finally { saving = false } }
                }) { Text("取消跟进") }
                AppButton(enabled = !saving && selectedTarget != null, onClick = {
                    saving = true
                    scope.launch { try { onSchedule(requireNotNull(selectedTarget), at, if (allDay) 0 else 9, if (allDay) 24 else 21) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { toaster.show(failure.message ?: "安排失败") } finally { saving = false } }
                }) { Text(if (saving) "保存中…" else "安排跟进") }
            }
        }
    }
}
