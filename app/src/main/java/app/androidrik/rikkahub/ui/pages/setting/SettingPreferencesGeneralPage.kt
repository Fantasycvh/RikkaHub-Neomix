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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import app.androidrik.rikkahub.ui.pages.setting.search.rememberAdvancedRevealHighlight
import app.androidrik.rikkahub.data.datastore.BackgroundEffectType
import app.androidrik.rikkahub.data.datastore.ChatListScrollMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.LiquidGlassReadabilityMode
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.datastore.PhoneUseSpeed
import androidx.compose.foundation.layout.FlowRow
import app.androidrik.rikkahub.ui.pages.setting.components.GenerationBehaviorSettings
import app.androidrik.rikkahub.ui.pages.setting.components.ToolContextBudgetSettingsCard
import app.androidrik.rikkahub.service.KeepAliveService
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import app.androidrik.rikkahub.ui.theme.rememberAppSkin
import app.androidrik.rikkahub.ui.theme.topBarMode
import app.androidrik.rikkahub.ui.theme.withTopBarMode

@Composable
fun SettingPreferencesGeneralPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    val skin = rememberAppSkin(displaySetting).skin
    val revealSection = remember { SettingSearchReveal.consumeRoute(Screen.SettingPreferencesGeneral) }
    var glassAdvancedExpanded by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(revealSection == SettingAdvancedSection.GENERAL_GLASS)
    }
    val glassAdvancedHighlighted = rememberAdvancedRevealHighlight(
        revealSection == SettingAdvancedSection.GENERAL_GLASS,
    )

    fun updateDisplaySetting(setting: DisplaySetting) {
        displaySetting = setting
        vm.updateSettings(settings.copy(displaySetting = setting))
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.setting_page_preferences_general))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors)
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding + PaddingValues(8.dp)),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            run {
                var createNewConversationOnStart by rememberSharedPreferenceBoolean(
                    "create_new_conversation_on_start",
                    true
                )
                val glassAdvancedTitle = stringResource(R.string.setting_general_input_glass_advanced_title)
                val glassAdvancedHint = stringResource(R.string.setting_general_input_glass_advanced_hint)
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_create_new_conversation_on_start_desc)) },
                        trailingContent = {
                            Switch(
                                checked = createNewConversationOnStart,
                                onCheckedChange = { createNewConversationOnStart = it }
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
                        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_blur_effect_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_blur_effect_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.enableBlurEffect,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(enableBlurEffect = it))
                                }
                            )
                        },
                    )
                    // 输入栏的方案二选一（模糊/液态玻璃），开关打开时露出
                    if (displaySetting.enableBlurEffect) {
                        item {
                            EffectTypePill(
                                selected = displaySetting.inputEffectType,
                                onSelect = { updateDisplaySetting(displaySetting.copy(inputEffectType = it)) },
                            )
                        }
                    }
                    // 低频外观项收「高级」折叠段（默认收起；CardGroup 是 Column 实现，无 Lazy IME 坑）
                    advancedGroup(
                        title = glassAdvancedTitle,
                        hint = glassAdvancedHint,
                        expanded = glassAdvancedExpanded,
                        onToggle = { glassAdvancedExpanded = it },
                        highlighted = glassAdvancedHighlighted,
                    ) {
                        // 方向 B：输入栏浮动 pill 形态（胶囊 + 键盘上方浮动）
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_pill_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_chat_input_pill_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.chatInputFloatingPill,
                                    onCheckedChange = {
                                        updateDisplaySetting(displaySetting.copy(chatInputFloatingPill = it))
                                    }
                                )
                            },
                        )
                        // 低频图标组淡入淡出，仅 pill 形态有意义——随母开关折叠显示
                        if (displaySetting.chatInputFloatingPill) {
                            item(
                                headlineContent = { Text(stringResource(R.string.setting_display_page_chat_input_icon_fade_title)) },
                                supportingContent = { Text(stringResource(R.string.setting_display_page_chat_input_icon_fade_desc)) },
                                trailingContent = {
                                    Switch(
                                        checked = displaySetting.chatInputIconFade,
                                        onCheckedChange = {
                                            updateDisplaySetting(displaySetting.copy(chatInputIconFade = it))
                                        }
                                    )
                                },
                            )
                        }
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_glass_theme_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_glass_theme_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enableGlassTheme,
                                    onCheckedChange = {
                                        updateDisplaySetting(displaySetting.copy(enableGlassTheme = it))
                                    }
                                )
                            },
                        )
                        // 列表玻璃层的方案二选一，开关打开时露出
                        if (displaySetting.enableGlassTheme) {
                            item {
                                EffectTypePill(
                                    selected = displaySetting.listGlassEffectType,
                                    onSelect = { updateDisplaySetting(displaySetting.copy(listGlassEffectType = it)) },
                                )
                            }
                        }
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_top_bar_blur_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_top_bar_blur_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enableTopBarBlur,
                                    onCheckedChange = {
                                        updateDisplaySetting(displaySetting.copy(enableTopBarBlur = it))
                                    }
                                )
                            },
                        )
                        // 顶栏的方案二选一，开关打开时露出
                        if (displaySetting.enableTopBarBlur) {
                            item {
                                EffectTypePill(
                                    selected = displaySetting.topBarEffectType,
                                    onSelect = { updateDisplaySetting(displaySetting.copy(topBarEffectType = it)) },
                                )
                            }
                        }
                        // 方向 C：聊天域之外的页面顶栏玻璃（设置页等）；AMOLED 纯黑下消费点自动禁用
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_display_page_enable_page_glass_theme_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_display_page_enable_page_glass_theme_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = displaySetting.enablePageGlassTheme,
                                    onCheckedChange = {
                                        updateDisplaySetting(displaySetting.copy(enablePageGlassTheme = it))
                                    }
                                )
                            },
                        )
                        if (displaySetting.enablePageGlassTheme) {
                            item {
                                EffectTypePill(
                                    selected = displaySetting.pageGlassEffectType,
                                    onSelect = { updateDisplaySetting(displaySetting.copy(pageGlassEffectType = it)) },
                                )
                            }
                        }
                        // 顶栏样式二选一（上游 b40d7a273 两套共存）：整条模糊=现状；浮动胶囊=
                        // 按钮各自带胶囊背景（效果跟随输入栏开关），开启后整条穿底让位
                        if (displaySetting.enableTopBarBlur) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.setting_display_page_top_bar_style_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SegmentedPill(
                                        options = TopBarChromeStyle.entries,
                                        selectedOption = skin.topBarMode(displaySetting),
                                        onOptionSelected = { mode ->
                                            displaySetting = displaySetting.withTopBarMode(mode)
                                            vm.updateSettings { current -> current.copy(displaySetting = current.displaySetting.withTopBarMode(mode)) }
                                        },
                                        optionToString = { style ->
                                            when (style) {
                                                TopBarChromeStyle.FULL_BAR -> stringResource(R.string.setting_display_page_top_bar_style_full_bar)
                                                TopBarChromeStyle.CAPSULES -> stringResource(R.string.setting_display_page_top_bar_style_capsules)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                        // 玻璃上文字可读性（对照 BiliPai LiquidGlassReadabilityMode）：任一效果开启时露出
                        if (displaySetting.enableBlurEffect || displaySetting.enableGlassTheme || displaySetting.enableTopBarBlur) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.setting_display_page_liquid_glass_readability_title))
                                    Text(
                                        text = stringResource(R.string.setting_display_page_liquid_glass_readability_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SegmentedPill(
                                        options = LiquidGlassReadabilityMode.entries,
                                        selectedOption = displaySetting.liquidGlassReadabilityMode,
                                        onOptionSelected = {
                                            updateDisplaySetting(displaySetting.copy(liquidGlassReadabilityMode = it))
                                        },
                                        optionToString = { mode ->
                                            when (mode) {
                                                LiquidGlassReadabilityMode.AUTO -> stringResource(R.string.setting_display_page_liquid_glass_readability_auto)
                                                LiquidGlassReadabilityMode.STABLE_CONTENT -> stringResource(R.string.setting_display_page_liquid_glass_readability_stable)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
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

            run {
                var retrySetting by remember(settings) { mutableStateOf(settings.retrySetting) }
                // 本地权威编辑态 + 去抖单向写出（AGENTS「TextField Host Rules」第 4 条；范本 1808d418f）。
                // 旧写法是 `remember(settings)` 文本缓冲：每次设置回声（含本框自己的落盘回声）都把
                // 缓冲重置成「已提交值」，等于把活跃编辑框每 250ms 重置一次 ⇒ 逐字符抖动/丢字（P1）。
                // resetKey = settings.init：首帧占位 Settings 加载完成后只重建一次本地态。
                // 间隔序列以文本编辑；仅合法值才落盘
                val delaysState = rememberPersistedTextFieldState(
                    externalValue = settings.retrySetting.delaysSeconds.joinToString(","),
                    resetKey = settings.init,
                    onCommit = { text ->
                        RetrySetting.parseDelays(text)?.let { delays ->
                            vm.updateSettings {
                                it.copy(retrySetting = it.retrySetting.copy(delaysSeconds = delays))
                            }
                        }
                    },
                )
                // #1812 半截字数阈值以文本编辑；仅合法值落盘
                val partialCharsState = rememberPersistedTextFieldState(
                    externalValue = settings.retrySetting.partialOutputMinChars.toString(),
                    resetKey = settings.init,
                    onCommit = { text ->
                        text.toIntOrNull()?.let { parsedChars ->
                            vm.updateSettings {
                                it.copy(
                                    retrySetting = it.retrySetting.copy(
                                        partialOutputMinChars = parsedChars.coerceAtLeast(1)
                                    )
                                )
                            }
                        }
                    },
                )

                fun updateRetrySetting(transform: (RetrySetting) -> RetrySetting) {
                    retrySetting = transform(retrySetting)
                    vm.updateSettings { it.copy(retrySetting = transform(it.retrySetting)) }
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_retry_title)) },
                ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_retry_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_retry_desc)) },
                        trailingContent = {
                            Switch(
                                checked = retrySetting.enabled,
                                onCheckedChange = { enabled ->
                                    updateRetrySetting { it.copy(enabled = enabled) }
                                }
                            )
                        },
                    )
                    if (retrySetting.enabled) {
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_retry_delays_title)) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(stringResource(R.string.setting_retry_delays_desc))
                                    val parsed = RetrySetting.parseDelays(delaysState.text.toString())
                                    OutlinedTextField(
                                        state = delaysState,
                                        isError = parsed == null,
                                        supportingText = if (parsed == null) {
                                            { Text(stringResource(R.string.setting_retry_delays_invalid)) }
                                        } else {
                                            {
                                                Text(
                                                    stringResource(R.string.setting_retry_delays_title) +
                                                        ": ${parsed.size} · " +
                                                        parsed.sum().toString() + "s"
                                                )
                                            }
                                        },
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_retry_keep_partial_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_retry_keep_partial_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = retrySetting.keepPartialOnFailure,
                                    onCheckedChange = { keep ->
                                        updateRetrySetting { it.copy(keepPartialOnFailure = keep) }
                                    }
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_retry_after_partial_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_retry_after_partial_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = retrySetting.retryAfterPartial,
                                    onCheckedChange = { retry ->
                                        updateRetrySetting { it.copy(retryAfterPartial = retry) }
                                    }
                                )
                            },
                        )
                        item(
                            headlineContent = { Text(stringResource(R.string.setting_retry_partial_chars_title)) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(stringResource(R.string.setting_retry_partial_chars_desc))
                                    OutlinedTextField(
                                        state = partialCharsState,
                                        // 仅数字、最多 5 位（阈值上限 99999）：与旧 onValueChange
                                        // 逐键过滤等价，在输入变换层拒绝，不写回、不改写用户原文。
                                        inputTransformation = InputTransformation {
                                            if (length > 5 || !asCharSequence().all(Char::isDigit)) {
                                                revertAllChanges()
                                            }
                                        },
                                        supportingText = {
                                            val applied = partialCharsState.text.toString()
                                                .toIntOrNull()?.coerceAtLeast(1)
                                                ?: retrySetting.partialOutputMinChars
                                            Text(
                                                stringResource(
                                                    R.string.setting_retry_partial_chars_applied,
                                                    applied
                                                )
                                            )
                                        },
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                        )
                    }
                }
            }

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

            ToolContextBudgetSettingsCard(settings, vm)
            KeepAliveSettingGroup()

            CardGroup(
                modifier = Modifier.padding(horizontal = 8.dp),
                title = { Text(stringResource(R.string.setting_page_tts_settings)) },
            ) {
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.ttsOnlyReadQuoted,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(ttsOnlyReadQuoted = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.ttsOnlyReadOutsideBrackets,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(ttsOnlyReadOutsideBrackets = it))
                                }
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_desc)) },
                        trailingContent = {
                            Switch(
                                checked = displaySetting.autoPlayTTSAfterGeneration,
                                onCheckedChange = {
                                    updateDisplaySetting(displaySetting.copy(autoPlayTTSAfterGeneration = it))
                                }
                            )
                        },
                    )
            }

            GuardrailsSettingGroup()
        }
    }
}

