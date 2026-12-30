package app.androidrik.rikkahub.data.charts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C0：共享契约的纯 JVM 边界测试，不依赖 Compose / Android。 */
class ChartModelTest {
    @Test
    fun rejectsOneSidedBoundsOutsideData() {
        rejected("""{"style":"line","y_axis":{"scale":"log","max":5e-324},"series":[{"values":[5e-324]}]}""", "y_axis.max")
        rejected("""{"style":"line","y_axis":{"max":5},"series":[{"values":[10,11]}]}""", "y_axis.max")
        rejected("""{"style":"scatter","x_axis":{"scale":"log","min":9},"series":[{"points":[{"x":1,"y":2}]}]}""", "x_axis.min")
        parsed("""{"style":"line","y_axis":{"max":5},"series":[{"values":[5,11]}]}""")
    }

    private fun parsed(raw: String): ChartModel {
        val result = ChartModel.parse(raw)
        assertTrue("expected valid chart, got $result for $raw", result is ChartParseResult.Success)
        return (result as ChartParseResult.Success).model
    }

    private fun rejected(raw: String, expectedReasonPart: String? = null): String {
        val result = ChartModel.parse(raw)
        assertTrue("expected failure, got $result for $raw", result is ChartParseResult.Failure)
        val message = (result as ChartParseResult.Failure).message
        assertTrue("reason should not be blank", message.isNotBlank())
        if (expectedReasonPart != null) assertTrue("expected [$expectedReasonPart] in [$message]", message.contains(expectedReasonPart))
        return message
    }

    private fun rejectedElement(element: JsonElement, expectedReasonPart: String? = null): String {
        val result = ChartModel.parse(element)
        assertTrue("expected failure, got $result", result is ChartParseResult.Failure)
        val message = (result as ChartParseResult.Failure).message
        if (expectedReasonPart != null) assertTrue("expected [$expectedReasonPart] in [$message]", message.contains(expectedReasonPart))
        return message
    }

    @Test
    fun `valid line chart normalizes defaults titles colors and categories`() {
        val model = parsed(
            """{
                "style":"line","title":"  月度趋势  ",
                "x_axis":{"title":" 月份 ","data":["1月","2月","3月"],"format":"  "},
                "y_axis":{"title":" 收入 ","min":-5,"max":50,"scale":"linear","format":",.1f"},
                "series":[
                    {"name":"  实际  ","color":"#F80","values":[1,2.5,-3]},
                    {"name":"   ","values":[3,4,5]}
                ]
            }"""
        )
        assertEquals(ChartStyle.Line, model.style)
        assertEquals("  月度趋势  ", model.title)
        assertEquals(" 月份 ", model.xAxis.title)
        assertEquals(listOf("1月","2月","3月"), model.xAxis.data)
        assertNull(model.xAxis.format)
        assertEquals(ChartScaleType.Linear, model.xAxis.scale)
        assertEquals(" 收入 ", model.yAxis.title)
        assertEquals(-5.0, model.yAxis.min!!, 0.0)
        assertEquals(50.0, model.yAxis.max!!, 0.0)
        assertEquals(",.1f", model.yAxis.format)
        assertEquals("  实际  ", model.series[0].name)
        assertEquals(0xFFFF8800L, model.series[0].colorArgb)
        assertEquals(listOf(1.0, 2.5, -3.0), model.series[0].values)
        assertTrue(model.series[0].points.isEmpty())
        assertNull(model.series[1].name)
        assertNull(model.series[1].colorArgb)
        assertEquals(0xFFFF8800L, model.seriesColorArgb(0))
        assertEquals(CHART_DEFAULT_PALETTE_ARGB[1], model.seriesColorArgb(1))
        assertEquals(CHART_DEFAULT_PALETTE_ARGB[1], model.seriesColorArgb(1))
        assertEquals(3, model.categoryCount)
        assertEquals("2月", model.categoryLabel(1))
        assertEquals(1, ChartModel.CONTRACT_VERSION)
        assertEquals(
            listOf(
                "line", "bar", "scatter", "area", "step", "stacked_bar",
                "horizontal_bar", "pie", "donut", "stacked_percent_bar", "radar", "combo", "heatmap", "histogram", "waterfall", "bubble", "boxplot",
            ),
            ChartModel.supportedStyles,
        )
        assertEquals(listOf("linear", "log"), ChartModel.supportedAxisScales)
    }

