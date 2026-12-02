# 外置语言包修复后真机复测（2026-12-02）

## 结论

本轮修复范围通过：**21 项 JVM 单测通过；PJX110 / Android 15 的 32 项设备矩阵全部通过，另一次跨进程冷启动检查通过，共 33 项设备观察通过。**

本结果覆盖首轮发现的语言选择丢失、Service 自身取词漏接、派生配置 Context 漏接，并补充旧 Context 更新、关闭后的解包和广播派发回归。Release、其他 Android 版本和完整安全模式验收仍不在本轮覆盖范围内。

首轮失败记录见 [修复前验收](external-language-packs-device-acceptance-2026-12-02.md)。本轮没有提交或推送代码。

## 修复内容

1. `PreferencesStore.kt` 为 `activeLanguagePackId` / `languagePackFallbackBuiltin` 补齐 key、写入和解码。关闭包时删除持久化的选择键，旧配置默认保持内置语言与英文回退。
2. `common` 新增 `LocalizedResourcesProvider` 与动态 Context 包装。主应用提供运行时解析；公共模块与 OAuth 不反向依赖 app。
3. Application 保留系统提供的原始 `baseContext`，只在派生 configuration、display、window、attribution Context 时包装返回值。Activity 的 base Context 和各前台 Service 通过公共适配接入；无障碍 Service 也接入相同包装。独立 TikZ 隔离编译服务保持原路径。
4. `LanguagePackResources` 保存原始资源，回退直接委托原始资源，避免绕回被覆盖的 `getText()`。运行时在关闭包时解包，重复包装不叠加，并以当前宿主 Configuration 创建回退资源。

## JVM 回归

| 测试类 | 数量 | 结果 |
| --- | ---: | --- |
| `LanguagePackSettingsTest` | 3 | 通过：旧配置默认值、持久化与无关设置更新、关闭后清除选择 |
| `LanguagePackTest` | 8 | 通过：ZIP/XML、占位符、部分翻译、模板与存储 |
| `BackupCoverageTest` | 10 | 通过：备份目录注册护栏 |

命令：

```powershell
$env:GRADLE_USER_HOME = 'F:/build/gradle-home'
.\gradlew.bat :app:testDebugUnitTest --tests '*LanguagePackSettingsTest' --tests '*LanguagePackTest' --tests '*BackupCoverageTest' --offline --max-workers=2 --console=plain
```

## 真机回归

- 设备：PJX110，serial `6c841f95`，Android 15 / API 35，`PJX110_15.0.0.500(CN01)`。
- 专用包：`app.androidrik.rikkahub.languageverification.debug`，使用真实 RikkaHubApp 与生产实现；正常 release/debug 包未覆盖，测试数据只写入专用 profile。
- 最终 APK SHA-256：`8442dc39dbdef9928d7b4f7f0fa6f7ebaed3171c9ed98b8f4377e1cc9b379e35`，设备 base.apk 与本地 APK 哈希一致。
- 测试 ZIP 为部分翻译标识包，包含 8 条有效译文、2 条坏占位符和 1 条未知键。ASCII `LPQA-V1/V2/V3` 用于识别资源来源，不用于评价俄语翻译质量。

### 原失败路径

| 场景 | 修复后实测 |
| --- | --- |
| Application 派生配置 Context | 返回 `LPQA-V1 Language` |
| Service 自身读取 OAuth 资源 | 自身与 Application 均返回 `LPQA-V1 OAuth` |
| 实际 OAuth 类的通知构建器 | 通知标题为 `LPQA-V1 OAuth`；使用真实类和公共 attach 路径，未执行浏览器授权 |
| 修改其他设置 | runtime 与 Settings 的活动 ID 均保持 `lpqa-device-ru` |
| 强制停止后冷启动 | runtime 与 Settings 均恢复 `lpqa-device-ru`，回退语言均恢复 `zh-rTW`，标题为 `LPQA-V2 Language` |

### 扩展矩阵

32 项逐条结果见本地 `build/language-pack-acceptance/results.json`，全部 `pass=true`。覆盖：

- 真实系统 SAF：从“下载”目录下滑找到 ZIP，经过实际导入预览、启用与同 ID 更新。
- Application、Activity、标准 Compose `stringResource()` 与 search 模块资源。
- 嵌套配置 Context、Activity 派生 Context、display / window / attribution Context。
- 保持旧 Context 引用时更新同一包、关闭包；旧 Resources 经 runtime 解包。
- 缺词回退与错误占位符禁用；不修改默认 Locale。
- 实际设置搜索页保持查询不变，包更新后结果刷新。
- 关闭包、激活状态下重建 Activity 后关闭、删除活动包后的 UI 回退。删除由 runtime 触发，未走详情 Sheet 的删除确认按钮。
- 实际 ACTION_PROCESS_TEXT 独立 Activity。
- 真实 AppEventBus → ChatNotificationManager → NotificationManager 通知路径，以及真实 ChatFloatingTracker / FloatingX WindowManager 面板。输入为合成生成事件和待审批会话，没有发起模型请求或批准工具。
- 实际清单广播接收器派发，Application base 为 `android.app.ContextImpl`；使用无业务作用的测试 action，没有触发定时任务执行。

通知和浮窗本轮直接使用持久化的语言选择，**没有使用首轮的运行时重新启用补救步骤**。

## 验收过程中的纠正

- 中间方案曾包装 Application.baseContext，真机广播派发暴露框架对 ContextImpl 的强转。最终保留原始 base，仅包装派生 Context；新增真实广播派发检查通过，种子与冷启动 instrumentation 也均通过。
- 这台设备“最近”页不显示文件；用户指出 ZIP 在“下载”中，需要下滑。最终脚本据此进入下载并滚动，等待列表停止后通过 shell 触摸选中文件。没有绕过 SAF 或伪造 ActivityResult。
- 脚本清除本次专用 profile 时有硬编码包名保护，拒绝安装正常 application ID；每轮清除自身旧的结果标记，防止把旧 JSON 当作本轮结果。

## 复现与证据

```powershell
$env:PYTHONUTF8 = '1'
python scripts/verification/build_language_pack_host.py
python scripts/verification/run_language_pack_device.py --serial 6c841f95 --reset-profile
```

`--reset-profile` 仅清除专用验收包的数据，不触及正常包。脚本对系统选择器的中英文标签与 DocumentsUI 结构有依赖，其他系统可能需要适配导航。

本地证据目录：`build/language-pack-acceptance/`。

- `results.json`、`instrumentation.log`：32 项矩阵，`OK (1 test)`。
- `cold-seed.json`、`cold-start.json`、`seedColdStart.log`、`verifyColdStart.log`：独立进程种子与恢复，均 `OK (1 test)`。
- `installation.json`：本地与设备 APK 哈希一致。
- `normal-profiles.json`：正常包安装路径前后未变。
- `import-preview-v1.png`、`enabled-v2.png`、`settings-search-v3.png`、`process-text-translator.png`、`floating-panel.png`、`cold-start.png`：真实界面截图。
- `before-fixes/`：保存的首轮失败证据；`attempt-application-base/`：中间框架限制证据。

收尾强制停止专用包并恢复其悬浮窗 app-op 为默认。专用 APK、本地脚本、测试 ZIP 与证据保留供后续复测。

## 尚未覆盖

其他 Android/OEM、Release/R8、字体缩放与横竖屏/深浅色的完整配置矩阵、真实聊天草稿与生成任务、坏包安全模式逃生、XML 元数据表单与文件导出 UI、备份恢复闭环、Web 浏览器联动和真实 OAuth 授权。
