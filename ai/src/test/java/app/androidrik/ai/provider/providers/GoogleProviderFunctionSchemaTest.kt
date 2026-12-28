package app.androidrik.ai.provider.providers

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.util.googleFunctionSchema
import app.androidrik.ai.util.ensureArrayItems
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2484：Gemini 的 functionDeclarations 不接受 JSON Schema 的 `deprecated` 字段
 * （上游 3.4.1 的 `removeElements` 清单也还缺它）。这里从实际请求体验证该字段被递归剥掉。
 */
class GoogleProviderFunctionSchemaTest {

    private val provider = GoogleProvider(OkHttpClient())

    @Test
    fun schemaKeywordsDoNotRewriteExamplesDefaultsOrDefinitionNames() {
        val data = """{"deprecated":true,"format":"markdown","type":"array"}"""
        val input = Json.parseToJsonElement("""
            {
              "default":$data, "examples":[$data],
              "${'$'}defs":{"deprecated":{"type":"array","deprecated":true}},
              "definitions":{"format":{"type":"string","format":"date"}},
              "anyOf":[{"items":{"type":"array","deprecated":true}}],
              "properties":{"enum":{"type":"array","items":{"type":"string","deprecated":true}}},
              "required":["enum"]
            }
        """)
        val expected = Json.parseToJsonElement("""
            {
              "default":$data, "examples":[$data],
              "${'$'}defs":{"deprecated":{"type":"array","items":{"type":"string"}}},
              "definitions":{"format":{"type":"string"}},
              "anyOf":[{"items":{"type":"array","items":{"type":"string"}}}],
              "properties":{"enum":{"type":"array","items":{"type":"string"}}},
              "required":["enum"]
            }
        """)
        assertEquals(expected, input.googleFunctionSchema())
        assertEquals(expected, expected.googleFunctionSchema())
        val generic = input.ensureArrayItems().jsonObject
        assertEquals(input.jsonObject["default"], generic["default"])
        assertEquals(input.jsonObject["examples"], generic["examples"])
        assertTrue(generic["definitions"]!!.jsonObject["format"]!!.jsonObject.containsKey("format"))
    }


    private fun hasKey(element: JsonElement, key: String): Boolean = when (element) {
        is JsonObject -> element.containsKey(key) || element.values.any { hasKey(it, key) }
        is JsonArray -> element.any { hasKey(it, key) }
        else -> false
    }

    @Test
    fun `google function schema strips deprecated recursively`() {
        val method = GoogleProvider::class.java.getDeclaredMethod(
            "buildCompletionRequestBody",
            ProviderSetting.Google::class.java,
            List::class.java,
            TextGenerationParams::class.java
        )
        method.isAccessible = true
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("legacy", buildJsonObject {
                    put("type", "string")
                    put("deprecated", true)
                    put("description", "keep me")
                })
                put("nested", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("old", buildJsonObject {
                            put("type", "string")
                            put("deprecated", true)
                        })
                    })
                })
            })
        }
        val tool = Tool(
            name = "demo_tool",
            description = "demo",
            parameters = { InputSchema.Obj(properties = schema.getValue("properties").jsonObject) },
            execute = { emptyList() },
        )
        val params = TextGenerationParams(
            model = Model(modelId = "gemini-2.5-flash", abilities = listOf(ModelAbility.TOOL)),
            tools = listOf(tool),
        )
        val body = method.invoke(provider, ProviderSetting.Google(), emptyList<Any>(), params) as JsonObject

        val declarations = body.getValue("tools").jsonArray.single().jsonObject
            .getValue("functionDeclarations").jsonArray
        val declaration = declarations.single().jsonObject
        val parameters = declaration.getValue("parameters")
        assertTrue("function declaration parameters should still exist", parameters is JsonObject)
        assertFalse(
            "deprecated must be stripped from Gemini function schema: $parameters",
            hasKey(parameters, "deprecated"),
        )
        assertTrue(
            "non-schema keys must be kept: $parameters",
            hasKey(parameters, "description"),
        )
    }

    @Test
    fun keywordNamedArgumentsSurviveInNestedObjects() {
        val schema = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"properties":{"deprecated":{"type":"boolean","deprecated":true},
                "items":{"type":"array","items":{"type":"object","properties":{"format":{"type":"string"}}}}},
                "required":["deprecated"]}"""
        )
        val result = schema.googleFunctionSchema().jsonObject
        val props = result.getValue("properties").jsonObject
        assertFalse("deprecated" in props.getValue("deprecated").jsonObject)
        assertTrue(hasKey(props.getValue("items"), "format"))
        assertTrue(result.getValue("required").jsonArray.single().toString() == "\"deprecated\"")
    }
}
