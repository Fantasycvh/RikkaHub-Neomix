package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import app.androidrik.rikkahub.data.sync.BackupCategory
import app.androidrik.rikkahub.data.sync.BackupContentFilter
import app.androidrik.rikkahub.data.sync.BackupScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GlobalUserAgentSettingsTest {
    @Test
    fun `old preferences default to app user agent and custom value survives persistence`() = runBlocking {
        assertEquals("", flowOf(emptyPreferences()).decodeSettings().first().globalUserAgent)
        val preferences = emptyPreferences().toMutablePreferences()
        val settings = Settings(globalUserAgent = "MyClient/1.0")
        writeSettingsToPreferences(preferences, settings)
        assertEquals(settings.globalUserAgent, flowOf(preferences).decodeSettings().first().globalUserAgent)
        writeSettingsToPreferences(preferences, settings.copy(globalUserAgent = ""))
        assertEquals("", flowOf(preferences).decodeSettings().first().globalUserAgent)
    }

    @Test
    fun `backup round trip preserves user agent and respects provider category exclusion`() {
        val settings = Settings(globalUserAgent = "MyClient/1.0")
        val encoded = Json.encodeToString(settings)
        assertEquals(settings.globalUserAgent, Json.decodeFromString<Settings>(encoded).globalUserAgent)
        assertEquals(BackupCategory.PROVIDERS, BackupContentFilter.categoryOfSettingKey("globalUserAgent"))
        val filtered = BackupContentFilter.filterSettingsJson(
            Json.parseToJsonElement(encoded).jsonObject,
            BackupScope(excluded = setOf(BackupCategory.PROVIDERS)),
        )
        assertFalse(filtered.containsKey("globalUserAgent"))
    }
}
