# BiliPai 性能改进吸收排期稿 · 2026-12-20

> **状态**：Batch 1–5 已全部实施并完成真机验收 · [Batch 1–4 报告](../verification/bilipai-perf-adoption-2026-12-20.md) · [Batch 5 报告](../verification/bilipai-perf-batch5-2026-12-20.md)
> **来源**：[bilipai.md](../../references/other-projects/bilipai.md)「2026-11-28 → 12-19 性能专项增量评估」（对应 BiliPai `5e17eea67..e44cced2a`，391 提交）
> **环境前置现状**：真机 `23076RA4BC`（Android API 35，`b311c10e1a7d`）已恢复连接。仍将 #1（Baseline & Startup Profile 重采）拆为 **#1a 生成器拆分与静态校验门禁（Batch 1）** 和 **#1b 真机重采与 A/B 基准验收（Batch 4，放在 Batch 3 拆分 `runLoop` 落定之后一次采齐，避免热路径符号漂移与重复采集）**。

## 1. 总览排期

| 批次 | 任务 | 对应评估项 | 前置依赖 | 需真机 | 量级 | 独立提交粒度 |
|---|---|---|---|---|---|---|
| **Batch 1** | `B1-1` Release DEX 超大方法扫描脚本与基线棘轮 | #2a | 无 | 否 | S（~2h） | `chore(ci)` 1 提交 |
| **Batch 1** | `B1-2` 拆分 Profile 生成器（冷启 vs 全路径）+ 对齐检查 + Profile 静态校验门禁 | #1a | 无 | 否 | S（~2h） | `chore(profile)` 1 提交 |
| **Batch 2** | `B2-1` WebView 移出玻璃采样源 + 生命周期与进程级租约定时器暂停 | #3 | 无 | 否（真机回归可选） | S（2–3h） | `perf(webview)` 1 提交 |
| **Batch 2** | `B2-2` 后台内存收敛窗口对齐 Cached Apps Freezer + 非侵入 PSS 采样脚本 | #4 | 无 | 否（对照在 B4） | S（1–2h） | `perf(memory)` 1 提交 |
| **Batch 2** | `B2-3` Coil 专用图片 `OkHttpClient` 连接池与调度器隔离 | #5 | 无 | 否 | S（1–2h） | `perf(network)` 1 提交 |
| **Batch 2** | `B2-4` `Shimmer` 零分配 Shader 缓存 + `DotLoading` 消除逐帧重组 | #6 | 无 | 否 | S（1–2h） | `perf(ui)` 1 提交 |
| **Batch 2** | `B2-5` 设置全局搜索索引预解析缓存（按语言/任务中心开关缓存） | #8（P3 提前） | 无 | 否 | S（~30m） | `perf(settings)` 1 提交 |
| **Batch 3** | `B3-1` 拆分 `GenerationHandler` 的 `runLoop` 协程状态机（压回 <10,000 code units） | #2b | `B1-1` | 否 | M（0.5–1d） | 按子阶段 1–2 提交 |
| **Batch 4** | `B4-1` 真机/模拟器重采双 Profile + `StartupBenchmarks` A/B + 后台 PSS 采样验收 | #1b | `B1-2`, `B2-2`, `B3-1` | **是** | S（~2h） | `perf(profile)` + 验收报告 |
| **Batch 5** | P3 观察与按需池（#7 / #9 / #10），不阻塞主线 | #7, #9, #10 | 按项 | 视项而定 | S–M | 按需单列 |

> 注：2026-12-20 用户拍板将 P3 #8 提前纳入 Batch 2（`B2-5`），P3 #10 仍留 Batch 5。

## 2. 分批设计细则、契约红线与验收

### Batch 1 · 度量尺子与 Profile 准备（无设备依赖）

