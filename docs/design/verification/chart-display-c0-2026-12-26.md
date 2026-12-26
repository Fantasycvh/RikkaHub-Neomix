# C0 实施与验证记录：chart_display 契约归一与诚实失败（2026-12-26）

> 范围：只实施已确认设计 §11 的 C0（C-A）。未开始 C1–C5，未提交或推送代码。
> 设计依据：[chart_display 纳入统一卡片与分阶段过渡](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) §11.3、§11.5–§11.7。

## 1. 实施结果

| 方向 | 实际落地 |
|---|---|
| 单一共享模型 | 新增 `data/charts/ChartModel.kt`：`ChartModel`、`ChartSeries`、`ChartAxis`、`ChartPoint`、`ChartStyle`、`ChartScaleType`、`ChartParseResult`（`Success` / `Failure`）。只依赖 Kotlin 与 kotlinx.serialization，不含 Compose / Android / WebView，由工具执行与原生渲染共同消费。 |
| 严格规范化校验 | `ChartModel.parse(JsonElement)` 为唯一校验入口。v1 仅 `line` / `bar` / `scatter`；标题、系列名、轴标题空白归一为 `null`；颜色归一为不透明 ARGB；缺省线性轴/空轴对象归一为默认值。拒绝未知字段、类型错误/混用、空数据、长度不齐、不可绘制的轴范围、非有限数。 |
| 工具诚实失败 | `ChartDisplayTool.execute` 只以 `ChartModel.parse(args)` 判定：成功才返回 `success=true`；失败返回 `{"error":"INVALID_CHART","message":…}`，无 `success`。旧工具侧重复校验已删除，schema 枚举/上限引用共享常量。 |
| 原生仍是唯一后端 | `ChartCard` / `ChartPlot` / `ChartScale` / `ChartTable` 改用共享模型与 ARGB 颜色；绘制几何、刻度计算、表格、默认主题未改。`ui/components/charts/ChartSpec.kt` 在 C0 仅保留兼容别名。2026-12-27 最后一批测试迁至 ChartModel 后已删除该文件。 |
| 坏历史不静默消失 | 新增 `data/charts/ChartRecovery.kt` 与 `ui/components/charts/ChartUnavailableCard.kt`。聊天消息与 PNG 长图的 `ChartBlock` 共用 `ChartBlockContent`：合法规格进入原生图；不合法规格始终进入可见错误卡（具体原因、恢复参考表、完整原文）。恢复表只读原始 token、缺失单元格显示 `—`，不绘制部分图。 |
| 原文与多语言 | 坏数据原文可折叠/展开、可选中滚动；有恢复表时默认折叠原文，无表时直接展开。8 个新增文案已写入英语、简体中文、繁体中文。 |

## 2. v1 契约中需要明确的边界

- **数值范围**：字段值必须是 JSON number（不是数字字符串、布尔或 null），有限，且绝对值不超过 `1e300`。原设计只写“有限数值”；这里收紧是因为接近 `Double.MAX_VALUE` 的有限值会让原生线性刻度的差值、范围填充或刻度乘法溢出。超出可安全绘制范围的输入现在被明确拒绝，而不是返回成功或画出无意义的图。
- **`format` 是展示建议**：仅接受字符串（空白归一为 `null`），不参与任何数值、轴范围或合法性判断；原生只识别已有数字格式子集，其它值回退默认格式。此既有行为与设计“明确为可忽略的展示建议”一致。
- **未知字段不降级**：根对象、轴对象、系列对象、散点对象出现 v1 未声明字段一律失败；`y_axis.data`、散点图的 `x_axis.data`、折线/柱状图的 `points`、散点的 `values` 等已知但错位的字段也显式失败。
- **历史数据只读**：没有改写已存的工具入参、输出 JSON、消息顺序或分支；`success=true` 的图表折叠/思考链切断规则不变。恢复表最多展示 200 行，并在界面提示截断；完整原文始终可查。同一系列同时带非空 `values` 与 `points`，或不同系列混用两种形状时，不猜测数据语义，不生成恢复表，只显示错误与原文。
- **未改动的范围**：没有任何 Web 渲染器、WebView/卡片池接线、HTML 文档生成、后端开关、提示词路由或 HTML/Markdown 导出格式变更；PNG 仅复用同一坏数据兜底，合法图仍走原生 Canvas。提示词/其它导出保留到各自阶段。

## 3. 验证记录

### 3.1 编译与测试

- Android 生产编译 `:app:compileDebugKotlin`：通过；`ChartUnavailableCard` 的 Compose 调用也在该任务中实际编译通过。
- 测试编译 `:app:compileDebugUnitTestKotlin`：通过。
- 本机 Gradle 的 `:app:testDebugUnitTest` 测试发现阶段在此执行环境中报告 `No tests found for given includes`；没有把它当作通过。改用已编译产物与测试运行 classpath 直接由 JUnit 4 执行，结果如下：
- **C0 新增/扩展的三套测试共 42 项通过**：`ChartModelTest` 15 项、`ChartRecoveryTest` 13 项、`ChartDisplayToolTest` 14 项（含既有 11 项兼容/行为断言及 3 项新契约断言）。
- **整轮折叠回归 `WholeTurnFoldingTest` 30 项通过**：包括成功图表仍成为 `ChartBlock` 并切断思考链、失败/未完成调用不成为图表块。
- 上述 JUnit 合计 **72 项，0 失败**。纯逻辑层验证覆盖合法归一化、三图型、12×2000 上限、空数据、非有限/超界数、颜色、类目与点数对齐、轴范围/对数与 bar 限制、未知字段、错误类型、程序构造的非有限 JSON 值、工具与模型的一致判定，以及合法/坏历史读路径。

### 3.2 静态门禁

- `git diff --check`：无空白/冲突错误。
- `python scripts/audit_ime_trap.py`：退出码 0，A=0、A′=0；新增卡片未引入 TextField/IME 陷阱。
- `python scripts/audit_docs_status.py`：L=0、P=0、N=0。

### 3.3 验收边界与未覆盖项

- 这是纯 JVM 单测与编译验证；**未在真机或模拟器上做视觉、滚动、明暗主题、字体缩放或 PNG 实际导出截图验收**。错误卡与恢复表的 Compose 代码已编译，数据判定由纯逻辑测试覆盖；不能把本记录解读为已完成设备 UI 验收。
- 行为变化仅限：非法输入不再被工具报成功；历史非法/损坏的图表参数不再静默空白。合法图表的原生布局、配色和交互保持原样。
- C1–C5 仍未开始；是否采用 WebView 默认后端、以及性能/可靠性门槛仍按 §11.5–§11.6 的后续阶段决定。
