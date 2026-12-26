# chart_display C2 补充场景验证：池争用、IME、旋转、进程重建与多页 PNG

2026-12-26 至 2026-12-27（测量完成于 2026-12-27 00:15 前后，UTC+8），基线 `49d16ba3e5`。对应[设计 §11.5–§11.7](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) 的 C-C / C-D。本轮补齐 [C2 验证记录](chart-display-c2-2026-12-26.md#放行限制) 与[冷启动复测](chart-display-cold-start-2026-12-26.md)末尾列出的部分确定性缺口，**不改生产源码、不改变默认后端：普通构建继续默认原生，C3 正式默认切换、C4 烘烤与 C5 原生退场仍未放行。**

## 夹具与边界

- 新增 `scripts/verification/chart_c1/src/ChartScenarioActivity.kt`（由 `host.init.gradle` 仅在隔离 Release 构建时编入，不进普通 APK）与 `scripts/verification/chart_c1/scenario_host.py`，并在隔离 `AndroidManifest.xml` 为该 Activity 声明 `adjustResize`。
- 参考设备 PJX110，Android 15 / API 35，系统 WebView 130.0.6723.58。构建为 `-PnativeIsolatedTests=true`（`chartRollout` 取默认 `native`）、独立包名 `app.androidrik.rikkahub.chartverification`、R8 压缩、debug 签名、移除 `INTERNET` 权限，经 `run_host.py` 校验非 debuggable。
- 消息和 HTML 均为合成夹具，宿主内只提供最小 `LocalSettings` / `LocalToaster` / `LocalNavController` 与无依赖的 TTS/ASR 桩状态，不启动 Koin，不读写用户会话或设置文件。为了让非流式 `ChatMessage` 正常渲染动作栏，首次试跑曾因未提供 `LocalTTSState`（`Not provided yet`）崩溃，补桩后重跑通过。
- 图表刻意开启 `allowHtmlCardExternalResources = true`、关闭 `enableHtmlCardInteraction`：沿用 C2 设置以验证「外部资源开关开启时类型化图表仍只用本地资产且不需要交互桥」。各场景日志见 `build/chart-c1/scenario-*.log`（构建目录，不入库）。

## 新增五个场景结果

| 场景 | 夹具与动作 | 判据 | 实测结果 |
|---|---|---|---|
| `history`（长历史与池争用） | 12 张不同柱图 `chart_display` + 4 张 HTML 卡片 + 28 个 260dp 间隔行，`maxActiveHtmlCards = 2`；两轮下滚到底部再回顶部，最后回到第 0 项 | 活跃卡片不超上限；池休眠/离屏零原生兜底；回到顶部后原休眠图表重新绘制出蓝柱；不写 `card_states` | PASS：`maxActive=2`（上限 2），`fallback=0`，`ready=25 / mounts=25`，`topBlue=true`，`cardStatesEmpty=true` |
| `ime`（软键盘弹起与收起） | 底部固定 `OutlinedTextField`（位于 `LazyColumn` 外的稳定宿主），图表就绪后请求焦点并弹系统软键盘保持 4.5s 再收起 | 系统侧确认键盘真实弹出；弹出期间活跃卡片不被误杀；无新增兜底；收起后图表仍绘制蓝柱 | PASS：`dumpsys input_method` 确认 `mInputShown=true`，窗口 IME insets 峰值 1069px，弹出期间 `minActiveDuringIme=1`，`fallback=0`，`blueAfter=true` |
| `rotate`（横竖屏旋转） | 竖屏首图就绪后切横屏，横屏重绘后再切回竖屏，走默认配置变更 Activity 重建路径 | 三次阶段均在同一进程推进且发生至少 2 次配置重建；每次重建后重新就绪；最终蓝柱可见且零兜底 | PASS：3 个 stage 日志齐全，`recreations=2`，`ready=3`，`fallback=0`，`blue=true` |
| `replay-kill`（后台进程死亡重放） | 4 张图表就绪后按 HOME 退后台，执行 `am kill` 杀死进程，确认 pid 消失后以新 pid 重启 | 新 pid 与旧 pid 不同；新进程从 `Tool.input` 重新派生图表并绘制就绪；不依赖 `CardStateStore` | PASS：采用 `am_kill` 杀死成功（未退回 `force-stop`），最终全量复跑 pid `17130→17389`，新进程 `REPLAY_READY ready=2 fallback=0 cardStatesEmpty=true`（独立试跑 `18885→19171` 亦通过） |
| `pngmulti`（多页分页 PNG 捕获） | 8 个不同图表（4 柱 4 折）经 `chartSnapshots` 串行离屏预热，再用 `BitmapComposer.measureContentHeight` + `composableToBitmapPage` 与导出同款 `Image` 快照布局分页捕获 | 8 张快照非空且非纯色；总高切为多页；每页 PNG 落盘并解码回读后非空白；捕获上下文不挂 WebView | PASS：`charts=8`，`totalH=12206px` 切成 3 页，`exportReady=8 / exportFailed=0`，各页非背景像素占比检查 `nonBlank=true`（快照最低墨水占比约 1.72%，`fallback=0`） |

多页 PNG 未直接调用 `exportToImage`：该入口的 `writeExportBytes` 依赖 Koin 的 `FilesManager`，且 `context.exportImage` 会通过 MediaStore 写入系统相册 `Pictures`。为不污染用户相册，夹具复用其离屏预热（`chartSnapshots`）与 `BitmapComposer` 分页捕获链，PNG 仅写入隔离包私有 `cacheDir/png-verify/` 校验后立即清理。

## 同一构建的既有回归与性能复核

- `run_host.py` 既有 9 场景（`native`、`disabled`、`chat`、`pool`、`png`、`pause`、`crash`、`timeout`、`script`）全部 PASS；`crash` 仅杀渲染进程后回退一次，应用进程存活。
- `scroll_host.py` 20 轮滚动对照（本轮代码含冷启动优化）：
  - 固定原生：慢帧 44 / 687（6.40%），合计峰值 PSS 44,905 KiB，渲染进程 0。
  - Web 试用：慢帧 48 / 665（7.22%），合计峰值 PSS 126,421 KiB，最多 1 个渲染进程，21 次就绪、零兜底。
  - 慢帧占比增量 **+0.82 个百分点**（预算 < 2pp），合计峰值 PSS 增量约 **79.6 MiB**（预算 < 128 MiB）。
- **50 对（100 次）独立进程交错冷启动**（`cold_host.py --serial <serial> --default native --pairs 50`，比较本批「跟随默认 = 原生」与「固定 Web」，每次强制停止并确认旧进程退出、交错顺序）：
  - 原生：中位 174.0 ms，p95 204 ms，最大 221 ms。
  - Web：中位 429.0 ms，p95 467 ms，最大 484 ms。
  - 首帧 p95 增量 **263 ms**，低于 300 ms 预算且余量 37 ms；本轮最大样本 484 ms，未出现上一轮第一批的 756 ms 离群。这是对冷启动复测 30 对样本之外的更大样本补充，测量范围为原生默认批次而非重测 Web 默认批次。

## 自动测试与门禁

- JVM：`*Chart*Test` 6 组 57 项通过；`*Card*Test`、`PromptAssemblyTest`、`ExportHtmlTest`、`ExportImageSnapshotTest` 合计 17 组 139 项通过（0 失败、0 跳过）。
- `python scripts/audit_ime_trap.py`：A=0、A′=0；`python -B scripts/test_audit_ime_trap.py` 16 项通过。
- 测试完成后已卸载 `app.androidrik.rikkahub.chartverification`，`pm list packages` 核查无残留（匹配数 0）。

## 复现

在隔离 Release 构建并安装后执行：

```powershell
.\gradlew.bat --max-workers=3 --no-configuration-cache -PnativeIsolatedTests=true --init-script scripts/verification/chart_c1/host.init.gradle :app:assembleRelease
python -B scripts/verification/chart_c1/run_host.py --serial <serial>
python -B scripts/verification/chart_c1/scenario_host.py --serial <serial>
python -B scripts/verification/chart_c1/scroll_host.py --serial <serial>
python -B scripts/verification/chart_c1/cold_host.py --serial <serial> --default native --pairs 50
```

`scenario_host.py` 也可只跑子集，例如 `--scenarios history pngmulti`。`rotate` 场景依赖系统允许目标 Activity 按 `requestedOrientation` 旋转。

## 仍未覆盖与放行边界

1. 五个新场景在隔离宿主的合成 `LazyColumn` / `ChatMessage` 组合中执行。其后 [完整 ChatPage 隔离验收](chart-display-chatpage-e2e-2026-12-27.md) 已在真实 `RouteActivity`/`ChatPage`/Room/`ChatService`/`ChatInput` 下补齐长历史池争用与切片、软键盘 IME、横竖屏旋转、端到端工具调用和真实 15,000px 分页 PNG 验证。**仍剩群聊多发言助手（`groupSpeakerId`）在完整 `ChatPage` 下的组合场景**未在真机覆盖。
2. 仍未满足 C1 冻结的**至少一个受控发布周期、至少 2,000 次真实有效 Web 图表挂载及原生兜底率 ≤0.5% / 终端不可读率 ≤0.1% 统计**，也未覆盖其他系统 WebView 版本。没有遥测时不据小样本合成夹具推断线上失败率。
3. 因此普通版本默认值不变（原生），C3 普通构建默认切换、C4 发布观察与 C5 原生绘制退场继续受设计 §11.5 门禁约束。
