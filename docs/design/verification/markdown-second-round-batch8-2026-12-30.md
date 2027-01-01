# Markdown 第二轮深化 · 第八批验收

2026-12-30，基线 `b317d5c657`。承接[第七批验收](markdown-second-round-batch7-2026-12-30.md)，对应[第八批规划](../completed/plan-enhanced-markdown-batch8-2026-12-30.md)。

## 交付范围与提交链

- **规划确认 · `0d896792f6`**：更新[第八批规划](../completed/plan-enhanced-markdown-batch8-2026-12-30.md)实施状态。
- **8A · `f6ca43cea1`**：扩展 [ChartModel.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/charts/ChartModel.kt)、[ChartArguments.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/charts/ChartArguments.kt) 与 [ChartDisplayTool.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/ChartDisplayTool.kt)，新增 `horizontal_bar`、`pie`、`donut`、`stacked_percent_bar`、`radar` 与双轴 `combo` 契约、单系列/非负/维度上限及 `y2_axis` + `y_axis_index` 严格校验，同步扩展 [ChartTable.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartTable.kt) 与 [VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt)（29 项能力）及对应单测。
- **8B · `7e40973ad1`**：新增 [ChartPlotExtended.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlotExtended.kt)、[ChartSvgExporterExtended.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartSvgExporterExtended.kt) 与 [TableChartComboControls.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartComboControls.kt)，补齐 6 类 P1 图形原生 Canvas 绘制、交互命中、图例联动、离线 Chart.js Web 模板与纯离线矢量 SVG 导出，并在 [MarkdownTableChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChart.kt) 与 [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt) 中开放受控异单位双轴 `combo`（左柱右线）。
- **8C · `5b62f260f7`**：在 [MarkdownContainers.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownContainers.kt) 注册 `progress`、`ranking`、`sparkline`，强化 [MetricCards.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MetricCards.kt)（`[good]`/`[bad]` 显式语义标签与第 4 列趋势线/目标对比），新增 [DataVizContainers.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/DataVizContainers.kt) 与 [DataVizHtml.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/DataVizHtml.kt)，确保未闭合流式容器退避回普通表格、离线 HTML 导出内联 SVG 且对 `OFF`/`MODERATE`/`pureRequest` 提示词零改动，补充 [DataVizContainersTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/DataVizContainersTest.kt)。
- **8D · `3215b153d4`**：在 [DataTable.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/table/DataTable.kt) 增加 `drawCellBackground` 绘制回调并新增 [TableDataOverlay.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableDataOverlay.kt)，在 [BetterMarkdown.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt) 与 [TableFullscreenReaderDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableFullscreenReaderDialog.kt) 接入默认关闭的「数据视图」开关（导出上下文隐藏，启用后绘制零基线双向比例条与 `▲`/`▼` 列极值标识）；抽离共享行列构造使 `BetterMarkdown.kt` 回落至 789 行，新增 [TableDataOverlayTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/TableDataOverlayTest.kt)。
- **8E · 真机缺陷修复与验收用例**：新增 [Batch8DataVizDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/Batch8DataVizDeviceTest.kt)。真机回归与截图检查发现并修复三处实际问题：
  1. [MetricCards.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MetricCards.kt) 与 [DataVizContainers.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/DataVizContainers.kt)：Material3 `Text` 直接使用 `.em` 单位会导致深色截图中的变化率与备注文字（`-18%`、`On track`、`+16%` 等）过小；抽取共享 `metricCaptionStyle()` 按当前字号的 `sp`（`base * 0.86f`）计算后字号清晰可读。
  2. [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)：新增 6 个样式芯片后，下方排序与 `Top 5` 按钮下移导致原置于滚动区内的 `table-chart-projection-summary` 摘要滑出视口；改为固定置顶于标题栏下方滚动区外，并补充 `comboLineColumnIndices` 到 `ChartCard` 的 `key(...)`，饼图/环形图/雷达图芯片可用性改为基于筛选后行数计算。
  3. [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)：`<= 200` 行的表格改为在 `ModalBottomSheet` 首帧同步初始化投影数据与配置，消除 `nonNumericTableExplainsFallback` 弹窗打开动画途中由加载条切换为说明文字引起的高度重算抖动。

## 验证记录（最终修改后全部重跑通过）

- **离线 JVM 全量单测与测试源码编译**：
  - `:app:testDebugUnitTest --offline`：722 份套件共 5,495 项运行、0 失败、0 错误、2 项跳过（既有 `PurgeCausalityExperimentTest.threeArmCausalityExperiment` 与 Windows 环境下既有的 `StorageUsageManagerTest.symlinked directories are not followed`）。
  - `:bettertext-markdown:testDebugUnitTest --offline`：6 份套件共 65 项运行、0 失败、0 错误、0 跳过。
  - `scripts/card-libs` 执行 `npm test`：27 项通过、0 失败、0 跳过。
  - `:app:compileDebugAndroidTestKotlin --offline`：`BUILD SUCCESSFUL`。
- **静态审计与文档检查**：
  - `python scripts/audit_ime_trap.py`：`A=0`、`A'=0`。
  - `python scripts/audit_hardcoded_zh.py --strict`：门禁目录无新增。
  - `python scripts/audit_longfile.py`：800 行阈值命中 64 项（待裁决 52 / 已裁决 12），本批无新增跨线文件。
  - `python scripts/audit_docs_status.py` 与 `git diff --check` 通过。
- **实体机隔离验收（`23076RA4BC`）**：
  - 使用隔离包 `app.androidrik.rikkahub.backupverification.debug`（测毕卸载且 `pm list packages` 清空），未覆盖日用应用。
  - [Batch8DataVizDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/Batch8DataVizDeviceTest.kt)：3 项全部通过（11.287s），覆盖 6 类 P1 图形原生绘制与 SVG 导出、`combo` 离线 Chart.js `WebView` 双轴渲染、混合单位表格切换双轴组合图、未闭合流式容器退避、深色模式四类轻量组件渲染、离线 HTML 内联 SVG 导出，以及普通表格默认关闭、手动开启「数据视图」与导出隐藏校验。
  - [TableChart2DeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/TableChart2DeviceTest.kt)：3 项全部通过（13.375s）。
  - [VisualizationDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/VisualizationDeviceTest.kt)：11 项全部通过（39.456s）。
  - 逐张高分辨率审阅真机截图：`batch8-hbar.png`、`batch8-donut.png`、`batch8-radar.png`、`batch8-combo.png`、`batch8-containers-dark.png` 与 `batch8-table-dataview.png` 中坐标刻度、中心合计数、多维雷达网、双轴柱线、`sp` 语义变色文本、进度/排行条、迷你趋势线及负值零基线双向数据条与极值角标均清晰准确、列宽无畸变。

## 未覆盖

- 未在真机系统文件选择器中实际落盘 SAF `.svg` / `.csv` 文件，也未实测系统分享目标页交接与图库写入权限流。
- 除 `batch8-containers-dark.png` 外，6 类 P1 新图形与表格「数据视图」截图主要在浅色竖屏下抓取，未补拍物理横竖屏旋转及全屏表格阅读器开关同步的专项截图。
- 未构建或安装正式 `Release` 包，也未接入在线大模型执行真实流式工具调用与 Markdown 输出的端到端聊天会话测试。
