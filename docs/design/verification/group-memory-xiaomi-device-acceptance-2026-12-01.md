# 群聊、可视记忆与主动跟进：新设备补验

日期：2026-12-01。本次是更换设备后的本地接口真机验证，不是新一轮真实模型接口验收。
旧设备及官方 DeepSeek 的结果保留在 [上一份群聊验收记录](group-chat-device-acceptance-2026-12-01.md)。

## 设备与隔离范围

| 项目 | 本次环境 |
| --- | --- |
| 厂商 / 型号 | Xiaomi / 23076RA4BC，设备代号 sky |
| ADB 序列号 | `b311c10e1a7d` |
| 系统 | Android 15 / API 35，HyperOS 2.0 |
| 屏幕 / ABI | 1080×2460，arm64-v8a |
| 原有应用 | 仅检测到 `app.androidrik.rikkahub.localsnapshotqa.debug`，未读取其配置或数据 |
| 验收应用 | `app.androidrik.rikkahub.nativeverification.debug` |

群聊使用完整 Application、Room、Koin、RouteActivity 和 ChatPage，数据均为新建的合成验收数据。
记忆用例复用同一隔离应用 ID，但由 `MemoryIsolationTestRunner` 启动普通 Application，再显式创建
内存 Room 数据库和单独命名的测试设置文件；不使用该包磁盘上的群聊数据库。

本机没有原来的日常 Debug 配置。群聊 `--fixture` 已改为独立生成本地提供商配置，无需账号或真实密钥。
跟进用例使用设备内 loopback 提供商。两组测试都未调用真实模型接口。

## 通过的用例

| 验收 | 结果 / 本次耗时 |
| --- | --- |
| 群聊完整流程 | `OK (1 test)`，33.526 秒 |
| 群聊进程冷启动与成员排序 | `OK (1 test)`，10.463 秒 |
| 主动跟进、卡片、时间线与星图 | `OK (1 test)`，13.659 秒 |

群聊覆盖：从菜单创建空白群聊、点名两位同模型助手、流式/非流式回复、共享公开正文、依次回复、单独发言、
指定旧回复的重生成、成员交接时停止、流式中点击停止、保留原消息 ID 续写、Activity 重建、Markdown/HTML 导出、
改名后的名称快照，以及缺失成员拒绝发言。

群聊本地提供商记录 9 个请求，顺序为 `A B A B B A A A A`；没有私聊隔离标记、工具字段或把外部引用包装为系统提醒的情况。
停止与续写的末尾两次请求均属于甲，中间没有乙请求。
强制停止进程后，完整会话配置与消息逐项相等；成员 sheet 上移并保存不改变历史或选中成员。

记忆覆盖：一次性跟进发问、用户明确回复完成后经记忆工具更新状态、已解决事项和切库时跳过、审计时间线隔离、
本地编辑内容保留、新建待办，以及三类星图、明暗主题、缩放后切换视图保留状态、节点进入编辑器、拖动、搜索空态和清除搜索。
已查看本机群聊、记忆卡片及暗色星图截图，包含本机自定义系统字体的实际呈现。

## 新机验收工具适配

- 首次安装曾返回 `INSTALL_FAILED_USER_RESTRICTED`。用户允许 USB 安装后，本轮通过非流式 push install 安装成功；
  群聊脚本新增可选 `--no-streaming`，不修改设备的安装校验策略。
- 新安装包在写测试配置前先确保私有 `files` 目录存在。
- HyperOS 曾拒绝测试进程从后台启动 Activity。两组用例改为先通过 shell 显式打开自己的隔离 Activity，再由 ActivityScenario 管理。
- 单独新装 `backupverification` 包仍被系统拒绝，因此记忆宿主新增 `--native-host`，复用已经获准安装的隔离 ID。
  记忆测试仍要求普通 Application、内存数据库，且只接受两个明确列出的隔离包名。
- 群聊结果默认按设备序列号分目录，避免覆盖 PJX110 的记录；新增 `--output` 可明确指定证据根目录。

这些改动属于验收脚本和 androidTest 宿主适配，没有新增群聊或记忆业务功能。

## 证据与边界

- 群聊：`build/group-chat/b311c10e1a7d/fixture/`，含 instrumentation、请求元数据、合成会话、导出、截图、冷启动日志及通过标记。
- 设备信息：`build/group-chat/b311c10e1a7d/device.json`。
- 记忆：`build/memory-follow-up/b311c10e1a7d/`，含 instrumentation、宿主 SHA256、合成请求、卡片/时间线/明暗星图截图及通过标记。
- IME 审计 A/A' 命中 0，15 项审计自测通过；脚本语法与 `git diff --check` 通过。

本轮未验证真实接口、跨提供商组合、熄屏调度准点性、TalkBack、长时间性能或中文拼音候选逐字输入。
输入与手势通过 Android/Compose 自动化注入，不能替代上述专项验收。
验收结束后重建普通 Debug APK，恢复不含测试 instrumentation 的产物；普通 Debug 包未安装到本机。

## 复现

```powershell
python scripts/verification/build_group_chat_host.py
python scripts/verification/run_group_chat_device.py --serial b311c10e1a7d --fixture --no-streaming
adb -s b311c10e1a7d shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s b311c10e1a7d shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupChatDeviceAcceptanceTest#verifyColdRestartAndMemberOrder -e mode fixture app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner

python scripts/verification/build_memory_follow_up_host.py --native-host
adb -s b311c10e1a7d install --no-streaming -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s b311c10e1a7d shell am instrument -w -r -e class app.androidrik.rikkahub.data.ai.MemoryFollowUpAcceptanceTest app.androidrik.rikkahub.nativeverification.debug/app.androidrik.rikkahub.data.repository.MemoryIsolationTestRunner
```

安装前核对每次构建的 application ID 与 runner；记忆宿主会替换隔离应用中的群聊宿主，冷启动用例应先运行。
完成后无 init script 执行普通 `:app:assembleDebug`，不要分发隔离验收 APK。
