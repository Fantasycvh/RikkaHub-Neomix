# 增强型 Markdown 与原生可视化体系 · 第八批实施规划

2026-12-30 · **已完成验收**（[第八批验收](../verification/markdown-second-round-batch8-2026-12-30.md)）。承接[第七批验收](../verification/markdown-second-round-batch7-2026-12-30.md)（基线 `b317d5c657`）。

原验收记录保留当时的测试范围。后续发现的差距、修正与待验项见[第七、八批复核](../verification/markdown-batch7-8-review-2026-12-30.md)。 后续建议分为[第九批统计图与评分](plan-enhanced-markdown-batch9-2026-12-30.md)和[第十批流向、层级和关系](plan-enhanced-markdown-batch10-2026-12-30.md)。

在[第七批规划](plan-enhanced-markdown-batch7-2026-12-30.md)完成表格数据分析 2.0 与原生交互查值后，本文档定义第二轮第四期工程——**第八批：结构化图表 2.0（6 类 P1 新图形 + 双轴组合图）与轻量原生数据组件（指标增强、进度条、排行榜、迷你趋势图、表格数据条）**，全面补齐最初设计蓝图中数据表达能力的核心缺口。

---

## 一、已确认决策与实施目标

1. **P1 结构化图形全覆盖**：`chart_display` 与表格绘图面板扩充 6 种高频图形：
   - **横向条形图**（`horizontal_bar`）：适合模型榜单、中文长标签排行；
   - **饼图**（`pie`）与 **环形图**（`donut`）：适合构成占比与资源分配；
   - **百分比堆叠柱状图**（`stacked_percent_bar`）：展示各方案在同一类目下的 100% 构成比例；
   - **雷达图**（`radar`）：多维能力/评测对比；
   - **组合图**（`combo`）：柱状系列与折线系列叠加展示。
   - **作用域边界**：P2 图形（热力图、直方图、箱线图、气泡图、瀑布图）与 P3 图形留待后续批次，本批不混入。
2. **组合图（`combo`）可选双 Y 轴策略**：
   - 支持可选右 Y 轴（`y2_axis` 与系列可选 `y_axis_index`），允许柱状系列与折线系列分属不同单位和量级（如左侧柱表示请求量、右侧折线表示延迟 ms）；未配置 `y2_axis` 时默认单 Y 轴同单位。
3. **普通 Markdown 表格内嵌数据条与极值高亮**：
   - **默认关闭**：保持聊天正文中普通 Markdown 表格干净克制；在表格顶栏提供可手动切换的轻量「数据视图」开关，按需在当前表格叠加以零线为基准的数据条与列最大/最小值提示，关闭或长图导出时恢复纯净表格。

---

## 二、实施范围与模块设计

### 8A · `ChartModel` 向后兼容契约扩展与工具协议

