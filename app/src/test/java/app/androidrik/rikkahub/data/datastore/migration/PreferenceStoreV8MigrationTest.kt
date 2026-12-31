package app.androidrik.rikkahub.data.datastore.migration

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.data.datastore.DEFAULT_MODE_INJECTIONS
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.preferencesTestStorage
import app.androidrik.rikkahub.data.datastore.resetRecoveryField
import app.androidrik.rikkahub.data.model.InjectionPosition
import app.androidrik.rikkahub.data.model.PromptInjection
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

/**
 * SPEC design-settings-round-b-2026-12-31 §2.4：PreferenceStoreV8Migration 单元与真实 DataStore 文件测试。
 */
class PreferenceStoreV8MigrationTest {

    private val legacyKey = stringPreferencesKey("mode_injections")
    private val developerKey = booleanPreferencesKey("developer_mode")

    private val firstId = Uuid.parse("11111111-1111-4111-8111-111111111111")
    private val secondId = Uuid.parse("22222222-2222-4222-8222-222222222222")
    private val presetId = Uuid.parse("44444444-4444-4444-8444-444444444444")

    private val legacyEntries = listOf(
        PromptInjection.ModeInjection(
            id = firstId,
            name = "Depth entry",
            enabled = false,
            priority = -7,
            position = InjectionPosition.AT_DEPTH,
            content = "First line\nSecond line {{user}}",
            injectDepth = 9,
            role = MessageRole.ASSISTANT,
        ),
        PromptInjection.ModeInjection(
            id = secondId,
            name = "System entry",
            enabled = true,
            priority = 42,
            position = InjectionPosition.BEFORE_SYSTEM_PROMPT,
            content = "Second content",
            injectDepth = 2,
            role = MessageRole.SYSTEM,
        ),
    )

    private val legacyJson = JsonInstant.encodeToString<List<PromptInjection.ModeInjection>>(legacyEntries)

    private suspend fun decode(preferences: androidx.datastore.preferences.core.Preferences): Settings =
        flowOf(preferences).decodeSettings().first()

    private fun assertLegacyPreset(preset: PromptPreset) {
        assertEquals("", preset.name)
        assertEquals("", preset.description)
        assertTrue(preset.enabled)
        assertTrue(preset.regexScripts.isEmpty())
        assertEquals(legacyEntries, preset.entries)
        assertEquals(legacyEntries.map { it.id }, preset.entries.map { it.id })
    }

    @Test
    fun `legacy mode_injections list is folded into one preset and old keys are removed`() = runBlocking {
        val migration = PreferenceStoreV8Migration()
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7,
            legacyKey to legacyJson,
            developerKey to true,
        )

        assertTrue(migration.shouldMigrate(before))
        val after = migration.migrate(before)

        assertFalse(migration.shouldMigrate(after))
        assertEquals(8, after[SettingsStore.VERSION])
        assertNotNull(after[SettingsStore.PROMPT_PRESETS])
        assertNull(after[legacyKey])
        assertNull(after[developerKey])

