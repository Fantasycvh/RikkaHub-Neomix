# 划选引用（#2255）、统一交互式卡片（#2467/#2475）与模型可视化引导详细设计

2026-12-26 · 方案 C 已确认，待按包 1→2→3→4 分批实施 · 基线 `c7bbbd7661`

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

**目标**：按「**产出（包 3）→ 呈现/交互（包 2 + 包 4）→ 追问（包 1）**」建立完整闭环，分 **包 1 → 包 2 → 包 3 → 包 4** 四个独立可验收的增量逐步落地。

**非目标（Non-goals）**：

- 不引入 `Yueby` 的 QuickJS `enhancement/extensions/` 体系（本仓已有 `plugin-api` / `plugin-manager`）。
- 不重复造 `QuoteContextTransformer`（本仓已有更完整的 `UIMessageAnnotation.QuotedMessage` + `QuoteTransformer` + 点击跳回原消息）。
- 一期不做未闭合围栏的流式 DOM 增量生长（避免流式逐帧高度抖动冲击本仓已压到 `0px` 漂移的 `ANCHOR_START`/`BOTTOM` 锚定；留作远期可选演进）。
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
4. **首批随包库范围与提示词同步**：首批在 `assets/cards/` 引入 UMD 版 Chart.js（约 200 KB）等高复用轻量库，并在包 3 `VISUAL_CARD_HINT` 中精确声明其确定本地 URL 与版本全局变量，避免模型幻觉无效链接。
5. **暂不引入方案 D**，防止外部 CDN 供应链风险、弱网白屏与交互桥互斥导致的体验割裂。

---

## 3. 总体架构、模块边界与配置策略

### 3.1 四包协同数据流

```mermaid
flowchart LR
    P3["包 3：模型可视化引导<br/>(PromptAssembly: VISUAL_CARD_HINT)"] -->|"引导输出 html-card / svg / mermaid"| MSG["助手消息正文"]
    MSG -->|"包 2：HtmlCardSplitter"| SPLIT["Markdown 文本段 + HtmlCard 卡片段"]
    SPLIT -->|"BetterMarkdown + SelectableContent"| TEXT["正文 / 代码块 / 思考链"]
    SPLIT -->|"SafeCardSlotLayout + CardPoolManager"| CARD["ChatCardBlock (CardWebView)"]
    CARD <-->|"包 4：CardClickAuthorization + CardBridgeDispatcher"| STORE["CardStateStore & CardSendConfirmDialog"]
    TEXT -->|"包 1：BetterSelectionContainer + QuoteTextToolbar"| QUOTE["UIMessageAnnotation.QuotedMessage"]
    STORE -->|"确认发送 / 填入输入框"| INPUT["ChatInput (pendingQuote / 待发文本)"]
    QUOTE -->|"点击跳回原消息 / 随下轮发送"| INPUT
```

### 3.2 模块边界划分

