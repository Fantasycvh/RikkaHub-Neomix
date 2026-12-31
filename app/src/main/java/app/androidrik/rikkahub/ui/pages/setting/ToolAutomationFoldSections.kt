package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.LoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.RuleReminderSensitivity
import app.androidrik.rikkahub.data.ai.ToolCallLoopGuard
import app.androidrik.rikkahub.data.ai.ToolContextPreset
import app.androidrik.rikkahub.data.ai.parseLoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.parseRuleReminderSensitivity
import app.androidrik.rikkahub.data.ai.tools.DeferredToolScope
import app.androidrik.rikkahub.data.datastore.PhoneUseSpeed
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.OutlinedNumberInput
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch

/** SPEC IA-RoundA §2.6 折叠 1「工具加载与 Schema 策略」（自 MCP 页顶部迁入，写回字段不变）。 */
internal fun CardGroupScope.toolLoadingSchemaFoldItems(settings: Settings, vm: SettingVM) {
    item(
        anchorId = "tools.dynamic_schema_loading",
        headlineContent = { Text(stringResource(R.string.setting_mcp_page_dynamic_schema_title)) },
        supportingContent = { Text(stringResource(R.string.setting_mcp_page_dynamic_schema_desc)) },
        trailingContent = {
            Switch(
                checked = settings.mcpDynamicSchemaLoading,
                onCheckedChange = { checked -> vm.updateSettings { it.copy(mcpDynamicSchemaLoading = checked) } },
            )
        },
    )
    item(
        anchorId = "tools.native_deferred_loading",
        headlineContent = { Text(stringResource(R.string.setting_mcp_page_native_deferred_title)) },
        supportingContent = { Text(stringResource(R.string.setting_mcp_page_native_deferred_desc)) },
        trailingContent = {
            Switch(
                checked = settings.nativeDeferredToolLoading,
                onCheckedChange = { checked -> vm.updateSettings { it.copy(nativeDeferredToolLoading = checked) } },
            )
        },
    )
    if (settings.nativeDeferredToolLoading) {
        formItem(
            anchorId = "tools.deferred_scopes",
            headlineContent = { Text(stringResource(R.string.setting_tools_deferred_scopes_title)) },
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                DeferredToolScope.entries.forEach { scopeOption ->
                    val label = when (scopeOption) {
                        DeferredToolScope.MCP_ALL -> stringResource(R.string.setting_mcp_page_deferred_scope_mcp_all)
                        DeferredToolScope.MCP_HEAVY -> stringResource(R.string.setting_mcp_page_deferred_scope_mcp_heavy)
                        DeferredToolScope.PLUGINS -> stringResource(R.string.setting_mcp_page_deferred_scope_plugins)
                        DeferredToolScope.SKILLS -> stringResource(R.string.setting_mcp_page_deferred_scope_skills)
                        DeferredToolScope.OPTIONAL_LOCAL -> stringResource(R.string.setting_mcp_page_deferred_scope_optional_local)
                    }
                    val selected = scopeOption in settings.deferredToolScopes
                    FilterChip(
                        selected = selected,
                        onClick = {
                            vm.updateSettings { current ->
                                val next = current.deferredToolScopes.toMutableSet()
                                if (!next.remove(scopeOption)) {
                                    next += scopeOption
                                    if (scopeOption == DeferredToolScope.MCP_ALL) {
                                        next -= DeferredToolScope.MCP_HEAVY
                                    } else if (scopeOption == DeferredToolScope.MCP_HEAVY) {
                                        next -= DeferredToolScope.MCP_ALL
                                    }
                                }
                                current.copy(deferredToolScopes = next)
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

/** SPEC IA-RoundA §2.6 折叠 2「工具预算与护栏」（自常规页工具预算卡与护栏组迁入，回调与范围不变）。 */
internal fun CardGroupScope.toolBudgetGuardrailsFoldItems(settings: Settings, vm: SettingVM) {
    val budget = settings.toolContextBudget
    val policy = budget.policy
    val sensitivity = parseLoopGuardSensitivity(settings.loopGuardSensitivity)

    formItem(
        anchorId = "tools.context_budget_preset",
        headlineContent = { Text(stringResource(R.string.setting_tool_context_budget_title)) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolContextPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = budget.preset == preset,
                        onClick = {
                            vm.updateSettings { it.copy(toolContextBudget = it.toolContextBudget.copy(preset = preset)) }
                        },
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
                        },
                    )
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
        }
    }
    formItem(anchorId = "tools.context_budget_reply_reserve") {
        PersistedIntSetting(
            label = stringResource(R.string.setting_tool_budget_reply_reserve_label),
            value = budget.replyReserveTokens,
            range = 512..64000,
            resetKey = settings.init,
            onCommit = { value ->
                vm.updateSettings { it.copy(toolContextBudget = it.toolContextBudget.copy(replyReserveTokens = value)) }
            },
            description = stringResource(R.string.setting_tool_budget_reply_reserve_desc),
        )
    }
    formItem(
        anchorId = "tools.schema_compact_level",
        headlineContent = { Text(stringResource(R.string.setting_page_tool_schema_compact_title)) },
        supportingContent = { Text(stringResource(R.string.setting_page_tool_schema_compact_desc)) },
    ) {
        SegmentedPill(
            options = listOf(0, 1, 2),
            selectedOption = settings.toolSchemaCompactLevel,
            onOptionSelected = { level -> vm.updateSettings { current -> current.copy(toolSchemaCompactLevel = level) } },
            optionToString = { level ->
                stringResource(
                    when (level) {
                        1 -> R.string.setting_page_tool_schema_compact_balanced
                        2 -> R.string.setting_page_tool_schema_compact_aggressive
                        else -> R.string.setting_page_tool_schema_compact_off
                    }
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    item(
        anchorId = "tools.loop_guard_enabled",
        headlineContent = { Text(stringResource(R.string.setting_guardrails_loop_guard_toggle_title)) },
        supportingContent = { Text(stringResource(R.string.setting_guardrails_loop_guard_toggle_desc)) },
        trailingContent = {
            Switch(
                checked = settings.loopGuardEnabled,
                onCheckedChange = { enabled -> vm.updateSettings { it.copy(loopGuardEnabled = enabled) } },
            )
        },
    )
    formItem(
        anchorId = "tools.loop_guard_sensitivity",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_loop_guard)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_loop_guard_desc)) },
    ) {
        SegmentedPill(
            options = LoopGuardSensitivity.entries,
            selectedOption = sensitivity,
            onOptionSelected = { level -> vm.updateSettings { it.copy(loopGuardSensitivity = level.name) } },
            optionToString = { level ->
                when (level) {
                    LoopGuardSensitivity.STRICT -> stringResource(R.string.guard_sensitivity_strict)
                    LoopGuardSensitivity.STANDARD -> stringResource(R.string.guard_sensitivity_standard)
                    LoopGuardSensitivity.LOOSE -> stringResource(R.string.guard_sensitivity_loose)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = settings.loopGuardEnabled,
        )
    }
    if (settings.loopGuardEnabled) {
        formItem(anchorId = "tools.loop_guard_repeat_limit") {
            PersistedIntSetting(
                label = stringResource(R.string.setting_guardrails_loop_repeat_limit_label),
                value = settings.loopGuardRepeatLimit,
                range = 0..ToolCallLoopGuard.MAX_REPEAT_LIMIT,
                resetKey = settings.init,
                onCommit = { value -> vm.updateSettings { it.copy(loopGuardRepeatLimit = value) } },
                description = stringResource(R.string.setting_guardrails_loop_repeat_limit_desc),
            )
        }
        formItem(anchorId = "tools.loop_guard_failure_limit") {
            PersistedIntSetting(
                label = stringResource(R.string.setting_guardrails_loop_failure_limit_label),
                value = settings.loopGuardFailureRepeatLimit,
                range = 0..ToolCallLoopGuard.MAX_REPEAT_LIMIT,
                resetKey = settings.init,
                onCommit = { value -> vm.updateSettings { it.copy(loopGuardFailureRepeatLimit = value) } },
                description = stringResource(R.string.setting_guardrails_loop_failure_limit_desc),
            )
        }
    }
    item(
        anchorId = "tools.rule_reminder_enabled",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_desc)) },
        trailingContent = {
            Switch(
                checked = settings.ruleReminderEnabled,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(ruleReminderEnabled = enabled) } },
            )
        },
    )
    formItem(
        anchorId = "tools.rule_reminder_sensitivity",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_level)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_level_desc)) },
    ) {
        SegmentedPill(
            options = RuleReminderSensitivity.entries,
            selectedOption = parseRuleReminderSensitivity(settings.ruleReminderSensitivity),
            onOptionSelected = { level -> vm.updateSettings { it.copy(ruleReminderSensitivity = level.name) } },
            optionToString = { level ->
                when (level) {
                    RuleReminderSensitivity.STRICT -> stringResource(R.string.guard_sensitivity_strict)
                    RuleReminderSensitivity.STANDARD -> stringResource(R.string.guard_sensitivity_standard)
                    RuleReminderSensitivity.LOOSE -> stringResource(R.string.guard_sensitivity_loose)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = settings.ruleReminderEnabled,
        )
    }
    item(
        anchorId = "tools.workspace_turn_budget_chars",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_chars)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_chars_desc)) },
        trailingContent = {
            OutlinedNumberInput(
                value = settings.workspaceTurnBudgetChars / 1024,
                onValueChange = { kChars ->
                    vm.updateSettings { current ->
                        current.copy(workspaceTurnBudgetChars = if (kChars == 0) 0 else (kChars * 1024).coerceAtLeast(32_768))
                    }
                },
                label = stringResource(R.string.setting_page_guardrails_unit_kchars),
                modifier = Modifier.width(96.dp),
            )
        },
    )
    item(
        anchorId = "tools.workspace_turn_max_steps",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_steps)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_steps_desc)) },
        trailingContent = {
            OutlinedNumberInput(
                value = settings.workspaceTurnMaxSteps,
                onValueChange = { steps -> vm.updateSettings { current -> current.copy(workspaceTurnMaxSteps = steps) } },
                label = stringResource(R.string.setting_page_guardrails_unit_steps),
                modifier = Modifier.width(96.dp),
            )
        },
    )
}