        val decoded = decode(after)
        assertEquals(1, decoded.promptPresets.size)
        assertLegacyPreset(decoded.promptPresets.single())
    }

    @Test
    fun `empty legacy list becomes one empty preset rather than default injections`() = runBlocking {
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7,
            legacyKey to "[]",
        )
        val after = PreferenceStoreV8Migration().migrate(before)

        assertEquals(8, after[SettingsStore.VERSION])
        assertNotNull(after[SettingsStore.PROMPT_PRESETS])
        assertNull(after[legacyKey])

        val decoded = decode(after)
        assertEquals(1, decoded.promptPresets.size)
        assertEquals("", decoded.promptPresets.single().name)
        assertTrue(decoded.promptPresets.single().entries.isEmpty())
        assertFalse(decoded.promptPresets.single().entries == DEFAULT_MODE_INJECTIONS)
    }

    @Test
    fun `existing new key is preserved verbatim when legacy key also exists`() = runBlocking {
        val currentJson = JsonInstant.encodeToString(
            listOf(
                PromptPreset(
                    id = presetId,
                    name = "Current preset",
                    description = "Keep metadata",
                    enabled = false,
                    entries = listOf(
                        PromptInjection.ModeInjection(id = secondId, name = "Current entry", content = "Current"),
                    ),
                )
            )
        )
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7,
            legacyKey to legacyJson,
            SettingsStore.PROMPT_PRESETS to currentJson,
        )
        val after = PreferenceStoreV8Migration().migrate(before)

        assertEquals(currentJson, after[SettingsStore.PROMPT_PRESETS])
        assertNull(after[legacyKey])
        assertEquals(8, after[SettingsStore.VERSION])

        val decoded = decode(after)
        val preset = decoded.promptPresets.single()
        assertEquals(presetId, preset.id)
        assertEquals("Current preset", preset.name)
        assertEquals("Keep metadata", preset.description)
        assertFalse(preset.enabled)
        assertEquals("Current", preset.entries.single().content)
    }

    @Test
    fun `explicit empty new key is never overwritten by legacy entries`() = runBlocking {
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7,
            legacyKey to legacyJson,
            SettingsStore.PROMPT_PRESETS to "[]",
        )
        val after = PreferenceStoreV8Migration().migrate(before)

        assertEquals("[]", after[SettingsStore.PROMPT_PRESETS])
        assertNull(after[legacyKey])
        assertEquals(8, after[SettingsStore.VERSION])
        assertTrue(decode(after).promptPresets.isEmpty())
        assertEquals(decode(before).promptPresets, decode(after).promptPresets)
    }

    @Test
    fun `wrong legacy preference type cannot block startup`() = runBlocking {
        val wrongKey = booleanPreferencesKey(legacyKey.name)
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7, wrongKey to true, developerKey to false,
        )
        val after = PreferenceStoreV8Migration().migrate(before)
        assertEquals(8, after[SettingsStore.VERSION])
        assertNull(after[wrongKey])
        assertNull(after[SettingsStore.PROMPT_PRESETS])
        assertEquals(DEFAULT_MODE_INJECTIONS, decode(after).promptPresets.single().entries)
    }

    @Test
    fun `recovery refuses oversized legacy input before parsing and reset cannot resurrect it`() = runBlocking {
        val before = androidx.datastore.preferences.core.preferencesOf(
            SettingsStore.VERSION to 7, legacyKey to legacyJson,
        )
        val migration = PreferenceStoreV8Migration(recoveryLimitChars = legacyJson.length)
        val result = runCatching { migration.migrate(before) }
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(legacyJson, before[legacyKey])
        val prefs = before.toMutablePreferences()
        prefs[SettingsStore.PROMPT_PRESETS] = "[]"
        assertEquals("[]", migration.migrate(prefs)[SettingsStore.PROMPT_PRESETS])
        prefs.resetRecoveryField(SettingsStore.PROMPT_PRESETS)
        assertNull(prefs[legacyKey])
        assertNull(migration.migrate(prefs)[SettingsStore.PROMPT_PRESETS])
    }

    @Test
    fun `malformed legacy json never throws and falls back to defaults`() = runBlocking {
        for (malformed in listOf("{bad json", "[123]", "\"text\"")) {
            val before = androidx.datastore.preferences.core.preferencesOf(
                SettingsStore.VERSION to 7,
                legacyKey to malformed,
                developerKey to true,
            )
            val after = PreferenceStoreV8Migration().migrate(before)

            assertEquals(8, after[SettingsStore.VERSION])
            assertNull("Malformed legacy must not write a new key: $malformed", after[SettingsStore.PROMPT_PRESETS])
            assertNull(after[legacyKey])
            assertNull(after[developerKey])
            assertEquals(DEFAULT_MODE_INJECTIONS, decode(after).promptPresets.single().entries)
        }
    }

    @Test
    fun `fresh install migration is idempotent and shouldMigrate boundaries hold`() = runBlocking {
        val migration = PreferenceStoreV8Migration()
        val fresh = androidx.datastore.preferences.core.preferencesOf()

        assertTrue(migration.shouldMigrate(fresh))
        assertTrue(migration.shouldMigrate(androidx.datastore.preferences.core.preferencesOf(SettingsStore.VERSION to 0)))
        assertTrue(migration.shouldMigrate(androidx.datastore.preferences.core.preferencesOf(SettingsStore.VERSION to 7)))
        assertFalse(migration.shouldMigrate(androidx.datastore.preferences.core.preferencesOf(SettingsStore.VERSION to 8)))

        val once = migration.migrate(fresh)
        val twice = migration.migrate(once)
        assertEquals(8, once[SettingsStore.VERSION])
        assertNull(once[SettingsStore.PROMPT_PRESETS])
        assertNull(once[legacyKey])
        assertNull(once[developerKey])
        assertEquals(once, twice)
    }

    @Test
    fun `real DataStore file upgrades from version 7 to 8 with folded prompt presets`() = runBlocking {
        val directory = Files.createTempDirectory("v8-migration-").toFile()
        try {
            val file = File(directory, "settings.preferences_pb")
            val writerJob = SupervisorJob()
            try {
                val writer = PreferenceDataStoreFactory.create(
                    storage = preferencesTestStorage(file),
                    scope = CoroutineScope(Dispatchers.IO + writerJob),
                )
                writer.edit {
                    it[SettingsStore.VERSION] = 7
                    it[legacyKey] = legacyJson
                    it[developerKey] = true
                }
            } finally {
                writerJob.cancelAndJoin()
            }

            val readerJob = SupervisorJob()
            try {
                val reopened = PreferenceDataStoreFactory.create(
                    storage = preferencesTestStorage(file),
                    migrations = listOf(PreferenceStoreV8Migration()),
                    scope = CoroutineScope(Dispatchers.IO + readerJob),
                )
                val prefs = reopened.data.first()
                assertEquals(8, prefs[SettingsStore.VERSION])
                assertNull(prefs[legacyKey])
                assertNull(prefs[developerKey])
                assertNotNull(prefs[SettingsStore.PROMPT_PRESETS])

                val decoded = decode(prefs)
                assertEquals(1, decoded.promptPresets.size)
                assertLegacyPreset(decoded.promptPresets.single())
            } finally {
                readerJob.cancelAndJoin()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `recovery copy migration folds legacy entries without touching the source file`() = runBlocking {
        val directory = Files.createTempDirectory("v8-recovery-copy-").toFile()
        try {
            val source = File(directory, "settings.preferences_pb")
            val writerJob = SupervisorJob()
            try {
                val writer = PreferenceDataStoreFactory.create(
                    storage = preferencesTestStorage(source),
                    scope = CoroutineScope(Dispatchers.IO + writerJob),
                )
                writer.edit {
                    it[SettingsStore.VERSION] = 5
                    it[legacyKey] = legacyJson
                    it[developerKey] = true
                }
            } finally {
                writerJob.cancelAndJoin()
            }
            val originalBytes = source.readBytes()

            // Mimics RecoverySettings.readForBackup(): temp copy + V1..V5 + V8.
            val copy = File(directory, "copy.preferences_pb")
            source.copyTo(copy)
            val readerJob = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(
                    storage = preferencesTestStorage(copy),
                    migrations = listOf(
                        PreferenceStoreV1Migration(),
                        PreferenceStoreV2Migration(),
                        PreferenceStoreV3Migration(),
                        PreferenceStoreV4Migration(),
                        PreferenceStoreV5Migration(),
                        PreferenceStoreV8Migration(),
                    ),
                    scope = CoroutineScope(Dispatchers.IO + readerJob),
                )
                val decoded = flowOf(store.data.first()).decodeSettings().first()
                assertEquals(1, decoded.promptPresets.size)
                assertLegacyPreset(decoded.promptPresets.single())
                assertEquals(8, store.data.first()[SettingsStore.VERSION])
                assertNull(store.data.first()[legacyKey])
            } finally {
                readerJob.cancelAndJoin()
            }

            assertTrue("Recovery migration must only touch the temporary copy", originalBytes.contentEquals(source.readBytes()))
        } finally {
            directory.deleteRecursively()
        }
    }
}
