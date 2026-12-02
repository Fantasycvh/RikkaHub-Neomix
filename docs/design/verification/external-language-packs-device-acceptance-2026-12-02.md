# 外置语言包真机验收（2026-12-02）

> 本文保留首轮失败记录。当前修复及复测结果见 [修复后真机复测](external-language-packs-device-retest-2026-12-02.md)。

## 结论

**本轮未通过完整验收。** 在 PJX110 / Android 15 上，22 个矩阵观察项中 19 项通过、3 项失败；另一个独立的进程冷启动检查失败。4 个失败观察项对应 3 类问题：语言选择未接入 DataStore 持久化、派生配置 Context 绕过包装、Service 自身 Context 绕过包装。

修复前不能将桥接闸门标为通过。本轮仅新增验收脚本与记录，没有修改语言包业务实现，也没有提交或推送。

## 环境与隔离

- 分支：`i18n-fix`；HEAD：`fe65fa850c`，包含当前已暂存的语言包实现。
- 设备：PJX110，serial `6c841f95`，Android 15 / API 35，构建 `PJX110_15.0.0.500(CN01)`。
- 验收专用 application ID：`app.androidrik.rikkahub.languageverification.debug`，首次检查时设备上不存在。
- 宿主使用正常 `RikkaHubApp`、生产语言包代码、实际语言管理页及主题；额外 Activity、Service 和 instrumentation 仅由 init script 加入 Debug 构建。未迁移标准业务取词调用。
- ARM64 APK SHA-256：`be689217028f71f9e6cb09617f8db566c31857b8758743ddad64935a8195c4b4`。安装后读取设备 base.apk 的 SHA-256，与本地构建一致。
- 正常 release/debug 包的安装路径在验收前后相同，未向它们导入配置、写入测试数据或覆盖安装。
- 测试 ZIP 使用 ASCII 标识 `LPQA-V1/V2/V3`，目标标签 `ru-RU`，故意仅翻译部分条目，并包含 2 个错误占位符和 1 个未知键；用于识别资源来源，不用于评价俄语翻译质量。

## 已通过的主要场景

| 场景 | 证据与范围 |
| --- | --- |
| ZIP 导入、预览、启用 | 通过实际语言管理页、系统 DocumentsUI 与实际 ContentResolver 读取路径完成；确认弹窗截图已保存 |
| 占位符与未知键 | 本轮 fixture 有效 8 条、禁用 2 条、忽略 1 条 |
| 标准取词 | Application、覆写资源的宿主 Activity、实际页面 `stringResource()` 均显示标识文案 |
| search 模块资源 | Application 取 `search.R.string.click_to_get_api_key` 返回测试译文 |
| 缺词回退 | `cancel` 缺失时返回英文 `Cancel` |
| 同 ID 更新 | 通过实际管理页重新导入 V2，页面标题刷新为 V2 |
| 设置搜索缓存 | 实际 `SettingGlobalSearchPage` 输入 `LPQA`；更新到 V3 后保持同一查询，结果刷新为 V3 |
| 关闭语言包 | 实际点击内置语言选项，恢复中文；激活状态下重建 Activity 后再次关闭也通过 |
| 删除当前包后的回退 | 通过 runtime 删除当前包，界面恢复内置语言；本项未走详情 Sheet 的删除确认按钮 |
| 划词独立 Activity | 启动真实 `ProcessTextTranslatorActivity` / ACTION_PROCESS_TEXT，标题显示 `LPQA-V2 Translator`；无模型配置，因此没有验证翻译请求 |
| 聊天 Live Update 通知 | 合成等待阶段事件经 `AppEventBus → ChatNotificationManager → NotificationManager`，实际通知 subText 为 `LPQA-V2 Generating` |
| 真实浮窗 | 合成待审批会话驱动真实 `ChatFloatingTracker` 与 FloatingX / WindowManager 面板；显示 `LPQA-V2 Maximize`；没有批准工具或发起模型调用 |
| 默认 Locale | 本轮测试保持 `Locale.getDefault() == zh-CN` |

通知和浮窗的通过结果是在记录持久化失败后，**仅在运行时重新启用测试包**、隔离上游状态丢失影响所得。它证明渲染路径可接入，不能证明用户的语言选择能长期保持。

