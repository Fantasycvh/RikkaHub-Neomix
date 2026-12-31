# G06 镜像安装与群 Linux 工具验收

日期：2026-12-04。基线为 `692b9b7df5`，镜像与运行器提交 `6be4fb6ce9`，群工具、UI 与验收材料在紧随的提交中。实现与后续范围见 [设计](../completed/design-group-chat-g06-linux.md)。本批不推送或发布镜像。

## 实现与产物

- 受信清单、平面 ZIP 校验、临时目录激活、损坏重装、版本租约、删除保护与 no-backup 安装目录。
- Linux 6.12.120 / Alpine 3.22.8 x86 / Python 3.12.16，固定来源与哈希，随包保存来源记录、内核配置及许可证。
- 独立 JavaScriptSandbox 执行器、一次性客体、结构化协议、输出上限、超时和实际关闭沙箱的取消路径。
- 群工作区的镜像管理入口、安装/损坏状态、版本选择、来源说明及群/成员独立 LINUX 权限。
- `group_linux` 逐次审批、入队版本冻结、归属绑定、实时撤权、授权文件交换、输出 CAS 与 G07 活跃时长限制。
- 撤权或工具不可用时提交终止回执，整批停止；同批未执行的 Auto、Approved、Pending 均结束，不遗留待审批项。

本地镜像：`build/group-linux-image/alpine-3.22.8-linux-6.12.120-python-3.12.16-v1.rklinux.zip`，26,167,727 字节。

- ZIP SHA-256：`f601429a97faef3f258109910613015ef729606463b3ca2c98d9b1b6665a60c9`。
- 清单/安装指纹：`ffe0e8feca8b044d93c0bef0777c8e994164afe3cb025eda87623421e0c95d49`。
- 以上两者用途不同：导入按应用内固定的清单指纹及逐文件哈希验证，ZIP 哈希供本地产物核对。
- 构建脚本重复执行通过现有目录校验；自有源文件按 LF 规范化。验证环境 Python 3.14.4 / zlib-ng 1.3.1，不宣称不同压缩库的输出逐字节一致。

## JVM 与静态检查

最终 `:app:testDebugUnitTest` 筛选 `*Group*Test`、`*GenerationToolLoopTest`、`*ChatToolFactoryTest`、`*InterruptSemanticsTest`：191 测试，0 失败、0 错误、0 跳过。

重点覆盖未知/不完整/超限/损坏镜像、失败导入保留旧安装、取消清理、版本租约、LINUX 与 SHELL 隔离、缺少版本不挂载工具、批准前及运行中撤权、归属/版本不匹配、失败输出不提交、CAS 冲突和不可用工具整批终止。已有群工具及系统 Shell JVM 用例包含在筛选中。

`node --check` 通过。IME 审计 A=0、A'=0；现有 B/C/E/G 告警保留，审计脚本自身 15 测试通过；未新增 TextField 或豁免。`git diff --check` 通过。

## 实体机与真实执行范围

设备 PJX110，Android 15 / API 35，arm64，ADB 序列号 `6c841f95`，WebView `com.google.android.webview 130.0.6723.58`。安装前核对包名为 `app.androidrik.rikkahub.nativeverification.debug`；未覆盖正常应用或操作其数据。

使用 `scripts/verification/build_group_linux_integration_host.py` 构建真实 Application/DI/数据库/群工具宿主。镜像通过生产安装器导入，Linux/Python 通过生产运行器执行；群聊天模型侧是设备本地 HTTP fixture（`127.0.0.1`），不使用付费或第三方聊天模型接口。fixture 只负责返回工具请求，Python 计算和文件结果来自实际客体。