    @Test
    fun `valid bar and scatter shapes normalize and implicit labels fall back to positions`() {
        val bar = parsed("""{"style":"bar","series":[{"values":[1,2]},{"values":[3,4]}],"x_axis":{"data":["A","B"]}}""")
        assertEquals(ChartStyle.Bar, bar.style)
        assertNull(bar.title)
        assertEquals(ChartAxis(), bar.xAxis.copy(data=emptyList()))
        assertEquals(2, bar.categoryCount)
        assertEquals("A", bar.categoryLabel(0))
        val implicit = parsed("""{"style":"bar","series":[{"values":[1,2]}]}""")
        assertEquals(2, implicit.categoryCount)
        assertEquals("1", implicit.categoryLabel(0))
        assertEquals("2", implicit.categoryLabel(1))

        val scatter = parsed(
            """{"style":"scatter","x_axis":{"title":"温度","scale":"log","min":0.5,"max":80,"format":".1f"},"y_axis":{"scale":"log","min":1,"max":1000},"series":[{"name":"A","color":"#ff8800","points":[{"x":1,"y":2},{"x":3.5,"y":4.25}]}]}"""
        )
        assertEquals(ChartStyle.Scatter, scatter.style)
        assertEquals(ChartScaleType.Log, scatter.xAxis.scale)
        assertEquals(0.5, scatter.xAxis.min!!, 0.0)
        assertEquals(80.0, scatter.xAxis.max!!, 0.0)
        assertEquals(".1f", scatter.xAxis.format)
        assertEquals("温度", scatter.xAxis.title)
        assertEquals(ChartScaleType.Log, scatter.yAxis.scale)
        assertEquals(listOf(ChartPoint(1.0, 2.0), ChartPoint(3.5, 4.25)), scatter.series.single().points)
        assertTrue(scatter.series.single().values.isEmpty())
        assertEquals(0xFFFF8800L, scatter.series.single().colorArgb)
        // 散点的 x_axis.data 是数值轴，不产生类目。
        assertEquals(0, scatter.categoryCount)
    }

    @Test
    fun `colors accept only short or full hex and remain opaque`() {
        fun color(raw: String): Long? = (ChartModel.parse("""{"style":"line","series":[{"color":"$raw","values":[1]}]}""") as? ChartParseResult.Success)?.model?.series?.single()?.colorArgb
        assertEquals(0xFFFF8800L, color("#F80"))
        assertEquals(0xFFff8800L, color("#ff8800"))
        assertEquals(0xFF000000L, color("#000000"))
        assertEquals(0xFFFFFFFFL, color("#fff"))
        assertNull(color("#FF"))
        listOf("#F80").forEach { assertNotNull(color(it)) }
        for (bad in listOf("#GGG", "F80", "#FF88001", "#FF88001A", " #F80", "#F80 ", "", "red")) {
            assertNull("color $bad should be rejected", color(bad))
        }
    }

