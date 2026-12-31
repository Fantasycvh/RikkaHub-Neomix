# G06 隔离群 Shell 验收

日期：2026-12-03；基线：`8bc13462da`。实现与使用边界见 [隔离群 Shell](../completed/design-group-chat-g06-shell.md)。

## 设备与范围

- 实体机 PJX110，Android 15/API 35，序列号 `6c841f95`。
- 专用验收包：`app.androidrik.rikkahub.nativeverification.debug`。测试配置只写入该包；正常 Debug 数据未清除。
- Shell 使用设备真实 `/system/bin/sh`，隔离 UID 实测例如 `99053`，SELinux 域为 `isolated_app`。群聊模型接口使用设备 loopback fixture，经过实际 ChatService、审批、工具装配及文件持久化；未宣称线上模型或第三方接口验收。
- 验收产物：`build/group-chat-g06-shell/`；设备证据导出于 `evidence/group-g06-shell/`。APK、日志和运行时文件留在忽略目录。

## JVM 与构建

最终普通 Debug 构建成功；57 个相关套件共 **512 项**，0 失败、0 错误、0 跳过。

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests '*Group*Test' --tests '*Skill*Test' --tests '*Mcp*Test' --tests '*InterruptSemanticsTest' --tests '*WorkspaceBackup*Test' --tests '*ChatToolFactoryTest' --tests '*MessageQueue*Test' --tests '*ConversationImportRemapTest' --tests '*Compress*Test' :app:assembleDebug --offline --max-workers=2 --console=plain
```

新增逻辑用例覆盖：Shell 单独许可不产生文件工具、双层权限及入队上限、导入清权、归属快照拒绝跨群/跨成员、标准输入和版本写回、并发文件变化、运行中撤权取消、失败/超时/截断/非法 UTF-8 不落盘。原文件工具的精确编辑继续只要求 READ+WRITE，不因新增 SHELL 而提升要求。

本次曾额外启动全量 `:app:testDebugUnitTest`，观察到 3 项基线源码接线断言失败后主动停止，未将全量测试报告为通过：

| 套件 / 用例 | 已核对的 HEAD 基线条件 |
| --- | --- |
| RuleReminderWiringTest / session engine is reset wherever the guard family is reset | ChatService 已存在 thinkingGuard/toolLoopGuard/ruleEngine 的直接 reset，违反断言 |
| RuleReminderWiringTest / settings page exposes the switch and the levels | 设置页已有代码不包含断言要求的 `settings.copy(ruleReminderSensitivity = level.name)` |
| ThinkingDegenerationWiringTest / chat path mounts the guard on the session and resets it at turn boundaries | ChatService 已存在直接 `thinkingGuard.reset()`，违反断言 |

上述条件在当前 HEAD 与本批工作区一致，本批不修改相应行为或断言。全量中止日志：`unit-final.log`；最终相关回归日志：`final-build-unit.log`，统计：`unit-summary.json`。

IME 宿主审计 A=0、A'=0，无新增豁免；15 项审计脚本自测通过。C=40 等存量启发式告警未增加。

## 真机验收

使用 `scripts/verification/build_group_chat_g06_shell_host.py` 构建同包测试宿主，按下表顺序指定方法运行。冷启动方法依赖前序生成的验收数据。

| 方法 | 耗时 | 结果 |
| --- | ---: | --- |
| GroupShellDeviceTest#isolatedSystemShellPipesLimitsPrivateDenialTimeoutAndCleanup | 17.013 s | 通过：真实 sh、管道与循环；应用私有文件和 `/proc/<主应用 PID>/root` 绕读拒绝；网络 socket 拒绝；后台子进程被清理；超时；64 KiB 输出截断；非法 UTF-8；取消后进程消失；另一个执行实例不受影响；服务被命令杀死后回收；数据段限额生效 |
| GroupShellDeviceTest#groupShellUiApprovalOwnerFilesCasRevocationAndStop | 11.850 s | 通过：页面群/成员 Shell 授权；批准前无文件；切换 UI 发言者后仍归原成员；真实 stdin/stdout 写回；其他成员不收到工具内容；版本冲突保留人工内容；待审批与运行中撤权；运行中停止均不写回 |
| GroupShellDeviceTest#coldRestartRetainsShellPermissionAndCommittedFiles | 0.443 s | force-stop 后通过：群与成员 SHELL 权限、已提交文件保留，停止/撤权的输出不存在 |
| GroupWorkspaceDeviceTest#independentGroupFilesUiApprovalCasIsolationExportAndDeletion | 11.840 s | 通过：文件页面、审批、读写分权、版本冲突、跨群/私聊/符号链接隔离、ZIP 导出、导入空空间、删除撤销及清理回归 |
| GroupSkillDeviceTest#groupSkillPermissionsReferencesUpdatesAndPrivateIsolation | 8.346 s | 通过：群技能页面、双层授权、包版本变化、撤权、成员/私聊隔离和导入清权回归 |

最后系统进程表未发现群 Shell 服务、取消或异常验收标记残留。临时 `/data/local/tmp/rikka-group-shell-probe` 已清理。

## 原型发现与修正

- Landlock 版本 syscall 返回 `ENOSYS`，未采用。
- 给隔离 UID 传应用目录描述符失败，未开放群目录挂载；文件仅经标准输入/输出通道。
- `bindIsolatedService` 实例名不接受 UUID 连字符，改为字母数字与下划线。
- Android mksh 的进程数选项为 `ulimit -p`，不能使用 Bash 的 `-u`。
- 小额 `RLIMIT_AS` 会阻断 Bionic CFI 阴影映射并导致系统命令在链接时退出；改用 256 MiB 数据段限额，真实系统命令和限额读取均通过。

## 普通安装包与限制

恢复普通 Debug 构建，核对包名 `app.androidrik.rikkahub.debug`、arm64-v8a，未包含测试 instrumentation。安装成功并冷启动 RouteActivity，耗时 **1.362 s**，已确认前台 Activity。

- APK：`build/group-chat-g06-shell/Neomix-group-shell-debug.apk`
- SHA-256：`ff872233085bd70b7a13f210477020ae3277d7d7cd858304f23488e05caa2b66`

未覆盖 Android 10–14、其他 OEM、Release/R8、其他 ABI 与多用户实体机。本批提供系统 Shell 的文本流能力；完整 Linux 文件系统、Python/包管理、联网、交互终端、持久后台任务和文件跨设备同步仍未实现。本轮未重跑原有真实数据库备份/LAN 设备矩阵，不将已有文件批次的验收改称本轮 Shell 验收。
