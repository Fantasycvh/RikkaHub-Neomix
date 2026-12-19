package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.AppSkinComponentOverrides
import app.androidrik.rikkahub.data.model.ButtonStyle
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.data.model.LoadingStyle
import app.androidrik.rikkahub.data.model.MenuStyle
import app.androidrik.rikkahub.data.model.ProgressStyle
import app.androidrik.rikkahub.data.model.SegmentedStyle
import app.androidrik.rikkahub.data.model.ShapeMorphStyle
import app.androidrik.rikkahub.data.model.SliderStyle
import app.androidrik.rikkahub.data.model.SwitchStyle
import app.androidrik.rikkahub.data.model.ToolbarStyle
import app.androidrik.rikkahub.ui.components.ui.Select

@Composable
internal fun SkinComponentOverridesControls(
    components: AppSkinComponentOverrides,
    onChange: (AppSkinComponentOverrides) -> Unit,
) {
    Text(stringResource(R.string.setting_skin_components_title), style = MaterialTheme.typography.titleMedium)
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_progress),
        options = ProgressStyle.entries,
        selected = components.progress,
        onSelect = { onChange(components.copy(progress = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ProgressStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ProgressStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ProgressStyle.MINIMAL -> R.string.setting_skin_style_minimal
                    ProgressStyle.ENGINEERING -> R.string.setting_skin_style_engineering
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_loading),
        options = LoadingStyle.entries,
        selected = components.loading,
        onSelect = { onChange(components.copy(loading = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    LoadingStyle.CLASSIC -> R.string.setting_skin_style_classic
                    LoadingStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    LoadingStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_button),
        options = ButtonStyle.entries,
        selected = components.button,
        onSelect = { onChange(components.copy(button = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ButtonStyle.STANDARD -> R.string.setting_skin_style_standard
                    ButtonStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ButtonStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_segmented),
        options = SegmentedStyle.entries,
        selected = components.segmented,
        onSelect = { onChange(components.copy(segmented = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    SegmentedStyle.CLASSIC -> R.string.setting_skin_style_classic
                    SegmentedStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    SegmentedStyle.HYPER_OS -> R.string.setting_skin_style_hyper_os
                    SegmentedStyle.IOS -> R.string.setting_skin_style_ios
                    SegmentedStyle.MINIMAL -> R.string.setting_skin_style_minimal
                    SegmentedStyle.ENGINEERING -> R.string.setting_skin_style_engineering
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_menu),
        options = MenuStyle.entries,
        selected = components.menu,
        onSelect = { onChange(components.copy(menu = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    MenuStyle.CLASSIC -> R.string.setting_skin_style_classic
                    MenuStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    MenuStyle.HYPER_OS -> R.string.setting_skin_style_hyper_os
                    MenuStyle.IOS -> R.string.setting_skin_style_ios
                    MenuStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_toolbar),
        options = ToolbarStyle.entries,
        selected = components.toolbar,
        onSelect = { onChange(components.copy(toolbar = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ToolbarStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ToolbarStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ToolbarStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_switch),
        options = SwitchStyle.entries,
        selected = components.switch,
        onSelect = { onChange(components.copy(switch = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    SwitchStyle.CLASSIC -> R.string.setting_skin_style_classic
                    SwitchStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    SwitchStyle.HYPER_OS -> R.string.setting_skin_style_hyper_os
                    SwitchStyle.IOS -> R.string.setting_skin_style_ios
                    SwitchStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_slider),
        options = SliderStyle.entries,
        selected = components.slider,
        onSelect = { onChange(components.copy(slider = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    SliderStyle.CLASSIC -> R.string.setting_skin_style_classic
                    SliderStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    SliderStyle.HYPER_OS -> R.string.setting_skin_style_hyper_os
                    SliderStyle.IOS -> R.string.setting_skin_style_ios
                    SliderStyle.MINIMAL -> R.string.setting_skin_style_minimal
                    SliderStyle.ENGINEERING -> R.string.setting_skin_style_engineering
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_icon_badge),
        options = IconBadgeStyle.entries,
        selected = components.iconBadge,
        onSelect = { onChange(components.copy(iconBadge = it)) },
        optionLabel = {
            stringResource(
                when (it) {
                    IconBadgeStyle.NONE -> R.string.setting_skin_icon_badge_none
                    IconBadgeStyle.TONAL_TILE -> R.string.setting_skin_icon_badge_tonal_tile
                    IconBadgeStyle.EXPRESSIVE_SHAPE -> R.string.setting_skin_icon_badge_expressive
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_shape_morph),
        options = ShapeMorphStyle.entries,
        selected = components.shapeMorph,
        onSelect = { onChange(components.copy(shapeMorph = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ShapeMorphStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ShapeMorphStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ShapeMorphStyle.MINIMAL -> R.string.setting_skin_style_minimal
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_chrome),
        options = ChromeStyle.entries,
        selected = components.chrome,
        onSelect = { onChange(components.copy(chrome = it)) },
        optionLabel = { style ->
            stringResource(
                when (style) {
                    ChromeStyle.CLASSIC -> R.string.setting_skin_style_classic
                    ChromeStyle.EXPRESSIVE -> R.string.setting_skin_style_expressive
                    ChromeStyle.HYPER_OS -> R.string.setting_skin_style_hyper_os
                    ChromeStyle.IOS -> R.string.setting_skin_style_ios
                    ChromeStyle.MINIMAL -> R.string.setting_skin_style_minimal
                    ChromeStyle.ENGINEERING -> R.string.setting_skin_style_engineering
                }
            )
        },
    )
    ComponentOverrideSelect(
        label = stringResource(R.string.setting_skin_component_floating_input_pill),
        options = listOf(true, false),
        selected = components.floatingInputPill,
        onSelect = { onChange(components.copy(floatingInputPill = it)) },
        optionLabel = { enabled ->
            stringResource(
                if (enabled) R.string.setting_skin_component_toggle_on
                else R.string.setting_skin_component_toggle_off
            )
        },
    )
}

@Composable
private fun <T> ComponentOverrideSelect(
    label: String,
    options: List<T>,
    selected: T?,
    onSelect: (T?) -> Unit,
    optionLabel: @Composable (T) -> String,
) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Select(
        options = listOf<T?>(null) + options,
        selectedOption = selected,
        onOptionSelected = onSelect,
        optionToString = { item ->
            if (item == null) stringResource(R.string.setting_skin_component_follow)
            else optionLabel(item)
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
