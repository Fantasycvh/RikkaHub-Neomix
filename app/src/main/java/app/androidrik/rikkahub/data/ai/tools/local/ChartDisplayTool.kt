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

internal const val CHART_ROUTING_HINT = "Prefer chart_display for standard line, bar, horizontal_bar, scatter, area, step, stacked_bar, stacked_percent_bar, pie, donut, radar, combo, heatmap, boxplot, bubble, waterfall and histogram charts. " +
    "Use html-card for custom interaction or unsupported charts. For a requested card fence or in-place TikZ replacement, return the requested fence instead of calling the tool. Never duplicate the same chart."

internal fun buildChartDisplayTool(preferStandardCharts: Boolean = false): Tool = Tool(
    name = "chart_display",
    description = """
        Display a line, bar, horizontal_bar, scatter, area, step, stacked_bar, stacked_percent_bar, pie, donut, radar, combo, heatmap, boxplot, bubble, waterfall or histogram chart to the user inside the chat.
        Except for scatter and bubble charts, every series must use 'values' (numbers aligned by position with x_axis.data when present)
        and must not use 'points'. For scatter and bubble charts, every series must use 'points' ({x, y} numbers)
        and must not use 'values'.
        Bubble adds required nonnegative size to each {x,y} point. Area is proportional to size. Use x_axis.title, y_axis.title and size_title for the three independent units.
        Heatmap requires x_axis.data column labels and 1-12 named series as rows, equal-length values in a common unit, at most 4096 cells. Give the unit in y_axis.title.
        Histogram requires one raw sample series, no x_axis.data. Set x_axis.title to the sample unit. Optional bin_edges must cover all samples and strictly increase (2-41 boundaries). Bins are left-inclusive, final bin includes both ends. Default: equal widths, ceil(sqrt(n)), at most 40 bins.
        Waterfall uses one ordered series of signed changes, optional opening balance and optional roles aligned with values: delta adds to the balance, subtotal and total must equal the current balance and do not add to it.
        Boxplot takes raw samples per series (lengths may differ), same unit in y_axis.title, no x_axis.data. Optional series[].source_rows gives distinct positive integer row numbers aligned to samples.
        All statistical styles require automatic linear axes and row and axis labels up to 256 characters.
        Area fills to zero. Step holds each value until the next category. Stacked_bar stacks equal-length series by sign.
        Stacked_percent_bar requires 2+ non-negative equal-length series with positive category totals and normalizes each category to 100%.
        Pie and donut require 1 non-negative series (1-${ChartModel.MAX_PIE_SLICES} slices) with positive total.
        Radar supports 1-${ChartModel.MAX_RADAR_SERIES} non-negative equal-length series across ${ChartModel.MIN_RADAR_AXES}-${ChartModel.MAX_RADAR_AXES} categories (y_axis only supports optional positive max).
        Combo requires 2+ equal-length series mixing bar and line ('kind': 'bar'|'line', default index 0 bar and others line); use optional y2_axis and y_axis_index=1 (line-only) only when two units or scales differ.
        Area, stacked_bar, stacked_percent_bar, pie, donut and horizontal_bar require linear y_axis without min/max.
        Bar charts always start from 0, so axis 'min'/'max' are not allowed for bar charts.
        For charts other than scatter, bubble, boxplot and histogram the X axis is categorical: x_axis only supports 'title' and 'data',
        so x_axis 'min'/'max' and log scale are not allowed; use y_axis for range and log scale.
        Axis 'data' labels are only allowed on x_axis except for scatter, bubble, boxplot and histogram.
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
                put("opening", buildJsonObject {
                    put("type", "number")
                    put("description", "Waterfall only. Opening balance, default 0.")
                })
                put("roles", buildJsonObject {
                    put("type", "array")
                    put("description", "Waterfall only. One role per value, default all delta.")
                    put("items", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { add("delta"); add("subtotal"); add("total") })
                    })
                })
                put("size_title", buildJsonObject {
                    put("type", "string")
                    put("description", "Bubble size name and unit.")
                })
                put("bin_edges", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "number") })
                    put("description", "Histogram only. Optional 2-41 increasing boundaries covering every sample.")
                })
                put("x_axis", buildAxisSchema(allowData = true))
                put("y_axis", buildAxisSchema(allowData = false))
                put("y2_axis", buildAxisSchema(allowData = false, extraDescription = "Optional right Y axis for combo charts only (line series with y_axis_index=1)."))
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
                            put("kind", buildJsonObject {
                                put("type", "string")
                                put("enum", buildJsonArray { add("bar"); add("line") })
                                put("description", "Optional series kind for combo charts only: 'bar' or 'line'.")
                            })
                            put("y_axis_index", buildJsonObject {
                                put("type", "integer")
                                put("enum", buildJsonArray { add(0); add(1) })
                                put("description", "Optional axis index for combo charts only: 0 = left y_axis (default), 1 = right y2_axis (line series only).")
                            })
                            put("source_rows", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "integer") })
                                put("description", "Boxplot, bubble or waterfall only. Optional distinct positive row numbers in observation order.")
                            })
                            put("values", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "number") })
                                put(
                                    "description",
                                    "1D data. Histogram takes raw observations, heatmap takes one complete row per series."
                                )
                            })
                            put("points", buildJsonObject {
                                put("type", "array")
                                put("description", "Scatter: {x,y}. Bubble: {x,y,size}.")
                                put("items", buildJsonObject {
                                    put("type", "object")
                                    put("properties", buildJsonObject {
                                        put("size", buildJsonObject {
                                            put("type", "number")
                                            put("minimum", 0)
                                            put("description", "Required only for bubble.")
                                        })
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

private fun buildAxisSchema(allowData: Boolean, extraDescription: String? = null): JsonObject = buildJsonObject {
    put("type", "object")
    extraDescription?.let { put("description", it) }
    put("properties", buildJsonObject {
        put("title", buildJsonObject {
            put("type", "string")
            put("description", "Axis title, usually including the unit.")
        })
        if (allowData) {
            put("data", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject { put("type", "string") })
                put("description", "Category labels (e.g. months) for non-scatter charts, aligned with series values. " +
                    "Only allowed on x_axis, except for scatter, bubble, boxplot and histogram.")
            })
        }
        put("min", buildJsonObject {
            put("type", "number")
            put("description", "Lower bound of the display range. Allowed on y_axis for line and step charts, y2_axis for combo, and on both axes for scatter charts.")
        })
        put("max", buildJsonObject {
            put("type", "number")
            put("description", "Upper bound of the display range. Allowed on y_axis for line, step and radar charts, y2_axis for combo, and on both axes for scatter charts.")
        })
        put("scale", buildJsonObject {
            put("type", "string")
            put("enum", buildJsonArray { ChartModel.supportedAxisScales.forEach { add(it) } })
            put("description", "Scale type, default linear. Log is allowed on y_axis for line, bar, step and scatter, y2_axis for combo, and on x_axis for scatter only.")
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
