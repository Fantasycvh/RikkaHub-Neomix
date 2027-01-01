# 划选引用（#2255）、统一交互式卡片（#2467/#2475）与模型可视化引导详细设计

2026-12-26 · v2 方案已确认（方案 C + 以 HTML/SVG 替换 TikZ 及 T0→T1 衔接），**包 1–5 全部已实施完成**（包 1 划选引用 #2255、包 2 统一卡片引擎、包 3 可视化引导、包 4 卡片交互桥/状态持久化/可选社区兼容、包 5 / T1 原生 TikZ 退场与导出/历史兼容收口）· 起始基线 `c7bbbd7661`，包 5 实施前最后提交 `eaa06c4ec1`；**2026-12-26 增补决定（§11，v3）已确认；C0 已按授权实施并验证，C1 已实施离线图表导出，C2 已接入显式试用，C3 已接入隔离演练，普通版本默认切换尚未放行**

> **2026-12-26 增补决定（已确认，v3）**：采纳 §11 建议并把结论纳入实施边界：数据保持类型化、渲染后端可替换、原生先作参照与兜底；`chart_display` v1 冻结为线/柱/散点，其他表达继续交给 `html-card`；先批准 C0，且不把它与「最终是否默认用 WebView」绑定；认可 C2 显式试用 → C3 分批默认 → 原生完整保留至少一个稳定发布周期 → C5 独立删除，并允许实测不达标时停在中间态。同时确认：关闭 HTML 卡片能力时不绕过用户偏好启动图表 WebView。§1–§10 是既有方案与实施记录，保持原样；该决定本身当时只修订文档。其后按授权独立实施 C0（契约归一、工具诚实失败、坏历史可见与测试），实施范围与验证边界见 [C0 验证记录](../verification/chart-display-c0-2026-12-26.md)；随后实施 C1（C-B），范围及测试见[C1 验证记录](../verification/chart-display-c1-2026-12-26.md)。 C2 的聊天、回退与 PNG 接入见[C2 验证记录](../verification/chart-display-c2-2026-12-26.md)。

> 参考来源：上游 `#2255`、`#2402`、`#2416`、`#2467`、`#2475`，以及 `Yueby/rikkahub`（RikkaHub Ex）PR #1/#2/#10/#13/#22/#24–#27/#30 的卡片引擎与划选引用架构。

---

## 1. 背景、本仓现状勘误与目标

### 1.1 本仓现状核对与文档勘误

