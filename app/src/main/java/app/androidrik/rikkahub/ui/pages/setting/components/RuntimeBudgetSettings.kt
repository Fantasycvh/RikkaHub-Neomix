package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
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
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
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
                            label = {
                                Text(
                                    stringResource(
                                        when (preset) {
                                            ToolContextPreset.ECONOMICAL -> R.string.setting_tool_budget_preset_economical
                                            ToolContextPreset.BALANCED -> R.string.setting_tool_budget_preset_balanced
                                            ToolContextPreset.DETAILED -> R.string.setting_tool_budget_preset_detailed
                                        }
                                    )
                                )
                            })
                    }
                }
                Text(
                    stringResource(
                        R.string.setting_tool_budget_output_desc,
                        policy.baseChars / 1024,
                        policy.midChars / 1024,
                        policy.minChars / 1024,
                        (policy.midRatio * 100).toInt(),
                        (policy.highRatio * 100).toInt(),
                    )
                )
                Text(
                    stringResource(
                        R.string.setting_tool_budget_offload_desc,
                        (policy.offloadRatio * 100).toInt(),
                        (policy.hardRatio * 100).toInt(),
                        policy.keepRecent,
                    )
                )
                PersistedIntSetting(stringResource(R.string.setting_tool_budget_reply_reserve_label), budget.replyReserveTokens, 512..64000, settings.init,
                    onCommit = { value -> vm.updateSettings { it.copy(toolContextBudget = it.toolContextBudget.copy(replyReserveTokens = value)) } },
                    description = stringResource(R.string.setting_tool_budget_reply_reserve_desc))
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
                Text(stringResource(R.string.setting_memory_budget_desc))
                PersistedIntSetting(stringResource(R.string.setting_memory_budget_auto_max_steps), budget.autoMaxSteps, 1..128, settings.init,
                    onCommit = { value -> update { it.copy(autoMaxSteps = value) } })
                PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_max_steps), budget.manualMaxSteps, 1..256, settings.init,
                    onCommit = { value -> update { it.copy(manualMaxSteps = value) } })
                PersistedIntSetting(stringResource(R.string.setting_memory_budget_transcript_tokens), budget.transcriptTokens, 512..128000, settings.init,
                    onCommit = { value -> update { it.copy(transcriptTokens = value) } })
                PersistedIntSetting(stringResource(R.string.setting_memory_budget_library_tokens), budget.libraryTokens, 512..128000, settings.init,
                    onCommit = { value -> update { it.copy(libraryTokens = value) } })
                TextButton(onClick = { advanced = !advanced }) {
                    Text(
                        stringResource(
                            if (advanced) R.string.setting_memory_budget_advanced_collapse
                            else R.string.setting_memory_budget_advanced_expand
                        )
                    )
                }
                if (advanced) {
                    PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_input_percent), budget.manualInputPercent, 10..90, settings.init,
                        onCommit = { value -> update { it.copy(manualInputPercent = value) } })
                    PersistedIntSetting(stringResource(R.string.setting_memory_budget_manual_max_window), budget.manualMaxWindowTokens, 4000..2000000, settings.init,
                        onCommit = { value -> update { it.copy(manualMaxWindowTokens = value) } },
                        description = stringResource(R.string.setting_memory_budget_manual_max_window_desc))
                    PersistedIntSetting(stringResource(R.string.setting_memory_budget_auto_min_interval), budget.autoMinIntervalHours, 0..168, settings.init,
                        onCommit = { value -> update { it.copy(autoMinIntervalHours = value) } },
                        description = stringResource(R.string.setting_memory_budget_auto_min_interval_desc))
                    PersistedIntSetting(stringResource(R.string.setting_memory_budget_file_page_size), budget.filePageSize, 1..100, settings.init,
                        onCommit = { value -> update { it.copy(filePageSize = value) } })
                    PersistedIntSetting(stringResource(R.string.setting_memory_budget_file_max_proposals), budget.fileMaxProposals, 1..100, settings.init,
                        onCommit = { value -> update { it.copy(fileMaxProposals = value) } })
                }
            }
        }
    }
}
