package app.androidrik.rikkahub.ui.pages.setting.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField

private data class Choice(
    val id: String,
    val title: String,
    val detail: String,
    val state: ToggleableState,
)

@Composable
private fun choices(data: SharedMemoryCatalog, target: SharingTarget): List<Choice> = when (target) {
    is SharingTarget.Members -> data.assistants.values.map { person ->
        Choice(person.id, assistantLabel(data, person.id), "", ToggleableState(person.id in target.library.members))
    }
    is SharingTarget.Entries -> data.entries.values.filter { it.eligible }.map { entry ->
        val current = target.library.grants[entry.id]
        val state = if (current == null) ToggleableState.Off else if (current == entry.revision) ToggleableState.On
            else ToggleableState.Indeterminate
        Choice(entry.id.toString(), assistantLabel(data, entry.sourceId) + " · #" + entry.publicId,
            listOf(entry.description, entry.content, entry.aliases.joinToString()).filter { it.isNotBlank() }.joinToString("\n"), state)
    }
    is SharingTarget.Memberships -> data.libraries.map { library ->
        val approved = data.validIds(library).size
        Choice(library.id, library.name, stringResource(R.string.shared_memory_stats,
            library.members.size, approved, library.grants.size - approved), ToggleableState(target.assistantId in library.members))
    }
    is SharingTarget.Grants -> data.libraries.map { library ->
        val state = when {
            target.entries.all { data.isApproved(library, it) } -> ToggleableState.On
            target.entries.none { it.id in library.grants } -> ToggleableState.Off
            else -> ToggleableState.Indeterminate
        }
        Choice(library.id, library.name, memberNames(data, library), state)
    }
}

