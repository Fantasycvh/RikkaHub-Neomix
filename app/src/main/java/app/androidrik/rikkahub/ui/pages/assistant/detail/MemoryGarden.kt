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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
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
import app.androidrik.rikkahub.ui.pages.setting.scheduled.FollowUpAction
import app.androidrik.rikkahub.ui.pages.setting.scheduled.FollowUpOperationException
import app.androidrik.rikkahub.ui.pages.setting.scheduled.FollowUpPolicyPlan
import app.androidrik.rikkahub.ui.pages.setting.scheduled.FollowUpPolicyControls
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

@Composable
private fun memoryDate(at: Long): String = if (at <= 0L) stringResource(R.string.memory_garden_time_unrecorded) else
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

@Composable
internal fun followUpLabel(task: ScheduledTaskEntity?): String? = task?.let {
    when (app.androidrik.rikkahub.data.scheduled.followUpStatus(it)) {
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PENDING -> stringResource(R.string.memory_followup_pending, memoryDate(it.nextRunAt))
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.PAUSED ->
            if (it.memoryFollowUp()?.policy != null) stringResource(R.string.memory_followup_paused)
            else stringResource(R.string.memory_followup_cancelled)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.STOPPED -> stringResource(R.string.follow_up_status_stopped)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.ASKED -> stringResource(R.string.memory_followup_asked)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.SKIPPED -> stringResource(R.string.memory_followup_skipped)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.DEFERRED -> stringResource(R.string.memory_followup_deferred)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.RUNNING -> stringResource(R.string.memory_followup_triggered)
        app.androidrik.rikkahub.data.scheduled.FollowUpStatus.FAILED -> stringResource(R.string.memory_followup_incomplete)
    }
}

