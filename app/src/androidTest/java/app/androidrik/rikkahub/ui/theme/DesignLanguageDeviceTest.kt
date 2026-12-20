package app.androidrik.rikkahub.ui.theme

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.ui.pages.setting.components.DesignLanguageMultiSurfacePreview
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.foundation.layout.size
import app.androidrik.rikkahub.ui.components.message.ChatBubbleSurface
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.decodePreferenceFields
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ui.AppSlider
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.setting.components.AppSkinEditor
import com.dokar.sonner.rememberToasterState
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesignLanguageDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { rule ->
        var host: SketchTestHostActivity? = null
        rule.scenario.onActivity { host = it }
        requireNotNull(host)
    }

    @Test fun sliderDragsAndTracksExternalValuesAcrossDesignLanguages() {
        var language by mutableStateOf(UiDesignLanguage.MATERIAL_YOU)
        var value by mutableFloatStateOf(-2f)
        var commits = 0
        compose.setContent {
            AppSkinTheme(ResolvedAppSkin(AppSkin(designLanguage = language)), lightColorScheme()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppSlider(
                        value = value,
                        onValueChange = { value = it },
                        onValueChangeFinished = { commits++ },
                        valueRange = -2f..2f,
                        steps = 3,
                        modifier = Modifier.fillMaxWidth(0.8f).testTag("slider"),
                    )
                }
            }
        }
        val slider = compose.onNodeWithTag("slider")
        for (style in UiDesignLanguage.entries) {
            compose.runOnIdle {
                language = style
                value = -2f
                commits = 0
            }
            slider.assertRangeInfoEquals(ProgressBarRangeInfo(-2f, -2f..2f, 3))
            // The semantics bounds include extra space outside the draggable track.
            slider.performTouchInput {
                swipe(Offset(width * 0.05f, centerY), Offset(width * 0.95f, centerY))
            }
            compose.runOnIdle {
                assertEquals(style.name, 2f, value, 0.001f)
                assertEquals(style.name, 1, commits)
                value = 0f
            }
            slider.assertRangeInfoEquals(ProgressBarRangeInfo(0f, -2f..2f, 3))
        }
    }

    @Test fun editorPersistsOnlyChangedSlotAndRestoresInheritanceAfterReload() {
        val preset = AppSkinPreset("package:device", "Device", AppSkin(
            designLanguage = UiDesignLanguage.MATERIAL_YOU,
            components = AppSkinComponentOverrides(switch = SwitchStyle.IOS, slider = SliderStyle.HYPER_OS),
        ))
        val skins = listOf(preset)
        val original = SkinSelection(preset.id, AppSkinOverrides())
        var selection by mutableStateOf(original)
        var editing by mutableStateOf(true)
        compose.setContent {
            val skin = selection.overrides.applyTo(preset.skin)
            AppSkinTheme(ResolvedAppSkin(skin), lightColorScheme()) {
                CompositionLocalProvider(LocalToaster provides rememberToasterState()) {
                    if (editing) AppSkinEditor(skin, onSave = {
                        selection = selection.withEdits(skin, it, skins)
                        editing = false
                    }, onDismiss = { editing = false })
                }
            }
        }

        fun changeAndSave(from: Int, to: Int): SkinSelection {
            compose.onNodeWithText(context.getString(from)).performScrollTo().performClick()
            compose.onNode(hasText(context.getString(to)) and hasAnyAncestor(isPopup())).performClick()
            compose.onNodeWithText(context.getString(R.string.common_save)).performScrollTo().performClick()
            return reload(compose.runOnIdle { selection })
        }

        val changed = changeAndSave(R.string.setting_skin_style_hyper_os, R.string.setting_skin_style_minimal)
        assertEquals(original.copy(overrides = AppSkinOverrides(
            components = AppSkinComponentOverrides(slider = SliderStyle.MINIMAL),
        )), changed)
        compose.runOnIdle { selection = changed; editing = true }
        val restored = changeAndSave(R.string.setting_skin_style_minimal, R.string.setting_skin_style_hyper_os)
        assertEquals(original, restored)
        val updated = preset.skin.copy(components = AppSkinComponentOverrides(switch = SwitchStyle.CLASSIC))
        assertEquals(SwitchStyle.CLASSIC, restored.overrides.applyTo(updated).resolveComponentStyle().switch)
    }

    @Test fun aHiddenBubbleMustNotClipContentToItsFormerCorners() {
        compose.setContent {
            AppSkinTheme(ResolvedAppSkin(), lightColorScheme()) {
                Box(Modifier.background(Color.White).testTag("hidden-bubble")) {
                    ChatBubbleSurface(
                        style = ChatBubble(visible = false, geometry = ChatBubbleGeometry(radiusDp = 24f)),
                        defaultColor = Color.White,
                    ) {
                        Box(Modifier.size(80.dp, 32.dp).background(Color.Black))
                    }
                }
            }
        }
        val pixels = compose.onNodeWithTag("hidden-bubble").captureToImage().toPixelMap()
        assertEquals(0f, pixels[2, pixels.height - 3].red, 0.01f)
        assertEquals(0f, pixels[pixels.width - 3, pixels.height - 3].red, 0.01f)
    }

    @Test fun sixSuitesShowInteractiveChatDrawerAndSettingsInLightAndLargeDarkPreviews() {
        val chats = ChatAppearanceRegistry().also { ChatAppearanceRegistry.installBuiltins(it) }.presets.value
        var dark by mutableStateOf(false)
        var id by mutableStateOf("builtin.material_you")
        val settings = Settings(dynamicColor = false)
        compose.setContent {
            val display = DisplaySetting(appSkinId = id)
            val resolved = resolveAppSkin(display, builtInAppSkins, chats)
            CompositionLocalProvider(
                LocalDarkMode provides dark,
                LocalDensity provides Density(LocalDensity.current.density, if (dark) 1.6f else 1f),
            ) {
                AppSkinTheme(resolved, rememberPreviewColorScheme(resolved.skin.palette, settings)) {
                    DesignLanguageMultiSurfacePreview(
                        settings, display, resolved, builtInAppSkins.single { it.id == id }.localizedName(),
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
        fun tab(label: Int) {
            compose.onNode(hasText(context.getString(label)) and hasClickAction())
                .performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        }
        fun sample(label: Int) = compose.onNodeWithText(context.getString(label))
            .performScrollTo().assertIsDisplayed()

        for (night in listOf(false, true)) {
            for (suite in listOf(
                "builtin.material_you", "builtin.material_expressive", "builtin.minimal",
                "builtin.squircle", "builtin.ios", "builtin.engineering",
            )) {
                compose.runOnIdle {
                    dark = night
                    id = suite
                }
                val title = sample(R.string.setting_design_language_preview_title).captureToImage().toPixelMap()
                val background = title[title.width - 1, title.height - 1]
                val readable = (0 until title.height).any { y ->
                    (0 until title.width).any { x -> wcagContrastRatio(title[x, y], background) >= WCAG_AA_CONTRAST }
                }
                org.junit.Assert.assertTrue("Preview title has no contrasting ink for $suite dark=$night", readable)
                tab(R.string.setting_design_language_preview_tab_chat)
                sample(R.string.setting_design_language_preview_sample_user)
                sample(R.string.setting_design_language_preview_sample_assistant)
                sample(R.string.setting_design_language_preview_input_hint)
                tab(R.string.setting_design_language_preview_tab_drawer)
                sample(R.string.setting_design_language_preview_drawer_recent).assertHeightIsAtLeast(48.dp).performClick()
                tab(R.string.setting_design_language_preview_tab_settings)
                compose.onNode(isToggleable()).performScrollTo().assertIsOn().performClick().assertIsOff()
                compose.onNode(isToggleable()).performClick().assertIsOn()
            }
        }
    }

    // Close the writer before reading with a fresh DataStore. Never open the user's settings file.
    private fun reload(selection: SkinSelection): SkinSelection = runBlocking {
        val file = File(context.cacheDir, "design-${UUID.randomUUID()}.preferences_pb")
        val writer = Job()
        val reader = Job()
        try {
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + writer)) { file }
            store.edit {
                SettingsStore.writeSettingsToPreferences(it, Settings(displaySetting = selection.applyTo(DisplaySetting())))
            }
            writer.cancelAndJoin()
            val reopened = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + reader)) { file }
            SkinSelection.from(SettingsStore.decodePreferenceFields(reopened.data.first()).displaySetting)
        } finally {
            writer.cancelAndJoin()
            reader.cancelAndJoin()
            file.delete()
        }
    }
}
