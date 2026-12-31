# 设置治理第二轮（Round-B）验收报告

2026-12-31 · 依据[Round-B 规划文档](../completed/design-settings-round-b-2026-12-31.md)，实施起点 `188da2c3fc`（规划定稿），实施收口 `cce06fc326`（测试提交）及其后的文档收口提交。全部成果为**本地 commit，未 push**。

本报告严格区分三类证据：**自动化实测**（JVM / 隔离包 instrument）、**截图读图核验**（执行者用图像读取工具逐张查看）、**映射核对**（源码/常量级断言，未挂载完整页面）。凡未实际执行或仅模拟的项目均在下文显式标注，不写作「用户亲手点过」。

## 1. 测试环境

| 项 | 值 |
|---|---|
| 设备 | `23076RA4BC`（序列号 `b311c10e1a7d`，`adb devices` 状态 `device`） |
| Android | 15 / API 35 |
| 隔离包 | `app.androidrik.rikkahub.nativeverification.debug`（仅向该包 `adb install -r` 与运行 instrument） |
| `adb shell pm list packages` 片段 | `package:app.androidrik.rikkahub` / `package:app.androidrik.rikkahub.debug` / `package:app.androidrik.rikkahub.round5verification.debug` / `package:app.androidrik.rikkahub.nativeverification.debug` / `package:app.androidrik.rikkahub.localsnapshotqa.debug` / `package:app.androidrik.rikkahub.toolcompatverification.debug` |
| 隔离 APK 构建 | 临时 init-script 将 `SettingsRoundBAcceptanceDeviceTest.kt` 与 `SettingSearchRevealDeviceTest.kt` 注入 debug sourceSet，`./gradlew.bat :app:assembleDebug -PnativeIsolatedTests=true --init-script ... --offline` 产物 `app/build/outputs/apk/debug/app-universal-debug.apk`，不含任何常规包安装 |
| 设备测试安全门禁 | 新测试 `@Before` 内 `assumeTrue(packageName == 隔离包)`；修改 `SettingsStore` 的用例在 `finally` 恢复原快照；`pm grant/revoke` 只对 `context.packageName` 执行并已恢复为拒绝态 |

## 2. 最终验收命令与退出码（RB11 收口实测）

| 命令 | 退出码 | 关键输出 |
|---|---|---|
| `./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --console=plain -q` | 0 | 无失败（JUnit 汇总见 §3） |
| `python -B scripts/test_audit_ime_trap.py` | 0 | `Ran 16 tests` / `OK` |
| `python -B scripts/test_audit_longfile.py` | 0 | `Ran 19 tests` / `OK` |
| `python -B scripts/test_audit_docs_status.py` | 0 | `Ran 22 tests` / `OK` |
| `python -B scripts/test_audit_hardcoded_zh.py` | 0 | `Ran 7 tests` / `OK` |
| `python -B scripts/audit_ime_trap.py` | 0 | `A=0  A'=0（豁免 0）  B(告警)=1  C(告警)=22  D(告警)=0  E(告警)=29  F(告警)=0  G(告警)=1` |
| `python -B scripts/audit_hardcoded_zh.py --format json --strict` | 0 | `scanned=1449`、`total=1569`、`files=128`、`gated_regressions=[]` |
| `python -B scripts/audit_docs_status.py --strict --format json` | 0 | `summary == {"L": 0, "P": 0, "N": 0}` |
| `python -B scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json` | 0 | `LONGFILE threshold=800 hit=58 pending=46 kept=12` |
| `python -B scripts/audit_longfile.py --format json` | 0 | `total=58`，`pending=46`（与基线 46 条一致，无新增 pending；原始规划基线 53，拆分消去 7 条后余 46） |
| `git diff --stat 188da2c3fc HEAD -- scripts/hardcoded_zh_baseline.json scripts/hardcoded_zh_exceptions.json .github/workflows` | 0 | 空输出（基线、豁免与两个 CI workflow 零改动） |

## 3. JVM 单元测试计数（JUnit XML 汇总）

