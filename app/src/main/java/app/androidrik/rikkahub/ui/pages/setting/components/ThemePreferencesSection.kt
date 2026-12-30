package app.androidrik.rikkahub.ui.pages.setting.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.hooks.rememberAmoledDarkMode
import app.androidrik.rikkahub.ui.pages.setting.ColorPickerRow

/**
 * 原 `SettingPreferencesThemePage` 的动态取色 / 种子色 / AMOLED 纯黑设置项（Batch C1 合并入主题页顶部）。
 */
@Composable
internal fun ThemePreferencesCardGroup(
    settings: Settings,
    skinPaletteOverriding: Boolean,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var amoledDarkMode by rememberAmoledDarkMode()
    var showSeedDialog by remember { mutableStateOf(false) }
    val dynamicColorActive = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorSourceAlpha = if (skinPaletteOverriding) 0.55f else 1f

    CardGroup(
        modifier = modifier.padding(horizontal = 8.dp),
    ) {
        item(anchorId = "theme.dynamic_color", 
            headlineContent = {
                Text(
                    text = stringResource(R.string.setting_page_dynamic_color),
                    modifier = Modifier.alpha(colorSourceAlpha),
                )
            },
            supportingContent = {
                Text(
                    text = stringResource(R.string.setting_page_dynamic_color_desc),
                    modifier = Modifier.alpha(colorSourceAlpha),
                )
            },
            trailingContent = {
                Switch(
                    checked = settings.dynamicColor,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(dynamicColor = enabled) }
                    },
                    modifier = Modifier.alpha(colorSourceAlpha),
                )
            },
        )
        if (dynamicColorActive) {
            item(
                onClick = { showSeedDialog = true },
                headlineContent = {
                    Text(
                        text = stringResource(R.string.setting_page_dynamic_color_seed),
                        modifier = Modifier.alpha(colorSourceAlpha),
                    )
                },
                supportingContent = {
                    Text(
                        text = settings.dynamicColorSeedColor
                            ?.let { "#%06X".format(it.toInt() and 0xFFFFFF) }
                            ?: stringResource(R.string.setting_page_dynamic_color_seed_follow),
                        modifier = Modifier.alpha(colorSourceAlpha),
                    )
                },
                trailingContent = {
                    val seed = settings.dynamicColorSeedColor
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .alpha(colorSourceAlpha)
                            .clip(CircleShape)
                            .background(
                                seed?.let { Color(it.toInt()) }
                                    ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                            )
                    )
                },
            )
        }
        item(anchorId = "theme.amoled_dark", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_desc)) },
            trailingContent = {
                Switch(
                    checked = amoledDarkMode,
                    onCheckedChange = { amoledDarkMode = it },
                )
            },
        )
    }

    if (showSeedDialog) {
        var seedDraft by remember(showSeedDialog) {
            mutableStateOf(settings.dynamicColorSeedColor?.let { Color(it.toInt()) })
        }
        AlertDialog(
            onDismissRequest = { showSeedDialog = false },
            title = { Text(stringResource(R.string.setting_page_dynamic_color_seed)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = seedDraft
                            ?.let { "#%06X".format(it.toArgb() and 0xFFFFFF) }
                            ?: stringResource(R.string.setting_page_dynamic_color_seed_follow),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ColorPickerRow(
                        color = seedDraft ?: Color(0xFF6750A4),
                        onColorChange = { seedDraft = it },
                    )
                }
            },
            confirmButton = {
                AppTextButton(onClick = {
                    onUpdateSettings {
                        it.copy(
                            dynamicColorSeedColor = seedDraft
                                ?.toArgb()
                                ?.toLong()
                                ?.and(0xFFFFFFFFL)
                        )
                    }
                    showSeedDialog = false
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                AppTextButton(onClick = {
                    onUpdateSettings { it.copy(dynamicColorSeedColor = null) }
                    showSeedDialog = false
                }) { Text(stringResource(R.string.setting_page_dynamic_color_seed_follow)) }
            },
        )
    }
}
