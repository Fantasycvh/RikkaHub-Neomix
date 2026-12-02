package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.AppearanceGradient
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.GradientDirection
import app.androidrik.rikkahub.ui.components.ui.Select

@Composable
fun BubbleMaterialEditor(title: String, initial: ChatBubble, onSave: (ChatBubble) -> Unit, onDismiss: () -> Unit, staticGlass: Boolean = false) {
    BubbleLayersEditor(title, initial, onSave, onDismiss, staticGlass)
}

@Composable
internal fun GradientEditor(value: AppearanceGradient, onChange: (AppearanceGradient) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        value.colors.forEachIndexed { index, color ->
            AppearanceColorField(stringResource(R.string.setting_bubble_gradient_color, index + 1), color, allowEmpty = false) { hex ->
                onChange(value.copy(colors = value.colors.mapIndexed { i, old -> if (i == index) hex.orEmpty() else old }))
            }
        }
        Select(options = GradientDirection.entries, selectedOption = value.direction,
            onOptionSelected = { onChange(value.copy(direction = it)) },
            optionToString = {
                stringResource(
                    when (it) {
                        GradientDirection.HORIZONTAL -> R.string.setting_bubble_gradient_horizontal
                        GradientDirection.VERTICAL -> R.string.setting_bubble_gradient_vertical
                        GradientDirection.DIAGONAL -> R.string.setting_bubble_gradient_diagonal
                    }
                )
            })
    }
}

@Composable
internal fun AppearanceColorField(label: String, value: String?, allowEmpty: Boolean = true, onChange: (String?) -> Unit) {
    OutlinedTextField(value = value.orEmpty(), onValueChange = { onChange(it.takeIf(String::isNotEmpty)) },
        label = { Text(label) }, placeholder = { Text("#RRGGBB") }, singleLine = true,
        isError = !isAppearanceHex(value, allowEmpty), modifier = Modifier.fillMaxWidth())
}

internal fun isAppearanceHex(value: String?, allowEmpty: Boolean = true): Boolean =
    if (value.isNullOrEmpty()) allowEmpty else Regex("#[0-9a-fA-F]{6}").matches(value)

@Composable
internal fun BubbleMaterial.label(): String = stringResource(
    when (this) {
        BubbleMaterial.SOLID -> R.string.setting_bubble_material_solid
        BubbleMaterial.GRADIENT -> R.string.setting_bubble_material_gradient
        BubbleMaterial.PATTERN -> R.string.setting_bubble_material_pattern
        BubbleMaterial.NOISE -> R.string.setting_bubble_material_noise
        BubbleMaterial.GLASS -> R.string.setting_bubble_material_glass
    }
)
