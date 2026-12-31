# Markdown 第二轮深化 · 第七批验收

2026-12-30，基线 `2c0b8462be`。承接[第五批验收](markdown-second-round-batch5-2026-12-30.md)与[第六批验收](markdown-second-round-batch6-2026-12-30.md)，对应[第七批规划](../completed/plan-enhanced-markdown-batch7-2026-12-30.md)，后续演进见[第八批规划](../completed/plan-enhanced-markdown-batch8-2026-12-30.md)。

## 交付范围与提交链

- **7A · `39150eed1b`**：在 [MarkdownTableChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChart.kt) 中扩展表格投影引擎，支持自由切换任意文本或数值列作为横轴、双数值列散点图（允许异单位）、原序 / 升序 / 降序排序、Top N（5 / 10 / 20）与起止行范围切片，以及按表格指纹索引的进程内 `TableChartSessionCache` 会话记忆；沿用首列隐藏（`Spoiler`）脱敏逻辑与 `ColumnUnit` 冲突防护，新增 [MarkdownTableChartTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChartTest.kt)。
- **7B · `27f15e4348`**：在 [ChartInteraction.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartInteraction.kt)、[ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt) 与 [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt) 中新增原生图表图例系列切换（保持原系列配色，至少保留 1 个可见系列）、短按单点选中高亮与顶部取值栏，以及长按加水平拖拽的跨系列对照准星；导出/全屏快照通过 `LocalExportContext` 禁用交互，补充 [ChartHitTestTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/charts/ChartHitTestTest.kt)。
- **7C · `bd57029027`**：新增离线纯矢量 [ChartSvgExporter.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartSvgExporter.kt)（使用 `Locale.US` 数值输出与 XML 字符转义）及 [ChartSvgExporterTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/charts/ChartSvgExporterTest.kt)，在 [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt) 中落地数据分析面板 2.0，接入全屏阅读器与独立 PNG / SVG / 投影 CSV / 原始 CSV 保存或分享入口，并在 [CardImageExporter.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardImageExporter.kt) 中补充文本文件分享封装。
- **7D · 真机缺陷修复与验收用例**：新增 [TableChart2DeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/TableChart2DeviceTest.kt)。首轮真机跑测暴露三处实际缺陷并已同步修复：
  1. [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)：当多系列仅剩最后 1 个可见图例时，此前将 `onClick` 置空导致节点丢失 `Disabled` 无障碍语义；改为保留不可点击的 `clickable(enabled = false)`。
  2. [ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt)：静止长按松手后，`detectTapGestures`（无 `onLongPress`）可能继续触发 `onTap` 并把跨系列准星覆盖为单点取值；调整识别顺序并在单次手势内增加 `suppressNextTap` 保护。
  3. [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)：将表格异步解析、投影与全屏阅读状态迁回 `ModalBottomSheet` 内容体内，避免无数值表首帧在 `Hidden` 至 `Expanded` 锚点未初始化前切出提示文本触发显示抖动。

## 验证记录（最终修改后全部重跑通过）

- **离线 JVM 全量单测与测试源码编译**：
  - `:app:testDebugUnitTest --offline`：5,419 项运行、0 失败、0 错误、1 项跳过（既有 `@Ignore` 的 `PurgeCausalityExperimentTest.threeArmCausalityExperiment`）。
  - `:bettertext-markdown:testDebugUnitTest --offline`：64 项运行、0 失败、0 错误、0 跳过。
  - `scripts/card-libs` `npm test`：27 项通过、0 失败。
  - `:app:compileDebugAndroidTestKotlin --offline`：`BUILD SUCCESSFUL`。
- **静态审计与文档检查**：
  - `python scripts/audit_ime_trap.py`：`A=0`、`A'=0`。
  - `python scripts/audit_hardcoded_zh.py --strict`：门禁目录无新增。
  - `python scripts/audit_longfile.py`：800 行阈值命中 64 项（待裁决 52 / 已裁决 12），本批无新增跨线文件。
  - `python scripts/audit_docs_status.py` 与 `git diff --check` 通过。
- **实体机隔离验收（Android 15 · `23076RA4BC`）**：
  - 使用隔离包 `app.androidrik.rikkahub.backupverification.debug`（测毕立即卸载，`pm list packages` 清空），未覆盖日用应用。
  - [TableChart2DeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/TableChart2DeviceTest.kt)：3 项全部通过（13.058s），覆盖自由切换 `Vendor` 横轴 + 降序 Top 5、异单位 `Latency (ms)` vs `Memory (MB)` 散点图与会话记忆恢复、图例单选禁用保护、短按点选 + 长按准星多系列读数，以及 SVG 在禁用网络离线 `WebView` 渲染、投影 CSV 生成和全屏查看器退出流程。
  - [VisualizationDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/richtext/VisualizationDeviceTest.kt)：11 项全部通过（40.169s），验证与第 5、6 批无回归冲突。
  - 逐张查验生成的 5 张高分辨率截图（`batch7-sorted-top5.png`、`batch7-scatter.png`、`batch7-tap-readout.png`、`batch7-crosshair-readout.png`、`batch7-fullscreen-reader.png`）：坐标轴刻度、散点分布、蓝色双圈高亮环与 `Tue · Alpha: 44` 提示条、虚线准星与 `Wed / Alpha: 28 / Beta: 48` 读数条及全屏卡片快照均清晰无裁切或文字重叠。

## 未覆盖

- 未在真机系统文件选择器中实际落盘 SAF `.svg` / `.csv` 文件，也未实测系统分享目标页交接与图库 `MediaStore` 写入权限流。
- 本轮真机截图均为浅色主题竖屏快照，未在真机暗色主题与物理横竖屏旋转下重拍（纯数据投影逻辑已覆盖方向无关契约）。
- 未构建或安装正式 `Release` 包，也未接入在线大模型端到端流式会话测试。
