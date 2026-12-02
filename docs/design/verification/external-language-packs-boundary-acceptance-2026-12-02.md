# 外置语言包扩展边界验收与修复（2026-12-02）

## 结论

针对上一轮复测报告中列出的 8 项未覆盖边界，本轮在 `PJX110`（serial `6c841f95`，Android 15 / API 35）及真实浏览器上完成了 **6 项完整实测闭环**，并在验收过程中定位并修复了 **4 处真实边界问题**；剩余 **2 项受限于物理环境/外部账号边界**（无第二台不同 Android 版本/OEM 真机或本地模拟器镜像；真实第三方 OAuth 提供商账号登录凭证），已单独标明。

- **Release/R8 真机包**：签名隔离包 `app.androidrik.rikkahub.languageverification.release`（`optimization.enable = true`，真实 R8 + `optimizeReleaseResources`）通过真实 SAF 导入 171 KB 社区俄语包、预览反序列化、启用与冷启动持久化；`aapt2 dump resources` 与 logcat 核对确认 Release 包内全部存活字符串资源通过 `Resources.getIdentifier()` 的解析率为 **4383 / 4383（100%）**（相对 `baseline-en.json` 的 4554 条，差异的 109 条全部为无代码引用的死 XML 资源，已被 R8 资源裁剪）。
- **扩展边界设备矩阵（同一最终隔离调试包单次全量通过）**：**7 次 instrumentation 进程运行、24 项边界用例 100% 通过**：
  - 坏包安全模式三进程逃生（`seedSafeModeBadPack` → `verifySafeModeEscape` → `verifyPostSafeModeColdStart`）：4/4 通过。
  - XML 元数据表单、详情 Sheet 删除与 SAF 导出（缺失补丁 4552/4552、英文模板 4554/4554 + 5 Web 命名空间）：5/5 通过。
  - 深浅色 × 字体缩放（`1.0 / 1.3 / 1.5`）× 横竖屏（Portrait / Landscape）4 组合配置矩阵：4/4 通过。
  - 磁盘损坏降级、完整备份恢复闭环（含 `BackupFileGroup.PROFILE` 排除、内存立即刷新与强杀冷启动恢复）、真实 OS 托管 `OAuthCallbackForegroundService` 通知与 `OAuthLoopbackCallbackServer` HTTP 回调（invalid 400 / success 200 / replay 409 / error 200）：11/11 通过。
- **Web 浏览器真实联动**：在 `PJX110` 上拉起真实嵌入式 Ktor `WebServerManager`（端口 `18080` 经 `adb forward` 转发），激活 171 KB 社区俄语包 `ru-ru-community`，经真实浏览器核验：
  - 未鉴权 `GET /api/locales` 与 `GET /api/locales/ru-ru-community` 均返回 `200 OK`；
  - 已删除旧包时自动安全回退内置语言；
  - 登录前认证门页与登录后侧边栏/主界面均可切换内置语言（`zh-CN` / `zh-TW` / `en-US`）与外置包（`Русский`），`html[lang]` 同步为合法 BCP-47（`ru-RU` / `zh-TW`），侧边栏与主界面完整渲染真实俄语，且零 `Intl.DateTimeFormat` 报错。

## 本轮定位并修复的真实边界问题

1. **安全模式重置后 DataStore 静默未清零（真机复现捕获）**
   - **现象**：安全模式点击「重置外置语言包」已清掉 SharedPreferences 与内存状态，但点击「进入应用」后，`SettingsStore` 与运行时又被重新激活回坏包 `lpqa-bad-pack`。
   - **根因**：`RikkaHubApp.doBoot()` 刚启动 Koin 时 `SettingsStore.settingsFlow.value` 仍为 `Settings.dummy()`（`init = true`），调用 `settingsStore.update { it.copy(activeLanguagePackId = null) }` 被 `updateLocked` 的 `if (settings.init) return` 守卫静默丢弃，同时 `safe_mode_reset` 标志已被消费。
   - **修复**：`PreferencesStore.kt` 新增原子键级方法 `SettingsStore.clearActiveLanguagePackId()`（持 `updateMutex` 直接 `dataStore.edit { it.remove(ACTIVE_LANGUAGE_PACK_ID) }`，不依赖 `settingsFlow` 就绪）；`RikkaHubApp.kt` 改调该方法并改用 `settingsStore.settingsFlowRaw.distinctUntilChanged(...)` 订阅，消除启动极早期旧快照回灌。
