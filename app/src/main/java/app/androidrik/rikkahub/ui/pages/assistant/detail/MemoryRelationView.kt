package app.androidrik.rikkahub.ui.pages.assistant.detail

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

internal val MemoryRelationType.label: String
    get() = when (this) {
        MemoryRelationType.RELATED -> "相关"
        MemoryRelationType.BELONGS_TO -> "属于"
        MemoryRelationType.DEPENDS_ON -> "依赖"
        MemoryRelationType.FOLLOW_UP -> "是其后续事项"
        MemoryRelationType.REPLACES -> "替代或更新"
        MemoryRelationType.CONTRADICTS -> "相互矛盾"
    }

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
                    toaster.show(if (after == null) "已删除关系" else "已保存关系")
                } else toaster.show("关系重复或条目已变化，请重新选择")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toaster.show("无法保存关系，请稍后再试")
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
                    Text("添加关系")
                }
                AppTextButton(
                    onClick = { suggesting = true },
                    enabled = target != null && visible.count { !it.sharedReadOnly } >= 2,
                    modifier = Modifier.testTag("memory_proposal_open"),
                ) { Text("模型建议") }
                if (page.isNotEmpty()) AppTextButton(onClick = { expanded = true }) {
                    Icon(Lucide.Maximize2, null)
                    Text("放大查看")
                }
            }
            Text(
                when {
                    memories.size < 2 -> "先添加两条记忆，再建立关系。"
                    relations.isEmpty() -> "暂无关系。"
                    page.isEmpty() -> "当前筛选没有匹配的关系。"
                    else -> "${pages.sumOf { it.size }} 条关联"
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (target == null) item(key = "proposal_scope") {
            Text("模型建议仅支持启用条目记忆的私有库，需要可用的聊天模型。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (page.isNotEmpty()) item(key = "graph") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                MemoryRelationGraph(byId, page, expanded = false)
            }
            if (pages.size > 1) Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppTextButton(onClick = { index = current - 1 }, enabled = current > 0) { Text("上一组") }
                Text("${current + 1} / ${pages.size}")
                AppTextButton(onClick = { index = current + 1 }, enabled = current < pages.lastIndex) {
                    Text("下一组")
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
                            (if (edge.type.symmetric) "↕ " else "↓ ") + edge.type.label,
                            Modifier.padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        )
                        Endpoint(end) { onOpen(end) }
                    }
                    IconButton(onClick = { draft = RelationDraft(edge) }) { Icon(Lucide.Pencil, "编辑关系") }
                    IconButton(onClick = { deleting = edge }) { Icon(Lucide.Trash2, "删除关系") }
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
            title = { Text("删除这条关系？") },
            text = { Text("只会移除两条记忆间的联系，不会删除记忆。") },
            confirmButton = {
                AppTextButton(onClick = { change(edge, null) }, enabled = !saving) { Text("删除关系") }
            },
            dismissButton = { AppTextButton(onClick = { deleting = null }, enabled = !saving) { Text("取消") } },
        )
    }
}

@Composable
private fun Endpoint(memory: AssistantMemory, onOpen: () -> Unit) {
    Text(
        memory.relationTitle,
        Modifier.fillMaxWidth().clickable(onClickLabel = "查看记忆", onClick = onOpen)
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
                AppTextButton(onClick = { picking = 0 }) { Text("返回编辑") }
                AppTextField(
                    state = search, modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine, placeholder = { Text("搜索记忆") },
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (matches.isEmpty()) item { Text("没有匹配的记忆") }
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
            Text(if (original == null) "添加关系" else "编辑关系", style = MaterialTheme.typography.titleLarge)
            AppTextButton(onClick = { picking = 1 }, enabled = !saving) {
                Text("起点：${byId[from]?.relationTitle ?: "选择记忆"}", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemoryRelationType.entries.forEach { candidate ->
                    FilterChip(
                        selected = type == candidate, onClick = { type = candidate }, enabled = !saving,
                        label = { Text(candidate.label) },
                    )
                }
            }
            AppTextButton(onClick = { picking = 2 }, enabled = !saving) {
                Text("终点：${byId[to]?.relationTitle ?: "选择记忆"}", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val a = byId[from]
            val b = byId[to]
            val result = if (a != null && b != null && a.id != b.id) MemoryRelation(a.id, b.id, type) else null
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!type.symmetric) AppTextButton(onClick = {
                    val previous = from
                    from = to
                    to = previous
                }, enabled = !saving) { Text("交换方向") }
                AppTextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
                AppButton(
                    onClick = { result?.let(onSave) }, modifier = Modifier.testTag("memory_relation_save"),
                    enabled = !saving && result != null && result.canonical() != original?.canonical(),
                ) { Text("保存关系") }
            }
        }
    }
}
