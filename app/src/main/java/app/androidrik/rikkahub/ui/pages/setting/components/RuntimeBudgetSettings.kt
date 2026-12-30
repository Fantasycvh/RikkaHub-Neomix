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
