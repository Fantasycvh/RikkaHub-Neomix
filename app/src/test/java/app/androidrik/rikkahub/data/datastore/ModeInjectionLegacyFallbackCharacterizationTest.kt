package app.androidrik.rikkahub.data.datastore

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.data.datastore.SettingsStore.Companion.decodeSettings
import app.androidrik.rikkahub.data.datastore.migration.PreferenceStoreV8Migration
import app.androidrik.rikkahub.data.model.InjectionPosition
import app.androidrik.rikkahub.data.model.PromptInjection
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.asSinglePreset
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * Round-B RB0 表征测试（SPEC design-settings-round-b-2026-12-31 §2.1 / §2.4）。
 *
 * 钉住「只含旧键 mode_injections、没有新键 prompt_presets」时历史 codec 回退的真实输出快照；
 * RB4 删除旧回退并引入 V8 迁移后，原断言一字不动，仅由 [decode] 先把同一份 Preferences 经
 * [PreferenceStoreV8Migration] 迁移再走解码入口；并追加「迁移后解码结果与 RB0 快照等价」的显式验证。
 *
 * 键名故意使用字面量 [LEGACY_MODE_INJECTIONS]（不引用将被删除的 SettingsStore.MODE_INJECTIONS 常量），
 * 以便 RB4 删除常量后本文件无需为编译改动。
 */
class ModeInjectionLegacyFallbackCharacterizationTest {

    private val legacyModeInjections = stringPreferencesKey("mode_injections")

    private val firstId = Uuid.parse("11111111-1111-4111-8111-111111111111")
    private val secondId = Uuid.parse("22222222-2222-4222-8222-222222222222")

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

    private fun legacyPreferences(entriesJson: String): Preferences =
        preferencesOf(legacyModeInjections to entriesJson)

    private suspend fun decode(preferences: Preferences): Settings =
        flowOf(PreferenceStoreV8Migration().migrate(preferences)).decodeSettings().first()

    private fun assertPresetShape(
        preset: PromptPreset,
        expectedEntries: List<PromptInjection.ModeInjection>,
    ) {
        assertEquals("", preset.name)
        assertEquals("", preset.description)
        assertTrue(preset.enabled)
        assertTrue(preset.regexScripts.isEmpty())
        assertEquals(expectedEntries, preset.entries)
        assertEquals(expectedEntries.map { it.id }, preset.entries.map { it.id })
    }

    @Test
    fun `legacy mode_injections entries fall back into one unnamed preset preserving order and ids`() = runBlocking {
        val json = JsonInstant.encodeToString<List<PromptInjection.ModeInjection>>(legacyEntries)
        val decoded = decode(legacyPreferences(json))

        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), legacyEntries)
        assertEquals(legacyEntries, decoded.modeInjections)
    }

    @Test
    fun `legacy empty mode_injections list yields one empty preset instead of the default injections`() = runBlocking {
        val decoded = decode(legacyPreferences("[]"))

        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), emptyList())
        assertFalse(decoded.promptPresets.single().entries == DEFAULT_MODE_INJECTIONS)
        assertTrue(decoded.modeInjections.isEmpty())
    }

    @Test
    fun `missing legacy mode_injections key falls back to the default injections preset`() = runBlocking {
        val decoded = decode(preferencesOf())

        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), DEFAULT_MODE_INJECTIONS)
        assertEquals(listOf(DEFAULT_MODE_INJECTIONS.asSinglePreset()).single().entries, decoded.promptPresets.single().entries)
    }

    // ---- RB4 追加：V8 迁移后解码结果与 RB0 快照等价 ----

    @Test
    fun `V8 migrated preferences decode identically to the RB0 snapshot`() = runBlocking {
        val json = JsonInstant.encodeToString<List<PromptInjection.ModeInjection>>(legacyEntries)
        val migrated = PreferenceStoreV8Migration().migrate(legacyPreferences(json))

        assertEquals(8, migrated[app.androidrik.rikkahub.data.datastore.SettingsStore.VERSION])
        assertTrue(migrated.contains(legacyModeInjections).not())
        val decoded = flowOf(migrated).decodeSettings().first()
        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), legacyEntries)
        assertEquals(legacyEntries, decoded.modeInjections)
    }

    @Test
    fun `V8 migrated empty legacy list decodes to the same empty preset as the RB0 snapshot`() = runBlocking {
        val migrated = PreferenceStoreV8Migration().migrate(legacyPreferences("[]"))
        val decoded = flowOf(migrated).decodeSettings().first()

        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), emptyList())
        assertFalse(decoded.promptPresets.single().entries == DEFAULT_MODE_INJECTIONS)
    }

    @Test
    fun `V8 migrated missing legacy key decodes to the same default preset as the RB0 snapshot`() = runBlocking {
        val migrated = PreferenceStoreV8Migration().migrate(preferencesOf())
        val decoded = flowOf(migrated).decodeSettings().first()

        assertEquals(1, decoded.promptPresets.size)
        assertPresetShape(decoded.promptPresets.single(), DEFAULT_MODE_INJECTIONS)
    }
}
