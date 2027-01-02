package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.ModelProposalClient
import app.androidrik.rikkahub.data.ai.ProposalInput
import app.androidrik.rikkahub.data.ai.ProposalTarget
import app.androidrik.rikkahub.data.ai.RelationProposalClient
import app.androidrik.rikkahub.data.ai.UsageRecorder
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RelationProposalSheet(
    storeId: String, target: ProposalTarget, visible: List<AssistantMemory>, access: MemoryRelationAccess,
    overrideClient: RelationProposalClient?, onDismiss: () -> Unit,
) {
    val memories = koinInject<MemoryRepository>()
    val client = overrideClient ?: run {
        val providers = koinInject<ProviderManager>()
        val usage = koinInject<UsageRecorder>()
        remember(providers, usage) { ModelProposalClient(providers, usage) }
    }
    val rows = remember(visible) { visible.mapNotNull { ProposalInput.from(it) }.distinctBy { it.id } }
    var selected by remember { mutableStateOf(listOf<ProposalInput>()) }
    var preview by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<ProposalReview?>(null) }
    var pending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    val pages = rows.chunked(10)
    val active = page.coerceAtMost((pages.size - 1).coerceAtLeast(0))
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stale = selected.any { it !in rows }
    fun request() {
        if (pending || stale || !preview || selected.size !in 2..6) return
        pending = true
        failure = null
        scope.launch {
            try {
                review = access.propose(storeId, target, selected, memories, client)
            } catch (e: CancellationException) {
                throw e
            } catch (_: InvalidProposal) {
                failure = context.getString(R.string.memory_proposal_error_invalid)
            } catch (_: StaleProposal) {
                failure = context.getString(R.string.memory_proposal_error_stale)
            } catch (e: MemoryRelationException) {
                failure = context.getString(e.messageRes)
            } catch (_: Exception) {
                failure = context.getString(R.string.memory_proposal_error_failed)
            } finally {
                pending = false
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        val result = review
        val scroll = rememberScrollState()
        LaunchedEffect(active, preview, result, pending) { scroll.scrollTo(0) }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.memory_proposal_sheet_title), style = MaterialTheme.typography.titleLarge)
            Text(target.label, color = MaterialTheme.colorScheme.primary)
            when {
                stale -> Text(
                    stringResource(R.string.memory_proposal_stale_selection),
                    color = MaterialTheme.colorScheme.error,
                )
                pending -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.memory_proposal_analyzing))
                }
                result != null -> RelationProposalReview(result, access)
                preview -> {
                    Text(stringResource(R.string.memory_proposal_preview_confirm, selected.size))
                    Text(
                        stringResource(R.string.memory_proposal_preview_scope),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    selected.forEachIndexed { index, item ->
                        Text("M${index + 1} · ${item.text}")
                    }
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppTextButton(onClick = { preview = false; failure = null }) {
                            Text(stringResource(R.string.memory_proposal_back_to_select))
                        }
                        AppButton(onClick = ::request, modifier = Modifier.testTag("memory_proposal_send")) {
                            Text(stringResource(R.string.memory_proposal_send))
                        }
                    }
                }
                else -> {
                    Text(stringResource(R.string.memory_proposal_select_hint, selected.size))
                    pages.getOrNull(active).orEmpty().forEach { item ->
                        val checked = item in selected
                        key(item.id) {
                            RelationProposalChoice(item, checked, checked || selected.size < 6) {
                                selected = if (checked) selected - item else selected + item
                            }
                        }
                    }
                    if (pages.size > 1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        AppTextButton(onClick = { page = active - 1 }, enabled = active > 0) {
                            Text(stringResource(R.string.memory_proposal_prev_page))
                        }
                        Text("${active + 1} / ${pages.size}")
                        AppTextButton(onClick = { page = active + 1 }, enabled = active < pages.lastIndex) {
                            Text(stringResource(R.string.memory_proposal_next_page))
                        }
                    }
                    AppButton(onClick = { preview = true }, enabled = selected.size in 2..6,
                        modifier = Modifier.testTag("memory_proposal_preview")) {
                        Text(stringResource(R.string.memory_proposal_preview_btn))
                    }
                }
            }
            AppTextButton(onClick = onDismiss, modifier = Modifier.testTag("memory_proposal_close")) {
                Text(
                    stringResource(
                        if (result != null) R.string.memory_proposal_close_discard else R.string.close,
                    )
                )
            }
        }
    }
}
