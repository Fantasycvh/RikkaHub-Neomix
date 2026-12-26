# 划选引用（#2255）、统一交互式卡片（#2467/#2475）与模型可视化引导详细设计

2026-12-26 · v2 方案已确认（方案 C + 以 HTML/SVG 替换 TikZ 及 T0→T1 衔接），**包 1–5 全部已实施完成**（包 1 划选引用 #2255、包 2 统一卡片引擎、包 3 可视化引导、包 4 卡片交互桥/状态持久化/可选社区兼容、包 5 / T1 原生 TikZ 退场与导出/历史兼容收口）· 起始基线 `c7bbbd7661`，包 5 实施前最后提交 `eaa06c4ec1`

> 参考来源：上游 `#2255`、`#2402`、`#2416`、`#2467`、`#2475`，以及 `Yueby/rikkahub`（RikkaHub Ex）PR #1/#2/#10/#13/#22/#24–#27/#30 的卡片引擎与划选引用架构。

---

## 1. 背景、本仓现状勘误与目标

### 1.1 本仓现状核对与文档勘误

[upstream-analysis.md](../../upstream-analysis.md#L2761-L2768) 此前将 `#2467` / `#2475` 备注为「本仓无内嵌 WebView 预览」，**该表述已过时**。当前仓库实际已具备内嵌预览与引用基础设施：

1. **全局预览开关（#2402）已落地**：`DisplaySetting.codeBlockAutoPreview`（默认 `true`，[DisplaySettings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt#L365)）与真机回归测试 [CodeBlockPreviewSettingsTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/datastore/CodeBlockPreviewSettingsTest.kt) 均已存在。
2. **HTML / SVG / Mermaid 内联渲染已存在**：[HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L129-L227) 负责闭合后的 `html` / `svg` 代码块内联 `WebView` 预览，[Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt#L107-L152) 单独负责 `mermaid` 渲染。
3. **WebView 底层设施已具备**：自动并发槽位上限 `MAX_AUTO_INLINE_WEBVIEWS = 2`（[WebView.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebView.kt#L45-L84)）、进程级 JS 定时器租约 [WebViewProcessTimerBudget.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewProcessTimerBudget.kt)、虚拟资产映射 [WebViewLocalAssets.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewLocalAssets.kt) 与内嵌皮肤注入 [WebViewSkin.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewSkin.kt)。
4. **整条消息引用与渲染提示已存在**：[MessageQuote.kt](../../../ai/src/main/java/app/androidrik/ai/ui/MessageQuote.kt#L19-L31) 与 [QuoteTransformer.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/QuoteTransformer.kt) 负责整条消息快照引用与跳转；[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L63-L84) 已为图表与公式预留了 `DIAGRAM_HINT` / `MATH_HINT` 归因槽位。

### 1.2 当前核心短板

现有骨架在面对 `#2475`（学术/教学可交互可视化）、`#2467`（自适应体验）与 `#2255`（局部划选追问）时仍存在 5 处明显断层：

1. **固定 `200.dp` 高度**：HTML/SVG 与 Mermaid 均硬编码高度，复杂交互组件或答题展开后被裁切，无法像 `#2416`/`#2467` 那样随内容自适应生长。
2. **缺少手势仲裁**：内嵌 `WebView` 未做滑动与滑块触点仲裁，与外层 `LazyColumn` 抢竖滑手势；若不限制最大高度，碰到 `min-height: 100vh` 文档还会导致滑不回聊天列表的死锁。
3. **并发槽位体验简陋与回收风险**：`InlineWebViewSlotRegistry` 仅按先到先得限流 2 个，超额 HTML 直接退回源码且无近视口保活/休眠唤醒；`WebView.kt` 缺少 Lookahead/SharedTransition 下的 `LayoutNode` 附着保护。
4. **沙箱边界偏弱**：内联预览与功能页共用 `https://rikkahub.local/`（共享 `domStorageEnabled`），且未显式禁用 `allowFileAccess`、未拦截主框架跳出导航、缺少安全外链静态资源代理。
5. **缺少模型引导与局部追问闭环**：渲染层被动等模型恰好输出 `html`/`svg`，缺少 `#2475` 引导开关；长按选区仅支持复制/全选，无法划选局部段落直接「引用并提问」。

### 1.3 目标与非目标（Non-goals）

**目标**：按「**产出（包 3）→ 呈现/交互（包 2 + 包 4）→ 追问（包 1）→ 历史衔接与 TikZ 退场（包 5）**」建立完整可视化闭环，分 **包 1 → 包 2 → 包 3 → 包 4 → 包 5** 五个独立可验收的增量逐步落地；在满足学术/教学绘图与公式混排的前提下，用轻量方案 C HTML/SVG 卡片平稳替代重型原生 TikZ 离线编译链。

**非目标（Non-goals）**：

- 不引入 `Yueby` 的 QuickJS `enhancement/extensions/` 体系（本仓已有 `plugin-api` / `plugin-manager`）。
- 不重复造 `QuoteContextTransformer`（本仓已有更完整的 `UIMessageAnnotation.QuotedMessage` + `QuoteTransformer` + 点击跳回原消息）。
- 一期不做未闭合围栏的流式 DOM 增量生长（避免流式逐帧高度抖动冲击本仓已压到 `0px` 漂移的 `ANCHOR_START`/`BOTTOM` 锚定；留作远期可选演进）。
- 在 **T0 并行验证期（包 2/包 3 阶段）暂不删除 TikZ 原生编译链**，待验证覆盖度充足后再在包 5（T1）执行物理移除，避免切换期断档。
- 不变更 Room 数据库版本号；不暴露 `window.generate`、`setChatMessages` 等可静默篡改会话历史或直接消耗余额的酒馆宿主 API。

---

## 2. 外链资源与前端库方案对比（重点区分不同方案）

模型生成的可交互 HTML 经常涉及图表（折线/柱状/雷达/3D）或外部样式/图片，如何在「视觉表现力」与「安全/离线可用性」之间划界是本设计的首要架构决策。下面将四套可选方案彻底拆开对比：

### 2.1 四套方案技术定义

| 方案 | 联网与 CSP 策略 | JS 与静态资源供给机制 | 与包 4 隐私桥的关系 |
|---|---|---|---|
| **方案 A：纯离线零外网** | `blockNetworkLoads = true`；CSP 仅允许 `script-src 'unsafe-inline'`、`style-src 'unsafe-inline'`、`img-src data: blob:`、`connect-src 'none'` | 零网络请求；所有图形、交互脚本必须纯内联 | 完全隔离，隐私桥全功能可用 |
| **方案 B：默认离线 + 可选公网静态资源安全代理（不放行外部 `<script>`，`Yueby` 模型，推荐默认）** | 默认同方案 A；开启「允许卡片外部资源」开关后，CSP 向 `style-src` / `img-src` / `font-src` 开放 `https:`，仍保持 `script-src 'unsafe-inline'`、`connect-src 'none'` | `shouldInterceptRequest` 仅对非主框架 `GET` 的公网 `https://` 静态资源（`image/*`、`font/*`、`text/css`）放行；经专用 `OkHttpClient`（`Proxy.NO_PROXY`、禁用重定向、自定义 DNS 封锁回环/私网/链路本地/CGNAT/IPv6 过渡段）代理下载并加 `X-Content-Type-Options: nosniff` | **强制隐私隔离**：一旦开启外部资源，包 4 禁止调用 `getVars` / `setVars` / `getChatMessages`，并用 `ext:` 前缀隔离单卡状态，防止通过图片/CSS URL 查询参数外泄聊天记录 |
| **方案 C：方案 B + 本地 `assets/cards/` 预置精简可视化库** | 在方案 B 基础上，利用本仓 [WebViewLocalAssets.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewLocalAssets.kt) 机制在卡片独立虚拟域下映射只读本地静态资产前缀 | 应用随包预置 1–2 个高复用轻量 UMD 库（如 `chart.umd.min.js`，约 200KB 未压缩 / ~65KB gzip），仅允许显式本地路径（如 `https://cards.rikkahub.invalid/assets/chart.umd.min.js`）加载，`script-src` 仅放行 `'unsafe-inline'` + 该虚拟资产路径 | 资产完全离线只读，**不触发外部网络隐私风险**；与方案 B 兼容 |
| **方案 D：显式 opt-in 外部 `<script>` CDN 白名单** | 除方案 B 外，额外引入独立二级风险开关；允许在白名单域名（如 `cdn.jsdelivr.net`、`unpkg.com`）下放行 `text/javascript` / `application/javascript` 且 CSP 动态追加对应 `https://` host | 放开 Three.js / ECharts / D3 / Tailwind 等任意远程 JS 库加载；同样强制 HTTPS + 禁重定向 + 公网 DNS 校验 | **与包 4 隐私桥完全互斥**：只要启用外部脚本，**整卡强制降级为纯展示沙箱，彻底禁用 `RikkaCardHost` 交互桥** |

### 2.2 六维横向对比

| 评估维度 | 方案 A（纯离线） | 方案 B（静态外链代理，推荐基线） | 方案 C（B + 本地内置轻量库） | 方案 D（CDN 脚本白名单） |
|---|---|---|---|---|
| **安全性（XSS / SSRF / 外泄）** | 极高 | 高（无远端 JS、无内网探测、包 4 隐私强锁死） | 高（本地只读库零外连） | 中低（存在第三方 CDN 供应链与追踪风险） |
| **离线 / 弱网可用性** | 100% 可用 | 核心交互 100% 可用；外链图按网络加载 | 100% 可用（本地图库不依赖网络） | 弱网/离线白屏风险高，且模型常幻觉错误版本号 |
| **APK 体积增量** | `0 KB` | `0 KB` | 约 `+200 KB ~ +600 KB`（取决于收录库） | `0 KB` |
| **学术/教学可视化表现力** | 依赖模型手写 Canvas/SVG | 依赖模型手写 Canvas/SVG + 支持外部配图与字体 | **显著增强**（Chart.js 等一键出专业统计图） | 理论无上限（3D/D3/复杂引擎） |
| **包 3 提示词复杂度** | 低（要求纯内联） | 低（要求纯内联 JS/SVG/Canvas） | 中（需精确告知内置库固定 URL 与版本 API） | 中高（需限定 CDN 版本否则极易 404） |
| **与包 4 交互桥兼容** | 完全兼容 | 默认兼容；开外链图片时自动收紧隐私 API | 完全兼容 | 必须互斥关闭交互桥 |

### 2.3 已选定方案：方案 C（方案 B 静态代理 + 本地 `assets/cards/` 预置精简可视化库）

已拍板选定 **方案 C**：在「默认离线 + 可选公网 `image/font/css` 安全代理（绝不放行外部 `<script>`）」基础上，随包在 `assets/cards/` 预置极精简的离线可视化库：

1. **CSP 与虚拟资产域契约**：`CardDocumentBuilder` 将 `script-src` 锁定为 `'unsafe-inline' https://cards.rikkahub.invalid/assets/`（依然彻底屏蔽任何远程外链脚本与 `connect-src`）；
2. **只读本地资产拦截**：`CardWebView.shouldInterceptRequest` 对 `https://cards.rikkahub.invalid/assets/<path>` 做严格白名单与路径穿越拦截（拒绝 `..`、仅开放已登记文件，复用 [WebViewLocalAssets.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewLocalAssets.kt) 同源设计）；
3. **可选外部资源仍保持纵深防御**：用户显式开启「允许卡片外部资源」开关后，仍仅代理公网 `https://` 图片/字体/样式表，同时自动触发包 4 的隐私锁；
4. **面向替换 TikZ 的首批随包库选型与提示词同步**：TikZ 相比普通 SVG 的核心优势在于**将出版级数学/化学公式（`amsmath`/`mhchem`）与科学坐标曲线混排**。因此确定在 `assets/cards/` 首批预置总计约 `0.8–1.2 MB`（相对 TikZ 的 `~79.55 MB` 缩小约两个数量级）的三件套：
   - **`chart.umd.min.js`**（约 `200 KB`）：统计图、双轴图、雷达图、散点图与悬停/点击交互提示；
   - **`katex.min.js` + `katex.min.css` + 精简 `woff2` 字体 + `mhchem.min.js`**（约 `450–600 KB`）：让 HTML/SVG 卡片内直接渲染清晰的数学与化学反应式（`assets/html/mark.html` 后续也可复用同一套本地 KaTeX 实现离线化）；
   - **轻量函数/坐标绘图助手**（约 `50–150 KB`，如 `function-plot` 或自研极简 SVG/Canvas 坐标系助手）：直接承接 `pgfplots` 的函数曲线、阴影积分区、极坐标与交互参数滑块。
   所有文件仅通过固定路径（如 `https://cards.rikkahub.invalid/assets/...`）供给，并在包 3 `VISUAL_CARD_HINT` 中精确声明 URL 与版本全局变量，避免模型幻觉无效链接。
5. **暂不引入方案 D**，防止外部 CDN 供应链风险、弱网白屏与交互桥互斥导致的体验割裂。

---

## 3. 总体架构、模块边界与配置策略

### 3.1 四包协同数据流

```mermaid
flowchart LR
    P3["包 3：模型可视化引导 (PromptAssembly: VISUAL_CARD_HINT，抑制 DIAGRAM_HINT)"] -->|"引导输出 html-card / svg / mermaid"| MSG["助手消息正文"]
    MSG -->|"包 2：HtmlCardSplitter"| SPLIT["Markdown 文本段 + HtmlCard 卡片段"]
    SPLIT -->|"BetterMarkdown + SelectableContent"| TEXT["正文 / 代码块 / 思考链"]
    SPLIT -->|"SafeCardSlotLayout + CardPoolManager"| CARD["ChatCardBlock (CardWebView)"]
    CARD <-->|"包 4：CardClickAuthorization + CardBridgeDispatcher"| STORE["CardStateStore & CardSendConfirmDialog"]
    TEXT -->|"包 1：BetterSelectionContainer + QuoteTextToolbar"| QUOTE["UIMessageAnnotation.QuotedMessage"]
    STORE -->|"确认发送 / 填入输入框"| INPUT["ChatInput (pendingQuote / 待发文本)"]
    QUOTE -->|"点击跳回原消息 / 随下轮发送"| INPUT
    MSG -->|"包 5 (T1)：TikzDiagramDetector + TikzSvgCache 只读衔接"| TIKZ_FB["命中缓存 SVG 卡片 / TikZ 源码卡片 (一键转 HTML/SVG)"]
    TIKZ_FB -->|"填入转换提示词"| INPUT
    SPLIT -->|"导出衔接：矢量 SVG / 离屏快照"| EXPORT["ExportHtml & ExportImage"]
```

### 3.2 模块边界划分

- **`bettertext-text`**：扩展 `BetterSelectionContainer` 原生支持 `onQuoteSelection: ((group: Any?, text: String) -> Unit)?`，暴露跨组件选区文本及所属 `group`（不引入 `:app` 模型与业务逻辑）。
- **`app/ui/components/richtext/`**：维护 `QuoteTextToolbar`、`SelectableContent` 与 `SharedSelectableContent`；[HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L129-L227) 与 [Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt#L107-L152) 保持角色卡一键导入、TikZ、全屏代码阅读器与 Mermaid PNG 导出，渲染容器复用统一自适应卡片能力。
- **`app/ui/components/cards/`（包 2 & 包 4 新建子包）**：承载 `HtmlCardSplitter`、`CardRenderPolicy`、`CardDocumentBuilder`、`CardWebView`、`CardPoolManager`、`SafeCardSlotLayout`、`ChatCardBlock`、`CardFullscreenDialog`、`CardImageExporter`、`CardBridge`、`CardClickAuthorization`、`CardSendConfirmDialog`。
- **`app/data/`**：扩展 `DisplaySetting`、`Assistant`、`PromptAssembly`、`PromptInspector`、`FileFolders`、`BackupFolderRegistry` 与 `ConversationRepository`；`data/cards/CardStateStore.kt` 承载卡片状态落盘（**放在 data 层**：`ConversationRepository` 删除会话时需联动清理，而 data→ui 反向依赖被本仓架构禁止，故实现位置从原计划的 ui 子包调整到 data 子包）。

### 3.3 配置模型与向后兼容真值表

1. **全局配置（`DisplaySetting`，[DisplaySettings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt#L365)）**：
   - **保留兼容字段**：`codeBlockAutoPreview: Boolean = true` 继续保留，保证旧 JSON、Preferences 与 [CodeBlockPreviewSettingsTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/datastore/CodeBlockPreviewSettingsTest.kt) 零破坏；语义上等价于「默认自动渲染 `html`/`svg` 代码块」。
   - **新增字段（均带安全默认值）**：
     - `enableHtmlCards: Boolean = true`（包 2：聊天卡片渲染总开关）
     - `allowHtmlCardExternalResources: Boolean = false`（包 2：外链静态资源开关）
     - `maxActiveHtmlCards: Int = 2`（包 2：活跃卡片槽位上限，约束 `1..4`）
     - `enableVisualCardGuidance: Boolean = false`（包 3：`#2475` 模型可视化引导开关，默认关以保护存量用户前缀缓存）
     - `enableHtmlCardInteraction: Boolean = false`（包 4：双向交互桥开关，默认关）
     - `enableHtmlCardCommunityCompat: Boolean = false`（包 4：社区卡片兼容开关，默认关，依赖交互桥开启）

2. **助手级覆写（`Assistant`，[Assistant.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt#L23)）**：
   - `htmlCardMode: AssistantHtmlCardMode = AssistantHtmlCardMode.FOLLOW_GLOBAL`（四档）：
     - `FOLLOW_GLOBAL`：跟随全局 `enableHtmlCards` 与 `codeBlockAutoPreview`；
     - `RENDER_ALL`：对该助手强制自动渲染 `html`/`htm` 围栏与独立 HTML 片段（即便全局关闭了自动预览）；
     - `EXPLICIT_OR_RAW_ONLY`：仅自动渲染明确声明卡片语义的围栏（`html-card`、`rikka-card`、`rikka-status`、`svg-card`、`svg`）及裸 `<svg>`，普通 `html` 围栏保持源码折叠（可手动切预览）；
     - `DISABLED`：对该助手完全禁用卡片渲染，全按源码代码块展示。
   - `visualCardGuidanceMode: AssistantVisualGuidanceMode = AssistantVisualGuidanceMode.FOLLOW_GLOBAL`（三档：`FOLLOW_GLOBAL` / `ENABLED` / `DISABLED`）。

3. **四档模式解析真值表（当 `enableHtmlCards == true`）**：

| 助手 `htmlCardMode` | `html-card`/`svg-card`/`svg` 围栏 | 裸 `<svg>` | 普通 `html`/`htm` 围栏 | 独立裸 HTML 片段 |
|---|---|---|---|---|
| `FOLLOW_GLOBAL` | 自动渲染 | 自动渲染 | 跟随 `codeBlockAutoPreview` | 仅当 `codeBlockAutoPreview == true` |
| `RENDER_ALL` | 自动渲染 | 自动渲染 | 自动渲染 | 自动渲染 |
| `EXPLICIT_OR_RAW_ONLY` | 自动渲染 | 自动渲染 | 保持代码块（可手动切） | 不拆分 |
| `DISABLED` | 保持代码块 | 不拆分 | 保持代码块 | 不拆分 |

> 仅当全局 `enableHtmlCards == false` 时，所有助手均退回源码代码块（除 `RENDER_ALL` 以外，或按「全局关闭优先」统一关闭——建议遵循全局总开关优先级高于助手，即 `enabled = settings.enableHtmlCards && mode != DISABLED`，避免用户关掉全局开关后仍意外加载 WebView）。

---

## 4. 包 1 详细设计：划选文字「引用并提问」（`#2255`）

### 4.1 架构对比：为何优于 `Yueby` PR #30 的剪贴板拦截方案

- `Yueby` PR #30 因外部依赖或单消息容器设计，在 `SelectableContent` 中注入 `QuoteInterceptingClipboard` 并从拦截到的纯文本构造引用：**缺少源 `messageId`，无法点击引用卡片跳回原消息**，且存在协程解除武装与复制调用的时序耦合。
- 本仓同时拥有自研 [SelectionContainer.kt](../../../bettertext-text/src/main/java/me/rerere/bettertext/text/SelectionContainer.kt#L88-L275) 与 [Selection.kt](../../../bettertext-text/src/main/java/me/rerere/bettertext/text/Selection.kt#L124-L180)，且 [ChatList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L778) 采用列表级单一 [SharedSelectableContent](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/SelectableContent.kt#L39-L49) + `BetterSelectionGroup` 架构——`SelectionRegistry` 内部**天然持有当前选区的 `registry.selectedText()` 与所属 `registry.selection?.start?.text?.group`**。

因此本仓采取**零剪贴板拦截、原生支持组溯源**的方案：

### 4.2 组件设计与流程

1. **工具栏与菜单管理（`ui/components/richtext/` 下新建 `QuoteTextToolbar`）**：
   - 参考 `Yueby` PR #30 的 `ActionMode.Callback2` 封装 `QuoteTextToolbar : TextToolbar`；
   - 定义稳定枚举顺序：`SelectionMenuAction`（`COPY`、`QUOTE`、`PASTE`、`CUT`、`SELECT_ALL`、`AUTOFILL`），通过纯函数 `selectionMenuUpdate(previous, labels)` 计算差异，避免每次 `invalidate()` 闪烁重建菜单；
   - `quoteEnabled` 与 `quoteLabel` 随组合更新，在 `DisposableEffect.onDispose` 时主动 `hide()` 防止 `ActionMode` 泄漏；
   - 提供纯函数 `extractQuoteAndClearSelection(selectedText, clearSelection, onQuote)` 供 JVM 单测锁定归一化、空串过滤与选区清空顺序。

2. **打通 `BetterSelectionContainer` 原生引用回调（[SelectionContainer.kt](../../../bettertext-text/src/main/java/me/rerere/bettertext/text/SelectionContainer.kt#L88-L275)）**：
   - 为 `BetterSelectionContainer`（含 `scoped = false` 与 `scoped = true` 重载）增加可选能力参数或扩展 `TextToolbar` 桥接：在 `SelectionContainerImpl` 内部新增 `quote()` 动作：
     ```kotlin
     fun quoteSelection() {
         val text = registry.selectedText()
         val group = registry.selection?.start?.text?.group
         registry.selection = null
         onQuoteSelection?.invoke(group, text)
     }
     ```
   - 当 `onQuoteSelection != null` 时，把内部提供的 `QuoteTextToolbar`（或增强版 `LocalTextToolbar`）绑定 `onQuoteRequested = ::quoteSelection`；**完全不读取也不写入 `LocalClipboard`**，系统剪贴板保持原样。

3. **保持单一组合位点与全局组键溯源（[SelectableContent.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/SelectableContent.kt) & [ChatList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L529)）**：
   - 保持 `SelectableContent` 内部单一 `BetterSelectionContainer` 组合位点，避免切换流式/编辑/多选态时销毁重建下方的 Markdown/卡片子树。
   - **组键与消息映射**：
     - 定义稳定键 `data class MessageSelectionGroup(val messageId: Uuid, val slot: String)`（以及现有的长消息切片 `StaticTextGroup(messageId, partIndex, epoch)`，[ChatRenderIndex.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt#L75)）。
     - 助手普通正文、拆段气泡（`ChatMessage.kt`）、代码块内正文（并入外层选择组）与思考链（[ChatMessageReasoning.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageReasoning.kt#L248)）全部通过 `SelectableContent(group = ...)` 挂载带 `messageId` 的组键。
     - `SharedSelectableContent` 收到 `(group, selectedText)` 后，由 `ChatList` 解析 `messageId`（`StaticTextGroup.messageId` 或 `MessageSelectionGroup.messageId`），反查对应 `UIMessage`，调用 `message.toQuotedSelection(selectedText)`（复用 [MessageQuote.kt](../../../ai/src/main/java/app/androidrik/ai/ui/MessageQuote.kt#L19-L31) 的安全截断 `truncateSafely(DEFAULT_QUOTE_MAX_CHARS)` 与换行规范化），写入 `inputState.pendingQuote` 并展开/聚焦输入框。
   - **独立宿主兜底**：`ChatMessageCopySheet` 等独立弹层中的 `SelectableContent` 也可传入 `onQuoteSelection`，关闭弹层后直接填入 `inputState.pendingQuote`。

4. **守卫条件**：
   - 用户消息与助手正文/思考链均支持划选引用（`MessageQuoteCard` 本已区分 `USER`/`ASSISTANT` 作者显示与 `<quoted_message author="...">` 提示词前缀）；
   - 多选模式下或正在流式生成的当前消息禁止展示「引用并提问」（避免选区与文本流式重排竞争）；
   - **保留点击跳转**：因携带了真实 `messageId` 和 `createdAt`，发送后的局部引用卡可**直接复用本仓既有 `onQuoteClick` → `pendingQuoteJump` 跳回原消息**。

---

## 5. 包 2 详细设计：统一聊天卡片引擎（`#2467` + `#2475` 渲染层 + `Yueby` 卡片核心）

### 5.1 拆分与切片协同（`HtmlCardSplitter` + `ChatRenderIndex` + `ChatMessage`）

1. **`HtmlCardSplitter`（`ui/components/cards/` 下新建）**：
   - 将单段 Markdown 拆分为有序列表 `List<MessagePiece>`（`MessagePiece.Markdown` | `MessagePiece.HtmlCard(html, title, collapsedByDefault, sourceLanguage)`）。
   - **代码保护扫描**：先准确识别围栏代码（反引号 ` ``` ` / 波浪号 ` ~~~ `，支持列表/引用缩进）、行内反引号与缩进代码块，确保代码例句里的 `<svg>`/`<div>` 不被误拆。
   - **卡片命中规则**：
     - 显式卡片围栏：`html-card`、`rikka-card`、`rikka-status`、`svg-card`、`svg`（无需打开全局 `html` 围栏自动预览；其中 `svg`/`svg-card` 需通过 `containsSvgElement` 校验嵌套平衡）；
     - 受控 `html`/`htm` 围栏：按 §3.3 解析后的 `autoRenderFencedHtml` 决定是否转为卡片；
     - 裸 `<svg>`：校验嵌套 `<svg>...</svg>` 闭合平衡且包含 `viewBox` 或图形元素（`path`/`rect`/`circle`/`ellipse`/`line`/`polyline`/`polygon`/`text`/`g`/`use`/`image`/`foreignobject`）；若混合 `<script>` 则归类为 `sourceLanguage = "html"`；
     - 独立裸 HTML 片段（含 `<!doctype`、`<html>`、交互控件 `<form>/<button>/<canvas>/<iframe>`、或带样式容器）：仅在 `autoRenderFencedHtml` 开启且位于块级起止位置时拆分，避免把内联示例标签拆成卡片；
     - 标题提取优先级：`<!-- title: ... -->` → `<title>` → `<h1>..<h4>`（清洗实体/标签）→ 默认「HTML 卡片」/「SVG 卡片」。

2. **与本仓长消息切片及流式锚定协同**：
   - **[ChatMessage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessage.kt#L557-L635)**：仅对非流式闭合或满足拆分条件的消息执行 `HtmlCardSplitter.split`；含 `HtmlCard` 的消息自动关闭 `splitByParagraph`（按空行拆多气泡），避免把跨段 HTML/SVG 截碎；
   - **[ChatRenderIndex.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt#L44-L57)**：对可预览 HTML/SVG 卡片单元豁免 `LARGE_ATOMIC_BLOCK_CHARS = 24_000` 纯文本预览降级，防止超过 24KB 的完整交互教学页在长消息中变成纯文本摘要；
   - **流式期策略**：未闭合的围栏或未闭合裸 `<svg>` 保持常规代码块/流式 Markdown 状态，不提前挂载 `WebView`；闭合后原地升级为 `ChatCardBlock`，保护 `ANCHOR_START`/`BOTTOM` 滚动稳定性。

### 5.2 安全文档构造与动态缩放（`CardDocumentBuilder`）

- **独立虚拟 Origin**：`const val ORIGIN = "https://cards.rikkahub.invalid/"`（与功能页 `https://rikkahub.local/` 彻底隔离）。
- **强制安全头与 CSP**：
  - 按方案 C 拼装 CSP：`default-src 'none'; script-src 'unsafe-inline' https://cards.rikkahub.invalid/assets/; style-src 'unsafe-inline' https://cards.rikkahub.invalid/assets/[ https:]; img-src data: blob:[ https:]; font-src data: https://cards.rikkahub.invalid/assets/[ https:]; media-src data: blob:; connect-src 'none'; frame-src 'none'; object-src 'none'; worker-src 'none'; base-uri 'none'; form-action 'none'`；
  - `CardWebView.shouldInterceptRequest` 对 `https://cards.rikkahub.invalid/assets/<path>` 仅放行 `assets/cards/` 白名单只读文件，拒绝任何 `..` 路径穿越；
  - 插入 `<meta name="referrer" content="no-referrer">` 与 `x-dns-prefetch-control: off`；运行期脚本冻结删除 `RTCPeerConnection` / `webkitRTCPeerConnection`。
- **SVG 与主题注入**：
  - 剥离文档开头的 BOM、`<?xml ...?>` 与外层冗余 `<!DOCTYPE>`/`<html>` 外壳并重建统一沙箱壳；
  - **PR #30 SVG 规则**：`:where(body > svg[viewBox]){display:block;max-width:100%;height:auto;margin:0 auto}`，而 `:where(body > svg:not([viewBox])){display:block;margin:0 auto}` 配合 `body{overflow-x:auto}`，让无 `viewBox` 的宽图保留固有尺寸并支持横向滚动；
  - **双轨主题变量 + 动态切换不重载**：同时注入 MD3 标准变量（`--md-background`、`--md-surface*`、`--md-on-surface*`、`--md-primary*`、`--md-outline*` 等）和本仓 [WebViewSkin.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewSkin.kt) 既有的 `--rikka-*` 变量，并在运行期实时重写 CSS `@media (prefers-color-scheme: ...)` 与拦截 `window.matchMedia`，切换深/浅色时直接通过 JS `window.__rikkaApplyTheme(...)` 热刷新。
- **自适应高度与交互区上报**：
  - `ResizeObserver` + `MutationObserver` + `load`/`resize`/`scroll` 合流进单帧 `requestAnimationFrame` 节流；
  - 上报 `body.scrollHeight` 与 `getBoundingClientRect().height` 较大值给 Native；
  - 扫描最多 64 个可视内滚动容器（`overflow-x/y: auto|scroll|overlay` 且存在未到顶/底余量）与 `input[type=range]` 滑块（限高度 `1..96px`，防止全屏覆盖劫持触摸）。

### 5.3 沙箱实例、手势仲裁与本仓定时器接入（`CardWebView` + `CardTouchGestureDecider`）

- **`WebSettings` 加固**：
  - `javaScriptEnabled = true`、`allowFileAccess = false`、`allowContentAccess = false`、`domStorageEnabled = false`、`blockNetworkLoads = true`、`javaScriptCanOpenWindowsAutomatically = false`、`setSupportMultipleWindows(true)`、`mixedContentMode = MIXED_CONTENT_NEVER_ALLOW`、`mediaPlaybackRequiresUserGesture = true`；
  - `shouldOverrideUrlLoading` 一律返回 `true`（禁止主框架跳出卡片）；
  - `shouldInterceptRequest` 按 §2 方案执行拦截与安全代理。
- **单次锁定手势仲裁（`CardTouchGestureDecider`）**：
  - 在 `ACTION_DOWN` 检查落点是否命中 `input[type=range]`（直接锁定 `CARD`）、是否处于限高内部可滚动状态或滚动热区（置为 `UNDECIDED` 拦截父列表待判）、其余静态区立即放行 `PARENT`；
  - 在 `ACTION_MOVE` 位移达到 `0.45 * touchSlop` 时，对比横纵位移与容器滚动方向余量**一次性锁定**为 `CARD` 或 `PARENT` 直到手势结束，防止中途反转导致 `LazyColumn` 瞬间跳变；
  - **防死锁高度上限**：内联高度 `coerceIn(48, min(800, (screenHeightDp * 0.65f).toInt()))`，全屏上限 `(screenHeightDp * 0.86f).toInt()`。
- **本仓生命周期与定时器守卫**：
  - 将 `CardWebView` 挂载/激活/离屏暂停/销毁/进程崩溃全面接入 [WebViewProcessTimerBudget.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebViewProcessTimerBudget.kt)（`activate` / `deactivate` / `discard`），防止切后台后 JS 动画持续空耗电；
  - `pauseForDetach()` 与 `dispose()` 时主动执行 `view.clearFocus()`，避免焦点残留引发输入法异常；
  - 兼容本仓 `ExportImage` 导出场景：检测 [BitmapComposer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/BitmapComposer.kt#L37) 的 `LocalExportContext.current == true` 时不挂载 `WebView`，渲染静态摘要占位或源码块。

### 5.4 池化调度与 Lookahead 崩溃防护（`CardPoolManager` + `SafeCardSlotLayout` + `HtmlCardHost`）

1. **`SafeCardSlotLayout`**：
   - 作为卡片正文切换（隐藏 / 源码 / 休眠 / 加载中 / `AndroidView`）的常驻 `Layout` 边界；
   - 在 `MeasurePolicy` 内读取快照 `State`（`visible`、`slotToken`）并在放置阶段双重校验 `CardSlotGuardState` 与 `Modifier.Node` 维护的 `CardSlotAttachToken`，彻底封死 `SharedTransitionLayout`/Lookahead 下的 `IllegalStateException: LayoutNode should be attached to an owner`。
2. **`HtmlCardHost` 与 `CardPoolManager`**：
   - 在 [ChatList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L778) 包裹聊天列表；
   - 监听 `listState.isScrollInProgress` 停稳后延迟 `180ms` 统一调度：优先保留手动钉选与视口中心最近的卡片（受 `maxActiveHtmlCards` `1..4` 限制，带 `8%` 视口滞回防止边界抖动）；
   - 空余槽位按 `1.5x` 视口外延或 `6` 个节点距离保活（`RetainedCard` 从视图树摘除时只 `onPause()` 而不销毁 `WebView`）；**IME 弹出时开启 `preserveActiveDuringIme`**，避免弹键盘缩窄视口误杀活跃卡片；
   - 维护 256 条卡片高度 LRU 缓存，离屏划回时直接以历史高度占位，消除二次跳动；
   - 超出并发上限的卡片展示精美「休眠卡片（点击唤醒）」占位条，支持用户一键手动唤醒。

### 5.5 卡片壳、`Mermaid` 统一与设置页面（`ChatCardBlock` + `CardFullscreenDialog` + `CardImageExporter`）

- **`ChatCardBlock`**：顶栏展示图标 + 2 行截断标题（长按弹出完整标题 `TooltipBox`）+ 溢出菜单（全屏预览 / 切换源码 / 重新加载 / 导出 PNG 图片）+ 折叠切换按钮；崩溃态显示错误提示条 + 重试按钮 + 下方源码回退；与本仓深浅色主题联动（不使用 Haze 玻璃采样源，避免 Surface 黑帧）。
- **`CardFullscreenDialog` & `CardImageExporter`**：全屏对话框复用同一 `CardPreview` 能力与主题，支持离线截图导出为 PNG（通过 SAF / 相册保存或系统分享）。
- **`Mermaid.kt` 统一对齐**：升级 [Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt#L107-L152) 接入同款自适应高度上报（`ResizeObserver`）、`CardTouchGestureDecider` 与池化槽位管理，继续保持本地 `assets/html/mermaid.min.js` 离线加载、双轨主题变量与 `exportSvgToPng()`；[HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt) 保留 JSON 角色卡一键导入、TikZ 渲染与全屏代码阅读器。
- **UI 设置页落点**：
  - [SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt#L514-L535)：在代码显示/聊天显示中补齐「HTML/SVG 卡片总开关」「最大活跃卡片数（1–4）」「允许外部静态资源（含隐私限制提示）」并接入设置搜索。
  - [AssistantBasicPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt)：在助手设置中新增「HTML/SVG 卡片模式」四档选择器（严格遵守 `AGENTS.md` 规范：`CardGroup`、`supportingContent` 多块套 `Column`、禁用内联不稳定 key）。

---

## 6. 包 3 详细设计：`#2475` 模型可视化引导开关与提示词装配

### 6.1 开关策略与纯函数解析

- **默认关闭**：`DisplaySetting.enableVisualCardGuidance = false`，`Assistant.visualCardGuidanceMode = FOLLOW_GLOBAL`；老用户零改动，不破坏既有 KV 前缀缓存与 `PromptAssemblyTest` 逐字节断言。
- **纯函数解析**（实现落在 `data/ai/PromptAssembly.kt`，`CardRenderConfig` 留在 UI 层，数据层只依赖共享的 `isHtmlCardRenderingEnabled`，避免 data→ui 反向依赖）：
  ```kotlin
  internal fun resolveVisualCardGuidance(
      displaySetting: DisplaySetting,
      assistant: Assistant,
  ): Boolean {
      if (assistant.pureRequest) return false
      // 与 UI 侧 resolveCardRenderConfig 共用同一「卡片是否启用」规则（全局总开关优先于助手档位）
      if (!isHtmlCardRenderingEnabled(displaySetting, assistant)) return false
      return when (assistant.visualCardGuidanceMode) {
          AssistantVisualGuidanceMode.FOLLOW_GLOBAL -> displaySetting.enableVisualCardGuidance
          AssistantVisualGuidanceMode.ENABLED -> true
          AssistantVisualGuidanceMode.DISABLED -> false
      }
  }
  ```
- 若卡片渲染本身被禁用（`!cardConfig.enabled`），即使打开引导开关也**强制不注入**提示词，避免模型输出了前端无法渲染的卡片源码。

### 6.2 `PromptAssembly` 与 `PromptInspector` 接线（含 `DIAGRAM_HINT` 互斥规则）

- **[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L63-L84)**：在 `SystemBlockSource` 末尾（`MATH_HINT` 之后）新增 `VISUAL_CARD_HINT`；仅当 `resolveVisualCardGuidance(...) == true` 时在 `buildSystemBlocks` 追加该块。
- **`DIAGRAM_HINT` 优先级与互斥规则（T0 过渡期关键）**：当 `resolveVisualCardGuidance(...) == true` 时，**自动抑制** [PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L197-L205) 中约 450 tokens 的 `DIAGRAM_HINT`（TikZ 引导），避免向模型同时发送两套相互竞争的绘图规范导致格式混杂或白白消耗前缀 token；仅当 `VISUAL_CARD_HINT` 关闭且旧开关 `enableDiagramRendering == true` 时才回落注入 `DIAGRAM_HINT`。
- **[PromptInspector.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptInspector.kt#L866)**：将 `SystemBlockSource.VISUAL_CARD_HINT` 与 `DIAGRAM_HINT`/`MATH_HINT` 共同归因到 `PromptSegmentKind.RENDER_HINT to labels.renderHint`（无需新增字符串语种字段）。

### 6.3 提示词内容与能力严格同步（约 180–250 tokens）

提示词正文必须严格匹配当前客户端实际支持的渲染能力与安全约束，杜绝「教出跑不起来的代码」：

1. **基础段（必选）**：
   - **何时使用**：当函数图像、几何/电路图解、数据统计图表、流程图或交互式教学控件比纯文字更直观时，主动在正文内嵌自包含可视化卡片。
   - **围栏选型分工**：
     - 交互式演示/数学函数图像/物理电路仿真/统计图表/教学测验：` ```html-card `（推荐，不受普通 `html` 折叠设置影响）或 ` ```html `；可首行写 `<!-- title: 简短标题 -->`；
     - 静态矢量几何/结构示意：带显式 `viewBox` 属性的 ` ```svg `；
     - 流程图/时序图/状态机：` ```mermaid `；
     - **显式替代 TikZ**：当本引导激活时，不再要求模型输出 `tikzpicture`/`circuitikz`/`pgfplots` 等 LaTeX TikZ 源码，而是用 HTML5 SVG/Canvas 结合本地内置库替代实现。
   - **沙箱与布局约束**：
     - 单文件自包含（内联 `<style>` 与 `<script>`），使用原生 HTML/CSS/SVG/Canvas；
     - 严格遵循方案 C 资源约束：明确禁止引用任何外部 `<script src="https://...">` CDN 链接；需要使用数据图表、公式标注或函数绘图能力时，精准引用本地内置库路径（`chart.umd.min.js`、`katex.min.js`、`mhchem.min.js` 及轻量函数绘图库在 `https://cards.rikkahub.invalid/assets/` 下的固定文件名）及对应全局变量；
     - 禁止用 `height: 100vh` / `min-height: 100vh` 锁死容器高度，采用响应式宽度 `width: 100%; max-width: 100%`；
     - 适配深浅主题：优先使用 `--md-on-surface`、`--md-surface-container`、`--md-primary`、`--md-outline-variant`（或 `--rikka-foreground` / `--rikka-background` / `--rikka-accent`）。
2. **交互桥附加段（仅当包 4 `cardConfig.enableInteraction == true` 时拼接，约 60 tokens）**：
   - 说明可用 `window.RikkaCard` 的轻量方法：`getState()` / `setState(obj)`（持久化卡片状态）、`compose(text, replace)`（填入输入框）、`requestSend(text)`（弹出用户确认框后发送）、`toast(msg)`、`expand()`；并注明状态变更需响应用户真实点击事件。

---

## 7. 包 4 详细设计：卡片双向交互桥、状态持久化与可选社区兼容

### 7.1 `CardStateStore` 与本仓存储/备份/删除闭环

- **存储路径与格式**：
  - 在 [FilesManager.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/files/FilesManager.kt#L892) 的 `FileFolders` 新增 `const val CARD_STATES = "card_states"`，按 `<conversationId>.json` 单文件落盘（包含 `cards` 字典与会话级 `vars` 字典）。
  - 安全限制（沿用 `Yueby` 实测限额）：单卡 state ≤ 64 KB、会话 vars ≤ 128 KB、单会话总文件 ≤ 512 KB、每会话最多保留 64 张卡（LRU 淘汰）、JSON 最大深度 ≤ 16、递归剔除 `__proto__` / `constructor` / `prototype`、原子临时文件重命名写入、超限或损坏文件自动转移至 `.corrupt` 隔离。
- **必须补齐的两条本仓联动钩子**：
  1. **备份目录唯一真源登记**：在 [BackupFolderRegistry.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupFolderRegistry.kt#L57) 的 `BACKUP_FOLDER_SPECS` 新增：
     ```kotlin
     BackupFolderSpec(FileFolders.CARD_STATES, recursive = false, restoreKind = BackupRestoreKind.FLAT, group = BackupFileGroup.MISC)
     ```
     确保满足 `BackupCoverageTest` 全集覆盖不变量且聊天卡片状态可随全量备份恢复。
  2. **删除会话同步清理**：在 [ConversationRepository.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L956) 的 `deleteConversation(..., deleteFiles = true)` 中联动调用 `cardStateStore.deleteConversation(conversationId)`，避免留下孤儿状态文件。

### 7.2 物理点击授权与异步桥协议（`CardClickAuthorization` + `CardBridge` + `CardSendConfirmDialog`）

- **`CardClickAuthorization`**：监听原生 `WebView` `ACTION_DOWN` / `ACTION_MOVE` / `ACTION_UP`（滑动位移 ≤ `touchSlop` 才记一次有效点击；多指、取消、离屏即失效），写入 `3000ms` 有效时间窗且单次消费即清空。
- **`CardBridgeDispatcher` 协议守卫**：
  - 频率上限 `20 req/s`、并发协程信号量 `20`、请求体 ≤ `MAX_RPC_PAYLOAD`、解析前预检括号深度 ≤ `18`、单次 RPC 10s 超时；
  - 代际与附着校验：绑定 `documentGeneration` 与 `CardBridgeCallbackRef.attached`，重载或划出屏幕离屏时立即取消未决回调并阻断回写。
- **白名单方法与隐私红线**：
  - 始终可用（开启 `enableHtmlCardInteraction` 后）：`getState`、`setState`、`toast`、`expand`、`compose`、`requestSend`；
  - 其中 `compose` / `requestSend` / `expand` **必须通过 `consumeRecentUserInteraction()` 物理点击校验 + 500ms 操作冷却**；`requestSend` 在 AI 生成中拒发且**必须经 `CardSendConfirmDialog`（来源卡名 + 可滚动全文预览 + 「取消 / 填入输入框 / 确认发送」三按钮）确认**；
  - 共享数据方法 `getVars` / `setVars` / `getChatMessages`（最多最近 20 条，每条截断 2000 字）受双重隐私锁控制：**当 `allowExternalResources == true` 时一律硬拒绝并抛可读错误**，同时为 `cardStateId` 加上 `"ext:"` 隔离前缀；
  - **暂不移植 `Yueby` 的 `callExtension`**：本仓插件体系为 `plugin-api`/`plugin-manager`，若未来需要卡片调用扩展插件需另行立项做权限审批。

### 7.3 可选社区兼容（`enableHtmlCardCommunityCompat`）

- 仅当 `enableHtmlCardInteraction && enableHtmlCardCommunityCompat` 时，向卡片脚本额外注入受控的 `window.TavernHelper` 与全局兼容别名：
  - `getVariables`、`insertOrAssignVariables`、`replaceVariables`、`getChatMessages`、`eventOn` / `eventEmit` / `eventRemoveListener`；
  - `triggerSlash` 经严格 `CardSlashParser`（最多 5 条 `|` 串联、变量名白名单 `[A-Za-z0-9_.-]{1,128}`、**仅开放 `/send`、`/setinput`、`/echo`、`/getvar`、`/setvar`、`/addvar`**，且 `/send` 与 `/setinput` 同样受物理点击授权与发送确认框约束）。
- **与 [design-tavern-regex-parity.md](design-tavern-regex-parity.md#L383-L398) §十的边界承接**：本开关为该文档暂缓的 ST HTML 正则卡（如内嵌状态面板）提供免正则转译的原生桥接子集，但**明确不提供**无审批 `window.generate`、`setChatMessages` 与自动注入 `jQuery`（依赖 `$` 的旧卡可按需显式声明不支持）。

---

## 8. 以 HTML/SVG 卡片替换 TikZ 及衔接处理

### 8.1 替换动机与量化收益（基于本仓实测）

当前仓内基于 Tectonic + ICU + MuPDF 桥接的离线 TikZ 编译链是应用内体积最大、维护链路最重的单一渲染子系统：

| 仓库内实测独占文件 / 组件 | 位置与 ABI | 实测未压缩体积 | 备注 |
|---|---|---|---|
| `libicudata78.so` | `jniLibs/arm64-v8a` | `31.58 MB` | 仅 Tectonic 依赖 |
| `tectonic-bundle-v3.tikzbundle` | `assets/tex/` | `24.93 MB` | 1598 份宏包与度量包 |
| `libtex_poc.so` | `jniLibs/arm64-v8a` | `12.97 MB` | Rust + Tectonic 0.17 JNI 库 |
| `droidsans.ttf` | `assets/tex/` | `7.95 MB` | 中日韩回退字体 |
| `libicuuc78.so` | `jniLibs/arm64-v8a` | `2.12 MB` | 仅 Tectonic 依赖 |
| **纯 TikZ 资产与原生库小计** | — | **`79.55 MB`** | 不含方案 C 约 `1 MB` 前端库 |
| `libc++_shared.so`（待核） | `jniLibs/arm64-v8a` | `1.71 MB` | 移除前须对全仓 arm64 `.so` 做 `DT_NEEDED` 核验确认无他用 |
| `libpdf2svg_bridge.so` | `:app` CMake 现编 | ~13 KB（源码编译） | 移除后可省去 `:app` 对 NDK / CMake 的编译依赖 |

除约 **80 MB 体积减负**外，替换还可带来四项工程收益：

1. **移除隔离进程与编译管线**：去掉 [AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml#L455-L457) 的 `:texcompile`（`TexCompileService`）及 [RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt#L210-L213) 的跨进程初始化绕过守卫，同步去掉 [app/build.gradle.kts](../../../app/build.gradle.kts#L71-L76) 的 `externalNativeBuild` CMake 目标。
2. **解除 `x86_64` ABI 缺口**：现有 `libtex_poc.so` / `libpdf2svg_bridge.so` 仅提供 `arm64-v8a`，`x86_64` 模拟器与设备只能降级或无法运行 SVG 转换；HTML/SVG 卡片全架构天然一致。
3. **响应延迟与交互性跃迁**：从 `3–6s` 阻塞编译缩短至数十毫秒就地渲染，且支持参数滑块、悬停数值、折叠解析与缩放。
4. **明确保留不动的基础组件**：`document` 模块的 `libmupdf_java.so`（`arm64-v8a` 9.01 MB / `x86_64` 9.36 MB，用于 PDF 文档解析）、`libsimple.so`（FTS5 中文分词）与 `workspace` 模块的 `libproot_*.so` 保持原样，不受影响。

### 8.2 能力对标矩阵

| 原 TikZ 能力域 | HTML/SVG + 方案 C + Mermaid 替代实现 | 能力差距与应对边界 |
|---|---|---|
| `pgfplots`（函数曲线、极坐标、分组图、统计图） | `chart.umd.min.js` + 函数绘图库 + KaTeX 坐标标注 | **交互性反超**（支持缩放/滑块调参/悬停读数）；纯学术论文印刷排版微调略逊 |
| `bchart` / `pgf-pie`（柱状图/饼图） | `chart.umd.min.js` 或原生 SVG | 全面替代且交互体验更佳 |
| `circuitikz`（电路拓扑图） | 模型输出标准 `<svg>`（或复用封装标准元件 SVG `<defs>`）+ KaTeX 标定参数 | 复杂大型原理图对模型坐标能力要求略高，在包 3 提示词给出元件复用范式 |
| `tkz-euclide` / `tikz-3dplot`（几何/立体投影） | 原生 `<svg>` / `<canvas>`（支持拖拽旋转 3D 线框与辅助线开关） | 2D 几何完全覆盖，3D 可直接升级为交互拖拽视角 |
| `forest` / `smartdiagram` / `pgf-umlsd` | `Mermaid`（流程图/时序图/思维导图）或 HTML Flexbox/SVG 树 | 覆盖率 > 95%，且无需等待 TeX 编译 |
| `chemfig` / `mhchem`（化学式与反应方程） | 卡片内集成 `mhchem.min.js` + `katex.min.js`，复杂结构式用 `<svg>` | 反应方程全面覆盖；复杂有机大环骨架依赖模型 SVG 绘制 |
| `quantikz` / `tikz-feynman` / `karnaugh-map` | SVG 网格/量子门/费曼图 + HTML 卡诺图交互化简器 | 费曼图其实比受限于 XeTeX 无 Lua 自动布局的 TikZ 更自由；卡诺图可做成可点击分组 |
| `tcolorbox` / `nicematrix` | 原生 HTML/CSS 卡片 + KaTeX | 原生 HTML CSS 卡片天然全面超越 |

### 8.3 两阶段平滑退场路线（T0 并行验证期 → T1 退场清理期 / 包 5）

| 阶段 | 时机 | 对 TikZ 引擎的处置 | 对话 / 提示词行为 |
|---|---|---|---|
| **T0：并行验证期** | 随 **包 2 + 包 3** 上线 | **保留完整 TikZ 编译链不删除** | 当包 3 `VISUAL_CARD_HINT` 开启时抑制 `DIAGRAM_HINT`，由模型全面产出 HTML/SVG 卡片；[SettingAppearanceMessagePage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceMessagePage.kt#L373) 中的 `enableDiagramRendering` 定位调整为「传统 TikZ 离线渲染（历史兼容）」 |
| **T1：退场清理期（包 5）** | 包 2/3 在真实教学与科研对话中充分验证稳定后 | 物理移除 `libtex_poc.so`、`libicu*78.so`、`tectonic-bundle-v3.tikzbundle`、`droidsans.ttf`、`pdf2svg_bridge` C/CMake、`:texcompile` 服务、`TectonicNative`、`TexCompileService`、`MupdfSvgBridge`、`PdfToBitmap`、`tools/tex-poc/`（以及确认 `DT_NEEDED` 无其他调用方后的 `libc++_shared.so`），同步更新 [design-native-16kb-alignment.md](design-native-16kb-alignment.md) 与 `RikkaHubApp.kt` 进程守卫 | 启用下文 §8.4 四条历史兼容不变量 + §8.5 导出衔接；模型端全面由包 3 + 方案 C 承担绘图职责 |

### 8.4 历史消息与缓存无缝衔接（四条不变量）

即使在 T1（包 5）完全移除原生 TeX 引擎后，用户既往所有历史会话中的 TikZ 内容也绝不能崩溃或显示满屏报错红字：

1. **保留 [TikzSvgCache.kt](../../../app/src/main/java/app/androidrik/rikkahub/tikz/TikzSvgCache.kt) 只读能力**：不删除用户设备 `filesDir/tikz_cache/` 下已生成的缓存 SVG 文件；聊天渲染与导出时只要命中缓存，直接以只读静态 SVG 卡片秒开渲染，并继续在存储管理页保留缓存清理入口。
2. **保留轻量纯 Kotlin [TikzDiagramDetector.kt](../../../app/src/main/java/app/androidrik/rikkahub/tikz/TikzDiagramDetector.kt#L21-L88) 分流**：对未命中 SVG 缓存的历史 TikZ 块（包含 ` ```tikz ` 围栏、`$$ \begin{tikzpicture} ... $$` 以及经 [LatexEnvironments.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/LatexEnvironments.kt#L46) 归一出的裸环境），渲染前先由纯 Kotlin `TikzDiagramDetector` 拦截，**严禁把未渲染的 TikZ 环境交给 KaTeX（`LatexBlock`）报红字错误**，而是降级为带有语法高亮、复制与全屏阅读能力的「TikZ 源码卡片」。
3. **提供「一键转为交互式 HTML/SVG 卡片」衔接动作**：在未命中缓存的历史 TikZ 源码卡片顶栏提供一个非侵入式动作按钮；点击后把原 TikZ 源码与简明转换提示词填入聊天输入框（由用户确认发送），让 AI 就地将历史静态 TeX 图重绘为方案 C 可交互 HTML/SVG 卡片。
4. **设置与旧备份平滑迁移**：T1 阶段将 `DisplaySetting.enableDiagramRendering` 标记为 `@Deprecated` 但保留序列化与旧备份兼容（防止旧版备份恢复报错）；设置页 UI 统一收敛到「可视化卡片与图表」分组，不再把原生 TeX 编译作为主功能入口暴露。

### 8.5 导出链路衔接（[ExportHtml.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt#L31-L42) & [ExportImage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L161-L166)）

- **HTML 导出（`ExportHtml.kt`）**：
  - `svg` / 裸 `<svg>` 卡片及命中 `tikz_cache` 的历史 TikZ 图直接内联为矢量 `<svg>`；
  - `html-card` 导出为自包含 `<iframe sandbox="allow-scripts" srcdoc="...">`（若卡片引用了 `https://cards.rikkahub.invalid/assets/` 下的方案 C 本地库，导出器按引用清单自动将对应本地库内联进导出块，保证导出后的 `.html` 单文件在电脑浏览器离线可打开）；
  - 未命中缓存的历史 TikZ 回退 `<pre><code class="language-tikz">...</code></pre>`。
- **PNG 长图导出（`ExportImage.kt`）**：
  - `svg` / 裸 `<svg>` 卡片与命中 `tikz_cache` 的历史 TikZ 图在 `BitmapComposer` 中同步矢量渲染；
  - 动态 `html-card` 与 `mermaid` 在 `exportToImage` 预热阶段（接替原先 [ExportImage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L164-L165) `collectTikzCodeBlocks` 的位置）经离屏 `CardWebView` + `CardImageExporter` 异步预渲染为静态位图快照（单卡超时上限 `3s`，超时或失败平滑回退源码/卡片摘要占位卡），确保长图导出体验不低于原 TikZ 时代。

---

## 9. 分包实施顺序、验证矩阵与门禁清单

严格遵循 **包 1 → 包 2 → 包 3 → 包 4 → 包 5（T1）** 分批实施，每批独立验收、独立提交：

| 批次 | 实施内容与核心文件（规划待建/改造） | 自动化单测与门禁 | 真机验收要点 |
|---|---|---|---|
| **包 1** | `bettertext-text`：`SelectionContainer` 支持 `onQuoteSelection(group, text)`；`:app`：新建 `QuoteTextToolbar`、改造 `SelectableContent` / `ChatList` / `ChatMessage` / `ChatMessageReasoning` / `ChatMessageCopySheet`、三语 `strings.xml` | `:bettertext-text:testDebugUnitTest`（新增选区组回调单测）、`:app:testDebugUnitTest`（`QuoteTextToolbarTest`、`MessageQuoteTest`）、`audit_ime_trap.py` | 划选助手正文/拆段气泡/代码块/思考链触发「引用并提问」；系统剪贴板不被改动；发送后点击引用卡正常跳回原消息；多选模式与生成中态不误触 |
| **包 2** | `:app`：`DisplaySettings` / `Assistant` 扩展、新建 `ui/components/cards/`（Splitter/DocumentBuilder/WebView+TouchDecider/PoolManager/SafeSlotLayout/ChatCardBlock/FullscreenDialog/ImageExporter）、`assets/cards/` 本地白名单资产拦截、`ChatList` 接入 `HtmlCardHost`、`ChatRenderIndex` 豁免 24KB 截断、`Mermaid` 统一高度与手势、`WebViewProcessTimerBudget` 接线、设置页与助手页 UI、三语 strings（T0 保留 TikZ） | `:app:testDebugUnitTest`（`HtmlCardSplitterTest`、`CardDocumentBuilderTest`、`CardPoolAndScrollZonesTest`、`SafeCardSlotGuardTest`、`CardTouchGestureDeciderTest`、`CodeBlockPreviewSettingsTest`）、`audit_ime_trap.py` | 闭合后动态高度生长且封顶可滚不死锁；`input[type=range]` 与内滚区手势顺滑；快速滑动无 `LayoutNode` 崩溃；弹 IME 不重载；超额卡片休眠/唤醒；方案 C 本地 Chart/KaTeX 离线秒开；Haze 液态玻璃主题不掉帧；`ANCHOR_START`/`BOTTOM` 回归通过 |
| **包 3** | `:app`：`PromptAssembly` 新增 `VISUAL_CARD_HINT` 与解析函数、`DIAGRAM_HINT` 互斥抑制、`PromptInspector` 归因映射、设置页与助手页开关、三语 strings | `:app:testDebugUnitTest`（`PromptAssemblyTest` 锁死默认关逐字节一致、开启后顺序/归因、`VISUAL_CARD_HINT` 抑制 `DIAGRAM_HINT`、`pureRequest` 与关闭卡片渲染时不注入） | 打开开关后用真实模型验证产出函数图/电路图/统计图表/教学测验卡片并在包 2 容器内顺利渲染交互 |
| **包 4** | `:app`：新建 `CardBridge` / `CardClickAuthorization` / `CardStateStore` / `CardSendConfirmDialog`、`FileFolders.CARD_STATES` + `BackupFolderRegistry` + `ConversationRepository` 删除联动、设置页互动与社区兼容开关、三语 strings | `:app:testDebugUnitTest`（`CardBridgeDispatcherTest`、`CardClickAuthorizationTest`、`CardStateStoreTest`、`CardSlashParserTest`、`BackupCoverageTest`） | 点击按钮改状态跨重进持久化；`/send` 或 `requestSend` 必须经确认弹窗；开启外部资源后交互桥隐私 API 硬拦截；删除会话后 `card_states` 文件同步清除 |
| **包 5（T1）** | `:app`：移除 TikZ 原生编译链与 ~80 MB 原生资产/字体/CMake/`:texcompile`；保留 `TikzSvgCache` 只读 + `TikzDiagramDetector` 分流降级源码卡 +「一键转 HTML/SVG」动作；`ExportHtml`/`ExportImage` 接入 SVG 与离屏卡片快照预热；`DisplaySetting.enableDiagramRendering` 兼容标记；更新 `design-native-16kb-alignment.md` | `:app:testDebugUnitTest`（`TikzFallbackCardTest`、`ExportHtmlTest`、`ExportImageSnapshotTest`、`SettingLegacyCompatTest`）、`:app:assembleDebug` 检查 APK 体积与 `.so` 依赖清单 | APK 体积缩减 ~80 MB；`x86_64` 与 `arm64-v8a` 均能编译运行；命中 `tikz_cache` 历史消息秒开 SVG；未命中缓存历史 TikZ 不报 KaTeX 红字且可一键转绘；HTML/PNG 长图导出卡片正常落盘 |

**每批通用门禁命令**：

```bash
./gradlew :bettertext-text:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugKotlin
python scripts/audit_ime_trap.py
python -B scripts/test_audit_ime_trap.py
python scripts/audit_docs_status.py
```

**文档同步义务**：包 1 落地后登记 `#2255`；包 2–5 落地时同步更新 [upstream-analysis.md](../../upstream-analysis.md#L2761-L2768) 对 `#2467`/`#2475` 的状态记录，并在包 5（T1）更新 [design-native-16kb-alignment.md](design-native-16kb-alignment.md) 与存储管理文档。

---

## 10. 决策日志（Decision Log）

| 决策项 | 当前结论 | 备选 | 说明 |
|---|---|---|---|
| **包 4 纳入范围** | **已拍板：纳入** | 暂不纳入 | 默认关闭交互桥；开启时受点击授权 + 确认弹窗 + 外链隐私锁保护 |
| **助手四档与旧设置兼容** | **已拍板：四档 + 保留 `codeBlockAutoPreview`** | 推翻旧字段重做 | 保障现有用户配置与 `CodeBlockPreviewSettingsTest` 零回退 |
| **分批落地顺序** | **已拍板：包 1 → 包 2 → 包 3 → 包 4 → 包 5（T1）** | 一次性大合并 | 先低风险闭环划选追问，再稳步建设卡片底座与引导层，最后安全退场 TikZ |
| **流式渲染粒度** | **一期闭合后渲染，未闭合保持源码** | 一期即做 DOM 增量生长 | 优先保护 `ANCHOR_START`/`BOTTOM` 锚定与稳定性 |
| **#2255 实现路径** | **原生扩展 `BetterSelectionContainer` 传递 `(group, text)`** | 剪贴板拦截方案 | 零剪贴板竞态，且可按 `group` 反查 `messageId` 保留跳转原消息 |
| **外链资源与前端库方案（§2）** | **已拍板：方案 C（方案 B 静态代理 + `assets/cards/` 本地预置轻量可视化库）** | 方案 A / B / D | 兼顾离线可靠性、统计图表表现力与沙箱隔离 |
| **方案 C 首批内置库清单（§2.3）** | **已拍板：`Chart.js` + `KaTeX/mhchem` + 轻量函数绘图库（共 ~0.8–1.2 MB）** | 仅 `Chart.js`（~200 KB） | 完整覆盖 TikZ 数学标注与函数曲线场景，`assets/html/mark.html` 后续亦可复用本地 KaTeX |
| **TikZ 退场节奏（§8.3）** | **已拍板：T0 先并行验证，包 5/T1 再正式移除 ~80 MB 资产与编译链** | 在包 2 直接一次性删除 TikZ | 两阶段切换可在并行期随时回退且不破坏在用对话 |
| **PNG 导出动态卡片策略（§8.5）** | **已拍板：SVG 矢量直出 + 动态 HTML/Mermaid 离屏快照预热（单卡 3s 超时回退）** | 仅 SVG 矢量直出，动态 HTML 导出为摘要占位 | 保障用 HTML 替换 TikZ 后长图导出的视觉完整度 |

### 10.1 包 5（T1）实施与验收记录（2026-12-26，实施前 HEAD `eaa06c4ec1`）

1. **物理移除清单（恢复基准 `eaa06c4ec1`）**
   - 原生库（`app/src/main/jniLibs/arm64-v8a/`）：`libtex_poc.so`、`libicudata78.so`、`libicuuc78.so`、`libc++_shared.so`（源码树内扫描仅 `libtex_poc.so` 引用 `libc++_shared.so`，删除后同 ABI `DT_NEEDED` 闭包校验 0 缺失）。保留 `libsimple.so` 与 `:document` 的 `libmupdf_java.so`。
   - 资产与构建：`app/src/main/assets/tex/`（`tectonic-bundle-v3.tikzbundle`、`droidsans.ttf`）、`app/src/main/cpp/`（`pdf2svg_bridge.c` 与 `CMakeLists.txt`）、`app/build.gradle.kts` 的 `externalNativeBuild` 块。
   - 服务与代码：`AndroidManifest.xml` 的 `.tikz.TexCompileService`（`:texcompile` 进程）与 `RikkaHubApp` 的 `isIsolatedProcess()` 守卫；`TectonicNative`、`TexCompileService`、`MupdfSvgBridge`、`PdfToBitmap`、`TikzDocumentNormalizer` 及相关编译错误分类代码、`TikzJaxDeviceUiTest` 等 10 个原生链测试类。
   - 工具脚本：`tools/tex-poc/`、`scripts/patch_tikz_bundle.py`（及 `test_patch_tikz_bundle.py`）、`scripts/verification/build_tikz_extended_host.py`（恢复命令：`git checkout eaa06c4ec1 -- tools/tex-poc scripts/patch_tikz_bundle.py scripts/test_patch_tikz_bundle.py scripts/verification/build_tikz_extended_host.py app/src/main/cpp app/src/main/assets/tex`）。
   - 移除二进制与资产未压缩合计 **81.25 MB（85,196,541 B）**。
2. **产物体积与 `.so` 清单（`:app:assembleDebug`）**
   - `app-arm64-v8a-debug.apk`：**78.26 MB**（82,059,341 B）；`app-x86_64-debug.apk`：**78.62 MB**（82,439,449 B）；`app-universal-debug.apk`：**86.23 MB**（90,422,579 B）。
   - 每个 ABI 恰好 **12 个 `.so`**（arm64 与 x86_64 集合一致），`assets/tex` 等条目为 0；3 份 APK 跑 `scripts/verify_native_16kb.py --apk` 全部 0 错误。
3. **CI 门禁同步（关键隐患修复）**：`.github/workflows/release.yml` 与 `daily-build.yml` 调用的 `scripts/verify_native_16kb.py` 原先强制要求 `libtex_poc.so`/`libpdf2svg_bridge.so` 及 TeX JNI 导出，不改会导致发版 CI 必败。现改为 `JNI = {}`、新增 `RETIRED_NATIVE_LIBS` 黑名单（出现即报错），保留 ELF 16 KB 对齐与同 ABI `DT_NEEDED` 闭包校验（单测 `test_verify_native_16kb.py` 17 项通过）。
4. **历史兼容四不变量（§8.4）落地**
   - `TikzSvgCache` 保留只读回放，`CACHE_VERSION = "v9"` 冻结不再递增（绝不清空用户历史 SVG）；存储管理页原 `TEX`（`cacheDir/texfmt`）替换为 `TIKZ_CACHE`（`filesDir/tikz_cache`），保留用户主动清理入口，三语字符串同步更新。
   - `TikzDiagramDetector` 纯 Kotlin 分流不再受 `enableDiagramRendering` 门控（`HighlightCodeBlock` 与 `BetterMarkdown` `FormulaBlock` 同步去门控），未命中或 SVG 无效时走 `TikzSourceCard`（`rememberAsyncHighlightedCode` LaTeX 高亮 + 复制 + `CodeFullscreenReaderDialog` 全屏阅读），绝不落入 KaTeX 报红字。
   - 「一键转为交互式卡片」按钮通过 `LocalCardChatHost.fillInput(text, replace = false)`（内部走 `inputState.appendText`）把 `tikz_convert_prompt`（含原 TikZ 源码与本地库约束提示词）追加进输入框，不自动发送，由用户确认后发送。
   - `DisplaySetting.enableDiagramRendering` 标 `@Deprecated` 并保留默认值与序列化兼容（旧备份往返测试 `SettingLegacyCompatTest` 覆盖）；设置页与 `SettingSearchIndex` 移除原生 TeX 编译开关；`PromptAssembly` 彻底移除 `DIAGRAM_HINT` 注入（枚举 `SystemBlockSource.DIAGRAM_HINT` 保留用于归因兼容），`PromptAssemblyTest` 与 `ToolOutputContextGateTest`（固定 system 开销减少约 930 token 后调整预算窗口基准至 `38_000`）同步更新。
5. **导出衔接（§8.5）落地**
   - HTML 导出（`ExportTikz.kt` / `ExportHtml.kt`）：`svg`/`html` 卡片经 `HtmlCardSplitter` 识别；`svg` 与命中 `tikz_cache` 的 TikZ 内联矢量 `<svg>`（未命中回退 `<pre><code class="language-tikz">` 并做 HTML 转义）；`html-card` 经 `CardDocumentBuilder.buildDocument` 构建沙箱文档，白名单本地 JS/CSS 与 CSS 字体 base64 内联（防 `../` 路径穿越）后包进 `<iframe sandbox="allow-scripts" srcdoc="...">`，保证单文件离线可开。
   - PNG 长图导出（`ExportImage.kt` / `CardExportSnapshots.kt` / `CardSnapshotRenderer.kt` / `Mermaid.kt` / `ChatCardBlock.kt`）：`svg`（含历史 TikZ SVG）用 AndroidSVG 同步白底矢量光栅化（`renderSvgVectorBitmap`）；动态 `html-card` 用离屏 `CardWebView` + `CardImageExporter` 预热；`mermaid` 用普通 `WebView` + `WebViewLocalAssets.intercept` + `buildMermaidHtml` 离屏预热（避开导出上下文嵌套/无尺寸 WebView 截图）。所有离屏 WebView attach 到 `window.decorView` 并以负 `translationX` 移出可视区，统一 `withTimeoutOrNull(3_000)` 单卡超时，失败/超时/缺快照回退源码摘要占位卡，`try/finally` 清理 `CardExportSnapshots` 与离屏视图。
6. **测试与门禁**：新增 `TikzFallbackCardTest`、`ExportHtmlTest`、`ExportImageSnapshotTest`、`SettingLegacyCompatTest`；`audit_ime_trap.py`（A/A'=0）、`test_audit_ime_trap.py`、`audit_docs_status.py`（L/N=0）与全量单测通过。
