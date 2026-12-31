# 增强型 Markdown 与原生可视化体系 · 第四批实施规划

2026-12-29 · **已完成验收**（[第四批验收](../verification/markdown-interactive-batch4-2026-12-29.md)）。基线 `aa739f6935`。

基于前三个批次落地的统一容器解析、原生 Markdown 结构化组件及数据图表体系（[第一批规划](plan-enhanced-markdown-batch1-2026-12-29.md)、[第二批验收](../verification/markdown-structured-batch2-2026-12-29.md)、[第三批验收](../verification/markdown-visualization-batch3-2026-12-29.md)），本文档定义**第四批：交互式教学与探索 + 可视化能力库**的架构设计、契约红线与分批验证方案。

## 一、实施范围与核心定位

1. **轻量离线交互教学/探索库 `rikka-edu.min.js`（`RikkaEdu`）**（`scripts/card-libs/edu.js`（新）、`scripts/card-libs/edu-core.js`（新）、`app/src/main/assets/cards/rikka-edu.min.js`（新））：
   - 完全自研、零第三方运行库与外部 CDN 依赖，沿用现有 `CardDocumentBuilder` 沙箱 CSP 与 `https://cards.rikkahub.invalid/assets/rikka-edu.min.js` 本地白名单。
   - 首屏同步完成首帧绘制，兼顾离线静态 HTML 导出、`BitmapComposer` PNG 截图及 `@media print`（打印时显露闪卡背面、测验解析与步骤摘要）：
     - **科学与数学参数实验室** `RikkaEdu.lab`：滑块/开关/枚举分段控件 + 实时指标条 + 动画播放/暂停与重置 + `rikka-theme-change` 自动重绘。
     - **编程算法与代码步进器** `RikkaEdu.stepper`：分步播放/拖动 + 代码行高亮 + 数组/柱条指针与变量观测区。
     - **知识学习组件** `RikkaEdu.flashcards`（正反翻转、提示、Shuffle 与掌握计数）与 `RikkaEdu.quiz`（单选/多选、判分、解释说明）。
     - **项目管理可视化** `RikkaEdu.gantt`（甘特图时间刻度、进度填充、里程碑与依赖连线）与 `RikkaEdu.board`（按标签筛选的多列任务看板与会话内移动）。
     - **文档关系图谱** `RikkaEdu.mindmap`（可折叠分支思维导图 SVG）与 `RikkaEdu.graph`（防环分层架构/概念图，点击节点高亮邻接边）。
     - **图片与媒体探索** `RikkaEdu.compare`（前后滑块对比，滑块高度 ≤ 40px 适配 `CardDocumentBuilder` 手势裁决）、`RikkaEdu.annotate`（百分比热点标注与图例）与 `RikkaEdu.gallery`（多图画廊切换）。
     - **生命周期清理** `RikkaEdu.destroy`：释放动画帧与主题事件监听。
2. **可视化能力库注册表与模型引导**（`app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt`（新）、[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt)）：
   - 集中登记前四批全部客户端原生与卡片可视化能力（类别、名称、简明语法、依赖资产、离线自包含示例、当前配置可用性判断）。
   - 仅当开启 `enableVisualCardGuidance` 且满足 `resolveVisualCardGuidance` 条件时，在 `VISUAL_CARD_HINT` 中补充 `rikka-edu.min.js`（`RikkaEdu`）入口与“静态表达优先原生 Markdown / Mermaid / `chart_display`、动态探究再选 `RikkaEdu`”克制原则；不改动 `VISUAL_LIBRARY_HINT`、`TIKZ_REDRAW_GUIDE`、`OFF`/`MODERATE` 及 `pureRequest` 契约。
3. **设置页可视化能力库浏览与离线预览**（`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/VisualCapabilityCatalogSheet.kt`（新）、[SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)）：
   - 在 **外观 → 排版与渲染 → 代码显示设置** 卡片组内新增入口，以 `ModalBottomSheet` 展示分类筛选芯片、能力启用状态、语法摘要、单卡片按需离线实时预览与示例复制，严格遵守 `AGENTS.md` IME/滚动宿主规范与三语字符串对称约束。

