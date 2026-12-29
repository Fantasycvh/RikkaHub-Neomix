# 增强型 Markdown 与原生可视化体系 · 第五批实施规划

2026-12-29 · **已实施**，见[第五批验收](../verification/markdown-second-round-batch5-2026-12-30.md)。基线 `cc6440cb78`。

基于前四批已落地的语义标注、结构化知识、数据图表及交互教学体系（[第一批规划](plan-enhanced-markdown-batch1-2026-12-29.md)、[第四批验收](../verification/markdown-interactive-batch4-2026-12-29.md)），本文档定义第二轮深化的首期工程——**第五批：能力库契约修正、表格单位护栏与模型引导能力组解耦**，为后续的[第六批规划](plan-enhanced-markdown-batch6-2026-12-29.md)奠定准确契约与配置基础。

## 一、已确认决策与实施目标

1. **第二轮推进节奏**：先将第五批、第六批形成完整规划文档供人工审阅，确认后再开始编写代码；实施阶段先完成并真机验收第五批，再推进第六批。
2. **表格绘图单位护栏口径**：
   - 面板打开时默认仅选第 1 个数值列（单列优先），由用户主动勾选参与合绘的列。
   - **不同已知单位一律禁止同轴合绘与堆叠**（如 ms 与 MB、token/s 与百分比）。
   - 同为未知单位的多列，需由用户勾选后经过二次确认再允许合绘（同样禁止跨已知/未知混搭）。
   - 百分比多列选择堆叠柱状图时，需经用户明确确认数据属于同一整体构成占比；若出现负值或行和超过 100%，额外提示不可按 100% 构成解读。
3. **模型引导设置落点**：
   - 在 **外观 → 排版与渲染 → 代码显示设置** 卡片组内新增独立的「可视化引导」弹窗入口，统一管理总引导档位（关闭 / 适度 / 丰富 / 自定义）与 5 个能力组独立开关。
   - 原 [CalloutStyleCustomSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/CalloutStyleCustomSheet.kt) 回归纯样式配置，不再承载模型引导开关。

---

## 二、实施范围与模块设计

### 5A · 可视化能力库协议修正、真实图表渲染与全量契约测试

1. **修正示例协议与三态可用性判定**（[VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt)、[LocalTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/LocalTools.kt)）：
   - 将 `chart_display_tool` 的 `sampleContent` 从非法结构（`categories` 字段，会被 [ChartModel.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/charts/ChartModel.kt) 的 `rejectUnknownFields` 严格拒绝）替换为严格合规的 v1 参数 JSON，包含合法的 `style`、`title`、`x_axis.data`、`y_axis.title` 与 `series`。
   - 保留现有 `availableItems(displaySetting)` 纯兼容入口（默认显示配置单参判定），并新增能力可用性三态解析（如 `VisualCapabilityStatus`：`READY` / `DISABLED` / `NEEDS_ASSISTANT_TOOL`）：
     - 当结合当前活跃助手评估 `chart_display_tool` 时，显式核查该助手是否启用了 `LocalToolOption.ChartDisplay`；未传入助手上下文或助手未开启该工具时，返回 `NEEDS_ASSISTANT_TOOL`，不再固定标注为已就绪。
2. **设置页能力库接入真实 `ChartCard` 预览与当前助手感知**（[VisualCapabilityCatalogSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/VisualCapabilityCatalogSheet.kt)、[SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)）：
   - 由排版与渲染页传入当前活跃助手实例（从设置中的当前选中助手解析 `LocalToolOption` 状态）。
   - `VisualCapabilityRenderKind.CHART_TOOL` 展开预览不再回退成普通 `MarkdownBlock` 源码块，改为通过 `ChartModel.parse(item.sampleContent)` 解码后直接渲染真实原生 [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)；同时保留「查看/复制参数 JSON」动作，便于用户排查工具入参格式。
   - 为 `NEEDS_ASSISTANT_TOOL` 状态提供明确三语徽章与提示文本（提示前往对应助手的本地工具设置启用「图表展示」）。
