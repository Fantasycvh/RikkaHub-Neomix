package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.MemoryConsolidationBudget
import app.androidrik.rikkahub.data.ai.ToolContextPreset
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.pages.setting.SettingVM

@Composable
fun ToolContextBudgetSettingsCard(settings: Settings, vm: SettingVM) {
    val budget = settings.toolContextBudget
    val policy = budget.policy
    CardGroup(Modifier.padding(horizontal = 8.dp), title = { Text(stringResource(R.string.setting_tool_context_budget_title)) }) {
        formItem {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolContextPreset.entries.forEach { preset ->
                        FilterChip(selected = budget.preset == preset,
                            onClick = { vm.updateSettings { it.copy(toolContextBudget = it.toolContextBudget.copy(preset = preset)) } },
                            label = { Text(when (preset) {
                                ToolContextPreset.ECONOMICAL -> "节省"
                                ToolContextPreset.BALANCED -> "均衡"
                                ToolContextPreset.DETAILED -> "完整"
                            }) })
                    }
                }
                Text("单次工具输出：${policy.baseChars / 1024} / ${policy.midChars / 1024} / ${policy.minChars / 1024} Ki 字符；在占用 ${(policy.midRatio * 100).toInt()}% / ${(policy.highRatio * 100).toInt()}% 时收紧。")
                Text("占用超过 ${(policy.offloadRatio * 100).toInt()}% 时卸载旧结果，卸载后仍超过 ${(policy.hardRatio * 100).toInt()}% 则停止。保护最近 ${policy.keepRecent} 条消息，全文可按路径回读。均衡沿用原有阈值。")
                PersistedIntSetting("回答预留空间（token）", budget.replyReserveTokens, 512..64000, settings.init,
                    onCommit = { value -> vm.updateSettings { it.copy(toolContextBudget = it.toolContextBudget.copy(replyReserveTokens = value)) } },
                    description = "默认 4000；聊天、子代理与整批工具共享此预留。预留超过窗口剩余空间时会停止继续调用。")
            }
        }
    }
}

@Composable
fun MemoryConsolidationBudgetSettingsCard(settings: Settings, vm: SettingVM) {
    val budget = settings.memoryConsolidationBudget
    var advanced by rememberSaveable { mutableStateOf(false) }
    fun update(transform: (MemoryConsolidationBudget) -> MemoryConsolidationBudget) {
        vm.updateSettings { it.copy(memoryConsolidationBudget = transform(it.memoryConsolidationBudget)) }
    }
    CardGroup(title = { Text(stringResource(R.string.setting_memory_consolidation_budget_title)) }) {
        formItem {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("控制后台整理成本，下次整理使用；未处理的轮次保留供后续整理。")
                PersistedIntSetting("自动整理最多步数", budget.autoMaxSteps, 1..128, settings.init,
                    onCommit = { value -> update { it.copy(autoMaxSteps = value) } })
                PersistedIntSetting("手动全库复核最多步数", budget.manualMaxSteps, 1..256, settings.init,
                    onCommit = { value -> update { it.copy(manualMaxSteps = value) } })
                PersistedIntSetting("每次新轮次正文预算（token）", budget.transcriptTokens, 512..128000, settings.init,
                    onCommit = { value -> update { it.copy(transcriptTokens = value) } })
                PersistedIntSetting("自动整理的记忆库快照预算（token）", budget.libraryTokens, 512..128000, settings.init,
                    onCommit = { value -> update { it.copy(libraryTokens = value) } })
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "收起高级预算" else "高级预算与限流") }
                if (advanced) {
                    PersistedIntSetting("手动复核输入占窗口比例（%）", budget.manualInputPercent, 10..90, settings.init,
                        onCommit = { value -> update { it.copy(manualInputPercent = value) } })
                    PersistedIntSetting("手动复核窗口封顶（token）", budget.manualMaxWindowTokens, 4000..2000000, settings.init,
                        onCommit = { value -> update { it.copy(manualMaxWindowTokens = value) } },
                        description = "先取模型窗口与本值的较小者，再按比例分配并扣除新轮次和校准开销。")
                    PersistedIntSetting("自动整理最短间隔（小时）", budget.autoMinIntervalHours, 0..168, settings.init,
                        onCommit = { value -> update { it.copy(autoMinIntervalHours = value) } },
                        description = "按记忆库限流；0 不限制间隔。手动操作和墙钟定时整理沿用各自触发设置。")
                    PersistedIntSetting("文件记忆每页文件数", budget.filePageSize, 1..100, settings.init,
                        onCommit = { value -> update { it.copy(filePageSize = value) } })
                    PersistedIntSetting("文件记忆每次最多修改提案", budget.fileMaxProposals, 1..100, settings.init,
                        onCommit = { value -> update { it.copy(fileMaxProposals = value) } })
                }
            }
        }
    }
}