@Composable
internal fun SharingPicker(
    data: SharedMemoryCatalog,
    target: SharingTarget,
    onDismiss: () -> Unit,
    onReview: (SharingChange) -> Unit,
) {
    SharingPickerBody(choices(data, target), target, onDismiss) { edits ->
        onReview(data.change(target, edits))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharingPickerBody(
    options: List<Choice>,
    target: SharingTarget,
    onDismiss: () -> Unit,
    onReview: (Map<String, Boolean>) -> Unit,
) {
    val search = rememberTextFieldState()
    var edits by remember(target) { mutableStateOf(emptyMap<String, Boolean>()) }
    val query = search.text.toString().trim()
    val visible = remember(options, query) {
        if (query.isEmpty()) options else options.filter { it.title.contains(query, true) || it.detail.contains(query, true) }
    }
    val mixed = remember(options) { options.any { it.state == ToggleableState.Indeterminate } }
    val title = when (target) {
        is SharingTarget.Members -> R.string.shared_memory_change_members
        is SharingTarget.Entries -> R.string.shared_memory_change_entries
        else -> R.string.shared_memory_select_libs
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
            AppTextField(
                state = search,
                modifier = Modifier.fillMaxWidth().testTag("share_search"),
                label = { Text(stringResource(R.string.shared_memory_search)) },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (mixed) item("mixed", "hint") {
                    Hint(stringResource(R.string.shared_memory_mixed))
                }
                if (target is SharingTarget.Entries && visible.isNotEmpty()) item("select_all", "actions") {
                    FlowRow {
                        AppTextButton(onClick = {
                            edits = edits.toMutableMap().apply {
                                visible.forEach { if (it.state == ToggleableState.On) remove(it.id) else put(it.id, true) }
                            }
                        }) {
                            Text(stringResource(R.string.shared_memory_select_all))
                        }
                        AppTextButton(onClick = { edits = emptyMap() }, enabled = edits.isNotEmpty()) {
                            Text(stringResource(R.string.shared_memory_reset))
                        }
                    }
                }
                if (visible.isEmpty()) item("empty", "hint") { Hint(stringResource(R.string.shared_memory_empty_search)) }
                items(visible, key = { it.id }, contentType = { "choice" }) { option ->
                    PickerChoice(option, edit = { edits[option.id] }) { checked ->
                        edits = if (checked == null) edits - option.id else edits + (option.id to checked)
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                AppTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                AppButton(onClick = { onReview(edits) }, enabled = edits.isNotEmpty(),
                    modifier = Modifier.testTag("share_review")) { Text(stringResource(R.string.shared_memory_preview)) }
            }
        }
    }
}

@Composable
private fun PickerChoice(option: Choice, edit: () -> Boolean?, change: (Boolean?) -> Unit) {
    val state = edit()?.let { ToggleableState(it) } ?: option.state
    ChoiceRow(option.title, option.detail, state, modifier = Modifier.testTag("share_choice_${option.id}")) {
        val next = when (state) {
            ToggleableState.Indeterminate -> true
            ToggleableState.On -> false
            ToggleableState.Off -> if (option.state == ToggleableState.Indeterminate) null else true
        }
        change(next?.takeUnless { ToggleableState(it) == option.state })
    }
}

@Composable
internal fun ChoiceRow(
    title: String,
    detail: String,
    state: ToggleableState,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().triStateToggleable(state = state, role = Role.Checkbox, onClick = onToggle)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TriStateCheckbox(state = state, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (detail.isNotBlank()) Hint(detail)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharingReview(
    change: SharingChange,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val data = change.after
    val deleted = change.libraries.firstOrNull { it.second == null }?.first
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(if (deleted == null) R.string.shared_memory_preview else R.string.shared_memory_delete),
                style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (deleted != null) item("deleted", "delete_hint") {
                    Text(stringResource(R.string.shared_memory_delete_hint, deleted.name))
                }
                item("visibility", "hint") { Hint(stringResource(R.string.shared_memory_visibility)) }
                change.libraries.forEach { (old, next) ->
                    if (next == null) return@forEach
                    val approved = next.grants.filter { (id, revision) -> old.grants[id] != revision }.keys
                    val removed = old.grants.keys - next.grants.keys
                    item("library_${next.id}", "library") {
                        HorizontalDivider()
                        Text(next.name, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.shared_memory_after) + " · " + memberNames(data, next))
                        if (old.members != next.members) Hint(stringResource(R.string.shared_memory_intro))
                        if (approved.isNotEmpty() || removed.isNotEmpty()) {
                            Hint(stringResource(R.string.shared_memory_changes, approved.size, removed.size))
                        }
                    }
                    items((approved + removed).toList(), key = { "grant_${next.id}_$it" }, contentType = { "entry" }) { id ->
                        val entry = data.entries.getValue(id)
                        val indicator = if (id in approved) "+" else "−"
                        Hint("$indicator " + assistantLabel(data, entry.sourceId) + " · #" + entry.publicId)
                        EntryText(entry)
                    }
                }
                change.affected.forEach { diff ->
                    item("member_${diff.assistantId}", "member") {
                        HorizontalDivider()
                        Text(assistantLabel(data, diff.assistantId), style = MaterialTheme.typography.titleMedium)
                    }
                    listOf(
                        R.string.shared_memory_added to diff.gained,
                        R.string.shared_memory_lost to diff.lost,
                        R.string.shared_memory_retained to diff.retained,
                    ).filter { it.second.isNotEmpty() }.forEach { (label, ids) ->
                        item("group_${diff.assistantId}_$label", "group") {
                            Text(stringResource(label, ids.size), color = MaterialTheme.colorScheme.primary)
                        }
                        items(ids.toList(), key = { "item_${diff.assistantId}_${label}_$it" }, contentType = { "entry" }) { id ->
                            val entry = data.entries.getValue(id)
                            Hint(assistantLabel(data, entry.sourceId) + " · #" + entry.publicId)
                            EntryText(entry)
                        }
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                AppTextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                AppButton(onClick = onConfirm, enabled = !busy, modifier = Modifier.testTag("share_confirm")) {
                    Text(stringResource(if (deleted == null) R.string.shared_memory_confirm else R.string.delete))
                }
            }
        }
    }
}
