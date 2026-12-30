package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill

/**
 * SPEC IA-RoundA §2.2：「聊天与输入」未折叠主区（5 个决策单元 + 2 个就近条件子项）。
 * 字段、默认值与写回语义保持原样；IM 主壳 Switch 不在此重复挂载。
 */
internal fun CardGroupScope.chatInputMainItems(
    displaySetting: DisplaySetting,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    item(
        anchorId = "chat.send_on_enter",
        headlineContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.sendOnEnter,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(sendOnEnter = enabled) }
                },
            )
        },
    )
    item(
        anchorId = "chat.config_box",
        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_config_box_title)) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.setting_display_page_chat_config_box_desc))
                if (displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING) {
                    Text(
                        text = stringResource(R.string.setting_display_page_chat_config_box_hub_ring_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        trailingContent = {
            Switch(
                checked = displaySetting.chatInputConfigBox,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(chatInputConfigBox = enabled) }
                },
            )
        },
    )
    formItem(
        anchorId = "chat.auto_scroll_mode",
        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_auto_scroll_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_auto_scroll_desc)) },
    ) {
        SegmentedPill(
            options = ChatListScrollMode.entries,
            selectedOption = displaySetting.chatListScrollMode,
            onOptionSelected = { mode ->
                // enableAutoScroll 同步冻结为 true：旧 boolean 已是迁移源，显式选择后不再被旧值二次解释
                onUpdateDisplaySetting { current -> current.copy(chatListScrollMode = mode, enableAutoScroll = true) }
            },
            optionToString = { mode ->
                when (mode) {
                    ChatListScrollMode.BOTTOM -> stringResource(R.string.setting_display_page_auto_scroll_mode_bottom)
                    ChatListScrollMode.ANCHOR_START -> stringResource(R.string.setting_display_page_auto_scroll_mode_anchor_start)
                    ChatListScrollMode.NONE -> stringResource(R.string.setting_display_page_auto_scroll_mode_none)
                }
            },
        )
    }
    item(
        anchorId = "chat.show_message_jumper",
        headlineContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.showMessageJumper,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(showMessageJumper = enabled) }
                },
            )
        },
    )
    if (displaySetting.showMessageJumper) {
        item(
            anchorId = "chat.message_jumper_on_left",
            headlineContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.messageJumperOnLeft,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { current -> current.copy(messageJumperOnLeft = enabled) }
                    },
                )
            },
        )
    }
    item(
        anchorId = "chat.paste_long_text_as_file",
        headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.pasteLongTextAsFile,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(pasteLongTextAsFile = enabled) }
                },
            )
        },
    )
    if (displaySetting.pasteLongTextAsFile) {
        item(
            anchorId = "chat.paste_long_text_threshold",
            headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_threshold_title)) },
            supportingContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Slider(
                        value = displaySetting.pasteLongTextThreshold.toFloat(),
                        onValueChange = { value ->
                            onUpdateDisplaySetting { current -> current.copy(pasteLongTextThreshold = value.toInt()) }
                        },
                        valueRange = 100f..10000f,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = "${displaySetting.pasteLongTextThreshold}")
                }
            },
        )
    }
}

/**
 * SPEC IA-RoundA §2.2：同级折叠 1「阅读、附件与浏览细节」成员。
 * SharedPreferences `create_new_conversation_on_start` 与 IM 只读态由页面传入，原 key 与原 enabled/提示分支不变。
 */
internal fun CardGroupScope.chatInputReadingDetailsFoldItems(
    displaySetting: DisplaySetting,
    imMode: Boolean,
    createNewConversationOnStart: Boolean,
    onCreateNewConversationOnStartChange: (Boolean) -> Unit,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    item(
        anchorId = "chat.skip_crop_image",
        headlineContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.skipCropImage,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(skipCropImage = enabled) }
                },
            )
        },
    )
    item(
        anchorId = "chat.lazy_long_message",
        headlineContent = { Text(stringResource(R.string.setting_general_lazy_long_message_title)) },
        supportingContent = { Text(stringResource(R.string.setting_general_lazy_long_message_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableLongMessageLazyRendering,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(enableLongMessageLazyRendering = enabled) }
                },
            )
        },
    )
    item(
        anchorId = "chat.volume_key_scroll",
        headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableVolumeKeyScroll,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(enableVolumeKeyScroll = enabled) }
                },
            )
        },
    )
    if (displaySetting.enableVolumeKeyScroll) {
        item(
            anchorId = "chat.volume_key_scroll_ratio",
            headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_ratio)) },
            supportingContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Slider(
                        value = displaySetting.volumeKeyScrollRatio,
                        onValueChange = { value ->
                            onUpdateDisplaySetting { current -> current.copy(volumeKeyScrollRatio = value) }
                        },
                        valueRange = 0.25f..1.0f,
                        steps = 2,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = "${(displaySetting.volumeKeyScrollRatio * 100).toInt()}%")
                }
            },
        )
    }
    item(
        anchorId = "chat.create_new_conversation_on_start",
        headlineContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_title)) },
        supportingContent = {
            Text(
                stringResource(
                    if (imMode) {
                        R.string.setting_display_page_create_new_conversation_on_start_im_hint
                    } else {
                        R.string.setting_display_page_create_new_conversation_on_start_desc
                    }
                )
            )
        },
        trailingContent = {
            Switch(
                checked = createNewConversationOnStart,
                enabled = !imMode,
                onCheckedChange = onCreateNewConversationOnStartChange,
            )
        },
    )
}

/**
 * SPEC IA-RoundA §2.2：同级折叠 2「输入模式与外壳」成员。
 * 输入交互 Pill 从玻璃组迁入；IM 主壳只放非 Switch 摘要跳转行，主编辑 Pill 留在 SettingAppearanceInteraction。
 */
internal fun CardGroupScope.chatInputModeShellFoldItems(
    displaySetting: DisplaySetting,
    imMode: Boolean,
    onOpenInteractionShellSettings: () -> Unit,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    formItem(
        anchorId = "chat.input_interaction_mode",
        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_interaction_mode_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_chat_input_interaction_mode_desc)) },
    ) {
        SegmentedPill(
            options = ChatInputInteractionMode.entries,
            selectedOption = displaySetting.chatInputInteractionMode,
            onOptionSelected = { mode ->
                onUpdateDisplaySetting { current -> current.copy(chatInputInteractionMode = mode) }
            },
            optionToString = { mode ->
                when (mode) {
                    ChatInputInteractionMode.STANDARD -> stringResource(R.string.setting_display_page_chat_input_mode_standard)
                    ChatInputInteractionMode.HUB_RING -> stringResource(R.string.setting_display_page_chat_input_mode_hub_ring)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING) {
        item(
            anchorId = "chat.hub_ring_double_tap",
            headlineContent = { Text(stringResource(R.string.setting_display_page_hub_ring_double_tap_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_hub_ring_double_tap_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.hubRingDoubleTapEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { current -> current.copy(hubRingDoubleTapEnabled = enabled) }
                    },
                )
            },
        )
    }
    item(
        anchorId = "chat.im_mode_link",
        onClick = onOpenInteractionShellSettings,
        headlineContent = { Text(stringResource(R.string.setting_appearance_shell_mode_title)) },
        supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
        trailingValue = {
            CardGroupValueChip(
                stringResource(
                    if (imMode) R.string.setting_appearance_shell_im else R.string.setting_appearance_shell_classic
                )
            )
        },
    )
}
