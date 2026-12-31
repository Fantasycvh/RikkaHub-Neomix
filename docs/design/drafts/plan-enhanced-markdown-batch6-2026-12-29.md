# 增强型 Markdown 与原生可视化体系 · 第六批实施规划

2026-12-29 · **已实施核心功能**，具体范围与差异见[第六批验收](../verification/markdown-second-round-batch6-2026-12-30.md)。依赖 [第五批规划](../completed/plan-enhanced-markdown-batch5-2026-12-29.md) 完成；基于 `cc6440cb78` 基线设计。

承接 `cc6440cb78`（Mermaid 按卡片宽度自适应与消除多余留白）与前五批的契约规范，本文档定义第二轮深化的第二期工程——**第六批：统一图形工具栏、分类型自动收边、统一全屏查看器与大型图形阅读增强**。

## 一、现状痛点与目标定位

核对 `cc6440cb78` 后，聊天区各类可视化块仍存在四类体验割裂与空间浪费问题：

1. **双层工具栏占用空间**：在 [HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt) 渲染闭合的 `mermaid` 代码块时，外层代码框顶栏显示复制/下载/代码全屏，内层 [Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt) 底部又再挂一行「全屏预览 + 导出 PNG」按钮，纵向重复占位且操作心智分散。
2. **全屏查看体验割裂**：Mermaid 与普通 HTML/SVG 代码预览点击全屏跳转到通用 [WebViewPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/webview/WebViewPage.kt)，仅有网页刷新与控制台日志；而 `html-card` 与 Web Chart 使用独立的 [CardFullscreenDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardFullscreenDialog.kt)，原生 [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt) 甚至尚无统一全屏与导出入口。
3. **收边与尺寸策略不统一**：Mermaid 已按卡片宽度适配，但纯 SVG 代码块、RikkaEdu 矢量图、`ChartCard`（目前绘图区硬编码 `220.dp` 高度）及含空白透明边距的位图缺少安全边界收敛与恢复机制。
4. **大图可阅读性不足**：复杂 Mermaid 流程图、多层思维导图、架构图按手机宽适配后字号偏小，缺少双指平移缩放、小地图导航、节点文字搜索与上下游高亮。

第六批目标是将上述能力收口到一套**统一非破坏式的可视化工具栏 + 安全自动收边 + 矢量/卡片统一全屏查看器**体系，同时严格保障 PNG 导出首帧洁净、WebView 池隔离与列表滑动手势不抢占。

---

## 二、实施范围与模块设计

### 6A · 统一图形工具栏与 Mermaid 双栏合并

1. **统一顶栏组件**（`app/src/main/java/app/androidrik/rikkahub/ui/components/visual/VisualBlockToolbar.kt`（新））：
   - 统一精简顶栏布局：**左侧类型标识 + 标题**，右侧提供高频动作与 `⋮` 溢出菜单，节省聊天消息区纵向高度：
     - 高频直达按钮：适应模式快捷切换（`适宽` / `完整` / `原尺寸`）、预览与源码切换、全屏查看。
     - 溢出菜单项：适应宽度、适应完整图形、原始尺寸、自动收边 / 恢复原边界（仅支持收边的图形显示）、查看源码、保存图片、复制源码、分享图片（支持图/表切换的组件同时保留其专属切换按钮）。
   - 支持导出上下文短路：在 `LocalExportContext.current == true`（[CardSnapshotRenderer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardSnapshotRenderer.kt) 离屏截屏或长图导出首帧）下自动隐藏整个工具栏，避免导出图片带出交互按钮。
2. **Mermaid 与纯 SVG 围栏双栏合一**（[HighlightCodeBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt)、[Mermaid.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/Mermaid.kt)）：
   - 当 `completeCodeBlock == true` 且语言为 `mermaid` 或 `svg` 时，`HighlightCodeBlock` 外层顶栏切换为 `VisualBlockToolbar`，移除 `Mermaid.kt` 原有底部的 `IconButton` 操作栏，避免双工具栏。
   - **流式期退避原则**：在代码围栏尚未闭合前（`completeCodeBlock == false`），继续走轻量纯代码展示，不挂重型图表工具栏与 WebView，防止高度反复跳变。
