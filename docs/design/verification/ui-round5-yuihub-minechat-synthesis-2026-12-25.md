# UI 第五轮（Yuihub × MineChat 融合）收口验收报告 · 2026-12-25

依据[第五轮融合设计稿](../completed/design-ui-round5-yuihub-minechat-synthesis.md)。本报告汇总 Phase 1–4 本地提交成果与 Phase 5 收口核验、三语齐平、静态审计五件套及真机仪器测试证据。

## 1. 提交台账

| 阶段 | 本地提交 | 范围 |
|---|---|---|
| 设计定稿 | `e291bad1e3` | `docs(design): 新增第五轮 Yuihub×MineChat 交互与界面复杂度融合设计稿` |
| Phase 1 | `2e70d947fc` | `feat(chat): 落地第五轮 Phase 1 统一控制内核（真会话覆写、权限三档与运行态控制台）`（DB `91 → 92`） |
| Phase 2 | `c9453f4ea0` | `feat(chat): 落地第五轮 Phase 2 中心圆环输入交互模式（HUB_RING）` |
| Phase 3 | `11339f7cb0` | `feat(ui): 落地第五轮 Phase 3 双主壳升级与统一空间转场` |
| Phase 4 | `92a29c7cb7` | `feat(setting): 落地第五轮 Phase 4 设置与助手详情 IA 减负及超长设置页拆解` |
| Phase 5 | **工作区未提交** | 三语缺译补齐（100% 齐平）、真机验收测试补强与同包自测宿主脚本、本验收报告与设计稿状态回填 |

所有提交仅在本地 `master`，**未推送远端、未发版**。

## 2. 三语本地化与超长文件治理结果

### 2.1 三语资源核验（`app/src/main/res/values*/` 合并口径）

- **第五轮新增词条**：107 条，三语（`en` / `zh` / `zh-rTW`）缺失 0、占位符不一致 0。
- **Phase 5 既有缺译清零**：补齐 `values-zh/strings.xml` 缺失的 4 条与 `values-zh-rTW/strings.xml` 缺失的 16 条历史词条，全仓 `app` 模块合并后达成 **100% 齐平**：
  - `en = 5326`、`zh = 5326`、`zh-rTW = 5326`
  - 重复键：`dups = (0, 0, 0)`
  - 差异键：`missing_zh = 0`、`missing_tw = 0`、`extra_zh = 0`、`extra_tw = 0`

### 2.2 超长文件治理对比

| 文件 | 改造前 | 当前行数 | 状态 |
|---|---:|---:|---|
| `SettingThemePage.kt` | 1263 | 405 | 已脱离 >800 榜单 |
| `SettingPreferencesUIPage.kt` | 1338 | 23 | 已脱离 >800 榜单（收口为薄委托） |
| `SettingAppearanceMessagePage.kt` | —（新） | 642 | 低于 800 红线（略高于 550 软目标） |
| `SettingPage.kt` | 566 | 779 | 低于 800 红线 |
| `AssistantDetailPage.kt` | 235 | 514 | 低于 800 红线 |
| `ChatDrawer.kt` | 1179 | 1085 | 净减 94 行 |
| `ChatInput.kt` | 902 | 895 | 净减 7 行（`HUB_RING` 独立 `ChatHubRingBar.kt` 795 行） |

## 3. 构建、JVM 单测与静态审计五件套

- **默认配置 Gradle 校验**（`.\gradlew.bat :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :app:generateDebugI18nBaseline :app:testDebugUnitTest --console=plain`）：`BUILD SUCCESSFUL in 2m 13s`（`:app:testDebugUnitTest UP-TO-DATE`，基于 Phase 4 后未改动生产 Kotlin 源码）。
  - **JVM 单元测试**：`644` suites / `5025` tests / `0` fail / `0` error / `2` skip（XML 汇总自 `app/build/test-results/testDebugUnitTest/TEST-*.xml`）。
  - **i18n 基线**：`:app:generateDebugI18nBaseline` 通过，零重复键。
- **静态审计五件套**：
  - `python scripts/audit_ime_trap.py`：`A=0  A'=0（豁免 0）  B(告警)=1  C(告警)=22  D(告警)=0  E(告警)=29  F(告警)=0  G(告警)=1`（退出码 `0`）。
  - `python -B scripts/test_audit_ime_trap.py`：`Ran 16 tests ... OK`（退出码 `0`）。
  - `python scripts/audit_app_skin.py`：`AppSkin controls=1240, raw controls=12, shape expressions=25`；**无新增违规**（仅保留既有 4 处：`StartupGate.kt`、`TikzJax.kt`、`TikzPreviewDialog.kt`）。
  - `python scripts/audit_hardcoded_zh.py`：合计 `1229` 处 / `124` 文件；门禁目录 `ui/pages/setting` `0` 处（豁免 1 个数据型文件 `SettingSearchIndex.kt`）；退出码 `0`。
  - `python scripts/audit_longfile.py`：阈值 `800`，命中数由 `59` 降至 **`57`**（待裁决 `45` / 已裁决 `12`，退出码 `0`）。
  - `python scripts/audit_docs_status.py --strict`：`L=0  P=0  N=0`（退出码 `0`）。
  - `git diff --check`：退出码 `0`。

