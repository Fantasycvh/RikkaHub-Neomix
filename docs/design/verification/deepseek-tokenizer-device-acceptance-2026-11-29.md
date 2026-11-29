# DeepSeek tokenizer 真机验收（2026-11-29）

PJX110 / Android 15（API 35，arm64-v8a）上，8 项功能验收通过。216 组官方参考向量的 token ID 和计数全部一致；40 次变化片段更新与全文重算一致，稳定片段确实复用；跨进程缓存恢复通过。长中文首次计数仍有明显后台耗时，以下数字来自 debug 验收包，不能当作 release 性能。

## 安装和运行范围

- 设备：`6c841f95`，PJX110，1264 × 2780。
- 应用：`app.androidrik.rikkahub.nativeverification.debug`，`1.0.28-beta.26 (330)`。
- 使用现有 `-PnativeIsolatedTests=true`；安装前检查 APK 实际 manifest 包名，未覆盖正式包或日常 debug 包。
- 分词资源：DeepSeek API 官方 V4 离线包的 `tokenizer.json`，SHA-256 为 `89085f12ef79460ac5f66d1119325ddfc694b4ab209d80bbd81d35f081dc9614`，包含 added tokens 后词表 129280 项。
- 使用真实 `RikkaHubApp` 初始化、真实 Android ART / ICU 和应用计数路径。用例开始等待 boot ready、词表安装及磁盘缓存挂载完成。
- 常规独立测试 APK 在该机报 `Unable to find instrumentation info`，未开始执行测试。改用临时同包 instrumentation 宿主后完成验收；相关 init script、manifest 和测试依赖仅作用于本次 debug 构建，不改 release 配置。
- 同包验收 APK SHA-256：`1668751EEFFEDEB4CD13091AC81EC8761141646C217AE1C32A5FE748805BDB76`。

## 功能结果

| 用例 | 结果和证据 |
| --- | --- |
| 真实应用启动和默认词表 | 129280 项，`lastError == null`，磁盘缓存已挂载；`<think>foo</think>` 为 3 tokens。原隔离包冷启动 `am start -W` 为 1088 ms，后台词表加载 1640 ms。 |
| 官方参考向量 | 216/216 逐 token ID 和应用 `estimateTokens` 计数一致，覆盖中英文、代码、数字、Unicode 空白、emoji、日文边界和所有 added tokens；本轮 978 ms。 |
| 日期变化增量复用 | 40 次更新全部等于全文重算，稳定片段 hit 78 / miss 2，共 80 次稳定片段查找；也检查真实 `VolatileTokenCounter`。40 次合计 1573 ms，包含全文对照重算，不能作为单次增量耗时。 |
| 预览计数回填 | `PromptInspection.refineTokens()` 将 2816 的启发式值更新为 4400，清除 approximate 标志；第二次 refine 不变。此项验证计数回填函数，未操作实际预览页面。 |
| 长文本及前台响应 | 实际聊天页前台运行，长中文及多核计数期间 Choreographer 回调持续，Activity 存活，截图确认聊天页正常显示。数值见下表。 |
| 缓存隔离和不可用兜底 | 两个词表大小均为 3、内容不同，64 个 `a` 的计数从 32 改为 64，旧缓存不被复用；卸载词表后读取旧缓存为空、估计回到字符启发式。结束后恢复 DeepSeek。 |
| 重启前落盘 | `seed` 独立进程 PID 16066，将 5200 tokens 写入 106 字节的带指纹缓存。 |
| 强制停止后恢复 | `am force-stop` 后由 `reuse` 独立进程 PID 16194 读取；明确断言 PID 不同，磁盘命中 5200，且等于全文重算。 |

主功能类 `OK (6 tests)`，另两个进程分别 `OK (1 test)`，总计 8 项。性能用例为补采完整日志单独重复一次，也通过。

## 性能观察

| 项目 | 实测 |
| --- | --- |
| 补采进程词表加载 | 1444 ms，后台完成 |
| 33000 字纯中文、无空格长片段首次 BPE | 18000 tokens，2103 ms |
| 12 段各含上述中文的并行计数 | 13130 ms；计时包含末尾主动等待 500 ms |
| 同期前台 Choreographer 回调 | 1829 次，最大回调间隔 24.97 ms |