3. **全量 26 条目自动化契约测试**（[VisualCapabilityCatalogTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalogTest.kt)）：
   - 遍历 `VisualCapabilityCatalog.items` 全部条目，逐项按 `renderKind` 验证真实解析链：
     - `MARKDOWN`：调用真实 `MarkdownParser` 确认产出非空预期节点（Callout、`steps`/`timeline`/`tabs`/`compare`/`details`、`metrics`、文件树、公式等）；`table_to_chart` 条目额外验证经 `Table.toTableChart()` 返回非 null。
     - `CHART_TOOL`：调用真实 `ChartModel.parse()` 必须返回 `ChartParseResult.Success`。
     - `MERMAID`：校验闭合三反引号围栏及合规图表头。
     - `HTML_CARD`：延续本地资产白名单、`CARD_ASSET_BASE_URL` 及禁用词检查，确保全部 26 条目无失效或过期协议示例。

### 5B · 表格绘图单位识别与多列合绘/堆叠护栏

1. **单位元数据提取与纯逻辑校验**（[MarkdownTableChart.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChart.kt)）：
   - 为 `NumericColumn` 增加结构化单位 `ColumnUnit`：
     - `Percent`：整列数值均带 `%` 或 `％`。
     - `Known(canonical, displayLabel)`：在 `%` 之外，仅当表头结尾或中英文括号内包含明确常见单位标记时保守识别并归一化（如 `(ms)`、`（秒）`/`(s)`、`(KB)`/`(MB)`/`(GB)`、`(token/s)`、`(℃)`、`(元)`/`(USD)`/`($)` 等）；无法可靠判断时一律归入 `Unknown`，**严禁隐式单位换算或猜测统计口径**。
     - `Unknown`：普通数值且无明确表头单位标记。
   - 提供纯函数组合评估 `evaluateSelection(selected: List<NumericColumn>, style: ChartStyle, confirmUnknownCombine: Boolean, confirmPercentStack: Boolean)`：
     - **单列选择**：始终直接允许绘制 `Bar`、`Line`、`Area`、`Step`（`StackedBar` 与 `Scatter` 在此模式下不适用）。
     - **异单位拦截**：勾选多个列时，若出现 2 种以上 `Known` 单位，或 `Known`/`Percent` 与 `Unknown` 混选，直接返回拒绝状态，**禁止同轴合绘与堆叠**。
     - **同已知非百分比单位（>1 列）**：允许普通合绘（`Bar`、`Line`、`Area`、`Step`）及同单位数量加和 `StackedBar`。
     - **全为 `Unknown` 单位（>1 列）**：在 `confirmUnknownCombine == false` 时返回「待确认未知单位合绘」拦截状态；用户显式确认后放行常规合绘（默认仍建议优先单列或核对量纲一致）。
     - **全为 `Percent` 单位（>1 列）**：常规 `Bar`/`Line`/`Area`/`Step` 可同轴展示（纵轴标 `%`）；切换 `StackedBar` 且 `confirmPercentStack == false` 时要求用户确认数据属于同一整体构成占比，若存在负数或行和超过 100% 时额外附带警告。
   - 在 `app/src/test/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownTableChartTest.kt`（新）全面锁住单位识别边界、异单位禁止合绘/堆叠、未知单位二次确认及百分比堆叠校验。
2. **表格绘图面板交互升级**（[TableChartSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/TableChartSheet.kt)）：
   - 默认初始仅勾选第 1 个可用数值列；列芯片展示列序号、列名与已识别单位徽标。
   - 改为多选语义：与当前已选列存在已知单位冲突的候选列置灰禁用并展示简洁提示；允许用户点击切换单列或取消冲突列后勾选目标同单位列。
   - 当选中状态触发 `confirmUnknownCombine` 或 `confirmPercentStack` 时，面板顶部清晰显示警告说明与「确认继续 / 改回单列」操作按钮，确认前不强行渲染误导性合绘图。
   - 所有选择与确认态仅驻留当次面板记忆体，不改写原始 Markdown 文本或历史消息数据库。

