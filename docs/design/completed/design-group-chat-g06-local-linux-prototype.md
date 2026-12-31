# G06 手机本地 Linux/Python 原型

日期：2026-12-03；基线：系统群 Shell `6e00ebea50`。用户选择“手机本地，先验证隔离运行器”。本批交付可重复构建和真机验收的原型，不将实验镜像或执行器接入正式群聊。

## 选择与边界

PJX110 的本次系统检查未报告 AVF feature，保护虚拟机属性为 0，未发现 `/dev/kvm`。因此先验证软件模拟路线，而不依赖 root、服务器或系统虚拟化权限。[AVF 文档](https://source.android.com/docs/core/virtualization)说明相关接口是可选能力。

采用 [v86](https://github.com/copy/v86) 的 x86→WebAssembly 模拟器，在系统 WebView 中执行真实 i686 Linux 内核、Alpine 用户空间及 Python。客体内存为 256 MiB。它提供客体内核与独立内存文件系统，Android 私有目录、成员私聊 Rootfs 和应用共享挂载不进入客体；不把同 UID 的 PRoot 路径隐藏当作隔离保证。

v86 当前路线只提供 32 位 x86 客体。原型使用项目提供的 6.8.12 Buildroot 内核和固定版本的 Alpine 3.22.8/Python 3.12.16 依赖。镜像包含 Bash；本批主要执行 `/bin/sh` 与 Python，未独立验收所有发行版工具。正式接入前仍需更新内核构建并验证目标架构与包生态。

## 原型实现

- `scripts/verification/group_linux_probe/`：固定来源与哈希、内存 CPIO 组装、本地 HTML/WASM 包装和专用测试宿主构建。27 个下载输入共 32,758,225 字节，运行时资产约 28.2 MB；不将二进制提交入库。
- 锁定 npm v86 0.5.494、BIOS Git 提交、内核及 Alpine 包的准确地址、大小、SHA-256 和许可证标签。准备脚本验证缓存与生成输出；不再次读取移动的 latest/index 数据。
- WebView 禁用文件、Content URI、DOM 存储和数据库访问；仅白名单资产由拦截器返回。CSP 允许本地脚本、WASM 和必要的 Blob 调度 Worker，音频关闭。
- 客体代理使用 JSON 串口消息调用 `/bin/sh -c`，命令的 stdin 为 `/dev/null`，输出仍走串口。避免依赖交互终端的回显、续行和提示符。停止销毁整个模拟器，不依赖命令自愿退出。
- 原生网络适配器只接受有界 WISP TCP 包，默认关闭。控制器启用后仅允许两个固定测试映射：本机 HTTP fixture 和 `example.com:443`。测试在客体中使用 Python 的默认 CA 验证访问真实 HTTPS，并验证撤销会关闭已有连接。协议参考 [v86 网络](https://github.com/copy/v86/blob/master/docs/networking.md)及 [WISP](https://github.com/MercuryWorkshop/wisp-protocol/blob/main/protocol.md)。

测试适配器最多两个连接，单帧 16 KiB、每连接上行 64 KiB、下行 128 KiB。它不接收助手凭据，不复用聊天提供商客户端，不提供一般 DNS、UDP、任意目的地址或通用代理入口。当前没有群 NETWORK 许可配置；启停权仍属于原型测试控制器。

## 验证结论

真机已运行 Linux、Python、JSON 计算、SSL/SQLite 导入、客体文件读写、默认拒网、受控 HTTP 与真实 HTTPS 证书验证、撤网和无限循环停止。仓库中的最终测试另验证新客体不继承旧客体文件，结果及耗时见 [本机原型验收](../verification/group-chat-g06-local-linux-prototype-2026-12-03.md)。

加入 Python 代理后，冷启动和标准库加载存在明显的软件模拟开销。本批据实记录各阶段耗时，不沿用早期裸 Shell 原型的约 10.9 秒启动值。尚未完成 Release、其他设备/ABI、长期后台、硬性宿主内存限额或生产隔离审计。

## 下一批正式接入

1. **镜像与运行入口**：可选系统 Shell/Linux 模式；用户显式安装经过哈希校验的镜像；补齐构建源码和许可材料。保留系统 Shell 默认值，解决内核版本和冷启动开销。
2. **群作用域执行**：冻结运行器及镜像版本，沿用实际发言成员、逐次审批与实时撤权；结构化协议区分 stdout/stderr、退出码、截断和超时。正式服务须与普通聊天 WebView 配置隔离，并验证进程、缓存和取消生命周期。
3. **文件与持久化**：只传递经 READ 授权的本群输入；写回沿用 WRITE、SHA-256 和最终提交检查。独立设计群磁盘或文件同步，不把 RAM 状态误当持久工作区。明确删除、撤销、备份、容量和跨群映射。
4. **正式 NETWORK 授权**：群及成员分别许可、目的地址规则与每次审批；实现 DNS/地址校验、有界取消、配额和运行中撤网。当前固定测试映射不能直接作为通用网络工具发布。

以上为原型批次的历史边界。后续已采用 JavaScriptSandbox 接通可安装镜像及 `group_linux`，使用更新的 6.12.120 内核，见 [正式接入设计](design-group-chat-g06-linux.md)。该正式批次仍不提供 NETWORK、联网 `apk add`/pip 或持久磁盘；原型网络测试不作为正式网络授权验收。