#### `B1-1` · Release DEX 超大方法扫描脚本与基线棘轮（#2a）
- **借鉴来源**：BiliPai `27b316aa1` / `2009565ab` 的 `check_dex_method_size.py` + `dex_method_size_baseline.json`。
- **改动面**：新增 `verify_dex_method_size.py`、对应单测 `test_verify_dex_method_size.py` 与基线文件 `dex_method_size_baseline.json`（均仿 [verify_r8_output.py](../../../scripts/verify_r8_output.py) 风格，仅用 Python 标准库直读 DEX）；接入 `.github/workflows/` 下的 `daily-build.yml` 与 `release.yml`（紧跟 `verify_r8_output.py` 步骤）。
- **阈值口径**：ART `huge-method-max-instructions` 警示线 **10,000** Dalvik 16-bit code units，硬上限 **16,384**；现存基线仅录入实扫两项（`GenerationHandler$generateText$1.invokeSuspend$runLoop` = 35,800、`Html5EscapeSymbolsInitializer.initializeHtml5` = 14,303），**新增超限或既有项上涨即 fail**。
- **验收**：单测全过；对现有 `app/build/intermediates/dex/release/minifyReleaseWithR8/classes*.dex` 实跑报告精确复现前 15 名方法清单。

#### `B1-2` · Baseline / Startup Profile 生成器拆分与静态校验（#1a）
- **改动面**：
  1. 拆分 [BaselineProfileGenerator.kt](../../../app/baselineprofile/src/main/java/app/androidrik/baselineprofile/BaselineProfileGenerator.kt#L37-L59) 为两条独立用例：
     - 纯冷启（`includeInStartupProfile = true`）：仅 `pressHome()` → 冷启到首屏可交互（不混入聊天输入/Markdown 渲染/滚动，避免非首帧代码挤占 Primary DEX）。
     - 全路径（`includeInStartupProfile = false`）：冷启 → 打开聊天 → 输入 Markdown → 发送 → 滚动消息列表。
  2. 核对 [app/baselineprofile/build.gradle.kts](../../../app/baselineprofile/build.gradle.kts) 与 `:app` 的 `compileSdk`（`baselineprofile` 目前 `release(36)`，`:app` 为 `release(37)`）及 `targetAppId` 注入。
  3. 新增静态校验脚本 `verify_baseline_profile.py`（及单测），对 [baseline-prof.txt](../../../app/src/release/generated/baselineProfiles/baseline-prof.txt) 与 [startup-prof.txt](../../../app/src/release/generated/baselineProfiles/startup-prof.txt) 强制断言：
     - 含 `app/androidrik/` 规则数 `> 0`；
     - 含失效旧包名 `me/rerere/` 规则数 `== 0`；
     - 剔除 tracing / `ProfileInstallerInitializer` 等非热路径噪音；
     - `startup-prof.txt` 行数严格小于 `baseline-prof.txt`（防两者再次完全等大）。
- **红线**：不手改旧的 2026-10-11 生成物内容（等待 `B4-1` 真机产出真实 profile 覆盖）；静态校验先以独立脚本落地，等 `B4-1` 更新完双 profile 后再切为 CI 必过门禁。
- **验收**：`:app:baselineprofile:compileReleaseKotlin`（或对应变体编译）通过；静态校验单测全过；对现有旧 profile 运行能准确报出 `me/rerere=10333`、`app/androidrik=0`、双文件等大三项失败。

### Batch 2 · 独立低风险运行时优化（一任务一提交，无设备依赖）

#### `B2-1` · WebView 移出玻璃采样源 + 生命周期与定时器租约暂停（#3）
- **借鉴来源**：BiliPai `52f0a87ef`（WebView 永不入玻璃采样集）+ `7ca6b2c2a` `WebViewProcessTimerBudget.kt`。
- **改动面**：
  1. [GlassTopBarScaffold.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/GlassTopBarScaffold.kt#L49-L108) 新增默认值为 `true` 的 `enableContentBackdropSource: Boolean = true`；[WebViewPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/webview/WebViewPage.kt#L89-L161) 显式传 `false`（玻璃顶栏退化为稳定底色或仅采样自身背景，绝不每帧捕获 WebView Surface）。
  2. 新增进程级租约控制器 `WebViewProcessTimerBudget.kt`（`activate(owner, webView)` / `deactivate(owner)` / `discard(owner)`，主线程串行，计数归零才调 `pauseTimers()`，任意持有者恢复即调 `resumeTimers()`）。
  3. 接入 [WebView.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebView.kt#L179-L315) 的生命周期观察者（`ON_PAUSE` → `view.onPause()` + `deactivate`，`ON_RESUME` → `view.onResume()` + `activate`，`onRelease`/`onRenderProcessGone` → `discard`）。
- **契约红线**：
  - `WebView.pauseTimers()` 是**进程级全局开关**。全仓除 UI 页面外，[JsPluginRuntime.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/plugin/js/JsPluginRuntime.kt#L179) 与 `WebViewJsSyntaxChecker` 也在同进程创建 `WebView`——必须一并在求值/校验窗口期持有租约，确保离开网页 UI 不会误冻住后台 JS 插件执行。
  - 本批**不**做独立 `:web` 进程沙箱（聊天内联 HTML/Mermaid 图表与皮肤脚本桥接依赖同进程）。
- **验收**：新增 `WebViewProcessTimerBudgetTest`（多持有者交错激活/释放、异常销毁 `discard` 不漏减、归零暂停与非零恢复）与 `GlassTopBarScaffold` 无采样源断言；运行既有 `InlineWebViewSlotRegistryTest`、`WebViewContentCacheTest` 及 `:app:testDebugUnitTest`；过 `python scripts/audit_ime_trap.py`。

#### `B2-2` · 后台内存收敛窗口对齐 Cached Apps Freezer + 非侵入 PSS 采样（#4）
- **借鉴来源**：BiliPai `7ca6b2c2a`（5s 延迟 + 12 MiB 深剪）+ `27198dfc0` 的 `background_pss.py`。
- **改动面**：
  1. [BackgroundMemoryTrimPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/utils/BackgroundMemoryTrimPolicy.kt#L32-L128)：将 `BACKGROUND_IMAGE_TRIM_DELAY_MS` 从 `45_000L` 收紧至 **`6_000L`**（抢在 Android 12+ Cached Apps Freezer 5–10s 冻结窗口前执行，同时避开 2–3s 短切回）；深剪目标 `BACKGROUND_IMAGE_CACHE_DEEP_MAX_BYTES` 从 `32 MiB` 收紧至 **`16 MiB`**（轻剪维持 `64 MiB` 防短切回全屏重解码）；延迟任务到点时一并清理可重建的 `BubbleShaderTiles` 与 `GlassStyleCache`（与 `onTrimMemory` 压力路径复用同一清理函数，不碰图片内存缓存以外的业务状态）。
  2. 新增非侵入采样脚本 `background_pss.py`（及单测 `test_background_pss.py`），按 `0 / 3 / 10 / 30 / 130s` 读取 `dumpsys meminfo --local <pid>` 的 `TOTAL PSS`，**不触发 GC、不拉起或操作 App**。
- **验收**：更新并跑通 `BackgroundMemoryTrimPolicyTest`（覆盖 0s / 5.9s / 6s / 回到前台取消延迟任务）与 `test_background_pss.py`；实际前后 PSS 数值留到 `B4-1` 设备验收采集。

#### `B2-3` · Coil 专用图片 `OkHttpClient` 连接池与调度器隔离（#5）
- **借鉴来源**：BiliPai `73e70a4ed`（`NetworkModule.imageOkHttpClient`）。
- **改动面**：
  1. [DataSourceModule.kt](../../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L276-L359)：抽出共享网络传输基础配置（两层代理 `SettingsProxySelector` / `SettingsProxyAuthenticator`、`FORCE_HTTP1_PREFERENCE`），在主 `OkHttpClient` 之外新增具名（named Koin qualifier）图片专用 `OkHttpClient`：独立 `ConnectionPool`（如 maxIdle 8、keepAlive 2m）与 `Dispatcher`（`maxRequests = 24`、`maxRequestsPerHost = 12`）、connect/read/write 超时收紧为 15s / 30s / 15s，**不挂** `RequestLoggingInterceptor`、`AIRequestInterceptor`、JSON `Content-Type` 改写拦截器与 `HttpLoggingInterceptor`。
  2. [StartupGate.kt](../../../app/src/main/java/app/androidrik/rikkahub/StartupGate.kt#L55-L74)：Coil `OkHttpNetworkFetcherFactory` 改用该图片客户端。
  3. [RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt#L539-L546) 与 [BackgroundMemoryTrimPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/utils/BackgroundMemoryTrimPolicy.kt#L169-L174)：空闲连接回收列表同时覆盖主 `OkHttpClient` 与图片 `OkHttpClient` 两个连接池。
- **契约红线**：
  - 绝不可丢失两层代理（全局/SOCKS/认证）与 `FORCE_HTTP1_PREFERENCE`（见 [peer-verdicts-2026-11-08.md](../../research/peer-verdicts-2026-11-08.md) §16.2 #1）。
  - 主 `OkHttpClient` 的 10 分钟读超时与 `SearchService.init` 行为一字不变。
- **验收**：补单测验证图片客户端与主客户端的 `connectionPool`、`dispatcher` 实例隔离，拦截器列表不含 `RequestLoggingInterceptor`，且两层代理与 `FORCE_HTTP1_PREFERENCE` 生效；跑 `:app:testDebugUnitTest` 与 `:app:compileDebugKotlin`。

#### `B2-4` · `Shimmer` 零分配 Shader 缓存 + `DotLoading` 消除逐帧重组（#6）
- **借鉴来源**：BiliPai `570fe5559` 的 `SkeletonBreathing.kt`。
- **改动面**：
  1. [Shimmer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/modifier/Shimmer.kt#L46-L126)：保留 `rememberDecorativeAnimationGate()` 视口/焦点/减弱动效门控，将绘制路径改为 `drawWithCache`——尺寸变化时才创建一次 `android.graphics.LinearGradient` 与 `android.graphics.Matrix`、`ShaderBrush` 包装器；每帧在 `onDrawWithContent` 内只读取 `translateAnimation.value`、`matrix.setTranslate(...)`、`shader.setLocalMatrix(matrix)` 并执行 `DstIn` 绘制，消除 `onGloballyPositioned` 写 `size` 状态与每帧重建 `Brush.linearGradient`。
  2. [DotLoading.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/DotLoading.kt#L34-L54)：将 `.alpha(alpha)` 改为 `.graphicsLayer { alpha = animatedState.value }`，避免动画值在组合阶段读取引发逐帧重组。
- **红线**：保持 `Shimmer` 对外函数签名、默认参数与视觉方向/宽度/时长一致；保持 `gate.modifier` 在 `!gate.active` 分支下依然挂载（滚入视口时唤醒）。
- **验收**：`:app:compileDebugKotlin`、`:app:testDebugUnitTest`、`python scripts/audit_ime_trap.py` 全过；`B4-1` 设备阶段抽查加载占位与流式点动画帧表现。

#### `B2-5` · 设置全局搜索索引预解析缓存（#8，P3 提前）
- **借鉴来源**：BiliPai `1e37d37ae`。
- **改动面**：[SettingGlobalSearchPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingGlobalSearchPage.kt#L77-L84) 按 `(configuration, resources, taskCenterEnabled)` `remember` 一次预解析与规范化后的快照（约 15 行），键入 `query` 时直接匹配缓存。
- **验收**：补单测或定向验证搜索匹配结果与原实现一致；`:app:compileDebugKotlin` 与 `:app:testDebugUnitTest` 通过。

### Batch 3 · 核心热路径纯重构（遵循 AGENTS.md 四条纪律）

#### `B3-1` · 拆分 `GenerationHandler` 的 `runLoop` 超大协程状态机（#2b）
- **衔接既有台账**：延续 [design-longfile-architecture-2026-12-13.md](design-longfile-architecture-2026-12-13.md) P2/P8 与 [longfile_decisions.json](../../../scripts/longfile_decisions.json) 中 `GenerationHandler.kt` 的 `split` 裁决。
- **根因**：[GenerationHandler.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt#L529) 的 `runLoop`（约 960 行，嵌套在 `generateText` 的 `flow {}` 内）在 `mapping.txt` 中对应 `GenerationHandler$generateText$1.invokeSuspend$runLoop`，携带 **54 个捕获参数**并被 R8 内联成单个 **35,800 code units** 的巨型方法，远超 ART 10,000 AOT 阈值。
- **拆分纪律（纯搬运、零行为变更）**：
  1. 先运行并补齐特征测试基线（复用 `GenerationToolLoopTest`、`ToolCallIdReuseTest`、`MidTurnSteeringTest`、`OverflowToolEvictionTest`、`StopGenerationRecoveryGuardTest`、`ThinkingDegenerationWiringTest` 等）。
  2. 将 `runLoop` 捕获的 54 个局部变量收敛为同包内部状态类（如 `GenerationLoopState`），按自然边界拆为独立阶段挂起函数（如 `prepareModelStep` / `handleToolStep` / `handleMidTurnCompaction` / `handleStreamRecovery` / `finalizeLoop`），**逐阶段迁移，不在同一提交改提示词、日志、事件发射顺序、压缩触发条件或主备切换逻辑**。
  3. 每迁出一阶段跑定向单测 + 全量 `:app:testDebugUnitTest`；全部迁完后打 Release 构建并跑 `B1-1` 的 `verify_dex_method_size.py`，**硬验收：`GenerationHandler` 所有方法均 `< 10,000` code units**（达标后同步下调基线 JSON）。
- **验收**：定向单测与 `:app:testDebugUnitTest` 零失败；`verify_r8_output.py` 与 `verify_dex_method_size.py` 均通过；`audit_ime_trap.py`、`audit_longfile.py`、`audit_docs_status.py --strict` 通过。

### Batch 4 · 设备接入后执行（#1b 重采 Profile + 量化闭环验收）

#### `B4-1` · 双 Profile 重采与前后基准对比
- **前置**：接入 Android 真机（优先 ≥API 31，非 root 即可）或模拟器；确认 `Batch 1–3` 已合并稳定。
- **执行步骤**：
  1. 若走 Gradle 插件直采：`.\gradlew.bat :app:generateReleaseBaselineProfile`（覆盖冷启与全路径两条新用例）。若真机需手动流程，参照 BiliPai `capture_manual_baseline_profile.sh` 的 `reset` → 纯冷启 dump → 全路径 dump → `profman` 净化三步法。
  2. 跑 `B1-2` 静态校验：`app/androidrik/` > 0、`me/rerere/` == 0、`startup-prof.txt` 严格精简且无噪音前缀。
  3. 重跑 Release R8 + `B1-1` DEX 扫描：核验 Primary `classes.dex` 已收录 `app/androidrik/` 核心冷启动类（不再是 0），且 `GenerationHandler` 全部方法 `< 10,000`。
  4. 跑 `StartupBenchmarks` 对比 `compilation=none` 与 `compilation=partial`（TTID / TTFD 中位数与 P90）。
  5. 使用 `B2-2` 的 `background_pss.py` 在真机采后台驻留 `0 / 3 / 10 / 30 / 130s` 的 PSS 曲线，确认 6s 深剪生效且短切回体验无回退。
  6. 抽查 `WebViewPage` 玻璃顶栏滚动、聊天内联 Mermaid、JS 插件后台调用、`Shimmer` / `DotLoading` 表现。
- **产出**：验证报告落 `docs/design/verification/`，并回写 [bilipai.md](../../references/other-projects/bilipai.md) 落地状态与 [longfile_decisions.json](../../../scripts/longfile_decisions.json)。

### Batch 5 · P3 观察与按需池（不阻塞主线）

- **#9 冷启动 `postReadyInit` 任务错峰**：待 `B4-1` 拿到冷启 baseline / trace 后，再决定把 [RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt#L527-L680) 中非首帧必需维护任务延后 2–3s。
- **#7 液态玻璃滚动期降负 & 运行时掉帧/温控守卫**：待真机参照 BiliPai `manual_perf_probe.py`（`401df43a4`）采四处玻璃同开的 P95/Jank 后再评估是否立项。
- **#10 Kotlin Daemon G1GC 与空闲超时**：[gradle.properties](../../../gradle.properties) 按需追加 `kotlin.daemon.jvmargs`（G1GC + 16m Region + `SoftRefLRUPolicyMSPerMB=50`）与 `org.gradle.daemon.idletimeout=1800000`。

## 3. 拍板记录（2026-12-20）

1. **已批准**：暂存两份评估/排期文档，按 **Batch 1 → Batch 2 → Batch 3 → Batch 4** 顺序推进（不擅自 commit/push）。
2. **已批准**：将 **P3 #8**（设置全局搜索预解析缓存）提前纳入 Batch 2 作为 `B2-5`；**P3 #10** 暂留 Batch 5。
3. **设备已就绪**：真机 `23076RA4BC`（Android API 35，`b311c10e1a7d`）已连接，已于 2026-12-20 完成隔离包 `app.androidrik.rikkahub.nativeverification` 上的 Batch 4 与 Batch 5 全部真机验收（详见 [bilipai-perf-adoption-2026-12-20.md](../verification/bilipai-perf-adoption-2026-12-20.md) 与 [bilipai-perf-batch5-2026-12-20.md](../verification/bilipai-perf-batch5-2026-12-20.md)）。
