package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.CalloutAppearanceConfig
import app.androidrik.rikkahub.data.datastore.CalloutCollapsePolicy
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.MarkdownVisualGuidanceMode
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.ui.AppSlider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlin.math.roundToInt

@Composable
private fun <T> Choices(title: Int, current: T, labels: Map<T, Int>, change: (T) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEach { (option, label) ->
            FilterChip(current == option, { change(option) }, { Text(stringResource(label)) })
        }
    }
}

@Composable
private fun Toggle(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        AppSwitch(checked, change)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalloutStyleCustomSheet(
    initial: DisplaySetting,
    onDismiss: () -> Unit,
    onSave: (CalloutStyle, CalloutAppearanceConfig, MarkdownVisualGuidanceMode) -> Unit,
) {
    var style by remember { mutableStateOf(initial.calloutStyle) }
    var config by remember { mutableStateOf(initial.calloutConfig) }
    var mode by remember { mutableStateOf(initial.markdownVisualGuidanceMode) }
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.callout_settings), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = {
                    style = CalloutStyle.SOFT_CARD
                    config = CalloutAppearanceConfig()
                    mode = MarkdownVisualGuidanceMode.OFF
                }) { Text(stringResource(R.string.callout_reset)) }
                Button(onClick = { onSave(style, config, mode) }) { Text(stringResource(R.string.common_save)) }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val preview = initial.copy(calloutStyle = style, calloutConfig = config)
                CompositionLocalProvider(LocalSettings provides LocalSettings.current.copy(displaySetting = preview)) {
                    MarkdownBlock("> [!tip]\n> ${stringResource(R.string.callout_preview)}\n\n" +
                        "> [!example]- ${stringResource(R.string.callout_more)}\n> ${stringResource(R.string.callout_detail)}")
                }
                Choices(R.string.callout_style, style, mapOf(
                    CalloutStyle.SOFT_CARD to R.string.callout_soft_card,
                    CalloutStyle.LEFT_BAR to R.string.callout_left_bar,
                    CalloutStyle.COMPACT_INLINE to R.string.callout_compact_inline,
                    CalloutStyle.PLAIN to R.string.callout_plain,
                )) { style = it }
                if (style != CalloutStyle.PLAIN) {
                    Toggle(R.string.callout_icon, config.showHeaderIcon) { config = config.copy(showHeaderIcon = it) }
                }
                if (style == CalloutStyle.SOFT_CARD) {
                    Toggle(R.string.callout_border, config.showBorder) { config = config.copy(showBorder = it) }
                    Toggle(R.string.callout_skin, config.cornerRadiusDp == null) {
                        config = config.copy(cornerRadiusDp = if (it) null else 14f)
                    }
                    config.cornerRadiusDp?.let { radius ->
                        Text("${stringResource(R.string.callout_radius)}  ${radius.roundToInt()} dp")
                        AppSlider(value = radius, onValueChange = { config = config.copy(cornerRadiusDp = it) }, valueRange = 0f..32f)
                    }
                }
                if (style == CalloutStyle.SOFT_CARD || style == CalloutStyle.COMPACT_INLINE) {
                    Text("${stringResource(R.string.callout_intensity)}  ${(config.backgroundIntensity * 100).roundToInt()}%")
                    AppSlider(value = config.backgroundIntensity,
                        onValueChange = { config = config.copy(backgroundIntensity = it) }, valueRange = 0f..1.5f)
                }
                Choices(R.string.callout_fold, config.collapsePolicy, mapOf(
                    CalloutCollapsePolicy.FOLLOW_MARKDOWN to R.string.callout_follow,
                    CalloutCollapsePolicy.EXPAND_ALL to R.string.callout_expand,
                    CalloutCollapsePolicy.COLLAPSE_ALL to R.string.callout_collapse,
                )) { config = config.copy(collapsePolicy = it) }
                Choices(R.string.callout_guidance, mode, mapOf(
                    MarkdownVisualGuidanceMode.OFF to R.string.callout_off,
                    MarkdownVisualGuidanceMode.MODERATE to R.string.callout_moderate,
                    MarkdownVisualGuidanceMode.RICH to R.string.callout_rich,
                )) { mode = it }
                Text(stringResource(R.string.callout_guide_desc), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
