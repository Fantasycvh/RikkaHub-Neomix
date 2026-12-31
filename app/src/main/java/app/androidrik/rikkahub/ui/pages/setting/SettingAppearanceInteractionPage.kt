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
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.pages.setting.components.SettingUiGlassSection
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.chatInputFloatingPill
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/**
 * Appearance Hub subpage: glass/blur effects, floating capsule, and main shell mode (Classic Drawer / IM Hub).
 * Input interaction mode (`STANDARD`/`HUB_RING`) lives in 聊天与输入 (`Screen.SettingPreferencesGeneral`).
 */
@Composable
fun SettingAppearanceInteractionPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    var displaySetting by remember(settings) { mutableStateOf(settings.displaySetting) }
    var imMode by rememberSharedPreferenceBoolean(IM_MODE_PREFERENCE, false)
    var glassAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        displaySetting = transform(displaySetting)
        vm.updateSettings { current -> current.copy(displaySetting = transform(current.displaySetting)) }
    }

    // Match the effective skin override used to render the conditional icon-fade row.
    val pillActive = LocalAppSkin.current.skin.chatInputFloatingPill(displaySetting)
    val revealSettings = remember(settings, pillActive) {
        settings.copy(displaySetting = settings.displaySetting.copy(chatInputFloatingPill = pillActive))
    }
    val handle = rememberSettingRevealHost(
        spec = interactionPageSpec,
        settings = revealSettings,
        onSelectTab = { },
        onExpandFold = { fold -> if (fold == SettingAdvancedSection.UI_GLASS) glassAdvancedExpanded = true },
        pageTopAnchorId = interactionPageSpec.pageTopAnchorId,
    )
    val glassAdvancedHighlighted = handle.highlightedAnchor.value == SettingAdvancedSection.UI_GLASS
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    GlassTopBarScaffold(
        displaySetting = displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_appearance_interaction_title)) },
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding + appSkinPagePadding()),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                Column(modifier = Modifier.settingAnchor("SettingAppearanceInteraction.top")) {
                    SettingUiGlassSection(
                        displaySetting = displaySetting,
                        skin = LocalAppSkin.current.skin,
                        advancedExpanded = glassAdvancedExpanded,
                        onAdvancedExpandedChange = { glassAdvancedExpanded = it },
                        advancedHighlighted = glassAdvancedHighlighted,
                        onUpdateDisplaySetting = ::updateDisplaySetting,
                    )
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_appearance_shell_mode_title)) },
                ) {
                    formItem(
                        anchorId = "interaction.shell_mode",
                        headlineContent = { Text(stringResource(R.string.setting_page_im_mode)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_im_mode_desc)) },
                    ) {
                        SegmentedPill(
                            options = listOf(false, true),
                            selectedOption = imMode,
                            onOptionSelected = { enabled ->
                                imMode = enabled
                                navController.applyImMode(enabled)
                            },
                            optionToString = { enabled ->
                                if (enabled) stringResource(R.string.setting_appearance_shell_im)
                                else stringResource(R.string.setting_appearance_shell_classic)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
