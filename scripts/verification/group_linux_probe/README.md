# 手机本地 Linux/Python 原型

仅用于 `app.androidrik.rikkahub.nativeverification.debug` 的可行性验收，不接入正式群聊工具。正式系统 Shell 继续沿用 `group_shell`。内核、发行版和模拟器文件下载到忽略目录 `build/group-linux-probe/`，不进入普通 Debug/Release APK。

## 运行方式

在仓库根目录，使用已配置的 Java 21、Android SDK 和 Gradle 缓存：

```powershell
$env:PYTHONUTF8 = '1'
python -B scripts/verification/group_linux_probe/prepare.py
python -B scripts/verification/group_linux_probe/build_host.py
```

`prepare.py` 只使用 `sources.lock.json` 中的固定下载地址、大小和 SHA-256。已有缓存同样校验；任何不一致均失败，不切换到 latest。生成的镜像及模拟器资产再次与锁定输出比对。脚本在内存中组装 CPIO，不将第三方 rootfs 路径解包到宿主文件系统。

本次镜像生成环境为 Python 3.14.4 / zlib-ng 1.3.1。不同压缩库可能产生不同字节，输出校验仍会拒绝；升级构建环境时须重新核验产物，不能直接更新锁定哈希。

安装前用 `aapt dump badging` 核对 APK 为专用验收包，不能覆盖正常应用。确认设备序列号后运行两个方法：

```powershell
adb devices -l
$device = 'DEVICE_SERIAL'
adb -s $device install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s $device shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxPrototypeDeviceTest#linuxPythonNetworkRevocationAndStop app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s $device shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s $device shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxPrototypeDeviceTest#freshGuestDoesNotInheritVmFiles app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
```

设备证据写入专用包的 `files/group-linux-probe/`：完整串口、阶段时间、通过标记与网络拒绝记录。每次运行会先删除对应的旧通过标记。完成后不带 init-script 或 nativeIsolatedTests 参数重新构建 `:app:assembleDebug`，恢复普通构建产物。

## 原型边界

- v86 软件模拟 i686 Linux；无需 root、KVM 或外部服务器。256 MiB 客体内存；未挂载 Android 文件系统。
- 客体代理接收结构化 JSON 命令，用 `/bin/sh -c` 执行，子命令 stdin 为 `/dev/null`；原型不提供交互终端。
- WebView 关闭文件、Content URI、数据库和 DOM 存储访问。资源请求只放行列出的本地资产；外部请求拒绝。关闭音频，CSP 仅允许模拟器需要的本地脚本、WASM 和 Blob 调度 Worker。
- 网络通过受限的原生 WISP TCP 包通道；默认关闭。只有测试控制器能启用。仅将两个固定客体地址映射到本机 HTTP fixture 与 `example.com:443`，用于拒网、目的地址限制、真实 HTTPS 证书验证和运行中撤网。
- 网络实例最多两个连接，单帧 16 KiB、上行每连接 64 KiB、下行每连接 128 KiB；撤销关闭现有连接。它是验收适配器，不是通用代理或生产网络授权实现，不处理普通 DNS/UDP。
- 虚拟文件系统为临时内存状态；新实例不能继承旧客体写入的文件。未实现群文件同步、磁盘持久化、镜像安装 UI、队列接入或长期后台运行。

## 输入来源与后续要求

锁定清单包含官方 npm v86 包、固定提交的 BIOS、v86 项目提供的 Buildroot 内核，以及 Alpine x86 minirootfs 和 Python/Bash/SSL 等依赖的准确版本与许可证标签。模拟器 LICENSE 保留在测试资产中。制作用途为本地验证；正式分发前仍需完善可重建的内核配置、对应源码和第三方许可证材料。

本次内核为 6.8.12，软件模拟只支持 32 位 x86 客体。尚未验证 `apk add`/pip、持久快照、一般 DNS 或任意网络目标。正式集成前应更新内核构建、优化冷启动，并设计群/成员双层 Linux 与 NETWORK 授权、镜像版本快照、取消清理及文件提交协议。
