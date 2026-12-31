# G07 有界轮询与主持人发言策略真机验收

日期：2026-12-03。基线：`faa882b479`。
设计、隔离与预算语义见 [G07 实施设计](../completed/design-group-chat-g07.md)。本记录使用设备本地受控夹具，不扩大为线上云端模型接口或受控自由发言验收。

## 环境

- 当前实体机：PJX110 / Android 15，ADB `6c841f95`。
- 验收包：`app.androidrik.rikkahub.nativeverification.debug`（经 `output-metadata.json` 核对隔离应用 ID 后安装）。
- 真实 Application、Room、ChatService、RouteActivity 与聊天页；合成三成员（G07A/G07B/G07C，混用流式与非流式）且关闭群记忆与群工具。
- HTTP/SSE 由设备内 `127.0.0.1` 夹具提供，不访问日常应用数据、不读取密钥、不调用外部模型接口。
- 测试修改的隔离包设置在 `finally` 恢复；完成后 `force-stop` 结束隔离应用进程。

## 结果

| 项目 | 结果 |
| --- | --- |
| JVM 单测 | `:ai:test` 与群聊/G07 相关 `:app:testDebugUnitTest`（含新增 `GroupDiscussionTest`、`GroupDiscussionRunnerTest` 以及停止竞态回归）全部通过 |
| IME 审计 | `audit_ime_trap.py` 新增文件零告警；`test_audit_ime_trap.py` 15/15 通过 |
| 有界轮询 UI 与上限 | 从真实面板验证非法发言上限 `0` 禁存，保存 2 轮/上限 4 次发言后派发 `A→B→C→A` 共 4 次发言并按 `TURN_LIMIT_REACHED` 收束；4 条回复均落盘 `round_robin` 注解并在列表渲染标签；状态栏可点击关闭 |
| 主持人模式与纠错重试 | 从真实面板选择 G07A 主持（可发言·可总结）；首次主持返回非 JSON 触发 1 次带纠错提示的重试并恢复，随后依次调度 B→C→`finish`→A 总结收尾；共 7 次请求（4 主持 + 3 发言）、零工具 schema、所有回复持久化 `moderated`/`moderated_summary` 注解与理由，状态栏正确显示 `7/12 · 3.5k/50.0k` |
| Token 阈值截断 | 配置 `maxTotalTokens = 4000`、每次 2400 tokens，累计 4800 后按 `TOKEN_LIMIT_REACHED` 停止，未启动第 3 位成员；当前响应可超过阈值，不宣称精确计费硬上限 |
| 主持连续非法输出 | 连续 2 次非法/按名猜测输出后按 `MODERATOR_ERROR` 立即收束，0 次成员发言 |
| 状态栏停止与竞态修复 | 轮询首人流式输出期间点击状态栏「停止」按钮，仅 A 执行，B/C 未启动；实机首次跑出 `stopGeneration` 被取消尾部覆写为 `MEMBER_ERROR` 的竞态，已修复 `GroupDiscussionRunner.finish`、`onStateChanged` 与 `ensureActive()` 守卫，复测准确落为 `USER_STOPPED` |
| 成员错误阻断 | 向 A 注入 HTTP 503，仅 A 报错并按 `MEMBER_ERROR` 立即终止讨论，B/C 未被唤醒 |
| 归档与重建 | JSON 归档导入落库后 `GroupChatConfig.discussion` 与 `GroupTurnDecision` 注解逐项相等；Activity `recreate()` 后策略摘要保留 |
| 进程冷启动 | `force-stop` 后独立用例通过（4.302 秒）；冷启后配置、历史与决策标签完整渲染，且 `observeGroupDiscussionState` 保持 `null` 不自动续跑。主用例 21.238 秒，共捕获 17 次本地请求 |

