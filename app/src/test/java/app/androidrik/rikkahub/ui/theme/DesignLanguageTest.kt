package app.androidrik.rikkahub.ui.theme

import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.datastore.builtinSkinChatLink
import app.androidrik.rikkahub.data.files.SkinPackageArchive
import app.androidrik.rikkahub.data.files.SkinPackageManifest
import app.androidrik.rikkahub.data.model.AppSkin
import app.androidrik.rikkahub.data.model.AppSkinComponentOverrides
import app.androidrik.rikkahub.data.model.AppSkinIconTile
import app.androidrik.rikkahub.data.model.AppSkinMotion
import app.androidrik.rikkahub.data.model.AppSkinOverrides
import app.androidrik.rikkahub.data.model.AppSkinShapes
import app.androidrik.rikkahub.data.model.ButtonStyle
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.CustomTheme
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.data.model.LoadingStyle
import app.androidrik.rikkahub.data.model.MenuStyle
import app.androidrik.rikkahub.data.model.ProgressStyle
import app.androidrik.rikkahub.data.model.SegmentedStyle
import app.androidrik.rikkahub.data.model.ShapeMorphStyle
import app.androidrik.rikkahub.data.model.SliderStyle
import app.androidrik.rikkahub.data.model.SwitchStyle
import app.androidrik.rikkahub.data.model.ToolbarStyle
import app.androidrik.rikkahub.data.model.UiDesignLanguage
import app.androidrik.rikkahub.data.model.defaultComponentStyle
import app.androidrik.rikkahub.data.model.resolveComponentStyle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignLanguageTest {
    @Test
    fun `design languages resolve distinct component styles and respect slot overrides`() {
        val legacy = UiDesignLanguage.LEGACY.defaultComponentStyle()
        val materialYou = UiDesignLanguage.MATERIAL_YOU.defaultComponentStyle()
        val expressive = UiDesignLanguage.MATERIAL_EXPRESSIVE.defaultComponentStyle()
        val minimal = UiDesignLanguage.MINIMAL.defaultComponentStyle()

        // Legacy preserves existing app behavior
        assertEquals(ButtonStyle.STANDARD, legacy.button)
        assertEquals(ProgressStyle.EXPRESSIVE, legacy.progress)
        assertEquals(ToolbarStyle.EXPRESSIVE, legacy.toolbar)
        assertNull(legacy.floatingInputPill)

        // Material You Classic vs MD3 Expressive vs Minimal
        assertEquals(ButtonStyle.STANDARD, materialYou.button)
        assertEquals(SegmentedStyle.CLASSIC, materialYou.segmented)
        assertEquals(ProgressStyle.CLASSIC, materialYou.progress)
        assertEquals(LoadingStyle.CLASSIC, materialYou.loading)
        assertEquals(MenuStyle.CLASSIC, materialYou.menu)
        assertEquals(ToolbarStyle.CLASSIC, materialYou.toolbar)
        assertEquals(IconBadgeStyle.NONE, materialYou.iconBadge)
        assertEquals(ShapeMorphStyle.CLASSIC, materialYou.shapeMorph)
        assertEquals(ChromeStyle.CLASSIC, materialYou.chrome)
        assertEquals(false, materialYou.floatingInputPill)

        assertEquals(ButtonStyle.EXPRESSIVE, expressive.button)
        assertEquals(SegmentedStyle.EXPRESSIVE, expressive.segmented)
        assertEquals(ProgressStyle.EXPRESSIVE, expressive.progress)
        assertEquals(LoadingStyle.EXPRESSIVE, expressive.loading)
        assertEquals(MenuStyle.EXPRESSIVE, expressive.menu)
        assertEquals(ToolbarStyle.EXPRESSIVE, expressive.toolbar)
        assertEquals(SwitchStyle.EXPRESSIVE, expressive.switch)
        assertEquals(IconBadgeStyle.EXPRESSIVE_SHAPE, expressive.iconBadge)
        assertEquals(ShapeMorphStyle.EXPRESSIVE, expressive.shapeMorph)
        assertEquals(ChromeStyle.EXPRESSIVE, expressive.chrome)
        assertEquals(true, expressive.floatingInputPill)

        assertEquals(ButtonStyle.MINIMAL, minimal.button)
        assertEquals(SegmentedStyle.MINIMAL, minimal.segmented)
        assertEquals(ProgressStyle.MINIMAL, minimal.progress)
        assertEquals(LoadingStyle.MINIMAL, minimal.loading)
        assertEquals(MenuStyle.MINIMAL, minimal.menu)
        assertEquals(ToolbarStyle.MINIMAL, minimal.toolbar)
        assertEquals(SwitchStyle.MINIMAL, minimal.switch)
        assertEquals(IconBadgeStyle.NONE, minimal.iconBadge)
        assertEquals(ShapeMorphStyle.MINIMAL, minimal.shapeMorph)
        assertEquals(ChromeStyle.MINIMAL, minimal.chrome)
        assertEquals(false, minimal.floatingInputPill)

        // Per-slot override + legacy iconTile compatibility
        val overridden = AppSkin(
            designLanguage = UiDesignLanguage.MATERIAL_YOU,
            components = AppSkinComponentOverrides(
                progress = ProgressStyle.MINIMAL,
                floatingInputPill = true,
            ),
        ).resolveComponentStyle()
        assertEquals(ProgressStyle.MINIMAL, overridden.progress)
        assertEquals(ButtonStyle.STANDARD, overridden.button)
        assertEquals(true, overridden.floatingInputPill)

        val tileCompatibility = AppSkin(
            shapes = AppSkinShapes(iconTile = AppSkinIconTile()),
        ).resolveComponentStyle()
        assertEquals(IconBadgeStyle.TONAL_TILE, tileCompatibility.iconBadge)
    }

    @Test
    fun `legacy json without designLanguage or components decodes cleanly`() {
        val json = Json { ignoreUnknownKeys = true }
        val skin = json.decodeFromString<AppSkin>("{}")
        assertEquals(AppSkin(), skin)
        assertEquals(UiDesignLanguage.LEGACY, skin.designLanguage)
        assertEquals(AppSkinComponentOverrides(), skin.components)

        val overrides = json.decodeFromString<AppSkinOverrides>("""{"shapes":{"inputDp":12.0}}""")
        assertNull(overrides.designLanguage)
        assertNull(overrides.components)

        val display = json.decodeFromString<DisplaySetting>("{}")
        assertEquals(DisplaySetting(), display)
    }

    @Test
    fun `overrides track designLanguage components and reduced motion independently`() {
        val base = builtInAppSkins.first { it.id == "builtin.material_you" }.skin
        val edited = base.copy(
            designLanguage = UiDesignLanguage.MINIMAL,
            components = AppSkinComponentOverrides(progress = ProgressStyle.EXPRESSIVE),
            motion = AppSkinMotion.REDUCED,
        )
        val overrides = AppSkinOverrides().withEdits(base, edited)
        assertEquals(UiDesignLanguage.MINIMAL, overrides.designLanguage)
        assertEquals(ProgressStyle.EXPRESSIVE, overrides.components?.progress)
        assertEquals(AppSkinMotion.REDUCED, overrides.motion)
        assertNull(overrides.shapes)
        assertNull(overrides.spacing)

        val updatedBase = base.copy(shapes = base.shapes.copy(inputDp = 18f))
        val applied = overrides.applyTo(updatedBase)
        assertEquals(UiDesignLanguage.MINIMAL, applied.designLanguage)
        assertEquals(ProgressStyle.EXPRESSIVE, applied.components.progress)
        assertEquals(AppSkinMotion.REDUCED, applied.motion)
        assertEquals(18f, applied.shapes.inputDp, 0.0001f)

        assertEquals(edited.normalized(), AppSkinOverrides.from(edited).applyTo(AppSkin()))
    }

    @Test
    fun `floating input pill helper respects design language default and user overrides`() {
        val legacyDisplay = DisplaySetting(chatInputFloatingPill = true)
        assertTrue(AppSkin().chatInputFloatingPill(legacyDisplay))
        val toggledLegacy = legacyDisplay.withChatInputFloatingPill(false)
        assertFalse(toggledLegacy.chatInputFloatingPill)
        assertNull(toggledLegacy.appSkinOverrides.components)

        val expressiveDisplay = DisplaySetting(appSkinId = "builtin.material_expressive", chatInputFloatingPill = false)
        assertTrue(resolveAppSkin(expressiveDisplay).skin.chatInputFloatingPill(expressiveDisplay))

        val overriddenDisplay = expressiveDisplay.withChatInputFloatingPill(false)
        assertFalse(resolveAppSkin(overriddenDisplay).skin.chatInputFloatingPill(overriddenDisplay))
        assertEquals(false, overriddenDisplay.appSkinOverrides.components?.floatingInputPill)
    }

    @Test
    fun `reduced motion zeroes all motion token durations`() {
        val reduced = standardMotionTokens().zeroed()
        assertTrue(reduced.isReduced)
        assertEquals(0, reduced.pressMs)
        assertEquals(0, reduced.quickMs)
        assertEquals(0, reduced.standardMs)
        assertEquals(0, reduced.collapseMs)
        assertEquals(0, reduced.emphasizedMs)
        assertEquals(0, reduced.sheetInMs)
        assertEquals(0, reduced.sheetOutMs)
        assertEquals(0, reduced.slowMs)
        assertEquals(0, reduced.breathMs)
        assertEquals(0, reduced.layoutSpringMs)
        assertEquals(0, reduced.flingSpringMs)
        assertFalse(expressiveMotionTokens().isReduced)
    }

    @Test
    fun `style suites have distinct optional palettes and linked companion chat presets`() {
        val registry = ChatAppearanceRegistry()
        ChatAppearanceRegistry.installBuiltins(registry)
        val chats = registry.presets.value

        val you = builtInAppSkins.first { it.id == "builtin.material_you" }
        val expressive = builtInAppSkins.first { it.id == "builtin.material_expressive" }
        val minimal = builtInAppSkins.first { it.id == "builtin.minimal" }

        val suites = listOf(you, expressive, minimal)
        assertEquals(3, suites.map { requireNotNull(it.skin.palette).primaryColorArgb }.distinct().size)
        for (suite in suites) {
            val display = DisplaySetting(appSkinId = suite.id)
            assertEquals(suite.skin.palette, resolveAppSkin(display).skin.palette)
            val inherited = display.copy(appSkinOverrides = AppSkinOverrides(ignoreSkinPalette = true))
            assertNull(resolveAppSkin(inherited).skin.palette)
        }

        assertEquals(UiDesignLanguage.MATERIAL_YOU, you.skin.designLanguage)
        assertEquals(TopBarChromeStyle.FULL_BAR, you.skin.topBar.mode)
        assertEquals(AppSkinMotion.STANDARD, you.skin.motion)

        assertEquals(UiDesignLanguage.MATERIAL_EXPRESSIVE, expressive.skin.designLanguage)
        assertEquals(TopBarChromeStyle.CAPSULES, expressive.skin.topBar.mode)
        assertEquals(AppSkinMotion.EXPRESSIVE, expressive.skin.motion)
        assertTrue(expressive.skin.typography.expressive)

        assertEquals(UiDesignLanguage.MINIMAL, minimal.skin.designLanguage)
        assertEquals(AppSkinMotion.TOKENS, minimal.skin.motion)
        assertNotNull(minimal.skin.motionTokens)

        assertEquals("builtin.chat:material_you", builtinSkinChatLink[you.id])
        assertEquals("builtin.chat:material_expressive", builtinSkinChatLink[expressive.id])
        assertEquals("builtin.chat:minimal", builtinSkinChatLink[minimal.id])

        val resolvedYou = resolveAppSkin(DisplaySetting(appSkinId = you.id), builtInAppSkins, chats)
        val resolvedExp = resolveAppSkin(DisplaySetting(appSkinId = expressive.id), builtInAppSkins, chats)
        val resolvedMin = resolveAppSkin(DisplaySetting(appSkinId = minimal.id), builtInAppSkins, chats)

        assertFalse(resolvedYou.chat.assistantBubble.visible)
        assertTrue(resolvedExp.chat.assistantBubble.visible)
        assertFalse(resolvedMin.chat.assistantBubble.visible)
        assertEquals(ProgressStyle.CLASSIC, resolvedYou.componentStyle.progress)
        assertEquals(ProgressStyle.EXPRESSIVE, resolvedExp.componentStyle.progress)
        assertEquals(ProgressStyle.MINIMAL, resolvedMin.componentStyle.progress)

        // Detaching chat preserves independent chat preset across design language switches
        val detached = resolveAppSkin(
            DisplaySetting(
                appSkinId = expressive.id,
                chatAppearanceDetached = true,
                chatAppearancePresetId = "builtin.chat:minimal",
            ),
            builtInAppSkins,
            chats,
        )
        assertEquals(UiDesignLanguage.MATERIAL_EXPRESSIVE, detached.skin.designLanguage)
        assertFalse(detached.chat.assistantBubble.visible)
    }

    @Test
    fun `theme snapshot and skin package archive round trip designLanguage and components`() {
        val skin = AppSkin(
            designLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE,
            motion = AppSkinMotion.REDUCED,
            components = AppSkinComponentOverrides(
                button = ButtonStyle.MINIMAL,
                progress = ProgressStyle.CLASSIC,
                iconBadge = IconBadgeStyle.TONAL_TILE,
            ),
        )
        val display = DisplaySetting(appSkinOverrides = AppSkinOverrides.from(skin))
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val snapshot = ThemeSnapshot(theme = CustomTheme(id = "dl"), appearance = display.toAppearanceSnapshot())
        val decodedSnapshot = json.decodeFromString<ThemeSnapshot>(json.encodeToString(ThemeSnapshot.serializer(), snapshot))
        val restored = resolveAppSkin(DisplaySetting().withAppearanceSnapshot(decodedSnapshot.appearance!!))
        assertEquals(skin, restored.skin)
        assertEquals(ButtonStyle.MINIMAL, restored.componentStyle.button)
        assertEquals(ProgressStyle.CLASSIC, restored.componentStyle.progress)

        val manifest = SkinPackageManifest(id = "dl_pack", name = "DL Pack", version = 1, skin = skin)
        val decodedArchive = SkinPackageArchive.decode(SkinPackageArchive(manifest, emptyMap()).encode())
        assertEquals(skin, decodedArchive.manifest.skin)

        // Legacy manifest JSON (without designLanguage or components) inside a zip archive decodes safely
        val legacyManifestJson = """{"id":"legacy_pack","name":"Legacy Pack","version":1,"skin":{"motion":"STANDARD"}}"""
        val legacyZipBytes = java.io.ByteArrayOutputStream().use { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                zip.write(legacyManifestJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            out.toByteArray()
        }
        val decodedLegacyArchive = SkinPackageArchive.decode(legacyZipBytes)
        assertEquals(UiDesignLanguage.LEGACY, decodedLegacyArchive.manifest.skin.designLanguage)
        assertEquals(AppSkinComponentOverrides(), decodedLegacyArchive.manifest.skin.components)
        assertEquals(AppSkinMotion.STANDARD, decodedLegacyArchive.manifest.skin.motion)
    }

    @Test
    fun `component overrides merge per field and clear cleanly when reverted`() {
        val pluginBase = AppSkin(
            designLanguage = UiDesignLanguage.MATERIAL_YOU,
            components = AppSkinComponentOverrides(button = ButtonStyle.MINIMAL),
        )
        val userOverride = AppSkinOverrides(
            components = AppSkinComponentOverrides(progress = ProgressStyle.EXPRESSIVE),
        )
        val merged = userOverride.applyTo(pluginBase)
        assertEquals(ButtonStyle.MINIMAL, merged.components.button)
        assertEquals(ProgressStyle.EXPRESSIVE, merged.components.progress)

        // Reverting edited component overrides back to all-null collapses overrides.components to null
        val base = builtInAppSkins.first { it.id == "builtin.material_you" }.skin
        val edited = base.copy(components = AppSkinComponentOverrides(progress = ProgressStyle.MINIMAL))
        val afterEdit = AppSkinOverrides().withEdits(base, edited)
        assertNotNull(afterEdit.components)
        val afterRevert = afterEdit.withEdits(edited, base)
        assertNull(afterRevert.components)
        assertEquals(AppSkinOverrides(), afterRevert)

        // Toggling floating input pill off then back on under Expressive leaves no residual override
        val expressiveDisplay = DisplaySetting(appSkinId = "builtin.material_expressive")
        val disabled = expressiveDisplay.withChatInputFloatingPill(false)
        assertEquals(false, disabled.appSkinOverrides.components?.floatingInputPill)
        val reenabled = disabled.withChatInputFloatingPill(true)
        assertNull(reenabled.appSkinOverrides.components)
        assertEquals(AppSkinOverrides(), reenabled.appSkinOverrides)
    }

    @Test
    fun `keepPersonalization preserves density motion and palette ignore while clearing style overrides`() {
        val overrides = AppSkinOverrides(
            shapes = AppSkinShapes(inputDp = 20f),
            spacing = app.androidrik.rikkahub.data.model.AppSkinSpacing(pageDp = 6f),
            motion = AppSkinMotion.REDUCED,
            ignoreSkinPalette = true,
            designLanguage = UiDesignLanguage.MINIMAL,
            components = AppSkinComponentOverrides(toolbar = ToolbarStyle.CLASSIC),
            topBar = app.androidrik.rikkahub.data.model.AppSkinTopBar(mode = TopBarChromeStyle.CAPSULES),
        )
        val kept = overrides.keepPersonalization()
        assertEquals(overrides.spacing, kept.spacing)
        assertEquals(AppSkinMotion.REDUCED, kept.motion)
        assertTrue(kept.ignoreSkinPalette)
        assertNull(kept.shapes)
        assertNull(kept.designLanguage)
        assertNull(kept.components)
        assertNull(kept.topBar)
    }

    @Test
    fun `skin trial controller previews applies and undoes design language switches`() = runBlocking {
        val controller = SkinTrialController()
        var display = DisplaySetting(appSkinId = "builtin.material_you")
        val target = SkinSelection("builtin.material_expressive", AppSkinOverrides())
        val targetSkin = resolveAppSkin(target.applyTo(display)).skin

        controller.start(display, target, targetSkin, "MD3 Expressive")
        assertEquals(target, controller.trial.value?.target)
        assertEquals("builtin.material_you", display.appSkinId)

        controller.apply({ transform -> display = transform(display) })
        assertEquals("builtin.material_expressive", display.appSkinId)
        assertNull(controller.trial.value)

        controller.undo({ transform -> display = transform(display) })
        assertEquals("builtin.material_you", display.appSkinId)
        assertNull(controller.undo.value)
    }

    @Test
    fun `hyper_os ios and engineering resolve distinct component styles and upgrade builtin presets`() {
        val hyperOs = UiDesignLanguage.HYPER_OS.defaultComponentStyle()
        val ios = UiDesignLanguage.IOS.defaultComponentStyle()
        val engineering = UiDesignLanguage.ENGINEERING.defaultComponentStyle()

        assertEquals(SegmentedStyle.HYPER_OS, hyperOs.segmented)
        assertEquals(MenuStyle.HYPER_OS, hyperOs.menu)
        assertEquals(SwitchStyle.HYPER_OS, hyperOs.switch)
        assertEquals(SliderStyle.HYPER_OS, hyperOs.slider)
        assertEquals(IconBadgeStyle.TONAL_TILE, hyperOs.iconBadge)
        assertEquals(ChromeStyle.HYPER_OS, hyperOs.chrome)

        assertEquals(SegmentedStyle.IOS, ios.segmented)
        assertEquals(MenuStyle.IOS, ios.menu)
        assertEquals(SwitchStyle.IOS, ios.switch)
        assertEquals(SliderStyle.IOS, ios.slider)
        assertEquals(IconBadgeStyle.NONE, ios.iconBadge)
        assertEquals(ChromeStyle.IOS, ios.chrome)

        assertEquals(SegmentedStyle.ENGINEERING, engineering.segmented)
        assertEquals(ProgressStyle.ENGINEERING, engineering.progress)
        assertEquals(SwitchStyle.MINIMAL, engineering.switch)
        assertEquals(SliderStyle.ENGINEERING, engineering.slider)
        assertEquals(ChromeStyle.ENGINEERING, engineering.chrome)

        val squircle = resolveAppSkin(DisplaySetting(appSkinId = "builtin.squircle"), builtInAppSkins, emptyList())
        val iosPreset = resolveAppSkin(DisplaySetting(appSkinId = "builtin.ios"), builtInAppSkins, emptyList())
        val engPreset = resolveAppSkin(DisplaySetting(appSkinId = "builtin.engineering"), builtInAppSkins, emptyList())
        val paperPreset = resolveAppSkin(DisplaySetting(appSkinId = "builtin.paper"), builtInAppSkins, emptyList())

        assertEquals(UiDesignLanguage.HYPER_OS, squircle.skin.designLanguage)
        assertEquals(SliderStyle.HYPER_OS, squircle.componentStyle.slider)
        assertEquals(UiDesignLanguage.IOS, iosPreset.skin.designLanguage)
        assertEquals(SwitchStyle.IOS, iosPreset.componentStyle.switch)
        assertEquals(UiDesignLanguage.ENGINEERING, engPreset.skin.designLanguage)
        assertEquals(ProgressStyle.ENGINEERING, engPreset.componentStyle.progress)
        assertEquals(UiDesignLanguage.MATERIAL_YOU, paperPreset.skin.designLanguage)
        assertEquals(ProgressStyle.CLASSIC, paperPreset.componentStyle.progress)
    }

    @Test
    fun `editing a slider preserves other user slots without pinning the preset switch`() {
        val base = AppSkin(
            designLanguage = UiDesignLanguage.MATERIAL_YOU,
            components = AppSkinComponentOverrides(switch = SwitchStyle.IOS, slider = SliderStyle.HYPER_OS),
        )
        val skins = listOf(AppSkinPreset("package:test", "Test", base))
        val user = AppSkinComponentOverrides(menu = MenuStyle.MINIMAL, floatingInputPill = true)
        val selection = SkinSelection("package:test", AppSkinOverrides(components = user))
        val before = selection.overrides.applyTo(base)
        val edited = before.copy(components = before.components.copy(slider = SliderStyle.CLASSIC))
        val saved = selection.withEdits(before, edited, skins)
        // CLASSIC matches Material You, but this preset supplies a different slider.
        assertEquals(user.copy(slider = SliderStyle.CLASSIC), saved.overrides.components)
        assertEquals(edited, saved.overrides.applyTo(base))

        val restored = saved.withEdits(edited, before, skins)
        assertEquals(selection, restored)
        val updated = base.copy(components = AppSkinComponentOverrides(switch = SwitchStyle.MINIMAL))
        assertEquals(SwitchStyle.MINIMAL, restored.overrides.applyTo(updated).resolveComponentStyle().switch)
        assertEquals(selection, saved.withEdits(edited, edited.copy(components = user.copy(switch = SwitchStyle.IOS)), skins))
    }

    @Test
    fun `saving an unrelated component does not overwrite a newer user edit`() {
        val before = AppSkin(designLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE)
        val current = AppSkinOverrides(components = AppSkinComponentOverrides(floatingInputPill = false))
        val after = before.copy(components = AppSkinComponentOverrides(progress = ProgressStyle.MINIMAL))
        val saved = current.withEdits(before, after)
        assertEquals(AppSkinComponentOverrides(floatingInputPill = false, progress = ProgressStyle.MINIMAL), saved.components)
        assertEquals(current, saved.withEdits(after, before))
    }

    @Test
    fun `slider override round trips merges per field clears cleanly and tolerates legacy json`() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val base = AppSkin(
            designLanguage = UiDesignLanguage.IOS,
            components = AppSkinComponentOverrides(switch = SwitchStyle.IOS),
        )
        val user = AppSkinOverrides(
            components = AppSkinComponentOverrides(
                slider = SliderStyle.ENGINEERING,
                segmented = SegmentedStyle.HYPER_OS,
                chrome = ChromeStyle.ENGINEERING,
            ),
        )
        val merged = user.applyTo(base)
        assertEquals(SwitchStyle.IOS, merged.components.switch)
        assertEquals(SliderStyle.ENGINEERING, merged.components.slider)
        assertEquals(SegmentedStyle.HYPER_OS, merged.components.segmented)
        assertEquals(ChromeStyle.ENGINEERING, merged.components.chrome)

        val decoded = json.decodeFromString<AppSkin>(json.encodeToString(AppSkin.serializer(), merged))
        assertEquals(merged, decoded)

        val legacyOverrides = json.decodeFromString<AppSkinComponentOverrides>("""{"button":"minimal"}""")
        assertNull(legacyOverrides.slider)
        assertEquals(ButtonStyle.MINIMAL, legacyOverrides.button)

        val edited = base.copy(components = AppSkinComponentOverrides(slider = SliderStyle.MINIMAL))
        val afterEdit = AppSkinOverrides().withEdits(base, edited)
        assertEquals(SliderStyle.MINIMAL, afterEdit.components?.slider)
        val afterRevert = afterEdit.withEdits(edited, base)
        assertNull(afterRevert.components)
        assertEquals(AppSkinOverrides(), afterRevert)
    }

    @Test
    fun `suite foregrounds contrast with controls and drawer rows in both modes`() {
        for (id in listOf(
            "builtin.material_you", "builtin.material_expressive", "builtin.minimal",
            "builtin.ios", "builtin.engineering",
        )) {
            val palette = requireNotNull(resolveAppSkin(DisplaySetting(appSkinId = id)).skin.palette)
            for (dark in listOf(false, true)) {
                val colors = palette.generateColorScheme(dark)
                with(colors) {
                    val pairs = listOf(
                        primary to onPrimary, primaryContainer to onPrimaryContainer,
                        secondaryContainer to onSecondaryContainer, tertiaryContainer to onTertiaryContainer,
                        surface to onSurface, surfaceContainerHigh to onSurface, surfaceBright to onSurface,
                        surfaceContainerLow to onSurfaceVariant, surfaceContainerHighest to onSurface,
                        surfaceContainerLow to primary,
                    )
                    for ((background, foreground) in pairs) {
                        val ratio = wcagContrastRatio(background, foreground)
                        assertTrue("$id dark=$dark $background $foreground ratio=$ratio", ratio >= WCAG_AA_CONTRAST)
                    }
                }
            }
        }
    }
}