3. **对齐卡片与图表块菜单**（[ChatCardBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/ChatCardBlock.kt)、[ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt)、[HostedChartBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/HostedChartBlock.kt)）：
   - [ChatCardBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/ChatCardBlock.kt) 在保留现有折叠标题、WebView 池候选调度及双向交互桥（`LocalCardChatHost`）前提下，复用到同一份溢出菜单语义（补充适应模式与可选紧凑模式，内部继续走 [CardImageExporter.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardImageExporter.kt)）。
   - 为原生 [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt) 补齐统一的源码（JSON 规格）复制、全屏查看与保存/分享 PNG 入口，与 Web Chart（[HostedChartBlock.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/HostedChartBlock.kt)）对齐交互能力。

### 6B · 分类型安全自动收边与动态高度

按图形类型实行差异化非破坏式收敛策略，**所有自动收边均为只读渲染投影，保留原始源码与默认回退按钮**：

| 图形类型 | 自动收边与自适应方案 | 安全红线与回退机制 |
| --- | --- | --- |
| **Mermaid** | 保留 `cc6440cb78` 卡片宽适配与空 tooltip 修复；额外在前端注入安全 `getBBox()` 收边脚本计算紧凑 `viewBox` | 含 `<filter>`、`<foreignObject>` 复杂嵌套或非有限坐标时保守保留原 `viewBox`；随时可切换「恢复原边界」 |
| **纯 SVG** | 新建 `scripts/card-libs/svg-trim.js`（新），遍历可见图形元素 `getBBox()` 并叠加描边宽度/箭头 `marker` 安全边距生成紧凑 `viewBox` | 识别 `<filter>` / `<clipPath>` / 负外延文字标签或空边界时自动回退原边界，绝不裁断箭头和标签 |
| **RikkaEdu 矢量** | [edu-core.js](../../../scripts/card-libs/edu-core.js) 的 `layoutGantt` / `layoutMindmap` / `layoutGraph` 直接在布局阶段输出内容包围盒边界并写入 `data-rikka-bounds` | 保持第四批已验证的 `max-width:100%` 响应式缩放；高度由外框容器精确汇报 |
| **原生 Chart** | [ChartCard.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartCard.kt) 与 [ChartPlot.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/charts/ChartPlot.kt) 取消固定 `220.dp` 高度，改为按类目/系列/图例换行与轴标题行数动态计算绘图高度 | 受 `160.dp..380.dp` 安全区间钳制，既消除短柱状图底部大块留白，也避免超长系列挤压缩小 |
| **HTML 卡片** | 默认严格尊重卡片自身排版与设计留白；仅在工具栏菜单提供用户主动勾选的「紧凑模式」（压缩外层冗余内边距） | **严禁**对任意 HTML 卡片执行默认像素级裁剪，防止破坏交互区域或卡片美学 |
| **位图图片** | 在 [ImagePreviewDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ImagePreviewDialog.kt) 菜单提供用户主动触发的「裁剪透明边缘」预览与导出 | 仅在检测到透明边框且非破坏性生成临时裁剪位图后生效；原图链接与本地缓存文件保持原样 |

### 6C · 统一全屏查看器与大型图形阅读增强

1. **统一全屏查看宿主**（`app/src/main/java/app/androidrik/rikkahub/ui/components/visual/VisualFullscreenViewerDialog.kt`（新）、[CardFullscreenDialog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardFullscreenDialog.kt)）：
   - 演进 `CardFullscreenDialog` 为统一全屏查看容器 `VisualFullscreenViewerDialog`，统一承接：Mermaid 图形、纯 SVG、HTML 卡片（含 `RikkaEdu` 教学图谱）、Web Chart 与原生 `ChartCard`。
   - Mermaid 全屏与纯 SVG 预览不再跳出到通用网页浏览页 [WebViewPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/webview/WebViewPage.kt)（保留普通外部 URL 和普通 `html` 页面跳 `WebViewPage` 的能力）。
   - 查看器顶栏集成统一图形动作：适应模式切换（适宽 / 完整 / 原尺寸）、自动收边切换、搜索/小地图开关（大图可见）、源码切换、保存 PNG、分享 PNG。
2. **大型矢量图阅读增强（Mermaid / 纯 SVG / `RikkaEdu.mindmap`、`graph`、`gantt`）**：
   - **手势与复位**：全屏查看器内支持双指捏合缩放（`0.5x`–`6.0x`）、双击放大/还原、自由拖拽平移，以及一键「适应全图 / 还原视角」。
   - **视口保持**：采用归一化内容中心坐标 `(cx, cy)` 与相对缩放倍率保存状态（`rememberSaveable`），横竖屏旋转后按新窗口尺寸重建变换矩阵，尽量保持用户当前阅读区域不丢失。
   - **缩略小地图**：支持可折叠悬浮小地图，显示全图轮廓与当前视口矩形高亮，拖拽或点击小地图可快速跳转位置。
   - **节点搜索与上下游联动**：
     - 全屏内支持按关键词搜索 `<svg>` 中的 `<text>` / 节点标签，列表列出命中项，上下切换并自动平移/居中聚焦高亮。
     - 点击图元节点时突出关联邻接边与直接上下游节点（`RikkaEdu.graph`/`mindmap` 已有语义直接复用，Mermaid 按标准化 SVG edge/node DOM 类名提取邻接关系；自由结构纯 SVG 找不到明确边关系时静默降级为单节点高亮，不误判连线）。
