package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.model.AppSkin
import app.androidrik.rikkahub.data.model.AppSkinGroupStyle
import app.androidrik.rikkahub.data.model.ButtonStyle
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.data.model.ProgressStyle
import app.androidrik.rikkahub.ui.components.ai.chatInputStyle
import app.androidrik.rikkahub.ui.components.ai.chatSendShape
import app.androidrik.rikkahub.ui.components.message.ChatBubbleSurface
import app.androidrik.rikkahub.data.model.resolveComponentStyle
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppContainedLoadingIndicator
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.AppSlider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.pages.chat.ConversationRowIcon
import app.androidrik.rikkahub.ui.pages.chat.conversationRowStyle
import app.androidrik.rikkahub.ui.pages.chat.conversationSectionColor
import app.androidrik.rikkahub.ui.theme.AppSkinPanelSurface
import app.androidrik.rikkahub.ui.theme.AppSkinPreset
import app.androidrik.rikkahub.ui.theme.AppSkinTheme
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.components.message.chatBubbleBaseColor
import app.androidrik.rikkahub.ui.theme.adaptiveContentColor
import app.androidrik.rikkahub.ui.theme.ResolvedAppSkin
import app.androidrik.rikkahub.ui.theme.chatInputFloatingPill
import app.androidrik.rikkahub.ui.theme.rememberPreviewColorScheme
import app.androidrik.rikkahub.ui.theme.shapeForRadius
import app.androidrik.rikkahub.ui.theme.topBarMode
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.hugeicons.stroke.Tick01

internal val FEATURED_DESIGN_LANGUAGE_IDS = listOf(
    "builtin.material_you",
    "builtin.material_expressive",
    "builtin.minimal",
    "builtin.squircle",
    "builtin.ios",
    "builtin.engineering",
)

private enum class PreviewSurfaceTab { CHAT, SETTINGS, DRAWER }

