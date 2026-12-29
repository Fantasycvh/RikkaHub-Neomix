# 增强型 Markdown 与原生可视化体系 · 第二批实施规划

2026-12-29 · **已完成验收**（[第二批验收](../verification/markdown-structured-batch2-2026-12-29.md)）。基线 `f59f7fdb43`。

基于第一批落地的统一容器解析与标注渲染能力（[第一批规划](plan-enhanced-markdown-batch1-2026-12-29.md)、[第一批验收](../verification/markdown-callouts-2026-12-29.md)），本文档定义**第二批：结构化知识展示（全部 10 项能力）**的架构、语法契约、边界约束、分批交付顺序与验收标准。不恢复 TeX 编译，不修改历史消息数据库。

## 一、实施范围与已确认决策

1. **全量范围**：第二批覆盖全部 10 项能力，按 `2A → 2B → 2C → 2D` 分批本地提交推进（含测试与验证记录，未经明确授权不推送）：
   - **5 类结构化容器**：`::: steps`（步骤）、`::: timeline`（时间线）、`::: tabs`（分页标签，支持 `::: tab` 或 `###` 分段）、`::: compare`（对比面板，支持 `::: item`/`col`/`side`/`option` 或 `###` 分段及响应式分栏）、`::: details`（折叠解释，支持 `+`/`-` 默认状态）。
   - **代码围栏增强**：`` ```tree `` / `filetree` / `file-tree` 交互式文件树。
   - **4 类行内增强**：`<kbd>` 键盘键帽、`\|\|内容\|\|` 剧透遮罩、`[^1]` 脚注与回跳、`==内容==` 高亮文本（深浅色主题适配与流式未闭合保护）。
2. **PNG 长图中的 `||剧透||` 表现**：静态导出（`LocalExportContext.current == true`）不永久涂黑丢失文字，改为**直接显露正文并保留淡色虚线边框底纹标识**；HTML 导出支持零 JS `:hover`/`:focus` 显隐，并在 `@media print` 下以淡色虚线边框显露正文。
3. **模型引导策略**：`OFF` 默认档位逐字节保持不变，`MODERATE` 档保持既有轻量提示；仅在 **`RICH` 档**简洁补充第二批结构化容器与 `tree` 围栏示例，延续克制原则。

## 二、基于第一批现状核对的约束（基线 `f59f7fdb43`）

| 位置 | 已核对事实与风险 | 第二批实施约束 |
|---|---|---|
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownContainers.kt` | 第一批 `extraNames` 同时放行 `> [!name]`、`::: name` 与 `!!! name`；若直接把 `steps`/`tabs`/`tab`/`item` 放入 `extraNames`，会误使 `> [!steps]`、`!!! tabs` 及顶层孤立 `::: tab` 被解析。 | 拆分「四语法通用标注名（`CalloutKind`）」与「仅限 `:::` 的结构化容器名」；扫描携带 `parentName`，使 `tab` 仅在 `tabs` 内生效、`item`/`col`/`side`/`option` 仅在 `compare` 内生效。 |
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownBlocks.kt` | `MarkdownBlocks()` 为 `internal`；`customContainer` 插槽仅提供完整 `content()`，导致 `TabsBlock` 与 `CompareBlock` 无法按子列表拆块独立布局。 | 对标 `MarkdownInlineContent` 新增公开 `MarkdownBlockContent(blocks, modifier, spacing)`，使 `app` 侧结构化组件可安全复渲染任意子块序列并继承划选/公式/代码上下文。 |
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt` | `atomicBlockPreview()` 目前仅对 `Callout` 调用 `MarkdownContainers.readablePreview`，未处理 `CustomContainer` 与 `Details`。 | 扩展覆盖 `CustomContainer` 与 `Details`，防止超长结构化容器在 `LARGE_ATOMIC_BLOCK_CHARS` 降级预览时泄漏投影转义 `[\!name!]`。 |
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/DoubleTildeGfmFlavourDescriptor.kt`、`MarkdownParser.kt`、`StreamingEnd.kt` | ① `==高亮==` 已解析为 `<mark>`，但 `DomConverter` 硬编码浅黄底色且缺少 `StreamingEnd` 防未闭合闪烁。② `<kbd>` 归入 `CODE_TAGS`，视觉等同于行内代码。 | ① 拆出 `MarkdownInline.Highlight` 接入 `MarkdownTheme.highlight` 主题色，补齐 `StreamingEnd` 未闭合 `==` 截断；② `"kbd"` 移出 `CODE_TAGS` 解析为 `MarkdownInline.Kbd` 并以 `DrawnInline` 绘制立体键帽，保留纯文本复制。 |
| `bettertext-text/src/main/java/me/rerere/bettertext/text/BetterText.kt`、`Spans.kt`、`MarkdownInline.kt` | `ComposableInline` 不支持多行折行，而剧透块可能跨越行尾；`BetterText` 已支持 `LinkAnnotation.Clickable` 跨行精确命中。 | `\|\|剧透\|\|` 使用 `LinkAnnotation.Clickable` + 样式覆盖实现多行折行、点击显隐与划选复制；在 `bettertext-text` 补充轻量化虚线圆角底纹 Span，支持 PNG 静态导出全显+淡色虚线标识，并严格隔离表格 `\|`、代码与公式。 |
| `MarkdownFootnotes`（新）、`MarkdownParagraphs.kt`、`ChatMessage.kt`、`MarkdownHtml.kt` | ① `[^1]: https://...` 会被 GFM 当作 `LINK_DEFINITION` 吞掉；② 流式尾部才出现脚注定义；③ 长消息懒切片下底栏脚注可能未挂载；④ 会话导出多条消息 `[^1]` 会发生锚点冲突。 | ① 新增独立预扫描提取顶层脚注定义（仅存在定义时转换，孤立 `[^1]` 保原文），流式尾段定义变化触发与链接定义一致的重解；② Compose 支持页内定位滚动与 `↩` 回跳，懒切片未挂载时弹出底部脚注浮层；③ 含脚注定义时跳过多气泡拆分防止引用与定义割裂；④ HTML 导出按消息传入 `idPrefix` 隔离锚点。 |
| `app/src/main/res/values/strings.xml`、`values-zh/strings.xml`、`values-zh-rTW/strings.xml` | 仓库开启 `audit_hardcoded_zh.py --strict` 及三语键一致性检查。 | 第二批新增 UI 文本全部三语对称落盘，禁止在 Kotlin 业务界面硬编码中文。 |

