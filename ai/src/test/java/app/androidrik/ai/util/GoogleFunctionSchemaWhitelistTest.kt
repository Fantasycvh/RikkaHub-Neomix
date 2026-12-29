package app.androidrik.ai.util

import app.androidrik.ai.util.json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 上游 `559c1dafc` 白名单语义回归（#2484 根因）：未知/新 JSON Schema 关键字不再漏进 Gemini 请求，
 * 且数组缺 `items` 的本仓既有补齐保持有效。
 */
class GoogleFunctionSchemaWhitelistTest {

    @Test
    fun `unsupported keywords are removed from nested schemas`() = assertSchema(
        input = """
            {
              "type": "object",
              "properties": {
                "url": {"type": "string", "description": "Page URL", "deprecated": true, "format": "uri"},
                "filter": {
                  "type": "object",
                  "propertyNames": {"type": "string"},
                  "properties": {"live": {"type": "boolean", "deprecated": true}}
                },
                "tags": {"type": "array", "maxItems": 5, "items": {"type": "string", "x-custom": 1}},
                "limit": {"anyOf": [{"type": "integer", "minimum": 1, "exclusiveMaximum": 9}, {"type": "null"}]}
              },
              "required": ["url"]
            }
        """,
        expected = """
            {
              "type": "object",
              "properties": {
                "url": {"type": "string", "description": "Page URL"},
                "filter": {
                  "type": "object",
                  "properties": {"live": {"type": "boolean"}}
                },
                "tags": {"type": "array", "maxItems": 5, "items": {"type": "string"}},
                "limit": {"anyOf": [{"type": "integer", "minimum": 1}, {"type": "null"}]}
              },
              "required": ["url"]
            }
        """,
    )

    @Test
    fun `parameters named like keywords and default values are kept`() = assertSchema(
        input = """
            {
              "type": "object",
              "properties": {
                "deprecated": {"type": "boolean", "deprecated": true},
                "format": {"type": "string", "enum": ["text", "json"]},
                "options": {"type": "object", "default": {"deprecated": true, "format": "text"}}
              },
              "required": ["deprecated", "format"]
            }
        """,
        expected = """
            {
              "type": "object",
              "properties": {
                "deprecated": {"type": "boolean"},
                "format": {"type": "string"},
                "options": {"type": "object", "default": {"deprecated": true, "format": "text"}}
              },
              "required": ["deprecated", "format"]
            }
        """,
    )

    @Test
    fun `oneOf ref and defs are dropped while bare array items are filled`() {
        val input = json.parseToJsonElement(
            """
            {
              "type": "object",
              "${'$'}defs": {"Thing": {"type": "string"}},
              "properties": {
                "choice": {"oneOf": [{"type": "string"}], "${'$'}ref": "#/${'$'}defs/Thing"},
                "tags": {"type": "array"}
              }
            }
            """.trimIndent(),
        )
        val expected = json.parseToJsonElement(
            """
            {
              "type": "object",
              "properties": {
                "choice": {},
                "tags": {"type": "array", "items": {"type": "string"}}
              }
            }
            """.trimIndent(),
        )
        assertEquals(expected, input.googleFunctionSchema())
        assertEquals(expected, input.googleFunctionSchema().googleFunctionSchema())
        assertEquals(expected.jsonObject["type"], input.googleFunctionSchema().jsonObject["type"])
    }

    private fun assertSchema(input: String, expected: String) =
        assertEquals(json.parseToJsonElement(expected), json.parseToJsonElement(input).googleFunctionSchema())
}
