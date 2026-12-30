package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.hooks.rememberSyncedPersistedTextFieldState
import kotlin.math.roundToInt

internal val MODEL_CARD_SCALE_PERCENT_RANGE = 75..150

/**
 * 数值设置项：文本输入 + 提交时按 [range] 钳制落库。
 * 输入过程中允许中间态（如空串、超范围）不落库，只在解析成功且非空时提交。
 */
@Composable
internal fun NumericSettingField(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    resetKey: Any? = Unit,
) {
    val inputState = rememberSyncedPersistedTextFieldState(
        externalValue = value,
        format = { it.toString() },
        parse = { raw -> raw.trim().toIntOrNull()?.takeIf { it in range } },
        onCommit = onValueChange,
        resetKey = resetKey,
    )
    val typedText = inputState.text.toString()
    val parsed = typedText.trim().toIntOrNull()
    val isOutOfRange = typedText.isNotBlank() && (parsed == null || parsed !in range)

    OutlinedTextField(
        state = inputState,
        label = { Text(label) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = isOutOfRange,
        supportingText = {
            Text(stringResource(R.string.compress_preset_range_hint, range.first, range.last))
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 数值设置项（滑杆 + 可填写）：滑杆拖拽即时预览、松手落库；文本框走本地权威 `TextFieldState`
 * 去抖提交并忽略自身写回回声，仅外部滑杆/预设变更时回填。
 */
@Composable
internal fun SliderSettingField(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    resetKey: Any? = Unit,
) {
    var dragValue by remember(value) { mutableStateOf<Int?>(null) }
    val inputState = rememberSyncedPersistedTextFieldState(
        externalValue = value,
        format = { it.toString() },
        parse = { raw -> raw.trim().toIntOrNull()?.takeIf { it in range } },
        onCommit = onValueChange,
        resetKey = resetKey,
    )
    val typedText = inputState.text.toString()
    val parsed = typedText.trim().toIntOrNull()
    val isOutOfRange = typedText.isNotBlank() && (parsed == null || parsed !in range)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${dragValue ?: value}%",
                style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                color = if (dragValue != null) {
                    androidx.compose.material3.MaterialTheme.colorScheme.primary
                } else {
                    androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Slider(
            value = (dragValue ?: value).toFloat(),
            onValueChange = { dragValue = it.roundToInt().coerceIn(range.first, range.last) },
            onValueChangeFinished = {
                dragValue?.let(onValueChange)
                dragValue = null
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = inputState,
            isError = isOutOfRange,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            suffix = { Text("%") },
            supportingText = {
                Text(stringResource(R.string.compress_preset_range_hint, range.first, range.last))
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
