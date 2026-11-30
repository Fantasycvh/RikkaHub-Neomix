package app.androidrik.rikkahub.data.ai

import androidx.datastore.preferences.core.emptyPreferences
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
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
import org.junit.Assert.*
import org.junit.Test

class LoopGuardConfigurationTest {
    private val signature = "read_file:same-path"

    @Test fun `old preferences and JSON keep the original enabled defaults`() = runBlocking {
        val old = flowOf(emptyPreferences()).decodeSettings().first()
        assertEquals(ToolCallLoopGuard.Configuration(), old.loopGuardConfiguration())
        assertEquals(old.loopGuardConfiguration(), Json.decodeFromString<Settings>("{}").loopGuardConfiguration())
        val legacy = emptyPreferences().toMutablePreferences().apply {
            this[SettingsStore.LOOP_GUARD_REPEAT_LIMIT] = 20
        }
        assertEquals(20, flowOf(legacy).decodeSettings().first().loopGuardConfiguration().successThreshold)
    }

    @Test fun `new settings survive preferences JSON and scoped backups`() = runBlocking {
        val changed = Settings(loopGuardEnabled = false, loopGuardRepeatLimit = 1000, loopGuardFailureRepeatLimit = 750)
        val prefs = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(prefs, changed)
        val restored = flowOf(prefs).decodeSettings().first()
        assertFalse(restored.loopGuardEnabled)
        assertEquals(1000, restored.loopGuardRepeatLimit)
        assertEquals(750, restored.loopGuardFailureRepeatLimit)
        val json = Json.encodeToString(changed)
        assertEquals(changed.loopGuardConfiguration(), Json.decodeFromString<Settings>(json).loopGuardConfiguration())
        val backup = Json.parseToJsonElement(json).jsonObject
        val excluded = BackupContentFilter.filterSettingsJson(backup, BackupScope(excluded = setOf(BackupCategory.TOOLS)))
        for (key in listOf("loopGuardEnabled", "loopGuardRepeatLimit", "loopGuardFailureRepeatLimit")) {
            assertTrue(backup.containsKey(key))
            assertEquals(BackupCategory.TOOLS, BackupContentFilter.categoryOfSettingKey(key))
            assertFalse(excluded.containsKey(key))
        }
    }

    @Test fun `invalid overrides are normalized on write read and runtime use`() = runBlocking {
        val prefs = emptyPreferences().toMutablePreferences()
        writeSettingsToPreferences(prefs, Settings(loopGuardRepeatLimit = Int.MAX_VALUE, loopGuardFailureRepeatLimit = -5))
        assertEquals(1000, prefs[SettingsStore.LOOP_GUARD_REPEAT_LIMIT])
        assertEquals(0, prefs[SettingsStore.LOOP_GUARD_FAILURE_REPEAT_LIMIT])
        prefs[SettingsStore.LOOP_GUARD_REPEAT_LIMIT] = -7
        prefs[SettingsStore.LOOP_GUARD_FAILURE_REPEAT_LIMIT] = Int.MAX_VALUE
        val restored = flowOf(prefs).decodeSettings().first()
        assertEquals(0, restored.loopGuardRepeatLimit)
        assertEquals(1000, restored.loopGuardFailureRepeatLimit)
        val effective = Settings(loopGuardRepeatLimit = Int.MAX_VALUE, loopGuardFailureRepeatLimit = -5).loopGuardConfiguration()
        assertEquals(1000, effective.successThreshold)
        assertEquals(4, effective.failureThreshold)
    }

    @Test fun `disabled guard allows repeated successful and failed calls`() {
        val guard = ToolCallLoopGuard(configurationProvider = { Settings(loopGuardEnabled = false).loopGuardConfiguration() })
        repeat(100) {
            assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature))
            assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature))
            guard.markFailed(signature)
        }
    }

    @Test fun `successful calls reach the raised threshold beyond the old window`() {
        val settings = Settings(loopGuardRepeatLimit = 1000)
        val guard = ToolCallLoopGuard(configurationProvider = { settings.loopGuardConfiguration() })
        repeat(999) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        assertEquals(ToolCallLoopGuard.Verdict.Loop("read_file", 1000, failed = false), guard.record("read_file", signature))
    }

    @Test fun `failure allowance retains enough history to stop the next request`() {
        val settings = Settings(loopGuardFailureRepeatLimit = 1000)
        val guard = ToolCallLoopGuard(configurationProvider = { settings.loopGuardConfiguration() })
        repeat(1000) {
            assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature))
            guard.markFailed(signature)
        }
        assertEquals(ToolCallLoopGuard.Verdict.Loop("read_file", 1000, failed = true), guard.record("read_file", signature))
    }

    @Test fun `toggling on a live guard clears old counts and unchanged settings preserve history`() {
        var settings = Settings()
        val guard = ToolCallLoopGuard(configurationProvider = { settings.loopGuardConfiguration() })
        repeat(2) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        settings = settings.copy(loopGuardEnabled = false)
        repeat(20) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        settings = settings.copy(loopGuardEnabled = true)
        repeat(2) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        assertTrue(guard.record("read_file", signature) is ToolCallLoopGuard.Verdict.Loop)
    }

    @Test fun `changing a threshold resets old history without recreating the guard`() {
        var settings = Settings(loopGuardRepeatLimit = 20)
        val guard = ToolCallLoopGuard(configurationProvider = { settings.loopGuardConfiguration() })
        repeat(10) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        settings = settings.copy(loopGuardRepeatLimit = 3)
        repeat(2) { assertEquals(ToolCallLoopGuard.Verdict.Continue, guard.record("read_file", signature)) }
        assertTrue(guard.record("read_file", signature) is ToolCallLoopGuard.Verdict.Loop)
    }
}
