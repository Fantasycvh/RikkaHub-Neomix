# BiliPai 性能改进吸收真机验收报告 · 2026-12-20

> **范围**：Batch 1–4（评估项 P1×3 + P2×3 + P3 #8 提前纳入 `B2-5`；Batch 5 保留 #7 / #9 / #10 按需观察）。
> **来源评估**：[bilipai.md](../../references/other-projects/bilipai.md)「2026-11-28 → 12-19 性能专项增量评估」
> **排期设计**：[design-bilipai-perf-adoption-2026-12-20.md](../completed/design-bilipai-perf-adoption-2026-12-20.md)

## 1. 设备与构建环境

| 项目 | 详情 |
| --- | --- |
| 真机 | Xiaomi `23076RA4BC`（`sky`，序列号 `b311c10e1a7d`） |
| 系统 | Android 15（API 35），非 root（`uid=2000(shell)`） |
| 被测隔离包 | `app.androidrik.rikkahub.nativeverification`（`-PnativeIsolatedTests=true`，同 `namespace = "app.androidrik.rikkahub"`，与正式版符号描述符完全一致） |
| 正式版保护 | 手机上已安装的 `app.androidrik.rikkahub`（`versionCode=332`，`1.0.28-beta.28`，`lastUpdateTime=2026-12-11 09:29:49`）全程未覆盖、未改动 |
| 清理结果 | 采样结束后已卸载 `app.androidrik.rikkahub.nativeverification`（`app.androidrik.baselineprofile` 亦已由 UTP 卸载） |

### 采集与基准方式说明（如实记录）

- 原先尝试通过 Gradle `app.androidrik.baselineprofile` 插件（`BaselineProfileGenerator`）直采，已同步补充两项面向标准 AOSP 的修复（保留在工作区）：
  1. [app/baselineprofile/src/main/AndroidManifest.xml](../../../app/baselineprofile/src/main/AndroidManifest.xml) 的 `<queries>` 显式补充隔离包 `app.androidrik.rikkahub.nativeverification`；
  2. [JourneyBenchmarks.kt](../../../app/baselineprofile/src/main/java/app/androidrik/baselineprofile/JourneyBenchmarks.kt) 的 `@BeforeClass` 增加 `androidx.benchmark.enabledRules` 跳过守卫，防止 `generateReleaseBaselineProfile` 误跑无 fixture 的 `JourneyBenchmarks`。
- 该真机（Xiaomi HyperOS）安装有 `org.frknkrc44.hma_oss` / `io.github.xiaotong6666.fusehide` / `github.tornaco.android.thanos` 且系统默认限制新装应用读取应用列表，导致 `app.androidrik.baselineprofile` 进程内调用 `ApplicationPackageManager.getApplicationInfo("app.androidrik.rikkahub.nativeverification")` 即使声明 `<queries>` 仍抛出 `NameNotFoundException`（已从 logcat 证实两个包当时均已安装成功且无 AOSP `AppsFilter` 拦截记录）。
- 因此按排期稿 `B4-1` 预留的 Shell 回退方案，改用 Android 15 官方 ART Service CLI 完成采集与冷启 A/B：
  - **Profile 重采**：安装未混淆符号的 `app-arm64-v8a-nonMinifiedRelease.apk` → `cmd package compile --reset` → 3 轮纯冷启 + `ProfileInstallReceiver.SAVE_PROFILE`（`result=12`）→ `cmd package dump-profiles --dump-classes-and-methods` 导出 `startup-prof.txt`；再经 `uiautomator dump` 驱动聊天输入、模型/配置/更多/任务弹层、抽屉各页（聊天历史/助手设置/统计数据/群聊 tab）、设置页（全局搜索 `model` / 偏好设置 / 扩展管理 / 列表滚动）并再次 `SAVE_PROFILE` + `dump-profiles` 导出 `baseline-prof.txt`；按与 [verify_baseline_profile.py](../../../scripts/verify_baseline_profile.py) 一致的规则剥离 `+\]` inline-cache 尾缀、过滤数组描述符及噪音前缀后去重排序落盘（`baseline` 取 `startup ∪ baseline_raw`）。
  - **冷启 A/B**：构建启用 R8 与新 Profile 的隔离 `app-arm64-v8a-benchmarkRelease.apk`（核验内置 `assets/dexopt/baseline.prof` = 17,854 字节、`baseline.profm` = 2,667 字节、Primary `classes.dex` = 526,720 字节），同包对比 `cmd package compile -m verify -f`（对照组 `status=verify`）与 `ProfileInstallReceiver.INSTALL_PROFILE`（`result=1`）+ `cmd package compile -m speed-profile -f`（实验组 `status=speed-profile`），各执行 1 次预热 + 8 次冷启 `am start -W` 及末尾 `dumpsys gfxinfo`。