### 5C · 模型引导能力组解耦与独立设置弹窗

1. **能力组持久化模型与默认兼容**（[DisplaySettings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt)）：
   - 新增 `@Serializable data class VisualGuidanceGroups`：
     - `callouts: Boolean = true`（语义标注：Callout / Alert / 折叠说明）
     - `structured: Boolean = true`（结构化知识：`steps` / `timeline` / `tabs` / `compare` / `details` / `tree`）
     - `dataMetrics: Boolean = true`（数据与指标：`metrics` 与 `chart_display` 路由引导）
     - `interactiveEdu: Boolean = true`（交互教学：`rikka-edu.min.js` `RikkaEdu`）
     - `htmlSvgCards: Boolean = true`（通用 HTML / SVG / 理科绘卡能力 `VISUAL_LIBRARY_HINT`）
   - 在 `DisplaySetting` 增加字段 `val visualGuidanceGroups: VisualGuidanceGroups = VisualGuidanceGroups()`，依托 `JsonInstant` 的 `ignoreUnknownKeys` 与默认全 `true` 实现旧配置零迁移兼容。
   - 原 `markdownVisualGuidanceMode`（默认 `OFF`）、`enableVisualCardGuidance`（默认 `false`）及助手级别 `Assistant.visualCardGuidanceMode`、`Assistant.pureRequest` 完整保留。
2. **提示词拼装解耦与前缀缓存逐字节守恒**（[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt)、[PromptInspector.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptInspector.kt)）：
   - **解除 `PLAIN` 连坐**：仅当 `markdownVisualGuidanceMode != MarkdownVisualGuidanceMode.OFF` 时进入 Markdown 引导拼装；`calloutStyle == CalloutStyle.PLAIN` **仅屏蔽标注组（`callouts`）**，不再阻断 `structured` 与 `dataMetrics` 组的注入。
   - `CHART_ROUTING_HINT`（当偏好 Web 图表且模型具备工具与 `chart_display` 时）仅在开启 `dataMetrics` 组时附加，确保关闭数据类引导后工具路由提示同步收口。
   - `VISUAL_CARD_HINT` 分段受 `htmlSvgCards` 与 `interactiveEdu` 分别控制（且仍严格受 `resolveVisualCardGuidance` 控制）；当启用卡片且关闭 `htmlSvgCards`、仅开 `interactiveEdu` 时，仍保留基础沙箱资产/禁止外部 CDN 前缀约束并仅附带 `VISUAL_INTERACTIVE_KIT_HINT`，防止模型生成违法外链。
   - **逐字节前缀缓存契约**：在默认 `visualGuidanceGroups = VisualGuidanceGroups()`（全 `true`）且 `calloutStyle != CalloutStyle.PLAIN` 时，产出的 `VISUAL_CARD_HINT` 与 `MARKDOWN_VISUAL_HINT` 文本与现有基线逐字符完全一致，不破坏存量前缀缓存与既有单测断言。
   - 更新 [PromptAssemblyTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/PromptAssemblyTest.kt) 覆盖：全开逐字节恒等、`PLAIN` 下保留 `steps`/`metrics` 仅关闭 Callout、仅开交互教学 / 仅关闭某一组、以及 `pureRequest` 短路。
