# app/baselineprofile：Baseline Profile 生成与宏基准管线

本模块（`com.android.test`，包名 `app.androidrik.baselineprofile`）包含两部分用途：

1. **生成并维护随 APK 打包的 Baseline / Startup Profile**：生成物签入在 `app/src/release/generated/baselineProfiles/`（`baseline-prof.txt` 与 `startup-prof.txt`），CI 用脚本做静态守卫。
2. **通用 Macrobenchmark 旅程基准**：冷启动、长对话滚动、输入并发送等用例的帧耗时统计。

## 源码与模块构成

| 文件 | 职责 |
| --- | --- |
| `BaselineProfileGenerator.kt` | Profile 生成器，拆为 `generateStartup()`（纯冷启路径，写入 startup 与 baseline profile）与 `generateBaseline()`（聊天输入 Markdown、发送与滚动路径，仅写 `baseline-prof.txt`）两条独立用例 |
| `StartupBenchmarks.kt` | 启动基准：`CompilationMode.None` vs `Partial(Require)` 对照 |
| `JourneyBenchmarks.kt` | 3 条通用 journey：`coldStartToChat`、`longConversationScroll`、`sendAndMeasure`；带 fixture 校验 |
| `PerfConfig.kt` / `PerfMetrics.kt` / `BenchmarkRunner.kt` | 参数默认值、指标集合（TTID + 帧耗时）与 `measureRepeated` 封装 |
| `journeys/ChatJourneys.kt` | 可复用 UI journey 片段（通过 testTag 定位） |
| `fixtures/FixtureSpec.kt` / `FixtureVerifier.kt` | fixture 契约、前置校验与可选 UiAutomator 造数据 |
| `perf/run_bench.sh` / `perf/summarize.py` | 一键运行 Gradle 仪器测试并汇总 JSON（P50/P90/P99 帧耗时与丢帧率） |

## 实际运行状态与已知环境坑

2026-12-20 已在 Xiaomi `23076RA4BC`（Android 15 / HyperOS）上完成双 Profile 重采与冷启 A/B，完整记录见
[`docs/design/verification/bilipai-perf-adoption-2026-12-20.md`](../../docs/design/verification/bilipai-perf-adoption-2026-12-20.md)。该次实测的两条重要经验已落进当前代码：

- `JourneyBenchmarks` 的 `@BeforeClass` 会检查 `androidx.benchmark.enabledRules`：当宏基准规则被禁用（例如 `:app:generateReleaseBaselineProfile` 只跑 Profile 规则时）直接跳过 fixture 检查，避免缺数据导致 Profile 生成失败；正常跑 `JourneyBenchmarks` 时仍会严格校验 fixture。
- **部分国产 ROM（HyperOS 开启应用列表访问限制 / HMA 等模块）会让 Macrobenchmark 进程解析目标包抛 `NameNotFoundException`**（即使 `src/main/AndroidManifest.xml` 已加 `<queries>`）。该机器上双 Profile 最终采用 ART Service Shell 回退路径采集（安装未混淆包 -> `cmd package compile` -> `ProfileInstallReceiver.SAVE_PROFILE` -> `cmd package dump-profiles`），具体命令顺序见上述验收报告。若标准 Gradle 生成命令在你的 ROM 上因包可见性失败，请按该报告走 Shell 回退，而不是跳过校验。

## 变体与 Gradle 任务（以插件实际生成为准）

`androidx.baselineprofile` Gradle 插件会在 `:app` 与 `:app:baselineprofile` 上动态创建 `benchmarkRelease`、`nonMinifiedRelease` 等变体——它们不一定以字符串形式出现在 `app/build.gradle.kts` 的 `buildTypes {}` 块里，但任务真实存在（已用 `:app` 与 `:app:baselineprofile` 的 `tasks --all` 核实）：

- 生成 Profile：`./gradlew :app:generateReleaseBaselineProfile`（注意用 `:app` 的任务，不是手拼 `connectedReleaseAndroidTest`）
- 跑 `:app:baselineprofile` 的基准测试：
  - `:app:baselineprofile:connectedBenchmarkReleaseAndroidTest`（默认）
  - `:app:baselineprofile:connectedNonMinifiedReleaseAndroidTest`
- 构建目标包：`./gradlew :app:assembleBenchmarkRelease`

> `:app` 自身的仪器测试任务（`connectedDebugAndroidTest` 等）与本模块不是同一批任务；不要写 `:app:baselineprofile:connectedReleaseAndroidTest`，该任务不存在。
> `:app:release` 签名读取根目录 `local.properties`（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）。

## fixture（仅 `JourneyBenchmarks` 需要）

`com.android.test` 模块无法直接访问 App 的 Room/仓库，fixture 通过 UI 写入并用标记文本校验：4 条左右长 Markdown 消息，正文以 `perf-fixture`（`FixtureSpec.MARKER`）开头。App 记录 `lastConversationId` 后冷启动恢复该会话，滚动与发送 journey 才有长对话数据。

就位方式：

1. **手工（推荐）**：在被测包中发送上述标记消息，并先完成首次启动引导；如测 `sendAndMeasure`，需配置任一可用模型（离线测「用户气泡上屏」也可让请求快速失败）。
2. **自动造数据（实验性）**：传 `--seed ui`（或 instrumentation 参数 `-Pandroid.testInstrumentationRunnerArguments.seed=ui`），`FixtureVerifier` 用 UiAutomator 输入长文本。该路径对环境要求较高，跑前确认前台无遮挡。

