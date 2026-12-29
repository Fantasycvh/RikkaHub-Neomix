# 增强型 Markdown 与原生可视化体系 · 第一批实施规划

2026-12-29 · **第一批及统一容器解析预留已获授权，待定时实施**。基线 `7654dfa6c0`。

本文档聚焦**增强型 Markdown 与原生可视化体系**的第一批（语义标注与强调 Callout）实施规划，同时为第二批（Steps、Timeline、Tabs、Compare、Details 等结构化组件）预留统一的容器解析、流式分组与导出基础层。当前阶段仅落盘规划，暂不开始编码；不恢复 TeX 编译，不修改历史消息数据库与旧版序列化数据兼容语义。

## 一、路线定位与已确认决策

| 批次 | 定位与内容 | 优先级 | 状态 |
|---|---|---|---|
| **第一批** | 多语法 Callout（GitHub Alert / Obsidian Callout / VitePress 容器 / MkDocs 标注）、12 种语义类型、4 套主题适配外观、参数微调、流式防闪烁及四路导出兼容 + **统一容器基础层** | **P0** | 本规划范围（暂未实施） |
| **第二批** | `::: steps`、`::: timeline`、`::: tabs`、`::: compare`、`::: details`、文件树、`==高亮==`、`\|\|剧透\|\|`、`<kbd>`、脚注回跳 | P1 | 仅在第一批预留统一容器骨架 |
| **第三批** | 普通 Markdown 表格一键转图表、`chart_display` 图形扩展、轻量指标组件 | P1 | 后续规划 |
| **第四批** | 可视化能力库与标准化教学/交互卡片 | P2 | 后续规划 |

已确认的关键产品与工程决策：

- **模型引导默认档位**：默认 **`OFF`（关闭）**，与现有 `enableVisualCardGuidance` 保持一致（确保老用户系统提示词前缀缓存逐字节不变、`PromptAssemblyTest` 既有断言零破坏）。支持在设置中切换 `OFF` / `MODERATE` / `RICH` 三档。
- **设置入口落点**：放在 **外观 → 排版与渲染页**（`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt` 的 `code_display` 卡片组内，紧邻 HTML 卡片与代码块设置），提供 4 套样式选择、`ModalBottomSheet` 参数微调（含实时预览）以及三档引导模式切换。
- **交付顺序**：先单独提交规划。定时任务启动后实施第一批，预留第二批统一容器解析能力，完成真机验收与问题修复后按功能分批本地提交。第二批具体组件及第三、四批留待后续决策。本次不推送。

## 二、基线核对与前置风险约束

基于基线 `7654dfa6c0` 核对全链路源码后，以下 6 处机制会直接影响标注块与统一容器的正确性，实施时必须按对应约束一次性兜底：

