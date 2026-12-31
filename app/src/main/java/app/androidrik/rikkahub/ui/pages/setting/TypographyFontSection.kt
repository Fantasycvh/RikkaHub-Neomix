package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatFontFamily
import app.androidrik.rikkahub.data.datastore.DEFAULT_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.MAX_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MAX_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MIN_CODE_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MIN_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.codeLineHeightSp
import app.androidrik.rikkahub.data.datastore.coerceCodeFontSizeSp
import app.androidrik.rikkahub.data.datastore.coerceTerminalFontSizeSp
import app.androidrik.rikkahub.data.datastore.resolveTerminalEffectiveFontSizeSp
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.ui.components.richtext.CODE_FONT_FEATURES
import app.androidrik.rikkahub.ui.components.richtext.MarkdownBlock
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.resolveColors
import kotlin.math.roundToInt
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.FileImport

@Composable
internal fun TypographyFontSection(
    displaySetting: DisplaySetting,
    appearance: ChatAppearance,
    chatFontFamily: FontFamily,
    onRequestCustomFont: () -> Unit,
    updateAppearance: ((ChatAppearance) -> ChatAppearance) -> Unit,
    updateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    val context = LocalContext.current
    val persistedCodeSp = coerceCodeFontSizeSp(displaySetting.codeFontSizeSp)
    var draftCodeSp by remember(persistedCodeSp) { mutableStateOf(persistedCodeSp) }
    val terminalSkin = LocalAppSkin.current.skin.embedded.terminal
    val skinTypographyRatio = LocalAppSkin.current.skin.typography.sizeRatio
    val persistedTermOverride = displaySetting.terminalFontSizeSp
    val effectiveTermSp = resolveTerminalEffectiveFontSizeSp(
        overrideSp = persistedTermOverride,
        skinFontSizeSp = terminalSkin.fontSizeSp,
        skinTypographyRatio = skinTypographyRatio,
    ).coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
    var draftTermSp by remember(effectiveTermSp) { mutableStateOf(effectiveTermSp) }
    val terminalPreviewColors = terminalSkin.resolveColors(MaterialTheme.colorScheme)
    CardGroup(
        modifier = Modifier.settingAnchor("SettingAppearanceTypography.top").padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_appearance_typography_section)) },
    ) {
        item(anchorId = "typography.chat_font_family", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_chat_font_family_title)) },
            trailingValue = { CardGroupValueChip(appearance.typography.family.labelUI()) },
            supportingContent = {
                Select(
                    options = ChatFontFamily.entries,
                    selectedOption = appearance.typography.family,
                    onOptionSelected = { family ->
                        if (family == ChatFontFamily.CUSTOM && displaySetting.chatCustomFontPath.isBlank()) {
                            onRequestCustomFont()
                        } else {
                            updateAppearance { a -> a.copy(typography = a.typography.copy(family = family)) }
                        }
                    },
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth(),
                    optionToString = { it.labelUI() },
                    optionLeading = { family ->
                        Text(text = "Aa", fontFamily = family.toFontFamilyUI(chatFontFamily))
                    },
                )
            },
        )
        item(anchorId = "typography.custom_font", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_custom_font_title)) },
            supportingContent = {
                Text(
                    displaySetting.chatCustomFontName
                        .ifBlank { stringResource(R.string.setting_display_page_custom_font_not_imported) }
                )
            },
            trailingContent = {
                Row {
                    IconButton(onClick = { onRequestCustomFont() }) {
                        Icon(
                            HugeIcons.FileImport,
                            contentDescription = stringResource(R.string.setting_display_page_custom_font_import),
                        )
                    }
                    if (displaySetting.chatCustomFontPath.isNotBlank()) {
                        IconButton(
                            onClick = {
                                deleteCustomChatFontInternal(context, displaySetting.chatCustomFontPath)
                                updateAppearance { a ->
                                    a.copy(
                                        typography = a.typography.copy(
                                            family = ChatFontFamily.DEFAULT,
                                            customFontPath = "",
                                            customFontName = "",
                                        )
                                    )
                                }
                            },
                        ) {
                            Icon(
                                HugeIcons.Delete02,
                                contentDescription = stringResource(R.string.setting_display_page_custom_font_remove),
                            )
                        }
                    }
                }
            },
        )
        item(anchorId = "typography.font_split_cjk", 
            headlineContent = { Text(stringResource(R.string.setting_font_split_cjk_title)) },
            supportingContent = { Text(stringResource(R.string.setting_font_split_slot_desc)) },
            trailingValue = { CardGroupValueChip(stringResource(R.string.setting_font_split_reserved_chip)) },
        )
        item(anchorId = "typography.font_split_latin", 
            headlineContent = { Text(stringResource(R.string.setting_font_split_latin_title)) },
            supportingContent = { Text(stringResource(R.string.setting_font_split_slot_desc)) },
            trailingValue = { CardGroupValueChip(stringResource(R.string.setting_font_split_reserved_chip)) },
        )
        item(anchorId = "typography.font_size", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_font_size_title)) },
            supportingContent = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Slider(
                            value = appearance.typography.sizeRatio,
                            onValueChange = {
                                updateAppearance { a -> a.copy(typography = a.typography.copy(sizeRatio = it)) }
                            },
                            valueRange = 0.5f..2f,
                            steps = 11,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = "${(appearance.typography.sizeRatio * 100).toInt()}%")
                    }
                    MarkdownBlock(
                        content = stringResource(R.string.setting_display_page_font_size_preview),
                        style = LocalTextStyle.current.copy(
                            fontSize = LocalTextStyle.current.fontSize * appearance.typography.sizeRatio,
                            lineHeight = LocalTextStyle.current.lineHeight * appearance.typography.sizeRatio,
                            fontFamily = chatFontFamily,
                        ),
                    )
                }
            },
        )
        item(anchorId = "typography.code_font_size", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_code_font_size_title)) },
            trailingValue = { CardGroupValueChip("${draftCodeSp.roundToInt()} sp") },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setting_display_page_code_font_size_desc))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Slider(
                            value = draftCodeSp,
                            onValueChange = { raw ->
                                draftCodeSp = coerceCodeFontSizeSp(raw.roundToInt().toFloat())
                            },
                            onValueChangeFinished = {
                                val committed = coerceCodeFontSizeSp(draftCodeSp.roundToInt().toFloat())
                                updateDisplaySetting { current -> current.copy(codeFontSizeSp = committed) }
                            },
                            valueRange = MIN_CODE_FONT_SIZE_SP..MAX_CODE_FONT_SIZE_SP,
                            steps = (MAX_CODE_FONT_SIZE_SP - MIN_CODE_FONT_SIZE_SP).toInt() - 1,
                            modifier = Modifier.weight(1f),
                        )
                        if (persistedCodeSp != DEFAULT_CODE_FONT_SIZE_SP) {
                            TextButton(
                                onClick = {
                                    draftCodeSp = DEFAULT_CODE_FONT_SIZE_SP
                                    updateDisplaySetting { current ->
                                        current.copy(codeFontSizeSp = DEFAULT_CODE_FONT_SIZE_SP)
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.setting_ui_scale_reset))
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "fun greet(name: String) = \"Hi, \$name\"",
                            style = LocalTextStyle.current.copy(
                                fontFamily = JetbrainsMono,
                                fontFeatureSettings = CODE_FONT_FEATURES,
                                fontSize = draftCodeSp.sp,
                                lineHeight = codeLineHeightSp(draftCodeSp).sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            },
        )
        item(anchorId = "typography.terminal_font_size", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_terminal_font_size_title)) },
            trailingValue = {
                CardGroupValueChip(
                    if (persistedTermOverride == null) {
                        stringResource(
                            R.string.setting_display_page_terminal_font_size_follow_skin,
                            draftTermSp.roundToInt(),
                        )
                    } else {
                        "${draftTermSp.roundToInt()} sp"
                    }
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setting_display_page_terminal_font_size_desc))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Slider(
                            value = draftTermSp,
                            onValueChange = { raw ->
                                draftTermSp = coerceTerminalFontSizeSp(raw.roundToInt().toFloat())
                            },
                            onValueChangeFinished = {
                                val committed = coerceTerminalFontSizeSp(draftTermSp.roundToInt().toFloat())
                                updateDisplaySetting { current -> current.copy(terminalFontSizeSp = committed) }
                            },
                            valueRange = MIN_TERMINAL_FONT_SIZE_SP..MAX_TERMINAL_FONT_SIZE_SP,
                            steps = (MAX_TERMINAL_FONT_SIZE_SP - MIN_TERMINAL_FONT_SIZE_SP).toInt() - 1,
                            modifier = Modifier.weight(1f),
                        )
                        if (persistedTermOverride != null) {
                            TextButton(
                                onClick = {
                                    draftTermSp = resolveTerminalEffectiveFontSizeSp(
                                        overrideSp = null,
                                        skinFontSizeSp = terminalSkin.fontSizeSp,
                                        skinTypographyRatio = skinTypographyRatio,
                                    ).coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
                                    updateDisplaySetting { current -> current.copy(terminalFontSizeSp = null) }
                                },
                            ) {
                                Text(stringResource(R.string.setting_ui_scale_reset))
                            }
                        }
                    }
                    Surface(
                        color = Color(terminalPreviewColors.background),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "$ ls -la --color=auto\nREADME.md  src/",
                            style = LocalTextStyle.current.copy(
                                fontFamily = JetbrainsMono,
                                fontFeatureSettings = CODE_FONT_FEATURES,
                                fontSize = draftTermSp.sp,
                                lineHeight = (draftTermSp * 1.35f).sp,
                                color = Color(terminalPreviewColors.foreground),
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            },
        )
    }
}
