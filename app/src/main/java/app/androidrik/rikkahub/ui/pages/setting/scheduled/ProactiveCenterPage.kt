package app.androidrik.rikkahub.ui.pages.setting.scheduled

import android.content.Context
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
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

private enum class CenterFilter(@StringRes val labelRes: Int) {
    ALL(R.string.proactive_center_filter_all),
    TODAY(R.string.proactive_center_filter_today),
    PENDING(R.string.proactive_center_filter_pending),
    RECEIVED(R.string.proactive_center_filter_received),
    NATURAL(R.string.proactive_center_filter_natural),
    ACTIVE(R.string.proactive_center_filter_active),
    HISTORY(R.string.proactive_center_filter_history),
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
                title = {
                    Text(
                        stringResource(R.string.proactive_center_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    AppTextButton(
                        enabled = !state?.unread.isNullOrEmpty(),
                        modifier = Modifier.testTag("proactive_read_all"),
                        onClick = { state?.mark() },
                    ) { Text(stringResource(R.string.proactive_center_read_all)) }
                    IconButton(onClick = { nav.navigate(Screen.SettingScheduledTasks) }) {
                        Icon(Lucide.CalendarClock, stringResource(R.string.proactive_center_manage_scheduled))
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
            when {
                result?.isFailure == true -> AppTextButton(onClick = { retry++ }) {
                    Text(stringResource(R.string.proactive_center_load_failed_retry))
                }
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
                FilterChip(filter == option, { choose(option) }, label = { Text(stringResource(option.labelRes)) },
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
                }) { Text(stringResource(R.string.natural_contact_title_new)) }
                if (!all && contacts.isEmpty()) {
                    Text(
                        stringResource(R.string.proactive_center_natural_empty),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (settings.followUpLimits.paused) item("paused") {
                Text(
                    stringResource(R.string.proactive_center_paused_banner),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (state.ledger.restricted) item("restricted") {
                Text(
                    stringResource(R.string.proactive_center_restricted_banner),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (empty) item("empty") {
                if (all && state.ledger.restricted) {
                    AppTextButton(onClick = { nav.navigate(Screen.SettingScheduledTasks) }) {
                        Text(stringResource(R.string.proactive_center_check_grants))
                    }
                } else {
                    Box(Modifier.fillParentMaxHeight(.72f), contentAlignment = Alignment.Center) {
                        CenterEmpty(if (all) null else stringResource(filter.labelRes)) {
                            if (all) nav.popBackStack() else choose(CenterFilter.ALL)
                        }
                    }
                }
            }
            if (pending.isNotEmpty()) {
                heading(R.string.proactive_center_section_pending, pending.size)
                items(pending, key = { "suggestion:${it.draft.source.conversationId}:${it.replyId}" }) { suggestion ->
                    Column {
                        val owner = owners[suggestion.draft.source.assistantId.toString()] ?: return@Column
                        Text(owner.centerLabel(), style = MaterialTheme.typography.labelLarge)
                        PendingFollowUpCard(suggestion)
                    }
                }
            }
            tasks(R.string.proactive_center_section_natural, contacts, owners, vm, edit)
            tasks(R.string.proactive_center_section_today, today, owners, vm, edit)
            if (received.isNotEmpty()) {
                heading(R.string.proactive_center_filter_received, received.size)
                item("summary") {
                    Text(
                        stringResource(R.string.proactive_center_received_summary, state.unread.size),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(received, key = { "run:${it.run.id}" }) { notice ->
                    CenterNoticeRow(notice, notice.run.id !in state.read) {
                        state.mark(listOf(notice.run.id))
                    }
                }
            }
            tasks(R.string.proactive_center_filter_active, active, owners, vm, edit)
            tasks(R.string.proactive_center_section_future, future, owners, vm, edit)
            tasks(R.string.proactive_center_section_history, history, owners, vm, edit)
            if (!empty) item("total") {
                Text(
                    stringResource(
                        R.string.proactive_center_total_summary,
                        pending.size,
                        received.size,
                        today.size + active.size + future.size + history.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun LazyListScope.heading(@StringRes titleRes: Int, count: Int) {
    item("header:$titleRes") {
        Text(
            "${stringResource(titleRes)} · $count",
            Modifier.padding(top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

internal fun Assistant.centerLabel(context: Context): String =
    name.ifBlank { context.getString(R.string.proactive_center_assistant_fallback, id.toString().take(8)) }

@Composable
internal fun Assistant.centerLabel(): String =
    name.ifBlank { stringResource(R.string.proactive_center_assistant_fallback, id.toString().take(8)) }

private fun LazyListScope.tasks(
    @StringRes titleRes: Int, rows: List<CenterTask>, owners: Map<String, Assistant>, vm: ScheduledTasksVM,
    edit: (ScheduledTaskEntity) -> Unit,
) {
    if (rows.isEmpty()) return
    heading(titleRes, rows.size)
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
                Text(
                    if (row.expired) stringResource(R.string.proactive_center_expired_scheduled, time) else time,
                    style = MaterialTheme.typography.bodySmall,
                )
                FollowUpTaskActions(row.entry, vm)
                if (adjustable) {
                    AppTextButton(modifier = Modifier.testTag("natural_adjust_${task.id}"),
                        onClick = { edit(task) }) {
                        Text(stringResource(R.string.follow_up_adjust_reauthorize))
                    }
                }
            }
        }
    }
}
