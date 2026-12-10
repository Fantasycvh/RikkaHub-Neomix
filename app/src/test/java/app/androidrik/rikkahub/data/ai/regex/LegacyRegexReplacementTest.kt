package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.migration.SettingsJsonMigrator
import app.androidrik.rikkahub.data.export.RegexScriptFile
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.*
import org.junit.Test

class LegacyRegexReplacementTest {
    @Suppress("DEPRECATION")
    @Test fun `unmigrated rules retain Java numeric named escape and literal replacement semantics`() {
        val cases = listOf(
            Triple("(x)", "x x", "${'$'}10"),
            Triple("(x)", "x", "${'$'}01"),
            Triple("(x)", "x", "${'$'}0010"),
            Triple("(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)", "abcdefghij", "${'$'}10-${'$'}1"),
            Triple("(?<tag>x)", "x", "${'$'}{tag}"),
            Triple("(x)?y", "y xy", "${'$'}1"),
            Triple("x", "x", "\\q"),
            Triple("x", "x", "{{match}}"),
            Triple("(x)", "x", "${'$'}2"), // Invalid legacy replacement is isolated as before.
        )
        for ((pattern, input, replacement) in cases) {
            val expected = runCatching { Regex(pattern).replace(input, replacement) }.getOrDefault(input)
            val legacy = AssistantRegex(findRegex = pattern, replaceString = replacement,
                affectingScope = setOf(AssistantAffectScope.USER))
            assertEquals("$pattern / $replacement", expected, run(input, legacy))
        }
    }

    @Test fun `legacy migration and backup plus standalone export round trips preserve replacement mode`() {
        val raw = """{"assistants":[{"regexes":[{"findRegex":"(x)","replaceString":"${'$'}10","affectingScope":["USER"],"visualOnly":false}]}]}"""
        val migrated = SettingsJsonMigrator.migrate(raw)
        assertEquals(migrated, SettingsJsonMigrator.migrate(migrated))
        val legacy = JsonInstant.decodeFromString<Settings>(migrated).assistants.single().regexes.single()
        assertTrue(legacy.legacyJavaReplacement)
        assertEquals("x0", run("x", legacy))
        val restored = JsonInstant.decodeFromString<AssistantRegex>(JsonInstant.encodeToString(AssistantRegex.serializer(), legacy))
        assertEquals("x0", run("x", restored))
        val exported = RegexScriptFile.parse(RegexScriptFile.exportSingle(legacy)).scripts.single()
        assertTrue(exported.legacyJavaReplacement)
        assertEquals("x0", run("x", exported))
        val modern = legacy.copy(legacyJavaReplacement = false)
        assertEquals("", run("x", modern))
        assertEquals(2, RegexScriptFile.merge(listOf(legacy), listOf(modern)).regexes.size)
        assertFalse(RegexScriptFile.parse(RegexScriptFile.exportSingle(modern)).scripts.single().legacyJavaReplacement)
    }

    private fun run(input: String, regex: AssistantRegex): String =
        input.runAssistantRegexes(Assistant(regexes = listOf(regex)), RegexPlacement.USER_INPUT)
}
