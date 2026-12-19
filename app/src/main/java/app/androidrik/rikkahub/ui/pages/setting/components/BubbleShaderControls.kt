package app.androidrik.rikkahub.ui.pages.setting.components

import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.BubbleShaderStyle
import app.androidrik.rikkahub.data.model.BubbleShaderTemplate
import app.androidrik.rikkahub.ui.components.ui.Select

/** The enclosing editor owns the raw draft, including incomplete color input. */
@Composable
internal fun BubbleShaderControls(value: BubbleShaderStyle, onChange: (BubbleShaderStyle) -> Unit) {
    Select(options = BubbleShaderTemplate.entries, selectedOption = value.template,
        onOptionSelected = { onChange(value.copy(template = it)) },
        optionToString = {
            stringResource(
                when (it) {
                    BubbleShaderTemplate.AURORA -> R.string.setting_shader_aurora
                    BubbleShaderTemplate.MARBLE -> R.string.setting_shader_marble
                    BubbleShaderTemplate.IRIDESCENT -> R.string.setting_shader_iridescent
                    BubbleShaderTemplate.RIPPLES -> R.string.setting_shader_ripples
                }
            )
        })
    value.colors.forEachIndexed { index, color ->
        AppearanceColorField(stringResource(R.string.setting_shader_color_n, index + 1), color, allowEmpty = false) { hex ->
            onChange(value.copy(colors = value.colors.mapIndexed { i, old -> if (i == index) hex.orEmpty() else old }))
        }
    }
    ShaderParameter(stringResource(R.string.setting_shader_scale), "${value.scaleDp.toInt()} dp", value.scaleDp, 32f..512f) { onChange(value.copy(scaleDp = it)) }
    ShaderParameter(stringResource(R.string.setting_shader_rotation), "${value.angleDegrees.toInt()}°", value.angleDegrees, 0f..360f) { onChange(value.copy(angleDegrees = it)) }
    ShaderParameter(stringResource(R.string.setting_shader_contrast), "${(value.contrast * 100).toInt()}%", value.contrast, 0f..2f) { onChange(value.copy(contrast = it)) }
    ShaderParameter(stringResource(R.string.setting_shader_warp), "${(value.warp * 100).toInt()}%", value.warp, 0f..2f) { onChange(value.copy(warp = it)) }
    ShaderParameter(stringResource(R.string.setting_shader_phase), "${(value.phase * 100).toInt()}%", value.phase, 0f..1f) { onChange(value.copy(phase = it)) }
    Text(stringResource(R.string.setting_shader_phase_hint))
    TextButton(onClick = { onChange(BubbleShaderStyle.defaults(value.template)) }) { Text(stringResource(R.string.setting_shader_reset)) }
}

@Composable
private fun ShaderParameter(label: String, text: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text("$label: $text")
    Slider(value, onValueChange = onChange, valueRange = range,
        modifier = Modifier.semantics { contentDescription = "Shader $label" })
}