/** SPEC IA-RoundA §2.6 折叠 4「后台任务与自动化运行」（自常规页护栏组与 Phone Use 速度段迁入）。 */
internal fun CardGroupScope.toolBackgroundAutomationFoldItems(settings: Settings, vm: SettingVM) {
    item(
        anchorId = "tools.subagent_max_concurrent",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_subagent_concurrency)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_subagent_concurrency_desc)) },
        trailingContent = {
            OutlinedNumberInput(
                value = settings.subagentMaxConcurrentRuns,
                onValueChange = { runs -> vm.updateSettings { current -> current.copy(subagentMaxConcurrentRuns = runs) } },
                label = stringResource(R.string.setting_page_guardrails_unit_runs),
                modifier = Modifier.width(96.dp),
            )
        },
    )
    item(
        anchorId = "tools.workspace_task_max_duration",
        headlineContent = { Text(stringResource(R.string.setting_page_guardrails_task_duration)) },
        supportingContent = { Text(stringResource(R.string.setting_page_guardrails_task_duration_desc)) },
        trailingContent = {
            OutlinedNumberInput(
                value = settings.workspaceTaskMaxDurationMinutes,
                onValueChange = { mins -> vm.updateSettings { current -> current.copy(workspaceTaskMaxDurationMinutes = mins) } },
                label = stringResource(R.string.setting_page_guardrails_unit_minutes),
                modifier = Modifier.width(96.dp),
            )
        },
    )
    item(
        anchorId = "tools.task_center_enabled",
        headlineContent = { Text(stringResource(R.string.setting_page_task_center_enabled)) },
        supportingContent = { Text(stringResource(R.string.setting_page_task_center_enabled_desc)) },
        trailingContent = {
            Switch(
                checked = settings.taskCenterEnabled,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(taskCenterEnabled = enabled) } },
            )
        },
    )
    item(
        anchorId = "tools.namespaced_notifications",
        headlineContent = { Text(stringResource(R.string.setting_page_namespaced_notifications)) },
        supportingContent = { Text(stringResource(R.string.setting_page_namespaced_notifications_desc)) },
        trailingContent = {
            Switch(
                checked = settings.namespacedNotifications,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(namespacedNotifications = enabled) } },
            )
        },
    )
    item(
        anchorId = "tools.dynamic_run_gate",
        headlineContent = { Text(stringResource(R.string.setting_page_dynamic_run_gate)) },
        supportingContent = { Text(stringResource(R.string.setting_page_dynamic_run_gate_desc)) },
        trailingContent = {
            Switch(
                checked = settings.dynamicRunGate,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(dynamicRunGate = enabled) } },
            )
        },
    )
    item(
        anchorId = "tools.kill_shell_on_cancel",
        headlineContent = { Text(stringResource(R.string.setting_page_kill_shell_on_run_cancel)) },
        supportingContent = { Text(stringResource(R.string.setting_page_kill_shell_on_run_cancel_desc)) },
        trailingContent = {
            Switch(
                checked = settings.killShellTasksOnRunCancel,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(killShellTasksOnRunCancel = enabled) } },
            )
        },
    )
    item(
        anchorId = "tools.workspace_task_notice_enabled",
        headlineContent = { Text(stringResource(R.string.setting_guardrails_bg_task_auto_resume_title)) },
        supportingContent = { Text(stringResource(R.string.setting_guardrails_bg_task_auto_resume_desc)) },
        trailingContent = {
            Switch(
                checked = settings.workspaceTaskNoticeEnabled,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(workspaceTaskNoticeEnabled = enabled) } },
            )
        },
    )
    item(
        anchorId = "tools.scheduled_headless_enabled",
        headlineContent = { Text(stringResource(R.string.setting_page_scheduled_headless)) },
        supportingContent = { Text(stringResource(R.string.setting_page_scheduled_headless_desc)) },
        trailingContent = {
            Switch(
                checked = settings.scheduledHeadlessEnabled,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(scheduledHeadlessEnabled = enabled) } },
            )
        },
    )
    if (PhoneUseManager.isSupported) {
        formItem(
            anchorId = "tools.phone_use_speed",
            headlineContent = { Text(stringResource(R.string.setting_phone_use_speed_title)) },
            supportingContent = {
                Text(
                    text = stringResource(
                        R.string.setting_phone_use_speed_timing,
                        settings.phoneUseSpeed.settleMillis,
                        settings.phoneUseSpeed.openAppMillis,
                    ),
                )
            },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PhoneUseSpeed.entries.forEach { speed ->
                    FilterChip(
                        selected = settings.phoneUseSpeed == speed,
                        onClick = { vm.updateSettings { it.copy(phoneUseSpeed = speed) } },
                        label = {
                            Text(
                                stringResource(
                                    when (speed) {
                                        PhoneUseSpeed.FAST -> R.string.setting_phone_use_speed_fast
                                        PhoneUseSpeed.STANDARD -> R.string.setting_phone_use_speed_standard
                                        PhoneUseSpeed.SLOW -> R.string.setting_phone_use_speed_slow
                                    }
                                )
                            )
                        },
                    )
                }
            }
        }
        item(
            anchorId = "tools.phone_use_turn_max_steps",
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_phone_use_steps)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_phone_use_steps_desc)) },
            trailingContent = {
                OutlinedNumberInput(
                    value = settings.phoneUseTurnMaxSteps,
                    onValueChange = { steps -> vm.updateSettings { current -> current.copy(phoneUseTurnMaxSteps = steps) } },
                    label = stringResource(R.string.setting_page_guardrails_unit_steps),
                    modifier = Modifier.width(96.dp),
                )
            },
        )
    }
}
