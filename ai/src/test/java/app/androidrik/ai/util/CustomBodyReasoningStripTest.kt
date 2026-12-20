package app.androidrik.ai.util

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.mergeCustomBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关闭思考时的自定义请求体剥离（Eta `AgentRuntimePolicy.stripThinkingOverrides` 移植）：
 * 只清理顶层和协议配置中的覆盖键，保留业务数据；只有 OFF 剥离，AUTO/显式档位原样。
 */
class CustomBodyReasoningStripTest {

    @Test
    fun `strip removes top level and option keys but preserves opaque objects and arrays`() {
        val value = buildJsonObject {
            put("temperature", JsonPrimitive(0.5))
            put("thinking", buildJsonObject { put("type", JsonPrimitive("enabled")) })
            put("Reasoning-Effort", JsonPrimitive("high"))
            put("nested", buildJsonObject {
                put("thinking_level", JsonPrimitive("high"))
                put("keep", JsonPrimitive(1))
                put("deeper", buildJsonObject {
                    put("enable-thinking", JsonPrimitive(true))
                    put("keep2", JsonPrimitive("ok"))
                })
            })
            put("arr", buildJsonArray {
                add(buildJsonObject {
                    put("thinking_budget", JsonPrimitive(1024))
                    put("x", JsonPrimitive(true))
                })
                add(JsonPrimitive("plain"))
            })
        }

        val stripped = listOf(
            CustomBody("reasoning_effort", JsonPrimitive("high")),
            CustomBody("  Thinking-Budget ", JsonPrimitive(2048)),
            CustomBody("options", value),
            CustomBody("reasoning_max_tokens", JsonPrimitive(4096)),
        ).stripReasoningOverrides()

        assertEquals(listOf("options"), stripped.map { it.key })
        val out = stripped.single().value.jsonObject
        assertEquals(JsonPrimitive(0.5), out["temperature"])
        assertNull(out["thinking"])
        assertNull(out["Reasoning-Effort"])
        assertEquals(value["nested"], out["nested"])
        assertEquals(value["arr"], out["arr"])
    }

    @Test
    fun `off preserves strict output schema tool parameters and message data after merging`() {
        val schema = Json.parseToJsonElement("""
            {
              "type":"object",
              "properties":{"reasoning":{"type":"string"},"thinking":{"type":"boolean"}},
              "required":["reasoning","thinking"],"additionalProperties":false
            }
        """)
        val data = buildJsonObject {
            put("response_format", Json.parseToJsonElement("""
                {"type":"json_schema","json_schema":{"name":"answer","strict":true,"schema":$schema}}
            """))
            put("text", Json.parseToJsonElement("""{"format":{"type":"json_schema","schema":$schema}}"""))
            put("tools", Json.parseToJsonElement("""[{"type":"function","function":{"parameters":$schema}}]"""))
            put("messages", Json.parseToJsonElement("""[{"role":"assistant","reasoning":"prior text"}]"""))
            put("metadata", Json.parseToJsonElement("""{"thinking":"tag","options":{"reasoning":"label"}}"""))
            put("payload", Json.parseToJsonElement("""{"reasoning":"answer"}"""))
        }
        val params = TextGenerationParams(
            model = Model(modelId = "test-model"),
            reasoningLevel = ReasoningLevel.OFF,
            customBody = data.map { (key, value) -> CustomBody(key, value) } +
                CustomBody("enable_thinking", JsonPrimitive(true)),
        )
        val defaults = buildJsonObject { put("enable_thinking", false) }
        val sent = defaults.mergeCustomBody(params.effectiveCustomBody)

        assertEquals(JsonObject(defaults + data), sent)
    }

    @Test
    fun `known nested configuration cannot override disabled reasoning or lose sibling schemas`() {
        val defaults = Json.parseToJsonElement("""
            {"generationConfig":{"thinkingConfig":{"thinkingBudget":0}}}
        """).jsonObject
        val custom = Json.parseToJsonElement("""
            {
              "extra_body":{"chat_template_kwargs":{"enable-thinking":true,"other":1}},
              "generation_config":{"thinking_level":"high","thinking_summaries":"auto","temperature":0.5},
              "generationConfig":{
                "thinkingConfig":{"thinkingBudget":2048},
                "responseSchema":{"properties":{"thinking":{"type":"boolean"}}}
              }
            }
        """).jsonObject
        val bodies = custom.map { (key, value) -> CustomBody(key, value) }
        val sent = defaults.mergeCustomBody(bodies.stripReasoningOverrides())

        assertEquals(Json.parseToJsonElement("""{"chat_template_kwargs":{"other":1}}"""), sent["extra_body"])
        assertEquals(Json.parseToJsonElement("""{"temperature":0.5}"""), sent["generation_config"])
        val config = sent.getValue("generationConfig").jsonObject
        assertEquals(defaults.getValue("generationConfig").jsonObject["thinkingConfig"], config["thinkingConfig"])
        assertEquals(custom.getValue("generationConfig").jsonObject["responseSchema"], config["responseSchema"])
    }

    @Test
    fun `strip is safe for deeply nested custom body and honors depth cap`() {
        var leaf = buildJsonObject {
            put("thinking", JsonPrimitive(true))
            put("keep", JsonPrimitive(1))
        }
        repeat(40) { leaf = buildJsonObject { put("options", leaf) } }
        val root = buildJsonObject {
            put("thinking", JsonPrimitive(true))
            put("options", leaf)
        }

        val stripped = listOf(CustomBody("options", root)).stripReasoningOverrides().single()
        val out = stripped.value.jsonObject
        assertNull(out["thinking"])
        var current: JsonObject = out["options"]!!.jsonObject
        repeat(40) { current = current["options"]!!.jsonObject }
        assertTrue("thinking key beyond depth cap is preserved untouched", current.containsKey("thinking"))
        assertEquals(JsonPrimitive(1), current["keep"])
    }

    @Test
    fun `strip keeps non-thinking custom bodies unchanged`() {
        val bodies = listOf(
            CustomBody("temperature", JsonPrimitive(0.3)),
            CustomBody("top_k", JsonPrimitive(40)),
            CustomBody("nested", buildJsonObject { put("foo", JsonPrimitive("bar")) }),
        )

        assertEquals(bodies, bodies.stripReasoningOverrides())
    }

    @Test
    fun `effective custom body strips only when reasoning is off`() {
        val model = Model(modelId = "test-model")
        val body = listOf(
            CustomBody("thinking_budget", JsonPrimitive(1024)),
            CustomBody("temperature", JsonPrimitive(0.3)),
            CustomBody("extra", buildJsonObject {
                put("reasoning_effort", JsonPrimitive("high"))
                put("keep", JsonPrimitive(1))
            }),
        )

        val off = TextGenerationParams(model = model, reasoningLevel = ReasoningLevel.OFF, customBody = body)
        assertEquals(listOf("temperature", "extra"), off.effectiveCustomBody.map { it.key })
        val extra = off.effectiveCustomBody.last().value.jsonObject
        assertNull(extra["reasoning_effort"])
        assertNotNull(extra["keep"])

        // AUTO 也是开启态：不剥离，用户可用自定义体调具体参数
        val auto = TextGenerationParams(model = model, reasoningLevel = ReasoningLevel.AUTO, customBody = body)
        assertEquals(body, auto.effectiveCustomBody)
        val high = TextGenerationParams(model = model, reasoningLevel = ReasoningLevel.HIGH, customBody = body)
        assertEquals(body, high.effectiveCustomBody)
    }
}