## 二、合同红线

1. **离线与安全红线**：`rikka-edu.min.js` 不含 `</script`、`fetch(`、`XMLHttpRequest`、`Worker(`、`eval` 或 `new Function`，只接受白名单内安全的 `data:image/(png|jpeg|jpg|webp|gif);base64,`、`blob:` 或 `https://` 媒体源，并经 `SAFE_SVG_TAGS` / `isAllowedSvgAttr` 白名单重建内联 SVG；文本优先使用 `textContent` 或 `katex.render(..., { trust: false })`。
2. **异步禁用与快照首帧同步**：卡片在首次渲染调用结束时必须已产生确定性可见 DOM/SVG，满足 `CardSnapshotRenderer` PNG 导出与单文件 HTML 离线导出。
3. **手势与交互兼容**：所有 `<input type="range">` 控件高度严格 ≤ 40px（在 `CardDocumentBuilder` 96px 阈值内），确保聊天列表滑动与卡片横滑互不抢占。
4. **既有契约保持不变**：`PromptAssembly` 中默认 `OFF` 档、`MODERATE` 档、TikZ 重绘引导 `TIKZ_REDRAW_GUIDE` 及 `VISUAL_LIBRARY_HINT` 逐字节不变。
5. **串行与发布纪律**：Node 与 Gradle 构建/测试严格串行，未经用户明确授权绝不执行 `git push`。

## 三、分批交付顺序

1. **Commit 0 · 规划文档**（本文件）：`audit_docs_status.py` 通过后本地提交。
2. **子批 4A · `rikka-edu` 交互教学组件库、白名单与离线导出**：
   - 新增 `scripts/card-libs/edu-core.js`（新）、`scripts/card-libs/edu.js`（新）、`scripts/card-libs/edu.test.js`（新）与产物 `app/src/main/assets/cards/rikka-edu.min.js`（新）。
   - 更新 `scripts/card-libs/build.mjs`、`scripts/card-libs/README.md`、[CardLocalAssets.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardLocalAssets.kt)（白名单增至 31 项）、[CardLocalAssetsTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/components/cards/CardLocalAssetsTest.kt) 及 [ExportHtmlTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtmlTest.kt)。
   - 放行：`npm run build`、`npm test` 及 `:app:testDebugUnitTest` 对应资产/导出用例通过。
3. **子批 4B · 可视化能力库注册表、三语资源与提示词引导**：
   - 新增 `VisualCapabilityCatalog.kt`（新）、`VisualCapabilityCatalogTest.kt`（新），更新 [PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt)、[PromptAssemblyTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/PromptAssemblyTest.kt) 及英/简中/繁中 `strings.xml`。
   - 放行：`:app:testDebugUnitTest` 相关单测与 `audit_hardcoded_zh.py --strict` 通过。
4. **子批 4C · 设置页能力库浏览与离线预览弹层**：
   - 新增 `VisualCapabilityCatalogSheet.kt`（新），接入 [SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)。
   - 放行：`:app:compileDebugKotlin`、`audit_ime_trap.py`（`A=0`、`A'=0`）及 `audit_hardcoded_zh.py --strict` 通过。
5. **子批 4D · 全量回归、审计与 PJX110 隔离真机验收**：
   - 新增 `InteractiveEducationDeviceTest.kt`（新），在 PJX110 隔离测试宿主（`-PbackupIsolatedTests=true`）验证全部 11 类 `RikkaEdu` 交互与双主题切换、离线导出与 `CardSnapshotRenderer` PNG 位图、设置页能力库筛选/预览/隔离剪贴板复制。
   - 串行跑通 `npm test`、`:bettertext-markdown:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`、`:app:testDebugUnitTest` 及全部静态审计，编写 `docs/design/verification/markdown-interactive-batch4-2026-12-29.md`（新）并更新本规划与第一批总览状态后本地提交。