[upstream-analysis.md](../../planning/upstream-analysis.md#L2761-L2768) 此前将 `#2467` / `#2475` 备注为「本仓无内嵌 WebView 预览」，**该表述已过时**。当前仓库实际已具备内嵌预览与引用基础设施：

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
- 本仓同时拥有自研 [SelectionContainer.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/text/src/main/java/me/rerere/bettertext/text/SelectionContainer.kt) 与 [Selection.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/text/src/main/java/me/rerere/bettertext/text/Selection.kt)，且 [ChatList.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L778) 采用列表级单一 [SharedSelectableContent](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/SelectableContent.kt#L39-L49) + `BetterSelectionGroup` 架构——`SelectionRegistry` 内部**天然持有当前选区的 `registry.selectedText()` 与所属 `registry.selection?.start?.text?.group`**。

因此本仓采取**零剪贴板拦截、原生支持组溯源**的方案：

### 4.2 组件设计与流程

1. **工具栏与菜单管理（`ui/components/richtext/` 下新建 `QuoteTextToolbar`）**：
   - 参考 `Yueby` PR #30 的 `ActionMode.Callback2` 封装 `QuoteTextToolbar : TextToolbar`；
   - 定义稳定枚举顺序：`SelectionMenuAction`（`COPY`、`QUOTE`、`PASTE`、`CUT`、`SELECT_ALL`、`AUTOFILL`），通过纯函数 `selectionMenuUpdate(previous, labels)` 计算差异，避免每次 `invalidate()` 闪烁重建菜单；
   - `quoteEnabled` 与 `quoteLabel` 随组合更新，在 `DisposableEffect.onDispose` 时主动 `hide()` 防止 `ActionMode` 泄漏；
   - 提供纯函数 `extractQuoteAndClearSelection(selectedText, clearSelection, onQuote)` 供 JVM 单测锁定归一化、空串过滤与选区清空顺序。

2. **打通 `BetterSelectionContainer` 原生引用回调（[SelectionContainer.kt](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/text/src/main/java/me/rerere/bettertext/text/SelectionContainer.kt)）**：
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
   - **2026-12-27 增强（P0 离线缓存固化 + P1 分流与原位回填）**：`tikz_convert_prompt` 按图类型分流 `chart_display` / `html-card` / `svg`（数值不明严禁编造），并新增可确认的「回填替换原 TikZ 片段 + 撤销」流程（不改写其他正文、不新建候选分支、保留消息 `id`）。同时提供纯本地零 Token 的「缓存 SVG 原位固化为 `svg` 围栏」，入口在「设置 → 存储管理 → TikZ 图表缓存」清理弹窗，支持「固化预览并清理缓存」「仅固化到消息（保留缓存）」「直接清理」三种选择。同日下午补充：默认开启独立目录 `tikz_archive` 硬链接归档保护（清 `tikz_cache` 不丢预览、不改正文与原生渲染），弹窗默认主推「仅固化到消息（保留缓存）」，并在存储页顶部保护卡片与消息内已缓存预览工具栏提供显眼的一键固化入口。见[验证记录](../verification/tikz-to-card-conversion-2026-12-27.md)。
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

**文档同步义务**：包 1 落地后登记 `#2255`；包 2–5 落地时同步更新 [upstream-analysis.md](../../planning/upstream-analysis.md#L2761-L2768) 对 `#2467`/`#2475` 的状态记录，并在包 5（T1）更新 [design-native-16kb-alignment.md](design-native-16kb-alignment.md) 与存储管理文档。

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
| **`chart_display` 纳入路线（§11.2–§11.4）** | **已拍板：数据保持类型化，应用从受信模板派生 Web 文档，渲染后端可替换；原生先作参照与兜底** | 只统一外观 / 全部改为自由 HTML / 工具同时产出双份 | 保留 schema、值域校验与紧凑 token；WebView 的启动、内存和槽位成本须实测，不凭「统一」直接切默认 |
| **`chart_display` v1 能力边界（§11.2）** | **已冻结：仅 `line` / `bar` / `scatter`；雷达、双轴、区间标注、参数交互等继续走 `html-card`** | 在 v1 内继续扩词表 | 新能力须走显式新版本与能力协商，旧客户端不得忽略未知语义后仍返回成功 |
| **`chart_display` 契约先行（C0，§11.5）** | **已批准并已实施（2026-12-26）；不与最终是否默认 WebView 绑定** | 等 WebView 方案定论后再修契约与静默失败 | 先统一 ChartModel / 校验并消除「success 但静默不画」；可用性默认不变，C0 阶段只提供原生绘制 |
| **`chart_display` 过渡门禁（C2–C5，§11.5）** | **已认可：C2 显式试用 → C3 分批默认 → 完整稳定发布周期观察 → C5 独立删除；实测不达标允许停靠中间态** | 一次切换 / 达标前删原生 / 为替换而替换 | C2–C4 保留原生自动兜底与回退开关；周期、设备基线与百分比门槛在 C1 实测后冻结，达标前不得进入 C3 |
| **关闭 HTML 卡片时的图表行为（§11.6.1）** | **已确认：不绕过用户偏好启动图表 WebView；原生退场前由原生显示，C5 后不再提供该工具并让历史图走可访问数据表** | 以 `chart_display` 是独立工具为由绕过卡片开关 | `chart_display` 仍是助手可选本地工具；尊重用户关闭 WebView 的意愿不等于参数或消息数据失效 |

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


---

## 11. 增补决定：将 `chart_display` 纳入统一卡片及分阶段过渡（2026-12-26 已确认）

> 本节记载 2026-12-26 确认的分阶段路线。模型只提交结构化数据，客户端负责渲染、降级和导出。最初授权的 C0 已完成，见 [C0 验证记录](../verification/chart-display-c0-2026-12-26.md)。后续按继续实施的要求推进 C1，HTML 导出使用派生文档，C2 在用户显式选择 Web 且助手允许卡片时为聊天与 PNG 启用同一模板。版本默认仍用原生 Canvas。

### 11.1 现状核对：要收编的是什么、缺口在哪里

| 事实 | 当前实现与含义 |
|---|---|
| 工具是助手可选能力 | `chart_display` 是本地工具，仅当助手启用了 `LocalToolOption.ChartDisplay` 才提供给模型（[LocalTools.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/LocalTools.kt)）。工具是否启用由助手决定。C2 仅在用户选择 Web 且卡片获准时启动图表 WebView。 |
| 输入是受约束的结构化数据 | [ChartDisplayTool.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/ChartDisplayTool.kt) 只接受 `line` / `bar` / `scatter`；最多 12 个系列、每系列 2000 个值或点；对象点、类目轴、对数轴、柱图从零起、颜色、轴范围和长度对齐均有独立校验。 |
| 默认展示是原生 Compose | 原生路径中，`ChartBlock` 读取**工具调用参数**，由 `resolveChartContent` 调用 `ChartModel.parse` 解析，再用 `ChartCard` → `ChartPlot` 的 Compose Canvas 绘制（[ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)、[ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt)）。卡片带标题、坐标轴、图例和「图表 / 表格」切换；不依赖卡片交互桥，也没有 `RikkaCard` 状态。Web 试用走 [HostedChartBlock](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/HostedChartBlock.kt)，使用同一模型和共享卡片池。 |
| 历史可重放，因为它保存了参数 | 消息保存的是工具输入和输出，图表每次由输入派生；没有单独的图表数据库、没有渲染快照作为真值。只要参数仍在，换显示后端不需要重生成内容。 |
| 分格式导出 | PNG 按有效偏好渲染。Web 预热失败时使用原生 `ChartBlockContent`。HTML 按原顺序将成功调用放入沙箱 iframe，在文件内嵌入 Chart.js 与静态数据表。禁用卡片时直接导出表格。Markdown 保留调用参数，坏历史可查原文。 |
| 已有可复用的离线图表资产 | `assets/cards/` 已随包提供 Chart.js v4.4.8，方案 C 的 CSP、本地资产白名单与缩略库说明也已成立（§2.3、§6.3）。类型化图表使用相同的本地库和宿主，不授予外部资源或聊天桥权限。 |

以下三项分别由模型路由、契约与故障回退处理。

1. **模型路由已按可用能力区分。** Web 试用、卡片许可、可视化引导和工具可用时，[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt) 与工具描述都提示标准统计图优先用 `chart_display`。缺少工具时不向模型推荐该工具。
2. **C0 与 C1 已处理契约分歧和导出失败。** 工具与读路径使用同一解析器，非法输入不返回成功。聊天和 PNG 的坏历史显示错误卡，HTML 保留错误与原文。导出的数据表在脚本执行前已经存在，只有成功绘制才切到画布。C2 单独验证了宿主回退。
3. **运行时失败与休眠分开处理。** 卡片池正常回收保留占位高度。脚本失败、缺帧超时或渲染进程退出触发单条原生回退，手动重试可创建新实例。非法输入、损坏的历史记录和禁用卡片各自保留原有处理路径。

### 11.2 定位与分工：一个卡片契约，两类生产者

**确认保留 `chart_display` 作为标准统计图的类型化快速通道，不把它扩成通用绘图工具。** 纳入统一卡片的是它的呈现契约与运行时，而不是把它的输入改成模型手写 HTML。

| 维度 | 结构化图表 `chart_display` | 自由式可视化 `html-card` / SVG 卡片 |
|---|---|---|
| 谁产出内容 | 模型只提交标题、系列、数值、坐标轴等数据；绘制模板由客户端拥有 | 模型编写完整 HTML/CSS/JS，客户端只做安全托管 |
| 适合什么 | 常见折线图、柱状图、散点图；要的是数据准确、即时、可读、可切表格、可稳定重放 | 超出类型化词表的雷达图、双轴组合图、注释带、仪表盘、可拖参数曲线、教学仿真等 |
| 数据可信边界 | 有严格 schema 与值域，可验证长度、对数轴正数、最大规模等；原生兜底可完整还原 v1 | 只能做资源与沙箱约束，不能把任意脚本当成可信数据 |
| 成本与稳定性 | 工具参数紧凑，模板固定，离线资产确定，适合高频快速出图 | 输出 token 多、每张卡脚本不同，调试和回归成本高，但表达力强 |
| 在统一引擎中的角色 | **受约束的生成式图表卡片**：不从模型接收可执行代码，由应用生成受控文档 | **开放创作型卡片**：模型脚本在既有沙箱内运行，外部资源与隐私桥边界照旧 |

据此冻结以下边界：

- **v1 词表不膨胀。** `chart_display` 继续只覆盖 `line` / `bar` / `scatter`。雷达图、双 Y 轴、区间阴影、标注线、滑块调参等继续走 `html-card`；若将来确有必要新增类型，应作为**显式新版本能力**（升级工具名或带版本协商的契约）讨论，不能把只有新客户端认识的可选字段塞进 v1 后仍让旧客户端返回 `success`——旧客户端会忽略未知字段却报告已显示，造成静默错绘。保持 v1 小而稳定，也让原生兜底在整个过渡期始终有能力完整渲染每一条合法输入。
- **一次工具调用只对应一张逻辑卡片、一个交付物槽位。** 不能在 `chart_display` 结果后追加一张同数据 HTML 卡，也不能让原生图与 Web 图同时参与布局。后端可以换，交付物不能变成两份。原有的「成功图表切断思考链、不被整轮折叠藏起来」语义（`ChartBlock`、`MessageDisplayDocument`、`WholeTurnFoldingTest`）必须原样保留。
- **生成文档是派生视图，不是新消息内容。** 不把生成的 HTML 写回消息、工具输出、提示词历史或导出之外的存储。唯一事实源仍是 `UIMessagePart.Tool.input`；模板或 Chart.js 升级不迁移旧消息，渲染缓存只能作为可丢弃优化。

**模型路由规则（随开关动态拼接）：**

1. 助手看得到 `chart_display` 且其成功结果可渲染时：标准统计图首选 `chart_display`，不要为了同一张折线/柱状/散点图手写 Chart.js 等价实现；确有自定义交互或类型化 schema 装不下的表达需求才用 `html-card`。
2. 助手看不到 `chart_display`（用户未启用该本地工具）时：保留现有「统计图可用 `html-card` + 本地 Chart.js」引导，不把「首选工具」写成模型无法调用的幻觉。
3. 可视化引导开关仍关闭时，不改写原有提示词前缀；只有实际进入新路径才拼接路由差异。这样默认回退到原生时不会无意中改变未参与灰度用户的提示词与缓存命中。路由规则还须写进 `chart_display` 工具说明，让只看工具清单的模型同样得到一致信号，而不是在两份说明中互相矛盾。

### 11.3 目标架构：数据是源，HTML/SVG 是派生产物

```text
chart_display(args) ──► 规范化校验 ──► ChartModel（唯一中间表示）
                                      │
UIMessagePart.Tool.input（唯一持久化真值）┘ 每次按需派生，不另存快照真值
                                      ├─► NativeChartRenderer（Compose Canvas，参照/过渡兜底）
                                      └─► WebChartRenderer（应用自有模板 + 本地 Chart.js）
                                                │
                              CardDocumentBuilder / CardWebView / 离线资产白名单
                                                │
                              现有卡片池、手势仲裁、高度与生命周期（一套预算）
```

1. **先收口契约与规范化模型（ChartModel / Chart IR）。** 把「什么输入合法」和「合法输入归一化后是什么」放到**同一个不依赖 Compose、WebView 的纯逻辑入口**，工具执行校验与两种渲染器都消费它。原生 `ChartSpec` 与 Web 配置不再各自扫描原始 JSON 并作不同默认化。纯 Kotlin 数据/校验层可被工具层使用，不引入 data→ui 的反向依赖。严格但诚实地处理边界：有限数值、非空系列与数据、长度对齐、对数域正数、颜色格式等；凡是被接受并会影响图的字段，每个后端都必须实现，或在 v1 约定中明确为可忽略的展示建议且不拿它做语义判断。未知语义字段不能默默降级。
2. **Web 文档由应用生成，模型不提供 HTML/JS。** 模板、交互脚本与 Chart.js 都来自随包只读资产；模型只提供数据，经安全编码嵌入（例如转义为不会闭合脚本标签的 JSON），绝不把标题、系列名或颜色直接拼进脚本源码。生成的文档只引用 `cards.rikkahub.invalid/assets/` 下的固定本地文件，不联网、不需要外部资源权限，也不需要启用 `enableHtmlCardInteraction`。**不要顺手给它 `RikkaCard.getVars/getChatMessages` 等桥权限**：它只需要绘图与宿主控制的展示回调，不应获得读写聊天上下文的能力。外部资源开关开启时，这份生成文档仍只用本地资产。
3. **两种后端画出同一个语义，而不是追像素完全一致。** 相同标题、轴标题、类目标签、系列顺序与名称、颜色、数值、轴范围与线性/对数刻度、图例规则和「图表 / 表格」两种查看方式是硬要求；字体抗锯齿与具体像素布局可因渲染器不同而不同。Chart.js 带来的悬停/点按提示是允许的增量，但不能取代原有表格视图。表格既是可读数据也是无障碍与失败时的降级载体；Canvas 本身对读屏不友好，不能把唯一可访问表示藏进纯 Canvas 或 canvas 内部文字。宿主应向模板传入当前语言、主题令牌与必要无障碍文案，保留现有图表控件的可读标签。
4. **复用卡片运行时，不另造第三套 WebView 基础设施。** Web 后端必须走既有的安全文档构造、本地资产拦截、深色主题注入、触摸仲裁、活跃槽位预算与全屏/导出能力。若通用 `ChatCardBlock` 外壳无法保留标题、图例、图表/表格切换与无障碍，可保留一个专用的轻量 Compose 外壳，但其中 WebView 仍由 `CardDocumentBuilder` / `CardWebView` 承载并由同一 `CardPoolManager` 计数，不能绕过池上限或复制一套 CSP。图表 WebView 占用与普通卡片相同的活跃名额；`maxActiveHtmlCards` 从此是「所有托管 Web 卡片的共享预算」，不是另加 1–4 张原生之外的名额。
5. **渲染后端的选择是设备/会话级配置，不是「此刻有没有槽位」。** 同一轮渲染中只挂载所选后端。被池休眠的 Web 图保持占位高度并等待唤醒，**不得因为离屏或被回收就切回原生图**，否则滚动时会看到后端、高度、外观无端切换。只有收到明确失败才在同一次展示中自动降级；降级后本次挂载不再自动升回，避免抖动。后续重新进入页面或用户手动重试才可再次尝试卡片后端，并对相同渲染器版本与相同规格的重复失败做上限或负缓存，不能无限重载。
6. **状态与导出保持可丢弃、可重建。** 类型化图表本身无业务状态，悬浮提示、当前图表/表格模式是展示态，不写 `CardStateStore`，不参与会话备份与删除联动。HTML 导出时，从同一 ChartModel 生成文档，把本地库按既有导出规则内联进沙箱 iframe，使离线单文件能直接出图而不是只有 Input/Output 文本；同时带上可读数据表，脚本不可用时仍能读到数据。PNG 导出对 Web 图用既有离屏/快照机制并确认拿到的是已绘制的图，而不是空白 WebView 或未就绪画布；原生仍是 PNG 后端时继续走原生。Markdown/纯文本至少保留完整可读数据表或原始数据，不得只留下 `Chart displayed to the user.` 这句给模型看的回执。

### 11.4 方案取舍：为什么是「分阶段收编」而不是立即二选一

| 方案 | 做法 | 优点 | 代价与结论 |
|---|---|---|---|
| A. 只统一外观，不动绘制 | 原生图表继续独立，最多统一卡片圆角/标题 | 零 WebView 风险、最快 | 运行时、导出、失败治理仍然分裂；HTML 导出仍是原始工具文本，不算真正纳入。可作为过渡起点，不够作为目标。 |
| **B. 类型化数据 + 应用生成文档，后端可替换**（已采纳） | 冻结 v1 数据契约；统一 ChartModel；Web 渲染器由应用模板生成 HTML，走现有卡片引擎；原生先作对照与兜底，达标后再退场 | 数据准确可校验；离线/安全面可控；导出可复用卡片内联链；失败可回退；不要求模型多写 HTML | WebView 有启动、内存和池竞争成本，必须用真实数据验收，不能只凭「统一」就默认全量替换。 |
| C. 取消工具，让模型都为图表写 `html-card` | 统一到自由 HTML 一条路 | 看似实现最少 | 丢掉 schema/值域保护、紧凑 token、可验证数据、稳定表格与原生兜底；模型脚本错误与样式漂移成为常态；不采纳。 |
| D. 工具同时返回 spec 与现成 HTML | 一次调用双产物或同时绘制两套 | 表面上省去客户端模板 | 两个真值易漂移，输出膨胀，渲染重复，仍要校验与回退；不采纳。生成文档必须由客户端从已校验数据派生。 |

**必须正视的性能取舍：** 标准单系列折线图用 Compose Canvas 很轻；换成 WebView 会引入文档加载、Chart.js 初始化、独立渲染进程内存以及活跃槽位竞争。统一带来的收益是交互提示、统一外观/导出、降级治理和后续复用，但收益是否覆盖成本要用数据说话。因此本方案特意设置**可停靠的中间态**：若 Web 后端在真机上达不到启动/滚动/内存预算，可以只保留「统一契约 + 修复静默失败 + 生成式 HTML 导出 + 原生主渲染」，而不强行切默认。路线确认不等于无条件进入 C3：是否让 WebView 接管默认渲染，取决于 C1/C2 实测能否达到届时冻结的门槛；未达标或收益不足时执行停靠选项，不为「完成替换」而替换。

### 11.5 过渡路线：从基线到退场的六个门（C0–C5）

C0 已完成共享模型和原生回归。C1 已接入 HTML 导出，结果见[C1 验证记录](../verification/chart-display-c1-2026-12-26.md)。C2 已接入显式试用，验收范围见[C2 验证记录](../verification/chart-display-c2-2026-12-26.md)。C3 已加入构建批次和回退验证，见[C3 隔离演练记录](../verification/chart-display-c3-2026-12-26.md)。默认切换、扩大范围与原生退场仍未放行。

| 阶段 | 主要交付 | 默认行为与退路 | 进入下一阶段的条件 |
|---|---|---|---|
| **C0 基线固化与契约归一**（已实施，见 [验证记录](../verification/chart-display-c0-2026-12-26.md)） | 抽出共享纯逻辑 ChartModel / 规范化校验；冻结 v1 合法/非法样例与原生语义基线；让「成功但无法绘制」可见；补边界测试 | 可用性默认零变化，只修静默吞错；原生仍是唯一绘制后端 | 两类解析对合法输入给出一致模型、对非法输入不返回可显示成功；坏历史记录不再白屏；现有原生测试全绿 |
| **C1 派生 Web 渲染器与导出旁路** | 应用自有模板 + 本地 Chart.js；统一主题/布局/表格/无障碍；先在调试画廊与测试宿主中运行；HTML 导出是首个生产消费者；PNG 仍用原生 | **聊天默认仍为原生**；不把实验渲染器挂到普通消息；PNG 零切换 | 三种图型/明暗/窄宽/离线等语义对照通过；HTML 单文件离线可画出且数据可读；无远程请求 |
| **C2 受控试用（显式 opt-in，已接入，验收中）** | 接入真实卡片宿主/池/手势/失败回调/自动原生兜底；整个设备在实验开关打开时走 Web 后端；本地诊断计数与用户可关闭入口 | 默认原生；打开实验开关且该助手允许卡片的用户，整台设备一致地首选 Web（不是逐条随机；禁止卡片的助手仍走原生）；单条运行时失败降级原生并提示可重试；关闭开关恢复原生 | 真实聊天、全屏、导出、池争用与失败注入通过；预算达标；无 P0 级错绘、白屏、崩溃或隐私问题 |
| **C3 分批默认开启**（仅隔离演练） | 满足门槛后，按版本发布渠道/安装批次把新安装或升级后的默认后端切到 Web；原生代码继续随包保留作自动兜底 | 默认 Web，**可随时切回原生**；不按可见性/槽位切换；没有远程灰度设施时就不声称可远程熔断，以新版本默认值或本地开关回退 | 一个完整稳定发布周期观察：无 P0；兜底率、终端失败率、性能、导出均未越过冻结门槛 |
| **C4 烘烤观察** | 原生兜底与回退开关继续保留并随正式版本发布，不以「内测两周没问题」替代正式版本观察；持续汇总本地诊断/用户反馈 | 与 C3 相同但范围扩大；用户仍可退回原生 | 完整稳定周期内无必须回退的系统性问题；回退路径实际演练过 |
| **C5 原生绘制退场** | 单独收口：删除或停用 Compose 绘制几何/刻度/Canvas 后端，保留 ChartModel、格式化与数据表等仍有用的纯逻辑；更新架构、提示词、导出、测试与文档 | 不再有原生图表兜底：卡片失败显示明确错误 + 可访问数据表 + 重试；回退只剩上一安装版本/修复版本，不能依赖「随时切原生」 | 只在 C4 达标后执行；此提交不做无关行为修改，不重新引入第二套画图库 |

以下实施约束随本决定一并固定：

- **C0 作为首个批准项独立交付。** 它不依赖「是否最终采用 WebView」的决定，本身修的是「成功却白屏」的诚实性问题，风险低、收益直接。即使最终按允许的停靠选项停在原生主渲染，这一步和 C1 的 HTML 导出仍然有价值。
- **“影子对照”只发生在测试/受控诊断，不在普通聊天里双渲染。** 为了比较而在每条消息同时启动 Canvas 与 WebView 会翻倍耗电、内存和槽位压力。语义对照在 C1 的固定夹具、调试画廊和离线快照完成；线上一次只呈现一个后端。
- **C2 采用整设备/会话的明确模式。** 不能让同一台设备里折线走 Web、柱图走原生只因为某类型先开放，否则用户在同一条回答里看到两张风格与交互不同的卡，问题定位也会被混合。新图型在 v1 之外走创作卡，不与灰度耦合。
- **C3 的切换发生在页面重开或进程自然重建后。** 不在用户滚动时逐条改后端；设置变更也应给出一致的重新渲染，而不是让已经绘好的部分与后面的部分属于不同版本。若产品希望「用户切换开关后立即可见」，对当前会话整体重建卡片宿主即可，仍不做逐图翻转。
- **C5 是独立清理，不趁机型大改顺手做。** 与 TikZ 的 T0→T1 同理：原生绘制只有在默认 Web 已经覆盖真实版本周期后才删；删除前先保证 HTML/PNG 导出已不依赖原生绘制，否则退场会让旧导出能力一起消失。

### 11.6 回退、失败处理与历史兼容

#### 11.6.1 配置与用户同意

新增一个专用的图表渲染后端偏好，初始默认是原生，C2 仅对实验用户可切换；到 C3 才可把新安装默认值改为 Web。它是本地持久设置，不改变 `chart_display` 参数格式或会话数据。偏好必须是三态：**跟随版本默认 / 固定原生 / 固定 Web（实验）**。缺省以及不含该字段的旧备份一律解析为「跟随版本默认」；只有用户明确选择固定原生或固定 Web 才写入。不要在 C2 首次启动时把原生默认值固化进存储，否则 C3 的默认切换对老用户会静默失效，或反过来让从未表态的用户意外参与实验。有效后端按以下优先级决定：

1. 用户/实验开关明确选原生 → 原生（C0–C4）。
2. 选择跟随新默认，但**现有卡片开关不允许启动 Web 卡片**（全局 `enableHtmlCards` 关闭，或助手 `htmlCardMode == DISABLED`，按现有实际解析结果）→ 仍用原生，**不能因为 `chart_display` 是独立工具就绕过用户关闭卡片的意愿**。
3. 卡片被允许且默认/实验选择 Web → Web；单次运行时失败按 §11.6.2 降级。

C5 删除原生后，若卡片仍被关闭，就不得继续向模型提供注定无法展示的 `chart_display`；历史消息不启动 WebView，显示可读数据表与「卡片渲染已关闭」说明。今日 `chart_display` 可在关闭 HTML 卡片时照常原生显示，这是现有行为；迁移期用原生保持它，最终若用户明确拒绝 WebView 则尊重拒绝并诚实降级，而不是偷偷开 WebView。

#### 11.6.2 失败处理阶梯：休眠不是失败，白屏不是可接受降级

| 情形 | 如何判定 | C0–C4（原生仍在） | C5 之后 |
|---|---|---|---|
| 模型本次参数非法 | 共享规范化校验失败 | 工具返回错误，不返回 `success = true`（不可绘制即不宣称成功），让模型修正；不创建空卡 | 同左 |
| 历史消息 `success=true` 但参数无法完整解析 | 读路径规范化失败（旧坏数据、手工编辑、导入损坏等） | 不绘制部分数据冒充全量；显示紧凑错误说明与可读的原始数据/表格（若可恢复），不整段消失 | 同左，且不依赖原生 |
| 本地资产缺失、脚本异常、初始化未完成 | Web 宿主收到错误或超时，且没有已绘制帧 | 本次只切一次原生兜底，保留内容，显示不打断阅读的状态提示与「用卡片重试」；同一规格/版本不再无限自动重试 | 显示可访问数据表 + 错误说明 + 重试新实例；绝不白屏 |
| 原生兜底也失败（通常是历史坏数据或环境异常） | 原生同样不能产生有效绘制 | 落到表格/原始数据/错误说明 | 不适用（已无原生） |
| 卡片被池休眠、滚出视口、重建 | 宿主槽位状态，不是渲染错误 | 保持占位与高度，等待唤醒；**不降级、不计数为失败** | 同左 |
| 用户关闭卡片能力 | 有效配置为不允许 WebView | 选择原生是其正当结果，不是故障；不提示错误 | 不提供注定不可展示的工具；历史走表格降级 |
| 用户主动切回原生 | 配置变更 | 新会话/重开后整体原生，无数据迁移 | 设置项随能力退场调整，不保留失效承诺 |
| HTML/PNG 导出失败或超时 | 导出管线的明确结果 | PNG 保留原生路径；HTML 导出若失败应明确提示/回退到数据表文档，不能让用户以为导出图成功却拿到空白 | HTML 数据表兜底；PNG 若不能用离屏图，导出数据表/摘要并说明，不静默丢图 |

重试与状态是展示态：自动兜底后本次挂载保持原生；用户手动点重试才创建新的 Web 尝试。失败记忆可以用「模板/渲染器版本 + 规格内容摘要」作键，但它只留在内存或可丢弃诊断中，不作为消息真值，也不能因为旧版本失败就永久禁止新版本尝试。**任何情况下用户都应能读到数据**：图是数据的一种视图，不是数据唯一的存放处。

#### 11.6.3 必须守住的历史兼容不变量

1. **消息与导出输入不被改写。** 已存的 `chart_display` 工具调用参数、输出 JSON、分支选择、消息 ID 与顺序都不因换后端改变；不要求模型重新生成旧图，不批量把历史迁成 `html-card`。后端偏好属于客户端设置，不属于会话内容。
2. **同一交付槽位与折叠语义不丢。** 成功的类型化图表仍替换工具过程行，仍切断思考链、仍由整轮折叠保护；离线展示文档中仍占同一个索引。Web 加载中/失败时不能把它降成普通工具步骤而被折叠隐藏。
3. **没有持久数据迁移可回滚。** 类型化图表不写 `CardStateStore`，不需要数据库迁移或备份格式变更；删除生成缓存、关闭开关、换回原生都不丢数据。真正动的只有客户端展示选择与代码。
4. **导出不倒退。** 原生还在时 PNG 基线保持；Web 接管后，HTML 离线图、PNG 长图、失败时的数据表都必须有回归。不可把原先至少可读的原始数据导出变成一句空回执。
5. **安全边界不因「统一」扩大。** 生成式图表文档不需要交互桥、不拿聊天变量、不放行远程脚本/CSS/字体；本地 Chart.js 版本固定、走白名单。外部资源总开关的隐私约束继续适用于自由 HTML 卡片，不被类型化图表绕过或反向收紧。

#### 11.6.4 可观测性与回滚的现实边界

- 需要从宿主和生成模板回报可区分的事件：开始挂载、已得到非空画布的有效绘制帧、明确失败类别（规格不合法 / 资产或脚本 / 超时 / 宿主环境）、原生兜底、手动重试、导出成功或失败。仅有 `onPageFinished` 不等于 Chart.js 已画出来；仅有工具 `success` 更不等于用户看见。
- 诊断默认只留在本机，记录渲染器/模板/Chart.js 版本、图型、点规模、耗时、失败码、是否兜底等最小必要信息；**不记录标题、系列名、数值、聊天片段或可逆内容摘要到日志**。项目当前没有证据表明已有服务端遥测/远程配置，因此规划不能假设一个不存在的远程熔断平台：自动兜底处理单次故障；系统性回退靠本地开关（C2–C4）或发布新版本改默认值。若未来有经同意的遥测，再谈灰度与自动熔断。
- 下表保留设计时的参考门槛，便于追溯。C1 已在 PJX110 上完成单图对照，后续使用 [C1 验证记录](../verification/chart-display-c1-2026-12-26.md) 中的设备、样本量、预算与观察周期。真实列表和受控发布样本仍须在 C2 验收，达标前不得进入 C3。

| 类别 | 设计时的参考门槛 |
|---|---|
| 正确性与安全 | 固定夹具零错绘、零成功白屏、零未经允许的网络请求或桥权限；线上确认任何数据错绘/泄露/新增崩溃或 ANR 即停止扩大并回退默认 |
| 渲染可靠性 | 需要原生兜底的卡片失败率建议不超过 0.5%；兜底后仍不可读的终端失败建议不超过 0.1%；池休眠误计失败必须为 0，所有失败都有可见出口 |
| 性能与资源 | 首帧时间、快速滚动掉帧、峰值内存、WebView 进程数与 ANR 以 C0/C1 基线设预算；冷启动额外时延 p95 建议控制在产品可感知阈值内（例如参考机不超过数百毫秒量级），未达预算不进入 C3 |
| 导出 | HTML 离线出图与数据表可读、PNG 包含完整图或无图时明确说明，成功率不得低于原基线；不得出现「导出成功但图空白」 |
| 样本覆盖 | line / bar / scatter、单/多系列、线性/对数轴、明暗主题、窄宽屏、字体缩放、离线冷启动、池回收恢复、进程重建、导出和失败注入均有覆盖；至少经过一个受控发布周期，不能以小样本内部演示代替 |

### 11.7 实施拆分与验证矩阵

工作拆成可单独验收、可停在中间态的四个实施包（沿用 C-A–C-D 命名，不占用既有的包 1–5 编号）：

| 实施包 | 范围 | 主要验证 |
|---|---|---|
| **C-A 契约与诚实性**（不依赖换后端） | 共享 ChartModel/规范化校验；读路径坏数据可见；工具输出不再对不可绘制输入宣称成功；补齐边界与特性测试 | 纯逻辑单测覆盖最大值与边界：12 系列、2000 点、空 series/values/points、长度不齐、非有限数、log 非正数、bar 范围限制、轴 min≥max、scatter/values 混用、颜色与类目类型；原生现有行为回归；坏历史输入不白屏 |
| **C-B 生成文档与离线导出** | 应用模板、JSON 安全嵌入、Chart.js 配置、主题/标题/轴/图例/表格/无障碍；HTML 导出接入与新渲染器对照夹具 | 转义/注入测试（标题或系列名含标签、脚本闭合串、Unicode）；离线无网加载；坏资产/脚本异常注入；图表与数据表一致性；导出单文件浏览器离线可读 |
| **C-C 卡片托管与回退（C2）** | 实验开关、共享池名额、触摸与内滚、高度与休眠、绘制就绪/失败回调、单次原生兜底、手动重试与本地诊断；PNG 离屏快照 | 宿主集成与失败注入：池满/休眠/唤醒不误降级；快速滑动锚点稳定；弹 IME/旋转/进程恢复；WebView 缺帧超时确实兜底；不无限重试；禁用卡片时不启动 WebView；交互桥关闭仍可显示；测量首帧与内存 |
| **C-D 灰度和收口（C3–C5）** | 分批默认值、观察门槛、回退演练、单独的原生绘制移除提交、文档与提示词最终同步 | 各发布渠道默认值测试；开关切换一致；旧备份/旧设置可读；完整回归 + `audit_ime_trap.py`（A/A'=0）、`audit_docs_status.py`（L/N=0）；C5 后仍可重放历史、导出与表格兜底 |

C-A 与 C-B 已分别实施，参见 [C0 验证记录](../verification/chart-display-c0-2026-12-26.md) 和[C1 验证记录](../verification/chart-display-c1-2026-12-26.md)。C-C 已实施，见[C2 验证记录](../verification/chart-display-c2-2026-12-26.md) 与[C2 补充场景验证](../verification/chart-display-c2-lifecycle-2026-12-26.md)（补齐合成宿主下的长历史池争用休眠恢复、软键盘 IME 保活、横竖屏旋转重建、进程杀死重放与多页分页 PNG 捕获，另含 50 对冷启动复核）及[完整 ChatPage 隔离验收](../verification/chart-display-chatpage-e2e-2026-12-27.md)（真实 `RouteActivity`/`ChatPage`/Room/`ChatService` 下端到端工具流、长历史池与切片、软键盘与旋转、原生回退优先级与 15,000px 分页 PNG）。隔离验收不能替代受控发布周期，C-D 的 C3 部分已实现构建默认值、用户覆盖与回退演练，见[C3 隔离演练记录](../verification/chart-display-c3-2026-12-26.md)。普通版本仍按 C2 运行。

### 11.8 已确认事项与实施状态

以下结论于 2026-12-26 由用户明确采纳；状态以本文修订时点为准，不把「已确认」写成「已实现」。

| 事项 | 确认结论 | 当前状态与下一步 |
|---|---|---|
| **总体路线** | 已采纳「数据保持类型化、渲染后端可替换、原生先作参照与兜底」；数据是唯一真值，Web 文档由应用派生，不在普通聊天中双渲染 | 作为设计约束生效；C0 已先行收口共享模型、校验与坏历史可见性；C1 已接入离线导出，C2 提供 Web 试用，普通聊天默认原生 |
| **`chart_display` v1 范围** | 已冻结为 `line` / `bar` / `scatter` 标准图；雷达图、双 Y 轴、标注线、参数交互等超出词表的表达继续交给 `html-card` | 对新设计、工具说明与提示词生效；未来新增能力须显式版本化，不向 v1 偷加语义字段 |
| **C0 先行** | 已批准先实施契约归一与诚实失败，不等待「最终是否默认用 WebView」的结论，也不与之绑定 | **已批准并已实施、完成 JVM 侧验证（2026-12-26）**；对应实施包 C-A。范围与未做真机/截图验收的边界见 [C0 验证记录](../verification/chart-display-c0-2026-12-26.md) |
| **过渡路线与停靠选项** | 已认可 **C2 显式试用 → C3 分批默认 → 原生完整保留至少一个稳定发布周期 → C5 独立删除**；若实测证明成本高于收益或未达冻结门槛，允许停在原生主渲染 + 统一导出 | C2 已接入，按 §11.5 继续验收；观察周期、设备基线与门槛见 C1 验证记录，达标前不得进入 C3，C5 不得与默认切换或功能修改混做 |
| **用户关闭 HTML 卡片能力时** | 不启动图表对应的 WebView：原生退场前走原生，C5 后不再向模型提供该工具，历史图走可访问数据表与说明 | HTML 导出保留静态表格和完整原始参数，不加载脚本。聊天和 PNG 使用原生 |

当前已实施 C3 的构建批次控制与隔离演练。普通构建继续按 C2 显式试用，在外观设置的代码显示设置中选择「图表渲染方式 → Web（实验）」。旧设置跟随版本默认，固定原生或 Web 的选择跨版本保留。正式默认切换与原生退场仍受 §11.5 约束。
