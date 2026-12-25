package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.CustomTheme
import app.androidrik.rikkahub.data.model.ThemeModeRoleOverrides
import app.androidrik.rikkahub.data.model.ThemeRoleOverrides
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import app.androidrik.rikkahub.ui.theme.WCAG_AA_CONTRAST
import app.androidrik.rikkahub.ui.theme.toComposeColorOrNull
import app.androidrik.rikkahub.ui.theme.toHexCode
import app.androidrik.rikkahub.ui.theme.wcagContrastRatio
import kotlin.math.roundToInt

/**
 * Role override section and color-picker companions split cleanly out of `SettingThemePage.kt`.
 */
@Composable
internal fun RoleOverridesSection(
    overrides: ThemeRoleOverrides,
    onChange: ((ThemeRoleOverrides) -> ThemeRoleOverrides) -> Unit,
) {
    val initialDarkTab = LocalDarkMode.current
    var darkTab by remember { mutableStateOf(initialDarkTab) }

    Column(
        modifier = Modifier.padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_theme_page_role_overrides),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(appSkinRoundedShape(20f))
                .background(MaterialTheme.colorScheme.surfaceBright)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.setting_theme_page_role_overrides_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = overrides.enabled,
                    onCheckedChange = { onChange { o -> o.copy(enabled = it) } },
                )
            }
            if (overrides.enabled) {
                SegmentedPill(
                    options = listOf(false, true),
                    selectedOption = darkTab,
                    onOptionSelected = { darkTab = it },
                    optionToString = {
                        if (it) stringResource(R.string.setting_theme_page_role_overrides_mode_dark)
                        else stringResource(R.string.setting_theme_page_role_overrides_mode_light)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                var showSlotSheet by remember { mutableStateOf(false) }
                FilledTonalButton(
                    onClick = { showSlotSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            R.string.setting_theme_page_role_edit_slots,
                            listOf(
                                (if (darkTab) overrides.dark else overrides.light).backgroundHex,
                                (if (darkTab) overrides.dark else overrides.light).primaryTextHex,
                                (if (darkTab) overrides.dark else overrides.light).secondaryTextHex,
                                (if (darkTab) overrides.dark else overrides.light).controlAccentHex,
                                (if (darkTab) overrides.dark else overrides.light).userBubbleHex,
                            ).count { it != null },
                        )
                    )
                }
                if (showSlotSheet) {
                    RoleOverrideEditSheet(
                        overrides = overrides,
                        dark = darkTab,
                        onChange = { modeTransform ->
                            onChange { o ->
                                val newMode = modeTransform(if (darkTab) o.dark else o.light)
                                if (darkTab) o.copy(dark = newMode) else o.copy(light = newMode)
                            }
                        },
                        onDismiss = { showSlotSheet = false },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleOverrideEditSheet(
    overrides: ThemeRoleOverrides,
    dark: Boolean,
    onChange: ((ThemeModeRoleOverrides) -> ThemeModeRoleOverrides) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (dark) {
                    stringResource(R.string.setting_theme_page_role_overrides_mode_dark)
                } else {
                    stringResource(R.string.setting_theme_page_role_overrides_mode_light)
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(4.dp))
            RoleOverrideModeEditor(
                mode = if (dark) overrides.dark else overrides.light,
                onChange = onChange,
            )
        }
    }
}

@Composable
private fun RoleOverrideModeEditor(
    mode: ThemeModeRoleOverrides,
    onChange: ((ThemeModeRoleOverrides) -> ThemeModeRoleOverrides) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val effectiveBackground = mode.backgroundHex.toComposeColorOrNull() ?: scheme.background

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RoleSlotRow(
            label = stringResource(R.string.setting_theme_page_role_background),
            value = mode.backgroundHex,
            fallbackColor = scheme.background,
            onValueChange = { onChange { m -> m.copy(backgroundHex = it) } },
        )
        RoleSlotRow(
            label = stringResource(R.string.setting_theme_page_role_primary_text),
            value = mode.primaryTextHex,
            fallbackColor = scheme.onBackground,
            onValueChange = { onChange { m -> m.copy(primaryTextHex = it) } },
        )
        ContrastHint(
            foreground = mode.primaryTextHex.toComposeColorOrNull() ?: scheme.onBackground,
            background = effectiveBackground,
        )
        RoleSlotRow(
            label = stringResource(R.string.setting_theme_page_role_secondary_text),
            value = mode.secondaryTextHex,
            fallbackColor = scheme.onSurfaceVariant,
            onValueChange = { onChange { m -> m.copy(secondaryTextHex = it) } },
        )
        ContrastHint(
            foreground = mode.secondaryTextHex.toComposeColorOrNull() ?: scheme.onSurfaceVariant,
            background = effectiveBackground,
        )
        RoleSlotRow(
            label = stringResource(R.string.setting_theme_page_role_control_accent),
            value = mode.controlAccentHex,
            fallbackColor = scheme.primary,
            onValueChange = { onChange { m -> m.copy(controlAccentHex = it) } },
        )
        RoleSlotRow(
            label = stringResource(R.string.setting_theme_page_role_user_bubble),
            value = mode.userBubbleHex,
            fallbackColor = scheme.primaryContainer,
            onValueChange = { onChange { m -> m.copy(userBubbleHex = it) } },
        )
    }
}

@Composable
private fun ContrastHint(foreground: Color, background: Color) {
    val ratio = wcagContrastRatio(foreground, background)
    if (ratio < WCAG_AA_CONTRAST) {
        Text(
            text = stringResource(R.string.setting_theme_page_role_contrast_warning, ratio),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun RoleSlotRow(
    label: String,
    value: String?,
    fallbackColor: Color,
    onValueChange: (String?) -> Unit,
) {
    var lastCommitted by remember { mutableStateOf(value) }
    var text by remember { mutableStateOf(value ?: "") }
    LaunchedEffect(value) {
        if (value != lastCommitted) {
            lastCommitted = value
            val formatted = value ?: ""
            if (text != formatted) text = formatted
        }
    }
    val parsed = text.toComposeColorOrNull()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
        ) {
            drawCircle(color = parsed ?: fallbackColor)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                text = input
                when {
                    input.isBlank() -> {
                        lastCommitted = null
                        onValueChange(null)
                    }
                    input.toComposeColorOrNull() != null -> {
                        lastCommitted = input
                        onValueChange(input)
                    }
                }
            },
            modifier = Modifier.weight(1.4f),
            singleLine = true,
            placeholder = { Text("#RRGGBB") },
            isError = text.isNotBlank() && parsed == null,
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        if (value != null) {
            TextButton(onClick = { onValueChange(null) }) {
                Text(stringResource(R.string.setting_theme_page_role_clear))
            }
        }
    }
}

@Composable
internal fun ColorPickerRow(
    color: Color,
    onColorChange: (Color) -> Unit,
) {
    val hsl = remember(color) {
        FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }
    }
    var hue by remember(color) { mutableFloatStateOf(hsl[0]) }
    var saturation by remember(color) { mutableFloatStateOf(hsl[1]) }
    var lightness by remember(color) { mutableFloatStateOf(hsl[2]) }
    var hslCode by remember(color) { mutableStateOf(formatHslCode(hsl[0], hsl[1], hsl[2])) }
    var hslCodeError by remember(color) { mutableStateOf(false) }
    var hexCode by remember(color) { mutableStateOf(color.toHexCode()) }
    var hexCodeError by remember(color) { mutableStateOf(false) }

    fun updateColor(newHue: Float, newSaturation: Float, newLightness: Float) {
        hue = newHue
        saturation = newSaturation
        lightness = newLightness
        hslCode = formatHslCode(newHue, newSaturation, newLightness)
        hslCodeError = false
        onColorChange(Color(ColorUtils.HSLToColor(floatArrayOf(newHue, newSaturation, newLightness))))
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
            ) {
                drawCircle(color = color)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("H", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(16.dp))
                    Slider(
                        value = hue,
                        onValueChange = { updateColor(it, saturation, lightness) },
                        valueRange = 0f..360f,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("S", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(16.dp))
                    Slider(
                        value = saturation,
                        onValueChange = { updateColor(hue, it, lightness) },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("L", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(16.dp))
                    Slider(
                        value = lightness,
                        onValueChange = { updateColor(hue, saturation, it) },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = hslCode,
                onValueChange = { value ->
                    hslCode = value
                    val parsedHsl = parseHslCode(value)
                    hslCodeError = parsedHsl == null
                    if (parsedHsl != null) {
                        hue = parsedHsl[0]
                        saturation = parsedHsl[1]
                        lightness = parsedHsl[2]
                        onColorChange(Color(ColorUtils.HSLToColor(parsedHsl)))
                    }
                },
                label = { Text("HSL") },
                placeholder = { Text("hsl(267 36% 48%)") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = hslCodeError,
                supportingText = if (hslCodeError) {
                    { Text("Use hsl(267 36% 48%)") }
                } else {
                    null
                },
            )
            OutlinedTextField(
                value = hexCode,
                onValueChange = { value ->
                    hexCode = value
                    val parsedHex = value.toComposeColorOrNull()
                    hexCodeError = parsedHex == null
                    if (parsedHex != null) {
                        val parsedHsl = FloatArray(3).also { ColorUtils.colorToHSL(parsedHex.toArgb(), it) }
                        hue = parsedHsl[0]
                        saturation = parsedHsl[1]
                        lightness = parsedHsl[2]
                        onColorChange(parsedHex)
                    }
                },
                label = { Text("HEX") },
                placeholder = { Text("#6750A4") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = hexCodeError,
                supportingText = if (hexCodeError) {
                    { Text("Use #RRGGBB") }
                } else {
                    null
                },
            )
        }
    }
}

private val hslNumberRegex = Regex("""[-+]?\d*\.?\d+""")

internal fun parseHslCode(value: String): FloatArray? {
    val values = buildList {
        for (match in hslNumberRegex.findAll(value)) {
            add(match.value.toFloatOrNull() ?: return null)
            if (size == 3) break
        }
    }
    if (values.size != 3) return null
    val hue = values[0].coerceIn(0f, 360f)
    val saturation = parseHslPercentOrFraction(values[1]) ?: return null
    val lightness = parseHslPercentOrFraction(values[2]) ?: return null
    return floatArrayOf(hue, saturation, lightness)
}

private fun parseHslPercentOrFraction(value: Float): Float? {
    if (!value.isFinite()) return null
    return if (value > 1f) {
        (value / 100f).coerceIn(0f, 1f)
    } else {
        value.coerceIn(0f, 1f)
    }
}

internal fun formatHslCode(hue: Float, saturation: Float, lightness: Float): String {
    return "hsl(${hue.roundToInt()} ${(saturation * 100).roundToInt()}% ${(lightness * 100).roundToInt()}%)"
}

@Composable
internal fun ThemePreview(theme: CustomTheme) {
    val darkMode = LocalDarkMode.current
    val scheme = theme.generateColorScheme(darkMode)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.setting_theme_page_preview),
            style = MaterialTheme.typography.titleSmall,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(appSkinRoundedShape(16f))
                .background(scheme.surface)
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ColorSwatch(scheme.primary, "P")
            ColorSwatch(scheme.secondary, "S")
            ColorSwatch(scheme.tertiary, "T")
            ColorSwatch(scheme.primaryContainer, "PC")
            ColorSwatch(scheme.secondaryContainer, "SC")
            ColorSwatch(scheme.surface, "Sf")
        }
    }
}

@Composable
private fun ColorSwatch(color: Color, label: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
        ) {
            drawCircle(color = color)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
