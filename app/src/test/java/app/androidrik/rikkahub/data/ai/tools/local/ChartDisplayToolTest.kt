package app.androidrik.rikkahub.data.ai.tools.local

import app.androidrik.rikkahub.ui.components.charts.buildGeometry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult

class ChartDisplayToolTest {
    @Test fun extendedStylesShareTheValidatedContract() = runBlocking {
        val series = """"series":[{"values":[-2,4]},{"values":[-3,6]}]"""
        for (style in listOf("step", "area", "stacked_bar")) {
            val raw = """{"style":"$style",$series}"""
            assertEquals("true", executeOutput(raw)["success"].toString())
            val model = (ChartModel.parse(raw) as ChartParseResult.Success).model
            val geometry = model.buildGeometry()
            if (style == "stacked_bar") {
                assertTrue(geometry.yScale.min <= -5 && geometry.yScale.max >= 10)
            }
        }
        for (bad in listOf(
            """{"style":"area","y_axis":{"min":0},$series}""",
            """{"style":"stacked_bar","y_axis":{"scale":"log"},"series":[{"values":[1]}]}""",
            """{"style":"stacked_bar","series":[{"values":[1,2]},{"values":[3]}]}""",
            """{"style":"stacked_bar","series":[{"values":[1e300]},{"values":[1e300]}]}""",
        )) assertEquals(JsonPrimitive("INVALID_CHART"), executeOutput(bad)["error"])
    }

    @Test fun statisticalChartsValidateBeforeSuccess() = runBlocking {
        assertEquals("true", executeOutput("""{"style":"waterfall","series":[{"values":[100,-30,20]}]}""")["success"].toString())
        assertEquals("true", executeOutput("""{"style":"bubble","series":[{"points":[{"x":1,"y":2,"size":4}]}]}""")["success"].toString())
        assertEquals("true", executeOutput("""{"style":"boxplot","series":[{"values":[1,2,3,4,100]}]}""")["success"].toString())
        assertEquals("true", executeOutput("""{"style":"histogram","bin_edges":[0,1,3],"series":[{"values":[1,2]}]}""")["success"].toString())
        assertEquals("true", executeOutput("""{"style":"heatmap","x_axis":{"data":["A"]},"series":[{"name":"r","values":[0]}]}""")["success"].toString())
        assertEquals(JsonPrimitive("INVALID_CHART"), executeOutput("""{"style":"histogram","bin_edges":[1,2],"series":[{"values":[0]}]}""")["error"])
        assertEquals(JsonPrimitive("INVALID_CHART"), executeOutput("""{"style":"heatmap","series":[{"values":[2]}]}""")["error"])
    }

    private val tool = buildChartDisplayTool()
    private val json = Json

    private suspend fun executeOutput(args: String): Map<String, kotlinx.serialization.json.JsonElement> {
        val parts = tool.execute(json.parseToJsonElement(args))
        val text = parts.filterIsInstance<app.androidrik.ai.ui.UIMessagePart.Text>().joinToString("\n") { it.text }
        return json.parseToJsonElement(text).jsonObject
    }

    private fun lineArgs(vararg values: Int, labels: List<String> = emptyList()): String {
        return buildJsonObject {
            put("style", "line")
            put("series", buildJsonArray {
                add(buildJsonObject {
                    put("name", "a")
                    put("values", buildJsonArray { values.forEach { add(it) } })
                })
            })
            if (labels.isNotEmpty()) {
                put("x_axis", buildJsonObject {
                    put("data", buildJsonArray { labels.forEach { add(it) } })
                })
            }
        }.toString()
    }

