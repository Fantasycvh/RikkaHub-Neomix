package app.androidrik.rikkahub.data.datastore.migration

import androidx.datastore.preferences.core.mutablePreferencesOf
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantRegexMigrationTest {

    @Test
    fun `legacy USER and ASSISTANT rules migrate equivalently and strip legacy fields`() {
        val rawSettings = """
            {
              "assistants": [
                {
                  "id": "11111111-1111-1111-1111-111111111111",
                  "name": "Test",
                  "regexes": [
                    {
                      "id": "22222222-2222-2222-2222-222222222222",
                      "name": "user-rule",
                      "enabled": true,
                      "findRegex": "secret",
                      "replaceString": "masked",
                      "affectingScope": ["USER"],
                      "visualOnly": false
                    },
                    {
                      "id": "33333333-3333-3333-3333-333333333333",
                      "name": "assistant-visual",
                      "enabled": true,
                      "findRegex": "foo",
                      "replaceString": "bar",
                      "affectingScope": ["ASSISTANT"],
                      "visualOnly": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val migratedOnce = SettingsJsonMigrator.migrate(rawSettings)
        val migratedTwice = SettingsJsonMigrator.migrate(migratedOnce)
        assertEquals("Migration must be idempotent", migratedOnce, migratedTwice)

        assertFalse(migratedOnce.contains("affectingScope"))
        assertFalse(migratedOnce.contains("visualOnly"))

        val decoded = JsonInstant.decodeFromString<Settings>(migratedOnce)
        val regexes = decoded.assistants.single().regexes
        assertEquals(2, regexes.size)

        val userRule = regexes[0]
        assertEquals(setOf(RegexPlacement.USER_INPUT), userRule.placement)
        assertFalse(userRule.markdownOnly)
        assertFalse(userRule.promptOnly)
        assertTrue(userRule.replaceAll)

        val assistantVisual = regexes[1]
        assertEquals(setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.REASONING), assistantVisual.placement)
        assertTrue(assistantVisual.markdownOnly)
        assertFalse(assistantVisual.promptOnly)
        assertTrue(assistantVisual.replaceAll)
    }

    @Test
    fun `PreferenceStoreV7Migration upgrades live DataStore from version 6 to 7`() = runTest {
        val migration = PreferenceStoreV7Migration()
        val before = mutablePreferencesOf(
            SettingsStore.VERSION to 6,
            SettingsStore.ASSISTANTS to """[{"id":"11111111-1111-1111-1111-111111111111","regexes":[{"id":"22222222-2222-2222-2222-222222222222","findRegex":"a","replaceString":"b","affectingScope":["ASSISTANT"],"visualOnly":false}]}]""",
        )

        assertTrue(migration.shouldMigrate(before))
        val after = migration.migrate(before)
        assertFalse(migration.shouldMigrate(after))
        assertEquals(7, after[SettingsStore.VERSION])

        val assistantsJson = after[SettingsStore.ASSISTANTS]!!
        assertFalse(assistantsJson.contains("affectingScope"))
        assertFalse(assistantsJson.contains("visualOnly"))
        val decoded = JsonInstant.decodeFromString<List<Assistant>>(assistantsJson).single().regexes.single()
        assertEquals(setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.REASONING), decoded.placement)
        assertFalse(decoded.markdownOnly)
        assertFalse(decoded.promptOnly)
        assertTrue(decoded.replaceAll)
        assertTrue(decoded.legacyJavaReplacement)
    }

    @Test
    fun `legacy bare pattern starting with slash is wrapped so it is not misparsed as slash flags`() {
        val rawSettings = """
            {
              "assistants": [
                {
                  "id": "11111111-1111-1111-1111-111111111111",
                  "name": "Slash Legacy",
                  "regexes": [
                    {
                      "id": "22222222-2222-2222-2222-222222222222",
                      "findRegex": "/api/users",
                      "replaceString": "/v2/users",
                      "affectingScope": ["USER"],
                      "visualOnly": false
                    },
                    {
                      "id": "33333333-3333-3333-3333-333333333333",
                      "findRegex": "/cmd/",
                      "replaceString": "[CMD]",
                      "affectingScope": ["USER"],
                      "visualOnly": false
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val migratedOnce = SettingsJsonMigrator.migrate(rawSettings)
        val migratedTwice = SettingsJsonMigrator.migrate(migratedOnce)
        assertEquals(migratedOnce, migratedTwice)

        val assistant = JsonInstant.decodeFromString<Settings>(migratedOnce).assistants.single()
        assertEquals("(?:/api/users)", assistant.regexes[0].findRegex)
        assertEquals("(?:/cmd/)", assistant.regexes[1].findRegex)
    }
}
