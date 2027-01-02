package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.scheduled.*
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpPolicyEditor
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpPolicyFields
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpTimeControls
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Full-screen on mobile: the topic and policy controls must stay mounted while the IME moves. */
@Composable
internal fun NaturalContactEditor(
    request: NaturalEditorRequest, entries: List<FollowUpTaskEntry>, onDismiss: () -> Unit, onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scheduler = koinInject<NaturalContactScheduler>()
    val settings = LocalSettings.current
    val owners = settings.assistants.filter { it.canReceiveNaturalContact() }
    val original = request.original
    var ownerId by remember(request) { mutableStateOf(original?.assistantId?.let { Uuid.parseOrNull(it) }) }
    val owner = owners.firstOrNull { it.id == ownerId }
    var saving by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize().testTag("natural_editor")) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(
                            if (original == null) R.string.natural_contact_title_new
                            else R.string.natural_contact_title_edit,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    AppTextButton(onClick = onDismiss, enabled = !saving,
                        modifier = Modifier.testTag("natural_close")) {
                        Text(stringResource(R.string.cancel))
                    }
                }
                HorizontalDivider()
                when {
                    settings.pureRequestEnabled -> Unavailable(
                        stringResource(R.string.natural_contact_unavailable_pure_request)
                    )
                    owners.isEmpty() -> Unavailable(
                        stringResource(R.string.natural_contact_unavailable_no_owners)
                    )
                    owner == null && original != null -> Unavailable(
                        stringResource(R.string.natural_contact_unavailable_owner_gone)
                    )
                    owner == null -> key("assistants") {
                        ContactSelection(
                            owners,
                            stringResource(R.string.natural_contact_select_assistant_title),
                            stringResource(R.string.natural_contact_select_assistant_note),
                            "natural_owner",
                            { it.id },
                            { it.centerLabel(context) },
                        ) { ownerId = it.id }
                    }
                    else -> key(owner.id) {
                        ChooseChat(owner, original, entries, scheduler, saving, onSaving = { saving = it },
                            onReset = { ownerId = null }, onSaved = onSaved)
                    }
                }
            }
        }
    }
}

