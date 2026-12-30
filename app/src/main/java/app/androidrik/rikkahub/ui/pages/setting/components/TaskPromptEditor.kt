package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState

/**
 * SPEC IA-RoundA §2.4：提示词紧凑行共用的 ModalBottomSheet 编辑器。
 * 编辑态逻辑原样沿用原 `PromptSettingItem`：`rememberPersistedTextFieldState` 本地权威、去抖单向写出；
 * 重置先同步本地权威态（作废旧去抖草稿）再落盘。宿主为 Sheet 内 Column + imePadding，不进 Lazy item。
 */
@Composable
fun TaskPromptEditorSheet(
    title: String,
    promptDescription: String,
    promptValue: String,
    defaultPrompt: String,
    onPromptChange: (String) -> Unit,
    onResetPrompt: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val promptState = rememberPersistedTextFieldState(
            externalValue = promptValue,
            onCommit = onPromptChange,
        )
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = promptDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                state = promptState,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 15),
            )
            TextButton(onClick = {
                if (promptState.text.toString() != defaultPrompt) {
                    promptState.setTextAndPlaceCursorAtEnd(defaultPrompt)
                }
                onResetPrompt()
            }) {
                Text(stringResource(R.string.setting_model_page_reset_to_default))
            }
        }
    }
}
