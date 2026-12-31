# 增强型 Markdown 与原生可视化体系 · 第七批实施规划

2026-12-30 · **已完成验收**（[第七批验收](../verification/markdown-second-round-batch7-2026-12-30.md)）。基线 `2c0b8462be`。

原验收记录保留当时的测试范围。后续发现的差距、修正与待验项见[第七、八批复核](../verification/markdown-batch7-8-review-2026-12-30.md)。

承接第二轮已验收的[第五批验收](../verification/markdown-second-round-batch5-2026-12-30.md)与[第六批验收](../verification/markdown-second-round-batch6-2026-12-30.md)，本文档定义第二轮第三期工程——**第七批：表格绘图 2.0（本地轻量数据分析面板 + 原生图表交互取值 + 独立矢量/位图/表格导出）**，并为[第八批规划](plan-enhanced-markdown-batch8-2026-12-30.md)中的 6 种 P1 新图形与组合图预留统一的交互取值与 SVG 导出基座。

---

## 一、目标定位与承接关系

当前 [TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt) 已具备第五批落地的「默认单列 + `ColumnUnit` 单位冲突拦截 + 未知单位/百分比堆叠二次确认」，但仍受限于固定首列横轴、原序全量展示，以及静态无交互的原生 [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)。

第七批将现有面板升级为**不改原始 Markdown、不写回会话数据库的纯本地数据投影分析台**：

1. 打破首列锁定，允许用户自由指定任意列作横轴，并补齐双数值列散点图。
2. 增加稳定的排序（原序 / 升序 / 降序）、Top N 截断与起止行范围筛选，并在会话内存按表格指纹保持配置。
3. 为原生 Canvas 图表增加图例点击显隐系列、短按单点取值提示与长按拖拽跨系列对照准星。
4. 在面板内补齐独立导出与分享（SVG 纯矢量、PNG 位图、投影/原始 CSV），并复用第六批 [VisualFullscreenViewerDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/visual/VisualFullscreenViewerDialog.kt) 实现横竖屏大视野查看。

---

## 二、实施范围与模块设计

### 7A · 表格投影引擎、双列散点与会话记忆

1. **任意横轴列提取与多列数值兼容**（[MarkdownTableChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChart.kt)）：
   - 将表分析结构从固定“首列类目 + 其余数值列”扩展为通用表快照：保留全表原始行列文本、可用数值列清单及完整可读文本列索引。
   - **任意横轴列（类目图形）**：用户可从非空可读列中任选 1 列作 X 轴类目（支持文本列或数值列；选中数值列作横轴时，该列自动移出当前 Y 轴多选池），默认仍选第 0 列、Y 轴默认仅选第 1 个数值列。
   - 完整延续第五批 `ColumnUnit` 与 `evaluateSelection` 护栏：不同已知单位禁止同轴合绘与堆叠，同为未知单位多列合绘与百分比多列堆叠均需显式二次确认。
2. **双数值列散点图（`ChartStyle.Scatter`）**：
   - 当表中至少存在 2 个完整数值列时开放散点图入口：允许独立选择 `X 数值列` 与 `Y 数值列`（默认取前两个不同数值列；亦支持叠加与 Y 同 `ColumnUnit` 且非 X 的其他数值系列）。
   - X 轴与 Y 轴分别沿用各自 `ColumnUnit` 作为轴标题（例如横轴标 ms，纵轴标 MB），生成 `ChartPoint(x, y)`，**两轴无需同单位**，严格通过 `ChartModel` 对散点图的校验契约（仅填 `points`，不填 `x_axis.data`）。
3. **排序、Top N 与范围筛选投影（`TableChartProjection`）**：
   - 新增纯不可变投影配置与求值函数：
     - `sortOrder`：`ORIGINAL`（保持原行序）、`DESCENDING`（按主参考数值列降序）、`ASCENDING`（按主参考数值列升序），使用 Kotlin 稳定排序。
     - `topN`：`null`（全部）、`5`、`10`、`20`（排序后截取前 N 行）。
     - `rangeStart` / `rangeEnd`（1-based 闭区间，默认全范围）：在排序后或 Top N 后的行切片范围内再按起止行裁剪；若筛选后为空行，明确返回空子集提示而非报错崩溃。
   - 同步输出投影后的图表模型 `ChartModel` 与投影表格文本行，供界面绘图及 CSV 导出共用同一份数据投影。
