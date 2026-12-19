package app.androidrik.rikkahub.ui.theme

import androidx.datastore.preferences.core.mutablePreferencesOf
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SkinTargetTest {
    private val current = builtInAppSkins.single { it.id == "builtin.paper" }
    private val next = builtInAppSkins.single { it.id == "builtin.material_expressive" }
    private val initial = DisplaySetting(
        appSkinId = current.id,
        appSkinOverrides = AppSkinOverrides(
            motion = AppSkinMotion.TOKENS,
            motionTokens = AppSkinMotionTokens(pressMs = 81),
            shapes = AppSkinShapes(inputDp = 19f),
            components = AppSkinComponentOverrides(slider = SliderStyle.IOS),
        ),
        chatAppearanceDetached = true,
        chatAppearancePresetId = "builtin.chat:minimal",
    )

    @Test fun languageOnlyKeepsSkinAndDetachedChatAndIsReversible() {
        val target = initial.skinTarget(next, SkinApplyMode.LANGUAGE_ONLY)
        val display = target.applyTo(initial)
        assertEquals(initial.copy(appSkinOverrides = initial.appSkinOverrides.copy(
            designLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE)), display)
        assertEquals(resolveAppSkin(initial).chat, resolveAppSkin(display).chat)
        assertEquals(resolveAppSkin(initial).skin.palette, resolveAppSkin(display).skin.palette)
        assertEquals(SliderStyle.IOS, resolveAppSkin(display).componentStyle.slider)
        assertEquals(initial, display.skinTarget(current, SkinApplyMode.LANGUAGE_ONLY).applyTo(display))
    }

    @Test fun presetKeepsCustomMotionAndAdvancedModeRetainsAllOverrides() {
        assertEquals(SkinSelection.from(initial), initial.skinTarget(current))
        val target = initial.skinTarget(next)
        assertEquals(AppSkinOverrides(motion = AppSkinMotion.TOKENS,
            motionTokens = initial.appSkinOverrides.motionTokens), target.overrides)
        assertEquals(initial.appSkinOverrides, initial.skinTarget(next, SkinApplyMode.KEEP_OVERRIDES).overrides)
        assertEquals(initial.chatAppearancePresetId, effectiveChatPresetId(target.applyTo(initial)))
        assertEquals("builtin.chat:material_expressive",
            effectiveChatPresetId(target.applyTo(initial.copy(chatAppearanceDetached = false))))
    }

    @Test fun trialAndDirectApplicationSharePreviewAndUndoWithoutClobberingUnrelatedWrites() = runBlocking {
        for (mode in SkinApplyMode.entries) for (direct in listOf(false, true)) {
            val controller = SkinTrialController()
            var display = initial
            val target = display.skinTarget(next, mode)
            val preview = resolveAppSkin(target.applyTo(display))
            val write: suspend ((DisplaySetting) -> DisplaySetting) -> Unit = { display = it(display) }
            if (direct) controller.applyDirect(display, target, preview.skin, write)
            else {
                controller.start(display, target, preview.skin, "test")
                assertEquals(preview, resolveAppSkin(controller.trial.value!!.target.applyTo(display)))
                controller.apply(write)
            }
            assertEquals(preview, resolveAppSkin(display))
            controller.applyDirect(display, target, preview.skin, update = { fail("duplicate write") })
            display = display.copy(chatAppearanceDetached = false)
            controller.undo(write)
            assertEquals(initial.copy(chatAppearanceDetached = false), display)
        }
    }

    @Test fun failedOrStaleDirectApplicationDoesNotPublishUndoOrReplaceTrial() = runBlocking {
        val controller = SkinTrialController()
        val target = initial.skinTarget(next)
        val preview = resolveAppSkin(target.applyTo(initial)).skin
        controller.start(initial, target, preview, "trial")
        for (write in listOf<suspend ((DisplaySetting) -> DisplaySetting) -> Unit>(
            { it(initial.copy(appSkinId = null)) }, { error("write failed") }
        )) {
            try {
                controller.applyDirect(initial, target, preview, write)
                fail()
            } catch (_: IllegalStateException) {
                assertNull(controller.undo.value)
                assertNotNull(controller.trial.value)
                assertFalse(controller.busy.value)
            }
        }
    }

    @Test fun legacyPillOptInMigratesOnceEvenIfChatLinkWasAlreadyMigrated() {
        for (id in listOf("builtin.squircle", "builtin.paper", "builtin.engineering", "builtin.ios")) {
            val old = initial.copy(appSkinId = id, chatInputFloatingPill = true)
            val prefs = mutablePreferencesOf(SettingsStore.DISPLAY_SETTING to JsonInstant.encodeToString(old),
                SettingsStore.CHAT_LINK_MIGRATION_DONE to true)
            val upgraded = SettingsStore.decodeDisplaySetting(prefs)
            assertTrue(resolveAppSkin(upgraded).skin.chatInputFloatingPill(upgraded))
            assertEquals(SliderStyle.IOS, upgraded.appSkinOverrides.components?.slider)
            assertEquals(upgraded, upgraded.migrateFloatingInputPill())
            SettingsStore.writeSettingsToPreferences(prefs, Settings(displaySetting = old))
            assertEquals(old, SettingsStore.decodeDisplaySetting(prefs))
            val disabled = old.copy(appSkinOverrides = AppSkinOverrides(
                components = AppSkinComponentOverrides(floatingInputPill = false)))
            assertEquals(disabled, disabled.migrateFloatingInputPill())
        }
        val unrelated = initial.copy(appSkinId = next.id, chatInputFloatingPill = true)
        assertEquals(unrelated, unrelated.migrateFloatingInputPill())
    }
}
