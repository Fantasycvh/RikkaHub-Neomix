package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton

@Composable
internal fun ConversationSystemPromptSheet(
    customSystemPrompt: String?,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ConversationMetadataTextSheet(
        title = stringResource(R.string.chat_page_conversation_system_prompt),
        label = stringResource(R.string.chat_page_conversation_system_prompt_hint),
        initialValue = customSystemPrompt,
        onSave = onSave,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun ConversationGoalSheet(
    goal: String?,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ConversationMetadataTextSheet(
        title = stringResource(R.string.chat_page_conversation_goal),
        label = stringResource(R.string.chat_page_conversation_goal_hint),
        initialValue = goal,
        onSave = onSave,
        onDismiss = onDismiss,
    )
}

/**
 * 可复用的对话元信息文本编辑内容（Batch B2）：
 * 由外层 `AppModalBottomSheet`（`ConversationMetadataTextSheet` 或 `ChatConfigSheet` 子页）提供
 * `imePadding().verticalScroll(...)` 宿主容器。
 */
@Composable
internal fun ConversationMetadataTextContent(
    label: String,
    initialValue: String?,
    onSave: (String?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 不写 saved state：整段会话系统提示词可能很大，切后台时 Bundle 放不下会崩
    // （上游 #2426）。保存按钮本身负责落库，不需要靠 saved state 恢复。
    val textState = remember { TextFieldState(initialText = initialValue.orEmpty()) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppOutlinedTextField(
            state = textState,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(label) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!initialValue.isNullOrBlank()) {
                AppTextButton(
                    onClick = {
                        textState.setTextAndPlaceCursorAtEnd("")
                        onSave(null)
                    },
                ) {
                    Text(stringResource(R.string.chat_page_conversation_system_prompt_clear))
                }
            }
            AppTextButton(onClick = onCancel) {
                Text(stringResource(R.string.chat_page_cancel))
            }
            AppButton(
                onClick = {
                    onSave(textState.text.toString().ifBlank { null })
                },
            ) {
                Text(stringResource(R.string.chat_page_conversation_system_prompt_save))
            }
        }
    }
}

/**
 * IME 合规单层底部编辑表（AGENTS.md 规则 2/4）：
 * `Column + imePadding().verticalScroll()` + `remember` 的 `TextFieldState`（非 Lazy 宿主，无回声写回；
 * 大文本不写 saved state，避免 `TransactionTooLargeException`）。
 */
@Composable
private fun ConversationMetadataTextSheet(
    title: String,
    label: String,
    initialValue: String?,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AppModalBottomSheet(onDismissRequest = onDismiss) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            ConversationMetadataTextContent(
                label = label,
                initialValue = initialValue,
                onSave = { value ->
                    onSave(value)
                    onDismiss()
                },
                onCancel = onDismiss,
            )
        }
    }
}
