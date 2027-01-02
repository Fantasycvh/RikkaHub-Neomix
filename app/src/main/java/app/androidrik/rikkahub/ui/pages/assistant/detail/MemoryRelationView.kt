package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalToaster
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.data.ai.RelationProposalClient
import app.androidrik.rikkahub.data.ai.proposalTarget
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType

@get:StringRes
internal val MemoryRelationType.labelRes: Int
    get() = when (this) {
        MemoryRelationType.RELATED -> R.string.memory_relation_type_related
        MemoryRelationType.BELONGS_TO -> R.string.memory_relation_type_belongs_to
        MemoryRelationType.DEPENDS_ON -> R.string.memory_relation_type_depends_on
        MemoryRelationType.FOLLOW_UP -> R.string.memory_relation_type_follow_up
        MemoryRelationType.REPLACES -> R.string.memory_relation_type_replaces
        MemoryRelationType.CONTRADICTS -> R.string.memory_relation_type_contradicts
    }

@Composable
internal fun MemoryRelationType.label(): String = stringResource(labelRes)

private data class RelationDraft(val original: MemoryRelation?)

@Composable
internal fun MemoryRelationView(
    storeId: String,
    memories: List<AssistantMemory>,
    visible: List<AssistantMemory>,
    vm: AssistantDetailVM,
    modifier: Modifier = Modifier,
    proposalClient: RelationProposalClient? = null,
    onOpen: (AssistantMemory) -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val target = settings.proposalTarget(storeId)
    var suggesting by remember(storeId, target) { mutableStateOf(false) }
    val relations by remember(vm, storeId) { vm.relations.observe(storeId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val byId = remember(memories) { memories.associateBy { it.id } }
    val pages = remember(relations, byId, visible) {
        relationPages(relations, byId.keys, visible.map { it.id }.toSet())
    }
    var index by remember(visible.map { it.id }) { mutableIntStateOf(0) }
    val current = index.coerceAtMost(pages.lastIndex)
    val page = pages.getOrNull(current).orEmpty()
    var expanded by remember(page) { mutableStateOf(false) }
    var draft by remember { mutableStateOf<RelationDraft?>(null) }
    var deleting by remember { mutableStateOf<MemoryRelation?>(null) }
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    fun change(before: MemoryRelation?, after: MemoryRelation?) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                if (vm.relations.change(storeId, before, after)) {
                    draft = null
                    deleting = null
                    toaster.show(
                        context.getString(
                            if (after == null) R.string.memory_relation_deleted_toast
                            else R.string.memory_relation_saved_toast,
                        )
                    )
                } else toaster.show(context.getString(R.string.memory_relation_duplicate_or_changed))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toaster.show(context.getString(R.string.memory_relation_save_failed))
            } finally {
                saving = false
            }
        }
    }
    LazyColumn(
        modifier = modifier, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "actions") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(
                    onClick = { draft = RelationDraft(null) }, enabled = memories.size >= 2,
                    modifier = Modifier.testTag("memory_relation_add"),
                ) {
                    Icon(Lucide.Plus, null)
                    Text(stringResource(R.string.memory_relation_add))
                }
                AppTextButton(
                    onClick = { suggesting = true },
                    enabled = target != null && visible.count { !it.sharedReadOnly } >= 2,
                    modifier = Modifier.testTag("memory_proposal_open"),
                ) { Text(stringResource(R.string.memory_relation_model_suggest)) }
                if (page.isNotEmpty()) AppTextButton(onClick = { expanded = true }) {
                    Icon(Lucide.Maximize2, null)
                    Text(stringResource(R.string.memory_relation_expand))
                }
            }
            Text(
                when {
                    memories.size < 2 -> stringResource(R.string.memory_relation_need_two_memories)
                    relations.isEmpty() -> stringResource(R.string.memory_relation_empty)
                    page.isEmpty() -> stringResource(R.string.memory_relation_no_match)
                    else -> stringResource(R.string.memory_relation_links_count, pages.sumOf { it.size })
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (target == null) item(key = "proposal_scope") {
            Text(
                stringResource(R.string.memory_relation_proposal_scope_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (page.isNotEmpty()) item(key = "graph") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                MemoryRelationGraph(byId, page, expanded = false)
            }
            if (pages.size > 1) Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppTextButton(onClick = { index = current - 1 }, enabled = current > 0) {
                    Text(stringResource(R.string.memory_relation_prev_group))
                }
                Text("${current + 1} / ${pages.size}")
                AppTextButton(onClick = { index = current + 1 }, enabled = current < pages.lastIndex) {
                    Text(stringResource(R.string.memory_relation_next_group))
                }
            }
        }
        items(page, key = { "${it.fromId}:${it.type}:${it.toId}" }) { edge ->
            val start = byId.getValue(edge.fromId)
            val end = byId.getValue(edge.toId)
            Card(Modifier.fillMaxWidth(), shape = appSkinRoundedShape(16f)) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Endpoint(start) { onOpen(start) }
                        Text(
                            (if (edge.type.symmetric) "↕ " else "↓ ") + edge.type.label(),
                            Modifier.padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        )
                        Endpoint(end) { onOpen(end) }
                    }
                    IconButton(onClick = { draft = RelationDraft(edge) }) {
                        Icon(Lucide.Pencil, stringResource(R.string.memory_relation_edit))
                    }
                    IconButton(onClick = { deleting = edge }) {
                        Icon(Lucide.Trash2, stringResource(R.string.memory_relation_delete))
                    }
                }
            }
        }
    }
    if (expanded && page.isNotEmpty()) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            MemoryRelationGraph(byId, page, expanded = true, modifier = Modifier.padding(16.dp)) { expanded = false }
        }
    }
    if (suggesting && target != null) {
        RelationProposalSheet(storeId, target, visible, vm.relations, proposalClient) { suggesting = false }
    }
    draft?.let { edit ->
        RelationEditor(
            memories, byId, edit.original, visible.firstOrNull()?.id, saving,
            onDismiss = { draft = null }, onSave = { change(edit.original, it) },
        )
    }
    deleting?.let { edge ->
        AlertDialog(
            onDismissRequest = { if (!saving) deleting = null },
            title = { Text(stringResource(R.string.memory_relation_delete_confirm_title)) },
            text = { Text(stringResource(R.string.memory_relation_delete_confirm_desc)) },
            confirmButton = {
                AppTextButton(onClick = { change(edge, null) }, enabled = !saving) {
                    Text(stringResource(R.string.memory_relation_delete))
                }
            },
            dismissButton = {
                AppTextButton(onClick = { deleting = null }, enabled = !saving) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun Endpoint(memory: AssistantMemory, onOpen: () -> Unit) {
    Text(
        memory.relationTitle,
        Modifier.fillMaxWidth().clickable(
            onClickLabel = stringResource(R.string.memory_relation_view_memory),
            onClick = onOpen,
        )
            .heightIn(min = 48.dp).padding(8.dp),
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelationEditor(
    memories: List<AssistantMemory>,
    byId: Map<String, AssistantMemory>,
    original: MemoryRelation?,
    initial: String?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (MemoryRelation) -> Unit,
) {
    var from by remember { mutableStateOf(original?.fromId ?: initial) }
    var to by remember { mutableStateOf(original?.toId) }
    var type by remember { mutableStateOf(original?.type ?: MemoryRelationType.RELATED) }
    var picking by remember { mutableIntStateOf(0) }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        if (picking != 0) key(picking) {
            val search = rememberTextFieldState()
            val query = search.text.toString().trim()
            val exclude = if (picking == 1) to else from
            val matches = memories.filter {
                it.id != exclude && (it.content.contains(query, true) || it.description.contains(query, true))
            }
            Column(Modifier.fillMaxWidth().imePadding().padding(16.dp)) {
                AppTextButton(onClick = { picking = 0 }) {
                    Text(stringResource(R.string.memory_relation_back_to_edit))
                }
                AppTextField(
                    state = search, modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    placeholder = { Text(stringResource(R.string.memory_relation_search_memories)) },
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (matches.isEmpty()) item {
                        Text(stringResource(R.string.memory_relation_no_matching_memories))
                    }
                    items(matches, key = { it.id }) { entry ->
                        Endpoint(entry) {
                            if (picking == 1) from = entry.id else to = entry.id
                            picking = 0
                        }
                    }
                }
            }
        } else Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val selectMemoryLabel = stringResource(R.string.memory_relation_select_memory)
            Text(
                stringResource(if (original == null) R.string.memory_relation_add else R.string.memory_relation_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            AppTextButton(onClick = { picking = 1 }, enabled = !saving) {
                Text(
                    stringResource(
                        R.string.memory_relation_from_label,
                        byId[from]?.relationTitle ?: selectMemoryLabel,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemoryRelationType.entries.forEach { candidate ->
                    FilterChip(
                        selected = type == candidate, onClick = { type = candidate }, enabled = !saving,
                        label = { Text(candidate.label()) },
                    )
                }
            }
            AppTextButton(onClick = { picking = 2 }, enabled = !saving) {
                Text(
                    stringResource(
                        R.string.memory_relation_to_label,
                        byId[to]?.relationTitle ?: selectMemoryLabel,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val a = byId[from]
            val b = byId[to]
            val result = if (a != null && b != null && a.id != b.id) MemoryRelation(a.id, b.id, type) else null
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!type.symmetric) AppTextButton(onClick = {
                    val previous = from
                    from = to
                    to = previous
                }, enabled = !saving) { Text(stringResource(R.string.memory_relation_swap_direction)) }
                AppTextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) }
                AppButton(
                    onClick = { result?.let(onSave) }, modifier = Modifier.testTag("memory_relation_save"),
                    enabled = !saving && result != null && result.canonical() != original?.canonical(),
                ) { Text(stringResource(R.string.memory_relation_save)) }
            }
        }
    }
}
