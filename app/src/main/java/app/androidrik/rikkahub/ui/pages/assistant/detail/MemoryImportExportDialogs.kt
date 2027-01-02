package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.export.MAX_MEMORY_BUNDLE_BYTES
import app.androidrik.rikkahub.data.export.MemoryImportConflictPolicy
import app.androidrik.rikkahub.data.export.MemoryImportPlan
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.context.LocalToaster
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val MAX_PREVIEW_LIST_ITEMS = 20

internal class MemoryTransferController(
    val exportMemory: () -> Unit,
    val importMemory: () -> Unit,
    val busy: Boolean,
)

@Composable
internal fun rememberMemoryTransferController(
    assistantName: String,
    storeId: String,
    vm: AssistantDetailVM,
): MemoryTransferController {
    val context = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var previewPlan by remember(storeId) { mutableStateOf<MemoryImportPlan?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val (json, counts) = vm.exportMemoryBundle(storeId)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream")
                }
                toaster.show(
                    resources.getString(R.string.memory_transfer_exported, counts.first, counts.second),
                    type = ToastType.Success,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val detail = (failure as? MemoryRelationException)?.let { resources.getString(it.messageRes) }
                    ?: failure.message
                    ?: failure.javaClass.simpleName
                toaster.show(
                    resources.getString(R.string.memory_transfer_export_failed, detail),
                    type = ToastType.Error,
                )
            } finally {
                busy = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readUtf8Limited(MAX_MEMORY_BUNDLE_BYTES)
                    } ?: error("Cannot read selected file")
                }
                previewPlan = vm.previewMemoryImport(storeId, raw, MemoryImportConflictPolicy.OVERWRITE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val detail = (failure as? MemoryRelationException)?.let { resources.getString(it.messageRes) }
                    ?: failure.message
                    ?: failure.javaClass.simpleName
                toaster.show(
                    resources.getString(R.string.memory_transfer_import_failed, detail),
                    type = ToastType.Error,
                )
            } finally {
                busy = false
            }
        }
    }

    previewPlan?.let { plan ->
        MemoryImportPreviewDialog(
            plan = plan,
            busy = busy,
            onPolicyChange = { newPolicy ->
                if (newPolicy == plan.policy || busy) return@MemoryImportPreviewDialog
                busy = true
                scope.launch {
                    try {
                        previewPlan = vm.replanMemoryImport(storeId, plan.bundle, newPolicy)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        val detail = (failure as? MemoryRelationException)?.let { resources.getString(it.messageRes) }
                            ?: failure.message
                            ?: failure.javaClass.simpleName
                        toaster.show(
                            resources.getString(R.string.memory_transfer_import_failed, detail),
                            type = ToastType.Error,
                        )
                    } finally {
                        busy = false
                    }
                }
            },
            onConfirm = {
                if (busy) return@MemoryImportPreviewDialog
                busy = true
                scope.launch {
                    try {
                        val applied = vm.applyMemoryImport(storeId, plan)
                        previewPlan = null
                        toaster.show(
                            resources.getString(
                                R.string.memory_transfer_import_done,
                                applied.added,
                                applied.updated,
                                applied.unchanged,
                                applied.skipped,
                            ) + if (plan.relations.isNotEmpty()) {
                                " · " + resources.getString(
                                    R.string.memory_transfer_import_done_relations,
                                    applied.relationsAdded,
                                )
                            } else "",
                            type = ToastType.Success,
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        val detail = (failure as? MemoryRelationException)?.let { resources.getString(it.messageRes) }
                            ?: failure.message
                            ?: failure.javaClass.simpleName
                        toaster.show(
                            resources.getString(R.string.memory_transfer_import_failed, detail),
                            type = ToastType.Error,
                        )
                    } finally {
                        busy = false
                    }
                }
            },
            onDismiss = {
                if (!busy) previewPlan = null
            },
        )
    }

    return MemoryTransferController(
        exportMemory = {
            if (!busy) {
                val safeName = assistantName
                    .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
                    .trim('_')
                    .ifBlank { "assistant" }
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                exportLauncher.launch("memory_${safeName}_$stamp.json")
            }
        },
        importMemory = {
            if (!busy) {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        },
        busy = busy,
    )
}

@Composable
internal fun MemoryImportPreviewDialog(
    plan: MemoryImportPlan,
    busy: Boolean,
    onPolicyChange: (MemoryImportConflictPolicy) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val total = plan.totalCounts
    val sourceName = plan.bundle.assistantName.ifBlank { "-" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_transfer_import_preview_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.memory_transfer_import_source, sourceName, plan.bundle.formatVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        R.string.memory_transfer_entry_and_file_summary,
                        plan.bundle.entries.size,
                        plan.bundle.files.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (plan.bundle.relations.isNotEmpty()) {
                    Text(
                        stringResource(R.string.memory_transfer_relations_preview, plan.relations.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val policies = listOf(
                    MemoryImportConflictPolicy.OVERWRITE to stringResource(R.string.memory_transfer_policy_overwrite),
                    MemoryImportConflictPolicy.SKIP to stringResource(R.string.memory_transfer_policy_skip),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    policies.forEachIndexed { index, (policy, label) ->
                        SegmentedButton(
                            selected = plan.policy == policy,
                            enabled = !busy,
                            onClick = { onPolicyChange(policy) },
                            shape = SegmentedButtonDefaults.itemShape(index, policies.size),
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                stringResource(R.string.memory_transfer_stat_added, total.added),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                stringResource(R.string.memory_transfer_stat_updated, total.updated),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                stringResource(R.string.memory_transfer_stat_unchanged, total.unchanged),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.memory_transfer_stat_skipped, total.skipped),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (plan.conflicts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.memory_transfer_conflicts_title, plan.conflicts.size),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        plan.conflicts.take(MAX_PREVIEW_LIST_ITEMS).forEach { conflict ->
                            val kindTag = stringResource(
                                if (conflict.isFile) R.string.memory_transfer_conflict_file
                                else R.string.memory_transfer_conflict_entry
                            )
                            Text(
                                text = "[$kindTag] ${conflict.label} (${conflict.detail})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (plan.conflicts.size > MAX_PREVIEW_LIST_ITEMS) {
                            Text(
                                text = stringResource(
                                    R.string.memory_transfer_more_items,
                                    plan.conflicts.size - MAX_PREVIEW_LIST_ITEMS,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (plan.warnings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.memory_transfer_warnings_title, plan.warnings.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                        plan.warnings.take(MAX_PREVIEW_LIST_ITEMS).forEach { warning ->
                            Text(
                                text = "• $warning",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (plan.warnings.size > MAX_PREVIEW_LIST_ITEMS) {
                            Text(
                                text = stringResource(
                                    R.string.memory_transfer_more_items,
                                    plan.warnings.size - MAX_PREVIEW_LIST_ITEMS,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) {
                Text(stringResource(R.string.memory_transfer_import_confirm))
            }
        },
    )
}

private fun InputStream.readUtf8Limited(maxBytes: Int): String {
    val buffer = ByteArray(8192)
    val output = ByteArrayOutputStream()
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        require(total <= maxBytes) { "Memory bundle exceeds ${maxBytes / (1024 * 1024)} MiB limit" }
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}
