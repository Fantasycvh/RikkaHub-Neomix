package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBlockPreviewSettingsTest {
    @Test
    fun `legacy settings preserve automatic preview`() = runBlocking {
        assertTrue(Json.decodeFromString<DisplaySetting>("{}").codeBlockAutoPreview)
        assertTrue(flowOf(emptyPreferences()).decodeSettings().first().displaySetting.codeBlockAutoPreview)
    }

    @Test
    fun `source default survives preferences and backup round trips`() = runBlocking {
        val settings = Settings(displaySetting = DisplaySetting(codeBlockAutoPreview = false))
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, settings)
        assertFalse(flowOf(preferences).decodeSettings().first().displaySetting.codeBlockAutoPreview)
        val backup = Json.encodeToString(settings)
        assertFalse(Json.decodeFromString<Settings>(backup).displaySetting.codeBlockAutoPreview)
    }
}