已人工核查主机拉取的真机截图（`build/group-chat-g07/device/group-g07/`）：
- `g07-moderated-sheet.png`：四维预算输入框位于键盘上方无遮挡、无裁切；
- `g07-active-before-stop.png`：运行中状态栏清晰展示模式、进度、当前发言者理由及「停止」按钮；
- `g07-moderated-finished.png`：结束状态栏展示 `请求 7/12 · Token 3.5k/50.0k · 1/120s` 与结束理由，消息头部下方紧凑展示主持点名/总结标签；
- `g07-cold-restart.png`：`force-stop` 冷启后配置摘要与消息决策标签保留，无异常自动续跑条。

## 复现

```powershell
$env:JAVA_TOOL_OPTIONS = '-Djava.awt.headless=true'
python -B scripts/verification/build_group_chat_g07_host.py
# 安装前核对 app/build/outputs/apk/debug/output-metadata.json 中的隔离应用 ID。
adb -s 6c841f95 install --no-streaming -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupDiscussionDeviceTest#roundRobinModeratedBudgetsStopFailureAndArchiveWorkEndToEnd app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupDiscussionDeviceTest#coldRestartPreservesDiscussionConfigAnnotationsAndDoesNotAutoResume app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
```

## 边界

- 本批真机夹具为设备内 OpenAI 兼容本地回环服务，不替代线上多厂商模型真实语义评测；
- 受控自由发言（抢话/无固定主持人）与金额单价预算不在本批范围。

## 审查修复回归（同日补充）

- 相关 app JVM 回归 394 项、ai JVM 回归 628 项全部通过，无跳过；覆盖实际生成循环中的重试/备用模型请求门禁、Token 耗尽后阻止下一次工具循环请求、混合缺省 usage 的逐请求估算、已批准工具续跑、零请求余额拒绝续跑，以及首次准备/主持/轮间压缩/成员生成四阶段超时取消。
- 主持字段形状矩阵覆盖 action/reason/next_speaker_id/focus 的对象、数组、null、布尔、数值；全部返回解析错误，非法输出仅纠正一次，意外异常会发布结束状态。
- PJX110 隔离包新增真机用例 `actualRetriesRespectRequestCapAndInflightStreamStopsAtActiveDeadline` 通过（仪器用例 16.764 秒）：开启重试及备用模型、请求预算为 1 时服务端仅收到一次失败请求；持续未结束的流式响应在 15,158ms 被取消，停止原因为 `DURATION_LIMIT_REACHED`，没有启动第二位成员或额外重试。
- IME 审计 A/A' 为零，审计脚本自测 15/15 通过；普通 Debug 构建通过，并核验包名为 `app.androidrik.rikkahub.debug`、arm64、无 instrumentation 入口。隔离 APK 另存于 `build/review-g07/native/g07-fixes-arm64.apk`。
- 原有 UI 主用例首次尝试因设备安全锁屏，未能取得 Compose 界面而提前退出；该次尝试不计为通过。用户解锁后，针对提交 `77dca74119` 对应的隔离包复测通过：UI 主用例 22.879 秒，覆盖轮询配置校验/发言顺序/决策标签、主持纠错与总结、Token 阈值截断、异常字段纠错上限、状态栏停止、成员错误阻断、JSON 归档与 Activity 重建。
- UI 主用例完成后执行 `am force-stop`，确认目标进程已退出，再单独运行冷启动用例，4.569 秒通过：群配置与消息逐项一致，策略摘要与决策标签重新渲染，讨论运行态为空且没有自动续跑。隔离包内 `passed` 与 `restart-passed` 标记均核验通过。
- 测试前确认 PJX110 已解锁；期间临时启用 USB 充电常亮，结束后恢复原值 `0` 并核验，最终 force-stop 隔离验收包。日常应用及其数据未改变。
- 本次本地日志：`build/review-g07/fix-regression.log`、`fix-device-budget.log`、`fix-device-main.log`（首次锁屏失败）、`fix-device-main-unlocked.log`、`fix-device-cold-unlocked.log`、`fix-normal-build.log`。本次截图：`build/review-g07/unlocked-g07-round-robin-sheet.png`、`unlocked-g07-cold-restart.png`；通过标记同步导出为 `unlocked-passed`、`unlocked-restart-passed`。