2. **英文模板自回灌与真实俄语包误拒 `"10% off"`（导出回读捕获）**
   - **现象**：导出英文模板 ZIP 回读校验时 `4553 / 4554`（1 条被跳过），与社区俄语包中提示的「1 条因占位符错误被禁用」为同一词条 `setting_provider_page_aihubmix_discount = "10% off"`。
   - **根因**：正则将 `"10% off"` 中的 `% o` 识别为带空格标志的八进制占位符，随后在 `String.format` 试跑阶段因 Java 禁止八进制配空格标志而拒收。
   - **修复**：`PlaceholderValidator.kt` 新增 `extractVerifiedSignature()`，对源串与无参场景下的译文同样以 `String.format` 试跑验证，未通过试跑的字符串视为无参普通展示文本；英文模板回环达到 **4554 / 4554（100%）**，缺失补丁回环达到 **4552 / 4552（100%）**。
3. **备份恢复语言包文件后内存态未主动刷新**
   - **修复**：`BackupArchiveRestorer.kt` 在 `BackupItem.FILES` 实际恢复 `files/language-packs/` 目录条目后主动调用 `LanguagePackRuntime.reloadFromDisk(context)`，避免活动包 ID 未变化或仅恢复未激活包时内存索引/词表滞后到下次冷启动。
4. **深浅色 / 字体缩放 / 横竖屏切换下的包装缓存精度**
   - **修复**：`LanguagePackRuntime.kt` 的 `WrapperCacheKey` 改存不可变 `Configuration(rawResources.configuration)` 并比对 `densityDpi`，避免仅靠 `configHash` 碰撞或就地修改导致旧配置缓存复用。

## 真机与浏览器验收明细

### 1. Release/R8 真机包

