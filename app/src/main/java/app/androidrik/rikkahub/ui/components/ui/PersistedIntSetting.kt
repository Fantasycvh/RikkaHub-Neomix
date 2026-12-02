package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.PERSISTED_TEXT_COMMIT_DEBOUNCE_MS

/** The caller commits a single field through an AppScope-backed transform. */
@Composable
fun PersistedIntSetting(
    label: String,
    value: Int,
    range: IntRange,
    resetKey: Any?,
    onCommit: (Int) -> Unit,
    description: String? = null,
    debounceMillis: Long = PERSISTED_TEXT_COMMIT_DEBOUNCE_MS,
) {
    val state = rememberPersistedTextFieldState(
        externalValue = value.toString(),
        resetKey = resetKey,
        debounceMillis = debounceMillis,
        onCommit = { text -> text.toIntOrNull()?.takeIf { it in range }?.let(onCommit) },
    )
    val valid = state.text.toString().toIntOrNull()?.let { it in range } == true
    AppOutlinedTextField(
        state = state,
        label = { Text(label) },
        isError = !valid,
        supportingText = {
            Text(
                if (!valid) stringResource(R.string.persisted_int_setting_range_error, range.first, range.last)
                else description ?: "${range.first}～${range.last}",
            )
        },
        inputTransformation = InputTransformation {
            if (length > 10 || !asCharSequence().all(Char::isDigit)) revertAllChanges()
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        lineLimits = TextFieldLineLimits.SingleLine,
        modifier = Modifier.fillMaxWidth(),
    )
}
