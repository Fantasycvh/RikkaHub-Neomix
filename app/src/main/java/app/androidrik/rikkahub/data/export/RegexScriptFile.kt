package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.ai.regex.RegexScriptJson
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.toAssistantRegex
import app.androidrik.rikkahub.data.model.toTavernScript
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.uuid.Uuid

data class RegexScriptImport(
    val scripts: List<AssistantRegex>,
    val skipped: Int,
    val warnings: List<String>,
)

data class RegexScriptMergeResult(
    val regexes: List<AssistantRegex>,
    val added: Int,
    val skipped: Int,
)

object RegexScriptFile {
    private val prettyJson = Json { prettyPrint = true }
    private val jsonElementSerializer = JsonElement.serializer()

    fun parse(text: String): RegexScriptImport {
        val root = try { Json.parseToJsonElement(text.removePrefix("\uFEFF")) } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid regex script JSON: ${error.message ?: "check the file syntax"}", error)
        }
        val entries: List<JsonElement> = when (root) {
            is JsonObject -> listOf(root)
            is JsonArray -> root
            else -> throw IllegalArgumentException("Regex script JSON must be a raw ST script object or an array of script objects.")
        }
        if (entries.isEmpty()) return RegexScriptImport(emptyList(), 0, emptyList())
        val scripts = mutableListOf<AssistantRegex>()
        val warnings = mutableListOf<String>()
        var skipped = 0
        entries.forEachIndexed { index, element ->
            val obj = element as? JsonObject
            val patternField = obj?.get("findRegex") ?: obj?.get("find_regex")
            val name = obj?.stringValue("scriptName", "script_name", "name")?.takeIf { it.isNotBlank() } ?: "unnamed"
            if (obj == null || patternField !is JsonPrimitive || !patternField.isString) {
                skipped++
                warnings += "Script ${index + 1} ($name) skipped: expected an object with findRegex or find_regex as a JSON string."
                return@forEachIndexed
            }
            val parsed = RegexScriptJson.parse(obj)
            val script = parsed.script.toAssistantRegex()
            scripts += script
            parsed.warnings.forEach { warnings += "Script ${index + 1} (${script.name.ifBlank { "unnamed" }}): $it" }
            if (parsed.inert) warnings += "Script ${index + 1} (${script.name.ifBlank { "unnamed" }}): slash-command-only placement is inert in this app."
        }
        if (scripts.isEmpty()) throw IllegalArgumentException("No valid regex scripts found. Provide a raw ST script object or an array containing an object with string findRegex/find_regex.")
        return RegexScriptImport(scripts, skipped, warnings)
    }

    fun exportSingle(script: AssistantRegex): String = prettyJson.encodeToString(jsonElementSerializer, RegexScriptJson.serialize(script.toTavernScript()))

    fun exportAll(scripts: List<AssistantRegex>): String = prettyJson.encodeToString(jsonElementSerializer, JsonArray(scripts.map { RegexScriptJson.serialize(it.toTavernScript()) }))

    fun merge(existing: List<AssistantRegex>, incoming: List<AssistantRegex>): RegexScriptMergeResult {
        val result = ArrayList<AssistantRegex>(existing.size + incoming.size).apply { addAll(existing) }
        val seenKeys = existing.mapTo(HashSet()) { dedupKey(it) }
        val seenIds = existing.mapTo(HashSet()) { it.id }
        var added = 0
        var skipped = 0
        for (original in incoming) {
            if (!seenKeys.add(dedupKey(original))) {
                skipped++
                continue
            }
            var item = original
            if (!seenIds.add(item.id)) {
                var replacement: Uuid
                do { replacement = Uuid.random() } while (!seenIds.add(replacement))
                item = item.copy(id = replacement)
            }
            result += item
            added++
        }
        return RegexScriptMergeResult(result, added, skipped)
    }

    private fun dedupKey(regex: AssistantRegex): String {
        val script = regex.toTavernScript()
        val serialized = RegexScriptJson.serialize(script)
        val normalized = script.copy(
            findRegex = serialized.getValue("findRegex").let { (it as JsonPrimitive).content },
        )
        return RegexScriptJson.dedupKey(normalized)
    }

    private fun JsonObject.stringValue(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
        }
}
