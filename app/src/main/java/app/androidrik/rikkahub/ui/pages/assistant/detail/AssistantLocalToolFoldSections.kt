package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup

/**
 * SPEC IA-RoundA §3.2：「本地工具与审批」的 4 个助手级同级折叠成员（纯 CardGroupScope 构建函数）。
 * 全部写回仍走宿主传入的 [onUpdate] / [onToggleLocalTool]，不触碰设备级 DisplaySetting。
 */
internal fun CardGroupScope.localToolAssistantFoldItems(
    assistant: Assistant,
    phoneUseEnabled: Boolean,
    phoneUseServiceOn: Boolean,
    phoneUseServiceStopped: Boolean,
    activeFold: String?,
    onActiveFoldChange: (String?) -> Unit,
    expressionTitle: String,
    expressionHint: String,
    planTitle: String,
    planHint: String,
    taskFoldTitle: String,
    taskFoldHint: String,
    phoneAssistantTitle: String,
    phoneAssistantHint: String,
    onToggleLocalTool: (LocalToolOption, Boolean) -> Unit,
    onUpdate: (Assistant) -> Unit,
) {
    settingAdvancedGroup(
        title = expressionTitle,
        hint = expressionHint,
        foldId = "assistant.tools.expression_script",
        expanded = activeFold == "assistant.tools.expression_script",
        onToggle = { open -> onActiveFoldChange(if (open) "assistant.tools.expression_script" else null) },
    ) {
        item(
            anchorId = "assistant.tool.tts",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_tts_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_tts_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.Tts),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.Tts, it) },
                )
            },
        )
        item(
            anchorId = "assistant.tool.javascript_engine",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.JavascriptEngine),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.JavascriptEngine, it) },
                )
            },
        )
        item(
            anchorId = "assistant.tool.chart_display",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_chart_display_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_chart_display_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.ChartDisplay),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.ChartDisplay, it) },
                )
            },
        )
        item(
            anchorId = "assistant.tool.screen_time",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_screen_time_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_screen_time_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.ScreenTime),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.ScreenTime, it) },
                )
            },
        )
    }
    settingAdvancedGroup(
        title = planTitle,
        hint = planHint,
        foldId = "assistant.tools.plan_goal",
        expanded = activeFold == "assistant.tools.plan_goal",
        onToggle = { open -> onActiveFoldChange(if (open) "assistant.tools.plan_goal" else null) },
    ) {
        item(
            anchorId = "assistant.tool.todo_plan",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_todo_plan_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_todo_plan_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.TodoPlan),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.TodoPlan, it) },
                )
            },
        )
        item(
            anchorId = "assistant.tool.goal",
            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_goal_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_goal_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.localTools.contains(LocalToolOption.Goal),
                    onCheckedChange = { onToggleLocalTool(LocalToolOption.Goal, it) },
                )
            },
        )
    }
    settingAdvancedGroup(
        title = taskFoldTitle,
        hint = taskFoldHint,
        foldId = "assistant.tools.task_manage",
        expanded = activeFold == "assistant.tools.task_manage",
        onToggle = { open -> onActiveFoldChange(if (open) "assistant.tools.task_manage" else null) },
    ) {
        item(
            anchorId = "assistant.tool.task_manage",
            headlineContent = { Text(stringResource(R.string.assistant_page_task_manage_title)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_task_manage_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.taskManageEnabled,
                    onCheckedChange = { onUpdate(assistant.copy(taskManageEnabled = it)) },
                )
            },
        )
        item(
            anchorId = "assistant.tool.task_create_approval",
            headlineContent = { Text(stringResource(R.string.assistant_page_task_manage_create_approval)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_task_manage_create_approval_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.taskCreateApproval,
                    onCheckedChange = { onUpdate(assistant.copy(taskCreateApproval = it)) },
                    enabled = assistant.taskManageEnabled,
                )
            },
        )
        item(
            anchorId = "assistant.tool.task_modify_approval",
            headlineContent = { Text(stringResource(R.string.assistant_page_task_manage_modify_approval)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_task_manage_modify_approval_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.taskModifyApproval,
                    onCheckedChange = { onUpdate(assistant.copy(taskModifyApproval = it)) },
                    enabled = assistant.taskManageEnabled,
                )
            },
        )
        item(
            anchorId = "assistant.tool.task_delete_approval",
            headlineContent = { Text(stringResource(R.string.assistant_page_task_manage_delete_approval)) },
            supportingContent = { Text(stringResource(R.string.assistant_page_task_manage_delete_approval_desc)) },
            trailingContent = {
                Switch(
                    checked = assistant.taskDeleteApproval,
                    onCheckedChange = { onUpdate(assistant.copy(taskDeleteApproval = it)) },
                    enabled = assistant.taskManageEnabled,
                )
            },
        )
    }
    if (PhoneUseManager.isSupported) {
        settingAdvancedGroup(
            title = phoneAssistantTitle,
            hint = phoneAssistantHint,
            foldId = "assistant.tools.phone_use_assistant",
            expanded = activeFold == "assistant.tools.phone_use_assistant",
            onToggle = { open -> onActiveFoldChange(if (open) "assistant.tools.phone_use_assistant" else null) },
        ) {
            item(
                anchorId = "assistant.tool.phone_use",
                headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_title)) },
                supportingContent = {
                    Column {
                        Text(stringResource(R.string.assistant_page_local_tools_phone_use_desc))
                        Text(
                            text = stringResource(R.string.assistant_page_local_tools_phone_use_interactive_only),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (phoneUseEnabled && !phoneUseServiceOn) {
                            Text(
                                text = stringResource(
                                    if (phoneUseServiceStopped) {
                                        R.string.assistant_page_local_tools_phone_use_service_stopped
                                    } else {
                                        R.string.assistant_page_local_tools_phone_use_service_off
                                    }
                                ),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                trailingContent = {
                    Switch(
                        checked = phoneUseEnabled,
                        onCheckedChange = { onToggleLocalTool(LocalToolOption.PhoneUse, it) },
                    )
                },
            )
            if (phoneUseEnabled) {
                item(
                    anchorId = "assistant.tool.phone_use_approval",
                    headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_approval_title)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_approval_desc)) },
                    trailingContent = {
                        Switch(
                            checked = assistant.phoneUseApproval,
                            onCheckedChange = { onUpdate(assistant.copy(phoneUseApproval = it)) },
                        )
                    },
                )
            }
        }
    }
}
