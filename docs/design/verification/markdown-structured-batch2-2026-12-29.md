# Markdown 结构化知识展示第二批验收

2026-12-29 · Android 15 实体机 PJX110 · [第二批规划](../completed/plan-enhanced-markdown-batch2-2026-12-29.md) · 实施起点 `f59f7fdb43`

## 交付与提交链路

- 规划文档：`5f127fbc6d`（确认第 2 批全部 10 项范围、流式稳定性边界及导出规格）。
- `2A`（`bec34aaa4b`）：在 `bettertext-text` 新增多行虚线圆角底纹描边 Annotation/Span，并在 `bettertext-markdown` 拆出仅限 `:::` 的 5 类结构化块容器与受限子容器、公开 `MarkdownBlockContent`、新增 `MarkdownFootnotes`、`MarkdownSpoilers`、`<kbd>` 键帽、`==highlight==` 主题令牌与流式保护。
- `2B`（`eb2400dbc3`）：扩展 `ChatRenderIndex` 预览清洗、`MarkdownParagraphs` 脚注定义块合并及 `ChatMessage` 含脚注定义时禁用多气泡拆分；落地 `StructuredBlocks`（步骤/时间线/分页/对比）、`FileTreeBlock`、`FootnoteBlock`（含懒切片兜底弹层）及英/简中/繁中 11 组资源键。
- `2C`（`5b3df753d5`）：开放 `MarkdownSpoilers` 可见性；扩展 `MarkdownHtml` 与 `ExportHtml` 以支持全部 10 项离线 HTML 导出/预览、消息间脚注前缀隔离（`m{N}-`）及 `@media print` 淡色虚线剧透显露；在 `PromptAssembly` 仅向 `RICH` 档简洁补充结构化提示（`OFF` 与 `MODERATE` 逐字节保持不变）。
- 真机缺陷修复（`f93bebf3ab`）：真机首轮发现懒切片点击脚注弹出 `ModalBottomSheet` 时因独立 Composition 窗口缺少 `LocalMarkdownContext` 崩溃，将 `FootnoteDetailSheet` 改为内部包裹完整 `BetterMarkdown(document = ...)` 并传入 `LocalUriHandler`、`resolved` 样式、主题及组件槽位后通过全部真机与回归验证。
- `2D`（本验收记录及 `StructuredMarkdownDeviceTest`）：完成全量单元测试、静态检查与 PJX110 隔离真机验收。

## 回归

串行离线执行 `:bettertext-markdown:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin` 与 `:app:testDebugUnitTest` 全部通过（`f93bebf3ab` 修复提交前后的 XML 汇总完全一致）。JUnit XML 汇总如下：

| 模块 | 通过 | 跳过 | 失败 |
|---|---:|---:|---:|
| bettertext-markdown | 63 | 0 | 0 |
| app | 5,379 | 2 | 0 |

`app` 模块 700 个测试报告文件共 5,381 条测试；其中 `PurgeCausalityExperimentTest` 缺少 `PURGE_EXP_BASE_URL`，`StorageUsageManagerTest` 所在 Windows 环境无法建立符号链接，两项按原有前提跳过。覆盖了结构化块拆分、气泡与 HTML 卡片边界、摘要脱敏、提取与树解析边界、离线 HTML 结构与脚本净化、多消息脚注隔离、Markdown 原文导出及引导三档不变量。

静态检查通过：`audit_ime_trap.py` 报告 `A=0`、`A'=0`；`audit_hardcoded_zh.py --strict` 门禁目录 0 新增；`audit_docs_status.py` 报告 `L=0 P=0 N=0`。

## 真机

设备端检查 `app.androidrik.rikkahub.backupverification.debug` 原先未安装，在 `build/structured-batch2-host` 通过 `-PbackupIsolatedTests=true`、独立 `Application`、`MemoryIsolationTestRunner` 与 `SketchTestHostActivity` 构建单包隔离 arm64 Debug APK（经 `aapt2 dump badging` 核验包名为 `app.androidrik.rikkahub.backupverification.debug` 后安装），未触及日用包与用户会话数据；测试完成后已卸载隔离包。

| 用例 | 检查内容 |
|---|---|
| allBatch2StructuredComponentsRenderAndCompareRespondsToWidth | 同步渲染步骤、时间线、分页标签、对比、折叠解释、文件树、键帽、高亮、剧透与脚注；覆盖深浅两套内置皮肤与明暗主题截图，并验证对比卡片在 `360.dp` 纵向堆叠、`600.dp` 并排显示。 |
| tabsStreamingSelectionStabilityAndPngExpansion | 流式切到第 2 个标签后逐字符追加新内容与第 3 个标签，断言渲染单元 `id` 与当前选中页不变；通过 `BitmapComposer` 导出 PNG，验证全部 3 个标签展开后高度高于交互单页。 |
| fileTreeToggleCollapseSourceAndPngExport | 点击目录折叠/展开子文件、切换源码视图再切回树视图；启用 `LocalExportContext` 后自动展开已折叠目录并隐藏工具栏，输出 PNG 位图正常。 |
| spoilerTapRevealAndPngDashedReveal | 交互点击剧透块切换遮罩与显露，再次点击恢复遮罩（逐像素对比验证）；`BitmapComposer` PNG 导出对比全遮罩与纯文本位图，证实同时实现显露正文与保留淡色虚线底纹标识。 |
| footnoteJumpReturnAndLazySliceSheet | 长文档中点击底部未直显或滚出视口的脚注徽章跳转到脚注区、点击 `↩` 返回正文顶部；切换为仅渲染顶切片 `renderUnit`（无底栏脚注挂载）时点击徽章打开 `FootnoteDetailSheet` 正常显示脚注正文。 |
| offlineHtmlExportAndPreviewRenderBatch2 | 禁用网络与文件访问的离线 `WebView` 加载包含 2 条含 `[^1]` 消息的会话 HTML 导出与暗色单消息预览 HTML，验证全套 DOM 节点、`details.md-details` 折叠切换高度增长及 `m1-fn-1` / `m2-fn-1` 前缀隔离。 |

首轮真机执行 `footnoteJumpReturnAndLazySliceSheet` 暴露了 `FootnoteDetailSheet` 在 `ModalBottomSheet` 独立窗口缺少 `LocalMarkdownContext` 的崩溃问题；提交 `f93bebf3ab` 补齐渲染上下文后重建隔离包重测，全部 6 项真机用例通过（总耗时 16.74 秒），并抽查拉取真机渲染截图核实剧透虚线底纹、分页多页展开及浅色主题卡片排版效果。

## 未覆盖

未在日用完整聊天页连续请求在线模型实测 `RICH` 档提示词输出效果、未测试外部桌面浏览器真实打印预览介质（`@media print` 规则仅在源码与 WebView 结构静态核验）、未覆盖系统级剪贴板浮动菜单与超大规模（数百节点）文件树极限滚动性能。
