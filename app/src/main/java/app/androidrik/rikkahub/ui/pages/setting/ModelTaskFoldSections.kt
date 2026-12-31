package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ai.ModelListState
import app.androidrik.rikkahub.ui.components.ai.ReasoningButton
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01

/** SPEC IA-RoundA §2.4 折叠 1「标题生成」成员行（DSL 扩展，写回回调与原实现一致）。 */
internal fun CardGroupScope.titleGenerationFoldItems(
    settings: Settings,
    vm: SettingVM,
    titleModelState: ModelListState,
    onEditPrompt: () -> Unit,
) {
    item(
        anchorId = "model.enable_auto_title",
        headlineContent = { Text(stringResource(R.string.setting_model_page_enable_auto_title)) },
        supportingContent = { Text(stringResource(R.string.setting_model_page_enable_auto_title_desc)) },
        trailingContent = {
            Switch(
                checked = settings.enableAutoTitle,
                onCheckedChange = { vm.updateSettings { current -> current.copy(enableAutoTitle = it) } },
            )
        },
    )
    if (settings.enableAutoTitle) {
        compactModelRow(
            anchorId = "model.title_model",
            titleRes = R.string.setting_model_page_title_model,
            state = titleModelState,
            onClear = { vm.updateSettings { current -> current.copy(titleModelId = null) } },
        )
    }
    promptRow(
        anchorId = "model.title_prompt",
        titleRes = R.string.setting_prompt_row_title,
        isDefault = settings.titlePrompt == app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT,
        onClick = onEditPrompt,
    )
}

/** SPEC IA-RoundA §2.4 折叠 2「聊天建议」成员行。 */
internal fun CardGroupScope.suggestionFoldItems(
    settings: Settings,
    vm: SettingVM,
    suggestionModelState: ModelListState,
    onEditPrompt: () -> Unit,
) {
    item(
        anchorId = "model.enable_suggestion",
        headlineContent = { Text(stringResource(R.string.setting_model_page_enable_suggestion)) },
        supportingContent = { Text(stringResource(R.string.setting_model_page_suggestion_model_desc)) },
        trailingContent = {
            Switch(
                checked = settings.enableSuggestion,
                onCheckedChange = { enabled -> vm.updateSettings { current -> current.copy(enableSuggestion = enabled) } },
            )
        },
    )
    if (settings.enableSuggestion) {
        compactModelRow(
            anchorId = "model.suggestion_model",
            titleRes = R.string.setting_model_page_suggestion_model,
            state = suggestionModelState,
            onClear = { vm.updateSettings { current -> current.copy(suggestionModelId = null) } },
        )
    }
    promptRow(
        anchorId = "model.suggestion_prompt",
        titleRes = R.string.setting_prompt_row_suggestion,
        isDefault = settings.suggestionPrompt == app.androidrik.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT,
        onClick = onEditPrompt,
    )
}

/** SPEC IA-RoundA §2.4 折叠 3「翻译」成员行（翻译推理强度就近放回翻译组）。 */
internal fun CardGroupScope.translateFoldItems(
    settings: Settings,
    vm: SettingVM,
    translateModelState: ModelListState,
    onEditPrompt: () -> Unit,
) {
    compactModelRow("model.translate_model", R.string.setting_model_page_translate_model, translateModelState)
    item(
        anchorId = "model.translate_thinking_budget",
        headlineContent = { Text(stringResource(R.string.assistant_page_thinking_budget)) },
        trailingContent = {
            ReasoningButton(
                reasoningLevel = ReasoningLevel.fromBudgetTokens(settings.translateThinkingBudget),
                onUpdateReasoningLevel = { level ->
                    vm.updateSettings { current -> current.copy(translateThinkingBudget = level.budgetTokens) }
                },
            )
        },
    )
    promptRow(
        anchorId = "model.translate_prompt",
        titleRes = R.string.setting_prompt_row_translate,
        isDefault = settings.translatePrompt == app.androidrik.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT,
        onClick = onEditPrompt,
    )
}

internal fun CardGroupScope.compactModelRow(
    anchorId: String,
    titleRes: Int,
    state: ModelListState,
    onClear: (() -> Unit)? = null,
    emptyTextRes: Int = R.string.model_list_select_model,
) {
    item(
        anchorId = anchorId,
        onClick = { state.open() },
        headlineContent = { Text(stringResource(titleRes)) },
        supportingContent = {
            Text(
                text = state.currentModel?.displayName ?: stringResource(emptyTextRes),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onClear != null && state.currentModel != null) {
                    IconButton(onClick = onClear, modifier = Modifier.size(20.dp)) {
                        Icon(HugeIcons.Cancel01, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                } else {
                    Icon(HugeIcons.ArrowRight01, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        },
    )
}

internal fun CardGroupScope.promptRow(
    anchorId: String,
    titleRes: Int,
    isDefault: Boolean,
    onClick: () -> Unit,
) {
    item(
        anchorId = anchorId,
        onClick = onClick,
        headlineContent = { Text(stringResource(titleRes)) },
        trailingValue = {
            CardGroupValueChip(
                text = stringResource(if (isDefault) R.string.setting_prompt_chip_default else R.string.setting_prompt_chip_modified)
            )
        },
    )
}
