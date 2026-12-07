package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.regex.RegexSubstitute
import app.androidrik.rikkahub.data.model.AssistantRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** SPEC: design-tavern-regex-parity.md §P3.1 independent script file contract. */
class RegexScriptFileTest {
    @Test
    fun parsesCamelAndSnakeFieldsAndKeepsInvalidRegex() {
        val result = RegexScriptFile.parse(
            """[
                {"scriptName":"camel","findRegex":"[","placement":[2]},
                {"script_name":"snake","find_regex":"/a/g","replace_string":"b","placement":[1]}
            ]"""
        )
        assertEquals(listOf("camel", "snake"), result.scripts.map { it.name })
        assertEquals("[", result.scripts[0].findRegex)
        assertEquals("b", result.scripts[1].replaceString)
        assertTrue(result.scripts[1].replaceAll)
        assertEquals(0, result.skipped)
    }

    @Test
    fun supportsBomAndEmptyArray() {
        val result = RegexScriptFile.parse("﻿" + """{"name":"one","findRegex":"x"}""")
        assertEquals("one", result.scripts.single().name)
        assertEquals(RegexScriptImport(emptyList(), 0, emptyList()), RegexScriptFile.parse("[]"))
        assertEquals("[]", RegexScriptFile.exportAll(emptyList()))
    }

    @Test
    fun rejectsMalformedJsonAndUnsupportedRootsWithoutMutatingExistingRules() {
        val existing = listOf(AssistantRegex(name = "keep", findRegex = "x"))
        val snapshot = existing.toList()
        listOf(
            "{", "null", "42", "\"text\"",
            """{"regexes":[{"findRegex":"x"}]}""",
            """{"type":"regex","data":{"findRegex":"x"}}""",
            """{"findRegex":false}""",
            """{"findRegex":null}""",
        ).forEach { input ->
            assertThrows(IllegalArgumentException::class.java) { RegexScriptFile.parse(input) }
            assertEquals(snapshot, existing)
        }
    }

    @Test
    fun mixedInvalidItemsAreSkippedWithIndexedWarnings() {
        val result = RegexScriptFile.parse(
            """[{"name":"ok","findRegex":"x"},17,{"name":"bad","findRegex":2}]"""
        )
        assertEquals(1, result.scripts.size)
        assertEquals(2, result.skipped)
        assertTrue(result.warnings.any { it.contains("Script 2") })
        assertTrue(result.warnings.any { it.contains("Script 3 (bad)") })
        assertThrows(IllegalArgumentException::class.java) {
            RegexScriptFile.parse("""[17,{"findRegex":false}]""")
        }
    }

    @Test
    fun compatibilityWarningsKeepBadPatternsAndUnknownPlacementsInert() {
        val result = RegexScriptFile.parse(
            """[{"name":"slash","findRegex":"([","placement":[3]},
                {"name":"unknown","findRegex":"x","placement":[999]}]"""
        )
        assertEquals("([", result.scripts[0].findRegex)
        assertTrue(result.scripts[1].placement.isEmpty())
        assertTrue(result.warnings.any { it.contains("slash-command-only placement is inert") })
        assertTrue(result.warnings.any { it.contains("999") })
    }

    @Test
    fun exportRoundTripsFieldsEscapesFlagsAndOrderWithoutEnvelope() {
        val script = AssistantRegex(
            id = Uuid.parse("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
            name = "all",
            enabled = false,
            findRegex = "(a/b)",
            replaceString = "$" + "1\n\t\r{{char}}",
            trimStrings = listOf("trim\n", "tab\t", "cr\r"),
            placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.REASONING),
            markdownOnly = true,
            promptOnly = true,
            substituteRegex = RegexSubstitute.ESCAPED,
            runOnEdit = true,
            minDepth = 2,
            maxDepth = 9,
            replaceAll = false,
        )
        val exported = RegexScriptFile.exportSingle(script)
        val imported = RegexScriptFile.parse(exported).scripts.single()
        assertEquals(exported, RegexScriptFile.exportSingle(imported))
        assertEquals(script.copy(findRegex = imported.findRegex), imported)
        assertFalse(exported.contains("\"data\""))
        val all = RegexScriptFile.exportAll(listOf(script, script.copy(name = "second")))
        assertTrue(all.trimStart().startsWith("["))
        val parsedAll = RegexScriptFile.parse(all).scripts
        assertEquals(listOf("all", "second"), parsedAll.map { it.name })
        assertEquals(all, RegexScriptFile.exportAll(parsedAll))
    }

    @Test
    fun reimportingBarePatternIsDeduplicatedAfterExportNormalization() {
        val original = AssistantRegex(name = "bare", findRegex = "x")
        val imported = RegexScriptFile.parse(RegexScriptFile.exportSingle(original)).scripts
        val merged = RegexScriptFile.merge(listOf(original), imported)
        assertEquals(0, merged.added)
        assertEquals(1, merged.skipped)
        assertEquals(listOf(original), merged.regexes)
    }

    @Test
    fun mergePreservesExistingDuplicatesAndRegeneratesConflictingIds() {
        val first = AssistantRegex(
            id = Uuid.parse("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
            name = "same",
            findRegex = "x",
        )
        val second = first.copy(id = Uuid.parse("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"))
        val collision = first.copy(name = "other", findRegex = "y")
        val duplicateIncoming = first.copy(id = Uuid.random())
        val merged = RegexScriptFile.merge(
            listOf(first, second),
            listOf(duplicateIncoming, collision, collision.copy(id = Uuid.random())),
        )
        assertEquals(listOf(first, second), merged.regexes.take(2))
        assertEquals(1, merged.added)
        assertEquals(2, merged.skipped)
        assertNotEquals(first.id, merged.regexes[2].id)
        assertEquals("other", merged.regexes[2].name)
    }

    @Test
    fun incomingIdCollisionsAreReassignedAndRepeatedImportIsNoOp() {
        val first = AssistantRegex(name = "first", findRegex = "a")
        val second = first.copy(name = "second", findRegex = "b")
        val incoming = listOf(first, second)
        val merged = RegexScriptFile.merge(emptyList(), incoming)
        assertEquals(2, merged.added)
        assertEquals(2, merged.regexes.map { it.id }.toSet().size)
        assertEquals(listOf("first", "second"), merged.regexes.map { it.name })
        val repeated = RegexScriptFile.merge(merged.regexes, incoming)
        assertEquals(0, repeated.added)
        assertEquals(2, repeated.skipped)
        assertEquals(merged.regexes, repeated.regexes)
    }
}