4. **进程内会话记忆缓存（`TableChartSessionCache`）**：
   - 按表格指纹（规范化表头与行列摘要哈希）在进程内有界 `LruCache`（例如上限 32 张表）保留用户上次操作态：`axisColumnIndex`、`selectedValueColumns`、`style`、`sortOrder`、`topN`、`rangeStart`、`rangeEnd`、`hiddenSeriesIndices`。
   - 退出 `TableChartSheet` 再重开同一张表时自动恢复配置，**不落盘、不写入数据库、不污染聊天消息源码**。

### 7B · 原生图表图例显隐与点击/长按交互取值

1. **图例系列显隐切换**（[ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)、[ChartScale.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartScale.kt)）：
   - 在多系列且非 `LocalExportContext.current` 状态下，点击图例项可切换该系列的可见状态（被隐藏系列呈半透明并加删除线提示），**至少保留 1 个系列处于可见状态**（最后一个可见系列禁用隐藏或轻提示）。
   - 构造可见投影 `ChartModel` 传给 `ChartPlot` 重算自动值域刻度，**显式保留各系列的原始调色板颜色 `seriesColorArgb`**，避免隐藏前面系列后剩余系列颜色发生跳变。
   - 暴露可选回调/状态参数，供 `TableChartSheet` 纳入会话记忆（不影响聊天工具结果页默认调用方）。
2. **纯几何命中计算与点击/长按手势**（[ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt)）：
   - 抽取可单测的纯几何布局快照与命中函数 `hitTestChart(...)`（新建或同包集中实现，并在 `ChartHitTestTest.kt`（新）单元测试），覆盖柱状、堆叠柱状、折线、面积、阶梯、散点：
     - **短按点击**：命中最近或包含触点的数据点/柱段，显示高亮圆环/描边与精确读数条（类目名或坐标 `x`、系列名、精确格式化数值与单位；堆叠柱同时展示该段数值及所在堆叠合计）。再次点击空白处或同一位置收起。
     - **长按 / 长按横向拖动准星**：在长按触发后锁定横向手势查看当前 X 类目（或散点最近 X 截面）竖向辅助线，一次性显示同一类目下**全部可见系列**的对照数值及颜色色块，手指抬起后保留末次选中读数以便阅读（短按或切换图形时清除）。
   - **手势与导出红线**：普通纵向滑动面板或聊天列表时，**未进入长按激活态前严禁劫持 `detectDragGestures` 横纵向拖动事件**，确保滑动流畅；当 `LocalExportContext.current == true`（[BetterMarkdown.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt) 或 `BitmapComposer` 导出长图首帧）时一律不绘制交互提示条与高亮准星。

### 7C · 离线纯矢量 SVG 导出、PNG/CSV 独立导出与分析面板 2.0 UI

1. **纯离线矢量 SVG 导出器**（`app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartSvgExporter.kt`（新））：
   - 纯 Kotlin 实现 `exportChartToSvg(spec: ChartModel, theme: CardThemeColors, hiddenSeries: Set<Int> = emptySet()): String`：
     - 基于与 `ChartPlot` 同源的 `ChartScale` 数值计算坐标系、网格线、刻度标签、轴标题、柱条/折线/面积/阶梯/散点与底部图例，自动对全部标题、类目名与系列名执行 XML 转义。
     - 显式声明标准 SVG `xmlns` 与 `viewBox`，**严禁包含任何 `<script>`、事件属性或外链资源**，离线浏览器与矢量工具可直接打开。
