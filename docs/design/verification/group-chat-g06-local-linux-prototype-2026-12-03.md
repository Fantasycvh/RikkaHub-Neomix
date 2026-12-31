# G06 本机 Linux/Python 原型验收

日期：2026-12-03；基线：`6e00ebea50`。本批按用户选择先验证手机本地隔离运行器。设计与正式接入剩余项见 [本机原型](../completed/design-group-chat-g06-local-linux-prototype.md)。

## 环境与范围

实体机 PJX110，Android 15/API 35，序列号 `6c841f95`；系统 WebView `130.0.6723.58`。检查未报告 AVF feature，保护虚拟机支持属性为 0，无 `/dev/kvm`。使用不依赖 root/硬件虚拟化/远程服务器的 v86 软件模拟原型。

专用包：`app.androidrik.rikkahub.nativeverification.debug`。全部配置、客体运行和证据写入此包；曾清除此专用包的早期原型崩溃标记，未清除正常应用包数据。原型代码仅位于测试与 verification 目录，不修改生产执行器或群工具授权。

锁定 v86 `0.5.494`、BIOS 提交 `3d290f2fcdde31e41a70374fc87fc6ba19bc6849`、Buildroot 内核、Alpine x86 用户空间及 22 个依赖包。27 项下载输入共 32,758,225 字节，生成资产 28,205,675 字节。脚本重建输出的大小与 SHA-256 均和通过真机的镜像一致。

## 真机结果

通过 `scripts/verification/group_linux_probe/prepare.py`、`build_host.py` 构建，然后分别运行两个指定方法。日志：`build/group-linux-probe/device-full-final.log` 与 `device-fresh-final.log`；设备证据导出：`evidence/group-linux-probe/`。

| 方法 | 耗时 | 结果 |
| --- | ---: | --- |
| GroupLinuxPrototypeDeviceTest#linuxPythonNetworkRevocationAndStop | 92.814 s | 通过：真实 Linux/Python、JSON 计算、SSL/SQLite 导入、客体文件读写、Android 数据未挂载；默认拒网；受控 HTTP；非白名单目的地址拒绝；真实公网 HTTPS 默认 CA/主机名证书验证；运行中关闭现有连接；Python 无限循环停止 |
| GroupLinuxPrototypeDeviceTest#freshGuestDoesNotInheritVmFiles | 41.272 s | force-stop 专用包后通过：新客体没有上一实例写入的 `/workspace/a.txt`，也没有 Android 数据目录 |

客体实测：Linux `6.8.12` / `i686`，Python `3.12.16`。公开 HTTPS 请求由客体 Python `urllib.request.urlopen("https://example.com/")` 执行，未关闭证书或主机名验证；TCP 数据通过本机原生适配器转发。该项是实际公网请求，其余 HTTP 行为使用本机受控 fixture；未调用线上聊天模型接口。

最终累计时间以 `timings.json` 为准：

| 阶段 | 启动后的累计时间 |
| --- | ---: |
| 内核、用户空间及结构化 Python 代理就绪 | 38.532 s |
| 首条 Python/文件检查完成 | 48.063 s |
| 网络脚本加载及首次拒网检查完成 | 87.887 s |
| 放行后 HTTP fixture 返回 | 88.903 s |
| 非白名单目标拒绝 | 88.906 s |
| 公网 HTTPS 证书验证与状态检查完成 | 91.969 s |
| 运行中撤网被客体观察到 | 92.177 s |

独立测量：撤网到客体报告连接中断 **207 ms**；停止正在执行的 Python 无限循环 **8 ms**。第二次新客体冷启动 **39.596 s**。100 ms 轮询参与部分阶段观测，以上数据是本设备本版本原型的实测，不是跨设备性能承诺。

早期裸 Shell 原型约 10.9 秒就绪，不包含后来的结构化 Python 代理预加载，不能当作最终运行器启动性能。网络脚本启动、标准库加载与首次拒绝检查耗时约 39.8 秒，是正式接入前的明确优化项。

## 实现中发现的问题

- v86 需要本地 Blob 调度 Worker；CSP 对其显式放行。原型关闭不需要的音频设备，保留其他脚本/外网限制。
- AAPT 会将 `.gz` 资产解压并去掉扩展名，导致原定 `initrd.gz` 找不到；改为保持字节不变的 `initrd.bin`。
- 启动就绪标记必须明确写入串口；不以终端提示符猜测就绪。
- 交互终端的输入续行与会话衔接不适合自动执行协议，改为 JSON 串口代理，子命令 stdin 为 `/dev/null`，完成有独立退出标记。
- 模拟器停止与网络撤销分别验证：前者销毁客体，后者关闭原生连接，客体仍可继续运行并观察到错误。

## 构建与产物

专用宿主构建通过；准备脚本的固定输入/输出哈希检查与 Python 语法检查通过。镜像构建环境为 Python 3.14.4 / zlib-ng 1.3.1，当前输出锁校验压缩后的准确字节。原型宿主 APK 保留在 `build/group-linux-probe/linux-prototype-native-host.apk`，SHA-256：

`f3d2e4dfec5e97bb4b8eb0714e45d81734ed64e77abd466f4c9c724d23f6fbbb`

本批不改动生产 Kotlin、资源或数据库，因此未重复上一批 512 项业务 JVM 回归。正常 Debug 恢复构建通过并核对：包名为 `app.androidrik.rikkahub.debug`、无测试 instrumentation、无 `assets/linux-probe/` 或原型测试类。SHA-256 为 `ff872233085bd70b7a13f210477020ae3277d7d7cd858304f23488e05caa2b66`，与手机上原有正常 Debug 安装包完全相同，无需重新安装。

## 未完成范围

原型不等于正式群聊功能已开放。普通群聊继续使用系统 Shell；Linux 模式入口、镜像安装更新、群/成员 NETWORK 授权、一般 DNS/UDP、任意目的地址、文件同步、磁盘持久化、`apk add`/pip、长期后台和 Release/R8 均未实现或未验收。停止与隔离结果不扩大为完整生产安全审计。

当前客体内核为 6.8.12、架构只支持 i686，冷启动和标准库加载较慢；正式落地前需要更新内核构建与第三方许可/源码材料，并完善资源上限和进程/缓存隔离。未验证其他手机、WebView 版本、系统版本或宿主 ABI。
