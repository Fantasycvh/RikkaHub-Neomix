package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.ai.tools.GroupMemoryChange
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupMemorySheet(
    conversation: Conversation, onDismiss: () -> Unit,
    onChange: suspend (GroupMemoryChange) -> Unit, onRestore: suspend (Uuid, Long?) -> Unit,
) {
    val bank = requireNotNull(conversation.groupChat).memory
    val query = rememberTextFieldState()
    var history by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var editingJson by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = remember(editingJson) { editingJson?.let { JsonInstant.decodeFromString<GroupMemoryEntry>(it) } }
    var deleting by remember { mutableStateOf<GroupMemoryEntry?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun change(action: suspend () -> Unit) {
        saving = true; error = null
        scope.launch {
            try { action(); creating = false; editingJson = null; deleting = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: context.getString(R.string.grp_mem_action_failed) }
            finally { saving = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp)
            .testTag("group_memory_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.grp_mem_title, bank.entries.size, GROUP_MEMORY_MAX_ENTRIES), style = MaterialTheme.typography.titleLarge)
            Text(
                if (bank.enabled && !conversation.memoryDisabled) stringResource(R.string.grp_mem_enabled_note)
                else stringResource(R.string.grp_mem_disabled_note),
                style = MaterialTheme.typography.bodySmall,
            )
            if (creating || editing != null) key(editing?.id ?: "new-group-memory") {
                GroupMemoryEditor(editing, conversation.groupPublicSources(), saving,
                    onCancel = { creating = false; editingJson = null; error = null },
                    onSave = { mutation -> change { onChange(mutation) } })
            } else {
                OutlinedTextField(state = query, label = { Text(stringResource(R.string.grp_mem_search)) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !history, onClick = { history = false }, label = { Text(stringResource(R.string.grp_mem_tab_memory)) })
                    FilterChip(selected = history, onClick = { history = true }, label = { Text(stringResource(R.string.grp_mem_tab_history)) }, modifier = Modifier.testTag("group_memory_history"))
                    TextButton(enabled = !saving && bank.entries.size < GROUP_MEMORY_MAX_ENTRIES,
                        modifier = Modifier.testTag("group_memory_add"), onClick = { creating = true; error = null }) { Text(stringResource(R.string.grp_mem_add)) }
                }
                if (!history) {
                    val visible = bank.entries.filter { it.content.contains(query.text.toString(), ignoreCase = true) }
                    if (visible.isEmpty()) Text(stringResource(R.string.grp_mem_empty))
                    visible.sortedByDescending { it.updatedAt }.forEach { entry -> key(entry.id) {
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(entry.content, maxLines = 5)
                            Text(if (entry.manuallyEdited) stringResource(R.string.grp_mem_manual) else stringResource(R.string.grp_mem_from_quote), style = MaterialTheme.typography.labelSmall)
                            entry.sources.forEach {
                                Text(stringResource(R.string.grp_mem_source, it.speakerName, it.quote), maxLines = 3, style = MaterialTheme.typography.bodySmall)
                            }
                            Row {
                                TextButton(enabled = !saving, onClick = { editingJson = JsonInstant.encodeToString(entry); error = null },
                                    modifier = Modifier.testTag("group_memory_edit_${entry.id}")) { Text(stringResource(R.string.grp_ws_view_edit)) }
                                TextButton(enabled = !saving, onClick = { deleting = entry }) { Text(stringResource(R.string.common_delete)) }
                            }
                        } }
                    } }
                } else {
                    Text(stringResource(R.string.grp_mem_history_note), style = MaterialTheme.typography.bodySmall)
                    bank.history.asReversed().filter { (it.before?.content.orEmpty() + it.after?.content.orEmpty()).contains(query.text.toString(), ignoreCase = true) }.forEach { event ->
                        val target = event.before ?: event.after
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                            Text(
                            stringResource(
                                R.string.grp_mem_source_action_meta,
                                event.actorName,
                                when (event.action) {
                                    "CREATE" -> stringResource(R.string.grp_mem_action_create)
                                    "EDIT" -> stringResource(R.string.grp_mem_action_edit)
                                    "DELETE" -> stringResource(R.string.grp_mem_action_delete)
                                    else -> stringResource(R.string.grp_mem_action_restore)
                                },
                            )
                        )
                            Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.at)), style = MaterialTheme.typography.labelSmall)
                            Text(target?.content.orEmpty(), maxLines = 4)
                            TextButton(enabled = !saving && target != null, onClick = {
                                change { onRestore(event.id, bank.entries.find { it.id == target?.id }?.revision) }
                            }) { Text(stringResource(R.string.grp_mem_restore)) }
                        } }
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    deleting?.let { entry -> AlertDialog(onDismissRequest = { if (!saving) deleting = null },
        title = { Text(stringResource(R.string.grp_mem_delete_confirm)) }, text = { Text(entry.content.take(300)) },
        confirmButton = { TextButton(enabled = !saving, onClick = {
            change { onChange(GroupMemoryChange(entry.id, expectedRevision = entry.revision)) }
        }) { Text(stringResource(R.string.common_delete)) } }, dismissButton = { TextButton(enabled = !saving, onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } }) }
}

