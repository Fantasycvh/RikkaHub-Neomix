package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryEvidenceSheet(storeId: String, memory: AssistantMemory, onDismiss: () -> Unit,
    load: suspend () -> List<MemoryHistoryRecord>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var history by remember(storeId, memory.id) { mutableStateOf<List<MemoryHistoryRecord>?>(null) }
    var failure by remember(storeId, memory.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(storeId, memory.id, memory.revision) {
        try { history = load() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { failure = error.message ?: context.getString(R.string.memory_evidence_load_failed) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("memory_evidence_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.memory_evidence_title), style = MaterialTheme.typography.titleLarge)
            Text(memory.description.ifBlank { memory.content }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.memory_evidence_scope, storeId, memory.id, memory.revision))
            Text(stringResource(R.string.memory_evidence_shared_note), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.memory_evidence_origin_unknown))
            Text(
                stringResource(
                    R.string.memory_evidence_reads,
                    memory.chatReadCount,
                    memory.consolidationReadCount,
                    memory.legacyReadCount,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(stringResource(R.string.memory_evidence_history_note), style = MaterialTheme.typography.bodySmall)
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (history == null && failure == null) CircularProgressIndicator()
            if (history?.isEmpty() == true) Text(stringResource(R.string.memory_evidence_empty))
            history.orEmpty().forEach { record ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val initial = record.event.operation in setOf("CREATE", "RESTORE_TRASH")
                        Text(
                            stringResource(
                                R.string.memory_evidence_record_meta,
                                record.event.operation,
                                record.event.actor,
                                record.event.revision,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(record.event.recordedAt).atZone(ZoneId.systemDefault())),
                            style = MaterialTheme.typography.labelSmall)
                        Text(
                            if (initial) stringResource(R.string.memory_evidence_snapshot_initial)
                            else stringResource(R.string.memory_evidence_snapshot_before),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(record.snapshot.content)
                        Text(
                            stringResource(
                                R.string.memory_evidence_reason,
                                record.event.reason.ifBlank { stringResource(R.string.memory_evidence_reason_none) },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