## 2. Batch 1–4 提交台账

| 批次 | 提交 | 摘要 | 状态 |
| --- | --- | --- | --- |
| 评估与排期 | `f8335b1b3a` | `docs(peer): 补记 BiliPai 11-28→12-19 性能专项评估与排期` | 已本地提交（未 push） |
| Batch 1 (`B1-1`/`B1-2`) | `5063c1ef3b` | `chore(perf): 新增 Release DEX 体积棘轮与 Baseline Profile 拆分校验` | 已本地提交（未 push） |
| Batch 2 (`B2-1`) | `f1dd2a2a5c` | `perf(webview): WebView 移出玻璃采样源并补齐进程级定时器租约` | 已本地提交（未 push） |
| Batch 2 (`B2-2`/`B2-3`) | `a2b9d17cf8` | `perf(memory,network): 后台内存收敛对齐 Freezer 并隔离 Coil 图片连接池` | 已本地提交（未 push） |
| Batch 2 (`B2-4`) | `794a2d08f4` | `perf(ui): Shimmer 改用 drawWithCache 零分配缓存并消除 DotLoading 逐帧重组` | 已本地提交（未 push） |
| Batch 2 (`B2-5`) | `295a8d818c` | `perf(settings): 预解析并缓存设置全局搜索索引` | 已本地提交（未 push） |
| Batch 3 (`B3-1`) | `33dd4d365f` | `perf(ai): 拆分 GenerationHandler.runLoop 消除 ART 超大方法并清空 DEX 债务基线` | 已本地提交（未 push） |
| Batch 4 (`B4-1`) | 工作区未提交 | 重采双 Profile、配置 `baselineProfile.filter`、CI 接入 `verify_baseline_profile.py`、补齐 `baselineprofile` 可见性与守卫、本验收报告与台账回写 | 待用户审阅确认 |

## 3. 量化前后对比

### 3.1 Release DEX 方法体积（Batch 3 + Batch 4 重编）

| 指标 | 优化前 | Batch 3 后 | Batch 4 重编后 |
| --- | --- | --- | --- |
| 最大业务方法 | `GenerationHandler$generateText$1.invokeSuspend$runLoop` = **35,800** code units（745 regs） | `generateInternal` = **2,923**（`GenerationLoopRunner.run` = 1,496） | 未进前 10（第 10 名 `inspectPrompt` = 4,550） |
| `>= 16,384` 业务方法 | 1 | **0** | **0** |
| `>= 10,000` 业务方法 | 1 | **0** | **0** |
| `>= 4,000` 业务方法 | — | 22 | **18** |
| [dex_method_size_baseline.json](../../../scripts/dex_method_size_baseline.json) `debt_over_ceiling` | 1 项债 | **空（`{}`）** | **空（`{}`）** |

> 注：Batch 4 重编后 `ComposableSingletons$SettingMcpPageKt.<clinit>` 由 7,903 降至 4,880（已提示可从 `tracked_warn` 移除）；`ComposableSingletons$SettingProviderDetailPageKt.<clinit>` 因 R8 布局变化出现 7,306 警示（仍远低于 10,000 阈值），本次未改动基线 JSON。

### 3.2 Baseline & Startup Profile（Batch 4）

| 文件 | 旧版（2026-10-11） | 新版（2026-12-20） | 变化 |
| --- | --- | --- | --- |
| [startup-prof.txt](../../../app/src/release/generated/baselineProfiles/startup-prof.txt) 规则数 / 体积 | 57,410 行 / 6,195,704 B | **22,594 行 / 747,816 B** | **-60.6% 规则 / -87.9% 体积** |
| `startup-prof.txt` `Lapp/androidrik/` | 0 | **1,241** | **0 → 1,241** |
| `startup-prof.txt` `dead_legacy` / `startup_noise` | 10,264 / 21 | **0 / 0** | **全部清零** |
| [baseline-prof.txt](../../../app/src/release/generated/baselineProfiles/baseline-prof.txt) 规则数 / 体积 | 57,410 行 / 6,195,704 B | **35,696 行 / 1,252,885 B** | **-37.8% 规则 / -79.8% 体积** |
| `baseline-prof.txt` `Lapp/androidrik/` | 0 | **3,175** | **0 → 3,175** |
| `baseline-prof.txt` `Lme/rerere/bettertext/` | 0 | **1** | 空会话未渲染 Markdown 消息 |
| `baseline-prof.txt` `Lme/rerere/hugeicons/` | 69 | 0 | 图标未命中本轮采样路径 |
| `baseline-prof.txt` `dead_legacy` | 10,264 | **0** | **清零** |
| `baseline - startup` 差集 | 0（两者完全相同） | **+13,102** | 严格区分纯冷启与交互路径 |