计数放在后台时，本轮未观察到主线程长时间停顿。长中文首次计数约 2.1 秒、大批长文本首次精算十余秒仍是实际成本。前台回调指标不是完整页面转场或滚动流畅度验收；未测试 release、其他机型或服务端计费用量。

## 复现和本地证据

持久用例：`app/src/androidTest/java/app/androidrik/rikkahub/utils/DeepSeekTokenizerAcceptanceTest.kt`。常规构建：

```powershell
$env:GRADLE_USER_HOME='F:/build/gradle-home'
./gradlew.bat -PnativeIsolatedTests=true :app:assembleDebug :app:assembleDebugAndroidTest --offline --max-workers=2 --console=plain
```

该机的同包宿主构建使用 `.tmp/deepseek-tokenizer/self.init.gradle`，并直接编译上述同一份用例。宿主 manifest 仅声明目标为 `${applicationId}` 的 `androidx.test.runner.AndroidJUnitRunner`，测试资源作为 debug assets 加入。

```powershell
./gradlew.bat -PnativeIsolatedTests=true --init-script .tmp/deepseek-tokenizer/self.init.gradle :app:assembleDebug --offline --max-workers=2 --console=plain
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.utils.DeepSeekTokenizerAcceptanceTest app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am instrument -w -r -e class 'app.androidrik.rikkahub.utils.DeepSeekCacheRestartAcceptanceTest#seed' app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class 'app.androidrik.rikkahub.utils.DeepSeekCacheRestartAcceptanceTest#reuse' app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
```

本地未入库证据目录：`.tmp/deepseek-tokenizer/`。包含 `device-build.log`、`self-device-build.log`、`device-self-tests.log`、`device-cache-seed.log`、`device-cache-reuse.log`、`device-perf-repeat.log`、`device-perf-live.log` 和 `device-foreground.png`。其中 `device-main-tests.log` 保留常规独立 runner 未启动成功的记录，不作为功能用例失败或通过的依据。

验收后核对正式包与日常 debug 包的 `lastUpdateTime`，分别仍为 `2026-11-29 14:47:23`、`2026-11-28 23:30:31`。本次临时安装的两个隔离包在证据收集后卸载。

## 后续正式 release 构建和安装

用户随后明确要求在本地提交前构建 release 并安装。通过 `scripts/build.sh release --offline --console=plain` 构建成功（5 分 14 秒），未使用验收 init script 或隔离 application ID。R8 产物检查通过，585 项必要类保留契约满足。

- 正式包：`app.androidrik.rikkahub`，`1.0.28-beta.26 (330)`，arm64-v8a。
- APK：`app/release/Neomix-1.0.28-beta.26-arm64-v8a.apk`，66538528 字节。
- APK SHA-256：`20055f104e305fec29b7c3a2ad84850de307f55658a368ee7151a2dcf34535a9`。
- 签名证书 SHA-256：`d15b693a2010b2ee5f78f3a6eed0a157e074b4b20f476ec31f5c9174d94eec78`，与升级前设备上正式包一致。
- DeepSeek 资源解压后 SHA-256 与上述固定来源一致；正式包未包含验收向量、instrumentation 声明或临时测试宿主类。
- `adb install -r` 保留数据升级成功，`lastUpdateTime` 更新为 `2026-11-29 20:44:27`。
- 正式应用冷启动 `Status: ok`，`TotalTime: 313 ms`。聊天页显示正常，`RouteActivity` 持续处于前台，PID 32667 保持存活。
- 回读设备 `base.apk`，SHA-256 与本地产物完全一致。
- 本次启动采集未取得 tokenizer 初始化日志行；仅报告已验证的 APK 资源、升级安装和启动结果，不将本次 smoke check 当作额外的 release 计数或性能验收。
- 构建和安装步骤未执行本地提交或推送。

证据位于同一本地目录的 `release-build.log`、`release-r8-verification.log`、`release-install.log`、`release-launch.log`、`release-integrity.txt`、`release-manifest.txt` 和 `release-startup.png`。旧版已安装 APK 另存为 `installed-before-release.apk`，供必要时核对签名与版本。
