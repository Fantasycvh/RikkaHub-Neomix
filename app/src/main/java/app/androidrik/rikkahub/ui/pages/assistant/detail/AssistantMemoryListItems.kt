package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import java.time.LocalDate
import java.time.ZoneOffset
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField as TextField
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import app.androidrik.rikkahub.ui.components.ui.ScrollJumperBar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.GripVertical
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.FileUp
import me.rerere.hugeicons.stroke.MoreVertical
import app.androidrik.rikkahub.utils.toLocalDateTime
import app.androidrik.rikkahub.data.ai.MEMORY_CONSOLIDATION_ALL_HISTORY
import app.androidrik.rikkahub.data.ai.MemoryConsolidationProposal
import app.androidrik.rikkahub.data.ai.MemoryConsolidationStatus
import app.androidrik.rikkahub.data.ai.detailContent
import app.androidrik.rikkahub.data.ai.proposeChangeSummary
import app.androidrik.rikkahub.data.ai.memoryConsolidationCoversAllHistory
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.detailTitle
import app.androidrik.rikkahub.data.ai.describe
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.RikkaConfirmDialog
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.pages.setting.titleRes
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.writeClipboardText
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.MutableState
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.EditState

@Composable
internal fun memoryKindLabel(kind: MemoryKind): String = stringResource(when (kind) {
    MemoryKind.PROFILE -> R.string.assistant_page_memory_kind_profile
    MemoryKind.TOPIC -> R.string.assistant_page_memory_kind_topic
    MemoryKind.TASK -> R.string.assistant_page_memory_kind_task
})

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryDueDateEditor(dueAt: Long, onChange: (Long) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    val date = dueAt.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { showPicker = true }) {
            Text(if (date == null) {
                stringResource(R.string.assistant_page_memory_task_no_due)
            } else {
                stringResource(R.string.assistant_page_memory_task_due, date.toString())
            })
        }
        if (date != null) {
            TextButton(onClick = { onChange(0L) }) {
                Text(stringResource(R.string.assistant_page_memory_task_clear_due))
            }
        }
    }
    if (showPicker) {
        // Material3 represents calendar dates at UTC midnight, not local midnight.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    enabled = pickerState.selectedDateMillis != null,
                    onClick = {
                        pickerState.selectedDateMillis?.let { selected ->
                            val localDate = Instant.ofEpochMilli(selected).atZone(ZoneOffset.UTC).toLocalDate()
                            onChange(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                        }
                        showPicker = false
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}

@Composable
internal fun MemoryItem(
    memory: AssistantMemory,
    onEditMemory: (AssistantMemory) -> Unit,
    onShare: (() -> Unit)?,
    onDeleteMemory: (AssistantMemory) -> Unit,
    onTaskDoneChange: (AssistantMemory, Boolean) -> Unit,
    onDropTask: (AssistantMemory) -> Unit,
    dragHandle: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val copiedText = stringResource(R.string.copied)
    val closedTask = memory.kind == MemoryKind.TASK && memory.taskStatus != MemoryTaskStatus.OPEN
    val dueDate = memory.dueAt.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val overdue = !closedTask && dueDate != null && dueDate < LocalDate.now()
    val taskActionLabel = stringResource(
        if (closedTask) R.string.assistant_page_memory_task_reopen else R.string.assistant_page_memory_task_complete
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            dragHandle()
            if (memory.kind == MemoryKind.TASK) {
                Checkbox(
                    checked = closedTask,
                    onCheckedChange = { onTaskDoneChange(memory, it) },
                    modifier = Modifier.semantics {
                        contentDescription = taskActionLabel
                    },
                )
            }
            Column(
                modifier = Modifier.weight(1f).alpha(if (closedTask) 0.55f else 1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = memoryKindLabel(memory.kind),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (memory.kind == MemoryKind.TASK) {
                    Text(
                        text = stringResource(when (memory.taskStatus) {
                            MemoryTaskStatus.OPEN -> R.string.assistant_page_memory_task_open
                            MemoryTaskStatus.DONE -> R.string.assistant_page_memory_task_done
                            MemoryTaskStatus.DROPPED -> R.string.assistant_page_memory_task_dropped
                        }),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (dueDate != null) {
                        Text(
                            text = stringResource(
                                if (overdue) R.string.assistant_page_memory_task_overdue else R.string.assistant_page_memory_task_due,
                                dueDate.toString(),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN) {
                    TextButton(onClick = { onDropTask(memory) }) {
                        Text(stringResource(R.string.assistant_page_memory_task_drop))
                    }
                }
                // id 是随机 opaque token、不便记忆——整行可点复制，方便用户粘到对话里引用该条记忆
                Row(
                    modifier = Modifier
                        .clip(appSkinRoundedShape(6f))
                        .clickable {
                            context.writeClipboardText(memory.id)
                            toaster.show(copiedText)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "#${memory.id}",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = stringResource(R.string.assistant_page_copy_memory_id),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 主题词（渐进披露的清单行主体）：模型没写就不占位置，不拿内容截断冒充
                if (memory.description.isNotBlank()) {
                    Text(
                        text = memory.description,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = memory.content,

                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (onShare != null) {
                    TextButton(onClick = onShare) { Text(stringResource(R.string.shared_memory_manage_grants)) }
                }
                // Old credit is not proof of CHAT use; show unknown legacy and consolidator reads separately.
                if (memory.readCount > 0 || memory.consolidationReadCount > 0) {
                    val lastChat = memory.lastChatReadAt.takeIf { it > 0L }?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    } ?: "-"
                    val lastConsolidation = memory.lastConsolidationReadAt.takeIf { it > 0L }?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    } ?: "-"
                    Text(
                        text = "Chat ${memory.chatReadCount} · legacy/unknown ${memory.legacyReadCount} · " +
                            "consolidation ${memory.consolidationReadCount}\n" +
                            "Last chat $lastChat · last consolidation $lastConsolidation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = { onEditMemory(memory) }
            ) {
                Icon(HugeIcons.PencilEdit01, null)
            }
            IconButton(
                onClick = { onDeleteMemory(memory) }
            ) {
                Icon(
                    HugeIcons.Delete01,
                    stringResource(R.string.assistant_page_delete)
                )
            }
        }
    }
}
