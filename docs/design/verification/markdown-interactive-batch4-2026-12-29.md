# 增强型 Markdown 第四批验收

2026-12-29 · [第四批规划](../completed/plan-enhanced-markdown-batch4-2026-12-29.md) · [第三批验收](markdown-visualization-batch3-2026-12-29.md)

## 交付与提交链

基于第三批验收基线 `aa739f6935`，第四批按文档、离线交互库、能力库注册表与引导、设置页入口及测试验收拆分落地为以下本地提交：

- `d4651b0898`：`docs(markdown): 记录第四批交互教学组件与可视化能力库规划`
- `7bd06cbf74`：`feat(cards): 新增离线交互教学与探索组件库 rikka-edu`（[edu-core.js](../../../scripts/card-libs/edu-core.js)、[edu.js](../../../scripts/card-libs/edu.js)、[rikka-edu.min.js](../../../app/src/main/assets/cards/rikka-edu.min.js)、[CardLocalAssets.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/cards/CardLocalAssets.kt) 等）
- `0530e16ac6`：`feat(prompt): 新增可视化能力库注册表并接入交互教学卡片引导`（[VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt)、[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt)、三语字符串资源与单测）
- `fa44d55fb7`：`feat(appearance): 新增设置页可视化能力库离线预览与示例复制`（[VisualCapabilityCatalogSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/VisualCapabilityCatalogSheet.kt)、[SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)）
- `14a67d76f8`：`fix(cards): 修复 rikka-edu 甘特图与思维导图窄屏及快照右侧裁剪`（移除 `gantt`、`mindmap`、`graph` SVG 硬编码 `min-width`，统一 `max-width:100%` 响应式缩放，重编 `rikka-edu.min.js` 为 46,526 bytes / deflate 14,975 bytes，并在 [edu.test.js](../../../scripts/card-libs/edu.test.js) 增加防回归断言）
- 4D 测试与验收记录提交：[InteractiveEducationDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/cards/InteractiveEducationDeviceTest.kt)、本验收文档及第四批/第一批规划状态更新

## 功能验证范围

- **离线交互教学与探索库（`RikkaEdu`）**：覆盖 `lab`、`stepper`、`flashcards`、`quiz`、`gantt`、`board`、`mindmap`、`graph`、`compare`、`annotate`、`gallery`、`destroy` 12 个入口；默认 `allowExternalResources = false` 离线运行，支持深浅色主题动态切换（`rikka-theme-change`），对 `<script>` 与内联 `on*` 事件属性进行 SVG 清洗。
- **可视化能力库与引导**：[VisualCapabilityCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/visual/VisualCapabilityCatalog.kt) 汇总 6 个分类条目；交互教学卡片引导仅接入显式启用的 `VISUAL_CARD_HINT`，`OFF`、`MODERATE` 与既有的 `VISUAL_LIBRARY_HINT`、`TIKZ_REDRAW_GUIDE` 保持不变。
- **设置页入口与离线预览**：外观 → 排版与渲染页（[SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)）提供能力库底部弹窗（[VisualCapabilityCatalogSheet.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/VisualCapabilityCatalogSheet.kt)），支持按分类筛选、点击预览渲染交互教学卡片或原生 Callout，以及复制包含 `RikkaEdu` 示例的 `html-card` Markdown 代码块。

## PJX110 实体机

设备 `6c841f95`（arm64 Debug）。使用 `-PbackupIsolatedTests=true` 与本地临时 Gradle init 脚本将 [InteractiveEducationDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/cards/InteractiveEducationDeviceTest.kt) 编入隔离包 `app.androidrik.rikkahub.backupverification.debug`，采用 `MemoryIsolationTestRunner` 执行。安装前通过 `aapt2 dump badging` 核验包名，并在拉图后卸载隔离包及确认 `pm list packages` 返回空；未触及日用正式包。

| 用例 | 覆盖内容 | 最终实测 |
| --- | --- | --- |
| `rikkaEduInteractiveWidgetsRenderAndRespondOffline` | 同屏离线渲染全部 11 类交互组件 + 滑块/步进/翻卡/测验/看板标签筛选/导图折叠展开/DAG 高亮/对照滑块（含 `<script>` 与 `onclick` XSS 净化校验）/图注热点/画廊切页交互 + 切换深色主题触发重绘 + `RikkaEdu.destroy` 清理 | 通过 |
| `rikkaEduOfflineExportAndPngSnapshotSucceed` | 离线 `WebView`（禁用网络与文件访问）内联 `rikka-edu.min.js` 验证 `.re-card` 与 SVG 渲染，以及 `renderCardSnapshot` 在 `widthPx = 1080` 下同步输出非空白 PNG 快照 | 通过 |
| `visualCapabilityCatalogSheetFiltersPreviewsAndCopies` | 筛选互动教学分类并预览测验卡片、验证复制 `html-card` 剪贴板文本含 `RikkaEdu.quiz`、切换至原生 Markdown 分类并预览 `TIP` Callout | 通过 |

