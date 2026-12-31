# 群技能与独立文件工作区分批验收

日期：2026-12-03。第一批技能实现提交 `ddec4bb72a`；第二批以此为基线。
设计见 [群技能](../completed/design-group-chat-g06-skills.md) 和 [独立文件工作区](../completed/design-group-chat-g06-workspace.md)。

## 环境与结果

实体机 PJX110 / Android 15 / API 35，ADB `6c841f95`；隔离包 `app.androidrik.rikkahub.nativeverification.debug`。安装前核对 applicationId，使用真实 Application、Koin、Room、ChatService、Compose 页面和文件系统。模型请求由设备 loopback fixture 提供，不读取日常包密钥或调用线上模型。

| 批次/检查 | 结果 |
| --- | --- |
| 第一批 JVM | 485 项通过，0 失败/错误/跳过；含只读包指纹、参考文件变化、不可变快照、容量、路径与隐藏文件、实时撤权、导入及注解隔离 |
| 第一批技能真机 | 9.854 秒通过；实际授权页、真实参考文件读取、甲可读/乙无工具且不见甲结果、私聊技能隔离、响应期间撤权和修改内容后失败、真实符号链接拒绝、导入清空许可 |
| 第一批 MCP 回归 | 11.966 秒通过；既有逐工具审批、定义变化、归属、取消与导入绑定 |
| 第二批最终 JVM | 507 项通过，0 失败/错误/跳过；包含前批回归、文件隔离、CAS、跨 Store 实例串行、最终鉴权后版本复核、取消提示及备份 ZIP |
| 文件页面与模型工具 | 15.428 秒通过；真实页面授权、文本新建；模型 schema 仅有 `group_workspace`；批准前无文件，改选乙后批准仍执行甲的写入；乙没有工具且不接收甲的文件结果 |
| 版本/权限/停止 | 等待审批期间人工更新文件，旧编辑未覆盖 `MANUAL_WINS`；撤销写权和停止后迟到批准均未生成目标文件；乙越权调用被拒绝 |
| 文件隔离 | 两个群目录互不引用；助手绑定了真实私聊工作区，私聊 canary 前后不变且不进入任何群请求；实际 OS 符号链接访问被拒绝 |
| ZIP 与导入 | 实际服务导出 ZIP，仅含本群两个文件并逐项校验内容；新群导入关闭 AI 文件权限且目录为空；未自动点击系统 SAF 文档选择器 |
| 删除/撤销 | 可撤销删除保留文件；插回会话后延迟清理不删除文件；实际删除后清理本群目录，原群和私聊工作区保持不变 |
| 冷进程 | force-stop 后独立用例通过（0.520 秒）；群权限及文件内容保留。该用例验证持久文件与配置，不是冷启批准新写操作 |
| 备份/恢复及 LAN | 13.901 秒通过；真实隔离备份使用 DATABASE + WORKSPACE_FILES，恢复后精确读取群文件 canary，并核对记忆/MCP/技能/文件授权配置；新会话归档重置授权。LAN 为同机双 peer，仅验证群配置/消息同步，不声称文件已同步或双手机专项 |
| 最终技能/MCP 回归 | 技能 9.244 秒、MCP 11.857 秒通过 |
| IME 审计 | A=0、A'=0，无新增豁免，15 项审计脚本自测通过；编辑器是稳定滚动容器内的本地 TextFieldState。非人工中文 IME 逐字/TalkBack 专项 |
| 普通构建装机 | 正常 arm64 Debug 构建通过，应用 ID `app.androidrik.rikkahub.debug`、无测试 instrumentation；更新安装后冷启 1.374 秒，RouteActivity 前台，设备 APK 哈希与产物一致 |

LAN 夹具原先等待“首位助手到达”就断言全部成员，出现一次过早读取；现改为有界等待全部预期 ID 后断言。生产同步协议未修改。

## 复现与证据

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_chat_g06_skills_host.py
python -B scripts/verification/build_group_chat_g06_workspace_host.py
# 各次安装前核对 output-metadata.json 为隔离 ID，再选择 arm64 APK。
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupWorkspaceDeviceTest#independentGroupFilesUiApprovalCasIsolationExportAndDeletion app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupWorkspaceDeviceTest#coldRestartKeepsGroupFilesAndPermissions app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :app:testDebugUnitTest --tests '*Group*Test' --tests '*Skill*Test' --tests '*Mcp*Test' --tests '*InterruptSemanticsTest' --tests '*WorkspaceBackup*Test' --tests '*ChatToolFactoryTest' --tests '*MessageQueue*Test' --tests '*ConversationImportRemapTest' --tests '*Compress*Test' :app:assembleDebug --offline --max-workers=2 --console=plain
```

第一批主机证据位于 `build/group-chat-g06-skills/`，第二批位于 `build/group-chat-g06-workspace/`：JVM 汇总、构建/设备日志、输入审计、`device/group-g06-workspace/` 的通过标记、配置、模型请求、真实导出 ZIP 及编辑器截图，另有技能和 V02 归档导出回归证据。

正常交付产物：`Neomix-group-skills-workspace-debug.apk`，装机证据 `normal-install.json`。SHA-256：
`f08837826d3db17b53608ef7acdbad81afbe7d88d6f93f3c17ebdfa9bce61dc0`。
隔离包已 force-stop，普通构建没有引用验收宿主。

## 边界

首批独立工作区是文件空间，不含隔离 Shell、终端、SSH、共享挂载、后台任务、任意二进制管理、ZIP 文件导入合并或跨设备文件同步。文件随 WORKSPACE_FILES 类别备份，普通聊天归档不会复制工作区。技能文件的跨设备传输及线上模型、Release/R8、其他 ROM、大字体、人工 TalkBack 和满容量性能未纳入本轮验收。
