package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IndependentFontSizeSettingsTest {

    @Test
    fun `legacy empty json preserves default independent font sizes`() = runBlocking {
        val lenientJson = Json { ignoreUnknownKeys = true }
        val decoded = lenientJson.decodeFromString<DisplaySetting>("{}")
        assertEquals(DEFAULT_CODE_FONT_SIZE_SP, decoded.codeFontSizeSp, 0.0001f)
        assertNull(decoded.terminalFontSizeSp)

        val stored = flowOf(emptyPreferences()).decodeSettings().first().displaySetting
        assertEquals(DEFAULT_CODE_FONT_SIZE_SP, stored.codeFontSizeSp, 0.0001f)
        assertNull(stored.terminalFontSizeSp)
    }

    @Test
    fun `independent font sizes survive preferences and json round trips`() = runBlocking {
        val settings = Settings(
            displaySetting = DisplaySetting(
                fontSizeRatio = 1.15f,
                codeFontSizeSp = 15f,
                terminalFontSizeSp = 14f,
            ),
        )
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, settings)

        val fromPrefs = flowOf(preferences).decodeSettings().first().displaySetting
        assertEquals(1.15f, fromPrefs.fontSizeRatio, 0.0001f)
        assertEquals(15f, fromPrefs.codeFontSizeSp, 0.0001f)
        assertEquals(14f, fromPrefs.terminalFontSizeSp)

        val backup = Json.encodeToString(settings)
        val fromBackup = Json.decodeFromString<Settings>(backup).displaySetting
        assertEquals(15f, fromBackup.codeFontSizeSp, 0.0001f)
        assertEquals(14f, fromBackup.terminalFontSizeSp)
    }

    @Test
    fun `font size helpers coerce bounds and non-finite values safely`() {
        assertEquals(MIN_CODE_FONT_SIZE_SP, coerceCodeFontSizeSp(2f), 0.0001f)
        assertEquals(MAX_CODE_FONT_SIZE_SP, coerceCodeFontSizeSp(40f), 0.0001f)
        assertEquals(DEFAULT_CODE_FONT_SIZE_SP, coerceCodeFontSizeSp(Float.NaN), 0.0001f)
        assertEquals(DEFAULT_CODE_FONT_SIZE_SP, coerceCodeFontSizeSp(Float.POSITIVE_INFINITY), 0.0001f)

        assertEquals(MIN_TERMINAL_FONT_SIZE_SP, coerceTerminalFontSizeSp(4f), 0.0001f)
        assertEquals(MAX_TERMINAL_FONT_SIZE_SP, coerceTerminalFontSizeSp(36f), 0.0001f)
        assertEquals(DEFAULT_TERMINAL_FONT_SIZE_SP, coerceTerminalFontSizeSp(Float.NaN), 0.0001f)

        assertEquals(16f, codeLineHeightSp(12f), 0.0001f)
        assertEquals(20f, codeLineHeightSp(15f), 0.0001f)
    }

    @Test
    fun `terminal font resolution separates skin default from explicit sp override`() {
        assertEquals(13f, resolveTerminalFontSizeSp(overrideSp = null, skinFontSizeSp = 13f), 0.0001f)
        assertEquals(18f, resolveTerminalFontSizeSp(overrideSp = 18f, skinFontSizeSp = 13f), 0.0001f)

        // Following skin keeps typography ratio scaling
        assertEquals(
            13.2f,
            resolveTerminalEffectiveFontSizeSp(overrideSp = null, skinFontSizeSp = 12f, skinTypographyRatio = 1.1f),
            0.0001f,
        )
        assertEquals(
            12f,
            resolveTerminalEffectiveFontSizeSp(overrideSp = null, skinFontSizeSp = 12f, skinTypographyRatio = Float.NaN),
            0.0001f,
        )
        // Explicit sp override is absolute and not multiplied by skin ratio
        assertEquals(
            16f,
            resolveTerminalEffectiveFontSizeSp(overrideSp = 16f, skinFontSizeSp = 12f, skinTypographyRatio = 1.25f),
            0.0001f,
        )

        // Stepping from skin-ratio-scaled effective base advances upward instead of jumping back down
        val scaledBase = resolveTerminalEffectiveFontSizeSp(overrideSp = null, skinFontSizeSp = 12f, skinTypographyRatio = 1.25f)
        assertEquals(15f, scaledBase, 0.0001f)
        assertEquals(16f, stepTerminalFontSizeSp(scaledBase, +1), 0.0001f)
        assertEquals(14f, stepTerminalFontSizeSp(scaledBase, -1), 0.0001f)
        assertEquals(MAX_TERMINAL_FONT_SIZE_SP, stepTerminalFontSizeSp(28.8f, +1), 0.0001f)
        assertEquals(23f, stepTerminalFontSizeSp(28.8f, -1), 0.0001f)
        assertEquals(MIN_TERMINAL_FONT_SIZE_SP, stepTerminalFontSizeSp(MIN_TERMINAL_FONT_SIZE_SP, -1), 0.0001f)
        assertEquals(13f, stepTerminalFontSizeSp(Float.NaN, +1), 0.0001f)
    }
}
