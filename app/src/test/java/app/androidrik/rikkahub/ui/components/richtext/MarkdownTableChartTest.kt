package app.androidrik.rikkahub.ui.components.richtext

import app.androidrik.rikkahub.data.charts.ChartStyle
import me.rerere.bettertext.markdown.MarkdownBlock.Table
import me.rerere.bettertext.markdown.MarkdownInline
import me.rerere.bettertext.markdown.TableCell
import me.rerere.bettertext.markdown.parseMarkdown
import org.junit.Assert.*
import org.junit.Test

class MarkdownTableChartTest {
    private fun table(a: String, b: String) = parseMarkdown(
        "| Month | Sales | Ratio | Note |\n|---|---|---|---|\n| Feb | $a | 6.2% | ok |\n| Jan | $b | −1％ | n/a |"
    ).blocks.single() as Table

    @Test fun unitsAndSourceStayIntact() {
        val table = table("**1,234.50**", "-2e2")
        val original = table.source
        val chart = checkNotNull(table.toTableChart())
        assertEquals(listOf("Feb", "Jan"), chart.axis.data)
        assertEquals(listOf(1234.5, -200.0), chart.columns.first().values)
        assertEquals(listOf(6.2, -1.0), chart.columns.last().values)
        assertEquals("%", chart.chart(ChartStyle.Bar, listOf(chart.columns.last()))!!.yAxis.title)
        assertEquals(1, chart.skipped)
        assertNull(chart.chart(ChartStyle.Area, chart.columns))
        assertEquals(original, table.source)
    }

    @Test fun omissionsAndOverflowNeverBecomeZero() {
        for (invalid in listOf("", "-", "1,2", "NaN", "1e301", "1e-600", "1%", "4 kg")) {
            assertEquals(invalid, listOf("Ratio"), table(invalid, "2").toTableChart()!!.columns.map { it.name })
        }
        val source = table("1", "2")
        val hidden = TableCell(listOf(MarkdownInline.Spoiler(listOf(MarkdownInline.Text("private")))))
        assertNull(source.copy(rows = listOf(listOf(hidden) + source.rows.first().drop(1))).toTableChart())
        assertNull(source.copy(rows = List(2001) { source.rows.first() }).toTableChart())
        assertNull(source.copy(rows = listOf(source.rows.first().dropLast(1))).toTableChart())
    }

    @Test fun multipleSeriesAndStackLimit() {
        val chart = checkNotNull(parseMarkdown("|t|A|B|\n|-|-|-|\n|x|1e300|1e300|").blocks
            .filterIsInstance<Table>().single().toTableChart())
        assertNull(chart.chart(ChartStyle.Line, chart.columns))
        assertEquals(2, chart.chart(ChartStyle.Line, chart.columns, unitsConfirmed = true)!!.series.size)
        assertNull(chart.chart(ChartStyle.StackedBar, chart.columns, unitsConfirmed = true))
    }

    @Test fun unitSelectionNeverConvertsOrGuesses() {
        val data = checkNotNull(parseMarkdown(
            "|x|A (ms)|B（毫秒）|C MB|D|E (token/s)|F (s)|\n|-|-|-|-|-|-|-|\n|x|1|2|3|4|5|6|"
        ).blocks.filterIsInstance<Table>().single().toTableChart())
        val cols = data.columns
        assertEquals("ms", data.chart(ChartStyle.StackedBar, cols.take(2))!!.yAxis.title)
        cols.drop(2).forEach { other ->
            for (style in ChartStyle.entries) assertNull(data.chart(style, listOf(cols.first(), other), true, true))
        }
        assertEquals(ColumnUnit.Unknown, headerUnit("Items"))
        assertEquals(ColumnUnit.Unknown, headerUnit("Time (ms"))
        assertEquals(ColumnUnit.Unknown, headerUnit("Bandwidth (Mb)"))
        assertEquals(ColumnUnit.Known("s"), headerUnit("延迟（秒）"))
        assertEquals(ColumnUnit.Known("token/s"), headerUnit("Speed tokens/s"))
        assertEquals(ColumnUnit.Percent, headerUnit("Rate (%)"))
        assertNull(data.chart(ChartStyle.StackedBar, cols.take(1)))
    }

    @Test fun stackedPercentRequiresExplicitConfirmationAndFlagsInvalidTotals() {
        val data = table("96%", "2%").toTableChart()!!
        assertTrue(data.columns.invalidComposition())
        assertNotNull(data.chart(ChartStyle.Line, data.columns))
        assertNull(data.chart(ChartStyle.StackedBar, data.columns, unitsConfirmed = true))
        assertNotNull(data.chart(ChartStyle.StackedBar, data.columns, percentConfirmed = true))
        assertFalse(data.columns.map { it.copy(values = listOf(50.0)) }.invalidComposition())
    }