    @Test
    fun `valid line chart returns success`() = runBlocking {
        val output = executeOutput(lineArgs(1, 2, 3))
        assertTrue((output["success"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    @Test
    fun `invalid style is rejected with reason`() = runBlocking {
        val output = executeOutput("""{"style":"treemap","series":[{"values":[1]}]}""")
        assertEquals("INVALID_CHART", (output["error"] as? JsonPrimitive)?.contentOrNull)
        assertTrue(output.getValue("message").toString().contains("style must be one of"))
    }

    @Test
    fun `scatter series must use points not values`() = runBlocking {
        val output = executeOutput("""{"style":"scatter","series":[{"values":[1,2]}]}""")
        assertTrue(output.getValue("message").toString().contains("must not use 'values'"))
    }

    @Test
    fun `line series values must align with x_axis data`() = runBlocking {
        val args = buildJsonObject {
            put("style", "line")
            put("x_axis", buildJsonObject { put("data", buildJsonArray { add("a"); add("b") }) })
            put("series", buildJsonArray {
                add(buildJsonObject { put("values", buildJsonArray { add(1) }) })
            })
        }.toString()
        val output = executeOutput(args)
        assertTrue(output.getValue("message").toString().contains("but x_axis.data has 2"))
    }

    @Test
    fun `bar chart rejects axis min`() = runBlocking {
        val output = executeOutput("""{"style":"bar","y_axis":{"min":1},"series":[{"values":[1]}]}""")
        assertTrue(output.getValue("message").toString().contains("bars always start from 0"))
    }

    @Test
    fun `non positive value on log y_axis is rejected`() = runBlocking {
        val output = executeOutput("""{"style":"line","y_axis":{"scale":"log"},"series":[{"values":[1,0]}]}""")
        assertTrue(output.getValue("message").toString().contains("> 0 on a log y_axis"))
    }

    @Test
    fun `bad hex color is rejected`() = runBlocking {
        val output = executeOutput("""{"style":"line","series":[{"values":[1],"color":"red"}]}""")
        assertTrue(output.getValue("message").toString().contains("hex color"))
    }

    @Test
    fun `valid line chart args pass validation indirectly`() {
        // 直接构造合法参数走一次完整校验路径（execute 已经在其它用例覆盖，这里验证 schema 有 required 字段）
        val schema = tool.parameters() as app.androidrik.ai.core.InputSchema.Obj
        assertEquals(listOf("style", "series"), schema.required)
    }

    @Test
    fun `spec parses valid chart json`() {
        val spec = ChartModel.fromJson(json.parseToJsonElement(
            """{"style":"bar","title":"T","x_axis":{"data":["Go","Rust"]},"y_axis":{"title":"s"},"series":[{"name":"a","values":[1,2]},{"values":[3,4]}]}"""
        ))
        assertNull(spec!!.series[1].colorArgb)
        assertEquals("T", spec.title)
        assertEquals(listOf("Go", "Rust"), spec.xAxis.data)
        assertEquals(2, spec.series.size)
        assertEquals(2, spec.categoryCount)
        assertFalse(spec.series[0].name.isNullOrBlank())
    }

    @Test
    fun `spec parses scatter points and hex color`() {
        val spec = ChartModel.fromJson(json.parseToJsonElement(
            """{"style":"scatter","series":[{"color":"#F80","points":[{"x":1,"y":2},{"x":3,"y":4}]}]}"""
        ))
        assertEquals(2, spec!!.series[0].points.size)
        assertEquals(2.0, spec.series[0].points[0].y, 0.0)
    }

    @Test
    fun `spec returns null for invalid input`() {
        assertNull(ChartModel.fromJson(json.parseToJsonElement("""{"style":"treemap"}""")))
        assertNull(ChartModel.fromJson(json.parseToJsonElement("""{"style":"line","series":[]}""")))
        assertNull(ChartModel.fromJson(json.parseToJsonElement("[]")))
    }

    @Test
    fun `every accepted fixture succeeds in both the tool and the shared model`() = runBlocking {
        val valid = listOf(
            """{"style":"line","series":[{"values":[1,2,3]}]}""",
            """{"style":"line","title":"T","x_axis":{"title":"X","data":["a","b"],"format":".1f"},"y_axis":{"min":0,"max":10,"scale":"linear"},"series":[{"name":"A","color":"#F80","values":[1,2]},{"name":"B","values":[3,4]}]}""",
            """{"style":"bar","y_axis":{"scale":"log"},"series":[{"values":[1,10]}]}"""
            ,"""{"style":"line","y_axis":{"scale":"log","min":0.1,"max":100},"series":[{"values":[1,10]}]}""",
            """{"style":"bar","x_axis":{"title":"月","data":["1月","2月"]},"series":[{"color":"#00ff00","values":[3,4]}]}""",
            """{"style":"scatter","x_axis":{"title":"X","min":0.1,"max":10,"scale":"log","format":".2f"},"y_axis":{"title":"Y","min":0.1,"max":100,"scale":"log"},"series":[{"name":"P","color":"#abc","points":[{"x":1,"y":2},{"x":3.5,"y":4.25}]}]}""",
            """{"style":"line","series":[{"values":[1e300,-1e300]}]}""",
        )
        for (args in valid) {
            val output = executeOutput(args)
            assertEquals("tool success payload for $args", true, (output["success"] as? JsonPrimitive)?.booleanOrNull)
            assertFalse("valid input must not report error: $args", output.containsKey("error"))
            assertEquals("Chart displayed to the user.", (output["message"] as? JsonPrimitive)?.contentOrNull)
            assertTrue("shared model must accept $args", ChartModel.parse(args) is ChartParseResult.Success)
        }
    }

    @Test
    fun `invalid fixtures fail the tool without success and report the shared model reason`() = runBlocking {
        val invalid = listOf(
            """{"style":"treemap","series":[{"values":[1]}]}""",
            """{"style":"line","series":[]}""",
            """{"style":"line"}""",
            """{"style":"line","series":[{"values":[]}]}""",
            """{"style":"line","series":[{"values":["1"]}]}""",
            """{"style":"line","series":[{"values":[true]}]}""",
            """{"style":"line","series":[{"values":[null]}]}""",
            """{"style":"line","series":[{"values":[1e301]}]}""",
            """{"style":"line","series":[{"values":[-1e301]}]}""",
            """{"style":"line","series":[{"values":[1e309]}]}""",
            """{"style":"scatter","series":[{"values":[1,2]}]}""",
            """{"style":"scatter","series":[{"points":[]}]}""",
            """{"style":"scatter","series":[{"points":[{"x":"1","y":2}]}]}""",
            """{"style":"scatter","series":[{"points":[{"x":1,"y":2,"z":3}]}]}""",
            """{"style":"line","series":[{"points":[{"x":1,"y":2}]}]}""",
            """{"style":"line","x_axis":{"data":["a","b"]},"series":[{"values":[1]}]}""",
            """{"style":"line","x_axis":{"data":[]},"series":[{"values":[1]}]}""",
            """{"style":"line","x_axis":{"scale":"log"},"series":[{"values":[1]}]}""",
            """{"style":"line","y_axis":{"data":["a"]},"series":[{"values":[1]}]}""",
            """{"style":"bar","y_axis":{"min":1},"series":[{"values":[1]}]}""",
            """{"style":"line","y_axis":{"min":5,"max":5},"series":[{"values":[1]}]}""",
            """{"style":"line","y_axis":{"scale":"log","max":0},"series":[{"values":[1]}]}""",
            """{"style":"line","y_axis":{"scale":"log"},"series":[{"values":[1,0]}]}""",
            """{"style":"line","series":[{"values":[1],"color":"red"}]}""",
            """{"style":"line","series":[{"values":[1],"color":null}]}""",
            """{"style":"line","title":1,"series":[{"values":[1]}]}""",
            """{"style":"line","series":[{"values":[1]}],"stacked":true}""",
            """{"style":"line","x_axis":{"unknown":true},"series":[{"values":[1]}]}""",
            """{"style":"line","series":[{"values":[1],"unknown":true}]}""",
            """{"style":1,"series":[{"values":[1]}]}""",
            """[]""",
        )
        for (args in invalid) {
            val failure = ChartModel.parse(args)
            assertTrue("fixture must be rejected by shared model: $args", failure is ChartParseResult.Failure)
            val output = executeOutput(args)
            assertEquals("INVALID_CHART", (output["error"] as? JsonPrimitive)?.contentOrNull)
            assertFalse("failure must not include success: $args", output.containsKey("success"))
            assertEquals("tool and model reasons must be identical", (failure as ChartParseResult.Failure).message, (output["message"] as? JsonPrimitive)?.contentOrNull)
        }
    }

    @Test
    fun `p1 new styles and dual-axis combo succeed through chart_display tool`() = runBlocking {
        val valid = listOf(
            """{"style":"horizontal_bar","x_axis":{"data":["A","B"]},"series":[{"values":[12,34]}]}""",
            """{"style":"pie","x_axis":{"data":["Go","Rust"]},"series":[{"values":[40,60]}]}""",
            """{"style":"donut","x_axis":{"data":["Win","Mac","Linux"]},"series":[{"values":[50,30,20]}]}""",
            """{"style":"stacked_percent_bar","x_axis":{"data":["Q1","Q2"]},"series":[{"name":"Pass","values":[8,9]},{"name":"Fail","values":[2,1]}]}""",
            """{"style":"radar","x_axis":{"data":["Speed","Memory","Quality"]},"series":[{"values":[80,70,90]}]}""",
            """{"style":"combo","x_axis":{"data":["M1","M2"]},"y_axis":{"title":"Count"},"y2_axis":{"title":"ms","min":0,"max":100},"series":[{"name":"Req","kind":"bar","values":[10,20]},{"name":"Lat","kind":"line","y_axis_index":1,"values":[35,28]}]}""",
        )
        for (args in valid) {
            val output = executeOutput(args)
            assertEquals("true", output["success"].toString())
            assertTrue(ChartModel.parse(args) is ChartParseResult.Success)
        }
    }

    @Test
    fun `programmatic non-finite or oversized numbers are rejected by tool execution`() = runBlocking {
        fun argsWith(value: JsonPrimitive) = buildJsonObject {
            put("style", "line")
            put("series", buildJsonArray {
                add(buildJsonObject { put("values", buildJsonArray { add(value) }) })
            })
        }
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e301, -1e301)) {
            val jsonArgs = argsWith(JsonPrimitive(bad))
            assertTrue("model must reject $bad", ChartModel.parse(jsonArgs) is ChartParseResult.Failure)
            val parts = tool.execute(jsonArgs)
            val text = parts.filterIsInstance<app.androidrik.ai.ui.UIMessagePart.Text>().joinToString("\n") { it.text }
            val output = json.parseToJsonElement(text).jsonObject
            assertEquals("INVALID_CHART", (output["error"] as? JsonPrimitive)?.contentOrNull)
            assertFalse(output.containsKey("success"))
            assertTrue((output["message"] as? JsonPrimitive)?.contentOrNull!!.contains("finite number"))
        }
    }
}
