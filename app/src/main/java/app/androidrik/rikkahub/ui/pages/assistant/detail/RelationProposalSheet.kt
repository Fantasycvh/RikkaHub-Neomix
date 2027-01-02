package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.ProviderManager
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
                failure = "模型没有返回可核验的关系。未写入任何关系。"
            } catch (_: StaleProposal) {
                failure = "条目或模型配置已变化，请关闭后重新选择。"
            } catch (_: Exception) {
                failure = "未能取得建议，请检查模型配置或稍后再试。"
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
            Text("模型关系建议", style = MaterialTheme.typography.titleLarge)
            Text(target.label, color = MaterialTheme.colorScheme.primary)
            when {
                stale -> Text("所选记忆已变化，请关闭后重新选择。", color = MaterialTheme.colorScheme.error)
                pending -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在分析所选记忆，未写入关系。关闭将取消等待，无法撤回已发送的内容。")
                }
                result != null -> RelationProposalReview(result, access)
                preview -> {
                    Text("确认向以上模型发送以下 ${selected.size} 段原文？可能产生费用。")
                    Text("仅发送下列正文、临时编号和关系判断说明。不附带聊天、其他记忆或已有关系。" +
                        "模型只提出建议，需逐条采纳。", style = MaterialTheme.typography.bodySmall)
                    selected.forEachIndexed { index, item ->
                        Text("M${index + 1} · ${item.text}")
                    }
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppTextButton(onClick = { preview = false; failure = null }) { Text("返回选择") }
                        AppButton(onClick = ::request, modifier = Modifier.testTag("memory_proposal_send")) {
                            Text("确认发送给模型")
                        }
                    }
                }
                else -> {
                    Text("从当前筛选的私有记忆中选择 2–6 条（已选 ${selected.size} 条）。" +
                        "每条最多取前 600 字，下一步预览，不会自动发送。")
                    pages.getOrNull(active).orEmpty().forEach { item ->
                        val checked = item in selected
                        key(item.id) {
                            RelationProposalChoice(item, checked, checked || selected.size < 6) {
                                selected = if (checked) selected - item else selected + item
                            }
                        }
                    }
                    if (pages.size > 1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        AppTextButton(onClick = { page = active - 1 }, enabled = active > 0) { Text("上一页") }
                        Text("${active + 1} / ${pages.size}")
                        AppTextButton(onClick = { page = active + 1 }, enabled = active < pages.lastIndex) {
                            Text("下一页")
                        }
                    }
                    AppButton(onClick = { preview = true }, enabled = selected.size in 2..6,
                        modifier = Modifier.testTag("memory_proposal_preview")) { Text("预览发送内容") }
                }
            }
            AppTextButton(onClick = onDismiss, modifier = Modifier.testTag("memory_proposal_close")) {
                Text(if (result != null) "关闭并丢弃未采纳建议" else "关闭")
            }
        }
    }
}