## 运行命令

### 使用封装脚本（推荐）

脚本参数格式为 **`run_bench.sh [serial] [选项]`**，设备序列号是**位置参数**，**不支持 `--serial` 选项**：

```bash
# 跑全部 3 条 journey 并汇总（默认任务 connectedBenchmarkReleaseAndroidTest）
app/baselineprofile/perf/run_bench.sh <serial>

# 也可通过环境变量指定序列号（serial 位置参数可省略，多台设备时必须指定其一）
ANDROID_SERIAL=<serial> app/baselineprofile/perf/run_bench.sh

# 只跑长对话滚动，5 次迭代，none 编译对照
app/baselineprofile/perf/run_bench.sh <serial> --tests longConversationScroll --iterations 5 --compilation none

# 跑启动基准 StartupBenchmarks（不需要 journey fixture）
app/baselineprofile/perf/run_bench.sh <serial> \
  --class app.androidrik.baselineprofile.StartupBenchmarks --tests startupCompilationNone

# 指定非 Minified 变体任务
PERF_TASK=:app:baselineprofile:connectedNonMinifiedReleaseAndroidTest \
  app/baselineprofile/perf/run_bench.sh <serial>
```

`--seed ui` 允许自动造 fixture；`--no-summary` 只跑不汇总（需要 `python3` 时才做汇总，脚本找不到 JSON 会报错退出并提示 `--no-summary`）。

### 直接调用 Gradle

```bash
./gradlew :app:baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.androidrik.baselineprofile.JourneyBenchmarks \
  -Pandroid.testInstrumentationRunnerArguments.compilation=partial \
  -Pandroid.testInstrumentationRunnerArguments.iterations=8 \
  -Pandroid.testInstrumentationRunnerArguments.seed=ui
```

## 参数与结果

| instrumentation 参数 | `run_bench.sh` 对应参数 | 默认 | 说明 |
| --- | --- | --- | --- |
| `targetAppId` | 脚本不直接传，由 Gradle 注入 | — | 被测包名，由模块 `build.gradle.kts` 的 `androidComponents` 读取已构建 APK 注入 |
| `compilation` | `--compilation` | `partial` | `none` / `partial` / `full` |
| `iterations` | `--iterations` | 8 | 每个用例的重复次数 |
| `seed` | `--seed` | 空 | `ui` 表示允许 UiAutomator 造 fixture |
| `scrollRounds` | `--scroll-rounds` | 3 | 滚动往返轮数 |

- 原始 JSON：`app/baselineprofile/build/outputs/**/connected_android_test_additional_output/**/*-benchmarkData.json`（脚本用 `find` 定位并传给 `summarize.py`）。
- 指标列：`ttid`（`timeToInitialDisplayMs` 中位数）、`p50/p90/p99`（`frameDurationCpuMs`）、`jank%`（`frameOverrunMs > 0` 占比）、`frames`。
- 目前**没有 TTFD**：App 未接入 `ReportDrawn` / `reportFullyDrawn()`，`StartupTimingMetric` 只能提供 TTID。
- 数值只在「同设备 + 同编译模式 + 同 fixture」下横向比较才有意义。`build.gradle.kts` 默认带 `androidx.benchmark.suppressErrors=EMULATOR` 以便生成 Profile，但模拟器帧数不能代表真机体验。

## CI 现状

`.github/workflows/daily-build.yml` 和 `release.yml` 都已接入 Profile 静态守卫：

- 运行 `test_verify_baseline_profile.py` 单测与 `python3 scripts/verify_baseline_profile.py`，校验签入的 `baseline-prof.txt` / `startup-prof.txt` 包名前缀、净化规则以及两文件不为等大同源。
- Profile 过滤规则配置在 `app/build.gradle.kts` 的 `baselineProfile { filter { ... } }`（排除 tracing 与 ProfileInstaller 初始化类）。
- CI **不会**自动在设备上重采并提交 Profile 文件；改动冷启/聊天关键路径后需要人工在真机重采，核对 diff 后提交。

## 设计取舍（与 Miffan 的差异）

设计参考 Miffan（见 `docs/references/other-projects/miffan.md`），本仓当前取舍：

- fixture 不进 App 专用 source set / 广播接收器，改为「手工或 UI 造数据 + `@BeforeClass` 校验」，不改动 App 生产源码。
- 没有内置假 LLM provider：journey 测量的是输入、启动与滚动本身，不包含可控流式回复的渲染基准。
- 会话列表/抽屉行缺少稳定 `testTag` 时，journey 依赖冷启动恢复 `lastConversationId`，不支持任意切换会话列表项的基准。
- 常用滚动定位基于 UiAutomator `By` 选择器，若与输入区滚动容器混淆，需要先给消息列表补 `testTag` 再改选择器。

## 后续可扩展方向（未实施）

以下属于后续计划项，尚未落地：

1. 为会话行、消息列表补稳定 `testTag`，扩展跨会话切换与更稳的列表滚动基准（计划）。
2. 接入 `ReportDrawn` 与关键路径 `Trace.beginSection` 以支持 TTFD 和自定义 Trace 指标（计划）。
3. 如需确定性流式对照，在独立测试环境加本地假 OpenAI 端点脚本 `scripts/perf/fake_llm.py`（计划新建，尚未实现）。
