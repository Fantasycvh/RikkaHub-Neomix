package app.androidrik.ai.util

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.common.http.CustomBody
import kotlinx.serialization.json.JsonArray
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
 * 顶层/嵌套对象/数组内的思考覆盖键都清掉，非思考键保留；只有 OFF 剥离，AUTO/显式档位原样。
 */
class CustomBodyReasoningStripTest {

    @Test
    fun `strip removes top level keys and nested object and array keys`() {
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
        val nested = out["nested"]!!.jsonObject
        assertNull(nested["thinking_level"])
        assertEquals(JsonPrimitive(1), nested["keep"])
        val deeper = nested["deeper"]!!.jsonObject
        assertNull(deeper["enable-thinking"])
        assertEquals(JsonPrimitive("ok"), deeper["keep2"])
        val arr = out["arr"] as JsonArray
        val first = arr[0].jsonObject
        assertNull(first["thinking_budget"])
        assertEquals(JsonPrimitive(true), first["x"])
        assertEquals(JsonPrimitive("plain"), arr[1])
    }

    @Test
    fun `strip is safe for deeply nested custom body and honors depth cap`() {
        var leaf = buildJsonObject {
            put("thinking", JsonPrimitive(true))
            put("keep", JsonPrimitive(1))
        }
        repeat(40) { leaf = buildJsonObject { put("child", leaf) } }
        val root = buildJsonObject {
            put("thinking", JsonPrimitive(true))
            put("deep", leaf)
        }

        val stripped = listOf(CustomBody("deep-root", root)).stripReasoningOverrides().single()
        val out = stripped.value.jsonObject
        assertNull(out["thinking"])
        var current: JsonObject = out["deep"]!!.jsonObject
        repeat(40) { current = current["child"]!!.jsonObject }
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
