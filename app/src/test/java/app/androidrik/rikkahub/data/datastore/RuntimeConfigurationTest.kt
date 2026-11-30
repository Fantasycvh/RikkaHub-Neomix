package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.writeSettingsToPreferences
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.ImageToolSettings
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

class RuntimeConfigurationTest {
    @Test
    fun `old preferences keep the previous runtime defaults`() = runBlocking {
        val settings = flowOf(emptyPreferences()).decodeSettings().first()
        assertEquals(8000, settings.memoryInjectBudgetTokens)
        assertEquals(PhoneUseSpeed.STANDARD, settings.phoneUseSpeed)
        assertEquals(300000L, settings.retrySetting.firstChunkTimeoutMillis)
        assertEquals(90000L, settings.retrySetting.streamIdleTimeoutMillis)
        assertEquals(3, settings.retrySetting.effectiveMaxAutoContinuations)
        assertEquals(ImageToolSettings(), Json.decodeFromString<Assistant>("{}").imageToolSettings)
        assertEquals(RetrySetting(), Json.decodeFromString<RetrySetting>("{}"))
    }

    @Test
    fun `settings persist independently from provider overrides and assistant limits`() = runBlocking {
        val global = RetrySetting(firstChunkTimeoutSeconds = 45, streamIdleTimeoutSeconds = 30,
            maxAutoContinuations = 0, autoContinueOnIncomplete = false)
        val override = global.copy(firstChunkTimeoutSeconds = 120, maxAutoContinuations = 5)
        val limits = ImageToolSettings(maxImagesPerCall = 1, maxGenerationsPerTurn = 4,
            maxAttemptsPerTurn = 8, timeoutSeconds = 240)
        val settings = Settings(memoryInjectBudgetTokens = 16000, phoneUseSpeed = PhoneUseSpeed.SLOW,
            retrySetting = global, providers = listOf(ProviderSetting.OpenAI(retryOption = override)),
            assistants = listOf(Assistant(imageToolSettings = limits)))
        val preferences = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(preferences, settings)
        val restored = flowOf(preferences).decodeSettings().first()
        assertEquals(16000, restored.memoryInjectBudgetTokens)
        assertEquals(PhoneUseSpeed.SLOW, restored.phoneUseSpeed)
        assertEquals(global, restored.retrySetting)
        assertEquals(override, restored.providers.first().retryOption)
        assertEquals(limits, restored.assistants.first { it.id == settings.assistants.first().id }.imageToolSettings)
        val backup = Json.encodeToString(settings)
        val imported = Json.decodeFromString<Settings>(backup)
        assertEquals(settings.phoneUseSpeed, imported.phoneUseSpeed)
        assertEquals(limits, imported.assistants.single().imageToolSettings)
        assertEquals(override, imported.providers.single().retryOption)
        assertEquals(BackupCategory.TOOLS, BackupContentFilter.categoryOfSettingKey("phoneUseSpeed"))
        val filtered = BackupContentFilter.filterSettingsJson(Json.parseToJsonElement(backup).jsonObject,
            BackupScope(excluded = setOf(BackupCategory.TOOLS)))
        assertFalse(filtered.containsKey("phoneUseSpeed"))
    }

    @Test
    fun `imported limits cannot overflow timeouts or bypass image ceilings`() {
        val retry = RetrySetting(firstChunkTimeoutSeconds = Int.MAX_VALUE,
            streamIdleTimeoutSeconds = -1, maxAutoContinuations = Int.MAX_VALUE)
        assertEquals(600000L, retry.firstChunkTimeoutMillis)
        assertEquals(5000L, retry.streamIdleTimeoutMillis)
        assertEquals(20, retry.effectiveMaxAutoContinuations)
        val limits = ImageToolSettings(Int.MAX_VALUE, 20, -1, Int.MAX_VALUE)
        assertEquals(4, limits.effectiveMaxImages)
        assertEquals(20, limits.effectiveMaxAttempts)
        assertEquals(600000L, limits.timeoutMillis)
    }
}