1. **数据契约扩展**（[ChartModel.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/charts/ChartModel.kt)、[ChartArguments.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/charts/ChartArguments.kt)）：
   - `ChartStyle` 新增 6 种枚举成员：
     - `HorizontalBar("horizontal_bar")`
     - `Pie("pie")`
     - `Donut("donut")`
     - `StackedPercentBar("stacked_percent_bar")`
     - `Radar("radar")`
     - `Combo("combo")`
   - 新增辅助类型：
     - `enum class ChartSeriesKind(val wireName: String) { Bar("bar"), Line("line") }`
     - `ChartModel` 新增可选字段 `val y2Axis: ChartAxis? = null`（仅 `Combo` 允许；其余图形出现 `y2_axis` 时由 `rejectUnknownFields` 显式拒绝）。
     - `ChartSeries` 新增可选字段 `val kind: ChartSeriesKind? = null`（仅 `Combo` 允许：`bar` 或 `line`）与 `val yAxisIndex: Int = 0`（仅 `Combo` 允许：`0` 为左轴，`1` 为右轴，不可指向未声明的 `y2_axis`）。
   - **分类型严格校验**（保持 `rejectUnknownFields` 与 `±1e300` 有限数值安全界）：
     - `horizontal_bar`：与垂直 `bar` 对称，至少 1 个 `values` 系列，数值均从 0 起算，拒绝 `min`/`max` 与对数刻度（注意横向布局中类目属于纵排、数值沿横轴，协议层沿用 `x_axis.data` 作类目、`y_axis` 作数值轴定义以保持全图表模型与表格转换口径统一，避免模型混淆字段）。
     - `pie` / `donut`：仅接受 **1 个系列**（1..24 个切片），全部数值须 `>= 0` 且总和 `> 0`，拒绝多系列、负值、全零及对数轴/`min`/`max`。
     - `stacked_percent_bar`：至少 **2 个等长系列**（各自 1..`MAX_SERIES_POINTS`），全部数值须 `>= 0`，且每一类目下标的列向总和须 `> 0`（避免 0/0 除零），固定映射 0%–100% 线性坐标。
     - `radar`：支持 1..6 个等长系列，类目维度（`x_axis.data` 与系列长度）限定 `3..16`，数值可配 `y_axis.max`（默认由数据自动取整上界），禁止负值（或默认非负起点 0）与对数刻度。
     - `combo`：允许 `2..MAX_SERIES` 个等长非空 `values` 系列，每个系列可显式标 `kind = "bar" | "line"`（若均省略默认第 1 个为柱、其余为线，或明确校验须至少包含 1 柱与 1 线）；柱系列默认强制线性且含 0 基线，折线系列若指向 `y_axis_index = 1` 且已定义 `y2_axis`，允许对 `y2_axis` 独立配置线性/对数与范围（右轴无点引用时拒绝或明确约束）；所有既有 6 类旧图形输入输出契约 **100% 不变**。
2. **工具 schema、数据表降级与能力库同步**（[ChartDisplayTool.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/ChartDisplayTool.kt)、[ChartTable.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartTable.kt)、[VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt)、[VisualCapabilityCatalogTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalogTest.kt)）：
   - 更新 `buildChartDisplayTool` 描述与 JSON Schema（补充 `y2_axis`、系列 `kind` / `y_axis_index` 及 6 种新 `style` 枚举与适用条件）；补充提示：`combo` 仅在确实需要柱+线同图或不同量纲对照时使用 `y2_axis`。
   - 升级 `ChartTable.buildTableData`：
     - 饼图/环形图与百分比堆叠柱状图额外计算百分比占比列供读表；
     - 双轴 `combo` 在表头标注各系列所属轴（`左轴` / `右轴` 与单位）。
   - 同步更新能力库 `chart_display_tool` 说明与补充示例，并通过全量契约测试验证。

### 8B · 原生/Web 双端渲染、SVG 导出与表格面板接入

1. **原生 Canvas 绘图、交互与 SVG 导出**（[ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt)、[ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)、[ChartScale.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartScale.kt)、`ChartSvgExporter.kt`（新））：
   - **`horizontal_bar`**：左侧留出截断省略的类目名称列，横向绘制正/负双向圆角柱与顶部数值刻度网格；`chartHeightDp` 随类目数量和每行系列数动态增长，避免移动端标签拥挤。
   - **`pie` / `donut`**：居中正圆扇区与内空环（环形图居中展示合计与焦点切片占比），外围标注切片百分比/引线并在空间紧张时自动收敛为底部图例对照，保证零文字重叠。
   - **`stacked_percent_bar`**：对每个类目内部按 `value / categorySum * 100.0` 精确归一化渲染 0%–100% 满格堆叠柱，交互取值同时展示原始值与实际百分比。
   - **`radar`**：同心正多边形蛛网（3..16 边）与径向维度标签（留足四向边界，截断超长标签），按系列半透明填充与描边叠加，交互点击按最近顶点或类目弹出全维度系列对比。
   - **`combo`**：先绘制全部 `bar` 系列（对应左轴或同轴），再叠加绘制 `line` 系列与点标记防止折线被柱条遮挡；存在 `y2_axis` 时右侧绘制独立刻度与单位标题（若某侧通过图例隐藏掉所有归属系列，平滑降级隐藏该侧空刻度）。
   - 同步扩展 `hitTestChart(...)`、`ChartCard` 图例显隐（饼/环形图点击图例可高亮对应扇区，多系列雷达/百分比堆叠/组合图可显隐系列）及 `ChartSvgExporter` 纯离线 SVG 生成。