    @Test fun arbitraryAxisScatterSortTopNRangeAndSessionCacheWork() {
        TableChartSessionCache.clear()
        val md = """
            | Model | Vendor | Latency (ms) | Memory (MB) | Throughput (ms) |
            | --- | --- | ---: | ---: | ---: |
            | Beta | TeamB | 30 | 200 | 10 |
            | Alpha | TeamA | 10 | 400 | 25 |
            | Delta | TeamD | 40 | 150 | 5 |
            | Gamma | TeamC | 20 | 300 | 15 |
        """.trimIndent()
        val table = parseMarkdown(md).blocks.single() as Table
        val originalSource = table.source
        val chart = checkNotNull(table.toTableChart())

        // Switch X axis to column 1 (Vendor) and sort descending by column 2 (Latency).
        val sortedDesc = chart.project(
            TableChartConfig(
                style = ChartStyle.Bar,
                xColumnIndex = 1,
                yColumnIndices = setOf(2),
                sortOrder = TableSortOrder.DESCENDING,
                topN = 2,
            ),
        )
        assertEquals(SelectionStatus.Ready, sortedDesc.status)
        val sortedModel = checkNotNull(sortedDesc.model)
        assertEquals(listOf("TeamD", "TeamB"), sortedModel.xAxis.data)
        assertEquals(listOf(40.0, 30.0), sortedModel.series.single().values)
        assertEquals(2, sortedDesc.shownRows)
        assertEquals(4, sortedDesc.totalRows)
        assertEquals(listOf("Delta", "Beta"), sortedDesc.projectedTable!!.rows.map { it[0] })

        // Row range clipping (1-based inclusive) after ascending sort.
        val ranged = chart.project(
            TableChartConfig(
                style = ChartStyle.Line,
                xColumnIndex = 0,
                yColumnIndices = setOf(2),
                sortOrder = TableSortOrder.ASCENDING,
                rangeStart = 2,
                rangeEnd = 3,
            ),
        )
        assertEquals(SelectionStatus.Ready, ranged.status)
        assertEquals(listOf("Gamma", "Beta"), ranged.model!!.xAxis.data)

        // Empty slice safely reports EmptyFilter.
        val empty = chart.project(
            TableChartConfig(yColumnIndices = setOf(2), rangeStart = 10, rangeEnd = 12),
        )
        assertEquals(SelectionStatus.EmptyFilter, empty.status)
        assertNull(empty.model)

        // Two-column numeric scatter allows distinct X (ms) and Y (MB) units.
        val scatter = chart.project(
            TableChartConfig(
                style = ChartStyle.Scatter,
                xColumnIndex = 2,
                yColumnIndices = setOf(3),
            ),
        )
        assertEquals(SelectionStatus.Ready, scatter.status)
        val scatterModel = checkNotNull(scatter.model)
        assertEquals("Latency (ms)", scatterModel.xAxis.title)
        assertEquals("Memory (MB)", scatterModel.yAxis.title)
        assertEquals(listOf(30.0, 10.0, 40.0, 20.0), scatterModel.series.single().points.map { it.x })
        assertEquals(listOf(200.0, 400.0, 150.0, 300.0), scatterModel.series.single().points.map { it.y })

        // Multi-Y scatter still enforces unit compatibility across Y series.
        val mixedScatterY = chart.project(
            TableChartConfig(style = ChartStyle.Scatter, xColumnIndex = 2, yColumnIndices = setOf(3, 4)),
        )
        assertEquals(SelectionStatus.Incompatible, mixedScatterY.status)

        // Session LRU cache restores by content digest and evicts beyond 32 tables.
        val key = table.chartCacheKey()
        val cfg = TableChartConfig(style = ChartStyle.Scatter, xColumnIndex = 2, yColumnIndices = setOf(3), topN = 3)
        TableChartSessionCache.put(key, cfg)
        assertEquals(cfg, TableChartSessionCache.get(key))
        repeat(40) { i ->
            TableChartSessionCache.put("extra-$i", TableChartConfig(topN = i + 1))
        }
        assertTrue(TableChartSessionCache.size() <= 32)
        assertEquals(originalSource, table.source)
    }

