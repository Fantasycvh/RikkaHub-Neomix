package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.scheduled.FollowUpInbox
import app.androidrik.rikkahub.data.scheduled.FollowUpSuggestion
import app.androidrik.rikkahub.data.scheduled.canSuggestFollowUps
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.chat.PendingFollowUpCard
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Lucide
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

private enum class CenterFilter(val label: String) {
    ALL("全部"), TODAY("今天"), PENDING("待确认"), RECEIVED("主动发来"), NATURAL("自然消息"),
    ACTIVE("活跃策略"), HISTORY("历史与暂停"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProactiveCenterPage(vm: ScheduledTasksVM = koinViewModel()) {
    val nav = LocalNavController.current
    val settings = LocalSettings.current
    var retry by remember { mutableIntStateOf(0) }
    val result = rememberCenterState(retry)
    val state = result?.getOrNull()
    val inbox = koinInject<FollowUpInbox>()
    val pending by inbox.pending.collectAsStateWithLifecycle(initialValue = null)
    GlassTopBarScaffold(
        displaySetting = settings.displaySetting, modifier = Modifier.testTag("proactive_center"),
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton() },
                title = { Text("主动消息中心", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    AppTextButton(
                        enabled = !state?.unread.isNullOrEmpty(),
                        modifier = Modifier.testTag("proactive_read_all"),
                        onClick = { state?.mark() },
                    ) { Text("全部已读") }
                    IconButton(onClick = { nav.navigate(Screen.SettingScheduledTasks) }) {
                        Icon(Lucide.CalendarClock, "管理定时任务与免打扰")
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
            when {
                result?.isFailure == true -> AppTextButton(onClick = { retry++ }) { Text("记录加载失败，重试") }
                state == null || pending == null -> CircularProgressIndicator()
                else -> CenterList(vm, state, pending.orEmpty())
            }
        }
    }
}

private val centerClock = flow {
    while (true) {
        val now = System.currentTimeMillis()
        emit(now)
        delay(60_000 - now % 60_000)
    }
}

@Composable
private fun CenterList(vm: ScheduledTasksVM, state: CenterState, suggestions: List<FollowUpSuggestion>) {
    val settings = LocalSettings.current
    val nav = LocalNavController.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(CenterFilter.ALL) }
    val now by centerClock.collectAsStateWithLifecycle(initialValue = System.currentTimeMillis())
    val agenda = remember(state.ledger.entries, now) { state.ledger.agenda(now, ZoneId.systemDefault()) }
    val owners = remember(settings.assistants) { settings.assistants.associateBy { it.id.toString() } }
    val all = filter == CenterFilter.ALL
    var editor by remember { mutableStateOf<NaturalEditorRequest?>(null) }
    val contacts = if (filter == CenterFilter.NATURAL) agenda.filter { it.entry.binding?.natural != null }
        else emptyList()
    val pending = if (all || filter == CenterFilter.PENDING) suggestions.filter { suggestion ->
        val owner = owners[suggestion.draft.source.assistantId.toString()]
        owner != null && owner.canSuggestFollowUps() && owner.memoryId() == suggestion.draft.storeId
    } else emptyList()
    val received = if (all || filter == CenterFilter.RECEIVED) state.ledger.notices else emptyList()
    val today = if (all || filter == CenterFilter.TODAY) agenda.filter { it.group == CenterGroup.TODAY }
        else emptyList()
    val active = when (filter) {
        CenterFilter.ALL -> agenda.filter { it.group == CenterGroup.ACTIVE }
        CenterFilter.ACTIVE -> agenda.filter { it.activePolicy }
        else -> emptyList()
    }
    val future = if (all) agenda.filter { it.group == CenterGroup.FUTURE } else emptyList()
    val history = if (all || filter == CenterFilter.HISTORY) agenda.filter { it.group == CenterGroup.HISTORY }
        .asReversed() else emptyList()
    val empty = pending.isEmpty() && received.isEmpty() && today.isEmpty() && active.isEmpty() &&
        history.isEmpty() && future.isEmpty() && contacts.isEmpty() && filter != CenterFilter.NATURAL
    fun choose(value: CenterFilter) {
        filter = value
        scope.launch { list.scrollToItem(0) }
    }
    editor?.let { request ->
        NaturalContactEditor(request, state.ledger.entries, onDismiss = { editor = null }, onSaved = {
            editor = null
            choose(CenterFilter.NATURAL)
        })
    }
    val edit: (ScheduledTaskEntity) -> Unit = { editor = NaturalEditorRequest(it) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CenterFilter.entries.forEach { option ->
                FilterChip(filter == option, { choose(option) }, label = { Text(option.label) },
                    modifier = Modifier.testTag("proactive_filter_${option.name}"))
            }
        }
        LazyColumn(
            state = list, modifier = Modifier.fillMaxSize().testTag("proactive_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (all || filter == CenterFilter.NATURAL) item("natural_new") {
                AppTextButton(modifier = Modifier.testTag("natural_new"), onClick = {
                    editor = NaturalEditorRequest()
                }) { Text("授权自然消息") }
                if (!all && contacts.isEmpty()) {
                    Text("暂无自然消息授权。你可以指定一位助手，在选定的私聊里问候、鼓励或闲聊。",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (settings.followUpLimits.paused) item("paused") {
                Text("已统一暂停自动跟进，授权仍按原时间到期。", color = MaterialTheme.colorScheme.primary)
            }
            if (state.ledger.restricted) item("restricted") {
                Text("部分授权无效或所属记忆库不可用，已隐藏相关内容。", style = MaterialTheme.typography.bodySmall)
            }
            if (empty) item("empty") {
                if (all && state.ledger.restricted) {
                    AppTextButton(onClick = { nav.navigate(Screen.SettingScheduledTasks) }) { Text("检查授权") }
                } else {
                    Box(Modifier.fillParentMaxHeight(.72f), contentAlignment = Alignment.Center) {
                        CenterEmpty(filter.label.takeUnless { all }) {
                            if (all) nav.popBackStack() else choose(CenterFilter.ALL)
                        }
                    }
                }
            }
            if (pending.isNotEmpty()) {
                heading("待确认建议", pending.size)
                items(pending, key = { "suggestion:${it.draft.source.conversationId}:${it.replyId}" }) { suggestion ->
                    Column {
                        val owner = owners[suggestion.draft.source.assistantId.toString()] ?: return@Column
                        Text(owner.centerLabel(), style = MaterialTheme.typography.labelLarge)
                        PendingFollowUpCard(suggestion)
                    }
                }
            }
            tasks("自然消息授权", contacts, owners, vm, edit)
            tasks("今天的跟进", today, owners, vm, edit)
            if (received.isNotEmpty()) {
                heading("主动发来", received.size)
                item("summary") {
                    Text("最近 100 条成功记录 · 本机中心未读 ${state.unread.size} · 点按记录标为已读",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(received, key = { "run:${it.run.id}" }) { notice ->
                    CenterNoticeRow(notice, notice.run.id !in state.read) {
                        state.mark(listOf(notice.run.id))
                    }
                }
            }
            tasks("活跃策略", active, owners, vm, edit)
            tasks("其他待跟进", future, owners, vm, edit)
            tasks("暂停、跳过与历史", history, owners, vm, edit)
            if (!empty) item("total") {
                Text("${pending.size} 条建议 · ${received.size} 条发来记录 · " +
                    "${today.size + active.size + future.size + history.size} 项跟进",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun LazyListScope.heading(title: String, count: Int) {
    item("header:$title") {
        Text("$title · $count", Modifier.padding(top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}

internal fun Assistant.centerLabel() = name.ifBlank { "助手 · ${id.toString().take(8)}" }

private fun LazyListScope.tasks(
    title: String, rows: List<CenterTask>, owners: Map<String, Assistant>, vm: ScheduledTasksVM,
    edit: (ScheduledTaskEntity) -> Unit,
) {
    if (rows.isEmpty()) return
    heading(title, rows.size)
    items(rows, key = { "task:${it.entry.task.id}" }) { row ->
        val task = row.entry.task
        val natural = row.entry.binding?.natural
        val adjustable = natural != null &&
            app.androidrik.rikkahub.data.scheduled.followUpStatus(task) != FollowUpStatus.RUNNING
        val owner = owners[task.assistantId] ?: return@items
        OutlinedCard(Modifier.fillMaxWidth().testTag("proactive_task_${task.id}")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(owner.centerLabel(), style = MaterialTheme.typography.labelLarge)
                Text(task.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                val time = formatDateTime(task.nextRunAt)
                Text(if (row.expired) "已过期 · 原定 $time" else time, style = MaterialTheme.typography.bodySmall)
                FollowUpTaskActions(row.entry, vm)
                if (adjustable) {
                    AppTextButton(modifier = Modifier.testTag("natural_adjust_${task.id}"),
                        onClick = { edit(task) }) { Text("调整并重新授权") }
                }
            }
        }
    }
}
