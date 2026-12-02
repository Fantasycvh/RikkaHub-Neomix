package app.androidrik.rikkahub.ui.components.message

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.compression.extractTraceSection
import app.androidrik.rikkahub.data.ai.compression.stripTraceSection
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalToaster
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Archive02
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit01
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 压缩检查点折叠行：显示「已压缩 N 条历史」，点击展开/收起被压缩的原文。
 *
 * design-auto-compaction §4.1 三边界对齐的界面侧：折叠行 = 压缩边界，
 * 默认收起（= AI 看到的窗口），展开可回看全文（= 存储的完整轨迹，对 Yuihub
 * 「CompactionRow 不可展开」的改进点）。
 *
 * [onEditClick] 非空时显示「编辑摘要」入口（native 检查点才有 DB 行可编辑；
 * 导入的检查点节点正文走行内展开，不走此入口）。
 */
@Composable
fun CompactionCheckpointRow(
    messageCount: Int,
    summaryPreview: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 「现 N 条（总 M 条）」计数行（#2294 R3）：现 = 边界后未压缩的普通消息（AI 当前看到的原文），
     * 总 = 累计已压缩 + 现。null = 调用处算不出（导入检查点行），不显示。
     */
    currentCount: Int? = null,
    totalCount: Int? = null,
    onEditClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(appSkinRoundedShape(12f))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = HugeIcons.Archive02,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.compaction_row_title, messageCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (currentCount != null && totalCount != null) {
                Text(
                    text = stringResource(R.string.compaction_row_count, currentCount, totalCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            if (summaryPreview.isNotBlank()) {
                Text(
                    text = summaryPreview,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onEditClick != null) {
            IconButton(
                onClick = onEditClick,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Edit01,
                    contentDescription = stringResource(R.string.compaction_summary_edit_a11y),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (onDeleteClick != null) {
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Delete01,
                    contentDescription = stringResource(R.string.compaction_row_undo),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Icon(
            imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
            contentDescription = stringResource(
                if (expanded) R.string.compaction_row_collapse else R.string.compaction_row_expand
            ),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

private val checkpointTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * sheet 元信息行（#2294 R2）：「#N · 已压缩 X 条（本次 M 条）· 时间 · 修改后下次对话生效」。
 * seq/batchCount 为 0（旧数据 / 导入检查点）时逐级回退不带头文案——旧行没有序号语义，硬凑会显示「#0」。
 */
@Composable
private fun summaryMetaText(summary: CompressionSummary): String {
    val time = checkpointTimeFormatter.format(summary.createdAt.atZone(ZoneId.systemDefault()))
    return when {
        summary.seq > 0 && summary.batchCount > 0 ->
            stringResource(R.string.compression_summary_meta_seq, summary.seq, summary.messageCount, summary.batchCount, time)
        summary.batchCount > 0 ->
            stringResource(R.string.compression_summary_meta_batch, summary.messageCount, summary.batchCount, time)
        else ->
            stringResource(R.string.compression_summary_meta_legacy, summary.messageCount, time)
    }
}

/**
 * 压缩摘要查看/编辑 sheet（「使压缩摘要对用户可见并允许编辑」）。
 *
 * - **可见**：native 检查点的完整摘要正文（折叠行只露首行预览，正文此前无处可看）
 * - **编辑**：只改可读正文；痕迹附录（机械清单，`attachTraceSection` 重压缩接力用）
 *   不参与编辑，保存时**原样保留**拼回——附录丢失会让下轮压缩丢掉去重上下文
 * - 保存走 `ChatService.updateCompressionSummaryContent`（DB 单列 + 内存态同步）；
 *   失败（检查点已被新压缩替换等）toast 提示
 *
 * 编辑态 [TextFieldState] 是编辑态唯一权威（AGENTS TextField 规则 #4）：初值快照一次，
 * 此后无任何程序化回灌路径，保存单向读出。
 */
@Composable
fun CompressionSummarySheet(
    summary: CompressionSummary,
    onDismissRequest: () -> Unit,
    onSave: (newContent: String, onResult: (Boolean) -> Unit) -> Unit,
    onDelete: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    prefixPruned: Boolean = false,
) {
    val toaster = LocalToaster.current
    val undoSuccessMsg = stringResource(R.string.compaction_undo_success)
    val undoFailedMsg = stringResource(R.string.compaction_undo_failed)
    // 痕迹附录与正文拆分：展示/编辑只针对可读正文，附录保存时原样拼回
    val body = remember(summary.id, summary.content) {
        app.androidrik.rikkahub.data.ai.compression.groupSummaryBody(summary.content) ?: stripTraceSection(summary.content)
    }
    val traceSection = remember(summary.id, summary.content) { extractTraceSection(summary.content) }
    var editing by remember { mutableStateOf(false) }
    // 进入编辑态时快照一次正文作为 TextFieldState 初值；此后 state 是唯一权威（无回灌）
    var editTarget by remember { mutableStateOf<String?>(null) }
    var showUndoConfirm by remember { mutableStateOf(false) }

    if (showUndoConfirm && onDelete != null) {
        CompactionUndoConfirmDialog(
            messageCount = summary.messageCount,
            prefixPruned = prefixPruned,
            onDismissRequest = { showUndoConfirm = false },
            onConfirm = {
                showUndoConfirm = false
                onDelete { ok ->
                    if (ok) {
                        toaster.show(message = undoSuccessMsg)
                        onDismissRequest()
                    } else {
                        toaster.show(message = undoFailedMsg)
                    }
                }
            },
        )
    }

    val saveConflictMsg = stringResource(R.string.compaction_summary_save_conflict)
    val copiedMsg = stringResource(R.string.compaction_summary_copied)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetGesturesEnabled = !editing,
    ) {
        if (editing && editTarget != null) {
            EditSummaryContent(
                initialBody = editTarget.orEmpty(),
                onCancel = {
                    editing = false
                    editTarget = null
                },
                onSave = { editedBody ->
                    val newContent = buildString {
                        append(editedBody.trim())
                        if (traceSection != null) {
                            append("\n\n")
                            append(traceSection)
                        }
                    }
                    onSave(newContent) { ok ->
                        if (ok) {
                            editing = false
                            editTarget = null
                        } else {
                            toaster.show(message = saveConflictMsg)
                        }
                    }
                },
            )
        } else {
            ViewSummaryContent(
                summary = summary,
                body = body,
                hasTrace = traceSection != null,
                onEdit = {
                    editTarget = body
                    editing = true
                },
                onCopy = {
                    toaster.show(message = copiedMsg)
                },
                onDelete = onDelete?.let { { showUndoConfirm = true } },
                onClose = onDismissRequest,
            )
        }
    }
}

/**
 * 撤回压缩分界线二次确认对话框（「删线即还原」，NMoi D324–D327）。
 * 折叠行直接点撤回与摘要 sheet 内点撤回共用同一确认弹窗。
 */
@Composable
fun CompactionUndoConfirmDialog(
    messageCount: Int,
    prefixPruned: Boolean,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.compaction_undo_title)) },
        text = {
            Text(
                text = if (prefixPruned) {
                    stringResource(R.string.compaction_undo_message_pruned)
                } else {
                    stringResource(R.string.compaction_undo_message, messageCount)
                }
            )
        },
        confirmButton = {
            AppTextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.compaction_row_undo),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun ViewSummaryContent(
    summary: CompressionSummary,
    body: String,
    hasTrace: Boolean,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    // 60% 高度上限（用户拍板）：折叠行外的完整摘要不再占满全屏；正文区 weight(1f) + 竖向滚动
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.6f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.compaction_summary_title),
            style = MaterialTheme.typography.headlineSmall,
        )

        Text(
            text = summaryMetaText(summary),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        if (hasTrace) {
            Text(
                text = stringResource(R.string.compaction_summary_trace_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDelete != null) {
                AppTextButton(onClick = onDelete) {
                    Icon(
                        HugeIcons.Delete01,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.compaction_row_undo),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            CopySummaryButton(body = body, onCopied = onCopy)
            AppTextButton(onClick = onEdit) {
                Icon(HugeIcons.Edit01, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.edit), modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
private fun CopySummaryButton(
    body: String,
    onCopied: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AppTextButton(onClick = {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("text", body)))
        }
        onCopied()
    }) {
        Icon(HugeIcons.Copy01, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.compaction_summary_copy), modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun EditSummaryContent(
    initialBody: String,
    onCancel: () -> Unit,
    onSave: (String) -> Unit,
) {
    // 编辑态唯一权威：初值快照一次，此后无任何程序化回灌（AGENTS TextField 规则 #4）
    val state = rememberTextFieldState(initialBody)
    val currentText = state.text.toString()
    val saveEnabled = currentText.isNotBlank() && currentText != initialBody

    // 编辑态同款 60%：TextField weight(1f) 占满余量，超出后由输入框内部滚动
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.6f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.compaction_summary_edit_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = stringResource(R.string.compaction_summary_edit_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AppOutlinedTextField(
            state = state,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 12),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            AppTextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
            AppTextButton(
                enabled = saveEnabled,
                onClick = { onSave(currentText) },
            ) {
                Text(stringResource(R.string.confirm))
            }
        }
    }
}