| 项 | 数量 |
|---|---:|
| suite 数 | 753 |
| tests | 5662 |
| skipped | 2（全仓既有跳过用例，非本轮新增） |
| failures | 0 |
| errors | 0 |

本轮相关新增/改动测试类实测：

| 测试类 | tests | skipped | failures | errors |
|---|---:|---:|---:|---:|
| `ModeInjectionLegacyFallbackCharacterizationTest`（RB0→RB4 追加等价断言） | 6 | 0 | 0 | 0 |
| `PreferenceStoreV8MigrationTest` | 8 | 0 | 0 | 0 |
| `SettingsRoundBPExtractionContractTest` | 3 | 0 | 0 | 0 |
| `AssistantRegexI18nAndFileContractTest` | 5 | 0 | 0 | 0 |
| `SettingsRoundBAcceptanceJvmTest` | 3 | 0 | 0 | 0 |
| `SettingOwnershipLedgerTest` | 7 | 0 | 0 | 0 |
| `SettingsJsonMigratorTest` | 19 | 0 | 0 | 0 |
| `SettingsStoreResilienceTest` | 5 | 0 | 0 | 0 |
| `SettingsPExtractionOrderTest` | 3 | 0 | 0 | 0 |

## 4. 隔离包 instrument 原始结果

| 命令 | 输出末尾 | 判定 |
|---|---|---|
| `am instrument -w -e class app.androidrik.rikkahub.ui.pages.setting.SettingsRoundBAcceptanceDeviceTest app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner` | `Time: 18.128` / `OK (6 tests)` | 6/6 通过，0 skipped |
| `am instrument -w -e class app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchRevealDeviceTest ...` | `Time: 17.833` / `OK (8 tests)` | 8/8 通过，0 skipped |
| `d3_4` 单例：先 `pm revoke POST_NOTIFICATIONS` 再运行 | `OK (1 test)` | 未授予态通过 |
| `d3_4` 单例：先 `pm grant POST_NOTIFICATIONS` 再运行 | `OK (1 test)` | 已授予态通过；跑完已 `pm revoke` 恢复设备初态 |

RB4 阶段另在同隔离包运行过 `RecoveryBackupInstrumentedTest`：`OK (7 tests)`（RB11 收口阶段未重跑；RB5–RB11 未改动 `RecoverySettings` / 迁移代码）。

## 5. D3 / JVM-M1 逐项验收

