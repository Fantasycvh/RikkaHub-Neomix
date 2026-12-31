# G06 隔离群 Shell

日期：2026-12-03。基线：独立群文件空间 `8bc13462da`。本批增加真实 Android 系统 Shell，采用独立 UID 与标准输入/输出文件通道。

## 执行范围

`group_shell(command, stdin_path?, stdout_path?, expected_sha256?, timeout_seconds?)` 执行 `/system/bin/sh`，支持管道、循环和设备 `/system/bin` 中的 Toybox 工具。工作目录为 `/`，环境仅含固定 PATH/HOME/TMPDIR/LANG。不加载私聊 Rootfs、全局环境、工作区挂载、SSH 配置或助手凭据。每次调用都新建隔离服务实例，不保留后台任务或交互终端。

群文件不作为目录交给 Shell。`stdin_path` 指定的本群 UTF-8 文本由主进程经授权读取后送入标准输入；`stdout_path` 由主进程在命令成功、输出完整且 UTF-8 有效时写入。模型应使用 `cat | sort | uniq` 等流式命令，不能假定可以 `cd /workspace`、创建临时文件、使用 Python/Bash 或安装软件包。

现有 PRoot 与应用使用同一 UID，并挂载应用共享目录，删减可见挂载不足以构成应用数据隔离。因此本批不复用私聊 Shell。真机内核 Landlock ABI 探测返回 ENOSYS；隔离服务的目录描述符传递原型也未成功，采用经过设备验证的文本通道。

## 授权与提交

`GroupWorkspacePermission.SHELL` 是独立许可；群与实际发言成员取交集，并受工作区总开关限制，默认关闭。队列冻结上限、实时许可取交集；历史 READ/WRITE 不自动变成 SHELL。读取输入另需 READ，保存输出另需 WRITE。所有 Shell 调用逐次审批，工具归属快照持久化，切换 UI 发言者不改变原调用成员。归档导入新群时三种许可一并清空。

启动前检查命令长度、输入/输出路径、输出版本、群存在及授权。运行期间每 250 ms 检查群、成员和所需许可；撤权或删除导致取消。返回及文件提交前再次检查授权。已有输出必须匹配 SHA-256；新建不得覆盖现有文件。命令结束后的写回仍走群文件锁、容量检查与原子替换，拒绝外部并发修改。停止与最终文件提交可能交错，工具恢复保守提示刷新确认，不自动重放命令。

非零退出、超时、输出截断、非法 UTF-8 或服务异常均不保存输出。stdout/stderr 返回实际发言成员的工具记录，其余成员仅接收该成员的公开正文。

## Android 边界与回收

要求 Android 10/API 29+，调用 `bindIsolatedService`，每条命令使用唯一实例名；服务 `exported=false`、`isolatedProcess=true`。应用初始化对隔离 UID 跳过 Koin/数据库等启动；UID 判断按 Android 多用户 appId 取模。旧系统执行失败，不降级为应用 UID。

输入最多 256 KiB、命令最多 8192 字节；默认 15 秒、最多 60 秒。stdout 最多 64 KiB，stderr 最多 16 KiB；超限后继续排空但不保存。子 Shell 降低 CPU（10 秒）、文件大小（256 blocks）、描述符（64）、进程数量（64，Android mksh 的 `ulimit -p`）和数据段（256 MiB）限制；服务自身不改 ART 的限制。不能对系统二进制使用小额虚拟地址限额，Android CFI 需要大段 PROT_NONE 阴影映射；改用数据段限额，见 [Bionic CFI 映射](https://android.googlesource.com/platform/bionic/+/master/linker/linker_cfi.cpp)。命令退出、超时、停止、解绑或调用方死亡时清理此隔离 UID 下的子进程，包括脱离父进程的后台子孙。所有负 PID 信号发送前验证服务 appId 为 99000–99999，禁止在普通应用 UID 使用。Linux 的 `kill(-1, ...)` 受发送者凭据限制，且排除调用进程本身，见 [kill(2)](https://man7.org/linux/man-pages/man2/kill.2.html)。

机制依据：[Android service isolatedProcess](https://developer.android.com/guide/topics/manifest/service-element#isolated)、[Context.bindIsolatedService](https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,%20int,%20java.lang.String,%20java.util.concurrent.Executor,%20android.content.ServiceConnection))。系统自身的隔离策略可能随设备变化；无法执行时返回失败，不扩大权限。

## 验收与后续

验收脚本：`scripts/verification/build_group_chat_g06_shell_host.py`；设备测试：`GroupShellDeviceTest`；逻辑回归：`GroupShellToolsTest`。设备、结果和未覆盖范围见 [真机验收记录](../verification/group-chat-g06-shell-device-acceptance-2026-12-03.md)。

完整 Linux 文件系统、Python/包管理、网络授权、交互终端、持久后台任务以及跨设备文件同步仍属后续阶段。扩展应使用可独立验证的运行环境与权限模型，不能通过回退到同 UID PRoot 绕过本批隔离。

2026-12-03 后续已完成 [手机本地 Linux/Python 与受控联网原型验证](design-group-chat-g06-local-linux-prototype.md)。这是独立验收原型，尚未接入正式群聊；系统 `group_shell` 仍保持本文件定义的执行范围。