    @Test
    fun `series count and point count boundaries are inclusive`() {
        val maxValues = (0 until ChartModel.MAX_SERIES).joinToString(",") { s -> "{\"name\":\"s$s\",\"values\":[" + (0 until ChartModel.MAX_SERIES_POINTS).joinToString(",") { it.toString() } + "]}" }
        val atLimit = parsed("""{"style":"line","series":[$maxValues]}""")
        assertEquals(12, atLimit.series.size)
        assertEquals(2000, atLimit.series.first().values.size)
        assertEquals(1999.0, atLimit.series.first().values.last(), 0.0)

        val thirteen = (0 until 13).joinToString(",") { "{\"values\":[1]}" }
        rejected("""{"style":"line","series":[$thirteen]}""", "at most 12")
        val oneTooMany = (0..ChartModel.MAX_SERIES_POINTS).joinToString(",") { it.toString() }
        rejected("""{"style":"bar","series":[{"values":[$oneTooMany]}]}""", "at most 2000")

        val maxPoints = (0 until ChartModel.MAX_SERIES_POINTS).joinToString(",") { "{\"x\":$it,\"y\":1}" }
        val scatter = parsed("""{"style":"scatter","series":[{"points":[$maxPoints]}]}""")
        assertEquals(2000, scatter.series.single().points.size)
        rejected("""{"style":"scatter","series":[{"points":[$maxPoints,{"x":2000,"y":1}]}]}""", "at most 2000")
    }

    @Test
    fun `shapes require non-empty arrays and exact style-specific member`() {
        rejected("""{"style":"line","series":[]}""", "non-empty")
        rejected("""{"style":"line"}""", "series must be")
        rejected("""{"style":"line","series":[null]}""", "must be an object")
        rejected("""{"style":"line","series":[{"values":[]}]}""", "at least one value")
        rejected("""{"style":"line","series":[{}]}""", "values is required")
        rejected("""{"style":"scatter","series":[{"points":[]}]}""", "at least one point")
        rejected("""{"style":"scatter","series":[{}]}""", "points is required")
        rejected("""{"style":"line","series":[{"values":[1],"points":[{"x":1,"y":1}]}]}""", "must not use 'points'")
        rejected("""{"style":"bar","series":[{"values":[1],"points":[]}]}""", "must not use 'points'")
        rejected("""{"style":"scatter","series":[{"points":[{"x":1,"y":1}],"values":[1]}]}""", "must not use 'values'")
        rejected("""{"style":"line","series":[{"values":"1,2"}]}""", "values is required")
        rejected("""{"style":"scatter","series":[{"points":42}]}""", "points is required")
    }

    @Test
    fun `numbers must be JSON numbers within finite renderable magnitude`() {
        listOf("1", "1.5", "-0.0001", "1e300", "-1e300", "0").forEach { literal ->
            val m = parsed("""{"style":"line","series":[{"values":[$literal]}]}""")
            assertEquals(1, m.series.single().values.size)
        }
        for (bad in listOf("1e301", "-1e301", "1e309", "-1e309", "\"1\"", "\"1\"", "true", "false", "null", "[]", "{}")) {
            // 数值字符串即使看起来可转成数字也不能被接受。
            rejected("""{"style":"line","series":[{"values":[$bad]}]}""")
        }
        assertEquals(-1e300, parsed("""{"style":"scatter","series":[{"points":[{"x":-1e300,"y":1e300}]}]}""").series.single().points.single().x, 0.0)
        rejected("""{"style":"scatter","series":[{"points":[{"x":1,"y":1e301}]}]}""", "finite number")
        rejected("""{"style":"line","y_axis":{"min":"0"},"series":[{"values":[1]}]}""", "must be a number")
        rejected("""{"style":"line","y_axis":{"max":true},"series":[{"values":[1]}]}""", "must be a number")
        rejected("""{"style":"line","y_axis":{"min":null},"series":[{"values":[1]}]}""", "must be a number")
    }