| 项 | 验证方式 | 实测结果 | 证据类型 | 覆盖粒度与限制 |
|---|---|---|---|---|
| **JVM-M1** 8 组合可达矩阵 | `SettingsRoundBAcceptanceJvmTest` 遍历 `ChatInputInteractionMode` × `chatInputConfigBox` × 单聊/群聊 8 组，调用生产 `resolveChatInputSlots`、`configBoxOwnsConfig` | 8/8 组合断言通过：群聊 `boxOwns=false`、`pureAttachmentsOnly` 恒 false；单聊 `HUB_RING` 或开盒为纯附件模式；`boxEntry/search/reasoning/memory/contextRing` 与规格一致 | 自动化实测（JVM） | `pureAttachmentsOnly` 为 `FilesPicker.kt` 内联表达式，另由源码正则断言未漂移，不直接执行该表达式 |
| **D3-1** 入口一致性与首页关键入口 | 设备测试挂载 `CardGroup` 下的 5 个关键入口标题（`home.user_profile/assistant/models/kb/backup`）；JVM 测试源码断言 `DrawerChrome.kt` / `HomePage.kt` / `ProfilePage.kt` 均 `navigate(Screen.Setting)`，`homePageSpec` 全部 `target.route == Screen.Setting` 且 7 个关键 id 存在 | 设备 `d3_1` 通过，5 个标题均 `assertIsDisplayed`；JVM 通过 | 自动化实测 + 映射核对 | **未挂载完整 HomePage / 导航图**；「经典抽屉 / IM 四 Tab / 个人页 → 设置」以路由映射与源码核对为准，未逐个真实点击 |
| **D3-2** 群聊两弹窗名称区分 | 设备测试分别挂载生产 `GroupConfigSheet` 与 `GroupCapabilitiesSheet`（2 名成员，空助手列表），`onNodeWithText` 断言标题 | 标题分别等于 `R.string.group_config_sheet_title` 与 `R.string.grp_cap_title`，均展示且两者不相等；通过 | 自动化实测 | 挂载真实弹窗 Composable，但未连接真实群聊数据库会话；只断言标题与展示，未逐项断言内部各分区内容归属 |
| **D3-3** 三语切换刷新 | 设备测试在同一 Compose 树中切换 `LocalContext/LocalConfiguration/LocalResources` 为 zh-CN / zh-TW / en，读取 `setting_chat_input_title` 与 `setting_chat_reading_details_title`；JVM 测试验证 `SettingSearchPreparer` 三语 cacheKey 变化时重新解析标题 | 三语下标题与折叠 hint 均等于对应 locale 资源值，三组结果两两不同；搜索预备器三次语言切换各全量重解析、同 key 命中缓存；通过 | 自动化实测 | 设备侧只挂载两个 `stringResource` 节点，**非整页设置重挂载**；搜索侧为预备器纯 JVM 行为，非 UI 搜索框实测 |
| **D3-4** 权限两态 + 返回刷新 | 设备测试分别在宿主预置 `pm revoke` / `pm grant` 两态下运行：`rememberNotificationPermissionState()` 读数与 `ContextCompat.checkSelfPermission` 一致，随后对宿主触发 `ON_PAUSE → ON_RESUME` 再断言仍一致 | 未授予态 `OK (1 test)`，已授予态 `OK (1 test)`；`NotificationPermissionCard` 挂载无异常 | 自动化实测 + 生命周期事件模拟 | `pm revoke` 在本机 API 35 会杀死目标进程（实测 instrument 进程被回收），因此两态由宿主在 `am instrument` 前预置而非用例内切换；返回刷新为生命周期事件模拟，**不是点击系统设置页按钮** |
| **D3-5** 文本输入 120ms/字符无回灌/丢字 | 设备测试挂载 3 个 `rememberPersistedTextFieldState` 字段（单行名、多行提示词、数字键盘），以 120ms 间隔逐字符 `performTextInput` 注入 ASCII 串、中文串与数字串，最终比对 `TextFieldState.text` 与 `onCommit` 落盘值 | 三个字段逐字符全文一致，无 `bcdefghija` 回灌，`onCommit` 收到完整三值；通过 | 自动化实测 | 通过 Compose 测试框架逐字符注入模拟 IME，**不是真实输入法人工输入**，也未覆盖候选词组合与撤销键 |
| **D3-6** 两皮肤 × 深浅色视觉与结构 | 设备测试在隔离包 `RikkahubTheme` 下组合 `builtin.default` / `builtin.paper` × LIGHT / DARK 挂载样本（`SettingScopeBadge` 样本行、`settingAdvancedGroup` 长 hint 折叠头、高亮行），断言徽标节点无 `OnClick` 语义且非 `Role.Button`、折叠头高度 ≥48dp、hint 已展示，并截图落 `/sdcard/Android/data/<隔离包>/files/roundb-screenshots/`；`adb pull` 到本地 `build/roundb-screenshots/`（gitignored） | 6 个结构断言断言通过；4 张 PNG 均生成（约 77–99 KB）；通过 | 自动化结构断言 + 截图读图核验 | 见 §5.1 读图记录；样本为测试专用组件组合，不是真实设置页整页；徽标两枚在样本中纵向排列，未验证真实设置行窄宽下的自动换行 |

### 5.1 四张截图读图记录（执行者用图像读取工具逐张查看）

截图文件（未提交 git，存于 `build/roundb-screenshots/`）：`skin-builtin_default-light.png`、`skin-builtin_default-dark.png`、`skin-builtin_paper-light.png`、`skin-builtin_paper-dark.png`。深色两张另经亮度统计与局部裁剪放大复核。