    @Test fun p1NewStylesAndCrossUnitDualAxisComboProjectionWork() {
        val md = """
            | Model | Requests | Latency (ms) | Share (%) | Score |
            | --- | ---: | ---: | ---: | ---: |
            | Alpha | 1200 | 45 | 40% | 88 |
            | Beta | 800 | 60 | 35% | 75 |
            | Gamma | 500 | 30 | 25% | 92 |
        """.trimIndent()
        val table = parseMarkdown(md).blocks.single() as Table
        val chart = checkNotNull(table.toTableChart())

        // Cross-unit Combo unlocks dual-axis with Requests (bar, left) and Latency ms (line, right).
        val combo = chart.project(
            TableChartConfig(
                style = ChartStyle.Combo,
                xColumnIndex = 0,
                yColumnIndices = setOf(1),
                comboLineColumnIndices = setOf(2),
            ),
        )
        assertEquals(SelectionStatus.Ready, combo.status)
        val comboModel = checkNotNull(combo.model)
        assertEquals(ChartStyle.Combo, comboModel.style)
        assertEquals("Requests", comboModel.yAxis.title)
        assertEquals("Latency (ms)", comboModel.y2Axis?.title)
        assertEquals(0, comboModel.series[0].yAxisIndex)
        assertEquals(1, comboModel.series[1].yAxisIndex)

        // Pie / Donut succeed with 1 non-negative column; reject 2+ columns.
        val donut = chart.project(TableChartConfig(style = ChartStyle.Donut, xColumnIndex = 0, yColumnIndices = setOf(3)))
        assertEquals(SelectionStatus.Ready, donut.status)
        val badPie = chart.project(TableChartConfig(style = ChartStyle.Pie, xColumnIndex = 0, yColumnIndices = setOf(1, 4)))
        assertEquals(SelectionStatus.Incompatible, badPie.status)

        // Radar works with 3..16 rows and non-negative values; HorizontalBar works cleanly.
        val radar = chart.project(TableChartConfig(style = ChartStyle.Radar, xColumnIndex = 0, yColumnIndices = setOf(4)))
        assertEquals(SelectionStatus.Ready, radar.status)
        val hbar = chart.project(TableChartConfig(style = ChartStyle.HorizontalBar, xColumnIndex = 0, yColumnIndices = setOf(2)))
        assertEquals(SelectionStatus.Ready, hbar.status)

        // StackedPercentBar normalizes non-negative same-unit columns after unknown-unit confirmation.
        val pctBar = chart.project(
            TableChartConfig(
                style = ChartStyle.StackedPercentBar,
                xColumnIndex = 0,
                yColumnIndices = setOf(1, 4),
                unitsConfirmed = true,
            ),
        )
        assertEquals(SelectionStatus.Ready, pctBar.status)
        assertEquals(2, pctBar.model!!.series.size)
    }

    @Test fun useFirstNumericColumnWhenOnlyOtherColumnIsText() {
        val source = parseMarkdown("|Time (ms)|Name|\n|-|-|\n|2|B|\n|1|A|").blocks.single() as Table
        val chart = checkNotNull(source.toTableChart())
        assertEquals(1, chart.defaultConfig().xColumnIndex)
        val result = chart.project(chart.defaultConfig())
        assertEquals(listOf("B", "A"), result.model!!.xAxis.data)
        assertEquals(listOf(2.0, 1.0), result.model!!.series.single().values)
        assertNotNull(source.computeTableDataViewStats()?.cellAt(1, 0))
    }

    @Test fun filteredSelectionAndComboUseTheProjectedRowsAndAxes() {
        val source = parseMarkdown("|ID|A (ms)|B (ms)|\n|-|-|-|\n|x|-1|6|\n|y|1|9|\n|z|2|3|").blocks.single() as Table
        val chart = checkNotNull(source.toTableChart())
        val base = chart.defaultConfig()
        val filtered = chart.project(base.copy(sortOrder = TableSortOrder.DESCENDING, topN = 2))
        assertEquals(SelectionStatus.Ready, evaluateSelection(filtered.activeColumns, ChartStyle.Pie))
        val combo = chart.startCombo(base.copy(yColumnIndices = setOf(1, 2)))
        assertEquals(setOf(1), combo.yColumnIndices)
        assertEquals(setOf(2), combo.comboLineColumnIndices)
        val sorted = chart.project(combo.copy(sortOrder = TableSortOrder.ASCENDING, sortColumnIndex = 2))
        assertEquals(listOf("z","x","y"), sorted.model!!.xAxis.data)
        assertEquals(listOf("z","x","y"), sorted.projectedTable!!.rows.map { it.first() })
        val clean = chart.sanitizeConfig(combo.copy(xColumnIndex = 1, unitsConfirmed = true, percentConfirmed = true))
        assertFalse(clean.unitsConfirmed || clean.percentConfirmed)
    }

    @Test fun pieAndStackedPercentTotalsRespectToolBounds() {
        val col = NumericColumn(1, "A", ColumnUnit.Unknown, listOf(1e300, 1e300))
        assertEquals(SelectionStatus.Overflow, evaluateSelection(listOf(col), ChartStyle.Pie))
        assertEquals(SelectionStatus.Overflow,
            evaluateSelection(listOf(col, col.copy(index = 2)), ChartStyle.StackedPercentBar, true))
        val zero = col.copy(values = listOf(0.0))
        assertEquals(SelectionStatus.Incompatible,
            evaluateSelection(listOf(zero, zero.copy(index = 2)), ChartStyle.StackedPercentBar, true))
    }
}
