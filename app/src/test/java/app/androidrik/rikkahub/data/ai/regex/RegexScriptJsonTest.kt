package app.androidrik.rikkahub.data.ai.regex

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class RegexScriptJsonTest {

    @Test
    fun `parses camelCase and snake_case ST JSON with placement codes and flags`() {
        val json = Json.parseToJsonElement(
            """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "scriptName": "Strip Think",
              "findRegex": "/<think>[\\s\\S]*?<\\/think>/gi",
              "replaceString": "",
              "trimStrings": ["<think>", "</think>"],
              "placement": [0, 1, 2, 4, 5, 6],
              "disabled": false,
              "markdownOnly": true,
              "promptOnly": false,
              "runOnEdit": true,
              "substituteRegex": 2,
              "minDepth": 1,
              "maxDepth": "5"
            }
            """.trimIndent()
        ).jsonObject

        val parsed = RegexScriptJson.parse(json)
        assertTrue(parsed.warnings.isEmpty())
        assertFalse(parsed.inert)
        assertEquals("Strip Think", parsed.script.name)
        assertTrue(parsed.script.enabled)
        assertTrue(parsed.script.replaceAll)
        assertTrue(parsed.script.markdownOnly)
        assertFalse(parsed.script.promptOnly)
        assertTrue(parsed.script.runOnEdit)
        assertEquals(RegexSubstitute.ESCAPED, parsed.script.substituteRegex)
        assertEquals(1, parsed.script.minDepth)
        assertEquals(5, parsed.script.maxDepth)
        assertEquals(listOf("<think>", "</think>"), parsed.script.trimStrings)
        // 旧整数 0 / 4 被忽略，其余 1,2,5,6 保留
        assertEquals(
            setOf(
                RegexPlacement.USER_INPUT,
                RegexPlacement.AI_OUTPUT,
                RegexPlacement.WORLD_INFO,
                RegexPlacement.REASONING,
            ),
            parsed.script.placement,
        )

        val snakeJson = Json.parseToJsonElement(
            """
            {
              "script_name": "Slash Inert",
              "find_regex": "/cmd/",
              "replace_string": "ok",
              "trim_strings": ["a"],
              "placement": [3],
              "enabled": false,
              "only_format_display": false,
              "only_format_prompt": true,
              "run_on_edit": false,
              "substitute_regex": 1,
              "min_depth": null,
              "max_depth": ""
            }
            """.trimIndent()
        ).jsonObject
        val snakeParsed = RegexScriptJson.parse(snakeJson)
        assertTrue(snakeParsed.inert)
        assertFalse(snakeParsed.script.enabled)
        assertFalse(snakeParsed.script.replaceAll)
        assertTrue(snakeParsed.script.promptOnly)
        assertEquals(RegexSubstitute.RAW, snakeParsed.script.substituteRegex)
        assertNull(snakeParsed.script.minDepth)
        assertNull(snakeParsed.script.maxDepth)
    }

    @Test
    fun `unknown placement emits warning and stays empty instead of expanding to all scopes`() {
        val json = Json.parseToJsonElement(
            """
            {
              "scriptName": "Bad Scope",
              "findRegex": "/a/g",
              "replaceString": "b",
              "placement": [99]
            }
            """.trimIndent()
        ).jsonObject

        val parsed = RegexScriptJson.parse(json)
        assertTrue(parsed.script.placement.isEmpty())
        assertEquals(1, parsed.warnings.size)
    }

    @Test
    fun `round-trip serialize and parse preserves replaceAll and slash escaping`() {
        val bareGlobal = TavernRegexScript(
            id = Uuid.parse("22222222-2222-2222-2222-222222222222"),
            name = "URL clean",
            enabled = true,
            findRegex = "http://example\\.com",
            replaceString = "https://example.com",
            trimStrings = listOf("http://"),
            placement = setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.WORLD_INFO),
            markdownOnly = false,
            promptOnly = true,
            substituteRegex = RegexSubstitute.RAW,
            runOnEdit = true,
            minDepth = 0,
            maxDepth = 10,
            replaceAll = true,
        )
        val encoded = RegexScriptJson.serialize(bareGlobal)
        assertEquals("""/http:\/\/example\.com/g""", (encoded["findRegex"] as JsonPrimitive).content)
        val roundTripped = RegexScriptJson.parse(encoded).script
        assertEquals(bareGlobal.copy(findRegex = """/http:\/\/example\.com/g"""), roundTripped)

        // 原始带 flags 且 replaceAll = false，往返后应剥离 g 并保留 i
        val noGlobal = bareGlobal.copy(findRegex = "/foo/gi", replaceAll = false)
        val encodedNoG = RegexScriptJson.serialize(noGlobal)
        assertEquals("/foo/i", (encodedNoG["findRegex"] as JsonPrimitive).content)
        assertFalse(RegexScriptJson.parse(encodedNoG).script.replaceAll)
    }

    @Test
    fun `parseList skips non-object items and dedupKey distinguishes rules accurately`() {
        val arr = Json.parseToJsonElement(
            """
            [
              "not-an-object",
              123,
              {"scriptName": "A", "findRegex": "/a/g", "replaceString": "b", "placement": [1, 2]}
            ]
            """.trimIndent()
        ).jsonArray
        val list = RegexScriptJson.parseList(arr)
        assertEquals(1, list.size)
        assertEquals("A", list[0].script.name)

        val k1 = RegexScriptJson.dedupKey(list[0].script)
        val k2 = RegexScriptJson.dedupKey(list[0].script.copy(id = Uuid.random(), placement = setOf(RegexPlacement.AI_OUTPUT, RegexPlacement.USER_INPUT)))
        val k3 = RegexScriptJson.dedupKey(list[0].script.copy(placement = setOf(RegexPlacement.USER_INPUT)))
        assertEquals(k1, k2)
        assertNotEquals(k1, k3)
    }
}
