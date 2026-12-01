# 主动消息、群聊与可视记忆：V01–V05 专项验收记录

日期：2026-12-01。设备：PJX110，序列号 `6c841f95`，Android 15（ColorOS），`arm64-v8a`。
隔离验收应用 ID：`app.androidrik.rikkahub.nativeverification.debug`（完整 `RikkaHubApp`、Koin、Room、`RouteActivity`、`SketchTestHostActivity`）。
真实接口用例（V01、V03）仅只读读取本机普通 Debug 包 `app.androidrik.rikkahub.debug` 中已启用的提供商配置，真实密钥仅留宿主机 loopback 转发进程内存，不写入隔离包；运行前后源包 `settings.preferences_pb` 的 SHA256 一致。

## 一、逐项结果汇总

| 编号 | 验收范围 | 结果 | 关键实测证据与数据 |
| --- | --- | --- | --- |
| V01 | 群聊跨提供商、不同模型、推理隔离、备用回退与切模型 | 通过（OpenAI 兼容跨商真接口 + JVM 多协议投影） | DeepSeek `deepseek-flash` + 硅基流动 `zai-org/GLM-5.3-Flash` + 故障主模型（HTTP 503）共 6 个请求全部满足隔离不变量：跨商依次回复成功、失败自动回退备用模型并归属原成员与备用模型 ID、同成员中途跨商切模型历史兼容、跨商流式停止不派发下一位；外人推理/私有标记/工具字段零泄漏（另实测智谱 429 余额不足前已验证外人 265 字符推理未泄漏）。 |
| V02 | 群聊 PNG 导出、JSON/ZIP 归档往返、备份恢复与 LAN 同步 | 通过 | 实机 `exportToImage` 生成 1 页 PNG（1890×1666，233,115 B），人工复核截图确认「验收甲 · DeepSeek Flash」「验收乙 · GLM 5.3 Flash」「验收丙 · DeepSeek Flash」清晰可读；JSON/ZIP 归档、隔离双端 `BackupArchiveEngine` 覆盖恢复与 `LanSyncData` 双端同步均保留成员 ID、名称快照、顺序 `[乙, 甲, 丙]`、`selectedSpeakerId`、多分支节点及未选中分支快照；删原成员并新建**同名不同 UUID 助手**后拒绝自动绑定并报「已删除」。 |
| V03 | 主动跟进真实语言闭环与审批拒绝 | 通过（DeepSeek 官方真接口） | 11 个真实请求全部 HTTP 200：到点触发自然发问保持 `OPEN`；含糊/无关回复不调工具保持 `OPEN`；延期回复调 `memory_tool(action="edit", due="2026-12-09")` 保持 `OPEN`；开启 `memoryModifyApproval=true` 后明确说完成并**拒绝审批**，状态保持 `OPEN`；再次明确完成并**批准**，落盘 `DONE` 并记录 `TASK_STATUS` 审计；另一条待办明确取消调 `action="drop"` 转为 `DROPPED`。 |
| V04 | 后台、熄屏 Deep Doze、进程重启、时区/免打扰与防重 | 通过（PJX110 实测，已记录权限差异） | 授予 `SCHEDULE_EXACT_ALARM` 后 `setAlarmClock` 在真实熄屏 Deep Doze（`deviceidle=IDLE`）下唤醒进程执行 1 次，`dozeRunSource="alarm"`，手机端计时总延迟 `5140ms`（含刻意预留的 `SLOP_MS=5000ms`，实际偏差 `140ms`）；未授该权限时自动降级 `setAndAllowWhileIdle`（`flags=0x20`），Deep Doze 期间推迟并在亮屏/冷启对账后补跑（`+89.87s` / `+92.26s`）。`am force-stop` 冷启后待执行任务恢复排程、已执行/已过期任务零重复、并发 4 协程抢认领仅 1 个胜出、免打扰拦截排至下个允许时段（无 5 秒自旋）。 |
| V05 | 星图无障碍、大字体与满载规模体验 | 通过（PJX110 实测） | 单库满载 200 条混合记忆（`MAX_MEMORY_COUNT=200`，67 画像 / 67 话题 / 66 事务）下完成缩放、拖动、筛选与清除，`gfxinfo` 统计共 228 帧，Janky 帧 `9 (3.95%)`，CPU P50 `6ms` / P90 `10ms` / P95 `15ms` / P99 `57ms`，GPU P50/P90/P95 均为 `3ms`；`1.5x` 与 `2.0x` 大字体截图确认选中卡片与操作按钮完整无裁切；Android `AccessibilityNodeInfo` 树可完整遍历画布描述、缩放状态、缩放按钮与底部 `LazyRow` 文字替代列表并直达详情与跟进。JVM 另覆盖 600 条混合记忆布局稳定性。 |

## 二、本轮验证暴露并修复的真实缺陷