| 位置 | 已核对事实与风险 | 实施约束 |
|---|---|---|
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownParser.kt` | `DomConverter` 在 `softBreakAsLineBreak = false` 时，`normalizeText()` 会把换行折成空格；若先转 inline 再匹配 `> [!WARNING]\n> 正文`，正文首句会被误并入标题。 | 在 `DomConverter` 的 `"blockquote"` 分支中，**先按首个 `<p data-md>` 子节点的首次 `\n` 或 `<br>` 切分首行与正文**，再分别调用 `inlines()`，确保任意 `softBreakAsLineBreak` 设置下都能保留标题内加粗、行内代码与公式渲染。 |
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownStreamParser.kt` | `group()` 仅在 HTML 标签深度 `depth > 0` 时合组，`REPARSED_CHUNKS = 2`；未闭合的 `:::` 容器若在流式阶段产生 3 段以上内容，首段会被提前冻结进 `kept`，闭合时无法整块归拢。 | 新增统一预处理器 `MarkdownContainerPreprocessor`（新），在代码与公式外将已识别的容器包装为内部块级标签 `<bt-container>`（配 `<bt-container-title>`），复用 `group()` 深度计数将整块锁定在单一 `Chunk` 与单一 `MarkdownRenderUnit` 内，保证 `id` 稳定；流式结束后若仍未闭合，回退并保留原文。 |
| `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/StreamingEnd.kt` | 流式吐字遇到 `> [!`、`> [!WARN`、`::: warn` 或开放容器末尾半截 `:` / `::` 闭合行时，未完整语法会先闪烁成源码或普通引用块再跳变成卡片。 | 扩展尾部截断/隐藏逻辑：隐藏未收口的首行标记（`> [!` 至未换行且未成整标记前、`::: type` 未换行前、`!!!` / `???` 未换行前）以及开放 `:::` 容器末尾的半截 `:` / `::` 闭合行，避免反复重排与折叠态跳变。 |
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt` | `atomicBlockPreview()` 对超过 `LARGE_ATOMIC_BLOCK_CHARS`（`24,000`）的原子块直接截取 `MarkdownRenderDocument.renderSource` 展示。 | 若 `renderSource` 切片含 `<bt-container>` 或 `<bt-container-title>` 内部标记，必须在 `atomicBlockPreview()` 过滤剥离，防止超大块降级预览泄露内部标签。 |
| `app/src/main/java/app/androidrik/rikkahub/ui/components/message/MarkdownParagraphs.kt` 与 `app/src/main/java/app/androidrik/rikkahub/ui/components/cards/HtmlCardSplitter.kt` | 多气泡分段（`splitMarkdownParagraphs`）仅保护代码围栏与 `$$` / `\[` 公式块；`HtmlCardSplitter.split` 也仅识别代码围栏与 HTML 标签。两者都会把含空行的 `:::` / `!!!` 容器从中间撕裂。 | 两处同步接入容器边界识别（追踪 `:::` 嵌套栈与 `!!!` / `???` 缩进续行），保证容器块不会被跨气泡拆断，也不会因内部包含代码块而被中途截成碎片。 |
| `app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownHtml.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownWeb.kt` 与 `app/src/main/assets/html/mark.html` | HTML 导出与单消息 WebView 预览走 `generateMarkdownHtml()`，经过白名单与选择器净化（Jsoup）。若直接输出未接管的内部标签或依赖 JS，导出页会丢失样式甚至被净化吞掉。 | 复用 `MarkdownContainerPreprocessor`，在 `MarkdownHtml.kt` 的 Jsoup 阶段将 `<bt-container>` 与 `[!TYPE]` 引用统一转换为语义 `<div class="callout ...">` 或 `<details class="callout ...">`（含标题与图标占位类），确保无 `<bt-container>` 残留与零 JS 依赖；并在 `EXPORT_BASE_CSS` 与 `mark.html` 补齐浅/深色及打印 CSS。 |

## 三、技术设计与架构（第一批 + 第二批统一预留）

### 1. 语义类型映射（`CalloutKind`）

新增 `CalloutKind`（`bettertext-markdown` 模块，见后文文件清单），支持 12 种标准语义与大小写不敏感别名归一化：

| 标准枚举 | 匹配别名（不区分大小写） | 默认色彩语义 | 典型场景 |
|---|---|---|---|
| `NOTE` | `note`、`info`、`todo` | 蓝色（信息强调） | 补充说明、背景知识 |
| `TIP` | `tip`、`hint` | 绿色 | 技巧、推荐做法 |
| `IMPORTANT` | `important` | 紫色 | 重要结论、核心前置条件 |
| `WARNING` | `warning`、`warn`、`attention` | 琥珀色 | 注意事项、操作风险 |
| `CAUTION` | `caution`、`danger` | 红色 | 高危/不可逆操作警示 |
| `SUCCESS` | `success`、`check`、`done` | 青绿色 | 验证通过、成功结果 |
| `ERROR` | `error`、`failure`、`fail`、`missing` | 红色（独立错误图标） | 错误分析、失败原因 |
| `QUESTION` | `question`、`faq`、`help` | 靛蓝色 | 疑问、常见问题与解答 |
| `EXAMPLE` | `example` | 浅紫色 | 代码示例、步骤演示 |
| `QUOTE` | `quote`、`cite` | 中性灰 | 原文引用、出处摘录 |
| `SUMMARY` | `summary`、`abstract`、`tldr` | 跟随主题 `primary` | 总结、摘要、TL;DR |
| `BUG` | `bug` | 橙红色 | 缺陷定位、已知 Bug |

**未知类型约束**：凡不在已知集合内的类型标记（如 `> [!FOO]` 或 `::: custom-unknown`），一律**不识别为 Callout**，完整保留原始 Markdown 结构与文本。

### 2. 四套语法规范与统一节点定义

1. **GitHub Alert**：`> [!WARNING]\n> 正文...`（固定非折叠，默认使用类型显示名作为标题）。
2. **Obsidian Callout**：
   - `> [!tip]+ 自定义标题`（`collapsible = true, defaultExpanded = true`）
   - `> [!example]- 标题`（`collapsible = true, defaultExpanded = false`）
   - 支持自定义行内标题（含粗体、行内代码、数学公式）、仅标题无正文、块内嵌套列表/代码块/公式/表格/普通引用或次级 Callout。
3. **VitePress / VuePress 容器**：
   - 语法：`::: warning [可选标题]` ... `:::`；可选 `+` / `-` 折叠后缀（如 `::: warning- 点击查看`）。
   - 支持 `::::` 等更长冒号计数实现多层嵌套；内部维持显式栈与 `ignoredDepth`，防止未知子容器的闭合行 `:::` 提前关闭外层已知容器。
4. **MkDocs Admonition**：
   - 语法：`!!! note "标题"`（非折叠）、`??? note "标题"`（默认收起）、`???+ note "标题"`（默认展开）；支持 `""` 显式隐藏默认标题，后续以 4 空格或 Tab 缩进的行作为正文，遇非缩进非空行结束。
5. **AST 扩展与第二批预留（`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownNode.kt`）**：
   - 新增 `MarkdownBlock.Callout(kind: CalloutKind, title: List<MarkdownInline>?, children: List<MarkdownBlock>, collapsible: Boolean = false, defaultExpanded: Boolean = true, closed: Boolean = true)`。
   - 预留通用容器节点 `MarkdownBlock.CustomContainer(kind: String, title: List<MarkdownInline>, params: String = "", children: List<MarkdownBlock>, closed: Boolean = true)`，供第二批直接承接 `steps`、`timeline`、`tabs`、`compare`、`details` 等容器块。
   - `MarkdownContainerPreprocessor`（新）内部维护统一的 `ContainerRegistry`：第一批仅注册 12 类 Callout 名称；第二批只需在注册表追加节点映射与对应 Compose 渲染器，无需重写流式分组、多气泡保护或导出分流逻辑。
6. **注入与代码/公式防误触保护**：
   - 预处理器先按行识别 ```` ``` ```` / `~~~` 代码围栏、`$$` 块公式与行内代码，禁止将围栏或公式内部文本包装成容器。
   - 对用户正文里手写的字面量 `<bt-container` / `</bt-container` / `<bt-container-title` 先执行安全转义再进入容器包装，杜绝 HTML 注入篡改块结构或属性。

### 3. 原生 Compose 渲染、外观切换与配置契约

- **渲染插槽**：在 `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownDefaults.kt` 的 `MarkdownComponents` 与 `bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownBlocks.kt` 新增 `callout` 插槽（带库内默认回退渲染，不强制依赖业务层）；在 `app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt` 注入新建的 `CalloutBlock`（新）。
- **四套可切换外观（`CalloutStyle`）**，颜色跟随当前 Material3 配色、深浅色模式与 `LocalAppSkin` 动态派生：
  - `SOFT_CARD`（**柔和彩底**，默认）：低饱和语义底色 + 细描边 + 圆角容器 + 图标标题行 + 嵌套内容区。
  - `LEFT_BAR`（**侧边色条**）：透明或极淡底色 + 左侧 3 dp 语义强调竖条 + 图标标题行。
  - `COMPACT_INLINE`（**紧凑行内**）：当块为**非折叠且正文仅单个段落**时，将语义胶囊标签与正文紧凑同行排布；遇到多段内容、列表/代码块或可折叠块时自动退化为紧凑胶囊标题行 + 正文，避免强制单行挤坏排版。
  - `PLAIN`（**纯文本**）：退回类似普通引用的极简样式，零彩底、零额外边框，兼容传统阅读习惯并作为全局降级/关闭选项。
- **持久化配置（`app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt`）**：
  - 在 `DisplaySetting` 追加向后兼容 `@Serializable` 字段（均带安全默认值，无需数据库迁移，旧配置解码零感知）：
    - `calloutStyle: CalloutStyle = CalloutStyle.SOFT_CARD`
    - `calloutConfig: CalloutAppearanceConfig`：含 `cornerRadiusDp: Float? = null`（`null` 表示跟随当前皮肤圆角）、`showBorder: Boolean = true`、`backgroundIntensity: Float = 1.0f`（0.0f..1.5f）、`showHeaderIcon: Boolean = true`、`collapsePolicy: CalloutCollapsePolicy = FOLLOW_MARKDOWN`（`FOLLOW_MARKDOWN` / `EXPAND_ALL` / `COLLAPSE_ALL`）。
    - `markdownVisualGuidanceMode: MarkdownVisualGuidanceMode = MarkdownVisualGuidanceMode.OFF`（`OFF` / `MODERATE` / `RICH`）。
- **交互、导出与 `AGENTS.md` 合规约束**：
  - 图标统一使用 `Lucide.XXX`（`com.composables.icons.lucide.*`）。
  - 当 `LocalExportContext.current == true`（PNG 长图导出）时强制展开且禁用折叠动画与点击状态，确保长图完整输出。
  - 标题与正文全部经 `BetterMarkdown` / BetterText 原生排版，保证文本划选、长按复制与划选引用完整可用，不引入任何 WebView。
  - 设置页（`SettingAppearanceTypographyPage.kt`）严格遵守 `AGENTS.md` 规范：`CardGroup` 中多块 `supportingContent` 必须用 `Column` 包裹，禁止直接平铺条件控件；参数微调放入 `ModalBottomSheet`（`CalloutStyleCustomSheet`，新），不将多表单控件内联进 `LazyColumn`。

### 4. 模型引导策略（`PromptAssembly.kt`）

- 在 `app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt` 新增归因类型 `SystemBlockSource.MARKDOWN_VISUAL_HINT`，固定插在 `VISUAL_CARD_HINT` 之后，便于拼装预览按来源拆解并单独计量 token 增量。
- **短路红线**：
  1. `assistant.pureRequest == true` 时永不注入；
  2. `calloutStyle == CalloutStyle.PLAIN`（用户主动关闭视觉卡片样式）时不注入；
  3. `markdownVisualGuidanceMode == OFF`（默认）时零开销，系统提示词逐字节不变。
- **文案克制**：
  - `MODERATE`（约 55 tokens）：仅告知模型可在关键提示、注意事项或结论处使用 `> [!NOTE]` / `> [!WARNING]` / `> [!TIP]` 等语法，明确限制单条回复不超过 1–2 处、普通闲聊禁用。
  - `RICH`（约 95 tokens）：补充折叠（`> [!note]- 标题` / `::: details` 之外的折衷提示仅限 Callout 折叠）与 12 类适用语义边界，但同样禁止满屏铺设彩色框。

### 5. 四路导出与预览一致性

- **聊天内排版**：通过 BetterText 原生组件渲染，`MarkdownRenderUnit` 保持整块同一稳定 key，不因增量流式吐字销毁重建节点。
- **PNG 长图导出**：经 `LocalExportContext` 强制静态展开绘制。
- **HTML 对话导出与单消息预览**（`ExportHtml.kt`、`MarkdownHtml.kt`、`MarkdownWeb.kt`、`mark.html`）：
  - 在 `MarkdownHtml.kt` 接入同一容器预处理器并输出 `<div class="callout callout-<kind>">`（非折叠）或 `<details class="callout callout-<kind>" open?>`（可折叠），仅包含语义标题 `<div class="callout-title">` 与正文 `<div class="callout-body">`。
  - 在 `EXPORT_BASE_CSS` 与 `mark.html` 写入对应 CSS 变量与 12 类配色（适配浅/深色及 `@media print`），离线单文件直接打开即可正确渲染，不增加任何脚本标签；同时走现有 Jsoup 白名单属性过滤。
- **Markdown 原文导出 & 复制/划选引用**：`ExportMarkdown` 与消息原始数据库始终保持原始 Markdown 文本不被改写。

## 四、分批交付顺序

下列「（新）」标注为拟新建文件，其余均为本仓既有文件：

1. **子批 1A · `bettertext-markdown` 统一容器层与流式解析**
   - 修改：`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownNode.kt`、`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownParser.kt`、`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownStreamParser.kt`、`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/StreamingEnd.kt`、`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownDefaults.kt`、`bettertext-markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownBlocks.kt`。
   - 新增：`CalloutKind.kt`（新）、`MarkdownContainerPreprocessor.kt`（新，位于 `bettertext-markdown` 同包）。
   - 测试：新增 `MarkdownCalloutParserTest.kt`（新）、`MarkdownContainerPreprocessorTest.kt`（新），并扩展 `bettertext-markdown/src/test/java/me/rerere/bettertext/markdown/MarkdownStreamParserTest.kt`、`bettertext-markdown/src/test/java/me/rerere/bettertext/markdown/StreamingEndTest.kt`、`bettertext-markdown/src/test/java/me/rerere/bettertext/markdown/MarkdownRenderDocumentTest.kt`。
2. **子批 1B · 多气泡、长消息降级与卡片切分边界保护**
   - 修改：`app/src/main/java/app/androidrik/rikkahub/ui/components/message/MarkdownParagraphs.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/components/cards/HtmlCardSplitter.kt`。
   - 测试：扩展 `app/src/test/java/app/androidrik/rikkahub/ui/components/message/MarkdownParagraphsTest.kt`、`app/src/test/java/app/androidrik/rikkahub/ui/components/cards/HtmlCardSplitterTest.kt` 与 `atomicBlockPreview()` 边界用例。
3. **子批 1C · 原生 Callout 组件、主题皮肤适配与设置页**
   - 新增：`CalloutBlock.kt`（新，位于 `ui/components/richtext/`）、`CalloutStyleCustomSheet.kt`（新，位于 `ui/pages/setting/components/`）。
   - 修改：`app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt`、`app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt`（及默认字符串资源）。
   - 验证：`:app:compileDebugKotlin` 与 `python scripts/audit_ime_trap.py`。
4. **子批 1D · HTML 导出、单消息预览与三档引导**
   - 修改：`app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/MarkdownHtml.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt`、`app/src/main/assets/html/mark.html`、`app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt`。
   - 测试：扩展 `app/src/test/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtmlTest.kt` 与 `app/src/test/java/app/androidrik/rikkahub/data/ai/PromptAssemblyTest.kt`。
5. **子批 1E · 全量回归与真机验收**
   - 跑通单测与静态审计后构建装机实测。在 `docs/design/verification/` 记录设备、用例、实测结果与未覆盖项，区分原型演示和 Android 实测。
   - 用仅在测试中注册的示例容器验证第二批扩展能力。覆盖跨空行、嵌套、逐段追加和截断后回退，确认解析、分段与导出共享同一边界。生产环境未注册的 `::: steps` 等写法仍保留原文。

## 五、合同红线与放行验收清单

### 合同红线（全程不得突破）

1. **流式稳定性**：生成未完结语法不得在源码、普通引用、卡片和折叠态之间反复切换，长文流式分片必须维持统一稳定块 ID。
2. **代码与公式保护**：```` ``` ```` / `~~~` 代码块、行内代码与 `$` / `$$` / `\(...\)` 公式内的示例写法绝对禁止被误渲染为 Callout。
3. **内容完整性**：非流式态下未闭合容器、未知类型与畸形输入必须完整保留原文，不吞字、不报错、不丢失嵌套结构。
4. **导出与交互一致性**：聊天、多气泡、划选复制/引用、PNG 长图、HTML 导出、单消息 HTML 预览及 Markdown 导出结果自洽，无内部标签 `<bt-container>` 残留。
5. **历史与零迁移兼容**：不修改历史消息内容，旧版本配置反序列化零感知迁移。
6. **原生渲染轻量克制**：全部 Callout 使用原生 Compose 绘制，零 WebView；模型引导默认关闭，按需开启且克制提示词开销。
7. **发布与推送纪律**：未经用户明确授权，不执行 `git push` 或对外发布动作。

### 放行命令与真机验收项（后续实施完成时逐项核验）

- **JVM 单测**：
  - `.\gradlew.bat :bettertext-markdown:testDebugUnitTest`
  - `.\gradlew.bat :app:testDebugUnitTest --tests "*.MarkdownParagraphsTest" --tests "*.HtmlCardSplitterTest" --tests "*.ExportHtmlTest" --tests "*.PromptAssemblyTest"`
- **编译与静态审计**：
  - `.\gradlew.bat :app:compileDebugKotlin`
  - `python scripts/audit_ime_trap.py`（A/A' 类须为零）
  - `python scripts/audit_docs_status.py`
- **真机验收清单（PJX110）**：
  - 4 套语法与 12 类语义图标/颜色在浅色、深色及不同皮肤下对比度清晰；
  - 4 套外观（柔和彩底 / 侧边色条 / 紧凑行内 / 纯文本）与圆角/描边/底色强度/默认折叠开关即时生效；
  - 折叠展开交互、块内代码块/表格/公式/列表嵌套、流式逐字吐字无高度跳变；
  - 划选复制/引用、多气泡拆分下容器完整、PNG 长图强制展开且无动画截断、离线 HTML 导出与单消息预览样式正确。
