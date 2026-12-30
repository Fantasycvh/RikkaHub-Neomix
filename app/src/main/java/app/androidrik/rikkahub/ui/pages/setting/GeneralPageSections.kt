package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.components.ui.AppSlider as Slider
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.provider.RetrySetting
import androidx.compose.material3.FilterChip
import app.androidrik.rikkahub.data.ai.LoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.parseLoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.RuleReminderSensitivity
import app.androidrik.rikkahub.data.ai.parseRuleReminderSensitivity
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.ui.components.ui.OutlinedNumberInput
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.data.ai.ToolCallLoopGuard
import androidx.compose.foundation.layout.width
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.PhoneUseSpeed
import androidx.compose.foundation.layout.FlowRow
import app.androidrik.rikkahub.ui.pages.setting.components.AppLockSettingGroup
import app.androidrik.rikkahub.ui.pages.setting.components.GenerationBehaviorSettings
import app.androidrik.rikkahub.ui.pages.setting.components.ToolContextBudgetSettingsCard
import app.androidrik.rikkahub.service.KeepAliveService
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun GeneralInputDisplaySection(
    displaySetting: DisplaySetting,
    updateDisplaySetting: (DisplaySetting) -> Unit,
) {
            run {
                var imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)
                val navController = LocalNavController.current
                var createNewConversationOnStart by rememberSharedPreferenceBoolean(
                    "create_new_conversation_on_start",
                    true
                )
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_page_im_mode)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
                        trailingContent = {
                            Switch(
                                checked = imMode,
                                onCheckedChange = {
                                    imMode = it
                                    navController.applyImMode(it)
                                },
                            )
                        },
                    )
                    item(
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
                                onCheckedChange = { createNewConversationOnStart = it }
                            )
                        },
                    )
                    // 会话配置盒模式（design-chat-config-consolidation.md）：开关同时决定盒是否呈现，
                    // 所以放常规页主组而不是外观高级折叠段——它改的是入口位置，不只是外观。
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_chat_config_box_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_chat_config_box_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.chatInputConfigBox,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(chatInputConfigBox = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_send_on_enter_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.sendOnEnter,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(sendOnEnter = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_show_message_jumper_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.showMessageJumper,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(showMessageJumper = it))
                                }
                            )
                        },
                    )
                    if (displaySetting.showMessageJumper) {
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_message_jumper_position_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.messageJumperOnLeft,
                                    onCheckedChange = {
                                        updateDisplaySetting(displaySetting.copy(messageJumperOnLeft = it))
                                    }
                                )
                            },
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_auto_scroll_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_auto_scroll_desc)) },
                    ) {
                        SegmentedPill(
                            options = ChatListScrollMode.entries,
                            selectedOption = displaySetting.chatListScrollMode,
                            onOptionSelected = { mode ->
                                // enableAutoScroll 同步冻结为 true：旧 boolean 已是迁移源
                                // （migrateScrollMode），显式选择后不再被旧值二次解释
                                updateDisplaySetting(displaySetting.copy(chatListScrollMode = mode, enableAutoScroll = true))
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
                        headlineContent = { Text(stringResource(R.string.setting_general_generation_animation_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.setting_general_generation_animation_desc))
                        },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.enableGenerationSizeAnimation,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(enableGenerationSizeAnimation = it))
                                },
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_general_lazy_long_message_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_general_lazy_long_message_desc)) },
                        trailingContent = {
                            Switch(checked = displaySetting.enableLongMessageLazyRendering,
                                onCheckedChange = { updateDisplaySetting(displaySetting.copy(enableLongMessageLazyRendering = it)) })
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_use_app_icon_style_loading_indicator_title)) },
                        supportingContent = {
                            Text(stringResource(R.string.setting_display_page_use_app_icon_style_loading_indicator_desc))
                        },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.useAppIconStyleLoadingIndicator,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(useAppIconStyleLoadingIndicator = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.enableMessageGenerationHapticEffect,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(enableMessageGenerationHapticEffect = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_skip_crop_image_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.skipCropImage,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(skipCropImage = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_as_file_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.pasteLongTextAsFile,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(pasteLongTextAsFile = it))
                                }
                            )
                        },
                    )
                    if (displaySetting.pasteLongTextAsFile) {
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_paste_long_text_threshold_title)) },
                            supportingContent = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = displaySetting.pasteLongTextThreshold.toFloat(),
                                        onValueChange = {
                                            updateDisplaySetting(displaySetting.copy(pasteLongTextThreshold = it.toInt()))
                                        },
                                        valueRange = 100f..10000f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(text = "${displaySetting.pasteLongTextThreshold}")
                                }
                            },
                        )
                    }
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.enableVolumeKeyScroll,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(enableVolumeKeyScroll = it))
                                }
                            )
                        },
                    )
                    if (displaySetting.enableVolumeKeyScroll) {
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_volume_key_scroll_ratio)) },
                            supportingContent = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Slider(
                                        value = displaySetting.volumeKeyScrollRatio,
                                        onValueChange = {
                                            updateDisplaySetting(displaySetting.copy(volumeKeyScrollRatio = it))
                                        },
                                        valueRange = 0.25f..1.0f,
                                        steps = 2,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(text = "${(displaySetting.volumeKeyScrollRatio * 100).toInt()}%")
                                }
                            }
                        )
                    }
                }
            }
}

