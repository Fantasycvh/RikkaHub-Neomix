# 六项审查修复与真机验收（2026-12-05）

基线：`b21e2fe7f1`，对应 `2defc143d1` 至该提交的六项审查问题。本次只修复这些问题，不推送远端。

## 修复行为

| 问题 | 修复后的行为 |
| --- | --- |
| Shell 只读审批绕过 | `command` 只解析前置选项；后续命令的 `-v/-V` 不再被当成查询。`xxd` 等有写入模式的命令保守走审批；`uniq` 区分输入与输出操作数；`rg --pre` 等执行外部程序的参数强制审批。同时覆盖 Git 配置覆盖、输出文件和 tar/sort 外部程序参数。 |
| 拦截规则删除竞态 | Shell 和后台命令在执行时同时检查工具创建时的规则与当前规则。新增规则立即约束尚未执行的调用；删除、停用或放宽规则在工具重建后生效，避免旧调用免审批后被放行。 |
| 弹窗覆盖应用锁 | 锁定时移除业务组合及其 Dialog 窗口，只渲染锁屏。解锁后恢复可保存的页面状态；正在打开的普通弹窗关闭。 |
| 路径脱敏改坏源码 | `workspace_read_file.text`、`workspace_grep.matches[].text` 保留原始文件内容，可用于精确编辑或完整写回；路径等元数据及 Shell 诊断继续脱敏。源码中的路径字面量因此会原样返回。 |
| 轮中引导绕过预处理 | 普通输入、编辑输入与轮中引导共享同一预处理函数；USER 正则应用一次，然后按原有规则将每个文本片段限制为 200,000 字符。附件和引用保持原有语义。 |
| 解码日志泄露凭据 | 只记录设置字段、元素下标和异常类别；不记录异常消息、原始 JSON、类型判别值或 Throwable。 |

## JVM 与静态检查

45 项定向测试通过，覆盖以下八个测试类：

- `ReviewGuardRegressionTest`：5 项新回归，覆盖参数绕过、规则变更、原始源码、USER 正则与长度限制、敏感错误载荷。
- `WorkspaceToolConcurrencyTest`：15 项，包括真实工具的「捕获拒绝规则后删除规则」场景，确认 shell 与后台工具都在启动进程前拒绝；以及实际文件读取、精确编辑、写回和搜索。
- `ShellCommandApprovalTest`、`ShellCommandBlockRulesTest`、`WorkspacePathMaskerTest`。
- `PolymorphicListLenientDecodeTest`、`MidTurnSteeringTest`、`AppLockTest`。

随后强化 `MidTurnSteeringTest` 的下一次模型请求断言：USER 正则转换后的引导内容确实进入后续请求和正式消息节点，3 项复跑通过。

命令（PowerShell，使用本机现有缓存）：

```powershell
$env:GRADLE_USER_HOME='F:\build\gradle-home'
.\gradlew.bat :app:testDebugUnitTest --tests '*ReviewGuardRegressionTest' --tests '*ShellCommandApprovalTest' --tests '*ShellCommandBlockRulesTest' --tests '*WorkspacePathMaskerTest' --tests '*WorkspaceToolConcurrencyTest' --tests '*PolymorphicListLenientDecodeTest' --tests '*MidTurnSteeringTest' --tests '*AppLock*Test' --offline --no-configuration-cache --console=plain --max-workers=2
python -B scripts/audit_ime_trap.py
```

IME 审计退出码 0，A/A' 阻断项均为 0。`git diff --check` 通过。

## 实体机验收

- 设备：PJX110，Android 15，arm64-v8a，ADB 序列号 `6c841f95`。
- 独立包：`app.androidrik.rikkahub.guardverification.debug`，使用真实 `RikkaHubApp`、设置存储与 `RouteActivity`。
- APK SHA-256：`60cb80c5f5a9f63525e3be3ab8fe94378c3502b6148f0d5af989555d095d409d`。
- 已安装并运行：9 项通过；强制停止进程后，持久化锁配置冷启动检查单独复跑 1 项通过。
- 日常正式包与日常 Debug 包安装前后的版本、更新时间一致，未覆盖这两个应用。

真机用例：

1. Material `ModalBottomSheet` 已打开，确认按钮可正常触发；按 HOME 进入后台，再返回，锁屏可见且业务按钮与弹窗节点均不存在。错误 PIN 无法解锁；正确 PIN 解锁后页面保存状态恢复，普通弹窗保持关闭，重新打开后仍可正常操作。
2. 对 Material `AlertDialog` 重复同一流程，结果相同。
3. 将应用锁写入真实设置，启动真实 `RouteActivity`，验证初始锁定、正确 PIN 解锁、后台返回重新锁定。
4. 校验持久化 PIN 与锁配置，并启动真实主页面。随后 `am force-stop`，重新启动 instrumentation，再次确认持久化配置、初始锁定及正确 PIN 解锁。
5. 在 Android 运行时执行上述 5 项逻辑回归。危险命令仅用于分类和审批断言，没有实际执行。

首次设备运行中，测试脚本在正确 PIN 已自动解锁后仍尝试点击「解锁」，导致两项测试失败；已按生产行为修正脚本。最终完整运行与冷启动复跑均通过。

复现构建与运行：

```powershell
python scripts/verification/build_conversation_topology_host.py --suite guards
adb -s 6c841f95 install -r -t app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.security.ReviewGuardDeviceTest,app.androidrik.rikkahub.data.ai.tools.ReviewGuardRegressionTest app.androidrik.rikkahub.guardverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.guardverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.security.ReviewGuardDeviceTest#zPersistedLockSurvivesProcessRestart app.androidrik.rikkahub.guardverification.debug/androidx.test.runner.AndroidJUnitRunner
```

安装前核对 `output-metadata.json` 和 APK badging 中的独立 application ID。脚本也会验证 metadata，不能将日常包当作此验收包安装。

本机原始证据位于 `build/guards-device-host/`：`instrumentation.log`、`cold-restart.log`、`sheet-relocked.png`、`alert-relocked.png`、安装前后应用信息与验收 APK。构建和 JVM 日志分别为 `build/guard-device-build.log`、`build/review-guard-tests.log`、`build/guard-steering-tests.log`。截图已拉取并检查。

## 验证边界

设备 UI 覆盖真实 Material 弹窗、应用锁闸门及真实主页面；工作区读改写与规则竞态还由 JVM 真实工具测试覆盖。未连接真实 SSH 服务器、未调用付费模型、未进行系统凭据解锁或 Release/R8 验收。本次没有扩展为通用 Shell 沙箱证明。
