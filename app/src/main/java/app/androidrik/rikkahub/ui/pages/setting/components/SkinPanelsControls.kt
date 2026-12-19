package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.theme.AppSkinPanelSurface

@Composable
internal fun SkinPanelsControls(value: AppSkin, onChange: (AppSkin) -> Unit) {
    var editing by remember { mutableStateOf<AppSkinPanelSlot?>(null) }
    Text(stringResource(R.string.setting_panels_section_title), style = MaterialTheme.typography.titleMedium)
    Select(options = listOf<TopBarChromeStyle?>(null) + TopBarChromeStyle.entries,
        selectedOption = value.topBar.mode, onOptionSelected = { onChange(value.copy(topBar = value.topBar.copy(mode = it))) },
        optionToString = {
            stringResource(
                when (it) {
                    null -> R.string.setting_panels_topbar_follow
                    TopBarChromeStyle.FULL_BAR -> R.string.setting_panels_topbar_full
                    TopBarChromeStyle.CAPSULES -> R.string.setting_panels_topbar_capsules
                }
            )
        })
    AppSkinPanelSlot.entries.forEach { slot ->
        AppTextButton(onClick = { editing = slot }) { Text(stringResource(R.string.setting_panels_edit_slot, slot.label())) }
    }
    editing?.let { slot -> SkinPanelEditor(slot.label(), value.panel(slot), onSave = { panel ->
        onChange(value.withPanel(slot, panel)); editing = null
    }, onDismiss = { editing = null }) }
}

@Composable
internal fun SkinPanelEditor(title: String, initial: AppSkinPanel, onSave: (AppSkinPanel) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(initial.normalized()) }
    var materialEditor by remember { mutableStateOf(false) }
    val valid = isAppearanceHex(draft.contentColorHex) && ((draft.borderWidthDp ?: 0f) == 0f || isAppearanceHex(draft.borderColorHex))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_panels_edit_slot, title), style = MaterialTheme.typography.titleLarge)
            AppSkinPanelSurface(draft.normalized(), Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy((draft.gapDp ?: 8f).dp)) {
                    Text("$title · Preview", style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.setting_panels_preview_text))
                    AppButton(onClick = {}) { Text(stringResource(R.string.setting_panels_preview_action)) }
                }
            }
            Text(stringResource(if (draft.background == null) R.string.setting_panels_bg_follow else R.string.setting_panels_bg_custom))
            Row {
                AppTextButton(onClick = { materialEditor = true }) { Text(stringResource(R.string.setting_panels_edit_bg)) }
                AppTextButton(enabled = draft.background != null, onClick = { draft = draft.copy(background = null) }) { Text(stringResource(R.string.setting_panels_use_original_bg)) }
            }
            Text(stringResource(R.string.setting_panels_bg_hint))
            PanelToggle(stringResource(R.string.setting_panels_custom_radius), draft.radiusDp != null) { draft = draft.copy(radiusDp = if (it) 16f else null) }
            draft.radiusDp?.let { radius -> PanelSlider(stringResource(R.string.setting_panels_radius), radius, 0f..48f) { draft = draft.copy(radiusDp = it) } }
            AppearanceColorField(stringResource(R.string.setting_panels_text_color), draft.contentColorHex) { draft = draft.copy(contentColorHex = it) }
            PanelToggle(stringResource(R.string.setting_panels_custom_border), draft.borderWidthDp != null) { draft = draft.copy(borderWidthDp = if (it) 1f else null) }
            draft.borderWidthDp?.let { width ->
                PanelSlider(stringResource(R.string.setting_panels_border_width), width, 0f..4f) { draft = draft.copy(borderWidthDp = it) }
                AppearanceColorField(stringResource(R.string.setting_panels_border_color), draft.borderColorHex) { draft = draft.copy(borderColorHex = it) }
            }
            PanelToggle(stringResource(R.string.setting_panels_custom_padding), draft.paddingHorizontalDp != null || draft.paddingVerticalDp != null) {
                draft = draft.copy(paddingHorizontalDp = if (it) 12f else null, paddingVerticalDp = if (it) 8f else null)
            }
            draft.paddingHorizontalDp?.let { padding -> PanelSlider(stringResource(R.string.setting_panels_padding_h), padding, 0f..32f) { draft = draft.copy(paddingHorizontalDp = it) } }
            draft.paddingVerticalDp?.let { padding -> PanelSlider(stringResource(R.string.setting_panels_padding_v), padding, 0f..24f) { draft = draft.copy(paddingVerticalDp = it) } }
            PanelToggle(stringResource(R.string.setting_panels_custom_gap), draft.gapDp != null) { draft = draft.copy(gapDp = if (it) 8f else null) }
            draft.gapDp?.let { gap -> PanelSlider(stringResource(R.string.setting_panels_gap), gap, 0f..24f) { draft = draft.copy(gapDp = it) } }
            AppTextButton(onClick = { draft = AppSkinPanel() }) { Text(stringResource(R.string.setting_panels_reset_slot)) }
            Row {
                AppTextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                AppButton(enabled = valid, onClick = { onSave(draft.normalized()) }) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
    if (materialEditor) BubbleMaterialEditor(stringResource(R.string.setting_panels_bg_editor_title, title), draft.background ?: ChatBubble(),
        onSave = { draft = draft.copy(background = it); materialEditor = false },
        onDismiss = { materialEditor = false }, staticGlass = true)
}

@Composable
private fun PanelToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label); Switch(value, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}
@Composable
private fun PanelSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text("$label: ${"%.1f".format(value)}")
    Slider(value, onValueChange = onChange, valueRange = range, modifier = Modifier.semantics { contentDescription = label })
}
@Composable
private fun AppSkinPanelSlot.label(): String = stringResource(
    when (this) {
        AppSkinPanelSlot.TOP_BAR -> R.string.setting_panels_slot_topbar
        AppSkinPanelSlot.DRAWER -> R.string.setting_panels_slot_drawer
        AppSkinPanelSlot.DRAWER_ITEM -> R.string.setting_panels_slot_drawer_item
        AppSkinPanelSlot.REASONING -> R.string.setting_panels_slot_reasoning
        AppSkinPanelSlot.TOOL -> R.string.setting_panels_slot_tool
    }
)
