package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** design-longfile-architecture-2026-12-13 P5 · data/datastore/PreferencesStore.kt */
class SettingsPreferencesCodecTest {
    @Test
    fun missingKeysKeepLegacyDefaultsAndExplicitValuesSurviveBackupAndRemoval() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        val defaults = flowOf(preferences).decodeSettings().first()
        assertTrue(defaults.enableAutoTitle)
        assertTrue(defaults.enableSuggestion)
        val settings = Json.decodeFromString<Settings>("{}").copy(
            titleModelId = Uuid.random(),
            suggestionModelId = Uuid.random(),
            translateModeId = Uuid.random(),
            imageGenerationModelId = Uuid.random(),
            enableAutoTitle = false,
            enableSuggestion = false,
            titlePrompt = "title",
            translatePrompt = "translate",
            suggestionPrompt = "suggestion",
        )
        writeSettingsToPreferences(preferences, Json.decodeFromString<Settings>(Json.encodeToString(settings)))
        val stored = flowOf(preferences).decodeSettings().first()
        assertFalse(stored.enableAutoTitle)
        assertFalse(stored.enableToolAutoApproval)
        assertFalse(defaults.enableToolAutoApproval)
        assertFalse(stored.enableSuggestion)
        assertEquals(settings.titleModelId, stored.titleModelId)
        assertEquals(settings.suggestionModelId, stored.suggestionModelId)
        assertEquals(settings.translateModeId, stored.translateModeId)
        assertEquals(settings.imageGenerationModelId, stored.imageGenerationModelId)
        assertEquals("title", stored.titlePrompt)
        assertEquals("translate", stored.translatePrompt)
        assertEquals("suggestion", stored.suggestionPrompt)

        writeSettingsToPreferences(preferences, stored.copy(titleModelId = null, suggestionModelId = null))
        assertNull(preferences[SettingsStore.TITLE_MODEL])
        assertNull(preferences[SettingsStore.SUGGESTION_MODEL])
        assertEquals(settings.translateModeId.toString(), preferences[SettingsStore.TRANSLATE_MODEL])
    }

    @Test
    fun correctedFieldsUseTheTransactionSnapshotAndPreserveRemovalMarkers() = runBlocking {
        val original = Settings()
        val corrected = original.copy(removedAssistantIds = setOf(Uuid.random()))
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, original, corrected)
        assertEquals(corrected.removedAssistantIds, flowOf(preferences).decodeSettings().first().removedAssistantIds)
    }

    @Test
    fun documentOnDemandReadSettingDefaultsOnAndRoundTripsThroughPreferences() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        assertEquals(true, flowOf(preferences).decodeSettings().first().documentOnDemandRead)

        val disabled = Settings(documentOnDemandRead = false)
        writeSettingsToPreferences(preferences, disabled)
        assertEquals(false, flowOf(preferences).decodeSettings().first().documentOnDemandRead)

        writeSettingsToPreferences(preferences, Settings(documentOnDemandRead = true))
        assertEquals(true, flowOf(preferences).decodeSettings().first().documentOnDemandRead)
    }

    @Test
    fun toolAutoApprovalSettingRoundTripsThroughPreferences() = runBlocking {
        val preferences = emptyPreferences().toMutablePreferences()
        val enabled = Settings(fastModelId = Uuid.random(), enableToolAutoApproval = true)
        writeSettingsToPreferences(preferences, enabled)
        assertEquals(true, flowOf(preferences).decodeSettings().first().enableToolAutoApproval)
    }
}