2. **分析面板 2.0 UI 与独立导出/全屏联动**（[TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)）：
   - **紧凑顶部栏**：标题、全屏横屏查看按钮（复用 `rememberVisualReader` + `BitmapComposer` 生成洁净高宽视图并打开 [VisualFullscreenViewerDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/visual/VisualFullscreenViewerDialog.kt)）、导出溢出菜单（保存 PNG、分享 PNG、保存 SVG、分享 SVG、保存 CSV（当前投影）/ 复制或保存原表 CSV）与关闭按钮。
   - **交互控件区**：
     - 图形模式条（柱状 / 折线 / 面积 / 阶梯 / 堆叠柱 / 散点，含稳定 `testTag`）。
     - 横轴列选择器（切换文本/数值横轴；散点模式下分别选 X 数值列与 Y 数值列）。
     - 排序模式芯片（原序 / 降序 / 升序）与 Top N 切片芯片（全部 / Top 5 / Top 10 / Top 20），并支持可折叠的行范围筛选输入/微调；当开启排序或截断时展示清晰的当前投影摘要（例如「降序 · 前 5 / 共 12 行」）。
     - 保留第五批既有列多选区与未知单位/百分比堆叠二次确认卡（并补齐英/简中/繁中 `strings.xml`）。
   - 遵循 `ModalBottomSheet` + `Column` + `imePadding()` + `verticalScroll`，绝不在 `LazyColumn` 内嵌表单输入或触发 `AGENTS.md` IME 陷阱。
   - 对接 [BetterMarkdown.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt) 复用现有 `buildMarkdownTableCsv` 转义工具输出当前筛选投影 CSV。

---

## 三、合同红线

1. **原数据零修改**：一切横轴替换、双列散点、排序、Top N、范围筛选、系列隐藏与交互高亮均为瞬态视图投影；原表渲染、全文搜索、复制源码与 SQLite/Room 消息记录始终保持原样。
2. **第五批单位护栏零倒退**：异单位已知列在常规多列图形中继续禁止同轴合绘与堆叠（仅双数值列散点图明确允许两轴各自标示独立单位）；未知单位合绘与百分比堆叠二次确认状态随选列变动自动重置。
3. **滚动与导出零干扰**：点击/长按查值不得阻止外层面板或聊天列表的正常纵向滚动；PNG/长图/SVG 导出内容一律不含悬停准星、操作工具栏或临时提示框。
4. **全离线与工程纪律**：SVG 导出零脚本零外部请求；新字符串三语（en / zh / zh-rTW）对称；Gradle 串行执行并带 `--offline --max-workers=2 --console=plain`，未经明确授权绝不运行 `git push`。

---

## 四、分批交付顺序与验收矩阵

1. **Commit 0 · 规划文档状态更新**：审阅确认后更新本文件第 3 行为 `**已确认规划，实施中**` 并本地提交。
2. **子批 7A · 投影引擎、任意横轴、散点、排序筛选与会话记忆**：改动 `MarkdownTableChart.kt` 及扩充 `app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChartTest.kt`；放行：任意横轴、双数值列散点、排序/Top N/范围切片、空子集保底、单位护栏及会话记忆 LRU 单测全通过。
3. **子批 7B · 原生图表图例切换与点击/长按交互取值**：改动 `ChartCard.kt`、`ChartPlot.kt`、`ChartScale.kt`，新增 `app/src/test/java/app/androidrik/rikkahub/ui/components/charts/ChartHitTestTest.kt`（新）；放行：系列显隐保色不跳色、`hitTestChart` 6 类图形命中与长按对照读数单测全通过。
4. **子批 7C · 离线 SVG 导出、PNG/CSV 导出与分析面板 2.0 UI**：新增 `ChartSvgExporter.kt`（新）与 `app/src/test/java/app/androidrik/rikkahub/ui/components/charts/ChartSvgExporterTest.kt`（新），改造 `TableChartSheet.kt`、`BetterMarkdown.kt` 与三语 `strings.xml`；放行：SVG XML 闭合/转义/隐藏系列筛选单测、设置/IME 门禁及 `:app:compileDebugKotlin` 全通过。
5. **子批 7D · 全量回归与隔离实体机真机验收**：
   - 更新 `VisualizationDeviceTest.kt` 并新增分析面板 2.0 与图表交互的设备仪器化测试（`-PbackupIsolatedTests=true`），覆盖：切换非首列横轴、双数值列散点、降序 + Top 5 筛选、退出重开记忆恢复、点击隐藏图例重算轴域、点击/长按交互取值提示及截屏、SVG 与投影 CSV 生成内容校验及全屏横屏阅读页打开，全部真机截图拉取人工视觉检查。
   - 串行跑通 `npm test`、`:bettertext-markdown:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`、`:app:testDebugUnitTest` 及全部静态审计（`audit_ime_trap.py`、`audit_hardcoded_zh.py --strict`、`audit_docs_status.py`），产出 `docs/design/verification/markdown-second-round-batch7-2026-12-30.md`（新）后本地提交。