@Composable
internal fun DesignLanguageCardGrid(
    settings: Settings,
    presets: List<AppSkinPreset>,
    activeSkinId: String?,
    candidateSkinId: String?,
    previewSkin: (AppSkinPreset) -> AppSkin,
    onSelectCandidate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val featured = remember(presets) {
        FEATURED_DESIGN_LANGUAGE_IDS.mapNotNull { id -> presets.firstOrNull { it.id == id } }
    }
    if (featured.isEmpty()) return

    BoxWithConstraints(modifier = modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth < 272.dp || LocalDensity.current.fontScale >= 1.3f) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            featured.chunked(columns).forEach { rowPresets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowPresets.forEach { preset ->
                        DesignLanguageStyleCard(
                            settings = settings,
                            preset = preset.copy(skin = previewSkin(preset)),
                            isApplied = activeSkinId == preset.id,
                            isSelected = candidateSkinId == preset.id,
                            onClick = { onSelectCandidate(preset.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowPresets.size < columns) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DesignLanguageStyleCard(
    settings: Settings,
    preset: AppSkinPreset,
    isApplied: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectivePalette = preset.skin.palette
    val cardScheme = rememberPreviewColorScheme(effectivePalette, settings)
    val style = remember(preset.skin) { preset.skin.resolveComponentStyle() }
    val cardShape = appSkinRoundedShape(16f)
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isApplied -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if (isSelected) 2.dp else 1.dp

    Surface(
        modifier = modifier
            .clip(cardShape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Miniature live mockup reflecting this style's own shapes, chrome, and component style
            val thumbShape = preset.skin.shapes.shapeForRadius(
                preset.skin.shapes.cardGroupOuterDp.coerceIn(6f, 18f)
            )
            val isOutlined = preset.skin.groups.style == AppSkinGroupStyle.OUTLINED
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(thumbShape)
                    .background(cardScheme.surface)
                    .border(
                        width = if (isOutlined) 1.dp else 0.5.dp,
                        color = cardScheme.outlineVariant.copy(alpha = if (isOutlined) 0.9f else 0.45f),
                        shape = thumbShape,
                    )
                    .padding(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Mini top bar chrome
                    when {
                        preset.skin.topBar.mode == TopBarChromeStyle.CAPSULES -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(26.dp).height(9.dp).clip(CircleShape).background(cardScheme.surfaceContainerHigh))
                            Box(Modifier.width(18.dp).height(9.dp).clip(CircleShape).background(cardScheme.surfaceContainerHigh))
                        }
                        style.chrome == ChromeStyle.IOS -> Box(
                            modifier = Modifier.fillMaxWidth().height(9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(34.dp).height(5.dp).clip(CircleShape).background(cardScheme.onSurface.copy(alpha = 0.35f)))
                        }
                        style.chrome == ChromeStyle.ENGINEERING -> Box(
                            Modifier.fillMaxWidth().height(8.dp)
                                .border(0.5.dp, cardScheme.outline, preset.skin.shapes.shapeForRadius(2f))
                                .background(cardScheme.surface)
                        )
                        else -> Box(
                            Modifier.fillMaxWidth().height(8.dp)
                                .clip(preset.skin.shapes.shapeForRadius(if (style.chrome == ChromeStyle.HYPER_OS) 5f else 3f))
                                .background(cardScheme.surfaceContainerHigh)
                        )
                    }

                    // Mini user bubble
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        val bubbleRadius = (preset.skin.shapes.largeDp * 0.55f).coerceIn(3f, 12f)
                        Box(
                            Modifier
                                .fillMaxWidth(0.62f)
                                .height(13.dp)
                                .clip(preset.skin.shapes.shapeForRadius(bubbleRadius))
                                .background(cardScheme.primaryContainer)
                        )
                    }

                    // Mini icon badge + action pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val badgeShape = when (style.iconBadge) {
                            IconBadgeStyle.EXPRESSIVE_SHAPE -> MaterialShapes.Cookie6Sided.toShape()
                            IconBadgeStyle.TONAL_TILE -> preset.skin.shapes.shapeForRadius(4f)
                            IconBadgeStyle.NONE -> CircleShape
                        }
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(badgeShape)
                                .background(
                                    if (style.iconBadge == IconBadgeStyle.NONE) cardScheme.outlineVariant
                                    else cardScheme.primaryContainer
                                )
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .height(if (style.progress == ProgressStyle.EXPRESSIVE) 6.dp else 3.dp)
                                .clip(CircleShape)
                                .background(cardScheme.primary.copy(alpha = 0.75f))
                        )
                        val btnShape = preset.skin.shapes.buttonDp?.let {
                            preset.skin.shapes.shapeForRadius((it * 0.5f).coerceIn(2f, 10f))
                        } ?: CircleShape
                        Box(
                            Modifier
                                .width(18.dp)
                                .height(12.dp)
                                .clip(btnShape)
                                .background(
                                    if (style.button == ButtonStyle.MINIMAL) cardScheme.surfaceContainerHighest
                                    else cardScheme.primary
                                )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = preset.localizedName(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isSelected || isApplied) FontWeight.SemiBold else FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (isSelected || isApplied) {
                    Icon(
                        imageVector = HugeIcons.Tick01,
                        contentDescription = stringResource(
                            if (isApplied) R.string.setting_design_language_applied_badge
                            else R.string.setting_design_language_selected_badge
                        ),
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = designLanguageTrait(preset.id),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun designLanguageTrait(skinId: String): String = stringResource(
    when (skinId) {
        "builtin.material_you" -> R.string.setting_design_language_trait_material_you
        "builtin.material_expressive" -> R.string.setting_design_language_trait_expressive
        "builtin.minimal" -> R.string.setting_design_language_trait_minimal
        "builtin.squircle" -> R.string.setting_design_language_trait_squircle
        "builtin.ios" -> R.string.setting_design_language_trait_ios
        "builtin.engineering" -> R.string.setting_design_language_trait_engineering
        else -> R.string.setting_design_language_trait_material_you
    }
)

@Composable
internal fun DesignLanguageMultiSurfacePreview(
    settings: Settings,
    previewDisplay: DisplaySetting,
    previewResolved: ResolvedAppSkin,
    previewTitle: String,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf(PreviewSurfaceTab.CHAT) }
    var previewToggle by remember { mutableStateOf(true) }

    val previewScheme = rememberPreviewColorScheme(previewResolved.skin.palette, settings)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_design_language_preview_title),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
        SegmentedPill(
            options = PreviewSurfaceTab.entries,
            selectedOption = activeTab,
            onOptionSelected = { activeTab = it },
            optionToString = { tab ->
                stringResource(
                    when (tab) {
                        PreviewSurfaceTab.CHAT -> R.string.setting_design_language_preview_tab_chat
                        PreviewSurfaceTab.SETTINGS -> R.string.setting_design_language_preview_tab_settings
                        PreviewSurfaceTab.DRAWER -> R.string.setting_design_language_preview_tab_drawer
                    }
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        AppSkinTheme(resolved = previewResolved, colorScheme = previewScheme) {
            val previewSkin = previewResolved.skin
            val previewStyle = LocalComponentStyle.current
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = appSkinRoundedShape(18f),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                when (activeTab) {
                    PreviewSurfaceTab.CHAT -> PreviewChatSurface(
                        title = previewTitle,
                        resolved = previewResolved,
                        isFloatingPill = previewSkin.chatInputFloatingPill(previewDisplay),
                        isCapsuleTopBar = previewSkin.topBarMode(previewDisplay) == TopBarChromeStyle.CAPSULES,
                        chromeStyle = previewStyle.chrome,
                    )
                    PreviewSurfaceTab.SETTINGS -> PreviewSettingsSurface(
                        checked = previewToggle,
                        onCheckedChange = { previewToggle = it },
                    )
                    PreviewSurfaceTab.DRAWER -> PreviewDrawerSurface(previewSkin)
                }
            }
        }
    }
}

@Composable
private fun PreviewChatSurface(
    title: String,
    resolved: ResolvedAppSkin,
    isFloatingPill: Boolean,
    isCapsuleTopBar: Boolean,
    chromeStyle: ChromeStyle,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Mini top bar
        when {
            isCapsuleTopBar -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Icon(HugeIcons.Sparkles, contentDescription = null, modifier = Modifier.padding(6.dp).size(16.dp))
                }
            }
            chromeStyle == ChromeStyle.IOS -> Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Icon(HugeIcons.Sparkles, contentDescription = null, modifier = Modifier.size(16.dp).align(Alignment.CenterEnd))
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
            chromeStyle == ChromeStyle.ENGINEERING || chromeStyle == ChromeStyle.MINIMAL -> Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(HugeIcons.Sparkles, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                HorizontalDivider(thickness = if (chromeStyle == ChromeStyle.MINIMAL) 0.5.dp else 1.dp)
            }
            else -> Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = appSkinRoundedShape(if (chromeStyle == ChromeStyle.HYPER_OS) 12f else 8f),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(HugeIcons.Sparkles, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }

        // User bubble
        val userAtEnd = resolved.chat.layout.userAlignEnd
        val userColor = chatBubbleBaseColor(user = true)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (userAtEnd) Arrangement.End else Arrangement.Start,
        ) {
            ChatBubbleSurface(
                style = resolved.chat.userBubble,
                defaultColor = userColor,
                defaultContentColor = adaptiveContentColor(userColor),
                padWhenHidden = true,
                tailAtEnd = userAtEnd,
                modifier = Modifier.fillMaxWidth(0.82f),
            ) {
                Text(
                    text = stringResource(R.string.setting_design_language_preview_sample_user),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Assistant response + live progress indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppContainedLoadingIndicator(modifier = Modifier.size(28.dp))
            ChatBubbleSurface(
                style = resolved.chat.assistantBubble,
                defaultColor = chatBubbleBaseColor(user = false),
                modifier = Modifier.weight(1f),
                tailAtEnd = !userAtEnd,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.setting_design_language_preview_sample_assistant),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AppLinearProgressIndicator(progress = { 0.65f }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        val input = chatInputStyle(isFloatingPill, imeVisible = false)
        val sendShape = chatSendShape(0f)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isFloatingPill) 6.dp else 0.dp),
            shape = input.shape,
            color = input.color,
            border = input.border,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.setting_design_language_preview_input_hint),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(sendShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = HugeIcons.ArrowUp02,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewSettingsSurface(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    var sliderValue by remember { mutableFloatStateOf(0.6f) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CardGroup(title = { Text(stringResource(R.string.setting_design_language_preview_tab_settings)) }) {
            item(
                leadingContent = { AppSkinListItemIcon(HugeIcons.PaintBoard, null) },
                headlineContent = { Text(stringResource(R.string.setting_design_language_preview_setting_item_1)) },
                trailingContent = { AppSwitch(checked = checked, onCheckedChange = onCheckedChange) },
            )
            item(
                onClick = { onCheckedChange(!checked) },
                leadingContent = { AppSkinListItemIcon(HugeIcons.Sparkles, null) },
                headlineContent = { Text(stringResource(R.string.setting_design_language_preview_setting_item_2)) },
                trailingValue = { CardGroupValueChip(text = "${(sliderValue * 100).toInt()}%", emphasized = checked) },
            )
            formItem {
                AppSlider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppButton(onClick = { onCheckedChange(!checked) }) {
                Text(stringResource(R.string.setting_skin_preview_button))
            }
            AppFilledTonalButton(onClick = { onCheckedChange(!checked) }) {
                Text(stringResource(R.string.setting_personalization_color_manage))
            }
        }
    }
}

@Composable
private fun PreviewDrawerSurface(skin: AppSkin) {
    var drawerTab by remember { mutableStateOf(0) }
    val tabs = listOf(
        stringResource(R.string.chat_drawer_panel_chats),
        stringResource(R.string.chat_drawer_panel_groups),
    )
    AppSkinPanelSurface(
        panel = skin.drawer.panel,
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        defaultShape = appSkinRoundedShape(16f),
        defaultColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy((skin.drawer.panel.gapDp ?: 8f).dp),
        ) {
            Text(
                text = stringResource(R.string.setting_design_language_preview_drawer_header),
                style = MaterialTheme.typography.titleSmall,
                color = conversationSectionColor(),
            )
            SegmentedPill(
                options = listOf(0, 1),
                selectedOption = drawerTab,
                onOptionSelected = { drawerTab = it },
                optionToString = { tabs[it] },
                modifier = Modifier.fillMaxWidth(),
            )
            val panel = skin.drawer.item
            val labels = listOf(
                stringResource(R.string.setting_design_language_preview_drawer_active),
                stringResource(R.string.setting_design_language_preview_drawer_recent),
            )
            var selected by remember { mutableStateOf(0) }
            labels.forEachIndexed { index, label ->
                val active = selected == index
                val row = conversationRowStyle(active)
                AppSkinPanelSurface(
                    panel = panel,
                    modifier = Modifier.fillMaxWidth(),
                    defaultShape = row.shape,
                    defaultColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    defaultInk = row.ink,
                    onClick = { selected = index },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().background(row.background).heightIn(min = 48.dp)
                            .padding(horizontal = (panel.paddingHorizontalDp ?: 12f).dp,
                                vertical = (panel.paddingVerticalDp ?: 6f).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ConversationRowIcon(active, index == 0, row.ink)
                        Text(
                            text = label, color = row.ink,
                            fontWeight = if (row.emphasis) FontWeight.SemiBold else null,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
