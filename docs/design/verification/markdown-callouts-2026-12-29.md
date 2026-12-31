# Markdown 标注第一批验收

2026-12-29 · Android 15 实体机 PJX110 · [第一批规划](../completed/plan-enhanced-markdown-batch1-2026-12-29.md) · 实施起点 `08f2ace6bb`

## 交付边界

- 外观 → 排版与渲染 → 代码显示设置 → Markdown 标注块。默认柔和彩底，默认跟随原文折叠。纯文本样式保留标题、正文与展开操作。
- 模型引导默认关闭。适度、丰富两档只在允许附加提示且使用非纯文本样式时追加独立提示段。引导不依赖 HTML 卡片开关。
- GitHub、Obsidian、VitePress / VuePress、MkDocs 写法统一投影到 GFM 引用。引用内标题和正文各自成段，标题按行内 Markdown 排版。原始正文与展示用偏移分开，消息和 Markdown 导出不写入投影。
- 容器扫描保护代码、公式和未知子容器，限制递归深度为 16。冒号容器未闭合时，流式节点保留打开状态，结束时回退。在测试中注册 `demo` 验证自定义容器，产品中没有启用第二批组件。
- 预览和 HTML 导出用同一组 CSS 与原生 `details`。无自定义标题时 HTML 采用英文类型名，Android 按界面语言显示。HTML 使用统一导出样式，不复制聊天皮肤。

## 回归

`:app:testDebugUnitTest :bettertext-markdown:testDebugUnitTest` 全量执行，Gradle 离线构建通过。JUnit XML 汇总如下。

| 模块 | 通过 | 跳过 | 失败 |
|---|---:|---:|---:|
| bettertext-markdown | 57 | 0 | 0 |
| app | 5,371 | 2 | 0 |

`PurgeCausalityExperimentTest` 缺少 `PURGE_EXP_BASE_URL`，`StorageUsageManagerTest` 所在环境无法建立符号链接。两项按原有前提跳过。覆盖了设置持久化、旧配置、引导顺序与短路、未完成语法、跨段追加、嵌套容器、卡片与气泡边界、长消息预览、HTML 净化以及 Markdown 原文。

首次解析测试暴露 GFM 内置处理会消耗无标题的标记。投影改用转义标记后，标题与正文在两种软换行设置下均通过别名矩阵。Windows 并发构建曾遇到运行库文件锁，后续测试与打包串行执行。

静态检查通过。`audit_ime_trap.py` 的 A 和 A′ 为零，`audit_docs_status.py` 的 L、P、N 全为零，`audit_hardcoded_zh.py --strict` 通过。英、简中、繁中新增的 39 个资源键一致。

## 真机

安装前通过 aapt 核验 arm64 Debug 包为 `app.androidrik.rikkahub.backupverification.debug`，确认设备上原先没有同名包。仅在独立测试宿主运行 `CalloutDeviceTest`。使用 `-PbackupIsolatedTests=true`、独立 Application 和 `SketchTestHostActivity`，通过本机临时 Gradle init 脚本把测试类和 runner 放进同一 APK，以适配设备的 instrumentation 限制。未触及日用包和用户会话。

| 用例 | 检查内容 |
|---|---|
| kindsStylesSkinsAndNestedMarkdown | 四类语法、12 种语义，浅色默认皮肤和深色紧凑皮肤各四套样式。核对节点数，组合内含列表、代码、表格与公式。抽查浅色柔和彩底及深色紧凑截图。 |
| streamingDisclosureIsStableAndPngForcesExpansion | 手动展开后逐字符追加多段至闭合，断言节点 ID、气泡完整性和高度下界。重新折叠后用实际 BitmapComposer 导出，位图与同内容非折叠静态图逐像素相同。 |
| longPressCopiesAndQuotesWithoutWritingSystemClipboard | 触摸长按正文复制、标题引用，使用 BetterText 的真实选择逻辑及隔离的工具栏回调和剪贴板。 |
| settingsPreviewAndCommit | 打开设置面板、检查预览和保存回调，切换图标、描边、皮肤圆角、样式、折叠策略及引导。设置圆角 22 dp、底色强度 60%。 |
| offlinePreviewAndExportHaveWorkingDisclosure | 禁用网络和文件访问的 WebView 加载实际生成的单消息暗色预览与会话 HTML 文档。验证三块标注、边框宽度、默认展开状态、点击 summary 后正文高度增加。 |

首次装机时测试宿主缺少嵌套代码所需导航上下文，且位图高度断言误计入了交互标题点击留白。补齐宿主环境并换成静态位图对照后，四项均通过。补充离线 HTML 测试和设置控件验收后，最终重装，五项全部通过（15.942 秒）。

## 未覆盖

未在日用会话中请求在线模型、未覆盖所有第三方皮肤、系统浮动菜单与外部剪贴板、完整长会话分页分享、外部浏览器打印和 Release 帧耗时。逐字符检查验证展开状态与布局高度下界，不代表所有设备均无掉帧。