2. **离线 Web 端（Chart.js）与导出对称**（[ChartWebDocument.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartWebDocument.kt)、[ChartWebTemplate.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartWebTemplate.kt)、[ExportChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportChart.kt)）：
   - 继续恪守 **`C1` 纯 JSON 注入安全边界**：所有归一化数据与轴配置在 Kotlin 侧构造完成，`CHART_SCRIPT` 仅消费 inert JSON 驱动 `chart.umd.min.js`：
     - `horizontal_bar` -> `bar` + `indexAxis: 'y'`；
     - `pie` / `donut` -> `pie` / `doughnut` + 外置图例与百分比数据提示；
     - `stacked_percent_bar` -> Kotlin 侧预先计算归一化百分比值与原始值数组，Web 端固定 0–100% 堆叠绘制，保证与原生小数精度一致；
     - `radar` -> `radar` 刻度与填充；
     - `combo` -> mixed datasets（各 dataset 自带 `type: 'bar' | 'line'` 与 `yAxisID: 'y' | 'y1'`）。
   - 任何 Web 构建或运行时异常自动回退原生 `ChartCard` 与 `ChartTable`。
3. **表格绘图面板接入 6 种新图形与异单位双轴 `combo`**（[MarkdownTableChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChart.kt)、[TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)）：
   - 根据当前勾选列数、正负性与类目维度智能开放可用新图形（不满足前置条件时芯片置灰提示原因）：
     - 单列/多列 -> 开放 `horizontal_bar`；
     - 单列全非负且总和 > 0（不超过 24 行）-> 开放 `pie` 与 `donut`；
     - 同单位 >= 2 列全非负且各行和 > 0 -> 开放 `stacked_percent_bar`（仍沿用第五批占比确认，或本身语义即构成归一化时明确说明）；
     - 3..16 行全非负且同单位 -> 开放 `radar`。
   - **异单位可控入口（仅限 `combo` 双轴）**：当用户在表格绘图面板显式切换至 `组合图` 时，解除单一单位锁定，允许用户勾选分别对应左柱（单位 A，如请求数）与右线（单位 B，如毫秒）的两组列并生成双 Y 轴 `combo` 模型；普通柱状/折线/面积/阶梯/堆叠柱仍严格维持第五批异单位禁止同轴红线。

### 8C · 轻量原生数据组件与 `::: metrics` 增强

1. **容器注册与纯文本/HTML 解析兼容**（[MarkdownContainers.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownContainers.kt)、[StructuredBlocks.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/StructuredBlocks.kt)）：
   - `BLOCK_CONTAINERS` 扩展增加 `"progress"`、`"ranking"`、`"sparkline"`；保持未闭合容器、多气泡模式不拆断与超限自动降级回普通表格的既有契约。
   - **沿用“紧凑小表格”统一语法底座**：所有新数据组件均以容器内单个标准 Markdown 表格作为唯一数据源，模型无需记忆复杂的专用 YAML/JSON DSL，即使在其他客户端降级仍可读为干净表格。
