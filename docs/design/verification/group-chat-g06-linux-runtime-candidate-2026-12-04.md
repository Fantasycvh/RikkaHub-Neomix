# G06 正式接入前：独立 UID 与 V8/WASM 候选运行器验证

日期：2026-12-04。代码基线：`708b8d1ef6`；镜像沿用已锁定的原型输入。关联 [正式接入准备](../drafts/design-group-chat-g06-linux-integration-preparation.md)。本批交付可重复运行的能力探针与结果，不宣称正式 Linux 模式已经开放。

## 环境与隔离

- PJX110，Android 15 / API 35，ADB `6c841f95`；本次重新核对系统 WebView 为 `com.google.android.webview` `130.0.6723.58`。
- 全部仪器测试使用 `app.androidrik.rikkahub.nativeverification.debug`，版本 331 / `1.0.28-beta.27`。正常应用未安装或清除数据；未修改用户设置。
- AndroidX JavaScriptEngine 固定为 `1.1.1`，仅由验收宿主的 Gradle init-script 加入，未改变生产依赖。版本核对来源：[AndroidX 发布记录](https://developer.android.com/jetpack/androidx/releases/javascriptengine)。
- 沙箱客体继续使用原型 v86 0.5.494、Linux 6.8.12 / i686、Alpine/Python 与 256 MiB 客体内存；输入资产逐项校验原型锁文件中的大小与 SHA-256。旧内核不作为正式分发基线。

## 独立 UID 中直接创建 WebView

`GroupLinuxIsolationDeviceTest#reportWebViewCapabilityAndParentFileIsolation` 仪器探针用时 0.747 秒，成功采集能力结果：

| 观测项 | 结果 |
| --- | --- |
| 应用 UID / 隔离服务 UID | `10460` / `99027` |
| 隔离服务读取父应用专用测试文件 | 拒绝，`parentFileReadable=false` |
| WebView 构造 | 失败，`webViewCreated=false` |
| 失败位置 | `ViewConfiguration` 获取 `IWindowManager.hasNavigationBar` 时服务引用为 null，尚未运行客体 |

“探针运行通过”只代表采集与私有文件隔离断言通过，不代表 WebView 在隔离 UID 中可用。此结论限定于本设备/系统/WebView 组合，不推断所有设备的具体失败路径。

因此不能把此前在应用进程创建 WebView 的原型直接搬入现有 `GroupShellService`。也不把相同应用 UID 下的另一个进程自动等同于系统 Shell 的独立 UID 边界。WebView 浏览器侧继承嵌入应用上下文及权限，见 [Chromium 架构说明](https://github.com/chromium/chromium/blob/main/android_webview/docs/architecture.md)。

## JavaScriptSandbox 候选结果

Android 官方提供不创建 WebView 实例的进程外 JavaScript/WASM API；仍依赖设备 WebView 实现支持，必须检查可用性及功能集。见 [官方使用说明](https://developer.android.com/develop/ui/views/layout/webapps/jsengine)。

本机 `PROMISE_RETURN`、`WASM_COMPILATION`、`PROVIDE_CONSUME_ARRAY_BUFFER`、`ISOLATE_MAX_HEAP_SIZE` 均可用。基础仪器用例 0.502 秒通过：

- 通过命名二进制数据传入 WASM，实际计算 `20 + 22` 得到字符串 `42`。
- 第二个 isolate 看不到第一个 isolate 的测试变量；这不是对同进程 isolate 作强安全边界承诺。
- 默认环境中 `fetch`、`require`、`WebSocket`、`setTimeout`、`TextDecoder` 均为 `undefined`。
- JavaScript 无限循环未返回时关闭整个 sandbox，5ms 后待处理 future 以 `SandboxDeadException` 结束。
- 运行期间进程列表观察到应用进程 `u0_a460` 与独立 UID 的 `com.google.android.webview:js_sandboxed_process0:...`（`u0_i9029`），未在应用主进程执行 V8 客体。

### 真实 Linux / Python

新增测试适配器不创建 DOM/WebView，不暴露文件、网络或通用原生对象接口。镜像字节通过 `provideNamedData` 传入；v86 通过 `wasm_fn` 从缓冲区实例化 WASM，BIOS/内核/initrd 同样使用已校验缓冲区，不使用 URL 资源加载。宿主只负责有界计时器调度、串口取回与生命周期终止。

| 用例 | 仪器用时 | 结果 |
| --- | ---: | --- |
| `linuxPythonWithoutWebView` | 40.470 s | Linux/Python 运行，JSON 计算 42，SSL/SQLite 导入；检查无父应用数据目录；确认测试文件不存在后写入；观察 Python 无限循环标记后关闭沙箱，后续求值被拒绝 |
| `freshLinuxGuestHasNoPreviousFiles` | 43.105 s | 主用例后 force-stop 专用包，再新建沙箱和客体；上一实例写入的测试文件不存在，重复计算及停止均通过 |

最终适配器：每次最多执行 64 个已到期定时任务，并在任务之间检查 25ms 的调度预算，宿主轮询间隔 1ms。25ms 是批处理预算，不是对单次 WASM/CPU 调用耗时的硬上限；强制取消依赖关闭整个 sandbox。

| 阶段 | 首次最终用例 | force-stop 后新客体 |
| --- | ---: | ---: |
| 从创建 sandbox 开始到代理就绪 | 32,463 ms | 34,366 ms |
| 已进入 Python 无限循环后关闭 sandbox 的调用耗时 | 6 ms | 8 ms |
| 客体检查及停止完成 | 40,402 ms | 43,057 ms |

初版适配器每次最多 8 个定时任务、宿主间隔 10ms；首次观测为就绪 53,550ms、总计 67,323ms（仪器 67.395 秒）。最终两次观测说明减少调度往返值得继续研究，不构成统计性能结论，也不与上一轮 WebView 原型直接作公平性能排名。

## 首批方案收敛与未完成项

- **推荐继续研究进程外 JavaScriptSandbox**：本机已证明可承载 v86 与真实 Linux/Python，支持宿主终止；尚未接入生产执行器。可用性随 WebView 实现变化，需有明确的功能不可用状态。
- **独立 UID Service 内直接创建 WebView**：本机不可用，不能作为当前正式落地的默认方案。
- **额外独立应用 UID 的配套运行器**：需另行处理 APK 安装、签名校验及 Binder 授权，尚未实现或验证；当前没有采用该方案。
- 稳定版 API 的 sandbox 实例管理、跨群调度和取消影响范围尚需设计；不能把多个 isolate 的变量隔离当作跨群的完整进程隔离。官方说明一个应用连接单个 sandbox，关闭 sandbox 影响其中全部执行。
- `maxHeap` 配置不作为已验证的进程总内存硬限承诺；WASM/运行器资源上限、崩溃恢复、应用后台生命周期与其他设备/ABI 尚待验证。
- 镜像安装/删除/损坏恢复、受信清单、内核更新与对应源码/许可材料、结构化 stdout/stderr、超时和版本冻结仍待正式实现。
- 本批未实现文件同步、持久磁盘、NETWORK 授权、联网适配或群工具入口。SSL 导入通过不等于本运行器通过 HTTPS/撤网验收；未调用真实聊天模型接口。

## 复现与证据

```powershell
python -B scripts/verification/build_group_linux_isolation_host.py
# 安装前核对独立 nativeverification 包名，再运行：
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxIsolationDeviceTest app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner

python -B scripts/verification/build_group_linux_sandbox_host.py
# 另安装该脚本构建的独立宿主，然后分别运行：
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxSandboxDeviceTest#wasmIsolationAndForcedClose app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxSandboxDeviceTest#linuxPythonWithoutWebView app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupLinuxSandboxDeviceTest#freshLinuxGuestHasNoPreviousFiles app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
```

- 独立 UID 结果：`build/group-linux-isolation/capability.json`，仪器日志 `device.log`。
- V8/WASM 基线：`build/group-linux-sandbox/baseline-*`、`device-capability.log`、`device-linux-baseline.log`。
- 最终客体日志：`build/group-linux-sandbox/device-linux-final.log`、`device-fresh-final.log`；客体串口及通过标记：`build/group-linux-sandbox/evidence/`。
- 最终 V8/WASM 宿主：`build/group-linux-sandbox/native-host.apk`，SHA-256 `db8c28e4faa3a1bc320295e88843969119424ebc95ee8f60917f365a2afbdd59`。
- 本批未修改生产 Kotlin、普通应用依赖或数据库；没有重复此前业务 JVM 回归。三个宿主脚本的 Python 语法、适配器 `node --check` 及 Git diff 检查通过。
- 普通 `:app:assembleDebug` 恢复构建通过（1m10s）：核对为 `app.androidrik.rikkahub.debug` / arm64，无 instrumentation 或探针 Service，APK 无原型资产、适配器、探针类及 JavaScriptSandbox 测试依赖。SHA-256：`989b352d2921ec6795c3afa6640903abd59541bb45260982a70aaa2e62f70948`。未安装到正常应用，最终 force-stop 隔离验收包。
