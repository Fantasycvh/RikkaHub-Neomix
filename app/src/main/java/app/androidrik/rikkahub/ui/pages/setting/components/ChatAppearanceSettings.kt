package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.builtinSkinChatLink
import app.androidrik.rikkahub.data.model.ChatAppearance
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.theme.ChatAppearanceRegistry
import app.androidrik.rikkahub.ui.theme.ChatLayoutRegistry
import app.androidrik.rikkahub.ui.theme.AppSkinRegistry
import app.androidrik.rikkahub.ui.theme.effectiveChatPresetId

@Composable
fun ChatAppearanceSettings(
    display: DisplaySetting,
    appearance: ChatAppearance,
    onSelectPreset: (String?) -> Unit,
    onDetachFromSkin: (String?) -> Unit,
    onFollowSkin: () -> Unit,
    onChange: ((ChatAppearance) -> ChatAppearance) -> Unit,
) {
    val presets by ChatAppearanceRegistry.shared.presets.collectAsState()
    val layouts by ChatLayoutRegistry.shared.layouts.collectAsState()
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    var editingUser by remember { mutableStateOf<Boolean?>(null) }
    var editingTypography by remember { mutableStateOf(false) }
    val skinName = skins.firstOrNull { it.id == display.appSkinId }?.localizedName()
    val hasLink = builtinSkinChatLink.containsKey(display.appSkinId)
    val effectiveId = effectiveChatPresetId(display)
    val userRoleName = stringResource(R.string.setting_chat_appearance_role_user)
    val assistantRoleName = stringResource(R.string.setting_chat_appearance_role_assistant)
    CardGroup(modifier = Modifier.padding(horizontal = 8.dp), title = { Text(stringResource(R.string.setting_chat_appearance_title)) }) {
        if (hasLink || skinName != null) {
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_skin_link_title)) }, supportingContent = {
                Column {
                    val schemeName = presets.firstOrNull { it.id == effectiveId }?.localizedName()
                    val safeSkin = skinName.orEmpty()
                    Text(when {
                        !hasLink -> stringResource(R.string.setting_chat_appearance_skin_no_link, safeSkin)
                        display.chatAppearanceDetached -> stringResource(R.string.setting_chat_appearance_skin_detached, safeSkin)
                        else -> stringResource(R.string.setting_chat_appearance_skin_following, safeSkin) + (schemeName?.let { " · $it" } ?: "")
                    })
                }
            }, trailingContent = {
                if (hasLink) TextButton(onClick = {
                    if (display.chatAppearanceDetached) onFollowSkin() else onDetachFromSkin(effectiveId)
                }) {
                    Text(
                        stringResource(
                            if (display.chatAppearanceDetached) R.string.setting_chat_appearance_follow_skin
                            else R.string.setting_chat_appearance_detach_skin
                        )
                    )
                }
            })
        }
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_preset_title)) }, supportingContent = {
            Column {
                Select(
                    options = listOf<String?>(null) + presets.map { it.id },
                    // 绑定态展示生效方案（皮肤推荐遮蔽覆写槽），否则选完看似无效
                    selectedOption = effectiveId.takeIf { id -> presets.any { it.id == id } },
                    onOptionSelected = onSelectPreset,
                    optionToString = { id -> presets.firstOrNull { it.id == id }?.localizedName() ?: stringResource(R.string.setting_chat_appearance_custom) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (effectiveId != null && presets.none { it.id == effectiveId }) {
                    Text(stringResource(R.string.setting_chat_appearance_preset_unavailable))
                }
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_layout_title)) }, supportingContent = {
            Column {
                Select(options = layouts.map { it.id },
                    selectedOption = appearance.layout.rendererId.takeIf { id -> layouts.any { it.id == id } } ?: "builtin.standard",
                    onOptionSelected = { value -> onChange { it.copy(layout = it.layout.copy(rendererId = value)) } },
                    optionToString = { id -> layouts.firstOrNull { it.id == id }?.localizedName() ?: stringResource(R.string.chat_layout_builtin_standard) })
                if (layouts.none { it.id == appearance.layout.rendererId }) Text(stringResource(R.string.setting_chat_appearance_layout_unavailable))
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_show_header)) }, trailingContent = {
            Switch(checked = appearance.layout.showHeader, onCheckedChange = { value ->
                onChange { it.copy(layout = it.layout.copy(showHeader = value)) }
            })
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_content_max_width)) }, supportingContent = {
            Column {
                Text("${(appearance.layout.contentWidthFraction * 100).toInt()}%")
                Slider(value = appearance.layout.contentWidthFraction, valueRange = 0.35f..1f, onValueChange = { value ->
                    onChange { it.copy(layout = it.layout.copy(contentWidthFraction = value)) }
                })
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_list_spacing)) }, supportingContent = {
            AppearanceSlider(appearance.layout.listSpacingDp, 0f..40f) { value ->
                onChange { it.copy(layout = it.layout.copy(listSpacingDp = value)) }
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_list_padding)) }, supportingContent = {
            AppearanceSlider(appearance.layout.listPaddingDp, 0f..40f) { value ->
                onChange { it.copy(layout = it.layout.copy(listPaddingDp = value)) }
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_typography_gradient)) }, supportingContent = {
            Text(
                stringResource(
                    if (appearance.typography.gradient == null) R.string.setting_chat_appearance_follow_theme_text
                    else R.string.setting_preferences_chip_enabled
                )
            )
        }, trailingContent = {
            TextButton(onClick = { editingTypography = true }) { Text(stringResource(R.string.edit)) }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_user_align_end)) }, trailingContent = {
            Switch(checked = appearance.layout.userAlignEnd, onCheckedChange = { value ->
                onChange { it.copy(layout = it.layout.copy(userAlignEnd = value)) }
            })
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_message_gap)) }, supportingContent = {
            AppearanceSlider(appearance.layout.messageGapDp, 0f..32f) { value ->
                onChange { it.copy(layout = it.layout.copy(messageGapDp = value)) }
            }
        })
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_user_bubble_bg)) }, trailingContent = {
            Switch(checked = appearance.userBubble.visible, onCheckedChange = { value ->
                onChange { it.copy(userBubble = it.userBubble.copy(visible = value)) }
            })
        })
        // CardGroup uses Column; every supporting slot has exactly one direct child.
        listOf(true, false).forEach { user ->
            val bubble = if (user) appearance.userBubble else appearance.assistantBubble
            val name = if (user) userRoleName else assistantRoleName
            fun change(transform: (ChatBubble) -> ChatBubble) = onChange {
                if (user) it.copy(userBubble = transform(it.userBubble))
                else it.copy(assistantBubble = transform(it.assistantBubble))
            }
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_bubble_material, name)) }, supportingContent = {
                Text(
                    when {
                        !bubble.visible -> stringResource(R.string.setting_chat_appearance_bubble_no_color)
                        bubble.stack != null -> stringResource(
                            if (bubble.stack.glass) R.string.setting_chat_appearance_bubble_layers_glass
                            else R.string.setting_chat_appearance_bubble_layers,
                            bubble.stack.layers.size,
                        )
                        else -> bubble.material.label()
                    }
                )
            }, trailingContent = {
                TextButton(onClick = { editingUser = user }) { Text(stringResource(R.string.edit)) }
            })
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_bubble_radius, name)) }, supportingContent = {
                AppearanceSlider(bubble.geometry.radiusDp, 0f..48f) { value ->
                    change { it.copy(geometry = it.geometry.copy(radiusDp = value)) }
                }
            })
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_bubble_padding, name)) }, supportingContent = {
                AppearanceSlider(bubble.geometry.paddingHorizontalDp, 0f..32f) { value ->
                    change { it.copy(geometry = it.geometry.copy(paddingHorizontalDp = value, paddingVerticalDp = value)) }
                }
            })
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_bubble_tail, name)) }, supportingContent = {
                Column {
                    val tail = bubble.geometry.tailCornerDp
                    Text(
                        if (tail == null) stringResource(R.string.setting_chat_appearance_bubble_tail_symmetric)
                        else stringResource(R.string.setting_chat_appearance_bubble_tail_dp, tail.toInt())
                    )
                    Slider(
                        value = tail ?: bubble.geometry.radiusDp,
                        valueRange = 0f..bubble.geometry.radiusDp.coerceAtLeast(1f),
                        onValueChange = { value ->
                            change {
                                it.copy(geometry = it.geometry.copy(
                                    // 收到与圆角同值即视为对称，避免残留无视觉差异的尾角值
                                    tailCornerDp = value.takeIf { v -> v < bubble.geometry.radiusDp - 0.5f },
                                ))
                            }
                        },
                    )
                }
            })
            item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_bubble_max_width, name)) }, supportingContent = {
                Column {
                    Text("${(bubble.geometry.maxWidthFraction * 100).toInt()}%")
                    Slider(
                        value = bubble.geometry.maxWidthFraction,
                        valueRange = 0.5f..1f,
                        onValueChange = { value ->
                            change { it.copy(geometry = it.geometry.copy(maxWidthFraction = value)) }
                        },
                    )
                }
            })
        }
        item(headlineContent = { Text(stringResource(R.string.setting_chat_appearance_assistant_opacity)) }, supportingContent = {
            Column {
                Text("${(appearance.assistantBubble.opacity * 100).toInt()}%")
                Slider(value = appearance.assistantBubble.opacity, onValueChange = { value ->
                    onChange { it.copy(assistantBubble = it.assistantBubble.copy(opacity = value)) }
                }, valueRange = 0f..1f)
            }
        })
    }
    editingUser?.let { user ->
        BubbleMaterialEditor(
            title = stringResource(if (user) R.string.setting_chat_appearance_user_bubble else R.string.setting_chat_appearance_assistant_bubble),
            initial = if (user) appearance.userBubble else appearance.assistantBubble,
            onSave = { value ->
                onChange { if (user) it.copy(userBubble = value) else it.copy(assistantBubble = value) }
                editingUser = null
            },
            onDismiss = { editingUser = null },
        )
    }
    if (editingTypography) {
        TypographyGradientEditor(initial = appearance.typography.gradient, onSave = { gradient ->
            onChange { it.copy(typography = it.typography.copy(gradient = gradient)) }
            editingTypography = false
        }, onDismiss = { editingTypography = false })
    }
}

@Composable
private fun AppearanceSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text("${value.toInt()} dp")
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
