package app.androidrik.rikkahub.data.visual

import androidx.annotation.StringRes
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.CalloutStyle
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL

internal enum class VisualCapabilityCategory {
    MARKDOWN_NATIVE,
    DATA_CHARTS,
    MATH_SCIENCE,
    INTERACTIVE_LEARNING,
    PROJECT_DOCS,
    MEDIA_COMPARE,
}

internal enum class VisualCapabilityRenderKind {
    MARKDOWN,
    HTML_CARD,
    MERMAID,
    CHART_TOOL,
}

internal enum class VisualCapabilityAvailability {
    READY,
    DISABLED,
    NEEDS_ASSISTANT_TOOL,
}

internal data class VisualCapabilityEnvironment(
    val displaySetting: DisplaySetting,
    val chartToolEnabled: Boolean? = null,
)

internal data class VisualCapabilityItem(
    val id: String,
    val category: VisualCapabilityCategory,
    val renderKind: VisualCapabilityRenderKind,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
    val syntaxSummary: String,
    val requiredAssets: List<String> = emptyList(),
    val sampleContent: String,
    val isAvailable: (DisplaySetting) -> Boolean,
    val evaluateAvailability: (VisualCapabilityEnvironment) -> VisualCapabilityAvailability = { env ->
        if (isAvailable(env.displaySetting)) {
            VisualCapabilityAvailability.READY
        } else {
            VisualCapabilityAvailability.DISABLED
        }
    },
)

/**
 * Single source of truth for all client-side Markdown, chart, diagram, and interactive card capabilities.
 */
internal object VisualCapabilityCatalog {
    private fun chartSample(
        id: String,
        @StringRes title: Int,
        @StringRes description: Int,
        syntax: String,
        json: String,
    ) = VisualCapabilityItem(
        id = id,
        category = VisualCapabilityCategory.DATA_CHARTS,
        renderKind = VisualCapabilityRenderKind.CHART_TOOL,
        titleRes = title,
        summaryRes = description,
        syntaxSummary = syntax,
        sampleContent = json.trimIndent(),
        isAvailable = { false },
        evaluateAvailability = { env ->
            if (env.chartToolEnabled == true) VisualCapabilityAvailability.READY
            else VisualCapabilityAvailability.NEEDS_ASSISTANT_TOOL
        },
    )

