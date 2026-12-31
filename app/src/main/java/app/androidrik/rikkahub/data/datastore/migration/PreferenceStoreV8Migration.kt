package app.androidrik.rikkahub.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.PromptInjection
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.asSinglePreset
import app.androidrik.rikkahub.utils.JsonInstant

internal val LEGACY_MODE_INJECTIONS = stringPreferencesKey("mode_injections")
private val LEGACY_DEVELOPER_MODE = booleanPreferencesKey("developer_mode")

/**
 * 把旧扁平 `mode_injections` JSON 折成单个预设（与历史 codec 回退表达式逐字等价）。
 *
 * - `raw == null` 或解析异常返回 `null`（调用方不写新键，由 codec 回落默认）；
 * - 成功返回 `listOf(PromptPreset(name = "", entries = decodedList))`，保留条目顺序、id 与空列表语义。
 */
internal fun foldLegacyModeInjections(raw: String?): List<PromptPreset>? {
    if (raw == null) return null
    val entries = try {
        JsonInstant.decodeFromString<List<PromptInjection.ModeInjection>>(raw)
    } catch (_: IllegalArgumentException) {
        // Only invalid input may be discarded. Fatal errors must abort the DataStore transaction.
        return null
    }
    return listOf(entries.asSinglePreset())
}

/**
 * V8：一次性把旧键 `mode_injections` 折叠进 `prompt_presets`，并无条件删除
 * `mode_injections` 与 `developer_mode` 两个废弃 Preferences 键，`data_version` 7 → 8。
 *
 * - 新键优先（即使显式空列表 `[]` 也不触碰）；
 * - 旧键缺失或畸形 JSON 不抛异常、不写新键，仅清旧键并升版本；
 * - 幂等：第二次执行时版本已是 8，结果一致。
 */
internal class PreferenceStoreV8Migration(
    private val recoveryLimitChars: Int? = null,
) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        (currentData[SettingsStore.VERSION] ?: 0) < 8

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        if (SettingsStore.PROMPT_PRESETS !in prefs) {
            // Preferences keys compare by name. A mistyped legacy key would throw before JSON decoding.
            val raw = prefs.asMap()[LEGACY_MODE_INJECTIONS] as? String
            check(recoveryLimitChars == null || raw == null || raw.length < recoveryLimitChars) {
                "Settings contain oversized fields"
            }
            foldLegacyModeInjections(raw)?.let { folded ->
                prefs[SettingsStore.PROMPT_PRESETS] = JsonInstant.encodeToString<List<PromptPreset>>(folded)
            }
        }
        prefs.remove(LEGACY_MODE_INJECTIONS)
        prefs.remove(LEGACY_DEVELOPER_MODE)
        prefs[SettingsStore.VERSION] = 8
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}