实体机三轮验收演进记录：

1. **首轮运行**：前两项 WebView 与快照测试通过；第 3 项在水平分类条点击第 5 枚 `INTERACTIVE_LEARNING` Chip 时失败，原因为窄屏下未先滚动到可见区域。为测试补充 `performScrollTo()` 与 `waitUntil` 同步后重建。
2. **二轮运行**：`InteractiveEducationDeviceTest` 3/3 通过（耗时 7.979s）。拉取应用缓存 PNG 进行人工检查，`edu-lab.png`（90,717 bytes）完整清晰；但 `edu-gantt-mindmap.png`（75,921 bytes）中甘特图在 `3 w` 之后以及思维导图右侧 `Blocks` 节点边缘被裁剪，定位为 [edu.js](../../../scripts/card-libs/edu.js) 为 `gantt`（`340px`）与 `mindmap`/`graph`（`280px`）设置了硬编码 `min-width`。
3. **三轮复测**：在 `14a67d76f8` 移除上述 3 处 `min-width` 并重建 `rikka-edu.min.js` 与隔离包后，重跑 `InteractiveEducationDeviceTest` 3/3 通过（耗时 8.55s）。新拉取 `edu-lab.png`（90,717 bytes）与 `edu-gantt-mindmap.png`（72,777 bytes）经人工视觉检查确认：`Sprint Plan` 完整呈现 `0 w` 至 `5 w` 刻度、`Architecture` / `Implementation` 进度条、`Verification` 里程碑菱形及依赖箭头；`Visual Tree` 完整对称呈现 `Cards` — `Markdown` — `Blocks` 三节点，均无裁剪。

## 回归与门禁

- **Node 构建与单测（最新代码 `14a67d76f8` 后执行）**：在 `scripts/card-libs` 运行 `npm run build` 与 `npm test`，23/23 通过（含 `edu.test.js` 防 `min-width` 回归断言），`rikka-edu.min.js` 为 46,526 bytes / deflate 14,975 bytes。
- **Gradle JVM 回归**：
  - `14a67d76f8` 修改资源后复跑 `.\gradlew.bat :app:testDebugUnitTest --tests "*.CardLocalAssetsTest" --tests "*.ExportHtmlTest" --offline --max-workers=2 --console=plain` 通过：`CardLocalAssetsTest` 3/3 通过、`ExportHtmlTest` 19/19 通过。
  - `.\gradlew.bat :app:compileDebugAndroidTestKotlin --offline --max-workers=2 --console=plain` 在最终 [InteractiveEducationDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/components/cards/InteractiveEducationDeviceTest.kt) 上编译通过。
  - Kotlin 源码定稿后（提交 `14a67d76f8` 仅改动 JS 与前端资源，未再改 Kotlin 业务代码），全量离线回归通过：`:bettertext-markdown:testDebugUnitTest` 63 通过 / 0 跳过 / 0 失败；`:app:testDebugUnitTest` 5,391 通过 / 2 原有跳过（`PurgeCausalityExperimentTest` 缺少环境变量 `PURGE_EXP_BASE_URL`，`StorageUsageManagerTest` 受当前系统符号链接权限限制）/ 0 失败。
- **静态审计与格式检查**：
  - `python scripts/audit_ime_trap.py`：`A=0`、`A'=0`（无豁免）。
  - `python scripts/audit_hardcoded_zh.py --strict`：`ui/pages/setting` 门禁通过（0 新增）。
  - `python scripts/audit_docs_status.py`：`L=0`、`P=0`、`N=0`。
  - `git diff --check` 通过。

## 未覆盖

- 真实在线大模型端到端流式生成交互教学卡片与系统提示词触发效果。
- 除 `gantt`、`mindmap` 与 `lab` 之外其余组件在深色模式及极端字体缩放下的独立 PNG 导出逐项截屏（上述组件已在亮/暗切换下的离线 WebView DOM 交互测试中验证）。
- Release 签名包安装、系统浏览器外部打开及完整系统打印流水线帧率验证。
