# G05 公开群记忆与 G06 内置工具验收

日期：2026-12-03。实施前基线：`aad9152e33`。实现提交：`634eb953b4`。
设计、权限和兼容策略见 [实施记录](../completed/design-group-chat-g05-g06.md)。

## 环境与接口边界

- 实体机 PJX110 / Android 15 / API 35，ADB `6c841f95`，本轮重新检查连接状态。
- 隔离包 `app.androidrik.rikkahub.nativeverification.debug`，核对 APK metadata 后安装；未读取日常应用的数据库或提供商密钥。
- 真实 Application、Koin、Room、ChatService、RouteActivity 和 Compose 页面。模型 HTTP/SSE 与 SearXNG HTTP 由设备内 loopback fixture 提供；甲使用流式分段工具参数，乙使用非流式响应。
- 搜索经过真实内置适配器，但请求目标是受控本地服务；本轮没有外部模型或线上搜索请求，不替代 [V01 真实提供商验收](companion-v01-v05-device-acceptance-2026-12-01.md)。
- 备份恢复和 LAN 使用真实生产路径；LAN 为同一实体机内两个隔离 peer，不是两台手机联网专项。

## 自动化与设备结果

| 项目 | 结果 |
| --- | --- |
| JVM | 群聊、记忆、工具、提示词、压缩、队列和归档相关 1281 项通过，0 失败、错误或跳过 |
| 表单与输入审计 | 公开范围披露、群与成员独立授权、人工新增与公开来源面板可操作；IME 审计 A=0、A'=0，无新增豁免，15 项审计自测通过 |
| 精确工具范围 | 甲只发送 `group_memory`、`get_time_info`、`search_web`；乙没有甲的时间/搜索权限；无私聊历史、任务、MCP、技能、工作区等 schema |
| 私聊隔离 | 群请求不含私聊/全局记忆 canary，私聊/全局库前后不变；群记忆不进入系统/developer 消息；跨群传入精确记录 ID 和 `store_id=global` 仍无法读取 |
| 真实时间路径 | 时间适配器实际执行，返回包含 `timestamp_ms` |
| 写入来源 | 用户来源可批准写入；等待期间同一消息 ID 的正文被修改，旧提取不能写入；JVM 额外覆盖 400 字摘录之外的正文修改及不完整流式参数 |
| 审批与成员归属 | 等待甲审批时改选乙并给甲改名，仍由甲及原名称快照继续；完成后乙读取新公开记忆，乙请求不含甲的工具消息 |
| 保序与拒绝 | 两个流式写调用批量批准后依次提交；拒绝写入后仅当前成员结束，不启动下一成员 |
| 撤权与停止 | 等待中撤销写权限不改变群记忆；停止后迟到批准不写入；搜索 IO 执行中停止，不启动乙 |
| 越权调用 | 乙主动返回甲才有的搜索工具调用，执行器拒绝，搜索服务未收到请求 |
| 管理与版本 | 删除后历史恢复、版本冲突、过期群名单保存不覆盖新记忆、归档导入工具许可重置均通过 |
| 冷进程 | force-stop 后记录、来源、变化历史、成员权限和完整消息树与保存快照相等；真实记忆面板可打开 |
| 归档/备份/LAN | 群公开记忆及来源随 JSON/ZIP 归档、隔离备份恢复和双 peer LAN 往返；归档新消息 ID 的来源重映射通过；导出 PNG 三位成员和模型名可见 |
| 通知归属 | 生成事件的 senderName 包含群名与实际成员（含改名后名称）；没有验收系统通知栏的实际显示 |
| 用量流水 | 从停止后的隔离 Room 数据库读取 `usage_record`，按主群及 fixture provider 筛选，与捕获请求逐成员一致，见下表 |
| 既有功能回归 | G02 群内生成参数与 G04 子集/发言顺序整组实体机用例通过 |
| 正常交付包 | 普通 arm64 Debug 构建成功，应用 ID 为 `app.androidrik.rikkahub.debug`，无测试 instrumentation；更新安装后冷启 1.338 秒，RouteActivity 处于前台，设备 APK 哈希与主机产物一致 |

主用例捕获 23 个受控模型请求（其中 2 个属于第二个群的跨群读取检查）：

| 主群成员 | 请求数 | prompt tokens | completion tokens |
| --- | ---: | ---: | ---: |
| 甲 | 16 | 320 | 128 |
| 乙 | 5 | 100 | 40 |

这些 token 数是 fixture 返回并由真实流水记录的计数，不代表线上费用。
主用例耗时 15.813 秒，独立冷启 6.886 秒，归档/备份/LAN 13.569 秒，G02/G04 回归 23.875 秒。
已查看权限披露、公开记忆列表、冷启列表及实际导出 PNG 截图。

## 复现与证据

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_chat_g05_g06_host.py
# 安装前核对 output-metadata.json 的 applicationId 和 arm64 输出文件。
adb -s 6c841f95 install -r -t app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupMemoryToolsDeviceTest#verifyPublicMemoryScopedToolsApprovalRevocationAndCancellation app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupMemoryToolsDeviceTest#coldRestartPreservesPublicMemorySourcesAuditAndPermissions app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.CompanionNextStepsVerificationTest#verifyV02GroupPngArchiveBackupAndLanSync app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupChatSelectionDeviceTest#generationParametersAndCustomRecipientsRemainScopedAndFrozen app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :app:testDebugUnitTest --tests '*Group*Test' --tests '*ChatToolFactoryTest' --tests '*MessageQueue*Test' --tests '*ConversationImportRemapTest' --tests '*Compress*Test' --tests '*Memory*Test' --tests '*Tool*Test' --tests '*Prompt*Test' --offline --max-workers=2 --console=plain
.\gradlew.bat :app:assembleDebug --offline --max-workers=2 --console=plain
```

证据根目录 `build/group-chat-g05-g06/`：`unit-final.log`、`jvm-summary.json`、`native-build.log`、`device-main.log`、`device-cold.log`、`device-backup-lan.log`、`g02-g04-regression.log`、`usage-by-member.json`、输入审计日志，以及 `device/group-g05-g06/` 的请求、来源/权限快照、变化记录和截图。`device/v02/` 保存实际归档导出证据；隔离数据库副本仅用于本次归属核对。

普通交付产物：`build/group-chat-g05-g06/Neomix-group-g05-g06-debug.apk`。构建日志 `debug-build.log`，装机证据 `normal-install.json`。SHA-256：
`378788e3b13d368b599f884d7c8770b30ae717234e6612d9738d4d9d73d01dd8`。
测试宿主只用于隔离验收，已 force-stop；普通构建未引用宿主 init script。

## 尚未覆盖

- 没有新增线上模型/搜索服务、Google/Anthropic 原生协议、Release/R8、其他 ROM、人工 TalkBack、8 人长会话或群记忆容量长时间压力专项。
- 冷启验证配置与历史持久化；待批准调用的跨进程来源绑定另由序列化单测覆盖，没有在设备进程被杀后批准工具的专项。不恢复剩余轮转计划。
- 不含后台自动记忆提取、MCP/技能/群工作区或 G07 主持模式。
- 同版本往返已测；未知字段经旧客户端保存再导出的兼容性不作保证。