| 场景 | 结果与边界 |
| --- | --- |
| 安装器符号链接映射 | 通过，0.855 秒：拒绝根链接，损坏资源/版本链接显示 CORRUPT，重新导入不删除外部测试目标；使用隔离缓存目录 |
| 镜像入口与真实群链路 | 最终复测通过，100.625 秒：截断包拒绝、生产安装、UI 选择版本、UI 群及成员双重授权；乙成员无 Linux 授权；拒绝审批、撤权后审批均无文件提交 |
| Python 与文件交换 | 通过：真实 `python3` 导入 JSON/SSL/SQLite，中文 stdin/stdout，计算结果 42；成功按版本提交；另一群私有 canary 未改变；人工 CAS 修改保留 |
| 活跃撤权与 G07 | 通过：运行中镜像不可删除；撤权在 10 秒测试界限内完成、租约释放、无输出文件；15 秒讨论活跃预算终止客体 |
| 输出/客体/取消 | 通过，77.700 秒：新客体无上次标记文件；64 KiB stdout 截断、无效 UTF-8、30 秒客体命令超时；第二次执行取消在 5 秒界限内完成，租约归零 |
| force-stop 冷启动 | 通过，0.529 秒：同一镜像指纹、双层授权及 `MANUAL_WINS` 群文件保留；无自动讨论或命令续跑；读取文件前按生产页面路径在 Main 加载会话 |

原型的旧 6.8.12 内核冷启动数据不作为本镜像的性能结果。本次记录的是整体仪器耗时及取消断言，没有建立新内核冷启动分布，也未独立计时所有每次命令的启动阶段。

SAF 导入入口已接入 `OpenDocument`；本机自动化调用生产安装 API，再验证管理页和权限交互，未自动化系统文件选择器的完整选文件往返。安装器字节校验由 JVM 与实体机覆盖。

## 构建及证据

普通 `:app:assembleDebug :app:assembleRelease` 在移除隔离构建参数后通过（4m08s），R8 校验 594 required classes 通过。核对包名分别为 `app.androidrik.rikkahub.debug` / `app.androidrik.rikkahub`。普通 APK 的群 Linux 资产仅为 `assets/group-linux/catalog.json` 和 `runner.js`，无镜像 ZIP、`linux-test`、探针资产、instrumentation 或验收测试类。正式执行器依赖是生产功能的一部分，不再使用旧候选批次“无 JavaScriptSandbox”作为检查条件。未把普通包安装到正常用户配置，Release 未另做装机运行验收。

最终 arm64 APK SHA-256：

- 隔离宿主：`84669492cc24426a5f2ae423a9508132fa04d7835fe8bb80a26c48b356bd4503`。
- 普通 Debug：`dd02780ceba084543c7ba9f318955858b194babb29f9e86f1cc7ebd18f496800`。
- 普通 Release：`7a9c90df00a15422e5e9de43821c650f8cdd672769483b85c78ce68cc2e0e562`。

本地产物和日志不提交入库：

- `build/group-linux-image/final-group-tests.log`、`ime-audit.log`、`ime-audit-tests.log`、`ordinary-final-build.log`、`r8-final.log`、`debug-audit.json`、`release-audit.json`。
- `build/group-linux-integration/host-build.log`、`device-installer.log`、`device-group-final.log`、`device-runtime.log`、`device-restart.log`。
- `build/group-linux-integration/native-host.apk`，以及 `evidence/` 的通过标记、合成请求及撤权回执。

最终已 force-stop 隔离包，恢复并读回设备原先的 stay-awake 值 0。正常用户应用未清数据、未替换安装。离线镜像、宿主 APK 和日志只保留在本地，没有外部发布或推送。

## 未覆盖与后续

正式 NETWORK、真实 HTTPS/撤网、持久磁盘、通用联网包管理、多文件交换、跨设备同步与后台常驻均未实现。本批没有网络桥，SSL 导入不代表 HTTPS 通过。未验证宿主总 RSS 硬限、系统资源耗尽、应用后台长驻、其他设备/ABI/WebView 或镜像公开分发渠道。冷启动镜像和权限保留不等于备份恢复全部已验收；镜像不随备份，应重新安装相同指纹。