@Composable
internal fun PureRequestGeneralSection(settings: Settings, vm: SettingVM) {
            CardGroup(
                modifier = Modifier.padding(horizontal = 8.dp),
                title = { Text(stringResource(R.string.setting_request_compatibility)) },
            ) {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_pure_request)) },
                    supportingContent = { Text(stringResource(R.string.setting_pure_request_desc)) },
                    trailingContent = {
                        Switch(
                            checked = settings.pureRequestEnabled,
                            onCheckedChange = { enabled -> vm.updateSettings { it.copy(pureRequestEnabled = enabled) } },
                        )
                    },
                )
                if (settings.pureRequestEnabled) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_pure_request_keep_tools)) },
                        supportingContent = { Text(stringResource(R.string.setting_pure_request_keep_tools_desc)) },
                        trailingContent = {
                            Switch(
                                checked = settings.pureRequestKeepTools,
                                onCheckedChange = { keep -> vm.updateSettings { it.copy(pureRequestKeepTools = keep) } },
                            )
                        },
                    )
                }
            }
}

@Composable
internal fun GenerationBehaviorGeneralSection(settings: Settings, vm: SettingVM) {
            CardGroup(
                modifier = Modifier.padding(horizontal = 8.dp),
                title = { Text(stringResource(R.string.setting_generation_behavior_title)) },
            ) {
                formItem {
                    GenerationBehaviorSettings(settings.retrySetting, settings.init) { transform ->
                        vm.updateSettings { it.copy(retrySetting = transform(it.retrySetting)) }
                    }
                }
            }
}

@Composable
internal fun PhoneUseSpeedGeneralSection(settings: Settings, vm: SettingVM) {
            if (PhoneUseManager.isSupported) {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_phone_use_speed_title)) },
                ) {
                    formItem {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.setting_phone_use_speed_desc))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PhoneUseSpeed.entries.forEach { speed ->
                                    FilterChip(
                                        selected = settings.phoneUseSpeed == speed,
                                        onClick = { vm.updateSettings { it.copy(phoneUseSpeed = speed) } },
                                        label = {
                                            Text(
                                                stringResource(
                                                    when (speed) {
                                                        PhoneUseSpeed.FAST -> R.string.setting_phone_use_speed_fast
                                                        PhoneUseSpeed.STANDARD -> R.string.setting_phone_use_speed_standard
                                                        PhoneUseSpeed.SLOW -> R.string.setting_phone_use_speed_slow
                                                    }
                                                )
                                            )
                                        },
                                    )
                                }
                            }
                            Text(
                                stringResource(
                                    R.string.setting_phone_use_speed_timing,
                                    settings.phoneUseSpeed.settleMillis,
                                    settings.phoneUseSpeed.openAppMillis,
                                )
                            )
                        }
                    }
                }
            }
}