## 4. 真机验收证据（隔离同包宿主）

- **设备**：`23076RA4BC`，Android `15`（API `35`），`arm64-v8a`，ADB 序列号 `b311c10e1a7d`。
- **隔离测试包**：`app.androidrik.rikkahub.round5verification.debug`（由 [build_round5_host.py](../../../scripts/verification/build_round5_host.py) 生成，同包自测宿主规避 Android 15 OEM 双包 `prepareInstrumentation` 崩溃）。
- **APK SHA-256**：`06f54557acf3aa4ee8e3a7627fc74561d5219d009f0c288bc398b4a21c626383`。
- **日常包隔离核验（安装前后完全一致）**：
  - `app.androidrik.rikkahub`：`versionCode=332`，`versionName=1.0.28-beta.28`，`lastUpdateTime=2026-12-11 09:29:49`。
  - `app.androidrik.rikkahub.debug`：`versionCode=334`，`versionName=1.0.28-beta.29.1`，`lastUpdateTime=2026-12-20 04:23:29`。

### 4.1 全部通过项（`OK (16 tests)`，`Time: 31.783s`，`INSTRUMENTATION_CODE: -1`）

| 测试类 | 用例数 | 覆盖要点 |
|---|---:|---|
| `Migration_91_92_Test` | 1 | `v91 → v92` 升级保留旧会话行、`session_overrides` 为 `NULL`、`permission_mode` 默认 `'guarded'` |
| `Round5SessionControlDeviceTest` | 3 | 覆写横幅「恢复默认」与「同步写回助手」二次确认、权限空会话锁档/降档直切/升档确认、全量新旧路由在 IM/经典与降动效下解析非空 |
| `HubRingImePreservationTest` | 1 | `STANDARD ↔ HUB_RING` 切换与长按展开辐射菜单停留态下，ASCII 与中文草稿及输入框焦点完整保留 |
| `ChatDrawerNavigationTest` | 9 | 抽屉顶卡跳详情与切换钮不冒泡、快捷行（历史/搜索/翻译）、底栏 4 格（创作/收藏/统计/设置）及 `1.6x` 大字号渲染 |
| `HomeHubTabDeviceTest` | 2 | IM「工作台」今日用量卡、活跃任务角标、6 磁贴跳转顺序与 `1.6x` 大字号渲染 |

> **运行备注**：首次补跑因 MIUI/HyperOS 权限 `MIUIOP(10021): ignore` 拦截后台弹窗；在用户手动开启 `app.androidrik.rikkahub.round5verification.debug`「后台弹出界面」后，首轮 `14/16` 通过，唯一失败为 `ChatDrawerNavigationTest` 2 项测试桩缺失 `LocalToaster`（`UIAvatar → useCropLauncher()` 依赖，无生产缺陷）。补齐 `CompositionLocalProvider(LocalToaster provides rememberToasterState())` 重建后 `16/16` 全绿。全程未执行任何 `appops set` 绕过权限。

复现命令：

```powershell
python scripts/verification/build_round5_host.py
adb -s b311c10e1a7d install -r -t app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s b311c10e1a7d shell am instrument -w -r -e class app.androidrik.rikkahub.data.db.migrations.Migration_91_92_Test,app.androidrik.rikkahub.ui.pages.chat.Round5SessionControlDeviceTest,app.androidrik.rikkahub.ui.components.ai.HubRingImePreservationTest,app.androidrik.rikkahub.ui.pages.chat.ChatDrawerNavigationTest,app.androidrik.rikkahub.ui.pages.home.HomeHubTabDeviceTest app.androidrik.rikkahub.round5verification.debug/androidx.test.runner.AndroidJUnitRunner
```

## 5. 验证边界与遗留说明

1. **人工抽检项**：真实付费 LLM 供应商请求、真实麦克风 ASR 录音识别、折叠屏/平板宽屏双栏交互、以及 6 套 `AppSkin` × 浅/深/AMOLED/玻璃视觉对比仍需人工真机抽检。
2. **文件体积软目标**：`SettingAppearanceMessagePage.kt`（642 行）已低于 800 行硬门禁，但略高于设计稿 550 行软目标，后续如继续扩充可按需再拆。
3. **双包测试记录**：初次尝试 `-PnativeIsolatedTests=true` 双包（`nativeverification.debug` + `.test`）在 `23076RA4BC` 上触发 Android 15 `ActivityThread.prepareInstrumentation` 崩溃（与第四轮验收现象一致），已改用同包自测宿主脚本收口。