| 皮肤 × 模式 | 对比度与可读性 | 徽标 | 折叠头与 hint | 高亮行 | 重叠/裁剪 |
|---|---|---|---|---|---|
| `builtin.default` + 浅色 | 深色手写体风格文字在浅底上清晰，标题/提示/样本文字均可读 | 「助手级」「全局」两枚小标签纵向排列，字迹完整，无挤压变形 | 「高级选项」+ 箭头清晰；长 hint 单行截断为 `…`，省略自然 | 浅底深字 + 深红描边可见，文字清晰 | 无重叠、无裁切 |
| `builtin.default` + 深色 | 浅色文字在深底上清晰（高亮区背景亮度中位 19、文字峰值约 226，对比充分） | 两枚标签深底浅字完整可辨 | 标题、hint、箭头清晰，hint 单行省略 | 深底浅字 + 浅粉描边清晰（首轮样本曾因白底浅字难辨，已将测试样本背景改为 `surface`、文字改为 `onSurface` 后复测） | 无重叠、无裁切 |
| `builtin.paper` + 浅色 | 无衬线深字在暖白底上清晰，层级分明 | 两枚标签浅底深字完整可读 | 标题/箭头清晰；hint 单行截断 `…`，可接受 | 暖白底深字 + 深描边，清晰 | 无重叠、无裁切 |
| `builtin.paper` + 深色 | 浅色文字在深底上清晰（高亮区背景亮度中位约 20、文字峰值约 227） | 两枚标签完整可读 | 标题、hint、箭头清晰，hint 单行省略 | 深底浅字 + 浅粉描边，清晰 | 无重叠、无裁切 |

结论：四组组合未发现真实可读性缺陷，未触发额外 `fix` 提交。读图仅针对上述样本组件，不等同于逐页走查全部设置页。

## 6. C 迁移前后数据一致性证明

| 证据 | 内容 |
|---|---|
| RB0 表征快照（`ModeInjectionLegacyFallbackCharacterizationTest`，6 例） | 迁移前用字面量旧键 `mode_injections` 钉住 `decodeSettings()` 在「非空列表 / 空列表 / 缺键」三种输入下的 `promptPresets` 快照；RB4 后原断言源码不变，追加「V8 迁移后解码结果与迁移前快照等价」断言，全部通过 |
| `PreferenceStoreV8MigrationTest`（8 例） | 旧键折叠为单个未命名预设并删除 `mode_injections`、`developer_mode`；空列表折为一个空预设（不回落默认注入）；已有新键（含显式空数组）原样保留不被旧键覆盖；畸形旧 JSON 不抛异常回落默认；`shouldMigrate` 7→8 边界与幂等；真实 DataStore 文件由 version 7 升级到 version 8 并读到折叠后预设；`RecoverySettings.readForBackup` 路径的临时副本迁移折叠旧键且不改动源文件 |
| `SettingsJsonMigratorTest`（19 例） | 旧备份 JSON 含 `developerMode`、`enableDiagramRendering`、`modeInjections` 时解码兼容：已删字段被忽略、`enableDiagramRendering` 兼容保留、备份结构不破坏 |
| `SettingsStoreResilienceTest`（5 例） | 全新安装落盘 `version = 8` |
| 设备测试 `RecoveryBackupInstrumentedTest`（RB4 阶段，`OK (7 tests)`） | 真实设备上恢复/备份流程：Preferences → Settings → `settings.json` 透传与 sha256 一致（夹具由已删 `developerMode` 改为 `THEME_ID`） |
| 静态核对 | `developerMode`、`DEVELOPER_MODE`、`MODE_INJECTIONS` 在 `app/src/main` 与测试源码中无残留引用；`SettingOwnershipLedger` 排除项相应删除，`SettingOwnershipLedgerTest` 7 例通过 |

回滚性质：仅 revert RB4 即可；`data_version=8` 使旧迁移跳过，`prompt_presets` 已就位，旧 codec 新键优先（见规划 §8）。

## 7. D 工程治理收口摘要

