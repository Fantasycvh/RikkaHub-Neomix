package app.androidrik.rikkahub.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import app.androidrik.rikkahub.data.ai.regex.splitSlashPattern
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

/**
 * V7：把助手存量 `AssistantRegex` 的旧字段（`affectingScope` + `visualOnly`）
 * 迁移为 ST 对齐字段（`placement` / `markdownOnly` / `promptOnly` / `replaceAll`），
 * 并在迁移写回后清除旧字段，保持行为等价与幂等。
 */
internal class PreferenceStoreV7Migration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        (currentData[SettingsStore.VERSION] ?: 0) < 7

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        prefs[SettingsStore.ASSISTANTS]?.let { json ->
            prefs[SettingsStore.ASSISTANTS] = migrateAssistantsRegexesJson(json)
        }
        prefs[SettingsStore.VERSION] = 7
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

internal fun migrateAssistantsRegexesJson(assistantsJson: String): String {
    return runCatching {
        val array = JsonInstant.parseToJsonElement(assistantsJson).jsonArray
        val migrated = migrateAssistantsRegexesArray(array)
        JsonInstant.encodeToString(JsonArray.serializer(), migrated)
    }.getOrElse { assistantsJson }
}

internal fun migrateAssistantsRegexesArray(array: JsonArray): JsonArray {
    var changed = false
    val mapped = array.map { element ->
        val obj = element as? JsonObject ?: return@map element
        val regexesElement = obj["regexes"] as? JsonArray ?: return@map element
        val migratedRegexes = JsonArray(regexesElement.map(::migrateAssistantRegexEntry))
        if (migratedRegexes == regexesElement) {
            element
        } else {
            changed = true
            JsonObject(obj.toMutableMap().apply { put("regexes", migratedRegexes) })
        }
    }
    return if (changed) JsonArray(mapped) else array
}

internal fun migrateAssistantRegexEntry(element: JsonElement): JsonElement {
    val obj = element as? JsonObject ?: return element
    val hasLegacyScope = "affectingScope" in obj
    val hasLegacyVisual = "visualOnly" in obj
    if (!hasLegacyScope && !hasLegacyVisual) return element

    val updated = obj.toMutableMap()
    if ("placement" !in obj && "legacyJavaReplacement" !in obj) {
        updated["legacyJavaReplacement"] = JsonPrimitive(true)
    }

    if ("placement" !in updated) {
        val mappedPlacements = linkedSetOf<String>()
        (updated["affectingScope"] as? JsonArray)?.forEach { scopeElement ->
            val scopeName = (scopeElement as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase()
            when (scopeName) {
                "USER" -> mappedPlacements += "USER_INPUT"
                "ASSISTANT" -> {
                    mappedPlacements += "AI_OUTPUT"
                    mappedPlacements += "REASONING"
                }
            }
        }
        updated["placement"] = JsonArray(mappedPlacements.map(::JsonPrimitive))

        // 旧版 RikkaHub 仅支持裸 Java 正则；若旧规则以 `/` 开头且恰呈 `/.../letters` 形态（如 `/api/users` 或 `/api/`），
        // 包裹非捕获组 `(?:...)` 使其迁移后继续按裸正则全局匹配，严格保持 100% 黄金等价。
        val legacyPattern = (updated["findRegex"] as? JsonPrimitive)?.contentOrNull
        if (!legacyPattern.isNullOrEmpty() && splitSlashPattern(legacyPattern).isSlashDelimited) {
            updated["findRegex"] = JsonPrimitive("(?:$legacyPattern)")
        }
    }

    if ("markdownOnly" !in updated) {
        val visualOnly = (updated["visualOnly"] as? JsonPrimitive)?.booleanOrNull ?: false
        updated["markdownOnly"] = JsonPrimitive(visualOnly)
    }

    if ("promptOnly" !in updated) {
        updated["promptOnly"] = JsonPrimitive(false)
    }

    if ("replaceAll" !in updated) {
        updated["replaceAll"] = JsonPrimitive(true)
    }

    updated.remove("affectingScope")
    updated.remove("visualOnly")

    return JsonObject(updated)
}