3. **导出与 WebView 生命周期一致性**：
   - 复用 [CardImageExporter.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardImageExporter.kt) 现有的 `captureBitmap` / `captureFullBitmap` 与 `4096` 单边 / `8M` 像素预算限制；含 `<foreignObject>` 的 Mermaid Canvas 污染继续安全降级为 WebView 整视口抓取或整图拼接。
   - 全屏切换与退回聊天列表时严格清理临时 WebView 引用与注册状态，不破坏 `HtmlCardPool` 最大并发卡片上限与后台暂停策略。

---

## 三、合同红线

1. **非破坏性视图投影**：适应模式切换、自动收边、图片透明边缘裁剪、全屏搜索与节点高亮均为客户端瞬态视图行为，不得修改原始 Markdown、聊天数据库或助手消息缓存。
2. **手势裁决零倒退**：内联小地图、卡片交互和横向大 SVG 必须继续遵守 `attachCardTouchArbiter` 裁决契约；多指自由缩放和平移仅在全屏查看器开启，严禁在聊天信息流内联卡片劫持纵向滑动或 `<input type="range">` 拖动。
3. **安全收边保底**：遇到 SVG `<filter>` 阴影、外置 marker 或解析异常时必须安全回退原始 `viewBox`；任意通用 HTML 卡片永不默认执行像素裁边。
4. **导出首帧纯净与全离线**：导出长图或预热离屏快照（[CardSnapshotRenderer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardSnapshotRenderer.kt)）时不渲染任何工具栏浮层；`svg-trim` 及大图阅读辅助脚本 100% 本地内联执行，零外部网络请求。
5. **串行与发布红线**：严格串行执行 Node 与 Gradle 构建验证，未经用户明确授权绝不执行 `git push`。

---

## 四、分批交付顺序与验收矩阵

1. **子批 6A · 统一图形工具栏与 Mermaid 双栏合并**：新增 `VisualBlockToolbar.kt`（新），改造 `HighlightCodeBlock.kt`、`Mermaid.kt`、`ChatCardBlock.kt` 与 `ChartCard.kt`；放行：`LocalExportContext` 导出首帧隐藏顶栏、流式闭合前退避、Mermaid 不再出现双按钮栏，编译与相关单测全绿。
2. **子批 6B · 分类型安全自动收边与动态高度**：新增 `scripts/card-libs/svg-trim.js`（新）与 Node 单测，改造 `edu-core.js`、`ChartCard.kt`、`ChartPlot.kt` 与 `ImagePreviewDialog.kt`；放行：描边/箭头/滤镜/透明 PNG 纯函数与单测全通过。
3. **子批 6C · 统一全屏查看器与大型图形阅读增强**：新增 `VisualFullscreenViewerDialog.kt`（新），改造 `CardFullscreenDialog.kt` 与查看器内部 WebView 桥接脚本；放行：缩放范围、归一化视口横竖屏保持、搜索居中、上下游高亮与导出共享契约单测通过，WebView 回收重建无泄漏。
4. **子批 6D · 全量回归、历史回放与 PJX110 隔离真机验收**：
   - 在 PJX110（`-PbackupIsolatedTests=true`）隔离包实测并拉取真机 PNG 对比检查：① Mermaid / 纯 SVG 合并单工具栏前后聊天正文纵向节省与导出图干净无工具栏；② 大型 Mermaid / `RikkaEdu` 思维导图全屏缩放、小地图显隐、关键词搜索定位与节点上下游高亮；③ `<filter>` 阴影 SVG 与 `RikkaEdu` 甘特图收边及恢复原边界不裁箭头标签；④ 含透明边距 PNG 主动裁剪导出效果；⑤ 历史会话消息重入与横竖屏旋转保持视口、WebView 回收重开正常。
   - 串行跑通 `npm test`、`:bettertext-markdown:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin` 及所有静态审计，产出 `docs/design/verification/markdown-second-round-batch6-2026-12-29.md`（新）后本地提交。