2. **四类轻量原生组件规范**（[MetricCards.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MetricCards.kt)、`app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/DataVizContainers.kt`（新））：
   - **`::: metrics` 增强（完全向后兼容既有 2/3 列表格）**：
     - 现有 2 列（名称 / 数值）与 3 列（名称 / 数值 / 变化说明）行为 100% 不变；
     - 可选支持第 4 列为迷你趋势序列（逗号分隔 3..30 个数字）或目标对比（如 `目标 15,000`），卡片底部自动绘制轻量原生 Sparkline 折线；
     - 第 3 列变化文本支持显式语义尾缀或括号标签 `[good]` / `[bad]`（如 `-18% [good]` 表示延迟下降为正向绿色，`+5% [bad]` 表示错误率上升为负向红色），未显式标记时延续中性配色，绝不自作主张猜正负利好。
   - **`::: progress`（百分比进度与分布条）**：接受闭合容器内的 2 或 3 列表格（项目名 / 进度值或分式如 `72%` 或 `860/1000` / 可选右注），最多 20 行；原生绘制柔和进度轨道、填充比例与目标状态标签。
   - **`::: ranking`（排行榜）**：接受闭合容器内的 2 或 3 列表格（名称 / 数值 / 可选辅助标签），最多 20 行，**严格保留表格原有行序**不重排，前缀渲染 `01`、`02`、`03`… 排名徽章与相对最大值比例条（支持全非负列）。
   - **`::: sparkline`（迷你趋势条卡片）**：接受闭合容器内的 2..4 列表格（指标名 / 当前值 / 逗号或空格分隔的 3..60 个趋势数值 / 可选变化），最多 12 行，以紧凑网格呈现折线轮廓、起止值/极值参考点。
3. **离线导出与模型克制引导**（[MarkdownHtml.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownHtml.kt)、[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt)、[VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt)）：
   - `MarkdownHtml.kt` 为 `metrics`（增强第 4 列与趋势 SVG）、`progress`、`ranking`、`sparkline` 生成内联自包含 CSS 与静态内联 `<svg>`，确保单文件 HTML 导出、打印与 `BitmapComposer` PNG 导出一致。
   - `PromptAssembly.kt` 仅在 `markdownVisualGuidanceMode == RICH` 且 `groups.dataMetrics == true` 时补充 `::: progress`、`::: ranking`、`::: sparkline` 简短用法；`OFF` 档、`MODERATE` 档与 `pureRequest` 前缀缓存零变化。
   - 能力库注册对应条目并配齐全套真实解析器契约单测。

### 8D · 普通 Markdown 表格内嵌数据条与极值高亮（默认关闭）

1. **顶栏轻量切换与纯视图投影**（[BetterMarkdown.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt)、[DataTable.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/table/DataTable.kt)、[TableFullscreenReaderDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableFullscreenReaderDialog.kt)）：
   - 在非流式且 `table.toTableChart()` 检出至少 1 个完整数值列的普通表格顶栏，于现有「转图表」图标旁新增默认关闭的「数据视图」切换图标（全屏表格阅读弹窗 `TableFullscreenReaderDialog` 内同步提供）。
   - **默认关闭**：普通对话里表格维持原本清爽排版，不自动叠加彩色条或角标。
   - 用户手动开启当前表格的「数据视图」后：
     - 基于 `toTableChart()` 提取好的纯数值列归一化范围：全非负列从左起绘制柔和主题色底条；包含负值的列以零线基准左右双向着色（不遮盖选中文本与文字对比度）；
     - 为每个数值列（行数 ≥ 2 且最大值 ≠ 最小值）用微小角标/高对比指示标记列最大值与最小值；
     - 在导出上下文 `LocalExportContext.current == true` 保持纯净原表或按视图状态一致（不带顶栏操作按钮）。
   - 全部状态仅随当前列表组合记忆，不改写 Markdown 源文与数据库。

---

## 三、合同红线