## 三、组件设计与导出规格

1. **步骤组件（`::: steps [标题]`）**：兼容有序/无序列表条目与 `### 标题` 分段；圆形序号徽章 + 纵向连接线 + 完整嵌套块渲染；无子项或单段时稳妥回落展示正文。
2. **时间线（`::: timeline [标题]`）**：兼容 `### 时间 · 标题` 分段与列表项；自动提取 ` · ` / ` | ` / ` — ` / `[标签]` 前缀为时间胶囊；左侧时间轴线 + 节点圆点。
3. **分页标签（`::: tabs [标题]`）**：兼容嵌套 `::: tab 名称` 与 `### 名称` 分段；可横滑标签栏 + `rememberSaveable` 保存选中态，流式新增后续标签时不重置当前浏览页；PNG 与 HTML 导出均**展开全部标签页**避免漏内容。
4. **对比组件（`::: compare [标题]`）**：兼容 `::: item`/`col`/`side`/`option` 与 `### 方案` 分段；`BoxWithConstraints` 响应式分栏（2 项且 `>= 520.dp`、3 项且 `>= 720.dp` 并排等宽卡片，窄屏或更多项纵向堆叠）；HTML 导出使用 CSS Grid 自适应列宽。
5. **折叠解释（`::: details [标题]`）**：投影为原生 `MarkdownBlock.Details`（默认折叠，`+` 展开、`-` 折叠）；PNG 强制展开，HTML 导出为原生 `<details><summary>`。
6. **文件树（`tree` / `filetree` / `file-tree` 围栏）**：解析 `├──`/`└──`/`│`/缩进层级及行尾 `#`/`//` 注释；失败自动退回 `HighlightCodeBlock`；支持目录单点/全量折叠、切换源码、复制；PNG 强制展开并隐藏操作栏；HTML 转为纯 CSS 树结构。
7. **行内增强与脚注**：
   - `<kbd>`：键帽外观与复制原文；
   - `==内容==`：浅/深色自适应高亮底色，流式未闭合隐藏尾标记；
   - `||内容||`：代码/公式/表格空单元格免疫，流式未闭合隐藏尾标记，交互点按切换显隐，导出淡色虚线底纹显露；
   - `[^1]`：按正文首次引用顺序编号，文末统一呈现 `Footnotes` 列表与 `↩` 回跳，支持长消息切片兜底弹层与 HTML 按消息锚点隔离。