- 包名：`app.androidrik.rikkahub.languageverification.release`（已验证安装与卸载前后正常包 `app.androidrik.rikkahub` / `app.androidrik.rikkahub.debug` 路径未变）。
- 产物：`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（启用 `optimization.enable = true`、`minifyReleaseWithR8`、`convertShrunkResourcesToBinaryRelease`、`optimizeReleaseResources` 与 `signingConfigs.release`）。
- 实测：`ru-ru-community.rikkalang.zip` 经真实系统 SAF 导入 → 预览 → 启用 → 强杀冷启动后主聊天页渲染俄语（`Цель беседы` / `Новый чат` / `Общайтесь с ИИ`），logcat 零异常，存活键解析 `4383 / 4383`（100%）。

### 2. 扩展边界真机矩阵（`scripts/verification/run_language_pack_extended.py`）

| 分组 | 用例数 | 结果 | 关键实测证据 |
| --- | ---: | --- | --- |
| 坏包安全模式三进程逃生 | 4 | 全通过 | `SafeModeActivity` 强制走内置中文（不加载 `LPQA-BAD`），点击重置→进入应用→二次冷启动后 `runtimeActive=null`、`settingsActive=null` |
| XML 表单、详情删除与 SAF 导出 | 5 | 全通过 | 独立 `strings.xml` SAF 选取→`StandaloneXmlMetadataSheet` 填表→启用→详情页导出缺失补丁（`4552/4552`）→详情页删除确认恢复内置→导出英文模板（`4554/4554` + 5 Web 命名空间） |
| 深浅色 × 字体缩放 × 横竖屏 | 4 | 全通过 | `light-port-1.0`、`dark-port-1.3`、`dark-land-1.5`、`light-land-1.3` 下 `LocalResources`/`Activity`/派生 Context 均保持译文并同步最新 `uiMode`/`orientation`/`fontScale`，截图无遮挡 |
| 磁盘损坏 + 备份恢复 + 真实 OAuth | 11 | 全通过 | 损坏 `index.json`/`pack_*.json` 降级无崩溃；备份 ZIP 含 `language-packs/*`、`PROFILE` 排除生效、全量恢复内存立即可见且冷启动持久化（含 `zh-rTW` 回退与 Web 命名空间）；真实 OS 托管 `OAuthCallbackForegroundService` 通知渠道/标题/正文（`LPQA-OAUTH Channel` / `LPQA-OAUTH FGS Title` / `LPQA-OAUTH FGS Text`）与 4 种 Loopback HTTP 回调 HTML 全部生效 |

### 3. Web 浏览器真实联动

- 真实 `PJX110` 嵌入式 Ktor 服务 `http://127.0.0.1:18080`（`adb forward`），激活 `ru-ru-community`。
- 实测 `GET /api/locales`、`GET /api/locales/ru-ru-community` 均返回 `200 OK`；内置语言（简/繁/英）与外置 `Русский` 在线切换后 `html[lang]` 正确同步为 `zh-TW` / `ru-RU`，侧边栏（`Пользователь` / `С возвращением` / `Новый чат` / `Поиск по чатам` / `Чаты` / `Пока нет чатов`）与主区（`Выберите чат` / `Чем я могу помочь?` / `Введите сообщение...`）完整渲染俄语，无任何运行时或 `Intl.DateTimeFormat` 报错。

## 复现命令

```powershell
$env:PYTHONUTF8 = '1'
$env:Path = "$env:LOCALAPPDATA\pnpm;$env:Path"
$env:GRADLE_USER_HOME = 'F:/build/gradle-home'
python scripts/verification/build_language_pack_host.py
python scripts/verification/run_language_pack_extended.py --serial 6c841f95 --reset-profile --only all
```

JVM 与 IME 回归：

```powershell
python scripts/audit_ime_trap.py
.\gradlew.bat :app:testDebugUnitTest --tests '*LanguagePackTest' --tests '*LanguagePackSettingsTest' --tests '*BackupCoverageTest' --tests '*SerializationKeepTest' --offline --max-workers=2 --console=plain
```

本地证据目录：`build/language-pack-acceptance/`（`release-r8-results.json`、`extended-safemode*.json`、`extended-xml-export.json`、`extended-config-matrix.json`、`extended-backup-oauth.json`、`extended-backup-cold-start.json` 及对应真机截图）。

## 仍受限于外部环境的边界

1. **其他 Android 版本 / OEM**：当前工作机仅连接一台 ColorOS / Android 15 真机（`PJX110`），本地 Android SDK 无模拟器系统镜像（`system-images` 目录为空）。代码中已对 API 30/31/33/34 相关调用（`createWindowContext`、`createAttributionContext`、`ACTION_APP_LOCALE_SETTINGS`、`FOREGROUND_SERVICE_TYPE_SPECIAL_USE`）做好版本分流，但 Android 8–14 及其他厂商 ROM（如 MIUI/HyperOS、OneUI、原生 Pixel）上的 DocumentsUI/FGS/RTL 表现需接入对应设备或下载对应 API 镜像后实测。
2. **第三方真实 OAuth 账号授权**：本轮已通过真实 `OAuthLoopbackCallbackServer.openSession(context, state)` 在真机上完整实测 OS 托管 `OAuthCallbackForegroundService` 通知与回环 HTTP 回调 HTML 闭环，但未登录外部第三方提供商账号（需用户个人 OAuth 凭据与公网授权页）。