1. **向后兼容零破坏**：既有 6 种 `chart_display` 图形（`line`、`bar`、`scatter`、`area`、`step`、`stacked_bar`）的参数结构与行为、既有 2/3 列 `::: metrics` 与 `DEFAULT OFF` 模型前缀缓存 100% 保持一致；未知字段依旧在 `ChartModel.parse` 中严格拒绝。
2. **双轴安全边界**：`combo` 仅允许最多左/右两个数值轴；右轴仅支持 `line` 系列，严禁静默混入第 3 个量纲或对饼/雷达/堆叠柱开放双轴；单轴柱/折组合时仍优先要求同单位或显式单柱多线对齐。
3. **流式稳定与容器退避**：`progress`、`ranking`、`sparkline` 与增强型 `metrics` 在流式尚未闭合或格式不合时必须平滑显示常规 Markdown 表格，绝不在卡片与源码间反复闪烁跳动。
4. **表格克制原则**：普通 Markdown 表格内嵌数据条与极值标记默认关闭，只靠用户手动点开切换；严格遵守 `C1` 纯 JSON Web 注入、全离线执行与 `git push` 禁令。

---

## 四、分批交付顺序与验收矩阵

1. **Commit 0 · 规划文档状态更新**：审阅确认后更新本文件第 3 行并本地提交。
2. **子批 8A · `ChartModel` 契约扩展、协议与能力库**：改动 `ChartModel.kt`、`ChartArguments.kt`、`ChartDisplayTool.kt`、`ChartTable.kt`、`VisualCapabilityCatalog.kt` 及对应单测；放行：6 类新图形全套合法/非法参数、双轴 `combo`、旧图形零回归与能力库契约全绿。
3. **子批 8B · 双端渲染、SVG 导出与表格面板集成**：改动 `ChartPlot.kt`、`ChartCard.kt`、`ChartScale.kt`、`ChartSvgExporter.kt`、`ChartWebDocument.kt`、`ChartWebTemplate.kt`、`ExportChart.kt`、`MarkdownTableChart.kt`、`TableChartSheet.kt` 及对应单测；放行：SVG 导出、Web JSON payload 与双轴异单位受控 `combo` 单测全绿。
4. **子批 8C · 轻量原生数据组件（`metrics` 增强 / `progress` / `ranking` / `sparkline`）与 HTML 导出**：改动 `MarkdownContainers.kt`、`StructuredBlocks.kt`、`MetricCards.kt`、新增 `DataVizContainers.kt`（新）、改动 `MarkdownHtml.kt`、`PromptAssembly.kt` 与三语 `strings.xml`；放行：BetterText 容器解析、流式闭合前退避、HTML 导出含自包含 SVG 与 `PromptAssemblyTest` 逐字节校验全通过。
5. **子批 8D · 普通表格手动「数据视图」开关**：改动 `BetterMarkdown.kt`、`DataTable.kt`、`TableFullscreenReaderDialog.kt` 与三语 `strings.xml`；放行：默认关闭校验、双向零线比例计算与极值计算单测全绿。
6. **子批 8E · 全量回归与隔离实体机真机验收**：
   - 在隔离测试包（`-PbackupIsolatedTests=true`）实测并拉取截图人工核对：① `horizontal_bar`、`pie`、`donut`、`stacked_percent_bar`、`radar` 与双轴 `combo` 的原生 Canvas 渲染、离线 Chart.js Web 渲染、SVG 导出与表格异单位双轴切换；② 增强 `metrics`（含趋势线与 `[good]`/`[bad]` 变色）、`progress`、`ranking`、`sparkline` 在深浅色、流式未闭合降级与离线 HTML/PNG 导出；③ 普通表格默认纯净外观与手动点击切换后的数据条和极值高亮。
   - 串行跑通 `npm test`、`:bettertext-markdown:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`、`:app:testDebugUnitTest` 及全部静态审计（`audit_ime_trap.py`、`audit_hardcoded_zh.py --strict`、`audit_docs_status.py`），产出 `docs/design/verification/markdown-second-round-batch8-2026-12-30.md`（新）后本地提交。
