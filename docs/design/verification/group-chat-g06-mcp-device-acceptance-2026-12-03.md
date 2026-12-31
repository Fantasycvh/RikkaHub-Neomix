# G06 MCP 逐工具授权验收

日期：2026-12-03。实施基线：`634eb953b4`、`0f076f074f`。实现提交：`ad0e4c8c0c`。
语义与边界见 [实施记录](../completed/design-group-chat-g06-mcp.md)。

## 环境与覆盖

- PJX110 / Android 15 / API 35，ADB `6c841f95`，本轮重新确认连接。
- 安装前核对隔离 ID `app.androidrik.rikkahub.nativeverification.debug`；真实 Application、Room、Koin、ChatService 和 Compose 页面。
- 模型和 MCP 服务均在设备 loopback 运行，未读取日常包配置或密钥，未调用互联网模型或第三方 MCP。模型为非流式 fixture；原 G05/G06 回归另覆盖流式工具参数。
- MCP 使用生产 SDK 的 Streamable HTTP 客户端、真实连接管理、`initialize`、`notifications/initialized`、`tools/list`、`tools/call` 与内容转换，未以 mock 替换 MCP 传输。
- 配置两个显示名与工具名相同的 MCP 服务；助手私聊仅授权另一个服务，群只选择公开服务的具体工具，验证不会继承当前所选助手的私聊 MCP 许可。

## 结果

| 检查 | 结果 |
| --- | --- |
| 权限 UI | 从群工具面板保存并进入 MCP 授权；群开关与甲成员授权分别选择、保存；乙默认无权；查看实际权限披露截图 |
| 工具装配 | 模型只收到公开服务的一个指纹别名；没有私聊服务、群记忆、搜索、工作区等未授权 schema；服务端设置“无需审批”仍逐次等待用户批准 |
| 归属与隔离 | 等甲审批时改选乙并给甲改名，批准仍由甲继续，再派发乙；乙请求没有甲的 MCP 结果且没有 MCP schema |
| 批量与顺序 | 两个调用批准后，服务端实际按 `batch-0`、`batch-1` 收到，未并行派发 |
| 撤权 | 等待时撤销群许可，批准旧调用不产生 MCP 请求 |
| 定义变化 | 同步修改后的工具描述并重新授权新定义，旧待审批调用仍不执行；函数别名随定义变化，不能借新许可执行旧调用 |
| 拒绝与越权 | 拒绝后不派发乙；乙主动返回甲才有的工具调用时，被执行器拒绝，MCP 服务未收到调用 |
| 执行中停止 | 已收到远程请求后停止，后续成员不启动；实测取消卡片说明操作可能已开始，模型结果提示不得假定回滚或自动重试；未批准的调用仍按未执行收尾 |
| 导入 | 新会话导入清空群及成员 MCP 许可；即使再授相同工具，原群待审批调用的绑定也拒绝在新群执行 |
| 冷进程批准 | force-stop 后重建同地址本地服务并恢复隔离设置；从 Room 加载原待审批工具，批准仅执行原成员，未重建已丢失的剩余成员队列 |
| G05/G06 回归 | 群记忆来源/审批/批量/撤权/停止/私聊隔离及内置时间和搜索真机主用例通过，15.641 秒 |
| 持久化往返 | 在既有 V02 实体机用例中加入群和成员 MCP 许可；同身份备份恢复及双 peer LAN 保留配置，新会话归档导入清空许可，13.838 秒 |
| 输入审计 | A=0、A'=0，无新增豁免；15 项脚本自测通过 |
| 最终 JVM | 400 项群聊、MCP、压缩、队列、工具工厂、归档及打断语义测试通过，0 失败、错误或跳过 |
| 正常装机 | 普通 arm64 Debug 构建通过，正常应用 ID、无测试 instrumentation；更新安装后冷启 1.387 秒，RouteActivity 在前台，设备 APK 哈希与交付产物一致 |

最终 MCP 主用例捕获 13 次模型请求；真实 MCP 协议包括 2 次初始化、2 次初始化通知、4 次列表及 4 次调用。4 次调用分别为批准、两个批量调用及停止中的调用，全部目标为 `/mcp/public`，没有 `/mcp/private` 请求。冷启批准另有 1 次真实 MCP 调用。取消提示补强后最终主用例耗时 11.289 秒，冷启批准 1.621 秒，均通过。

最终 400 项 JVM 测试通过。新增单测验证授权指纹、双层许可、排队上限、实时撤权、连接刷新后再次鉴权、取消与持久化归属；回归还包含 MCP 取消提示和原有打断语义测试。

## 复现与证据

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_chat_g06_mcp_host.py
# 核对 APK metadata 的隔离 applicationId，再安装 arm64 产物。
adb -s 6c841f95 install -r -t app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupMcpDeviceTest#verifyMcpUiApprovalScopeDefinitionChangesAndCancellation app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupMcpDeviceTest#coldRestartApprovesOnlyThePersistedMcpSpeaker app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :app:testDebugUnitTest --tests '*Group*Test' --tests '*Mcp*Test' --tests '*InterruptSemanticsTest' --tests '*ChatToolFactoryTest' --tests '*MessageQueue*Test' --tests '*ConversationImportRemapTest' --tests '*Compress*Test' :app:assembleDebug --offline --max-workers=2 --console=plain
```

主机证据根目录为 `build/group-chat-g06-mcp/`。`device/group-g06-mcp/` 包含 `requests.json`、`protocol.json`、`calls.json`、`cold-calls.json`、持久化快照、通过标记与授权面板截图。`device/group-g05-g06/` 和 `device/v02/` 保存回归证据。最终日志为 `native-build-final.log`、`device-main-final.log`、`device-cold-final.log`、`group-memory-regression.log`、`archive-backup-lan.log` 和 `final-build-unit.log`；JVM 汇总及输入审计也位于根目录。

正常交付包 `Neomix-group-g06-mcp-debug.apk`，装机证据 `normal-install.json`，SHA-256：
`7b9c50d001a13148a2bc2a7427332d49a7980c35e7a5cde62a2d363806c28078`。
隔离验收包已 force-stop；正常构建没有引用测试宿主 init script。

## 边界

未验收线上 OAuth 刷新、mTLS、SSE 传输、第三方真实写操作、图片返回、Release/R8、其他设备/ROM、人工 TalkBack 或 64 工具大 schema 压力。OAuth 刷新后鉴权通过执行回调单测覆盖，不等于线上登录专项。

备份与 LAN 使用真实生产路径，但 LAN 是同一实体机内两个隔离 peer；不扩展为两台手机验收。MCP 客户端与账号复用现有设置，没有新增群专属远程账号、远程事务、跨群写锁或服务端回滚能力。技能、群工作区及 G07 总讨论预算继续待做。
