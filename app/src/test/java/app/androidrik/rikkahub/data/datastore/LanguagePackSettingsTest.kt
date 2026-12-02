package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguagePackSettingsTest {
    @Test
    fun `old preferences use builtin language with english fallback`() = runBlocking {
        val restored = flowOf(emptyPreferences()).decodeSettings().first()
        assertNull(restored.activeLanguagePackId)
        assertEquals("en", restored.languagePackFallbackBuiltin)
    }

    @Test
    fun `selection and fallback survive decode and unrelated settings writes`() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        val settings = Settings(activeLanguagePackId = "community-ru", languagePackFallbackBuiltin = "zh-rTW")
        writeSettingsToPreferences(preferences, settings)
        val restored = flowOf(preferences).decodeSettings().first()
        assertEquals("community-ru", restored.activeLanguagePackId)
        assertEquals("zh-rTW", restored.languagePackFallbackBuiltin)
        writeSettingsToPreferences(preferences, restored.copy(globalUserAgent = "Unrelated/1.0"))
        val afterOtherWrite = flowOf(preferences).decodeSettings().first()
        assertEquals("community-ru", afterOtherWrite.activeLanguagePackId)
        assertEquals("zh-rTW", afterOtherWrite.languagePackFallbackBuiltin)
    }

    @Test
    fun `disabling pack removes persisted selection`() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        val settings = Settings(activeLanguagePackId = "community-ru", languagePackFallbackBuiltin = "zh")
        writeSettingsToPreferences(preferences, settings)
        writeSettingsToPreferences(preferences, settings.copy(activeLanguagePackId = null))
        val restored = flowOf(preferences).decodeSettings().first()
        assertNull(restored.activeLanguagePackId)
        assertEquals("zh", restored.languagePackFallbackBuiltin)
    }
}