1. **V04 免打扰/每日额度/忙闲拦截后的 5 秒闹钟自旋**：
   - 原实现在 [ScheduledTaskExecutor.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskExecutor.kt) 因免打扰窗口、每日额度或会话忙跳过到期跟进后，`ScheduledTaskSweeperKeeper.rearm()` 仍对 `nextRunAt <= now` 排出 `now + 5s` 闹钟，导致夜间反复唤醒设备。
   - 修复：在 [MemoryFollowUp.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/scheduled/MemoryFollowUp.kt) 新增 `nextAllowedTime` / `nextDayAllowedTime`；在 [ScheduledTaskSweeper.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskSweeper.kt) 提取纯函数 `effectiveArmTarget`（按免打扰下个允许时段、忙闲/额度退避并受 `expiresAt` 封顶计算实际排程时刻，不改写库内原计划）；在 `ScheduledTaskExecutor` 传入 `deferredUntil`。实机 `dumpsys alarm` 验证免打扰任务排至下个允许整点，无 5 秒空转。
2. **V04 系统重启/时区/时间变更后的定时任务重排缺失**：
   - 修复：在 [ScheduledTaskAlarms.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskAlarms.kt) 新增 `ScheduledTaskRescheduleReceiver` 并在 [AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml) 注册 `BOOT_COMPLETED`、`TIMEZONE_CHANGED`、`TIME_SET`（先 `awaitBootReady` 再对账重排），并更正 `setAlarmClock` 在 Android 14+ 同样需要 `SCHEDULE_EXACT_ALARM` 授权的注释说明。
3. **V05 星图大字体（1.5x/2.0x）下选中卡片按钮竖排挤压与裁切**：
   - 原实现在 [MemoryStarMap.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/MemoryStarMap.kt) 选中卡片操作栏使用水平 `Row`，在 `2.0x` 大字体下「安排跟进」被压成单字竖排且底部「进」字被裁切。
   - 修复：改为 `FlowRow` 并为卡片内 `Column` 增加 `verticalScroll`，复验 `1.5x` 与 `2.0x` 截图均水平换行且完整可见。
4. **单测时间抖动修复**：
   - [GroupChatTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/model/GroupChatTest.kt) 中 `configAndIdentitySurviveJsonRoundTripAndRename` 原使用未编码默认时间戳的 `Json`，跨毫秒偶发失败；改为显式 `createdAt` + `Json { encodeDefaults = true }`。

## 三、尚未覆盖的边界（诚实标注）

- **V01**：真实接口覆盖本机已配的 OpenAI 兼容跨提供商组合（DeepSeek + 硅基流动，以及智谱 429 前置请求校验）；原生 Google / Anthropic 线上接口因本机未配置有效密钥未发真实网络请求，其推理/签名/`vertexInteraction` 剥离由 JVM 单测覆盖。
- **V04**：实测设备为 PJX110（Android 15 / ColorOS），已实测并记录未授/已授 `SCHEDULE_EXACT_ALARM` 两种状态下的 Doze 表现；不宣称其他厂商 ROM（如 HyperOS / HarmonyOS / Samsung One UI）在未放行后台限制时同样准点。
- **V05**：已验证真实 Android 无障碍树遍历、大字体 `1.5x/2.0x`、文字替代路径与单库满载 200 条帧率（PJX110 旗舰机）；本机预装有 `com.google.android.marvin.talkback` 但未做人工开启 TalkBack 朗读手势逐项走查，且未在低端/低内存机型复测，这两项保留为后续补充范围。

## 四、证据与复现

- 验收测试类：[CompanionNextStepsVerificationTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/CompanionNextStepsVerificationTest.kt)
- 构建与运行脚本：[build_companion_v01_v05_host.py](../../../scripts/verification/build_companion_v01_v05_host.py)、[run_companion_v01_v05_device.py](../../../scripts/verification/run_companion_v01_v05_device.py)
- 本地证据目录：`build/companion-v01-v05/6c841f95/`（含 `v01/`、`v02/`、`v03/`、`v04/`、`v05/` 日志、JSON 摘要、`gfxinfo.txt`、`alarms-before-doze.txt`、`v02-export-p1.png`、`v05-scale-360.png`、`v05-scale-filtered.png`、`v05-font-1.5x.png`、`v05-font-2.0x.png`）。

```powershell
python scripts/verification/build_companion_v01_v05_host.py
python scripts/verification/run_companion_v01_v05_device.py --serial 6c841f95 --only v02
python scripts/verification/run_companion_v01_v05_device.py --serial 6c841f95 --only v04 --skip-install --grant-exact-alarm
python scripts/verification/run_companion_v01_v05_device.py --serial 6c841f95 --only v05 --skip-install
python scripts/verification/run_companion_v01_v05_device.py --serial 6c841f95 --only v01 --skip-install
python scripts/verification/run_companion_v01_v05_device.py --serial 6c841f95 --only v03 --skip-install
```

验收完成后已无 init script 重建普通 `:app:assembleDebug`，避免残留隔离验收 APK。
