# BiliPai 性能吸收 Batch 5 验收报告 · 2026-12-20

> **范围**：Batch 5（评估项 P3 `#10` Kotlin Daemon GC 与空闲超时、`#9` 冷启 `postReadyInit` 错峰、`#7` 液态玻璃滚动降负与事件驱动温控/省电守卫 + `manual_perf_probe.py`）。至此 `2026-11-28 → 12-19` 评估中 10 项可执行/观察项已全部落地并完成真机验收。
> **前序报告**：[bilipai-perf-adoption-2026-12-20.md](bilipai-perf-adoption-2026-12-20.md)（Batch 1–4，提交 `f8335b1b3a`–`8e1f1ea714`）
> **来源评估**：[bilipai.md](../../references/other-projects/bilipai.md) · **排期设计**：[design-bilipai-perf-adoption-2026-12-20.md](../completed/design-bilipai-perf-adoption-2026-12-20.md)

## 1. 改动摘要

| 子项 | 文件 | 核心改动 |
| --- | --- | --- |
| **`B5-1` (#10)** | [gradle.properties](../../../gradle.properties) | 新增 `org.gradle.daemon.idletimeout=1800000` 与 `kotlin.daemon.jvmargs=-Xmx4096m -XX:+UseG1GC -XX:G1HeapRegionSize=16m -XX:SoftRefLRUPolicyMSPerMB=50`（借鉴 BiliPai `2009565ab`，堆上限收敛至 4096m 兼顾本地与 16G CI runner）。 |
| **`B5-2` (#9)** | [PostReadyStaggerPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/utils/PostReadyStaggerPolicy.kt)、[RikkaHubApp.kt](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt)、[PostReadyStaggerPolicyTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/utils/PostReadyStaggerPolicyTest.kt) | 非首帧任务两级错峰：`1.5s` 后执行预热/元数据（`quickjs_preload` / `tokenizer_preload` / `extract_builtin_skills` / `update_models_dev`），`3.0s` 后执行纯磁盘清理、对账与存量搬迁（10 项）；单任务异常隔离记日志不阻断后续。原样保留三条反直觉契约（裸协程 `SCHEMA_VERSION` 哨兵、`settingsFlowRaw`、同步 `initLogToFile`）以及 `MemoryConsolidationRuntime.start()` 等即时接线，未改动 `DataSourceModule.kt` 的 `createdAtStart = true`。 |
| **`B5-3` (#7)** | [VisualThermalBudget.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/VisualThermalBudget.kt)、[BubbleGlass.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/BubbleGlass.kt)、[GlassStyleCache.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/GlassStyleCache.kt)、[RecoverableVisualEffects.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/RecoverableVisualEffects.kt)、[LiquidGlassStyles.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/haze/LiquidGlassStyles.kt)、[ChatBubbleSurface.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatBubbleSurface.kt)、[RouteActivity.kt](../../../app/src/main/java/app/androidrik/rikkahub/RouteActivity.kt)、[ChatPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) | 新增事件驱动 `DeviceThermalBudgetMonitor`（`OnThermalStatusChangedListener` + `ACTION_POWER_SAVE_MODE_CHANGED`，`PowerManager` Binder 查询全部落 `Dispatchers.IO`），经 `staticCompositionLocalOf<State<T>>` 零子树重组通道下发 `LocalGlassThermalTier` 与 `LocalGlassScrollActive`：滚动期胶囊玻璃关闭色散并收敛模糊/折射半径（`GlassStyleCacheKey` 区分 `scrollActive`，缓存上限 32→48）；`ELEVATED`（省电/`MODERATE`）下玻璃退为轻量磨砂；`CRITICAL`（`SEVERE+`）关闭实时 blur/glass 回退实底填充。 |
| **采样脚本** | [manual_perf_probe.py](../../../scripts/manual_perf_probe.py)、[test_manual_perf_probe.py](../../../scripts/test_manual_perf_probe.py) | 适配 BiliPai `401df43a4`，支持 `--duration` 非侵入定时或交互式采集 `dumpsys gfxinfo framestats`、`---PROFILEDATA---`（UI/RT/GPU/Total 分位）与 `TOTAL PSS`。 |

## 2. 构建与单测校验

- Python 脚本单测：`test_manual_perf_probe.py`（3）、`test_verify_*.py`（36）、`test_background_pss.py`（4）共 **43/43 通过**。
- 定向 JVM 单测与接线守卫：`PostReadyStaggerPolicyTest`、`ui.components.haze.*`（含新增 `VisualThermalBudgetTest` 与扩展的 `TopBarCapsuleLiquidSpecTest` / `GlassStyleCacheTest`）、`*TypographyAppearanceTest`、`*MemoryConsolidationWiringTest`、`*SettingsThreadingWiringTest`、`*AvatarReferenceRewriteWiringTest` 及 `:app:compileDebugAndroidTestKotlin` 全部 **BUILD SUCCESSFUL**（2m 12s，Kotlin Daemon `4096m + G1GC` 零 OOM / 零 GC 抖动）。
- 静态审计：`audit_ime_trap.py` `A=0 A'=0`（无新增阻断项）。
- Release R8 重编：`:app:minifyReleaseWithR8 :app:compileReleaseArtProfile` **BUILD SUCCESSFUL**（4m 51s）；`verify_r8_output.py` 通过（603 必需类）；`verify_dex_method_size.py` 通过（`classes.dex`: 447 类 / `app/androidrik=352`，`>=10,000`: **0**）；`verify_baseline_profile.py` 通过。

## 3. 真机量化验收（`23076RA4BC`，Android 15 / API 35）

- 隔离包：`app.androidrik.rikkahub.nativeverification`（`app-arm64-v8a-benchmarkRelease.apk`，应用内置 Baseline Profile `result=1`，`status=speed-profile`）。
- 正式版保护：验收后已卸载隔离包；手机原装 `app.androidrik.rikkahub`（`versionCode=332`，`1.0.28-beta.28`，`lastUpdateTime=2026-12-11 09:29:49`）全程未改动。

### 3.1 `B5-2` `postReadyInit` 错峰日志证据

```text
12-20 08:34:26.173  ActivityTaskManager: Displayed ...RouteActivity: +832ms
12-20 08:34:26.375  RikkaHubApp: incrementLaunchCount: 2
12-20 08:34:27.773  nativeloader: Load libquickjs-android-wrapper.so   (+1.60s after Displayed)
12-20 08:34:28.373  RikkaHubApp: tokenizer install ok=true vocab=129280 in 603ms (+2.20s)
```

首帧后原本抢占冷启 CPU 的 QuickJS native 加载与 603 ms tokenizer 词表解压已稳定延后至首帧完成 **1.5s+** 后执行。

### 3.2 冷启动 `TotalTime` 对比（同设备同包，`n=8` + 1 预热）

| 组别 | 原始 `TotalTime`（ms） | min | **P50** | **mean** | **P90** | max | 末轮 `gfxinfo` P90–P99 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Batch 4 `verify` 对照 | `[1414,1167,1122,1102,1109,1123,1142,1156]` | 1,102 | 1,132.5 | 1,166.9 | 1,241.1 | 1,414 | 850 ms |
| Batch 4 `speed-profile` | `[660,818,816,889,821,784,821,910]` | 660 | 819.5 | 814.9 | 895.3 | 910 | 550 ms |
| **Batch 5 `speed-profile` + 错峰** | `[803,779,788,827,781,567,807,819]` | **567** | **795.5** | **771.4** | **821.4** | **827** | **400 ms** |

- 相对 Batch 4 `speed-profile`：**P50 -24.0 ms（-2.9%）** / **mean -43.5 ms（-5.3%）** / **P90 -73.9 ms（-8.3%）** / 末轮 `gfxinfo` P90–P99 **-150 ms（-27.3%）**。
- 相对 `verify` 无 Profile 对照：**P50 -337.0 ms（-29.8%）** / **mean -395.5 ms（-33.9%）** / **P90 -419.7 ms（-33.8%）**。
- Batch 5 `WaitTime`：`min=590`, `P50=812.5`, `mean=789.8`, `P90=840.9`, `max=850 ms`。

### 3.3 `B5-3` `manual_perf_probe.py` 设置页玻璃顶栏滚动采样

在设置页（`GlassTopBarScaffold`）执行 6 轮往返滚动后直采 `dumpsys gfxinfo framestats` 与 `TOTAL PSS`：

| 指标 | 实测值 |
| --- | --- |
| `total_frames` / `janky_new` / `janky_legacy` | **582** / **13（2.23%）** / 34（5.84%） |
| 整帧 `p50 / p90 / p95 / p99` | **11ms / 16ms / 19ms / 24ms** |
| GPU `p50 / p90 / p95 / p99` | **7ms / 13ms / 13ms / 16ms** |
| `missed_vsync` / `slow_bitmap` / `slow_ui` / `slow_draw` / `deadline_missed` | **0** / **0** / 4 / 13 / 13 |
| `PROFILEDATA`（末 120 帧）UI P50/P90/P99 | 1.74 / 2.77 / 7.15 ms |
| `PROFILEDATA` RT P50/P90/P99 | 1.11 / 1.83 / 4.60 ms |
| `PROFILEDATA` GPU P50/P90/P99 | 8.02 / 11.16 / 14.21 ms |
| `PROFILEDATA` Total P50/P90/P99 | 10.41 / 16.89 / 24.19 ms |
| `pss_mib`（前台设置页） | 180.03 MiB |

> 说明：本次滚动采样在空数据隔离包的设置页完成，未采同机改动前滚动基线；`ELEVATED`（省电/`MODERATE`）与 `CRITICAL`（`SEVERE+`）温控退避路径通过 JVM 单测验证，未人工加热真机触发热墙；聊天页（含多气泡玻璃 + 输入栏玻璃 + 顶栏胶囊）高负载滚动手感可在真实多图长会话日常使用中结合 `scripts/manual_perf_probe.py` 复采。