    val items: List<VisualCapabilityItem> = listOf(
        VisualCapabilityItem(
            id = "markdown_callout",
            category = VisualCapabilityCategory.MARKDOWN_NATIVE,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_callout_title,
            summaryRes = R.string.visual_cap_markdown_callout_desc,
            syntaxSummary = "> [!TIP] / ::: warning / !!! note",
            sampleContent = """
                > [!TIP] Quick Shortcut
                > Callouts render natively with theme-aware accents and optional folding.

                ::: warning- Backup First
                Expand this section only when extra caveats are needed.
                :::
            """.trimIndent(),
            isAvailable = { it.calloutStyle != CalloutStyle.PLAIN },
        ),
        VisualCapabilityItem(
            id = "markdown_steps_timeline",
            category = VisualCapabilityCategory.MARKDOWN_NATIVE,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_steps_timeline_title,
            summaryRes = R.string.visual_cap_markdown_steps_timeline_desc,
            syntaxSummary = "::: steps / ::: timeline",
            sampleContent = """
                ::: steps Setup Flow
                ### 1. Configure
                Add offline assets cleanly.
                ### 2. Verify
                Run the test suite before committing.
                :::

                ::: timeline Milestones
                - 2026-10 · Core engine ready
                - 2026-12 · Batch 4 interactive cards
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_tabs_compare",
            category = VisualCapabilityCategory.MARKDOWN_NATIVE,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_tabs_compare_title,
            summaryRes = R.string.visual_cap_markdown_tabs_compare_desc,
            syntaxSummary = "::: tabs / ::: compare / ::: details",
            sampleContent = """
                ::: tabs Platforms
                ::: tab Linux
                Run `sudo apt install jq`
                :::
                ::: tab macOS
                Run `brew install jq`
                :::
                :::

                ::: compare Storage
                ::: item SQLite
                Single file, zero server overhead.
                :::
                ::: item Postgres
                High concurrency and rich indexing.
                :::
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_file_tree",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_file_tree_title,
            summaryRes = R.string.visual_cap_markdown_file_tree_desc,
            syntaxSummary = "```tree",
            sampleContent = """
                ```tree
                app/
                ├── src/
                │   └── MainActivity.kt # entry
                └── build.gradle.kts
                ```
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_inline_extras",
            category = VisualCapabilityCategory.MARKDOWN_NATIVE,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_inline_extras_title,
            summaryRes = R.string.visual_cap_markdown_inline_extras_desc,
            syntaxSummary = "<kbd>, ==mark==, ||spoiler||, [^1]",
            sampleContent = """
                Press <kbd>Ctrl</kbd>+<kbd>K</kbd>, review ==highlighted notes==, tap ||hidden reveal||, or jump[^note1].

                [^note1]: Inline footnotes scroll smoothly to the bottom or open in a sheet.
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "table_to_chart",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_table_to_chart_title,
            summaryRes = R.string.visual_cap_table_to_chart_desc,
            syntaxSummary = "| Category | Series A | Series B |",
            sampleContent = """
                | Quarter | Revenue | Target |
                | --- | ---: | ---: |
                | Q1 | 120 | 100 |
                | Q2 | 145 | 130 |
                | Q3 | 168 | 160 |
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "kpi_metrics",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_kpi_metrics_title,
            summaryRes = R.string.visual_cap_kpi_metrics_desc,
            syntaxSummary = "::: metrics [Title] + 2..4-col table",
            sampleContent = """
                ::: metrics Monthly Summary
                | Metric | Value | Change | Trend |
                | --- | --- | --- | --- |
                | Active Users | **12,480** | +14% [good] | 98,104,112,119,125 |
                | Error Rate | 0.18% | -0.05% [good] | Target 0.20% |
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_progress",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_progress_title,
            summaryRes = R.string.visual_cap_markdown_progress_desc,
            syntaxSummary = "::: progress [Title] + 2/3-col table (% or num/den)",
            sampleContent = """
                ::: progress Sprint Coverage
                | Module | Progress | Status |
                | --- | --- | --- |
                | Core Engine | 92% | On track [good] |
                | Docs Audit | 860/1000 | Final pass |
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_rating",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_rating_title,
            summaryRes = R.string.visual_cap_markdown_rating_desc,
            syntaxSummary = "::: rating [Title] + name, score, maximum, optional note",
            sampleContent = """
                ::: rating Review
                | Item | Score | Maximum | Note |
                | --- | ---: | ---: | --- |
                | Readability | 8.5 | 10 | Manual review |
                | Coverage | 92 | 100 | Suite A |
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_ranking",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_ranking_title,
            summaryRes = R.string.visual_cap_markdown_ranking_desc,
            syntaxSummary = "::: ranking [Title] + 2/3-col table (keeps order)",
            sampleContent = """
                ::: ranking Throughput Top 3
                | Model | Speed | Note |
                | --- | --- | --- |
                | Model A | 92.4 t/s | Best |
                | Model B | 84.1 t/s | Balanced |
                | Model C | 73.5 t/s | Compact |
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "markdown_sparkline",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_markdown_sparkline_title,
            summaryRes = R.string.visual_cap_markdown_sparkline_desc,
            syntaxSummary = "::: sparkline [Title] + 2..4-col table (comma numbers)",
            sampleContent = """
                ::: sparkline Weekly Pulse
                | Metric | Current | Series | Change |
                | --- | --- | --- | --- |
                | P50 Latency | 34 ms | 48,45,42,39,36,34 | -18% [good] |
                | RPS | 1,420 | 980,1050,1180,1290,1420 | +12% |
                :::
            """.trimIndent(),
            isAvailable = { true },
        ),
        chartSample(
            "chart_display_tool", R.string.visual_cap_chart_display_tool_title, R.string.visual_cap_chart_display_tool_desc,
            "tool: chart_display (${app.androidrik.rikkahub.data.charts.ChartModel.supportedStyles.joinToString()})",
            json = """
                {
                  "style": "area",
                  "title": "API Latency",
                  "x_axis": { "data": ["Mon", "Tue", "Wed", "Thu"] },
                  "y_axis": { "title": "ms" },
                  "series": [
                    { "name": "P50", "values": [42, 38, 45, 34] }
                  ]
                }
            """,
        ),
        chartSample(
            "chart_heatmap", R.string.table_chart_heatmap, R.string.visual_cap_heatmap_desc,
            "chart_display · heatmap · x_axis.data + series[].name + values",
            """
                {
                  "style": "heatmap", "title": "Temperature change",
                  "x_axis": {"data": ["Mon", "Tue", "Wed"]}, "y_axis": {"title": "°C"},
                  "series": [
                    {"name": "Taipei", "values": [-2, 0, 3]},
                    {"name": "Tokyo", "values": [1, -1, 2]}
                  ]
                }
            """,
        ),
        chartSample(
            "chart_boxplot", R.string.table_chart_boxplot, R.string.visual_cap_boxplot_desc,
            "chart_display · boxplot · series[].values",
            """
                {"style":"boxplot","y_axis":{"title":"ms"},"series":[{"name":"A","values":[1,2,3,4,10]},{"name":"B","values":[2,4,5,7]}]}
            """,
        ),
        chartSample(
            "chart_bubble", R.string.table_chart_bubble, R.string.visual_cap_bubble_desc,
            "chart_display · bubble · points[].{x,y,size}",
            """
                {"style":"bubble","x_axis":{"title":"ms"},"y_axis":{"title":"%"},"size_title":"Requests","series":[{"name":"API","points":[{"x":1,"y":72,"size":1},{"x":2,"y":80,"size":4},{"x":5,"y":64,"size":2}]}]}
            """,
        ),
        chartSample(
            "chart_waterfall", R.string.table_chart_waterfall, R.string.visual_cap_waterfall_desc,
            "chart_display · waterfall · values + roles",
            """
                {"style":"waterfall","x_axis":{"data":["Sales","Cost","Other","Net"]},"y_axis":{"title":"USD"},"roles":["delta","delta","delta","total"],"series":[{"values":[100,-30,20,90]}]}
            """,
        ),
        chartSample(
            "chart_histogram", R.string.table_chart_histogram, R.string.visual_cap_histogram_desc,
            "chart_display · histogram · series[0].values + bin_edges",
            """
                {
                  "style": "histogram", "title": "Request latency", "x_axis": {"title": "ms"},
                  "series": [{"name":"Latency", "values":[10,12,15,18,19,19,24,25,30]}],
                  "bin_edges": [10,15,20,25,30]
                }
            """,
        ),
        VisualCapabilityItem(
            id = "mermaid_diagrams",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.MERMAID,
            titleRes = R.string.visual_cap_mermaid_diagrams_title,
            summaryRes = R.string.visual_cap_mermaid_diagrams_desc,
            syntaxSummary = "```mermaid",
            sampleContent = """
                ```mermaid
                graph LR
                  Input[Markdown] --> Parse[BetterText]
                  Parse --> Native[Compose]
                  Parse --> Card[HTML Card]
                ```
            """.trimIndent(),
            isAvailable = { true },
        ),
        VisualCapabilityItem(
            id = "latex_math",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.MARKDOWN,
            titleRes = R.string.visual_cap_latex_math_title,
            summaryRes = R.string.visual_cap_latex_math_desc,
            syntaxSummary = "\\( ... \\) / $$ ... $$",
            sampleContent = """
                Quadratic roots follow \(x = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}\):

                $$\int_0^\pi \sin(x)\,dx = 2$$
            """.trimIndent(),
            isAvailable = { it.enableLatexRendering },
        ),
        VisualCapabilityItem(
            id = "rikka_plot",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_rikka_plot_title,
            summaryRes = R.string.visual_cap_rikka_plot_desc,
            syntaxSummary = "RikkaPlot.plot(el, { xDomain, yDomain, series, annotations })",
            requiredAssets = listOf("rikka-plot.min.js"),
            sampleContent = """
                <div id="plot" style="width:100%"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-plot.min.js"></script>
                <script>
                RikkaPlot.plot('#plot', {
                  xDomain: [-3.5, 3.5],
                  yDomain: [-1.5, 1.5],
                  series: [{ type: 'fn', fn: Math.sin, shadeTo: 'xAxis', shadeDomain: [0, Math.PI], shadeOpacity: 0.25 }],
                  annotations: [{ x: 1.57, y: 1, text: 'peak' }],
                  interactive: true
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "rikka_geo",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_rikka_geo_title,
            summaryRes = R.string.visual_cap_rikka_geo_desc,
            syntaxSummary = "RikkaGeo.board(el, { viewBox, grid })",
            requiredAssets = listOf("rikka-geo.min.js"),
            sampleContent = """
                <div id="geo" style="width:100%"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-geo.min.js"></script>
                <script>
                const b = RikkaGeo.board('#geo', { viewBox: [-3, -2, 3, 2], grid: true });
                const c = b.circle([0, 0], 1);
                for (const p of RikkaGeo.tangentPoints([2, 0], c)) {
                  b.segment([2, 0], p);
                  b.segment([0, 0], p);
                  b.rightAngle([0, 0], p, [2, 0]);
                  b.point(p);
                }
                b.point([2, 0], { label: 'P' });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "rikka_diag_circuit",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_rikka_diag_circuit_title,
            summaryRes = R.string.visual_cap_rikka_diag_circuit_desc,
            syntaxSummary = "RikkaDiag.circuit(el, { components, wires })",
            requiredAssets = listOf("rikka-diag.min.js"),
            sampleContent = """
                <div id="circuit" style="width:100%"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-diag.min.js"></script>
                <script>
                RikkaDiag.circuit('#circuit', {
                  components: [
                    { id: 'V1', type: 'vdc', at: [0, 0], label: '5V' },
                    { id: 'R1', type: 'resistor', at: [3, 1], label: '1k' },
                    { id: 'G1', type: 'gnd', at: [3, -1] }
                  ],
                  wires: [['V1.pos', [0, 1], 'R1.p1'], ['R1.p2', [4, 1], [4, -1], 'G1.p1'], ['V1.neg', [0, -1], 'G1.p1']]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "rikka_diag_quantum_cd",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_rikka_diag_quantum_cd_title,
            summaryRes = R.string.visual_cap_rikka_diag_quantum_cd_desc,
            syntaxSummary = "RikkaDiag.quantum / RikkaDiag.cd",
            requiredAssets = listOf("rikka-diag.min.js"),
            sampleContent = """
                <div id="q" style="width:100%"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-diag.min.js"></script>
                <script>
                RikkaDiag.quantum('#q', {
                  qubits: ['|q0>', '|q1>'],
                  ops: [{ gate: 'H', target: 0, t: 0 }, { gate: 'CNOT', ctrl: 0, target: 1, t: 1 }, { type: 'measure', targets: [0, 1], t: 2 }]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "rikka_chem",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_rikka_chem_title,
            summaryRes = R.string.visual_cap_rikka_chem_desc,
            syntaxSummary = "RikkaChem.draw(el, smiles)",
            requiredAssets = listOf("smiles-drawer.min.js", "rikka-chem.min.js"),
            sampleContent = """
                <div id="chem" style="width:100%"></div>
                <script src="${CARD_ASSET_BASE_URL}smiles-drawer.min.js"></script>
                <script src="${CARD_ASSET_BASE_URL}rikka-chem.min.js"></script>
                <script>RikkaChem.draw('#chem', 'CC(=O)Oc1ccccc1C(=O)O');</script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_lab",
            category = VisualCapabilityCategory.MATH_SCIENCE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_lab_title,
            summaryRes = R.string.visual_cap_edu_lab_desc,
            syntaxSummary = "RikkaEdu.lab(el, { params, animate, render })",
            requiredAssets = listOf("rikka-edu.min.js", "rikka-plot.min.js"),
            sampleContent = """
                <div id="lab"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-plot.min.js"></script>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.lab('#lab', {
                  title: 'Damped Wave Lab',
                  params: [
                    { id: 'freq', label: 'Frequency', type: 'range', min: 1, max: 6, step: 0.5, value: 2 },
                    { id: 'damp', label: 'Damping', type: 'range', min: 0, max: 0.5, step: 0.05, value: 0.15 }
                  ],
                  animate: { param: 'freq', speed: 0.8 },
                  render(stage, vals, ctx) {
                    ctx.setMetric('Peak', Math.exp(-vals.damp).toFixed(2));
                    RikkaPlot.plot(stage, {
                      xDomain: [0, 6.28], yDomain: [-1.2, 1.2],
                      series: [{ type: 'fn', fn: x => Math.exp(-vals.damp * x) * Math.sin(vals.freq * x) }],
                      interactive: false
                    });
                  }
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_stepper",
            category = VisualCapabilityCategory.INTERACTIVE_LEARNING,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_stepper_title,
            summaryRes = R.string.visual_cap_edu_stepper_desc,
            syntaxSummary = "RikkaEdu.stepper(el, { code, steps })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="step"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.stepper('#step', {
                  title: 'Binary Search Trace',
                  code: 'while (lo <= hi) {\n  mid = (lo + hi) >> 1;\n  if (a[mid] == target) return mid;\n}',
                  steps: [
                    { title: 'Initial Range', line: 1, array: [2, 5, 8, 12, 16], highlight: [2], pointers: { lo: 0, mid: 2, hi: 4 }, vars: { target: 12 } },
                    { title: 'Narrow Right Half', line: 2, array: [2, 5, 8, 12, 16], highlight: [3], pointers: { lo: 3, mid: 3, hi: 4 }, vars: { target: 12 } },
                    { title: 'Found Index 3', line: 3, array: [2, 5, 8, 12, 16], highlight: [3], pointers: { mid: 3 }, vars: { result: 3 } }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_flashcards",
            category = VisualCapabilityCategory.INTERACTIVE_LEARNING,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_flashcards_title,
            summaryRes = R.string.visual_cap_edu_flashcards_desc,
            syntaxSummary = "RikkaEdu.flashcards(el, { cards })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="fc"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.flashcards('#fc', {
                  title: 'Complexity Quick Check',
                  cards: [
                    { front: 'Average lookup time of a hash table?', back: 'O(1) expected time', hint: 'Constant on good hashing', tag: 'Algorithms' },
                    { front: 'Worst-case height of a balanced AVL tree?', back: 'O(log n)', tag: 'Trees' }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_quiz",
            category = VisualCapabilityCategory.INTERACTIVE_LEARNING,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_quiz_title,
            summaryRes = R.string.visual_cap_edu_quiz_desc,
            syntaxSummary = "RikkaEdu.quiz(el, { questions })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="qz"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.quiz('#qz', {
                  title: 'HTTP Status Quiz',
                  questions: [
                    { prompt: 'Which status code denotes a created resource?', options: ['200 OK', '201 Created', '204 No Content'], answer: 1, explanation: '201 confirms POST/PUT resource creation.' }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_gantt",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_gantt_title,
            summaryRes = R.string.visual_cap_edu_gantt_desc,
            syntaxSummary = "RikkaEdu.gantt(el, { unit, tasks })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="gn"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.gantt('#gn', {
                  title: 'Release Plan', unit: 'd',
                  tasks: [
                    { id: 't1', label: 'Schema & API', start: 0, end: 3, progress: 100 },
                    { id: 't2', label: 'UI Build', start: 3, end: 7, progress: 65, dependsOn: ['t1'] },
                    { id: 't3', label: 'GA Launch', start: 7, milestone: true, dependsOn: ['t2'] }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_board",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_board_title,
            summaryRes = R.string.visual_cap_edu_board_desc,
            syntaxSummary = "RikkaEdu.board(el, { columns })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="bd"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.board('#bd', {
                  title: 'Sprint Board',
                  columns: [
                    { id: 'todo', title: 'Todo', items: [{ title: 'Add dark palette', tags: ['UI'], priority: 'P1' }] },
                    { id: 'done', title: 'Done', color: '#10b981', items: [{ title: 'Offline parser', tags: ['Core'] }] }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_mindmap",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_mindmap_title,
            summaryRes = R.string.visual_cap_edu_mindmap_desc,
            syntaxSummary = "RikkaEdu.mindmap(el, { layout, root })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="mm"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.mindmap('#mm', {
                  title: 'Study Map', layout: 'balanced',
                  root: {
                    label: 'Compilers',
                    children: [
                      { label: 'Frontend', children: [{ label: 'Lexer' }, { label: 'Parser' }] },
                      { label: 'Backend', children: [{ label: 'IR Opt' }, { label: 'Codegen' }] }
                    ]
                  }
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_graph",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_graph_title,
            summaryRes = R.string.visual_cap_edu_graph_desc,
            syntaxSummary = "RikkaEdu.graph(el, { direction, groups, nodes, edges })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="gr"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.graph('#gr', {
                  title: 'Data Flow', direction: 'LR',
                  groups: [{ id: 'app', label: 'Client' }],
                  nodes: [
                    { id: 'ui', label: 'Compose UI', group: 'app' },
                    { id: 'vm', label: 'ViewModel', sub: 'StateFlow', group: 'app' },
                    { id: 'db', label: 'Room DB' }
                  ],
                  edges: [{ from: 'ui', to: 'vm', label: 'events' }, { from: 'vm', to: 'db', label: 'query' }]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_sankey",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_sankey_title,
            summaryRes = R.string.visual_cap_edu_sankey_desc,
            syntaxSummary = "RikkaEdu.sankey(el, { unit, nodes, edges })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="sk-root">
                  <div style="overflow-x:auto;border:1px solid #cbd5e1;border-radius:8px;">
                    <table style="border-collapse:collapse;width:100%;font-size:12px;">
                      <thead><tr><th style="padding:4px 8px;text-align:left;">From</th><th style="padding:4px 8px;text-align:left;">To</th><th style="padding:4px 8px;text-align:left;">Weight</th></tr></thead>
                      <tbody>
                        <tr><td style="padding:4px 8px;">A</td><td style="padding:4px 8px;">B</td><td style="padding:4px 8px;">6</td></tr>
                        <tr><td style="padding:4px 8px;">A</td><td style="padding:4px 8px;">C</td><td style="padding:4px 8px;">4</td></tr>
                        <tr><td style="padding:4px 8px;">B</td><td style="padding:4px 8px;">D</td><td style="padding:4px 8px;">3</td></tr>
                        <tr><td style="padding:4px 8px;">B</td><td style="padding:4px 8px;">D</td><td style="padding:4px 8px;">2</td></tr>
                        <tr><td style="padding:4px 8px;">D</td><td style="padding:4px 8px;">E</td><td style="padding:4px 8px;">0</td></tr>
                      </tbody>
                    </table>
                  </div>
                </div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script type="application/json" id="sk-spec">{"title":"Energy Flow","unit":"kWh","nodes":[{"id":"A","label":"Source A"},{"id":"B","label":"Hub B"},{"id":"C","label":"Branch C"},{"id":"D","label":"Sink D"},{"id":"E","label":"Reserve E"}],"edges":[{"from":"A","to":"B","weight":6},{"from":"A","to":"C","weight":4},{"from":"B","to":"D","weight":3},{"from":"B","to":"D","weight":2},{"from":"D","to":"E","weight":0}]}</script>
                <script>
                (function () {
                  var spec = JSON.parse(document.getElementById('sk-spec').textContent);
                  RikkaEdu.sankey(document.getElementById('sk-root'), spec);
                })();
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_treemap",
            category = VisualCapabilityCategory.DATA_CHARTS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_treemap_title,
            summaryRes = R.string.visual_cap_edu_treemap_desc,
            syntaxSummary = "RikkaEdu.treemap(el, { nodes, unit })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="tm-root">
                  <div style="overflow-x:auto;border:1px solid #cbd5e1;border-radius:8px;">
                    <table style="border-collapse:collapse;width:100%;font-size:12px;">
                      <thead><tr><th style="padding:4px 8px;text-align:left;">ID</th><th style="padding:4px 8px;text-align:left;">Parent</th><th style="padding:4px 8px;text-align:left;">Name</th><th style="padding:4px 8px;text-align:left;">Weight</th></tr></thead>
                      <tbody>
                        <tr><td style="padding:4px 8px;">root</td><td style="padding:4px 8px;"></td><td style="padding:4px 8px;">All Products</td><td style="padding:4px 8px;"></td></tr>
                        <tr><td style="padding:4px 8px;">a</td><td style="padding:4px 8px;">root</td><td style="padding:4px 8px;">Line A</td><td style="padding:4px 8px;"></td></tr>
                        <tr><td style="padding:4px 8px;">a1</td><td style="padding:4px 8px;">a</td><td style="padding:4px 8px;">Basic</td><td style="padding:4px 8px;">2</td></tr>
                        <tr><td style="padding:4px 8px;">a2</td><td style="padding:4px 8px;">a</td><td style="padding:4px 8px;">Pro</td><td style="padding:4px 8px;">3</td></tr>
                        <tr><td style="padding:4px 8px;">b</td><td style="padding:4px 8px;">root</td><td style="padding:4px 8px;">Line B</td><td style="padding:4px 8px;">5</td></tr>
                      </tbody>
                    </table>
                  </div>
                </div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script type="application/json" id="tm-spec">{"title":"Product Mix","nodes":[{"id":"root","parentId":null,"label":"All Products"},{"id":"a","parentId":"root","label":"Line A"},{"id":"a1","parentId":"a","label":"Basic","weight":2},{"id":"a2","parentId":"a","label":"Pro","weight":3},{"id":"b","parentId":"root","label":"Line B","weight":5}]}</script>
                <script>
                (function () {
                  var spec = JSON.parse(document.getElementById('tm-spec').textContent);
                  RikkaEdu.treemap(document.getElementById('tm-root'), spec);
                })();
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_relation_network",
            category = VisualCapabilityCategory.PROJECT_DOCS,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_relation_network_title,
            summaryRes = R.string.visual_cap_edu_relation_network_desc,
            syntaxSummary = "RikkaEdu.graph(el, { directed, layout, nodes, edges })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="rn-root">
                  <div style="overflow-x:auto;border:1px solid #cbd5e1;border-radius:8px;">
                    <table style="border-collapse:collapse;width:100%;font-size:12px;">
                      <thead><tr><th style="padding:4px 8px;text-align:left;">From</th><th style="padding:4px 8px;text-align:left;">To</th><th style="padding:4px 8px;text-align:left;">Label</th></tr></thead>
                      <tbody>
                        <tr><td style="padding:4px 8px;">ui</td><td style="padding:4px 8px;">svc_1</td><td style="padding:4px 8px;">calls</td></tr>
                        <tr><td style="padding:4px 8px;">ui</td><td style="padding:4px 8px;">svc_2</td><td style="padding:4px 8px;">calls</td></tr>
                        <tr><td style="padding:4px 8px;">svc_1</td><td style="padding:4px 8px;">svc_2</td><td style="padding:4px 8px;">sync</td></tr>
                        <tr><td style="padding:4px 8px;">svc_2</td><td style="padding:4px 8px;">svc_1</td><td style="padding:4px 8px;">ack</td></tr>
                        <tr><td style="padding:4px 8px;">ui</td><td style="padding:4px 8px;">ui</td><td style="padding:4px 8px;">self-check</td></tr>
                      </tbody>
                    </table>
                  </div>
                </div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script type="application/json" id="rn-spec">{"title":"Service Relations","directed":false,"layout":"auto","groups":[{"id":"app","label":"App"},{"id":"backend","label":"Backend"}],"nodes":[{"id":"ui","label":"Client UI","group":"app"},{"id":"svc_1","label":"Worker","group":"backend"},{"id":"svc_2","label":"Worker","group":"backend"},{"id":"iso","label":"Isolated Note","group":"app"}],"edges":[{"from":"ui","to":"svc_1","label":"calls","bidirectional":true},{"from":"ui","to":"svc_2","label":"calls"},{"from":"svc_1","to":"svc_2","label":"sync"},{"from":"svc_2","to":"svc_1","label":"ack"},{"from":"ui","to":"ui","label":"self-check"}]}</script>
                <script>
                (function () {
                  var spec = JSON.parse(document.getElementById('rn-spec').textContent);
                  RikkaEdu.graph(document.getElementById('rn-root'), spec);
                })();
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_compare",
            category = VisualCapabilityCategory.MEDIA_COMPARE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_compare_title,
            summaryRes = R.string.visual_cap_edu_compare_desc,
            syntaxSummary = "RikkaEdu.compare(el, { before, after, initial })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="cmp"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.compare('#cmp', {
                  title: 'Vector Filter Split',
                  before: { label: 'Original', svg: '<svg viewBox="0 0 240 120"><rect width="240" height="120" fill="#e2e8f0"/><circle cx="120" cy="60" r="36" fill="#94a3b8"/></svg>' },
                  after: { label: 'Enhanced', svg: '<svg viewBox="0 0 240 120"><rect width="240" height="120" fill="#dbeafe"/><circle cx="120" cy="60" r="36" fill="#2563eb"/></svg>' },
                  initial: 50
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_annotate",
            category = VisualCapabilityCategory.MEDIA_COMPARE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_annotate_title,
            summaryRes = R.string.visual_cap_edu_annotate_desc,
            syntaxSummary = "RikkaEdu.annotate(el, { svg|src, hotspots })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="ann"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.annotate('#ann', {
                  title: 'Chip Pinout',
                  svg: '<svg viewBox="0 0 240 120"><rect width="240" height="120" fill="#f1f5f9"/><rect x="70" y="30" width="100" height="60" rx="8" fill="#3b82f6"/></svg>',
                  hotspots: [
                    { x: 35, y: 50, label: 'VCC', detail: '3.3V regulated supply' },
                    { x: 65, y: 50, label: 'TX', detail: 'UART transmit pin' }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
        VisualCapabilityItem(
            id = "edu_gallery",
            category = VisualCapabilityCategory.MEDIA_COMPARE,
            renderKind = VisualCapabilityRenderKind.HTML_CARD,
            titleRes = R.string.visual_cap_edu_gallery_title,
            summaryRes = R.string.visual_cap_edu_gallery_desc,
            syntaxSummary = "RikkaEdu.gallery(el, { items })",
            requiredAssets = listOf("rikka-edu.min.js"),
            sampleContent = """
                <div id="gal"></div>
                <script src="${CARD_ASSET_BASE_URL}rikka-edu.min.js"></script>
                <script>
                RikkaEdu.gallery('#gal', {
                  title: 'Geometry Stages',
                  items: [
                    { title: 'Step 1', caption: 'Base triangle', svg: '<svg viewBox="0 0 200 100"><polygon points="30,80 100,20 170,80" fill="none" stroke="#2563eb" stroke-width="3"/></svg>' },
                    { title: 'Step 2', caption: 'Incircle', svg: '<svg viewBox="0 0 200 100"><polygon points="30,80 100,20 170,80" fill="none" stroke="#2563eb" stroke-width="3"/><circle cx="100" cy="56" r="24" fill="none" stroke="#10b981" stroke-width="2.5"/></svg>' }
                  ]
                });
                </script>
            """.trimIndent(),
            isAvailable = { it.enableHtmlCards },
        ),
    )

    fun byCategory(category: VisualCapabilityCategory?): List<VisualCapabilityItem> =
        if (category == null) items else items.filter { it.category == category }

    fun availability(
        item: VisualCapabilityItem,
        environment: VisualCapabilityEnvironment,
    ): VisualCapabilityAvailability = item.evaluateAvailability(environment)

    fun availableItems(environment: VisualCapabilityEnvironment): List<VisualCapabilityItem> =
        items.filter { availability(it, environment) == VisualCapabilityAvailability.READY }

    fun availableItems(settings: DisplaySetting): List<VisualCapabilityItem> =
        availableItems(VisualCapabilityEnvironment(settings, chartToolEnabled = null))
}