@Composable
internal fun MemoryGarden(assistant: Assistant, memories: List<AssistantMemory>, vm: AssistantDetailVM,
    initialMemoryId: String? = null, expectedStoreId: String? = null) {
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
    var evidence by remember(storeId) { mutableStateOf<AssistantMemory?>(null) }
    var linkOpened by rememberSaveable(initialMemoryId, expectedStoreId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    LaunchedEffect(initialMemoryId, expectedStoreId) {
        if (initialMemoryId != null && !linkOpened) {
            linkOpened = true
            try { editing = vm.memoryLink(expectedStoreId ?: storeId, initialMemoryId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { toaster.show(failure.message ?: context.getString(R.string.memory_garden_item_unavailable)) }
        }
    }
    fun change(action: suspend () -> Unit) { scope.launch {
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { toaster.show(failure.message ?: context.getString(R.string.memory_garden_action_failed)) }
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
            FilterChip(view == "cards", { view = "cards" }, label = { Text(stringResource(R.string.memory_garden_view_cards)) })
            FilterChip(view == "timeline", { view = "timeline" }, label = { Text(stringResource(R.string.memory_garden_view_timeline)) })
            FilterChip(view == "stars", { view = "stars" }, label = { Text(stringResource(R.string.memory_garden_view_stars)) })
            FilterChip(view == "relations", { view = "relations" }, label = { Text(stringResource(R.string.memory_garden_view_relations)) })
            FilterChip(view == "trail", { view = "trail" }, label = { Text(stringResource(R.string.memory_garden_view_trail)) },
                modifier = Modifier.testTag("garden_trail"))
            FilterChip(view == "board", { view = "board"; filter = "all" }, label = { Text(stringResource(R.string.memory_garden_view_board)) },
                modifier = Modifier.testTag("garden_board"))
            AppTextButton(onClick = { navController.navigate(Screen.SettingScheduledTasks) }) { Text(stringResource(R.string.memory_garden_manage_followups)) }
        }
        AppTextField(state = search, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text(stringResource(R.string.memory_garden_search_placeholder)) })
        if (view != "board") FlowRow(Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(filter == "all", { filter = "all" }, label = { Text(stringResource(R.string.memory_garden_filter_all, memories.size)) })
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
                    Text(stringResource(if (memories.isEmpty()) R.string.memory_garden_empty else R.string.memory_garden_no_match))
                }
                items(visible, key = { it.id }) { memory ->
                    MemoryGardenCard(memory, followUps[memory.id], onOpen = { editing = memory },
                        onEvidence = { evidence = memory },
                        onFollowUp = { following = memory },
                        onDone = { change { vm.setMemoryTaskDone(storeId, memory, true) } },
                        onRuns = { followUps[memory.id]?.let { navController.navigate(Screen.SettingScheduledTaskRuns(it.id)) } })
                }
            }
        } else if (view == "board" || view == "trail") {
            key(view, assistant.id, storeId) {
                MemoryBoardView(vm, assistant.id.toString(), storeId, view == "trail", visible, timeline, followUps,
                    filter != "all" || query.isNotBlank(), BoardActions(
                        edit = { editing = it }, evidence = { evidence = it }, follow = { following = it },
                        runs = { navController.navigate(Screen.SettingScheduledTaskRuns(it)) },
                        status = { memory, status -> change {
                            // Check the owner again at the action boundary, then use the displayed revision.
                            vm.memoryLink(storeId, memory.id)
                            vm.setMemoryTaskStatus(storeId, memory, status)
                        } },
                        clear = { filter = "all"; search.edit { replace(0, length, "") } },
                    ), modifier = Modifier.weight(1f))
            }
        } else if (view == "relations") {
            MemoryRelationView(storeId, memories, visible, vm, Modifier.weight(1f)) { editing = it }
        } else if (view == "stars") {
            starStateHolder.SaveableStateProvider("$storeId-stars") {
                MemoryStarMap(storeId, memories, visible, "$filter:$query",
                    onOpen = { editing = it }, onFollowUp = { following = it },
                    onEvidence = { evidence = it },
                    onAdd = { editing = AssistantMemory(kind = MemoryKind.TASK) }, modifier = Modifier.weight(1f))
            }
        } else {
            val shown = timeline.filter { record ->
                (filter == "all" || record.snapshot.kind == filter) &&
                    (query.isBlank() || (record.snapshot.content + " " + record.snapshot.description + " " + record.event.reason)
                        .contains(query, ignoreCase = true))
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "history-info") { Text(stringResource(R.string.memory_garden_history_info),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (shown.isEmpty()) item(key = "no-history") { Text(stringResource(R.string.memory_garden_no_history)) }
                items(shown, key = { it.event.id }) { record ->
                    MemoryTimelineCard(record, memories.firstOrNull { it.id == record.event.publicId }?.let { memory -> { editing = memory } })
                }
            }
        }
    }
    editing?.let { memory -> key(storeId, memory.id) {
        MemoryGardenEditor(memory, onDismiss = { editing = null }, onEvidence = { editing = null; evidence = memory },
            onShare = if (assistant.useGlobalMemory || memory.id.isBlank()) null else ({
                editing = null
                navController.navigate(Screen.SharedMemories(assistant.id.toString(), memory.id))
            }),
            onFollowUp = { editing = null; following = memory }) { updated ->
            if (updated.id.isBlank()) vm.addMemory(updated, storeId) else vm.updateMemory(storeId, updated)
            editing = null
        }
    } }
    evidence?.let { memory -> key(storeId, memory.id) {
        MemoryEvidenceSheet(storeId, memory, onDismiss = { evidence = null }) { vm.memoryEvidence(storeId, memory.id) }
    } }
    following?.let { memory -> key(storeId, memory.id) {
        // Keep the exact version shown until dismissal. Both save and actions reject a stale snapshot.
        val snapshot = remember { followUps[memory.id] }
        MemoryFollowUpSheet(memory, snapshot, conversations, onDismiss = { following = null },
            onAction = { task, action -> vm.changeMemoryFollowUp(task, action); following = null },
            onSchedule = { target, at, start, end, plan ->
                vm.scheduleMemoryFollowUp(storeId, memory, target, at, start, end, plan)
                following = null
                toaster.show(context.getString(R.string.memory_garden_followup_scheduled_toast))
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
                Text(stringResource(R.string.memory_garden_overview_title), style = MaterialTheme.typography.titleLarge, color = colors.onSecondaryContainer)
            }
            Text(stringResource(R.string.memory_garden_overview_stats, memories.size, memories.count { it.isAnchor },
                memories.count { it.kind == MemoryKind.TASK && it.taskStatus == MemoryTaskStatus.OPEN }),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSecondaryContainer)
            AppTextButton(onClick = onAdd) { Text(stringResource(R.string.memory_garden_add_item)) }
        }
    }
}

@Composable
private fun MemoryGardenCard(memory: AssistantMemory, task: ScheduledTaskEntity?, onOpen: () -> Unit,
    onEvidence: () -> Unit, onFollowUp: () -> Unit, onDone: () -> Unit, onRuns: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val open = memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN
    val kindText = memoryKindText(memory.kind)
    val anchoredTag = stringResource(R.string.memory_garden_tag_anchored)
    val statusTag = if (memory.kind == MemoryKind.TASK) when (memory.taskStatus) {
        MemoryTaskStatus.OPEN -> stringResource(R.string.memory_garden_task_open)
        MemoryTaskStatus.DONE -> stringResource(R.string.memory_garden_task_done)
        MemoryTaskStatus.DROPPED -> stringResource(R.string.memory_garden_task_dropped)
    } else null
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen), shape = appSkinRoundedShape(20f),
        colors = CardDefaults.cardColors(containerColor = if (open) colors.tertiaryContainer.copy(alpha = 0.45f) else colors.surfaceContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(buildString {
                append(kindText)
                if (memory.isAnchor) append(" · ").append(anchoredTag)
                if (statusTag != null) append(" · ").append(statusTag)
            }, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            Text(memory.description.ifBlank { memory.content }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            if (memory.description.isNotBlank()) Text(memory.content, maxLines = 4, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(stringResource(R.string.memory_garden_card_meta, memoryDate(memory.updatedAt), memory.chatReadCount),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            AppTextButton(onClick = onEvidence, modifier = Modifier.testTag("memory_evidence_${memory.id}")) {
            Text(stringResource(R.string.memory_evidence_title))
        }
            if (open) {
                followUpLabel(task)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.primary) }
                if (memory.dueAt > 0) Text(stringResource(R.string.memory_garden_due_at, memoryDate(memory.dueAt)), style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextButton(onClick = onFollowUp, modifier = Modifier.testTag("memory_follow_up_${memory.id}")) {
                        Text(stringResource(if (task?.enabled == true) R.string.memory_garden_adjust_followup
                            else R.string.memory_garden_schedule_followup))
                    }
                    AppTextButton(onClick = onDone, modifier = Modifier.testTag("memory_done_${memory.id}")) {
                        Text(stringResource(R.string.memory_garden_task_done))
                    }
                    if (task?.lastRunAt != null) AppTextButton(onClick = onRuns) { Text(stringResource(R.string.memory_garden_runs)) }
                }
            }
        }
    }
}

@Composable
private fun memoryKindText(kind: MemoryKind): String = when (kind) {
    MemoryKind.PROFILE -> stringResource(R.string.memory_garden_kind_profile)
    MemoryKind.TOPIC -> stringResource(R.string.memory_garden_kind_topic)
    MemoryKind.TASK -> stringResource(R.string.memory_garden_kind_task)
}

@Composable
private fun MemoryTimelineCard(record: MemoryHistoryRecord, onOpen: (() -> Unit)?) {
    val label = stringResource(when (record.event.operation) {
        "CREATE" -> R.string.memory_garden_op_create
        "TASK_STATUS" -> R.string.memory_garden_op_task_status
        "DELETE" -> R.string.memory_garden_op_delete
        "RESTORE_TRASH" -> R.string.memory_garden_op_restore_trash
        "RESTORE_REVISION" -> R.string.memory_garden_op_restore_revision
        "ANCHOR" -> R.string.memory_garden_op_anchor
        "IMPORTANCE" -> R.string.memory_garden_op_importance
        "BACKFILL" -> R.string.memory_garden_op_backfill
        else -> R.string.memory_garden_op_update
    })
    Card(Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier),
        shape = appSkinRoundedShape(18f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${memoryDate(record.event.recordedAt)} · $label", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            Text(record.snapshot.description.ifBlank { record.snapshot.content }, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(stringResource(if (record.event.operation in setOf("CREATE", "RESTORE_TRASH")) R.string.memory_garden_snapshot_initial else R.string.memory_garden_snapshot_before),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(when (record.event.actor) {
                "USER" -> R.string.memory_garden_actor_user
                "CHAT" -> R.string.memory_garden_actor_chat
                else -> R.string.memory_garden_actor_system
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryGardenEditor(memory: AssistantMemory, onDismiss: () -> Unit, onEvidence: () -> Unit,
    onShare: (() -> Unit)?,
    onFollowUp: () -> Unit, onSave: suspend (AssistantMemory) -> Unit) {
    val content = rememberTextFieldState(memory.content)
    val description = rememberTextFieldState(memory.description)
    var kind by remember { mutableStateOf(memory.kind) }
    var dueAt by remember { mutableStateOf(memory.dueAt) }
    var saving by remember { mutableStateOf(false) }
    var reviewSharing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (memory.id.isBlank()) R.string.memory_garden_editor_new_title else R.string.memory_garden_editor_detail_title), style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemoryKind.entries.forEach { candidate -> FilterChip(kind == candidate, { kind = candidate },
                    enabled = !saving && (candidate != MemoryKind.TASK || !memory.isAnchor), label = { Text(memoryKindText(candidate)) }) }
            }
            AppTextField(state = description, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.memory_garden_editor_summary_label)) })
            AppTextField(state = content, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.memory_garden_editor_content_label)) })
            if (kind == MemoryKind.TASK) MemoryDueDateEditor(dueAt) { dueAt = it }
            Text(stringResource(R.string.memory_garden_editor_hint), style = MaterialTheme.typography.bodySmall)
            val clean = content.text.toString() == memory.content && description.text.toString() == memory.description && kind == memory.kind && dueAt == memory.dueAt
            if (memory.id.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(enabled = clean && !saving, onClick = onEvidence) { Text(stringResource(R.string.memory_evidence_title)) }
                if (onShare != null && clean && kind != MemoryKind.TASK) AppTextButton(enabled = !saving, onClick = onShare) {
                    Text(stringResource(R.string.shared_memory_manage_grants))
                }
                if (memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN)
                    AppTextButton(enabled = clean && !saving, onClick = onFollowUp) { Text(stringResource(R.string.memory_garden_schedule_adjust)) }
            }
            if (!clean) Text(stringResource(R.string.memory_garden_unsaved_hint), style = MaterialTheme.typography.bodySmall)
            if (!clean && onShare != null && kind != MemoryKind.TASK) {
                ReviewSharingAfterSave(reviewSharing, enabled = !saving) { reviewSharing = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) }
                AppButton(enabled = !saving && content.text.isNotBlank(), onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val review = !clean && reviewSharing && kind != MemoryKind.TASK
                            onSave(memory.copy(content = content.text.toString(), description = description.text.toString(),
                                kind = kind, dueAt = if (kind == MemoryKind.TASK) dueAt else 0L))
                            if (review) onShare?.invoke()
                        }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { toaster.show(failure.message ?: context.getString(R.string.memory_garden_save_failed)) }
                        finally { saving = false }
                    }
                }) { Text(stringResource(if (saving) R.string.memory_garden_saving else R.string.common_save)) }
            }
        }
    }
}

