# 可离线安装的群 Linux 镜像

本目录构建可选镜像包，不把运行时二进制嵌入普通 APK，也不自动下载或发布镜像。应用只导入其 `assets/group-linux/catalog.json` 已固定的版本；包内自行声明的哈希不能替代受信清单。

```powershell
$env:PYTHONUTF8 = '1'
python -B scripts/group_linux/build_image.py
```

产物位于 `build/group-linux-image/alpine-3.22.8-linux-6.12.120-python-3.12.16-v1.rklinux.zip`，不提交入库。将此文件传到手机，在聊天页「群工作区 → 管理 Linux 镜像 → 导入镜像包」导入并为本群选择；然后分别授予群和指定成员 Linux 权限。读取输入及保存输出还需对应 READ/WRITE 授权。原有系统 Shell 授权独立保留。

## 构建与来源

- `sources.lock.json` 固定所有下载 URL、长度、SHA-256；已有缓存也验证，不追随 latest 或移动索引。
- 内核来自 Alpine `linux-virt-6.12.120-r0.apk`，GPL-2.0-only。对应 `linux-lts` 源码配方位于 Alpine aports 提交 `a1ed2181de93e7d9d87e925beea7bf3ec72d04a0`，实际构建配置随包保留。配方列明上游源码、补丁及 SHA-512，重新构建应使用该提交的完整 `main/linux-lts/` 目录及 Alpine abuild 工具链。
- 用户空间/依赖使用固定 Alpine 3.22.8 x86/Python 3.12.16 包；包的 origin、commit、许可和上游链接从 `.PKGINFO` 记录进 `sources.json`，对应源码配方可在 Alpine aports 的相应提交查找。根文件系统来源亦保留在输入记录中。
- v86 为 0.5.494，源码项目 `https://github.com/copy/v86`；SeaBIOS/VGA BIOS 的固定二进制来源、提交和哈希见锁文件。保留 v86 原始版权声明，并附所用 SPDX 许可证正文；各组件的原始逐文件声明仍以对应源码为准。
- 可在镜像管理页查看安装包内的来源记录与许可证；该材料不将第三方编译产物误标为本仓从源码编译的结果。

当前输出校验环境为 Python 3.14.4 / zlib-ng 1.3.1。自有源码按 UTF-8/LF 规范化，CPIO 时间戳、gzip 时间戳和 ZIP 元数据固定。其他压缩库产生不同字节时受信清单会拒绝，不能直接跳过校验。

审核输入、客体协议或构建配方变更后，才显式使用 `--update-catalog` 生成新受信元数据。发布后更换镜像内容应使用新的版本 ID 并保留仍支持的旧条目，不能让已有会话悄悄切换版本。

## 包与运行边界

ZIP 首项为 `manifest.json`，其后均为平面、白名单文件；没有目录映射、安装脚本或路径解包。应用检查受信清单指纹及每个文件的大小/哈希，在临时目录验证完成后激活。镜像在应用 no-backup 目录，备份/导入会话后需要另行安装相同版本。

宿主适配器随应用发布，WASM/JS/BIOS/内核/initrd 来自已校验的包。所有输入作为命名二进制数据传入独立 JavaScriptSandbox，不传宿主文件路径、凭据或网络接口。稳定版 SDK 的连接由全局互斥调度，每次命令创建新客体；关闭沙箱结束其所有执行。

`guest-agent.py` 接收一次带随机请求 ID 的 UTF-8 JSON，提供有界 stdin/stdout/stderr 和命令超时。客体工作目录 `/workspace` 可写但临时，Android 文件系统不挂载。输出截断、超时、非零退出或无效 UTF-8 均不保存群输出文件，写回还需通过实时权限和 SHA-256 冲突检查。

本批不提供 NETWORK、pip/apk 联网安装、持久磁盘或长期后台任务。256 MiB 是客体内存配置，V8 maxHeap 设置不等于已验证的宿主总内存硬上限；可用性取决于系统 WebView 的沙箱功能。
