package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/**
 * SPEC IA-RoundA §2.2：「聊天与输入」实体页（宿主路由 `Screen.SettingPreferencesGeneral` 不变）。
 * 未折叠主区 5 个决策单元（含就近条件子项）+ 两个同级 `settingAdvancedGroup` 单开手风琴；
 * 非 Lazy `Column + imePadding + verticalScroll`，IM 主壳只放非 Switch 摘要跳转行。
 */
@Composable
fun SettingPreferencesGeneralPage(
    vm: SettingVM = koinViewModel(),
    initialFoldId: String? = null,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val displaySetting = settings.displaySetting
    val navController = LocalNavController.current
    var activeFold by rememberSaveable { mutableStateOf(initialFoldId) }
    var createNewConversationOnStart by rememberSharedPreferenceBoolean("create_new_conversation_on_start", true)
    val imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        vm.updateSettings { current -> current.copy(displaySetting = transform(current.displaySetting)) }
    }

    val handle = rememberSettingRevealHost(
        spec = chatInputPageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = chatInputPageSpec.pageTopAnchorId,
    )

    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)
    val inputModeLabel = stringResource(
        if (displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING) {
            R.string.setting_display_page_chat_input_mode_hub_ring
        } else {
            R.string.setting_display_page_chat_input_mode_standard
        }
    )
    val shellModeLabel = stringResource(
        if (imMode) R.string.setting_appearance_shell_im else R.string.setting_appearance_shell_classic
    )
    val readingFoldTitle = stringResource(R.string.setting_chat_reading_details_title)
    val readingFoldHint = buildFoldHint(
        tokens = listOf(
            stringResource(R.string.setting_display_page_skip_crop_image_title) + ": " +
                (if (displaySetting.skipCropImage) enabledChip else disabledChip),
            stringResource(R.string.setting_general_lazy_long_message_title) + ": " +
                (if (displaySetting.enableLongMessageLazyRendering) enabledChip else disabledChip),
            stringResource(R.string.setting_display_page_volume_key_scroll_title) + ": " +
                (if (displaySetting.enableVolumeKeyScroll) "${(displaySetting.volumeKeyScrollRatio * 100).toInt()}%" else disabledChip),
        ),
        maxVisible = 2,
        fallback = readingFoldTitle,
    )
    val shellFoldTitle = stringResource(R.string.setting_chat_input_mode_shell_title)
    val shellFoldHint = buildFoldHint(tokens = listOf(inputModeLabel, shellModeLabel), fallback = shellFoldTitle)

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_chat_input_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        CompositionLocalProvider(
            LocalSettingAnchorRegistry provides handle.registry,
            LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
        ) {
            val topAnchorModifier = Modifier.settingAnchor(chatInputPageSpec.pageTopAnchorId)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding + appSkinPagePadding(extraHorizontal = 8.dp)),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                CardGroup(modifier = topAnchorModifier) {
                    chatInputMainItems(
                        displaySetting = displaySetting,
                        onUpdateDisplaySetting = ::updateDisplaySetting,
                    )
                }
                CardGroup {
                    settingAdvancedGroup(
                        title = readingFoldTitle,
                        hint = readingFoldHint,
                        foldId = "chat.reading_details",
                        expanded = activeFold == "chat.reading_details",
                        onToggle = { open -> activeFold = if (open) "chat.reading_details" else null },
                        highlighted = handle.highlightedAnchor.value == "chat.reading_details",
                    ) {
                        chatInputReadingDetailsFoldItems(
                            displaySetting = displaySetting,
                            imMode = imMode,
                            createNewConversationOnStart = createNewConversationOnStart,
                            onCreateNewConversationOnStartChange = { createNewConversationOnStart = it },
                            onUpdateDisplaySetting = ::updateDisplaySetting,
                        )
                    }
                }
                CardGroup {
                    settingAdvancedGroup(
                        title = shellFoldTitle,
                        hint = shellFoldHint,
                        foldId = "chat.input_mode_shell",
                        expanded = activeFold == "chat.input_mode_shell",
                        onToggle = { open -> activeFold = if (open) "chat.input_mode_shell" else null },
                        highlighted = handle.highlightedAnchor.value == "chat.input_mode_shell",
                    ) {
                        chatInputModeShellFoldItems(
                            displaySetting = displaySetting,
                            imMode = imMode,
                            onOpenInteractionShellSettings = { navController.navigate(Screen.SettingAppearanceInteraction) },
                            onUpdateDisplaySetting = ::updateDisplaySetting,
                        )
                    }
                }
            }
        }
    }
}