@Composable
private fun GroupMemoryEditor(
    entry: GroupMemoryEntry?, currentSources: List<GroupMemorySource>, saving: Boolean,
    onCancel: () -> Unit, onSave: (GroupMemoryChange) -> Unit,
) {
    val text = rememberTextFieldState(entry?.content.orEmpty())
    var sourceIds by rememberSaveable { mutableStateOf(entry?.sources?.map { it.messageId.toString() }.orEmpty()) }
    val sources = (currentSources + entry?.sources.orEmpty()).distinctBy { it.messageId }
    OutlinedTextField(state = text, label = { Text(stringResource(R.string.grp_mem_content_label)) }, enabled = !saving,
        modifier = Modifier.fillMaxWidth().testTag("group_memory_content"),
        supportingText = { Text(stringResource(R.string.grp_mem_content_counter, text.text.length, GROUP_MEMORY_MAX_CONTENT)) })
    Text(stringResource(R.string.grp_mem_sources_label), style = MaterialTheme.typography.titleSmall)
    sources.forEach { source ->
        val raw = source.messageId.toString()
        Row(Modifier.fillMaxWidth()) {
            Checkbox(checked = raw in sourceIds, enabled = !saving && (sourceIds.size < 8 || raw in sourceIds),
                modifier = Modifier.testTag("group_memory_source_$raw"), onCheckedChange = { checked ->
                    sourceIds = if (checked) sourceIds + raw else sourceIds - raw
                })
            Column(Modifier.weight(1f)) {
                Text("${source.speakerName}：${source.quote}", maxLines = 4)
                if (entry == null) TextButton(enabled = !saving && (sourceIds.size < 8 || raw in sourceIds), onClick = {
                    val quote = "${source.speakerName}：${source.quote}"
                    if (text.text.toString() != quote) text.setTextAndPlaceCursorAtEnd(quote)
                    if (raw !in sourceIds) sourceIds = sourceIds + raw
                }) { Text(stringResource(R.string.grp_mem_use_quote)) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !saving, onClick = onCancel) { Text(stringResource(R.string.grp_ws_back_to_list)) }
        Button(enabled = !saving && text.text.isNotBlank() && text.text.length <= GROUP_MEMORY_MAX_CONTENT,
            modifier = Modifier.testTag("group_memory_save"), onClick = {
                onSave(GroupMemoryChange(entry?.id, text.text.toString(), entry?.revision, sourceIds.map { Uuid.parse(it) }))
            }) { Text(if (saving) stringResource(R.string.grp_mem_saving) else stringResource(R.string.grp_mem_save)) }
    }
}
