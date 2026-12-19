package app.androidrik.rikkahub.ui.theme

import android.content.Intent
import androidx.compose.foundation.layout.Box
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