/**
 * 护栏与预算设置分组（peer ⑤ Tier 1 可配置化）：把此前写死的护栏/预算常量暴露为设置项。
 *
 * - LoopGuard 开关、灵敏度及成功/失败重复阈值
 * - workspace 单轮预算（字符/步数）、子代理并行上限、后台任务时长上限：全局数值
 *
 * LoopGuard 在每次工具调用前读取最新设置；其余护栏仍在会话/管理器创建时读取。
 */
@Composable
private fun GuardrailsSettingGroup(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sensitivity = parseLoopGuardSensitivity(settings.loopGuardSensitivity)

    CardGroup(
        modifier = Modifier.padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_page_guardrails_title)) },
    ) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_guardrails_loop_guard_toggle_title)) },
            supportingContent = { Text(stringResource(R.string.setting_guardrails_loop_guard_toggle_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.loopGuardEnabled,
                    onCheckedChange = { enabled -> vm.updateSettings { it.copy(loopGuardEnabled = enabled) } },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_loop_guard)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_loop_guard_desc)) },
            trailingContent = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoopGuardSensitivity.entries.forEach { level ->
                        FilterChip(
                            selected = sensitivity == level,
                            enabled = settings.loopGuardEnabled,
                            onClick = {
                                vm.updateSettings { it.copy(loopGuardSensitivity = level.name) }
                            },
                            label = {
                                Text(
                                    when (level) {
                                        LoopGuardSensitivity.STRICT -> stringResource(R.string.guard_sensitivity_strict)
                                        LoopGuardSensitivity.STANDARD -> stringResource(R.string.guard_sensitivity_standard)
                                        LoopGuardSensitivity.LOOSE -> stringResource(R.string.guard_sensitivity_loose)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            },
        )
        if (settings.loopGuardEnabled) {
            formItem {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PersistedIntSetting(
                        label = stringResource(R.string.setting_guardrails_loop_repeat_limit_label),
                        value = settings.loopGuardRepeatLimit,
                        range = 0..ToolCallLoopGuard.MAX_REPEAT_LIMIT,
                        resetKey = settings.init,
                        onCommit = { value -> vm.updateSettings { it.copy(loopGuardRepeatLimit = value) } },
                        description = stringResource(R.string.setting_guardrails_loop_repeat_limit_desc),
                    )
                    PersistedIntSetting(
                        label = stringResource(R.string.setting_guardrails_loop_failure_limit_label),
                        value = settings.loopGuardFailureRepeatLimit,
                        range = 0..ToolCallLoopGuard.MAX_REPEAT_LIMIT,
                        resetKey = settings.init,
                        onCommit = { value -> vm.updateSettings { it.copy(loopGuardFailureRepeatLimit = value) } },
                        description = stringResource(R.string.setting_guardrails_loop_failure_limit_desc),
                    )
                }
            }
        }
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.ruleReminderEnabled,
                    onCheckedChange = {
                        vm.updateSettings(settings.copy(ruleReminderEnabled = it))
                    },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_level)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_rule_reminder_level_desc)) },
            trailingContent = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RuleReminderSensitivity.entries.forEach { level ->
                        FilterChip(
                            selected = parseRuleReminderSensitivity(settings.ruleReminderSensitivity) == level,
                            enabled = settings.ruleReminderEnabled,
                            onClick = {
                                vm.updateSettings(settings.copy(ruleReminderSensitivity = level.name))
                            },
                            label = {
                                Text(
                                    when (level) {
                                        RuleReminderSensitivity.STRICT -> stringResource(R.string.guard_sensitivity_strict)
                                        RuleReminderSensitivity.STANDARD -> stringResource(R.string.guard_sensitivity_standard)
                                        RuleReminderSensitivity.LOOSE -> stringResource(R.string.guard_sensitivity_loose)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_chars)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_chars_desc)) },
            trailingContent = {
                OutlinedNumberInput(
                    value = settings.workspaceTurnBudgetChars / 1024,
                    onValueChange = {
                        vm.updateSettings(
                            // 0 = 不受限；非 0 保持原有下限
                            settings.copy(
                                workspaceTurnBudgetChars = if (it == 0) 0 else (it * 1024).coerceAtLeast(32_768)
                            )
                        )
                    },
                    label = stringResource(R.string.setting_page_guardrails_unit_kchars),
                    modifier = Modifier.width(96.dp),
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_steps)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_turn_budget_steps_desc)) },
            trailingContent = {
                OutlinedNumberInput(
                    value = settings.workspaceTurnMaxSteps,
                    onValueChange = {
                        vm.updateSettings(settings.copy(workspaceTurnMaxSteps = it))
                    },
                    label = stringResource(R.string.setting_page_guardrails_unit_steps),
                    modifier = Modifier.width(96.dp),
                )
            },
        )
        // Phone Use 只在 Android 11+ 可用；旧系统上不显示这条（避免无效设置）
        if (PhoneUseManager.isSupported) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_page_guardrails_phone_use_steps)) },
                supportingContent = { Text(stringResource(R.string.setting_page_guardrails_phone_use_steps_desc)) },
                trailingContent = {
                    OutlinedNumberInput(
                        value = settings.phoneUseTurnMaxSteps,
                        onValueChange = {
                            vm.updateSettings(settings.copy(phoneUseTurnMaxSteps = it))
                        },
                        label = stringResource(R.string.setting_page_guardrails_unit_steps),
                        modifier = Modifier.width(96.dp),
                    )
                },
            )
        }
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_subagent_concurrency)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_subagent_concurrency_desc)) },
            trailingContent = {
                OutlinedNumberInput(
                    value = settings.subagentMaxConcurrentRuns,
                    onValueChange = {
                        vm.updateSettings(settings.copy(subagentMaxConcurrentRuns = it))
                    },
                    label = stringResource(R.string.setting_page_guardrails_unit_runs),
                    modifier = Modifier.width(96.dp),
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_guardrails_task_duration)) },
            supportingContent = { Text(stringResource(R.string.setting_page_guardrails_task_duration_desc)) },
            trailingContent = {
                OutlinedNumberInput(
                    value = settings.workspaceTaskMaxDurationMinutes,
                    onValueChange = {
                        vm.updateSettings(settings.copy(workspaceTaskMaxDurationMinutes = it))
                    },
                    label = stringResource(R.string.setting_page_guardrails_unit_minutes),
                    modifier = Modifier.width(96.dp),
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_task_center_enabled)) },
            supportingContent = { Text(stringResource(R.string.setting_page_task_center_enabled_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.taskCenterEnabled,
                    onCheckedChange = { vm.updateSettings(settings.copy(taskCenterEnabled = it)) },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_namespaced_notifications)) },
            supportingContent = { Text(stringResource(R.string.setting_page_namespaced_notifications_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.namespacedNotifications,
                    onCheckedChange = { vm.updateSettings(settings.copy(namespacedNotifications = it)) },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_dynamic_run_gate)) },
            supportingContent = { Text(stringResource(R.string.setting_page_dynamic_run_gate_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.dynamicRunGate,
                    onCheckedChange = { vm.updateSettings(settings.copy(dynamicRunGate = it)) },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_kill_shell_on_run_cancel)) },
            supportingContent = { Text(stringResource(R.string.setting_page_kill_shell_on_run_cancel_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.killShellTasksOnRunCancel,
                    onCheckedChange = { vm.updateSettings(settings.copy(killShellTasksOnRunCancel = it)) },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_guardrails_bg_task_auto_resume_title)) },
            supportingContent = { Text(stringResource(R.string.setting_guardrails_bg_task_auto_resume_desc)) },
            trailingContent = {
                Switch(settings.workspaceTaskNoticeEnabled, { vm.updateSettings(settings.copy(workspaceTaskNoticeEnabled = it)) })
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_scheduled_headless)) },
            supportingContent = { Text(stringResource(R.string.setting_page_scheduled_headless_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.scheduledHeadlessEnabled,
                    onCheckedChange = { vm.updateSettings(settings.copy(scheduledHeadlessEnabled = it)) },
                )
            },
        )
        item(
            headlineContent = { Text(stringResource(R.string.setting_page_tool_schema_compact_title)) },
            supportingContent = { Text(stringResource(R.string.setting_page_tool_schema_compact_desc)) },
            trailingContent = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(0, 1, 2).forEach { level ->
                        FilterChip(
                            selected = settings.toolSchemaCompactLevel == level,
                            onClick = {
                                vm.updateSettings(settings.copy(toolSchemaCompactLevel = level))
                            },
                            label = {
                                Text(
                                    stringResource(
                                        when (level) {
                                            1 -> R.string.setting_page_tool_schema_compact_balanced
                                            2 -> R.string.setting_page_tool_schema_compact_aggressive
                                            else -> R.string.setting_page_tool_schema_compact_off
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            },
        )
    }
}

/**
 * 后台保活设置分组：开关（SharedPreferences keep_alive）+ 前置条件引导。
 *
 * 电池优化白名单/通知权限状态在每次 ON_RESUME 后重新计算——用户从系统设置
 * 授权返回时状态自动刷新，无需手动重建页面。
 */
@Composable
private fun KeepAliveSettingGroup() {
    val context = LocalContext.current
    var enabled by rememberSharedPreferenceBoolean(KeepAliveService.PREF_KEY, false)

    // 从系统设置页授权返回后刷新前置条件状态
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationGranted = remember(resumeTick) { KeepAliveService.hasNotificationPermission(context) }
    val batteryIgnored = remember(resumeTick) { KeepAliveService.isIgnoringBatteryOptimizations(context) }

    CardGroup(
        modifier = Modifier.padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_keep_alive_title)) },
    ) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_keep_alive_title)) },
            supportingContent = { Text(stringResource(R.string.setting_keep_alive_desc)) },
            trailingContent = {
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        enabled = checked
                        KeepAliveService.setEnabled(context, checked)
                        when {
                            checked && notificationGranted -> KeepAliveService.start(context)
                            !checked -> KeepAliveService.stop(context)
                            // 开启但缺通知权限：不启动，由下面的引导行提示
                        }
                    }
                )
            },
        )
        if (enabled && !notificationGranted) {
            item(
                headlineContent = {
                    Text(
                        stringResource(R.string.setting_keep_alive_notification_missing),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
            )
        }
        if (enabled && notificationGranted && !batteryIgnored) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_keep_alive_battery_request)) },
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(KeepAliveService.batteryOptimizationIntent(context))
                    }
                },
            )
        }
        if (enabled && batteryIgnored) {
            item(
                headlineContent = { Text(stringResource(R.string.setting_keep_alive_battery_ok)) },
            )
        }
    }
}


/** 单处消费点（输入栏 / 顶栏 / 列表玻璃层）的方案二选一：模糊 / 液态玻璃。 */
@Composable
private fun EffectTypePill(selected: BackgroundEffectType, onSelect: (BackgroundEffectType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setting_display_page_background_effect_type))
        SegmentedPill(
            options = BackgroundEffectType.entries,
            selectedOption = selected,
            onOptionSelected = onSelect,
            optionToString = { type ->
                when (type) {
                    BackgroundEffectType.BLUR -> stringResource(R.string.setting_display_page_background_effect_blur)
                    BackgroundEffectType.GLASS -> stringResource(R.string.setting_display_page_background_effect_glass)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