    @Test
    fun `non-finite programmatic JSON numbers and malformed raw JSON fail`() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val value = buildJsonObject {
                put("style", "line")
                put("series", buildJsonArray { add(buildJsonObject { put("values", buildJsonArray { add(JsonPrimitive(bad)) }) }) })
            }
            rejectedElement(value, "finite number")
            val yAxis = buildJsonObject {
                put("style", "line")
                put("y_axis", buildJsonObject { put("min", JsonPrimitive(bad)) })
                put("series", buildJsonArray { add(buildJsonObject { put("values", buildJsonArray { add(1) }) }) })
            }
            rejectedElement(yAxis, "finite number")
        }
        val invalidRaw = listOf("", "   ", "not json", "{", "{\"style\":\"line\",\"series\":[{\"values\":[1,}", "{style:line}")
        for (raw in invalidRaw) {
            val failure = ChartModel.parse(raw)
            assertTrue("raw should fail: $raw", failure is ChartParseResult.Failure)
        }
        assertEquals("chart arguments must be valid JSON", (ChartModel.parse("{broken") as ChartParseResult.Failure).message)
        assertEquals("chart arguments must be valid JSON", (ChartModel.parse("") as ChartParseResult.Failure).message)
        rejectedElement(JsonArray(emptyList()), "must be a JSON object")
        rejectedElement(JsonPrimitive("line"), "must be a JSON object")
        rejectedElement(JsonNull, "must be a JSON object")
    }

    @Test
    fun `category labels are non-empty string arrays strictly aligned with every series`() {
        rejected("""{"style":"line","x_axis":{"data":[]},"series":[{"values":[1]}]}""", "at least one label")
        rejected("""{"style":"line","x_axis":{"data":"A,B"},"series":[{"values":[1]}]}""", "array of strings")
        rejected("""{"style":"line","x_axis":{"data":[1]},"series":[{"values":[1]}]}""", "array of strings")
        rejected("""{"style":"line","x_axis":{"data":[null]},"series":[{"values":[1]}]}""", "array of strings")
        rejected("""{"style":"line","x_axis":{"data":[true]},"series":[{"values":[1]}]}""", "array of strings")
        rejected("""{"style":"bar","x_axis":{"data":["A","B"]},"series":[{"values":[1]}]}""", "but x_axis.data has 2")
        rejected("""{"style":"line","x_axis":{"data":["A","B"]},"series":[{"values":[1,2]},{"values":[1]}]}""", "but x_axis.data has 2")
        rejected("""{"style":"line","y_axis":{"data":["A"]},"series":[{"values":[1]}]}""", "y_axis.data is not supported")
        rejected("""{"style":"line","y_axis":{"data":["A"]},"x_axis":{"data":["B"]},"series":[{"values":[1]}]}""", "y_axis.data is not supported")
        rejected("""{"style":"scatter","x_axis":{"data":["A"]},"series":[{"points":[{"x":1,"y":2}]}]}""", "x_axis.data is not supported for scatter")
        rejected("""{"style":"line","x_axis":{"data":null},"series":[{"values":[1]}]}""", "array of strings")
    }

    @Test
    fun `axis ranges reject invalid bounds while valid numeric scatter and line ranges normalize`() {
        rejected("""{"style":"line","y_axis":{"min":5,"max":5},"series":[{"values":[1]}]}""", "min must be less than")
        rejected("""{"style":"line","y_axis":{"min":8,"max":5},"series":[{"values":[1]}]}""", "min must be less than")
        rejected("""{"style":"line","y_axis":{"min":1e301},"series":[{"values":[1]}]}""", "finite number")
        rejected("""{"style":"scatter","x_axis":{"min":3,"max":2},"series":[{"points":[{"x":1,"y":2}]}]}""", "min must be less than")
        rejected("""{"style":"scatter","y_axis":{"min":-1e301},"series":[{"points":[{"x":1,"y":2}]}]}""", "finite number")
        rejected("""{"style":"bar","y_axis":{"min":0},"series":[{"values":[1]}]}""", "always start from 0")
        rejected("""{"style":"bar","x_axis":{"max":4},"series":[{"values":[1]}]}""", "X axis is categorical")
        // 不涉及范围的 bar/log 合法；仅 min 或仅 max 的 line 范围也合法。
        parsed("""{"style":"bar","y_axis":{"scale":"log"},"series":[{"values":[1,10]}]}""")
        parsed("""{"style":"line","y_axis":{"min":-100},"series":[{"values":[1]}]}""")
        val scatter = parsed("""{"style":"scatter","x_axis":{"min":1,"max":9},"y_axis":{"min":-2,"max":2},"series":[{"points":[{"x":2,"y":-1}]}]}""")
        assertEquals(9.0, scatter.xAxis.max!!, 0.0)
        assertEquals(-2.0, scatter.yAxis.min!!, 0.0)
    }

    @Test
    fun `categorical x and bar axes reject unsupported semantics`() {
        rejected("""{"style":"line","x_axis":{"min":0},"series":[{"values":[1]}]}""", "X axis is categorical")
        rejected("""{"style":"line","x_axis":{"max":10},"series":[{"values":[1]}]}""", "X axis is categorical")
        rejected("""{"style":"line","x_axis":{"scale":"log"},"series":[{"values":[1]}]}""", "X axis is categorical")
        rejected("""{"style":"bar","x_axis":{"scale":"log"},"series":[{"values":[1]}]}""", "X axis is categorical")
        rejected("""{"style":"bar","x_axis":{"min":0,"max":1},"series":[{"values":[1]}]}""", "X axis is categorical")
        rejected("""{"style":"bar","x_axis":{"scale":"log","min":0},"series":[{"values":[1]}]}""", "X axis is categorical")
        // 显式 linear 仍属受支持的类目轴配置。
        assertEquals(ChartScaleType.Linear, parsed("""{"style":"line","x_axis":{"scale":"linear"},"series":[{"values":[1]}]}""").xAxis.scale)
    }

    @Test
    fun `log axes require positive values and positive explicit bounds`() {
        rejected("""{"style":"line","y_axis":{"scale":"log"},"series":[{"values":[1,0]}]}""", "> 0 on a log y_axis")
        rejected("""{"style":"line","y_axis":{"scale":"log"},"series":[{"values":[-1]}]}""", "> 0 on a log y_axis")
        rejected("""{"style":"bar","y_axis":{"scale":"log"},"series":[{"values":[1,-2]}]}""", "> 0 on a log y_axis")
        rejected("""{"style":"scatter","y_axis":{"scale":"log"},"series":[{"points":[{"x":1,"y":0}]}]}""", "> 0 on a log y_axis")
        rejected("""{"style":"scatter","x_axis":{"scale":"log"},"series":[{"points":[{"x":0,"y":1}]}]}""", "> 0 on a log x_axis")
        rejected("""{"style":"scatter","x_axis":{"scale":"log"},"series":[{"points":[{"x":-1,"y":1}]}]}""", "> 0 on a log x_axis")
        rejected("""{"style":"line","y_axis":{"scale":"log","min":0},"series":[{"values":[1]}]}""", "min must be > 0 on a log scale")
        rejected("""{"style":"line","y_axis":{"scale":"log","min":-1},"series":[{"values":[1]}]}""", "min must be > 0 on a log scale")
        rejected("""{"style":"line","y_axis":{"scale":"log","max":0},"series":[{"values":[1]}]}""", "max must be > 0 on a log scale")
        rejected("""{"style":"line","y_axis":{"scale":"log","max":-5},"series":[{"values":[1]}]}""", "max must be > 0 on a log scale")
        rejected("""{"style":"scatter","x_axis":{"scale":"log","max":0},"series":[{"points":[{"x":1,"y":1}]}]}""", "max must be > 0 on a log scale")
        rejected("""{"style":"scatter","y_axis":{"scale":"log","min":0},"series":[{"points":[{"x":1,"y":1}]}]}""", "min must be > 0 on a log scale")
        rejected("""{"style":"line","y_axis":{"scale":"log","min":10,"max":1},"series":[{"values":[5]}]}""", "min must be less than")
        parsed("""{"style":"bar","y_axis":{"scale":"log"},"series":[{"values":[1,10]}]}""")
        parsed("""{"style":"line","y_axis":{"scale":"log","min":0.1,"max":100},"series":[{"values":[1,10]}]}""")
        parsed("""{"style":"scatter","x_axis":{"scale":"log","min":0.1,"max":100},"y_axis":{"scale":"log","min":0.01,"max":1000},"series":[{"points":[{"x":1,"y":10}]}]}""")
    }

    @Test
    fun `point objects require exactly numeric x and y`() {
        rejected("""{"style":"scatter","series":[{"points":[{"x":1}]}]}""", "must have numeric x and y")
        rejected("""{"style":"scatter","series":[{"points":[{"y":1}]}]}""", "must have numeric x and y")
        rejected("""{"style":"scatter","series":[{"points":[{"x":null,"y":1}]}]}""", "must have numeric x and y")
        rejected("""{"style":"scatter","series":[{"points":[{"x":"1","y":1}]}]}""", "must have numeric x and y")
        rejected("""{"style":"scatter","series":[{"points":[{"x":1,"y":true}]}]}""", "must have numeric x and y")
        rejected("""{"style":"scatter","series":[{"points":[{"x":1,"y":1e301}]}]}""", "finite number")
        rejected("""{"style":"scatter","series":[{"points":[[1,2]]}]}""", "must be an object")
        rejected("""{"style":"scatter","series":[{"points":[null]}]}""", "must be an object")
        rejected("""{"style":"line","series":[{"values":[{"x":1,"y":2}]}]}""", "must be a number")
        rejected("""{"style":"line","series":[{"values":[[1]]}]}""", "must be a number")
    }

    @Test
    fun `wrong types for declared string fields are rejected rather than coerced`() {
        rejected("""{"style":"LINE","series":[{"values":[1]}]}""", "style must be one of")
        rejected("""{"style":"treemap","series":[{"values":[1]}]}""", "style must be one of")
        rejected("""{"series":[{"values":[1]}]}""", "style must be one of")
        rejected("""{"style":1,"series":[{"values":[1]}]}""", "style must be one of")
        rejected("""{"style":"line","title":1,"series":[{"values":[1]}]}""", "title must be a string")
        rejected("""{"style":"line","title":null,"series":[{"values":[1]}]}""", "title must be a string")
        rejected("""{"style":"line","title":true,"series":[{"values":[1]}]}""", "title must be a string")
        rejected("""{"style":"line","series":[{"name":1,"values":[1]}]}""", "name must be a string")
        rejected("""{"style":"line","series":[{"name":null,"values":[1]}]}""", "name must be a string")
        rejected("""{"style":"line","series":[{"color":123,"values":[1]}]}""", "hex color")
        rejected("""{"style":"line","series":[{"color":null,"values":[1]}]}""", "hex color")
        rejected("""{"style":"line","series":[{"color":["#F80"],"values":[1]}]}""", "hex color")
        rejected("""{"style":"line","x_axis":[],"series":[{"values":[1]}]}""", "x_axis must be an object")
        rejected("""{"style":"line","x_axis":null,"series":[{"values":[1]}]}""", "x_axis must be an object")
        rejected("""{"style":"line","y_axis":"bad","series":[{"values":[1]}]}""", "y_axis must be an object")
        rejected("""{"style":"line","x_axis":{"title":1},"series":[{"values":[1]}]}""", "x_axis.title must be a string")
        rejected("""{"style":"line","y_axis":{"format":false},"series":[{"values":[1]}]}""", "y_axis.format must be a string")
        rejected("""{"style":"line","x_axis":{"scale":"LOG"},"series":[{"values":[1]}]}""", "x_axis.scale must be one of")
        rejected("""{"style":"line","y_axis":{"scale":"sqrt"},"series":[{"values":[1]}]}""", "y_axis.scale must be one of")
        rejected("""{"style":"line","y_axis":{"scale":null},"series":[{"values":[1]}]}""", "y_axis.scale must be one of")
        rejected("""{"style":"line","y_axis":{"scale":1},"series":[{"values":[1]}]}""", "y_axis.scale must be one of")
    }

    @Test
    fun `unknown semantic fields are rejected at every object level`() {
        assertTrue(rejected("""{"style":"line","stacked":true,"series":[{"values":[1]}]}""", "unsupported field").contains("stacked"))
        assertTrue(rejected("""{"style":"line","sclae":"x","series":[{"values":[1]}]}""", "unsupported field").contains("sclae"))
        rejected("""{"style":"line","x_axis":{"grid":false},"series":[{"values":[1]}]}""", "x_axis.grid")
        rejected("""{"style":"line","y_axis":{"step":true},"series":[{"values":[1]}]}""", "y_axis.step")
        rejected("""{"style":"line","series":[{"values":[1],"dash":"solid"}]}""", "series[0].dash")
        rejected("""{"style":"scatter","series":[{"points":[{"x":1,"y":2,"z":3}]}]}""", "series[0].points[0].z")
        rejected("""{"style":"line","series":[{"values":[1],"color":null,"alpha":0.5}]}""", "series[0].alpha")
        // 即使字段值看似可忽略或是 null，也绝不静默降级。
        rejected("""{"style":"line","animation":null,"series":[{"values":[1]}]}""", "unsupported field")
        rejected("""{"style":"line","y_axis":{"unknown":null},"series":[{"values":[1]}]}""", "y_axis.unknown")
    }

    @Test
    fun `legacy fromJson delegates to the single strict parser`() {
        val element = Json.parseToJsonElement("""{"style":"line","x_axis":{"data":["A"]},"series":[{"values":[1]}]}""")
        val model = ChartModel.fromJson(element)
        assertNotNull(model)
        assertEquals(ChartStyle.Line, model!!.style)
        assertNull(ChartModel.fromJson(Json.parseToJsonElement("""{"style":"treemap"}""")))
        assertNull(ChartModel.fromJson(JsonObject(emptyMap())))
        assertNull(ChartModel.fromJson(JsonArray(emptyList())))
        assertNull(ChartModel.fromJson(JsonNull))
    }

    @Test
    fun `p1 extended styles and dual-axis combo enforce strict boundaries and round-trip`() {
        val hbar = parsed("""{"style":"horizontal_bar","x_axis":{"data":["Go","Rust"]},"y_axis":{"title":"ms"},"series":[{"name":"P50","values":[12,34]}]}""")
        assertEquals(ChartStyle.HorizontalBar, hbar.style)
        rejected("""{"style":"horizontal_bar","y_axis":{"min":1},"series":[{"values":[1,2]}]}""", "horizontal_bar requires a linear y_axis")
        rejected("""{"style":"horizontal_bar","y_axis":{"scale":"log"},"series":[{"values":[1,2]}]}""", "horizontal_bar requires a linear y_axis")

        for (styleName in listOf("pie", "donut")) {
            val m = parsed("""{"style":"$styleName","x_axis":{"data":["A","B","C"]},"series":[{"name":"Share","values":[30,50,20]}]}""")
            assertEquals(ChartParseResult.Success(m), ChartModel.parse(m.asChartArguments()))
            rejected("""{"style":"$styleName","series":[{"values":[1]},{"values":[2]}]}""", "requires exactly 1 series")
            rejected("""{"style":"$styleName","series":[{"values":[0,0]}]}""", "total must be > 0")
            rejected("""{"style":"$styleName","series":[{"values":[5,-1]}]}""", "values must be >= 0")
            val overMax = List(ChartModel.MAX_PIE_SLICES + 1) { 1 }.joinToString(",")
            rejected("""{"style":"$styleName","series":[{"values":[$overMax]}]}""", "at most ${ChartModel.MAX_PIE_SLICES}")
            rejected("""{"style":"$styleName","y_axis":{"max":100},"series":[{"values":[50,50]}]}""", "linear y_axis")
        }

        val pct = parsed("""{"style":"stacked_percent_bar","x_axis":{"data":["Q1","Q2"]},"series":[{"name":"Cloud","values":[60,40]},{"name":"Local","values":[40,60]}]}""")
        assertEquals(ChartStyle.StackedPercentBar, pct.style)
        assertEquals(ChartParseResult.Success(pct), ChartModel.parse(pct.asChartArguments()))
        rejected("""{"style":"stacked_percent_bar","series":[{"values":[10,20]}]}""", "at least 2 series")
        rejected("""{"style":"stacked_percent_bar","series":[{"values":[0,10]},{"values":[0,20]}]}""", "category total at index 0 must be > 0")
        rejected("""{"style":"stacked_percent_bar","series":[{"values":[-1,10]},{"values":[10,20]}]}""", "values must be >= 0")

        val radar = parsed("""{"style":"radar","x_axis":{"data":["Speed","Cost","Code","Math"]},"y_axis":{"max":100},"series":[{"name":"A","values":[80,90,70,85]}]}""")
        assertEquals(ChartStyle.Radar, radar.style)
        assertEquals(100.0, radar.yAxis.max!!, 0.0)
        assertEquals(ChartParseResult.Success(radar), ChartModel.parse(radar.asChartArguments()))
        rejected("""{"style":"radar","x_axis":{"data":["A","B"]},"series":[{"values":[1,2]}]}""", "3..16 dimensions")
        rejected("""{"style":"radar","y_axis":{"min":10},"series":[{"values":[20,30,40]}]}""", "radar only supports optional positive y_axis.max")
        rejected("""{"style":"radar","y_axis":{"max":0},"series":[{"values":[20,30,40]}]}""", "y_axis.max must be > 0")
        rejected("""{"style":"radar","series":[{"values":[20,-1,40]}]}""", "values must be >= 0")
        val sevenSeries = List(ChartModel.MAX_RADAR_SERIES + 1) { """{"values":[1,2,3]}""" }.joinToString(",")
        rejected("""{"style":"radar","series":[$sevenSeries]}""", "at most ${ChartModel.MAX_RADAR_SERIES}")

        val combo = parsed(
            """{
                "style":"combo",
                "x_axis":{"data":["Jan","Feb","Mar"]},
                "y_axis":{"title":"Requests"},
                "y2_axis":{"title":"Latency ms","min":0,"max":120},
                "series":[
                    {"name":"Req","kind":"bar","values":[120,180,150]},
                    {"name":"P95","kind":"line","y_axis_index":1,"values":[42,68,51]}
                ]
            }"""
        )
        assertEquals(ChartStyle.Combo, combo.style)
        assertEquals("Latency ms", combo.y2Axis?.title)
        assertEquals(ChartSeriesKind.Bar, combo.series[0].kind)
        assertEquals(1, combo.series[1].yAxisIndex)
        assertEquals(ChartParseResult.Success(combo), ChartModel.parse(combo.asChartArguments()))

        // Combo implicit default kinds (first=bar, second=line) also pass round-trip.
        val implicitCombo = parsed("""{"style":"combo","x_axis":{"data":["A","B"]},"series":[{"values":[10,20]},{"values":[30,40]}]}""")
        assertEquals(ChartParseResult.Success(implicitCombo), ChartModel.parse(implicitCombo.asChartArguments()))

        rejected("""{"style":"combo","series":[{"kind":"bar","values":[1,2]},{"kind":"bar","values":[3,4]}]}""", "one bar series and one line series")
        rejected("""{"style":"combo","y2_axis":{"title":"ms"},"series":[{"kind":"bar","values":[1,2]},{"kind":"line","values":[3,4]}]}""", "requires at least one series with y_axis_index=1")
        rejected("""{"style":"combo","y2_axis":{"title":"ms"},"series":[{"kind":"bar","y_axis_index":1,"values":[1,2]},{"kind":"line","y_axis_index":1,"values":[3,4]}]}""", "only allowed for line series")
        rejected("""{"style":"combo","series":[{"kind":"bar","values":[1,2]},{"kind":"line","y_axis_index":1,"values":[3,4]}]}""", "requires y2_axis")
        rejected("""{"style":"line","y2_axis":{"title":"ms"},"series":[{"values":[1,2]}]}""", "y2_axis is only supported for combo")
        rejected("""{"style":"line","series":[{"kind":"line","values":[1,2]}]}""", "kind is only supported for combo")
        rejected("""{"style":"bar","series":[{"y_axis_index":0,"values":[1,2]}]}""", "y_axis_index is only supported for combo")
    }
}