@Composable
private fun Unavailable(text: String) {
    Text(text, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun <T> ContactSelection(
    rows: List<T>, title: String, note: String, tag: String, id: (T) -> Uuid, label: (T) -> String, select: (T) -> Unit,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val matching = rows.filter { label(it).contains(query, ignoreCase = true) || id(it).toString().contains(query) }
    var count by remember(query) { mutableIntStateOf(20) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(note, style = MaterialTheme.typography.bodySmall)
        if (rows.size > 6 || query.isNotEmpty()) {
            OutlinedTextField(
                state = search,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.natural_contact_search_label)) },
            )
        }
        if (matching.isEmpty()) Text(stringResource(R.string.natural_contact_no_options))
        matching.take(count).forEach { row ->
            OutlinedCard(onClick = { select(row) },
                modifier = Modifier.fillMaxWidth().testTag("${tag}_${id(row)}")) {
                Column(Modifier.padding(14.dp)) {
                    Text(label(row), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text("ID · ${id(row).toString().take(8)}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (matching.size > count) AppTextButton(onClick = { count += 20 }) {
            Text(stringResource(R.string.natural_contact_show_more))
        }
    }
}

@Composable
private fun ChooseChat(
    owner: Assistant, original: ScheduledTaskEntity?, entries: List<FollowUpTaskEntry>,
    scheduler: NaturalContactScheduler, saving: Boolean, onSaving: (Boolean) -> Unit,
    onReset: () -> Unit, onSaved: () -> Unit,
) {
    var chats by remember { mutableStateOf<List<Conversation>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(original?.conversationId?.let { Uuid.parseOrNull(it) }) }
    var expected by remember { mutableStateOf(original) }
    LaunchedEffect(owner.id) {
        try {
            chats = scheduler.conversations(owner.id).filter { it.isNaturalTarget(owner.id) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (original == null) {
        AppTextButton(onClick = onReset, enabled = !saving) {
            Text(stringResource(R.string.natural_contact_change_target))
        }
    }
    val options = chats
    val recipient = options?.firstOrNull { it.id == selected }
    val untitledChat = stringResource(R.string.natural_contact_untitled_chat)
    when {
        failed -> Unavailable(stringResource(R.string.natural_contact_load_chats_failed))
        options == null -> CircularProgressIndicator(Modifier.padding(20.dp))
        options.isEmpty() -> Unavailable(stringResource(R.string.natural_contact_no_chats, owner.centerLabel()))
        selected == null && original == null -> ContactSelection(
            options,
            stringResource(R.string.natural_contact_select_chat_title, owner.centerLabel()),
            stringResource(R.string.natural_contact_select_chat_note),
            "natural_chat",
            { it.id },
            { it.title.ifBlank { untitledChat } },
        ) { chat ->
            expected = entries.existingContact(owner.id, chat.id)
            selected = chat.id
        }
        recipient == null -> Unavailable(stringResource(R.string.natural_contact_chat_invalid))
        !saving && expected != entries.existingContact(owner.id, recipient.id) ->
            Unavailable(stringResource(R.string.natural_contact_grant_changed))
        expected?.let { followUpStatus(it) } == FollowUpStatus.RUNNING ->
            Unavailable(stringResource(R.string.natural_contact_running))
        else -> ContactForm(owner, recipient, expected, scheduler, saving, onSaving, onSaved)
    }
}

@Composable
private fun ContactForm(
    owner: Assistant, recipient: Conversation, expected: ScheduledTaskEntity?,
    scheduler: NaturalContactScheduler, saving: Boolean, onSaving: (Boolean) -> Unit, onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val binding = remember(expected) { expected?.memoryFollowUp() }
    val previous = binding?.natural
    val topic = rememberTextFieldState(previous?.topic.orEmpty())
    var style by remember { mutableStateOf(previous?.style ?: NaturalStyle.GREETING) }
    var at by remember {
        mutableLongStateOf(expected?.nextRunAt?.takeIf { it > System.currentTimeMillis() } ?: defaultContactTime())
    }
    var start by remember { mutableIntStateOf(binding?.startHour ?: 9) }
    var end by remember { mutableIntStateOf(binding?.endHour ?: 21) }
    val editor = remember { FollowUpPolicyEditor(expected, binding) }
    var preview by remember { mutableStateOf<ContactPreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val review = preview
    key(review != null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(
                    if (review == null) R.string.natural_contact_form_title
                    else R.string.natural_contact_review_title,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text("${owner.centerLabel()} · ${owner.id.toString().take(8)}")
            Text(
                stringResource(
                    R.string.natural_contact_chat_line,
                    recipient.title.ifBlank { stringResource(R.string.natural_contact_untitled_chat) },
                    recipient.id.toString().take(8),
                )
            )
            if (previous != null) {
                Text(
                    stringResource(
                        R.string.natural_contact_previous_grant_warning,
                        previous.style.label(),
                        previous.topic,
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                stringResource(R.string.natural_contact_privacy_note),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (review == null) {
                OutlinedTextField(
                    state = topic,
                    modifier = Modifier.fillMaxWidth().testTag("natural_topic"),
                    label = { Text(stringResource(R.string.natural_contact_topic_label)) },
                    placeholder = { Text(stringResource(R.string.natural_contact_topic_placeholder)) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NaturalStyle.entries.forEach { option ->
                        FilterChip(style == option, { style = option }, label = { Text(option.label()) },
                            modifier = Modifier.testTag("natural_style_${option.name}"))
                    }
                }
                Text(stringResource(R.string.natural_contact_first_time_label))
                FollowUpTimeControls(at, !saving, { at = it }, start, end) { a, b -> start = a; end = b }
                FollowUpPolicyFields(editor, at, !saving)
            } else {
                ContactSummary(review)
            }
            Text(
                stringResource(R.string.natural_contact_delivery_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (review == null) {
                Button(modifier = Modifier.testTag("natural_review"), onClick = {
                    val plan = editor.plan(at)
                    val value = topic.text.toString().trim()
                    error = contactError(value, at, start, end, plan, System.currentTimeMillis())
                        ?.let { context.getString(it) }
                    if (error == null) {
                        preview = ContactPreview(NaturalContact(value, style), at, start, end, requireNotNull(plan))
                    }
                }) { Text(stringResource(R.string.natural_contact_review_btn)) }
            } else {
                val replace = expected != null
                Button(enabled = !saving,
                    modifier = Modifier.testTag(if (replace) "natural_replace" else "natural_confirm"),
                    onClick = {
                        onSaving(true)
                        error = null
                        scope.launch {
                            try {
                                scheduler.schedule(owner.id, recipient.id, review.contact, review.at,
                                    review.startHour, review.endHour, review.plan.policy,
                                    review.plan.expiresAt, expected)
                                toaster.show(context.getString(R.string.natural_contact_saved_toast))
                                onSaved()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                error = e.message ?: context.getString(R.string.natural_contact_save_failed)
                            } finally { onSaving(false) }
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            if (replace) R.string.natural_contact_confirm_replace
                            else R.string.natural_contact_confirm_send,
                        )
                    )
                }
                AppTextButton(enabled = !saving, onClick = { preview = null; error = null }) {
                    Text(stringResource(R.string.follow_up_policy_back_to_edit))
                }
            }
        }
    }
}

@Composable
private fun ContactSummary(review: ContactPreview) {
    val policy = review.plan.policy
    Text("${review.contact.style.label()} · ${review.contact.topic}")
    Text(stringResource(R.string.natural_contact_summary_first, formatDateTime(review.at)))
    Text(
        stringResource(
            if (review.startHour > review.endHour) R.string.natural_contact_summary_window_next_day
            else R.string.natural_contact_summary_window_same_day,
            review.startHour,
            review.endHour,
        )
    )
    Text(
        if (policy == null) {
            stringResource(R.string.natural_contact_summary_once)
        } else {
            stringResource(R.string.natural_contact_summary_recurring, policy.maxAttempts, policy.intervalHours)
        }
    )
    Text(stringResource(R.string.natural_contact_summary_expires, formatDateTime(review.expiresAt)))
}