3. **设置页独立「可视化引导」弹窗与三语索引**（`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/VisualGuidanceSheet.kt`（新）、[SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)、[CalloutStyleCustomSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/CalloutStyleCustomSheet.kt)、[SettingSearchIndex.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndex.kt)）：
   - 在 **外观 → 排版与渲染 → 代码显示设置** 卡片组新增「可视化引导」设置项（紧邻「语义标注外观」与「可视化能力库」），点击打开 `VisualGuidanceSheet`（内部遵守 `Column` + `imePadding()` + `verticalScroll`，遵循 `AGENTS.md` IME 与 `CardGroup` `supportingContent` 规范）。
   - `VisualGuidanceSheet` 包含：Markdown 引导总档位（关闭 / 适度 / 丰富）、HTML/交互卡片引导开关，以及上述 5 个能力组开关（各开关受总开关启用状态约束并附带清晰说明）。
   - 从 `CalloutStyleCustomSheet` 移除引导档位单选行，保留样式预览、外观切换、圆角/背景透明度/折叠策略调整。
   - 在 `app/src/main/res/values/strings.xml`、`values-zh/strings.xml`、`values-zh-rTW/strings.xml` 补齐全部三语字符串键，并更新设置搜索索引。

---

## 三、合同红线

1. **前缀缓存零回归**：默认全开配置下 `PromptAssembly` 系统提示词输出与当前基线 `cc6440cb78` 逐字节一致；`pureRequest`、`enableHtmlCards = false`、助手覆写优先级维持不变。
2. **协议与能力库真实性**：能力库新增任何条目或修改示例时，必须有 `VisualCapabilityCatalogTest` 真实解析器校验兜底，绝不允许“示例能预览但模型照写必报错”的契约漂移。
3. **数据保真底线**：表格单位识别不做跨单位换算与推测；原始 Markdown、表格内容、CSV 导出与数据库消息历史永不因面板交互而改写。
4. **门禁与工程纪律**：全部设置页面新增项遵循三语对称与 `audit_hardcoded_zh.py --strict`；遵守 `AGENTS.md` IME 与 `ListItem` 规则，通过 `audit_ime_trap.py` 与 `audit_docs_status.py`；Gradle 串行执行且未经明确授权绝不运行 `git push`。

---

## 四、分批交付顺序与验收矩阵

1. **Commit 0 · 第五批与第六批规划文档**（已确认）。
2. **子批 5A · 能力库协议修正与全量契约测试**：改动 `VisualCapabilityCatalog.kt`、`VisualCapabilityCatalogSheet.kt`、`SettingAppearanceTypographyPage.kt`、`VisualCapabilityCatalogTest.kt` 与三语字符串；放行：`VisualCapabilityCatalogTest` 与设置页编译 + 门禁通过。
3. **子批 5B · 表格单位识别与多列合绘护栏**：改动 `MarkdownTableChart.kt`、`TableChartSheet.kt`、`MarkdownTableChartTest.kt`（新）与三语字符串；放行：单位解析与护栏单测全绿。
4. **子批 5C · 引导能力组解耦与独立设置弹窗**：改动 `DisplaySettings.kt`、`PromptAssembly.kt`、`PromptAssemblyTest.kt`、`VisualGuidanceSheet.kt`（新）、`CalloutStyleCustomSheet.kt`、`SettingAppearanceTypographyPage.kt`、`SettingSearchIndex.kt` 与三语字符串；放行：`PromptAssemblyTest`、`DisplaySetting` 反序列化兼容与静态门禁通过。
5. **子批 5D · 全量回归与 PJX110 隔离真机验收**：
   - 新增/扩展仪器化用例，在 PJX110（`-PbackupIsolatedTests=true`）实测：① 能力库 `chart_display_tool` 展开渲染真实 `ChartCard` 及工具状态提示；② 异单位表（ms / token/s / MB）默认单列且拦截直接合绘与堆叠，未知单位多列需确认、百分比堆叠需确认构成占比并完整截屏核验；③ `CalloutStyle.PLAIN` 下通过新 `VisualGuidanceSheet` 独立关闭标注/保留结构化与指标引导后的实时设置持久化。
   - 串行跑通全量 `:bettertext-markdown:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin` 及所有静态审计，产出 `docs/design/verification/markdown-second-round-batch5-2026-12-29.md`（新）后本地提交。