| 批次 | 结果 |
|---|---|
| RB1 脚本机制 | `audit_docs_status.py --strict` 卡 `L`/`N`；`audit_longfile.py` 新增 `--baseline` / `--write-baseline`（fail-closed）；自测 `test_audit_longfile.py` 13→19、`test_audit_docs_status.py` 19→22 |
| RB2 ZH 文案清零 | 三份 `strings.xml` 新增 20 个 key（en/zh/zh-rTW 占位符一致），正则导入导出与助手详情提示三语化；`AssistantRegexFileActions` 以 `RegexFileOperation` 枚举分支替换中文字符串比较；`AssistantDetailVM` 注入 `Context`，计数 16→14 |
| RB3 ZH 门禁扩围 | `GATED_PREFIXES` 扩至 `pages/setting`、`pages/assistant/detail`、`components/ui`；新增 `test_audit_hardcoded_zh.py`（7 例）；基线与豁免零改动；CI 调用签名保持兼容 |
| RB4 DataStore V8 | `PreferenceStoreV8Migration` 原子迁移，删除 `developerMode` 字段与 `mode_injections` 回退，`RecoverySettings` 临时副本补 V8 |
| RB5–RB9 长文件拆分 | 全部纯搬运，函数体与调用位置逐字不动：`SettingMcpPage.kt` 1472→634（伴生 `McpToolsSection.kt` 270、`McpCommonOptionsSection.kt` 544、`McpImportSection.kt` 120）；`ChatInput.kt` 896→620（伴生 `ChatInputTextRow.kt` 282）；`SettingAppearanceTypographyPage.kt` 851→589（伴生 `TypographyFontSection.kt` 315）；全部 <800 |
| RB10 台账与基线 | 移除 3 条已拆 `split` 台账；落盘 `scripts/longfile_baseline.json`（version 1、threshold 800、pending 46）；`AGENTS.md` 命令更新为 `--fail-on-new --baseline scripts/longfile_baseline.json` |

## 8. 未覆盖项与留人工复核清单（诚实清单）

1. **未在真实应用中手工点击验证**：所有设备侧结论来自隔离包上的自动化测试与模拟事件（生命周期 `ON_PAUSE/ON_RESUME`、测试框架文本注入、无真实输入法的逐字符注入）；没有用户手工点击操作。
2. **D3-1** 仅核对了路由映射、关键入口 id 与 5 个标题卡片挂载，未挂载完整首页/抽屉/IM 四 Tab 导航图，也未真实点击跳转。
3. **D3-2** 挂载了真实弹窗 Composable，但未连真实群聊会话，未逐区断言弹窗内能力/参数分区内容。
4. **D3-3** 设备侧只挂载两个 `stringResource` 文本节点验证 Compose 资源随 locale 刷新，未整页重挂载设置页；三语 XML 完整性由 JVM 测试（新 key 非空且占位符集合一致）与 ZH 门禁守护。
5. **D3-4** 运行时权限两态由宿主在 instrument 前 `pm grant/revoke` 预置（API 35 上 `pm revoke` 会杀死进程），用例内验证读数和生命周期返回刷新，未真实跳转系统通知设置页；`pm revoke` 后设备权限已恢复为拒绝态，未验证其他权限/的精确初始态。
6. **D3-5** 文本注入为 Compose 测试框架 `performTextInput`，未覆盖真实中文输入法候选词组合、长按选词、撤销、复制粘贴与横竖屏切换。
7. **D3-6** 读图针对 4 张测试样本（徽标样本行、折叠头、高亮行），非全设置页逐页视觉走查；样本中两枚徽标纵向排列，未验证真实设置行在窄宽下的自动换行；字体为皮肤主题字体，未做多字号/大字体无障碍缩放专项读图。
8. **备份迁移设备测试** `RecoveryBackupInstrumentedTest` 为 RB4 阶段结果（`OK (7 tests)`），RB11 收口未重跑（期间未改动相关生产代码）。
9. **其他**：未执行 `git push`；未运行 Gradle lint / 真机 release 包；JVM 全量测试有 2 个既有 skipped 用例与本轮无关。
