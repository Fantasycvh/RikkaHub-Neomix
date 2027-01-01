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
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryChatSource
import app.androidrik.rikkahub.data.repository.SourceStatus
import app.androidrik.rikkahub.ui.context.LocalNavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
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
            if (history?.none { it.chatSource != null } == true) {
                Text(stringResource(R.string.memory_evidence_origin_unknown))
            }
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
                        record.chatSource?.let { ChatSourceLink(it, onDismiss) }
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

@Composable
private fun ChatSourceLink(source: MemoryChatSource, onDismiss: () -> Unit) {
    val repository = koinInject<ConversationRepository>()
    val nav = LocalNavController.current
    val scope = rememberCoroutineScope()
    var checking by remember(source) { mutableStateOf(false) }
    var result by remember(source) { mutableStateOf<SourceStatus?>(null) }
    Text(
        stringResource(
            R.string.memory_evidence_source,
            source.conversationId.toString().take(8),
            source.messageId.toString().take(8),
            source.version.take(10),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(
        modifier = Modifier.testTag("memory_source_${source.messageId}"),
        enabled = !checking,
        onClick = {
            checking = true
            scope.launch {
                try {
                    result = withContext(Dispatchers.IO) {
                        val chat = repository.getConversationForAssistant(source.conversationId, source.assistantId)
                        source.resolve(chat)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    result = SourceStatus.UNAVAILABLE
                } finally {
                    checking = false
                }
                if (result == SourceStatus.ACTIVE) {
                    onDismiss()
                    navigateToChatPage(nav, chatId = source.conversationId, nodeId = source.nodeId)
                }
            }
        },
    ) { Text(stringResource(R.string.memory_evidence_locate)) }
    val warning = when (result) {
        SourceStatus.CHANGED -> R.string.memory_evidence_changed
        SourceStatus.OTHER_BRANCH -> R.string.memory_evidence_branch
        SourceStatus.UNAVAILABLE -> R.string.memory_evidence_unavailable
        else -> null
    }
    if (warning != null) Text(stringResource(warning), style = MaterialTheme.typography.bodySmall)
}