## 失败与处理建议

### P1：语言选择及回退语言没有接入 DataStore 编解码

触发：启用包后再更新其他设置，或启用包并选择繁中回退后强制停止再启动进程。

实测：其他设置写入后 `runtime=null, settings=null`；冷启动最终 `runtimeActive=null`、`settingsActive=null`、两处 fallback 均为 `en`，页面标题回到 `语言`。冷启动种子阶段已确认 runtime 与 Settings 内存均为 `lpqa-device-ru`，且启动前最后单独保存了 SharedPreferences 镜像。

定位：`Settings.kt` 新增了 `activeLanguagePackId` / `languagePackFallbackBuiltin`，但 `PreferencesStore.kt` 的 key、写入和解码未接入；解码出的默认值又经 `RikkaHubApp` 的同步收集器写回 runtime / SharedPreferences。

处理：补齐 DataStore key、写入、解码，并验证镜像同步顺序、其他设置更新、进程重启和备份恢复后的行为。

### P1：派生配置 Context 绕过包装

触发：包已激活时调用 `application.createConfigurationContext(...).getString(...)`。

实测：Application 自身返回 `LPQA-V1 Language`，派生 Context 返回 `语言`。

处理：对已知派生 Context 统一包装或限定接入入口；继续覆盖 display/window Context。不能仅凭 Application.getResources 覆写宣称派生路径全覆盖。

### P1：Service 自身 Context 绕过包装

触发：Android 实际创建验收 Service，该 Service 分别通过自身与 Application 读取同一 oauth 资源。

实测：自身返回 `OAuth 授权正在进行中`，Application 返回 `LPQA-V1 OAuth`。

处理：补齐 Service 入口包装或为该类入口提供统一获取本地化 Context 的方式。当前 OAuth 前台服务使用相同的自身 `getString()` 模式，但本轮未执行真实 OAuth 浏览器授权闭环。

## 未覆盖及不能外推的范围

- Android 8–14、16 和其他 OEM；本轮仅有 API 35 真机。
- Release / R8 构建、系统字体缩放、横竖屏切换、深浅色切换的完整配置矩阵。
- 真实聊天输入草稿、附件、正在生成的模型任务在切包时的保持。
- 坏包导致的启动失败与安全模式逃生；Application 初始化前的安全隔离仍需处理。
- XML 导入元数据表单、设备上的导出文件选择器、详情页删除确认、备份恢复闭环。
- Web 浏览器联动与真实 OAuth 授权。

首轮脚本在系统选择器尚未返回时过早读取 Compose 树，曾中断；已修正等待逻辑并重新完整执行。早期通知探针使用空正文消息，实际属于 Writing 阶段；已改成真正无内容的 Waiting 消息重测。早期浮窗中文现象经诊断由语言选择丢失引起，重新启用 runtime 后实际浮窗译文通过。

## 复现与证据

构建（需要已有 Android SDK、Java、Gradle 离线缓存）：

```powershell
$env:PYTHONUTF8 = '1'
python scripts/verification/build_language_pack_host.py
python scripts/verification/run_language_pack_device.py --serial 6c841f95
```

`build_language_pack_host.py` 默认使用 `F:/build/gradle-home`，可用 `GRADLE_USER_HOME` 覆盖。运行脚本对 application ID 做硬检查，拒绝安装正常包；它会临时给专用测试包授予通知与悬浮窗权限。当前实现存在上述失败，脚本应以验收失败结束。

证据目录：`build/language-pack-acceptance/`（本地构建产物，不纳入 Git）：

- `build.log`：成功构建日志。
- `installation.json`：本地及设备 APK 哈希。
- `results.json` / `instrumentation.log`：22 项矩阵结果及失败断言。
- `cold-seed.json` / `cold-start.json` / `seedColdStart.log` / `verifyColdStart.log`：跨进程启动证据。
- `normal-profiles.json`：正常安装路径未变。
- `import-preview-v1.png`、`enabled-v2.png`、`settings-search-v3.png`、`process-text-translator.png`、`floating-panel.png`、`cold-start.png` 等截图。

验收结束已强制停止专用测试包，并恢复其悬浮窗 app-op 为默认。正常包数据未参与实验。仍保留专用 APK、测试包数据和本地证据，便于修复后复测。