`:app:compileReleaseArtProfile`（`profgen`）已接受全部规则并编译通过。

### 3.3 生产 Release Primary DEX 布局（`app/build/intermediates/dex/release/minifyReleaseWithR8/`）

| 分片 | 重采前（字节 / 总类数 / `app/androidrik`） | 重采后（字节 / 总类数 / `app/androidrik`） | 变化说明 |
| --- | --- | --- | --- |
| **`classes.dex`（Primary）** | 4,228,352 B / 4,308 / **0**（0.0%） | **526,720 B / 447 / 352（78.7%）** | **体积 -87.5%，业务冷启类占主 DEX 近 8 成** |
| `classes2.dex` | 15,693,672 B / 11,647 / 1,703 | 15,973,068 B / 12,469 / 1,350 | 剩余非首帧业务类与依赖库 |
| `classes3.dex` | 5,404,488 B / 5,268 / 6 | 8,479,792 B / 7,901 / 7 | 冷路径类后移 |

### 3.4 真机冷启动 A/B（`verify` vs `speed-profile`，n=8 + 1 预热）

| 指标 | 对照组 `status=verify` | 实验组 `status=speed-profile` | 差值（变化率） |
| --- | --- | --- | --- |
| `TotalTime` 原始（ms） | `[1414, 1167, 1122, 1102, 1109, 1123, 1142, 1156]` | `[660, 818, 816, 889, 821, 784, 821, 910]` | — |
| `TotalTime` min / **P50** / **mean** / P90 / max | 1,102 / **1,132.5** / **1,166.9** / 1,241.1 / 1,414 | 660 / **819.5** / **814.9** / 895.3 / 910 | **P50 -313.0 ms（-27.6%）** / **mean -352.0 ms（-30.2%）** / **P90 -345.8 ms（-27.9%）** |
| `WaitTime` 原始（ms） | `[1423, 1174, 1140, 1122, 1126, 1142, 1160, 1172]` | `[681, 843, 832, 904, 837, 790, 833, 941]` | — |
| `WaitTime` min / **P50** / **mean** / P90 / max | 1,122 / **1,151.0** / **1,182.4** / 1,248.7 / 1,423 | 681 / **835.0** / **832.6** / 915.1 / 941 | **P50 -316.0 ms（-27.5%）** / **mean -349.8 ms（-29.6%）** / **P90 -333.6 ms（-26.7%）** |
| 末轮 `gfxinfo`（5 frames）P50 / P90 / P95 / P99 | 150 / 850 / 850 / 850 ms | 150 / **550 / 550 / 550 ms** | **P90–P99 -300 ms（-35.3%）** |

### 3.5 后台驻留 PSS 曲线（`scripts/background_pss.py`，`post-b2-b4-release`）

冷启动 R8 + Baseline Profile 隔离包（PID `9076`），静置 5s 后按 Home 退后台，不触发 GC：

| 偏移时间 | `total_pss_kib` | `total_pss_mib` | 相对 `t=0s` |
| --- | --- | --- | --- |
| `0s` | 155,127 | **151.49 MiB** | — |
| `3s` | 112,804 | **110.16 MiB** | -41.33 MiB（-27.3%） |
| `10s` | 112,760 | **110.12 MiB** | -41.37 MiB（-27.3%） |
| `30s` | 112,768 | **110.12 MiB** | -41.37 MiB（-27.3%） |
| `130s` | 112,817 | **110.17 MiB** | -41.32 MiB（-27.3%） |

> 说明：本次在全新空数据隔离包上采集，未与旧版（45s 延迟 / 32 MiB 深剪）重图会话做同机对照；回后台后 `t=3s` 已回落 41.33 MiB（UI Surface / `UI_HIDDEN` 回收）并在 `10s / 30s / 130s` 全程稳定于 ~110.1 MiB（无后台内存反弹或进程被强杀）。

## 4. 未在本次自动化 UI 中覆盖的人工抽查项

以下改动已通过单元测试、编译与静态审计，但本次未在真机执行人工视觉/真实数据抽查，建议后续日常体验时顺手关注：

- `WebViewPage` 液态玻璃顶栏滚动观感与采样禁用后的底色一致性（`B2-1`）；
- 聊天内联 Mermaid / HTML 图表及后台 JS 插件并发调用时 `WebViewProcessTimerBudget` 租约不误冻（`B2-1`）；
- 重图对话切后台 6s+ 后再短切回的首屏体验（`B2-2`）；
- `Shimmer` / `DotLoading` 动画流畅度与观感一致性（`B2-4`）。

> 另注：由于本次隔离包为空数据状态，未渲染含大量代码块/公式的真实对话，后续可在装有真实会话的测试设备上按同口径复采以补强 `bettertext` 与 `hugeicons` 覆盖面。
