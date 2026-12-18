package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.AppearanceGradient
import app.androidrik.rikkahub.ui.theme.toBrush
import me.rerere.bettertext.text.BetterText

@Composable
fun TypographyGradientEditor(initial: AppearanceGradient?, onSave: (AppearanceGradient?) -> Unit, onDismiss: () -> Unit) {
    var enabled by remember { mutableStateOf(initial != null) }
    var draft by remember { mutableStateOf(initial ?: AppearanceGradient()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_chat_appearance_typography_gradient), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.setting_typography_gradient_enable))
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            BetterText(stringResource(R.string.setting_typography_gradient_preview), style = if (enabled)
                MaterialTheme.typography.titleLarge.copy(brush = draft.normalized().toBrush())
                else MaterialTheme.typography.titleLarge)
            if (enabled) GradientEditor(draft) { draft = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                Button(enabled = !enabled || draft.colors.all { isAppearanceHex(it, false) },
                    onClick = { onSave(if (enabled) draft.normalized() else null) }) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
}
