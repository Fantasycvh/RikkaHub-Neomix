package app.androidrik.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult

internal const val CHART_ROUTING_HINT = "Prefer chart_display for standard line, bar, scatter, area, step and stacked_bar charts. " +
    "Use html-card for custom interaction or unsupported charts. For a requested card fence or in-place TikZ replacement, return the requested fence instead of calling the tool. Never duplicate the same chart."

internal fun buildChartDisplayTool(preferStandardCharts: Boolean = false): Tool = Tool(
    name = "chart_display",
    description = """
        Display a line, bar, scatter, area, step or stacked_bar chart to the user inside the chat.
        For non-scatter charts, every series must use 'values' (numbers aligned by position with x_axis.data)
        and must not use 'points'. For scatter charts, every series must use 'points' ({x, y} numbers)
        and must not use 'values'.
        Area fills to zero. Step holds each value until the next category. Stacked_bar stacks equal-length series by sign.
        Area and stacked_bar require linear y_axis without min/max.
        Bar charts always start from 0, so axis 'min'/'max' are not allowed for bar charts.
        For non-scatter charts the X axis is categorical: x_axis only supports 'title' and 'data',
        so x_axis 'min'/'max' and log scale are not allowed; use y_axis for range and log scale.
        Axis 'data' labels are only allowed on x_axis for non-scatter charts.
        At most ${ChartModel.MAX_SERIES} series, and at most ${ChartModel.MAX_SERIES_POINTS} values/points per series.
        Numeric fields must be finite JSON numbers within ±${ChartModel.MAX_ABS_VALUE}; unknown fields are rejected.
        The chart is rendered for the user directly; you don't need to repeat the raw data in your reply.
    """.trimIndent().replace("\n", " ") + if (preferStandardCharts) " $CHART_ROUTING_HINT" else "",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("style", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { ChartModel.supportedStyles.forEach { add(it) } })
                    put("description", "Chart type.")
                })
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Chart title, shown at the top.")
                })
                put("x_axis", buildAxisSchema())
                put("y_axis", buildAxisSchema())
                put("series", buildJsonObject {
                    put("type", "array")
                    put("description", "One or more data series (1-${ChartModel.MAX_SERIES}).")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("name", buildJsonObject {
                                put("type", "string")
                                put("description", "Series name; used for the legend when there are multiple series.")
                            })
                            put("color", buildJsonObject {
                                put("type", "string")
                                put("description", "Hex color such as '#FF8800' or '#F80'. Some clients may ignore it.")
                            })
                            put("values", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "number") })
                                put(
                                    "description",
                                    "1D data for non-scatter charts, aligned by position with x_axis.data."
                                )
                            })
                            put("points", buildJsonObject {
                                put("type", "array")
                                put("description", "2D data points for scatter charts.")
                                put("items", buildJsonObject {
                                    put("type", "object")
                                    put("properties", buildJsonObject {
                                        put("x", buildJsonObject { put("type", "number") })
                                        put("y", buildJsonObject { put("type", "number") })
                                    })
                                    put("required", buildJsonArray {
                                        add("x")
                                        add("y")
                                    })
                                })
                            })
                        })
                    })
                })
            },
            required = listOf("style", "series")
        )
    },
    execute = { args ->
        // 只以共享契约的规范化结果为准：不可绘制的参数绝不向模型宣称已显示。
        val payload = when (val parsed = ChartModel.parse(args)) {
            is ChartParseResult.Success -> buildJsonObject {
                put("success", true)
                put("message", "Chart displayed to the user.")
            }
            is ChartParseResult.Failure -> buildJsonObject {
                put("error", "INVALID_CHART")
                put("message", parsed.message)
            }
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

private fun buildAxisSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject {
        put("title", buildJsonObject {
            put("type", "string")
            put("description", "Axis title, usually including the unit.")
        })
        put("data", buildJsonObject {
            put("type", "array")
            put("items", buildJsonObject { put("type", "string") })
            put("description", "Category labels (e.g. months) for non-scatter charts, aligned with series values. " +
                "Only allowed on x_axis, and not for scatter charts.")
        })
        put("min", buildJsonObject {
            put("type", "number")
            put("description", "Lower bound of the display range. Allowed on y_axis for line and step charts and on both axes for scatter charts.")
        })
        put("max", buildJsonObject {
            put("type", "number")
            put("description", "Upper bound of the display range. Allowed on y_axis for line and step charts and on both axes for scatter charts.")
        })
        put("scale", buildJsonObject {
            put("type", "string")
            put("enum", buildJsonArray { ChartModel.supportedAxisScales.forEach { add(it) } })
            put("description", "Scale type, default linear. Log is allowed on y_axis for line, bar, step and scatter, and on x_axis for scatter only.")
        })
        put("format", buildJsonObject {
            put("type", "string")
            put(
                "description",
                "Label format: f-style for numbers (e.g. '.1f'), strftime-style for dates (e.g. '%Y-%m'). " +
                    "Some clients may ignore it."
            )
        })
    })
}