- **`bettertext-text`**：扩展 `BetterSelectionContainer` 原生支持 `onQuoteSelection: ((group: Any?, text: String) -> Unit)?`，暴露跨组件选区文本及所属 `group`（不引入 `:app` 模型与业务逻辑）。
- **`app/ui/components/richtext/`**：维护 `QuoteTextToolbar`、`SelectableContent` 与 `SharedSelectableContent`；[HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L129-L227) 与 [Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt#L107-L152) 保持角色卡一键导入、TikZ、全屏代码阅读器与 Mermaid PNG 导出，渲染容器复用统一自适应卡片能力。
- **`app/ui/components/cards/`（包 2 & 包 4 新建子包）**：承载 `HtmlCardSplitter`、`CardRenderPolicy`、`CardDocumentBuilder`、`CardWebView`、`CardPoolManager`、`SafeCardSlotLayout`、`ChatCardBlock`、`CardFullscreenDialog`、`CardImageExporter`、`CardBridge`、`CardClickAuthorization`、`CardStateStore`、`CardSendConfirmDialog`。
- **`app/data/`**：扩展 `DisplaySetting`、`Assistant`、`PromptAssembly`、`PromptInspector`、`FileFolders`、`BackupFolderRegistry` 与 `ConversationRepository`。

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
- **纯函数解析**：
  ```kotlin
  internal fun resolveVisualCardGuidance(
      settings: DisplaySetting,
      assistant: Assistant,
      cardConfig: CardRenderConfig,
  ): Boolean {
      if (assistant.pureRequest || !cardConfig.enabled) return false
      return when (assistant.visualCardGuidanceMode) {
          AssistantVisualGuidanceMode.FOLLOW_GLOBAL -> settings.enableVisualCardGuidance
          AssistantVisualGuidanceMode.ENABLED -> true
          AssistantVisualGuidanceMode.DISABLED -> false
      }
  }
  ```
- 若卡片渲染本身被禁用（`!cardConfig.enabled`），即使打开引导开关也**强制不注入**提示词，避免模型输出了前端无法渲染的卡片源码。

### 6.2 `PromptAssembly` 与 `PromptInspector` 接线

- **[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L63-L84)**：在 `SystemBlockSource` 末尾（`MATH_HINT` 之后）新增 `VISUAL_CARD_HINT`；仅当 `resolveVisualCardGuidance(...) == true` 时在 `buildSystemBlocks` 追加该块。
- **[PromptInspector.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptInspector.kt#L866)**：将 `SystemBlockSource.VISUAL_CARD_HINT` 与 `DIAGRAM_HINT`/`MATH_HINT` 共同归因到 `PromptSegmentKind.RENDER_HINT to labels.renderHint`（无需新增字符串语种字段）。

### 6.3 提示词内容与能力严格同步（约 180–250 tokens）

提示词正文必须严格匹配当前客户端实际支持的渲染能力与安全约束，杜绝「教出跑不起来的代码」：

1. **基础段（必选）**：
   - **何时使用**：当概念演示、函数图像、电路/几何示意图、流程图或交互测验比纯文字更直观时，主动在正文内嵌自包含可视化卡片。
   - **围栏选型分工**：
     - 交互式演示/仪表盘/动态图表/教学控件：` ```html-card `（推荐，不受普通 `html` 折叠设置影响）或 ` ```html `；可首行写 `<!-- title: 简短标题 -->`；
     - 静态矢量几何/结构图：带显式 `viewBox` 属性的 ` ```svg `；
     - 流程图/时序图/状态机：` ```mermaid `；
     - （仅当 `settings.enableDiagramRendering == true` 时补充一句话）：专业科学绘图/TikZ/circuitikz 仍用闭合 `$$ \begin{tikzpicture} ... $$`。
   - **沙箱与布局约束**：
     - 单文件自包含（内联 `<style>` 与 `<script>`），使用原生 HTML/CSS/SVG/Canvas；
     - 严格遵循方案 C 资源约束：明确禁止引用任何外部 `<script src="https://...">` CDN 链接；如需数据统计图等已预置库能力，精确声明本地白名单路径（例如 `https://cards.rikkahub.invalid/assets/chart.umd.min.js`）及其全局变量名；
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

## 8. 分包实施顺序、验证矩阵与门禁清单

严格遵循 **包 1 → 包 2 → 包 3 → 包 4** 分批实施，每批独立验收、独立提交：

| 批次 | 实施内容与核心文件（规划待建/改造） | 自动化单测与门禁 | 真机验收要点 |
|---|---|---|---|
| **包 1** | `bettertext-text`：`SelectionContainer` 支持 `onQuoteSelection(group, text)`；`:app`：新建 `QuoteTextToolbar`、改造 `SelectableContent` / `ChatList` / `ChatMessage` / `ChatMessageReasoning` / `ChatMessageCopySheet`、三语 `strings.xml` | `:bettertext-text:testDebugUnitTest`（新增选区组回调单测）、`:app:testDebugUnitTest`（`QuoteTextToolbarTest`、`MessageQuoteTest`）、`audit_ime_trap.py` | 划选助手正文/拆段气泡/代码块/思考链触发「引用并提问」；系统剪贴板不被改动；发送后点击引用卡正常跳回原消息；多选模式与生成中态不误触 |
| **包 2** | `:app`：`DisplaySettings` / `Assistant` 扩展、新建 `ui/components/cards/`（Splitter/DocumentBuilder/WebView+TouchDecider/PoolManager/SafeSlotLayout/ChatCardBlock/FullscreenDialog/ImageExporter）、`ChatList` 接入 `HtmlCardHost`、`ChatRenderIndex` 豁免 24KB 截断、`Mermaid` 统一高度与手势、`WebViewProcessTimerBudget` 接线、设置页与助手页 UI、三语 strings | `:app:testDebugUnitTest`（`HtmlCardSplitterTest`、`CardDocumentBuilderTest`、`CardPoolAndScrollZonesTest`、`SafeCardSlotGuardTest`、`CardTouchGestureDeciderTest`、`CodeBlockPreviewSettingsTest`）、`audit_ime_trap.py` | 闭合后动态高度生长且封顶可滚不死锁；`input[type=range]` 与内滚区手势顺滑；快速滑动无 `LayoutNode` 崩溃；弹 IME 不重载；超额卡片休眠/唤醒；Haze 液态玻璃主题不掉帧；`ANCHOR_START`/`BOTTOM` 回归通过 |
| **包 3** | `:app`：`PromptAssembly` 新增 `VISUAL_CARD_HINT` 与解析函数、`PromptInspector` 归因映射、设置页与助手页开关、三语 strings | `:app:testDebugUnitTest`（`PromptAssemblyTest` 锁死默认关逐字节一致、开启后顺序/归因、`pureRequest` 与关闭卡片渲染时不注入） | 打开开关后用真实模型验证产出交互教学 HTML/SVG 卡片并顺利在包 2 容器内渲染交互 |
| **包 4** | `:app`：新建 `CardBridge` / `CardClickAuthorization` / `CardStateStore` / `CardSendConfirmDialog`、`FileFolders.CARD_STATES` + `BackupFolderRegistry` + `ConversationRepository` 删除联动、设置页互动与社区兼容开关、三语 strings | `:app:testDebugUnitTest`（`CardBridgeDispatcherTest`、`CardClickAuthorizationTest`、`CardStateStoreTest`、`CardSlashParserTest`、`BackupCoverageTest`） | 点击按钮改状态跨重进持久化；`/send` 或 `requestSend` 必须经确认弹窗；开启外部资源后交互桥隐私 API 硬拦截；删除会话后 `card_states` 文件同步清除 |

**每批通用门禁命令**：

```bash
./gradlew :bettertext-text:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugKotlin
python scripts/audit_ime_trap.py
python -B scripts/test_audit_ime_trap.py
python scripts/audit_docs_status.py
```

**文档同步义务**：包 1 落地后登记 `#2255`；包 2–4 落地时同步更新 [upstream-analysis.md](../../upstream-analysis.md#L2761-L2768) 对 `#2467`/`#2475` 的状态记录并清理过时备注。

---

## 9. 决策日志（Decision Log）与待确认项

| 决策项 | 当前结论 | 备选 | 说明 |
|---|---|---|---|
| **包 4 纳入范围** | **已拍板：纳入** | 暂不纳入 | 默认关闭交互桥；开启时受点击授权 + 确认弹窗 + 外链隐私锁保护 |
| **助手四档与旧设置兼容** | **已拍板：四档 + 保留 `codeBlockAutoPreview`** | 推翻旧字段重做 | 保障现有用户配置与 `CodeBlockPreviewSettingsTest` 零回退 |
| **分批落地顺序** | **已拍板：包 1 → 包 2 → 包 3 → 包 4** | 一次性大合并 | 先低风险闭环划选追问，再稳步建设卡片底座与引导层 |
| **流式渲染粒度** | **一期闭合后渲染，未闭合保持源码** | 一期即做 DOM 增量生长 | 优先保护 `ANCHOR_START`/`BOTTOM` 锚定与稳定性 |
| **#2255 实现路径** | **原生扩展 `BetterSelectionContainer` 传递 `(group, text)`** | 剪贴板拦截方案 | 零剪贴板竞态，且可按 `group` 反查 `messageId` 保留跳转原消息 |
| **外链资源与前端库方案（§2）** | **已拍板：方案 C（方案 B 静态代理 + `assets/cards/` 本地预置轻量可视化库）** | 方案 A / B / D | 兼顾离线可靠性、统计图表表现力与沙箱隔离；具体首批内置库清单随包 2/包 3 确定并在提示词精确声明 |