@Composable
internal fun ReviewSharingAfterSave(review: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Column {
        Text(stringResource(R.string.shared_memory_edit_hint), style = MaterialTheme.typography.bodySmall)
        FilterChip(
            selected = review, enabled = enabled, onClick = { onChange(!review) },
            label = { Text(stringResource(R.string.shared_memory_review_after_save)) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryFollowUpSheet(memory: AssistantMemory, task: ScheduledTaskEntity?, conversations: List<Conversation>,
    onDismiss: () -> Unit, onAction: suspend (ScheduledTaskEntity, FollowUpAction) -> Unit,
    onSchedule: suspend (Uuid, Long, Int, Int, FollowUpPolicyPlan) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val initial = remember { Instant.now().atZone(ZoneId.systemDefault()) }
    val choices = remember {
        listOfNotNull(task?.takeIf { it.enabled && it.nextRunAt > System.currentTimeMillis() }?.let { R.string.memory_followup_choice_current to it.nextRunAt }) +
        listOf(R.string.memory_followup_choice_1h to initial.plusHours(1).toInstant().toEpochMilli(),
            R.string.memory_followup_choice_tomorrow_19 to initial.plusDays(1).toLocalDate().atTime(19, 0).atZone(initial.zone).toInstant().toEpochMilli(),
            R.string.memory_followup_choice_3days_19 to initial.plusDays(3).toLocalDate().atTime(19, 0).atZone(initial.zone).toInstant().toEpochMilli()) +
            listOfNotNull(memory.dueAt.takeIf { it > System.currentTimeMillis() }?.let { R.string.memory_followup_choice_due to it })
    }
    var at by remember { mutableStateOf(task?.nextRunAt?.takeIf { task.enabled && it > System.currentTimeMillis() }
        ?: choices.first { it.first == R.string.memory_followup_choice_tomorrow_19 }.second) }
    var target by remember { mutableStateOf(task?.conversationId?.let { runCatching { Uuid.parse(it) }.getOrNull() }) }
    var startHour by remember { mutableStateOf(task?.memoryFollowUp()?.startHour ?: 9) }
    var endHour by remember { mutableStateOf(task?.memoryFollowUp()?.endHour ?: 21) }
    val conversationSearch = rememberTextFieldState()
    var saving by remember { mutableStateOf(false) }
    val selectedTarget = target?.takeIf { id -> conversations.any { it.id == id } }
    val untitled = stringResource(R.string.memory_followup_untitled_conversation)
    val binding = task?.memoryFollowUp()
    val editor = remember { FollowUpPolicyEditor(task, binding) }
    val prior = binding?.policy
    var editing by remember { mutableStateOf(prior == null) }
    var replacing by remember { mutableStateOf(false) }
    fun submit(block: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val message = (failure as? FollowUpOperationException)?.let { context.getString(it.messageRes) }
                    ?: failure.message
                    ?: context.getString(R.string.follow_up_action_failed)
                toaster.show(message)
            } finally { saving = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.memory_followup_sheet_title), style = MaterialTheme.typography.titleLarge)
            Text(memory.description.ifBlank { memory.content }, maxLines = 4, overflow = TextOverflow.Ellipsis)
            followUpLabel(task)?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (binding?.policy != null && task != null && !editing) {
                selectedTarget?.let { id ->
                    Text(conversations.first { it.id == id }.title.ifBlank { untitled })
                }
                FollowUpPolicyControls(task, binding, saving) { action -> submit { onAction(task, action) } }
                AppTextButton(enabled = !saving, modifier = Modifier.testTag("follow_up_reauthorize"),
                    onClick = { editing = true }) { Text(stringResource(R.string.follow_up_adjust_reauthorize)) }
                return@Column
            }
            if (prior != null) {
                Text(stringResource(R.string.memory_followup_replace_warning),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                AppTextButton(enabled = !saving, onClick = { editing = false }) { Text(stringResource(R.string.memory_followup_back_to_current)) }
            }
            FollowUpPolicyFields(editor, at, !saving)
            Text(stringResource(R.string.memory_followup_when), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (labelRes, time) -> FilterChip(at == time, { at = time }, enabled = !saving, label = { Text(stringResource(labelRes)) }) }
            }
            Text(stringResource(R.string.memory_followup_window), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(startHour == 9 && endHour == 21, { startHour = 9; endHour = 21 }, enabled = !saving, label = { Text("09:00–21:00") })
                FilterChip(startHour == 0 && endHour == 24, { startHour = 0; endHour = 24 }, enabled = !saving, label = { Text(stringResource(R.string.memory_followup_all_day)) })
            }
            FollowUpTimeControls(at, !saving, { at = it }, startHour, endHour) { start, end -> startHour = start; endHour = end }
            Text(stringResource(R.string.memory_followup_target_conversation), style = MaterialTheme.typography.titleSmall)
            if (conversations.isEmpty()) Text(stringResource(R.string.memory_followup_no_conversations))
            if (target != null && selectedTarget == null) Text(
                stringResource(R.string.memory_followup_target_unavailable),
                color = MaterialTheme.colorScheme.error,
            )
            if (conversations.size > 10) AppTextField(state = conversationSearch, modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text(stringResource(R.string.memory_followup_search_conversations)) })
            val candidates = conversations.filter { it.title.contains(conversationSearch.text.toString(), ignoreCase = true) }
            if (candidates.size > 30) Text(stringResource(R.string.memory_followup_showing_top_30), style = MaterialTheme.typography.bodySmall)
            selectedTarget?.let { id -> Text(stringResource(R.string.memory_followup_selected, conversations.first { it.id == id }.title.ifBlank { untitled }),
                style = MaterialTheme.typography.labelMedium) }
            candidates.take(30).forEach { conversation ->
                FilterChip(selectedTarget == conversation.id, { target = conversation.id }, enabled = !saving,
                    label = { Text(conversation.title.ifBlank { untitled }, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
            if (!editor.recurring) Text(stringResource(R.string.memory_followup_rules_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val plan = editor.plan(at)
            val canSave = !saving && selectedTarget != null && startHour != endHour && plan != null
            fun save() {
                if (canSave) submit {
                    onSchedule(requireNotNull(selectedTarget), at, startHour, endHour, requireNotNull(plan))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (task?.enabled == true && prior == null) AppTextButton(enabled = !saving, onClick = {
                    submit { onAction(task, FollowUpAction.PAUSE) }
                }) { Text(stringResource(R.string.memory_followup_cancel_btn)) }
                AppButton(enabled = canSave, modifier = Modifier.testTag("follow_up_save"), onClick = {
                    if (prior != null) replacing = true else save()
                }) {
                    Text(when {
                        saving -> stringResource(R.string.memory_garden_saving)
                        prior != null -> stringResource(R.string.memory_followup_reauthorize)
                        editor.recurring -> stringResource(R.string.memory_followup_authorize_recurring)
                        else -> stringResource(R.string.memory_garden_schedule_followup)
                    })
                }
            }
            if (replacing && plan != null && selectedTarget != null) {
                val conversation = conversations.first { it.id == selectedTarget }.title.ifBlank { untitled }
                ReplaceFollowUpDialog(plan, at, conversation, onDismiss = { replacing = false },
                    onConfirm = { replacing = false; save() })
            }
        }
    }
}
