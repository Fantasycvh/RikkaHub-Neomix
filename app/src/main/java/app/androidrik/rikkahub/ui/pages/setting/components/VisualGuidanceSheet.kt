package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.MarkdownVisualGuidanceMode
import app.androidrik.rikkahub.data.datastore.VisualGuidanceGroups
import app.androidrik.rikkahub.ui.components.ui.AppSwitch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisualGuidanceSheet(
    initial: DisplaySetting,
    onDismiss: () -> Unit,
    onSave: (MarkdownVisualGuidanceMode, Boolean, VisualGuidanceGroups) -> Unit,
) {
    var mode by remember { mutableStateOf(initial.markdownVisualGuidanceMode) }
    var cards by remember { mutableStateOf(initial.enableVisualCardGuidance) }
    var groups by remember { mutableStateOf(initial.visualGuidanceGroups) }
    val rich = mode == MarkdownVisualGuidanceMode.RICH
    val web = initial.enableHtmlCards
    val state = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.visual_guidance_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = {
                    mode = MarkdownVisualGuidanceMode.OFF
                    cards = false
                    groups = VisualGuidanceGroups()
                }) { Text(stringResource(R.string.callout_reset)) }
                Button(onClick = { onSave(mode, cards, groups) }) { Text(stringResource(R.string.common_save)) }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Markdown", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((option, label) in listOf(
                        MarkdownVisualGuidanceMode.OFF to R.string.callout_off,
                        MarkdownVisualGuidanceMode.MODERATE to R.string.callout_moderate,
                        MarkdownVisualGuidanceMode.RICH to R.string.callout_rich,
                    )) {
                        FilterChip(mode == option, { mode = option }, { Text(stringResource(label)) })
                    }
                }
                Text(stringResource(R.string.callout_guide_desc), style = MaterialTheme.typography.bodySmall)
                GuidanceToggle(R.string.guide_callouts, groups.callouts,
                    mode != MarkdownVisualGuidanceMode.OFF && initial.calloutStyle != CalloutStyle.PLAIN) {
                    groups = groups.copy(callouts = it)
                }
                GuidanceToggle(R.string.guide_structured, groups.structured, rich) { groups = groups.copy(structured = it) }
                GuidanceToggle(R.string.guide_metrics, groups.dataMetrics, rich || web) { groups = groups.copy(dataMetrics = it) }
                HorizontalDivider()
                GuidanceToggle(R.string.setting_display_page_enable_visual_card_guidance_title, cards, web) { cards = it }
                Text(stringResource(R.string.guide_card_note), style = MaterialTheme.typography.bodySmall)
                GuidanceToggle(R.string.guide_html, groups.htmlSvgCards, web) { groups = groups.copy(htmlSvgCards = it) }
                GuidanceToggle(R.string.guide_edu, groups.interactiveEdu, web) { groups = groups.copy(interactiveEdu = it) }
            }
        }
    }
}

@Composable
private fun GuidanceToggle(label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        AppSwitch(checked, onChange, enabled = enabled, modifier = Modifier.testTag("guidance-$label"))
    }
}