## 四、分批交付顺序

下列「（新）」标注为拟新建文件，其余均为本仓既有文件：

1. **Commit 0 · 规划落盘**：写入并本地提交本规划文档（`docs(markdown)`）。
2. **子批 2A · `bettertext-markdown`（及 `bettertext-text` 虚线底纹 Span）**：
   - 激活 5 类 `:::` 结构化容器与上下文子容器，公开 `MarkdownBlockContent`。
   - 新增 `MarkdownFootnotes.kt`（新）、4 类行内 AST 与解析、流式尾部保护及单测 `MarkdownStructuredBatch2Test.kt`（新）。
   - 放行：`:bettertext-markdown:testDebugUnitTest` 全部通过。
3. **子批 2B · `app` 边界保护 + 原生 Compose 组件 + 三语资源**：
   - 更新 `ChatRenderIndex.kt`、`MarkdownParagraphs.kt`、`ChatMessage.kt`、`BetterMarkdown.kt` 与三套 `strings.xml`。
   - 新增 `StructuredBlocks.kt`（新）、`FileTreeBlock.kt`（新）、`FootnoteBlock.kt`（新）及单测 `StructuredMarkdownExtractionTest.kt`（新），补充边界测试。
   - 放行：`:app:compileDebugKotlin`、`audit_ime_trap.py`、`audit_hardcoded_zh.py --strict` 及相关 JVM 单测通过。
4. **子批 2C · 离线 HTML 导出、单消息预览与 `RICH` 档引导**：
   - 更新 `MarkdownHtml.kt`、`ExportHtml.kt`、`MarkdownWeb.kt`、`mark.html` 与 `PromptAssembly.kt`。
   - 补充 `ExportHtmlTest.kt`、`MarkdownWebTest.kt`、`ExportMarkdownTest.kt`、`PromptAssemblyTest.kt` 并全部跑通。
5. **子批 2D · 全量回归、审计与真机验证**：
   - 串行运行 `:bettertext-markdown:testDebugUnitTest` 与 `:app:testDebugUnitTest`、全部静态审计脚本。
   - 新增 `StructuredMarkdownDeviceTest.kt`（新）并在 PJX110 隔离测试宿主验收；产出验收记录并更新本文状态行。

## 五、合同红线与放行要求

1. 任何非 `:::` 语法（如 `> [!steps]`、`!!! tabs`）及顶层孤立子标签（`::: tab` / `::: item`）禁止误升级为结构化容器。
2. `||` 在表格空单元格、代码围栏、行内代码、数学公式与转义符中绝对不误触发剧透遮罩。
3. 孤立 `[^1]`（无定义）保持原文；流式阶段仅靠 `append` 追加新段落时不丢失当前标签页选中状态与容器块唯一 `id`。
4. HTML 导出与单消息预览不引入任何 `<script>` 依赖或非白名单事件属性，不触发全局 `[^1]` 锚点冲突。
5. 严格串行运行 Gradle 任务，未经用户明确授权不执行 `git push`。
