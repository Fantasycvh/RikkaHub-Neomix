# 设置治理第二轮（Round-B）：持久化残骸清理与工程收口规划

> **日期**：2026-12-31
> **状态**：**已实施并通过验收（2026-12-31，本地 commit，未 push）**。用户已授权按 RB0–RB11 批次实施并本地分批 commit；`git push` 与任何文档外部提交/发布均未执行。验收报告见 [settings-round-b-acceptance-2026-12-31.md](../verification/settings-round-b-acceptance-2026-12-31.md)，实施验收记录见文末 §11。
> **授权边界**：规划阶段仅被授权本地提交规划文档；后续实施授权来自用户「按最新提交的规划准备实施」指令，全部实施与收口仍只做本地 `git commit`。
> **上游与关联**：[AGENTS.md](../../../AGENTS.md) · [IA-RoundA 规划与验收记录](design-settings-ia-round-a-2026-12-31.md) · [设置全局搜索现行设计](design-settings-search.md) · [会话配置盒方案](design-chat-config-consolidation.md) · [交互卡片方案（T1 §8.4）](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md)

---

## 0. 理解锁定、范围与非目标

### 0.1 为什么做

IA-RoundA（设置分级与适度整合第一轮）只改呈现层归属、分级、文案与搜索索引，刻意把「改字段映射、改默认值、删除持久化残骸、清理持久化旧键回退」留到第二轮（见其 §0.2 与 §12）。本轮（Round-B）聚焦两件**边界清晰、无产品默认值变动**的事：

1. **C：持久化残骸无损清理**——删零消费者的 `developerMode` 字段、用 DataStore V8 原子迁移折叠并清除 `mode_injections` 旧键回退，同时守住 T1 已验收的备份兼容契约。
2. **D：工程治理收口**——把 Round-A 登记 `split` 的 3 个长文件纯搬运拆到 <800；把三个审计脚本的语义缺口按 AGENTS 契约补齐并在真清文案后扩硬编码中文门禁（零基线上调）；用隔离包自动化测试与截图核验闭环 Round-A §9.2 遗留的真机/IME/视觉验收欠账。

### 0.2 纳入与排除（硬边界）

| 纳入本轮 | 明确排除（本轮不做，继续留档） |
|---|---|
| **C**：删 `Settings.developerMode`；DataStore `PreferenceStoreV8Migration` 把 `mode_injections` 折叠进 `prompt_presets` 后删除 `mode_injections` 与 `developer_mode` 两个 Preferences 键，`data_version` 7→8；`RecoverySettings` 临时副本补 V8；codec 去回退 | **A**：`chatInputConfigBox` 回滚开关退役（保留开关与关态 pre-box 分支不动） |
| **D1**：`SettingMcpPage.kt`（1472）、`ChatInput.kt`（896）、`SettingAppearanceTypographyPage.kt`（851）纯抽取到全部 <800，并移除这 3 条已完成的 `split` 台账 | **B**：LoopGuard 4 字段、半截草稿 `RetrySetting` 布尔/字段收敛，`MemoryConsolidationBudget` 裸阈值预设化 |
| **D2**：`audit_docs_status.py --strict` 卡 `L+N`；`audit_longfile.py` 新增 `--baseline` 棘轮并落盘 `longfile_baseline.json`；正则导入导出 23 处 UI 中文 + VM 2 处提示本地化，再把 `assistant/detail`、`components/ui` 纳入 ZH 门禁（零基线上调） | **E**：`taskCenterEnabled` 退役与 IM 四 Tab / 经典抽屉双主壳长期去留 |
| **D3**：在隔离包上用自动化测试覆盖入口一致性、8 组合、三语刷新、权限两态、文本 IME 注入，对两套皮肤深浅色做截图读图核验，出验收报告 | **保留 `enableDiagramRendering` 不动**（见 §1.2 契约红线）；不拆 `ChatPage.kt` / `ChatDrawer.kt` |

### 0.3 通用非功能约束（默认红线）

1. **不改 Schema 与备份契约**：Room `SCHEMA_VERSION` 保持 **94**；`BackupManifest`、`BackupContentFilter` 的 `BackupCategory` 枚举与类别映射不变；除删除 `developerMode` 与 `mode_injections` 两个废弃项外，**不改任何保留字段的默认值、类型、写回目标或继承优先级**。唯一持久化版本变化是 DataStore Preferences `data_version` 从 7 升到 8。
2. **迁移安全**：V8 迁移幂等；在 DataStore 首次读取前由 `DataMigration` 原子提交；畸形旧 JSON **绝不抛异常阻塞启动**（不写新键，回落既有默认值兜底）。
3. **真机隔离**：所有设备测试与权限切换**只在隔离包** `app.androidrik.rikkahub.nativeverification.debug` 执行；测试代码必须带 `assumeTrue` 隔离包名门禁；写设置/权限后用 `finally` 恢复原状。绝不安装、覆盖、启动清数据或修改用户常规包（`app.androidrik.rikkahub`、`app.androidrik.rikkahub.debug`、`me.rerere.rikkahub`）。
4. **报告诚实**：验收报告严格区分「自动化实测通过」「截图读图核验」「`assumeTrue` 跳过」，绝不把跳过或未执行的项写成通过，绝不写成「用户亲手点过」。截图存非跟踪目录，不把大二进制 PNG 提交进 git。
5. **提交纪律**：本地 `git commit`，不 push、不对外发布；P 类纯搬运与行为/i18n/迁移改动分开提交；表征测试先行；重构不改顺序契约。

---

## 1. 现状代码实证（2026-12-31 核实）

### 1.1 `developerMode` 与 `DEVELOPER_MODE` 键

- 字段定义在 [Settings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/Settings.kt)，仅 [SettingsPreferencesCodec.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/SettingsPreferencesCodec.kt) 做 Preferences 写入与读取回填，生产业务代码与 UI **零读取**。
- 键常量 `DEVELOPER_MODE`（`"developer_mode"`）定义在 [PreferencesStore.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt)。
- 依赖它的测试/台账三处（同批改完）：
  1. [RecoveryBackupInstrumentedTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/data/sync/RecoveryBackupInstrumentedTest.kt) 在 `fullArchiveUsesPersistedSettingsAndReplaysCopiedWal` 中向裸 Preferences 写入 `DEVELOPER_MODE = true` 和 `VERSION = 6`，导出恢复包后断言解码出的 `Settings.developerMode == true` 且 `settingsSha256` 匹配——它实际需要的是一个「经 codec 解码进入 `Settings` 并随 `settings.json` 序列化」的持久化透传夹具。
  2. [SettingOwnershipLedger.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/SettingOwnershipLedger.kt) 为 `Settings.developerMode` 登记了 `SettingOwnershipExclusion`。
  3. [SettingOwnershipLedgerTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/SettingOwnershipLedgerTest.kt) 会对每个 `exclusion.fieldPath` 调用 `resolveOwnershipFieldPath(...)`——因此**删除字段与删除排除项必须在同一提交**，否则字段解析断言必败。

### 1.2 为什么保留 `enableDiagramRendering`（T1 契约红线）

- 字段在 [DisplaySettings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt) 标为 `@Deprecated("Native TikZ engine removed in T1; kept only for legacy settings/backup compatibility")`。[PromptAssembly.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt) 中的唯一字符串命中是注释，说明它仅作旧备份/旧 JSON 兼容保留，无代码读取。
- 但 [交互卡片方案 §8.4 不变量 4](../drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) 明文规定「标记为 `@Deprecated` 但**保留序列化与旧备份兼容**」；[SettingLegacyCompatTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/datastore/SettingLegacyCompatTest.kt) 作为这条契约的表征测试，断言旧 JSON 解码后 **`encodeToString` 再导出仍原样带 `enableDiagramRendering`**（round-trip 不变），另有 7 处测试把它当 `copy(...)` 夹具使用。
- 删字段虽然仍能靠 `ignoreUnknownKeys` 读入旧数据，但会推翻已验收的 round-trip 契约。**裁决：保留字段、`@Deprecated`、测试与台账排除项全部不动**（台账排除项中 `Settings.developerMode` 那条删掉即可，保留 `enableDiagramRendering` 那条）。

### 1.3 `mode_injections` 回退与迁移基础设施

- `SettingsPreferencesCodec` 的 `promptPresets` 解码顺序为：新键 `PROMPT_PRESETS`（`"prompt_presets"`）优先 → 旧键 `MODE_INJECTIONS`（`"mode_injections"`）回退包装（`JsonInstant.decodeFromString<List<PromptInjection.ModeInjection>>(it).asSinglePreset()` 外包一层 `listOf`）→ 默认 `listOf(DEFAULT_MODE_INJECTIONS.asSinglePreset())`；随后统一跑 `migrateSeedPresetEntries`。写入只落新键。
- [Assistant.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt) 中 `asSinglePreset(name: String = ""): PromptPreset` **返回单个 `PromptPreset`**（`PromptPreset(name = name, entries = this)`），所以完整列表表达式必须是 `listOf(entries.asSinglePreset())`（codec 代码即如此）。
- 由于「写入只落新 key」，从未触发过设置写入的老用户本地可能**只有 `mode_injections` 而没有 `prompt_presets`**。直接删回退不迁移会丢失其自定义注入。备份 JSON 侧无需重做：[SettingsJsonMigrator.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/migration/SettingsJsonMigrator.kt) 的 V5 已经把 `modeInjections` 转成 `promptPresets` 并 `remove("modeInjections")`。
- `asSinglePreset` 的等价纯转换结果在 codec 每次读入后还会经过 `migrateSeedPresetEntries`（种子升级）——V8 迁移**只做与旧回退完全相同的包装写入**，不在迁移器里额外跑种子升级，保留 codec 原有的读取时种子迁移行为，避免顺序耦合。
- `data_version` 当前最新为 **7**（[PreferenceStoreV7Migration.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/migration/PreferenceStoreV7Migration.kt) 写 `VERSION = 7`，`shouldMigrate` 为 `VERSION < 7`）。`JsonInstant`（[Json.kt](../../../app/src/main/java/app/androidrik/rikkahub/utils/Json.kt)）配置为 `ignoreUnknownKeys = true` 且 `encodeDefaults = true`。
- **Recovery 隐蔽耦合点**：[RecoverySettings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/RecoverySettings.kt) 的 `readForBackup()` 会把设置文件复制到 `cacheDir` 临时副本并用 `withStore(copy, migrations)` 解码，其迁移列表**只含 V1–V5**（注释说明刻意跳过 V6 以免移动数据库引用），用完在 `finally` 删除临时副本。若 codec 删掉 `mode_injections` 回退，极端时序下（升级后尚未初始化主 `SettingsStore` 就进安全模式）临时副本仍存旧键，不补 V8 就会在安全模式备份中丢旧注入。`writeRestored` 通过 `writeSettingsToPreferences` 直接写完整 `Settings`（含 `PROMPT_PRESETS`），无需迁移器。

### 1.4 三个长文件的函数块实测

| 文件 | 当前行数（基线 `b9c99b12b3`） | 已核实的函数/区块边界与依赖 |
|---|---|---|
| [SettingMcpPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingMcpPage.kt) | 1472（1517） | `McpServerItem`、`McpServerConfigModal`、`McpCommonOptionsConfigure`（约 488 行）、`McpToolsConfigure` / `McpSkillsConfigure` / `McpToolCard`（三者连续相邻约 225 行）、`isValidMcpName`（被 `McpCommonOptionsConfigure` 与 `McpServerConfigModal` 共用）、`parseMcpServersFromJson`、`McpImportModal`（调用 `parseMcpServersFromJson`）。无其它顶层私有类/常量块。 |
| [ChatInput.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt) | 896（899） | `resolveComposerMaxLines`（`internal`，被 `ChatInteractionUpgradeTest` 直接 import）与 `TextInputRow`（`private` 顶层函数，9 个形参，第一个参数为 `state: ChatInputState`，无外层局部变量闭包捕获）相邻排在文件末尾。共享 `TextFieldState` 在 `state` 内由宿主管理。 |
| [SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt) | 851（860） | 单页 `Column(Modifier.verticalScroll(...).imePadding())` 内联各 `CardGroup`。字体与字号段（含两行 `remember` 草稿值 `draftCodeSp`/`draftTermSp` 及带 `SettingAppearanceTypography.top` 锚点的第一张 `CardGroup`）共约 249 行，内部只用普通局部变量 `displaySetting` / `appearance` / `chatFontFamily` / `fontPickerLauncher` / `updateAppearance` / `updateDisplaySetting`；缩放卡、密度折叠、导出两组均在其后，导出两组内联块合计仅约 75 行。 |

### 1.5 审计脚本与 ZH 超基线实测

- `audit_longfile.py`（[audit_longfile.py](../../../scripts/audit_longfile.py)）：`--fail-on-new` 现为「只要有 pending 就 exit 1」，故当前 44 个存量 pending 下恒失败。自测脚本 [test_audit_longfile.py](../../../scripts/test_audit_longfile.py) 现有 **13** 用例通过。
- `audit_docs_status.py`（[audit_docs_status.py](../../../scripts/audit_docs_status.py)）：`--strict` 现只在 `L > 0` 时 exit 1；而 [AGENTS.md](../../../AGENTS.md) 明文规定「`L` and `N` must end at zero; `P` must be triaged」。自测脚本 [test_audit_docs_status.py](../../../scripts/test_audit_docs_status.py) 现有 **19** 用例通过。
- `audit_hardcoded_zh.py`（[audit_hardcoded_zh.py](../../../scripts/audit_hardcoded_zh.py)）：
  - `SRC_ROOT = app/src/main/java`；`GATED_PREFIX` 为单一路径前缀（`.../ui/pages/setting/`），仅在本文件内使用。`gated` 文件按 `n > baseline.get(path, 0)` 判定 `regressions`，`--strict` 有 `regressions` 才 exit 1；豁免来自 `gate_exempt` 数组（见 [hardcoded_zh_exceptions.json](../../../scripts/hardcoded_zh_exceptions.json)），基线文件为 [hardcoded_zh_baseline.json](../../../scripts/hardcoded_zh_baseline.json)。当前无 `test_audit_hardcoded_zh.py`。
  - **CI 正在调用**：`.github/workflows` 中 [daily-build.yml](../../../.github/workflows/daily-build.yml) 与 [release.yml](../../../.github/workflows/release.yml) 均执行 `python3 scripts/audit_hardcoded_zh.py --format json --strict`（`audit_longfile` / `audit_docs_status` 在 `.github` 无调用）。因此 ZH 的 `--strict` 调用签名与 JSON 字段名必须保持兼容，且改完当前代码树必须 exit 0。
  - 只读干跑（对照现有文件基线，不冲洗基线）：全仓非豁免目录有 **30** 个文件超旧基线，说明不能直接把 `--strict` 无差别扩到全仓；分目录实测：
    - `ui/pages/setting/`：0 回归；
    - `ui/components/ui/`：命中中文文件 1 个，**0** 回归；
    - `ui/pages/chat/`：命中中文文件 5 个，0 回归（本轮未选扩它）；
    - `ui/components/ai/`：有 1 个回归（`SlashCommandParser.kt` 36 vs 24，本轮不扩该目录）；
    - `ui/pages/assistant/detail/`：命中中文文件 4 个，**4 个回归**：
      - [AssistantDetailVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailVM.kt)：16 vs 基线 15（`require` 消息及 1 个定时任务标题）；
      - [AssistantPromptContentSection.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptContentSection.kt)：3 vs 0（`Text("导入 JSON")`、`Text("导出全部 JSON")`、说明文案，全是 UI）；
      - [AssistantRegexEditor.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantRegexEditor.kt)：1 vs 0（`Text("导出 JSON")`）；
      - [AssistantRegexFileActions.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantRegexFileActions.kt)：19 vs 0（Toast 与 Dialog 文案 19 处，且 `showError(error, operation: String = "导入")` 用 `operation == "导入"` 中文字面量做导入/导出分支判断，另有 `error("...")` 中文消息被拼进 Toast）。
    - 即后三个文件共 **23 处用户可见 UI 中文**在英文 locale 下也会原样显示，属于真实 i18n 缺陷，应在扩门禁前真清掉而非写进基线。

---

## 2. C 详细设计：DataStore V8 原子迁移与字段清理

### 2.1 V8 内部映射纯函数 `foldLegacyModeInjections`

在新建的 `PreferenceStoreV8Migration.kt` 中定义包内可见纯函数（`internal`），专供 V8 `migrate` 调用；RB0 表征测试不依赖它，而是直接对现有 codec 解码器实测迁移前输出快照：

```kotlin
internal fun foldLegacyModeInjections(raw: String?): List<PromptPreset>? {
    if (raw == null) return null
    return runCatching {
        listOf(
            JsonInstant.decodeFromString<List<PromptInjection.ModeInjection>>(raw).asSinglePreset(),
        )
    }.getOrNull()
}
```

- 语义与现行回退完全一致：`raw == null` 或解析异常返回 `null`（调用方回落默认），成功时返回 `listOf(PromptPreset(name = "", entries = decodedList))`，保留条目顺序、`id`、内容与空列表 `[]`（空列表返回 `listOf(PromptPreset(name="", entries=emptyList()))`，**不是 `null`**，不会误回填默认预设）。
- 该纯函数与现行 codec 回退的转换表达式逐字等价（`listOf(decode<List<ModeInjection>>(raw).asSinglePreset())`），唯一差别是把异常捕获收敛为返回 `null` 供迁移层安全回落。V8 `migrate` 通过它产出要写入 `PROMPT_PRESETS` 的对象；codec 在 C 提交中删除旧回退后不再调用它。RB0 的表征测试记录的是**现有 codec 真实解码输出**的快照，RB4 只需验证 V8 迁移后的解码结果与该快照完全一致。

### 2.2 `PreferenceStoreV8Migration` 规则

新建 `data/datastore/migration/` 下的 `PreferenceStoreV8Migration.kt`（`internal class PreferenceStoreV8Migration : DataMigration<Preferences>`，结构仿 V7）：

- `shouldMigrate(currentData)`：`(currentData[SettingsStore.VERSION] ?: 0) < 8`。
- `migrate(currentData)`：
  1. `val prefs = currentData.toMutablePreferences()`
  2. 若 `prefs[SettingsStore.PROMPT_PRESETS] == null`：调用 `foldLegacyModeInjections(prefs[SettingsStore.MODE_INJECTIONS])`；返回值非 null 时写入 `prefs[SettingsStore.PROMPT_PRESETS] = JsonInstant.encodeToString<List<PromptPreset>>(folded)`。返回 null（旧键缺失或畸形）则**不写新键**。
  3. 若 `prefs[PROMPT_PRESETS]` 原本非 null（即使内容是字符串 `"[]"` 显式空列表）：**完全不碰新键值**。
  4. 无条件执行 `prefs.remove(SettingsStore.MODE_INJECTIONS)` 与 `prefs.remove(SettingsStore.DEVELOPER_MODE)`。
  5. `prefs[SettingsStore.VERSION] = 8`。
  6. 返回 `prefs.toPreferences()`。
- `cleanUp()`：`Unit`。
- **幂等性**：第二次执行时 `VERSION == 8`（`shouldMigrate` 为 false）；即使直接调 `migrate` 两次，旧键已不在、新键已写入且保留原值，结果完全一致。

### 2.3 同提交原子联动清单（C 提交内一次完成）

1. `Settings.kt`：删除 `val developerMode: Boolean = false`（已核实除 codec 外无显式 `developerMode =` 构造传参）。
2. `SettingsPreferencesCodec.kt`：
   - 删除写 `preferences[DEVELOPER_MODE] = ...` 与读 `developerMode = ...` 两行；
   - `promptPresets` 解码改为 `preferences[PROMPT_PRESETS]?.let { JsonInstant.decodeFromString<List<PromptPreset>>(it) } ?: listOf(DEFAULT_MODE_INJECTIONS.asSinglePreset())`，随后照旧 `migrateSeedPresetEntries(decodedPresets) ?: decodedPresets`；
   - 删除本文件内旧回退代码与相关注释。删回退后 codec 对 `PROMPT_PRESETS` 反序列化失败的容错沿用现有外层 `SettingsStore` resilience 机制，不新增异常吞咽层。
3. `PreferencesStore.kt`：删除 `DEVELOPER_MODE` 与 `MODE_INJECTIONS` 两个键常量；`migrations` 列表末尾追加 `PreferenceStoreV8Migration()`（排在 V7 之后）。
4. `RecoverySettings.kt`：在 `readForBackup()` 的 `migrations` 列表末尾追加 `PreferenceStoreV8Migration()`，**不加 V6、V7**。补充注释说明：V8 只做设置键转换与版本号自写、不依赖 V6/V7 的数据库或正则变更，作用对象是 `finally` 删除的临时副本，不影响正式库与离线数据库配对。`largeFields()`、`resetField()`、`writeRestored()` 保持原样。
5. `SettingOwnershipLedger.kt`：删除 `fieldPath == "Settings.developerMode"` 的 `SettingOwnershipExclusion`；保留 `DisplaySetting.enableDiagramRendering` 排除项。同步修改注释中「本轮不删字段」的过时表述。

### 2.4 测试与夹具更新清单

- **RB0 先行表征测试提交**：
  - **RB0 严格不改任何生产源码**，新增纯 JVM 测试 `ModeInjectionLegacyFallbackCharacterizationTest`：构造只含旧键 `mode_injections` 的 `Preferences`（用 `SettingsStore.MODE_INJECTIONS` 键写入序列化后的 `List<PromptInjection.ModeInjection>`，或用字面量 key `stringPreferencesKey("mode_injections")` 以便 RB4 删除常量后测试源码仍能编译——**测试内使用字面量 key 最稳**），通过 `with(SettingsStore) { flowOf(prefs).decodeSettings().first() }` 调现有解码入口，断言迁移前 `promptPresets` 的精确快照（非默认条目时包装为单个 `PromptPreset(name="")`、`entries` 的 `id` 与顺序和原列表逐一相等；空列表 `[]` 时为 1 个空预设而非默认预设；无旧键时回落默认）。到 RB4 C 提交时，**保留上述全部断言不动**，并**追加**「对同一 `prefs` 调用 `PreferenceStoreV8Migration().migrate(prefs)` 得到迁移后 `Preferences` 再经 `decodeSettings()` 解码，其 `promptPresets` 与 RB0 快照相等」的等价验证（测试中的键引用始终用 `stringPreferencesKey("mode_injections")` 字面量而不引用将被删除的 `SettingsStore.MODE_INJECTIONS` 常量，因此 RB4 删常量时测试无需为编译改字）。
  - 同时把现有直接依赖 codec 旧回退分支的单元测试找出来在 RB4 中改为「V8 迁移后读取」等价断言。
- **RB4 C 提交内新增/更新的测试**：
  - `PreferenceStoreV8MigrationTest.kt`（纯 JVM 可测 `migrate`/`shouldMigrate`）：
    1. 仅旧键非空列表 → `PROMPT_PRESETS` 被写入单元素列表、其 `entries` 与原列表 `id`/顺序/字段逐一相等；旧键删除；`VERSION == 8`；与迁移前 `decodeSettings` 的 `promptPresets` 相等。
    2. 仅旧键为 `[]`（空列表 JSON） → 新键为**一个** `entries` 为空的预设（与旧回退一致，不回填默认学习模式条目）；旧键删除。
    3. 新旧键同时存在且值不同 → **新键原样保留**，旧键删除（`PROMPT_PRESETS` 字符串逐字未变）。
    4. 新键为 `"[]"`（显式空容器 `List<PromptPreset>` 空 JSON 数组）且旧键非空 → 新键字符串原样保留不被覆盖，`decodeSettings()` 解出的 `promptPresets` 为 `emptyList()`，且与「迁移前直接对该 `prefs` 调 `decodeSettings()` 的结果」完全相等；旧键删除。
    5. 畸形旧 JSON（非法 JSON 串 / 非 ModeInjection 结构）→ `migrate` **不抛异常**、不写 `PROMPT_PRESETS`、两个旧键仍被清除、`VERSION == 8`；随后经 codec 读取落回默认 `promptPresets`。
    6. 无旧键也无新键（全新安装）→ 不写新键、删键幂等、`VERSION` 升到 8；连续执行两次 `migrate` 结果 `equals` 相等；`shouldMigrate` 对 `VERSION` 0 / 7 为 true，对 8 为 false。
    7. 真实 DataStore 文件测试（仿照 [AssistantRegexMigrationTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/datastore/migration/AssistantRegexMigrationTest.kt) 中 V7 的真实存储测试写法）：用真实 `PreferenceDataStoreFactory` 先写入 `VERSION = 7` 与旧 `mode_injections` 键数据，再挂含 V8 的迁移列表重新打开 DataStore，验证自动升级到 `VERSION == 8` 且读出的 `promptPresets` 值正确。
  - 更新 `RecoveryBackupInstrumentedTest` 中现有的 `fullArchiveUsesPersistedSettingsAndReplaysCopiedWal` 测试（**不改方法名**）：把裸写入 `it[SettingsStore.DEVELOPER_MODE] = true` 换成写 `it[SettingsStore.THEME_ID] = "fixture-theme-id"`（已核实 codec 将 `THEME_ID` 读写映射到 `Settings.themeId`；保留初始 `VERSION = 6` 以覆盖旧版本设置文件进入恢复导出的场景）。把 `.developerMode` 断言改为 `themeId == "fixture-theme-id"`，并保留 `manifest.settingsSha256 == sha256Hex(settingsBytes)` 与数据库 WAL 重放原断言；再补一条断言确认恢复导出过程中 `RecoverySettings` 只在临时副本上迁移，不修改原设置文件字节（比较导出前后原 `settingsFile` 的字节哈希与已保存的 `originalSettings` 一致）。
  - 在现有 `SettingsJsonMigrator` 相关测试文件中补一条用例：含 `"developerMode":true`、`"enableDiagramRendering":false` 及旧 `"modeInjections"` 的备份 JSON 经 `SettingsJsonMigrator.migrate` 与 `Settings` 解码后：旧 `modeInjections` 转为 `promptPresets`、`developerMode` 与 `enableDiagramRendering` 作为未知键被 `ignoreUnknownKeys` 忽略而不报错（`enableDiagramRendering` 自身在 `DisplaySetting` 层级由 round-trip 测试覆盖，本条只验整份旧备份含未知字段不炸）。

### 2.5 C 的回滚安全性证明（无需回滚用户数据）

C 代码提交若需回滚，直接 `git revert` 该提交即可：

- DataStore 迁移器链（V1–V7）的 `shouldMigrate` 均为 `VERSION < N`，旧版代码读到 `data_version = 8` 会**全部跳过迁移**，直接按原键读取。
- 用户的注入数据已被 V8 正确写入新键 `prompt_presets`；旧版 codec 本来就是「`PROMPT_PRESETS` 优先于 `MODE_INJECTIONS`」，所以回退旧版后依然读到正确数据，即使 `mode_injections` 已被删掉也不受影响。
- `developer_mode` 键已删，旧版 codec 读 `preferences[DEVELOPER_MODE] == true` 得 `false`，而该字段在旧版也没有任何运行时/UI 消费者，**零影响**。
- 边界声明：上述保证适用于支持 `promptPresets` 的版本之间的回退（V8 前后），不承诺回退到引入 `PROMPT_PRESETS` 之前的远古版本。

---

## 3. D1 详细设计：三个 `split` 文件纯搬运拆到 <800

### 3.1 通用执行纪律

- 所有新伴生文件与被抽文件放**同一 package**，仅将 `private fun` 改为 `internal fun`（原本 `internal` 的保持 `internal`），使既有按包名 import 的测试与调用零改动。
- **函数体逐字平移**，不修改任何条件、循环、回调顺序、`Modifier` 链或 `remember` 顺序与初始化器；仅整理文件 `import`（删除不再使用的 import 时**显式保留 `getValue`/`setValue` 等 `by` 委托或运算符隐式调用的 import**）。
- `longfile_decisions.json` 中这 3 条 `split` 的移除**不放在任何纯搬运提交里**，统一放到 RB10 台账提交。
- 新文件命名使用确定的 ASCII 文件名，不使用带后缀的临时类名。

### 3.2 `SettingMcpPage.kt`：3 个独立纯搬运子提交

目标：宿主从 1472 行降至 **约 665 行**（目标 <800），三个伴生文件均 <800。实施时按下列顺序逐批提交，每批只含本批新文件 + 宿主删除该块与未用 import：

1. **MCP-P1 → `McpToolsSection.kt`**（同包 `ui/pages/setting/`）
   - 平移函数：`McpToolsConfigure`、`McpSkillsConfigure`、`McpToolCard`（三者连续相邻，约 225 行），全部改为 `internal`。
   - 宿主剩余的 `McpServerConfigModal` 通过同包调用 `McpToolsConfigure` / `McpSkillsConfigure`，参数与顺序不变。本批后宿主约 1240 行（仍在下降途中，终批后达标）。
2. **MCP-P2 → `McpCommonOptionsSection.kt`**
   - 平移函数：`McpCommonOptionsConfigure`（约 488 行）与纯校验函数 `isValidMcpName`（两者一并放此文件，`isValidMcpName` 改为 `internal` 供宿主内 `McpServerConfigModal` 同包调用）。
   - 本批结束后宿主即降至约 750 行（已 <800）。
3. **MCP-P3 → `McpImportSection.kt`**
   - 平移函数：`parseMcpServersFromJson`（改 `internal`）与 `McpImportModal`（改 `internal`）。`parseMcpServersFromJson` 当前无外部 import 测试，同包 `internal` 不改变可见范围外溢。
   - 宿主保留 `SettingMcpPage` 列表装配、`McpServerItem` 与 `McpServerConfigModal` 壳及状态弹窗宿主，预期约 665 行。

### 3.3 `ChatInput.kt`：1 个纯搬运提交

新建同包伴生 `ChatInputTextRow.kt`（package `app.androidrik.rikkahub.ui.components.ai`）：
- 平移 `resolveComposerMaxLines`（`internal` 原样，保证 `ChatInteractionUpgradeTest` 的 `import app.androidrik.rikkahub.ui.components.ai.resolveComposerMaxLines` 无需改动继续通过）与紧邻的 `TextInputRow`（`private`→`internal`）。
- `TextInputRow` 是顶层函数，签名 9 个参数原样保留：`state: ChatInputState`、`completionProviders: List<ChatCompletionProvider>`、`onExecuteSlashCommand: (SlashCommandCall) -> Unit`、`onSendMessage: () -> Unit`、`hasPendingInteraction: Boolean = false`、`imeVisible: Boolean = false`、`showEditKeepFollowing: Boolean = false`、`editKeepFollowing: Boolean = true`、`onEditKeepFollowingChange: (Boolean) -> Unit = {}`。
- **IME 红线**：`TextInputState` 与共享 `TextFieldState` 的创建、`ChatInputState` 装配、`remember` 调用点、`ChatInput` 内对 `TextInputRow(...)` 的调用位置与实参全部一字不改；`TextInputRow` 函数体内所有 `TextField` 参数与 `Modifier` 链原样平移；不做任何局部状态提升/下沉。
- 完成后 `ChatInput.kt` 预期约 **685 行**（896 − 约 206 − 5 行 helper + 少量调用/import 差，实测目标 <720），伴生文件约 260 行，均 <800。

### 3.4 `SettingAppearanceTypographyPage.kt`：1 个抽取提交

不抽导出两组内联块（仅约 75 行，抽后宿主约 782 行，离 800 只有约 18 行余量，后续维护易反弹）。改为把 `Column` 内联的**字体与字号整段**抽成同包新文件 `TypographyFontSection.kt` 中的函数：

- 新签名：

```kotlin
@Composable
internal fun TypographyFontSection(
    displaySetting: DisplaySetting,
    appearance: ChatAppearance,
    chatFontFamily: FontFamily,
    onRequestCustomFont: () -> Unit,
    updateAppearance: ((ChatAppearance) -> ChatAppearance) -> Unit,
    updateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
)
```

- 搬入函数体的内容（原 `Column` 内字体块）：
  - `persistedCodeSp`、`draftCodeSp`（`remember(persistedCodeSp)` 原样）、`terminalSkin`、`skinTypographyRatio`、`persistedTermOverride`、`effectiveTermSp`、`draftTermSp`（`remember(effectiveTermSp)` 原样）、`terminalPreviewColors` 等变量声明原样搬入；
  - 第一张 `CardGroup`（`modifier = Modifier.settingAnchor("SettingAppearanceTypography.top").padding(horizontal = 8.dp)`）整块逐字搬入；
  - 仅将块内对局部 `fontPickerLauncher.launch(...)` 的直接调用替换为 `onRequestCustomFont()`（在宿主传入 `onRequestCustomFont = { fontPickerLauncher.launch(CustomFontMimeTypesUI) }`，保持调用时机与参数完全一致）；`appearance`、`chatFontFamily`、`updateAppearance`、`updateDisplaySetting`、`displaySetting` 由形参直接提供，块内其余代码一字不改。
- 类型说明：`ChatAppearance` 类型按宿主 `rememberChatAppearance(displaySetting)` 的现有 import 引用（与宿主同包或 import 该类），`FontFamily` 为 `androidx.compose.ui.text.font.FontFamily`（`rememberChatFontFamily` 返回类型）。
- 宿主原位置改为单行 `TypographyFontSection(...)` 调用（6 个实参按上述签名传入）。缩放卡 `typography.ui_scale`、密度折叠 `typography.card_density`、导出卡 `typography.export_model` 等所有 `anchorId`、`foldId` 原样不动；CompositionLocal（`LocalAppSkin`、`LocalSettingAnchorRegistry`、`LocalActiveSettingAnchorHighlight`）自动穿透子函数，不需新增参数。
- 完成后宿主预期约 **610–620 行**（<800，余量 >170 行），`TypographyFontSection.kt` 约 290 行（<800）。

### 3.5 先行表征测试（RB0 的一部分，不改生产代码）

新增一个源码契约测试（如 `SettingsRoundBPExtractionContractTest.kt`），在抽取前跑绿，抽取后由测试内的自适应判断检查落点且全绿，无需改动测试源码：

- 读取宿主源码与（若已存在）对应伴生文件源码合并分析：
  - 断言每个被抽函数定义（`fun McpToolsConfigure(`、`fun McpCommonOptionsConfigure(`、`fun TextInputRow(` 等）在合并源码中**恰好出现 1 次**；
  - 抽取前断言块在宿主内存在且顺序满足契约；若对应伴生文件已存在，则额外断言**伴生文件行数 <800 且宿主行数 <800**、宿主不再声明被抽函数但仍有调用（`Mcp` 各批、`TextInputRow(`、`TypographyFontSection(`）；
  - 断言 `TextInputRow` 块内仍含 `resolveComposerMaxLines(` 且函数签名参数列表原样；`Typography` 宿主中 `TypographyFontSection(` 调用位置在 `typography.ui_scale` 与 `foldId = "typography.card_density"` 之前；MCP 宿主中 `isValidMcpName(` 仍被 `McpServerConfigModal` 引用（若定义在伴生文件则合并检查唯一声明）。

---

## 4. D2 详细设计：门禁脚本与 ZH 清零扩围

### 4.1 `audit_docs_status.py`

- 退出码逻辑改为：

```python
if "--strict" in flags and (counts["L"] or counts["N"]):
    return 1
return 0
```

- 更新 docstring 中关于 `--strict` 的说明为：「`--strict`：出现 L 或 N 类即 exit 1（AGENTS 契约要求 L、N 为 0）；P 仅报告供人工 triage」。JSON 输出格式不变。
- `test_audit_docs_status.py`（现 19 用例）新增 ≥3 用例，分别通过临时目录构造 `N` 越界（写一个真实行数不足的 `.kt` 文件与 `:9999` 反引号引用）与 `P` 路径不存在场景，用 `subprocess` 或 `main()` 断言退出码：
  1. 仅 `N > 0` 时 `--strict` → exit 1，无 `--strict` → exit 0；
  2. 仅 `P > 0` 时 `--strict` → exit 0；
  3. `L=P=N=0` 时 `--strict` → exit 0（补全回归三角）。

### 4.2 `audit_longfile.py`

- 参数解析：手写解析器 `value_opts` 增加 `"--baseline": "baseline"` 和 `"--write-baseline": "write_baseline"` 两个取值选项；校验以下非法组合并 `sys.stderr` 报错返回 **exit 2**（用法错误）：
  - `--write-baseline` 与 `--fail-on-new` 同传；
  - `--write-baseline` 与 `--baseline` 同传；
  - 传了 `--baseline` 但未传 `--fail-on-new`（防止误以为生效而实际没校验）。
- **旧语义保留**：`--fail-on-new` 且未传 `--baseline` 时，维持「存在任何 pending 即返回 1」，不改现有 `test_audit_longfile.py` 用例的期望。
- **`--write-baseline <path>`**：用与正常输出一致的扫描结果生成 JSON 后写入 `<path>`（`ensure_ascii=False, indent=2` + 末尾换行），随后输出正常摘要并返回 **0**（即使当前有 pending，因为这是显式生成基线的动作）。格式：

```json
{
  "version": 1,
  "threshold": 800,
  "pending": ["app/.../Foo.kt"]
}
```

  `pending` 列表排序；绝不读取或写入 `longfile_decisions.json`。
- **`--fail-on-new --baseline <path>`**（fail-closed 棘轮）：
  - 若基线文件不存在、不是合法 JSON、不是 dict、`version != 1`、`pending` 非字符串数组、或 `threshold` 不等于当前生效的 `--threshold`（默认 800）→ 打印明确原因到 stderr 并返回 **1**。
  - 计算 `added = sorted(current_pending_set - baseline_pending_set)`。若 `added` 非空 → 输出新增 pending 文件列表到 stderr 并返回 **1**；若 `added` 为空（现有 pending 有减少或不变均可）→ 通过，正常走返回码 0。
- **正式基线文件 `longfile_baseline.json`**：不在 RB1 提前生成，而是在 RB10（D1 三个文件全部 <800 且 3 条 `split` 已从 `longfile_decisions.json` 移除）之后执行 `python scripts/audit_longfile.py --write-baseline scripts/longfile_baseline.json` 生成并随 RB10 提交。预期其中 `pending` 仍是当前 **44** 个未裁决文件（拆分的 3 个原本就是 `split` 而非 `pending`）。
- 同步在 `AGENTS.md` 周度审计第 2 条的 `--fail-on-new` 说明处补准确命令：`python scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json`（并说明不带 `--baseline` 的旧模式仍是全零 pending）。该 AGENTS 单行更新放在 RB1，但 `longfile_baseline.json` 在 RB1 尚未存在——为避免 RB1 提交内 AGENTS 引用临时不存在的文件造成困惑，把 AGENTS 这一句更新放到 **RB10**（与 `longfile_baseline.json` 同提交落地）。本规划定稿时 `audit_docs_status` 不扫未提及的 AGENTS 新增文字，实施期 RB1 不动 AGENTS。
- `test_audit_longfile.py`（现 13 用例）新增 ≥6 用例：① `pending` 是基线子集时 `--fail-on-new --baseline` exit 0；② 出现 1 个新 pending 时 exit 1；③ 不传 baseline 时 `--fail-on-new` 遇存量 pending 仍 exit 1；④ 基线文件不存在 / `version` 不符 / `threshold` 不符均 exit 1；⑤ `--write-baseline` 在有 pending 时 exit 0、写出的 JSON 字段正确且不修改 `longfile_decisions.json`；⑥ 非法参数组合（`--write-baseline` 配 `--fail-on-new`、只传 `--baseline` 不传 `--fail-on-new`）exit 2。

### 4.3 ZH 文案清零与 `RegexFileOperation` 分支修复（RB2，独立功能/i18n 提交）

**改动文件**：`AssistantPromptContentSection.kt`、`AssistantRegexEditor.kt`、`AssistantRegexFileActions.kt`、`AssistantDetailVM.kt`、`di/ViewModelModule.kt`、`res/values/strings.xml`、`res/values-zh/strings.xml`、`res/values-zh-rTW/strings.xml`，以及新增 JVM 单测。不动任何 `strings` 基线与豁免文件，不动脚本。

#### （1）20 个新字符串 key 三语定稿（位置参数规范）

| key | en（`values/`） | zh（`values-zh/`） | zh-rTW（`values-zh-rTW/`） |
|---|---|---|---|
| `regex_import_json` | Import JSON | 导入 JSON | 匯入 JSON |
| `regex_export_json` | Export JSON | 导出 JSON | 匯出 JSON |
| `regex_export_all_json` | Export all JSON | 导出全部 JSON | 匯出全部 JSON |
| `regex_import_export_hint` | Supports a single SillyTavern script or an array; imports append with deduplication, and exports include only rules of the current assistant. | 支持 SillyTavern 单条脚本或数组；导入追加并去重，导出仅包含当前助手的规则。 | 支援 SillyTavern 單條腳本或陣列；匯入追加並去重，匯出僅包含當前助手的規則。 |
| `regex_file_export_failed` | Regex export failed: %1$s | 正则脚本导出失败：%1$s | 正則腳本匯出失敗：%1$s |
| `regex_file_unknown_error` | Unknown error | 未知错误 | 未知錯誤 |
| `regex_file_invalid_request` | Request is no longer valid. Please import or export again. | 操作已失效，请重新导入/导出 | 操作已失效，請重新匯入/匯出 |
| `regex_file_select_json_required` | Please select a JSON file | 请选择 JSON 文件 | 請選擇 JSON 檔案 |
| `regex_file_read_failed` | Cannot read the selected file | 无法读取所选文件 | 無法讀取所選檔案 |
| `regex_file_open_target_failed` | Cannot open the target file | 无法打开目标文件 | 無法開啟目標檔案 |
| `regex_file_too_large` | File exceeds the 4 MiB limit | 文件超过 4 MiB 限制 | 檔案超過 4 MiB 限制 |
| `regex_file_imported_toast` | Imported %1$d regexes, skipped %2$d | 已导入 %1$d 条正则，跳过 %2$d 条 | 已匯入 %1$d 條正則，跳過 %2$d 條 |
| `regex_file_saved_toast` | Regex scripts saved | 正则脚本已保存 | 正則腳本已儲存 |
| `regex_file_import_done_title` | Regex import complete | 正则导入完成 | 正則匯入完成 |
| `regex_file_import_done_summary` | %1$d added, %2$d duplicates or skipped | 新增 %1$d 条，重复或跳过 %2$d 条 | 新增 %1$d 條，重複或跳過 %2$d 條 |
| `regex_file_warnings_header` | Warnings (%1$d): | 警告（%1$d 条）： | 警告（%1$d 條）： |
| `regex_file_warnings_omitted` | %1$d additional warnings omitted | 其余 %1$d 条警告已省略 | 其餘 %1$d 條警告已省略 |
| `regex_file_got_it` | Got it | 知道了 | 知道了 |
| `memory_followup_task_title` | Follow-up · %1$s | 跟进 · %1$s | 跟進 · %1$s |
| `memory_followup_future_time_required` | Please choose a future follow-up time | 请选择未来的跟进时间 | 請選擇未來的跟進時間 |

同时复用既有 key：`R.string.export_import_failed`（en `Import failed: %s` / zh `导入失败：%s` / zh-rTW `匯入失敗：%s`），用 `context.getString(R.string.export_import_failed, detail)` 传入参数正常工作，无需修改该既有资源。所有新 key 用位置参数 `%1$s`/`%1$d`/`%2$d`，在 `strings.xml` 中写入时不含未转义的裸 `&` 或单引号（上表文本均无裸 `&`/单引号）。

#### （2）`AssistantRegexFileActions.kt` 精确改法（19 → 0）

1. 新增两个文件级类型（`internal`，便于同模块 JVM 测试访问）：
   - `internal enum class RegexFileOperation { IMPORT, EXPORT }`（使用时在 `AssistantRegexFileActions.kt` 内部以 `private` 或 `internal` 声明均可，测试若引用则 `internal`）。
   - `internal class RegexFileTransferException(@StringRes val messageRes: Int) : Exception()`。
2. `showError` 改为：

```kotlin
fun showError(error: Throwable, operation: RegexFileOperation = RegexFileOperation.IMPORT) {
    val detail = when (error) {
        is RegexFileTransferException -> context.getString(error.messageRes)
        else -> error.message ?: context.getString(R.string.regex_file_unknown_error)
    }
    val message = when (operation) {
        RegexFileOperation.IMPORT -> context.getString(R.string.export_import_failed, detail)
        RegexFileOperation.EXPORT -> context.getString(R.string.regex_file_export_failed, detail)
    }
    currentToaster.show(message = message, type = ToastType.Error)
}
```

   所有原 `showError(error, operation = "导出")` 改为 `showError(error, operation = RegexFileOperation.EXPORT)`，默认参数调用改为 `IMPORT`。
3. 异常抛点替换：
   - 非 `.json` 后缀：`throw RegexFileTransferException(R.string.regex_file_select_json_required)`；
   - 打不开输入流：`throw RegexFileTransferException(R.string.regex_file_read_failed)`；
   - 打不开输出流：`throw RegexFileTransferException(R.string.regex_file_open_target_failed)`；
   - `readUtf8Bounded` 超限：`throw RegexFileTransferException(R.string.regex_file_too_large)`（把 `error(...)` 换掉，函数体其余逻辑不动）。
4. 其余文案替换：
   - `showInvalidRequest()` 里 Toast 用 `context.getString(R.string.regex_file_invalid_request)`；
   - 导入成功 Toast 用 `context.getString(R.string.regex_file_imported_toast, merge.added, imported.skipped + merge.skipped)`；
   - 导出成功 Toast 用 `context.getString(R.string.regex_file_saved_toast)`；
   - 导入结果 `AlertDialog` 在 Composable 中用 `stringResource`：`title = { Text(stringResource(R.string.regex_file_import_done_title)) }`；摘要行 `Text(stringResource(R.string.regex_file_import_done_summary, report.merge.added, report.imported.skipped + report.merge.skipped))`；警告头 `Text(stringResource(R.string.regex_file_warnings_header, report.imported.warnings.size))`；省略行 `Text(stringResource(R.string.regex_file_warnings_omitted, report.imported.warnings.size - MAX_WARNING_LINES))`；按钮 `Text(stringResource(R.string.regex_file_got_it))`。
   - `report.imported.warnings` 里的每条 `warning` 内容来自解析器返回列表，原样 `Text(warning.take(MAX_WARNING_LENGTH))` 不变。
   - `remember { RegexFileActions(...) }` 结构不变（`context` 不缓存在 `remember` 闭包中——检查点！现有 `importAction` 内部回调在 launcher 闭包里调用 `context` 读取字符串是每次执行时读取；若 `context` 在语言切换后引用更新，Compose 每次重组 `rememberRegexFileActionsForAssistant` 时 `context` 来自 `LocalContext.current` 会跟随当前配置。注意现有代码把 `RegexFileActions` 包在 `remember { ... }` 里，launcher 回调由 `rememberLauncherForActivityResult` 持有 `rememberUpdatedState` 最新 lambda，lang 切换后 Compose 重组会更新 launcher 回调，沿用现有结构不加 `context` 进 `remember` 键——保持现状即可，中文用户文案与行为零变化）。

#### （3）`AssistantPromptContentSection.kt` 与 `AssistantRegexEditor.kt`（4 → 0）

- `AssistantPromptContentSection.kt` 三处 `Text("...")` 分别换为 `Text(stringResource(R.string.regex_import_json), modifier = ...)`、`Text(stringResource(R.string.regex_export_all_json), modifier = ...)` 与 `stringResource(R.string.regex_import_export_hint)`（保持原 `text =` 或位置参数与 `modifier` 不变）。
- `AssistantRegexEditor.kt` 的 `Text("导出 JSON", modifier = ...)` 换为 `Text(stringResource(R.string.regex_export_json), modifier = ...)`（若文件未 import `stringResource` 则补 import）。

#### （4）`AssistantDetailVM.kt`（16 → 14，满足 ≤ 原基线 15）

- 在 `AssistantDetailVM` 主构造函数末尾追加参数 `private val context: Context`（无默认值，避免静默 null）；在 [ViewModelModule.kt](../../../app/src/main/java/app/androidrik/rikkahub/di/ViewModelModule.kt) 的 `viewModel<AssistantDetailVM>` 块内传 `context = get()`（仓库 Koin 模块通用 `get<Context>()` 写法）。已核实全仓 `AssistantDetailVM(` 直接构造点仅此一处，无测试直接构造。
- 仅改两处用户可见文案：
  - `title = "跟进 · ${latest.description.ifBlank { latest.content }.take(48)}"` → `title = context.getString(R.string.memory_followup_task_title, latest.description.ifBlank { latest.content }.take(48))`；
  - `require(runAt > System.currentTimeMillis()) { "请选择未来的跟进时间" }` → `require(runAt > System.currentTimeMillis()) { context.getString(R.string.memory_followup_future_time_required) }`。
- 其余 `require` 消息保持 ≤15 原基线约束；`prompt = "根据最新记忆对该事项发起一次简短跟进。"` 是发给 AI 的 prompt，**不改**，不在「用户可见提示」范围。

#### （5）RB2 JVM 测试（新增 `AssistantRegexI18nAndFileContractTest.kt`）

1. 按 `audit_hardcoded_zh.py` 的口径（双引号内含 CJK、排除注释行）统计 `AssistantPromptContentSection.kt`、`AssistantRegexEditor.kt`、`AssistantRegexFileActions.kt` 三个文件的命中数为 **0**；`AssistantDetailVM.kt` 命中数 **≤15**（断言基线不破）。
2. 源码契约断言 `AssistantRegexFileActions.kt` 不含 `operation == "导入"`、包含 `RegexFileOperation.EXPORT` 与 `RegexFileOperation.IMPORT`，错误分支依赖枚举而非字符串。
3. 纯 JVM 直接调用 `readUtf8Bounded`（改 `internal`）喂超过 `4 * 1024 * 1024` 字节流，捕获异常断言 `is RegexFileTransferException` 且 `messageRes == R.string.regex_file_too_large`；喂正常小字节 UTF-8 串断言解码内容不变。
4. DOM（`javax.xml.parsers.DocumentBuilderFactory`）解析 `values/strings.xml`、`values-zh/strings.xml`、`values-zh-rTW/strings.xml`，对 §4.3 表中的 **20 个新 key** 断言：三语 `name` 均存在、文本非空，且用正则提取每个字符串中的 `%...` 格式化占位符集合在三语之间完全一致（防止漏参数或参数位置错误导致运行时 `MissingFormatArgumentException`）。

### 4.4 ZH 门禁扩围与自测脚本（RB3，紧随 RB2 之后的独立脚本提交）

- `audit_hardcoded_zh.py`：
  - 将单一 `GATED_PREFIX` 改为元组 `GATED_PREFIXES`：

```python
_PKG_UI = os.path.join("app", "src", "main", "java", "app", "androidrik", "rikkahub", "ui")
GATED_PREFIXES = (
    os.path.join(_PKG_UI, "pages", "setting") + os.sep,
    os.path.join(_PKG_UI, "pages", "assistant", "detail") + os.sep,
    os.path.join(_PKG_UI, "components", "ui") + os.sep,
)
```

  - `gated` 改为 `{k: v for k, v in counts.items() if any(k.startswith(p) for p in GATED_PREFIXES) and k not in exempt}`。
  - 更新顶部 docstring 门禁段为三个门禁前缀说明；控制台打印与 `--strict` 提示中把硬编码的「门禁目录（ui/pages/setting）」改为动态拼接门禁前缀列表展示，JSON 输出字段（`scanned`、`total`、`files`、`gated_regressions` 及其内部 `path`/`baseline`/`now`）**完全不变**，CLI 参数完全不变。
  - 豁免文件 `hardcoded_zh_exceptions.json` 与基线文件 `hardcoded_zh_baseline.json` **零改动**（验收时 `git diff --exit-code` 断言）。
  - 扩围后逻辑自检：三个正则文件已降到 0（小于原基线 3、1、19），`AssistantDetailVM.kt` 为 14（小于原基线 15），`ui/components/ui/` 原本 0 回归——因此扩围后当前代码树跑 `python scripts/audit_hardcoded_zh.py --format json --strict` 必须 **exit 0 且 `gated_regressions` 为空**。
- 在 `scripts/` 目录新建 `test_audit_hardcoded_zh.py`（待建脚本）（`unittest`，用 `tempfile.TemporaryDirectory()` 构造夹具根目录）：
  - 夹具结构：`app/src/main/java/app/androidrik/rikkahub/ui/...` 下放测试 `.kt`；`scripts/hardcoded_zh_baseline.json` 写指定文件基线 dict；`scripts/hardcoded_zh_exceptions.json` 写 `{"gate_exempt": [...]}`；用 `subprocess.run([sys.executable, str(SCRIPT_PATH), str(root), "--strict", "--format", "json"], ...)` 调用（与 CI 传参方式一致），解析 stdout JSON 断言。
  - ≥7 用例：
    1. 原 `ui/pages/setting/` 文件计数超基线 → exit 1，`gated_regressions` 含该路径；
    2. `ui/pages/assistant/detail/` 新文件（基线无记录，baseline 取 0）含 1 处中文 → exit 1；
    3. `ui/components/ui/` 已有基线文件从 0 增加到 1 处中文 → exit 1；
    4. 上述超标文件若加入 `gate_exempt` → 豁免放行 exit 0；
    5. 非门禁目录（夹具内位于 `service` 子包下的 `Foo.kt` 测试文件）即使超基线 → `--strict` 仍 exit 0，且 JSON 中 `gated_regressions` 为空（明确锁定「门禁目录范围」语义，不误称全仓拦截）；
    6. 不加 `--strict` 时即使有门禁回归也 exit 0，但 JSON `gated_regressions` 如实列出；
    7. 字符串中不含 CJK（如 `Text("Hello")`）或仅注释含中文 → 计数 0、exit 0。

---

## 5. 实施批次与提交路线（RB0–RB11，全部本地 commit）

> 触发前提：用户另行明确授权启动 Round-B 代码实施。每批独立验证、独立本地 commit，任何批次失败不进入下一批；**绝不 `git push`**。

| 批次 | 提交类型与精确范围 | 本批硬门禁（不通过不提交） |
|---|---|---|
| **RB0 表征先行** | `test(settings)`：新增 `SettingsRoundBPExtractionContractTest`（§3.5，抽取前跑绿）与 `ModeInjectionLegacyFallbackCharacterizationTest`（用字面量 key `mode_injections` 构造旧 Preferences，经现有 `decodeSettings()` 快照迁移前 `promptPresets` 期望）。**零生产源码改动**，测试不引用 `SettingsStore.MODE_INJECTIONS` 常量以便 RB4 删常量后免改字 | 新增测试及全量单测通过 |
| **RB1 脚本机制** | `chore(scripts)`：改 `audit_longfile.py`（`--baseline`/`--write-baseline`）、`audit_docs_status.py`（`--strict` 卡 `L` 与 `N`）；扩充 `test_audit_longfile.py` 与 `test_audit_docs_status.py`；**不动 AGENTS.md、不动 ZH 脚本、不生成正式基线** | `test_audit_longfile.py`、`test_audit_docs_status.py` 全绿；全仓 `python scripts/audit_docs_status.py --strict --format json` exit 0 且 `L=P=N=0` |
| **RB2 ZH 文案清零** | `fix(settings)`：§4.3 全部文件（4 个 `.kt` + `ViewModelModule.kt` + 3 份 `strings.xml` + 新增 JVM 测试 `AssistantRegexI18nAndFileContractTest`）；不改 ZH 脚本 | 新 JVM 测试过；`audit_hardcoded_zh.py --strict` 绿；全量单测绿；`assembleDebug` 绿；`hardcoded_zh_baseline.json`/`exceptions` 零 diff；AAPT 无新增格式警告 |
| **RB3 ZH 门禁扩围** | `chore(scripts)`：改 `audit_hardcoded_zh.py`（`GATED_PREFIXES` + docstring + 打印），新增 `test_audit_hardcoded_zh.py` | `test_audit_hardcoded_zh.py` 全绿；`python scripts/audit_hardcoded_zh.py --format json --strict` exit 0；基线/豁免文件零 diff；两个 CI workflow 文件零改动 |
| **RB4 C 原子迁移** | `feat(settings)`：`PreferenceStoreV8Migration.kt`（含 `foldLegacyModeInjections`）、`PreferencesStore.kt`、`RecoverySettings.kt`、`Settings.kt`、`SettingsPreferencesCodec.kt`、`SettingOwnershipLedger.kt`、`PreferenceStoreV8MigrationTest.kt`（新增 V8 测试，并把 RB0 表征测试扩展为迁移前后结果等价）、`RecoveryBackupInstrumentedTest.kt` 夹具替换、备份 JSON 迁移测试补充及旧 codec 回退测试同步更新 | 全量单测、`assembleDebug` 绿；IME `A=0 A'=0`；在隔离包上执行 `RecoveryBackupInstrumentedTest` 通过（安装隔离包测试包后运行，记录实测结果；若真机测试因 ROM 限制需专用运行脚本则沿用 B5 隔离运行方式并在日志留证） |
| **RB5 D1-MCP 子包 1** | `refactor(settings)`：仅 `SettingMcpPage.kt` + 新增 `McpToolsSection.kt` | 表征契约测试 + 全量 JVM + `assembleDebug` + IME `A=A'=0`；源码 diff 仅为函数整块平移 |
| **RB6 D1-MCP 子包 2** | `refactor(settings)`：仅 `SettingMcpPage.kt` + 新增 `McpCommonOptionsSection.kt` | 同上；本批后宿主行数已 <800（约 750） |
| **RB7 D1-MCP 子包 3** | `refactor(settings)`：仅 `SettingMcpPage.kt` + 新增 `McpImportSection.kt` | 同上；宿主约 665 行、伴生文件均 <800 |
| **RB8 D1-ChatInput** | `refactor(chat)`：仅 `ChatInput.kt` + 新增 `ChatInputTextRow.kt` | 同上（重点跑 IME `A=A'=0` 与 `ChatInteractionUpgradeTest`）；宿主约 685 行 |
| **RB9 D1-Typography** | `refactor(settings)`：仅 `SettingAppearanceTypographyPage.kt` + 新增 `TypographyFontSection.kt`（说明此为内联段提取函数） | 同上；宿主约 610 行；`SettingsPExtractionOrderTest` 中原有的 Typography 顺序/锚点断言原样通过 |
| **RB10 台账与 longfile 基线** | `chore(settings)`：从 `longfile_decisions.json` 移除 `SettingMcpPage.kt`、`ChatInput.kt`、`SettingAppearanceTypographyPage.kt` 三条 `split`（其余条目不动），执行 `--write-baseline scripts/longfile_baseline.json` 生成基线 JSON，并按 §4.2 把 `AGENTS.md` 的 `--fail-on-new` 一句更新为带 `--baseline` 的准确命令 | `python scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json` exit 0；`python scripts/audit_longfile.py --format json` 确认 `pending` ≤ 基线 53 且新增 pending 为 0；`audit_docs_status.py --strict` 通过 |
| **RB11 真机验收与文档收口** | 分两个本地提交：先 `test(settings)` 提交新增 `SettingsRoundBAcceptanceDeviceTest.kt`（并更新必要的测试辅助），再 `docs(settings)` 提交验收报告 `docs/design/verification/settings-round-b-acceptance-<实际日期>.md`、本规划文档顶部状态更新为「已实施并通过验收（本地 commit，未 push）」及实施验收记录（完整哈希、测试计数）、以及 [IA-RoundA 规划文档](design-settings-ia-round-a-2026-12-31.md) §12 第 4、5 项标注落地状态（保持 §12 历史记录但注明「第 4 项部分已于 Round-B 落地：`developerMode` 与 `mode_injections` 已清，`enableDiagramRendering` 按契约保留；第 5 项已于 Round-B 收口」） | 隔离包 `SettingSearchRevealDeviceTest` + 新 `SettingsRoundBAcceptanceDeviceTest` 全绿（跳过项单列）；全量 JVM 与 `assembleDebug` 绿；全部 4 个脚本自测绿；IME `A=A'=0`；ZH `--strict` 绿；docs `L=P=N=0`；longfile `--fail-on-new --baseline` 通过；`git status --porcelain` 为空 |

### 最终验收命令汇总（RB11 收口时逐条执行并记录真实退出码）

```bash
# JVM 与默认包（JDK 21）
./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest :app:assembleDebug

# 四个 Python 审计自测
python scripts/test_audit_ime_trap.py
python scripts/test_audit_longfile.py
python scripts/test_audit_docs_status.py
python scripts/test_audit_hardcoded_zh.py

# 静态门禁
python scripts/audit_ime_trap.py
python scripts/audit_hardcoded_zh.py --format json --strict
python scripts/audit_docs_status.py --strict --format json
python scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json
python scripts/audit_longfile.py --format json
```

- `audit_ime_trap.py` 要求 exit 0 且 `A=0`、`A'=0`（未豁免）。
- `audit_docs_status.py --strict` exit 0 之外，额外断言 JSON `summary == {"L": 0, "P": 0, "N": 0}`。
- `audit_longfile.py --format json` 确认当前 `pending` 集合相对原基线 `53` 不增且无新 pending。
- `scripts/hardcoded_zh_baseline.json` 与 `scripts/hardcoded_zh_exceptions.json` 自 Round-B 实施起点（当前 HEAD）起 `git diff` 为空。
- 隔离包测试命令用隔离 APK 与测试 APK（`app.androidrik.rikkahub.nativeverification.debug` 及 `.test`），先安装隔离包再跑 `adb shell am instrument`，且必须报告仪器输出中的 `OK (... tests)` 或如实列出 failures/skips；绝不向 `app.androidrik.rikkahub` 等常规包名执行 `adb install -r` 或 `pm clear`。

---

## 6. D3 真机 / IME / 视觉验收详细设计

### 6.1 安全执行模式（继承 B5 已验证方案）

在 `ui/pages/setting/` 测试包目录下新建设备测试类 `SettingsRoundBAcceptanceDeviceTest.kt`（待建文件，包名 `app.androidrik.rikkahub.ui.pages.setting`；参考 [SettingSearchRevealDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchRevealDeviceTest.kt) 的实现模式）：

- 使用 `@get:Rule val compose = createEmptyComposeRule()` 与 `SketchTestHostActivity` 作为挂载宿主，不拉起整个主 App 的 `MainActivity` 导航图，减少外部依赖与 flake。
- 隔离门禁（硬保险）：

```kotlin
private fun assertIsolatedPackage() {
    assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
}
```

  每个 `@Before` 第一时间调用（其它直接挂 Compose 的测试方法内也先调），非隔离包下 JUnit 记为 skipped 而非失败或直接中止用户数据。
- 拉起方式：`instrumentation.uiAutomation.executeShellCommand("am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity")` 绕过 MIUI/Thanox 对测试进程后台拉 Activity 的拦截，再经 `ActivityLifecycleMonitorRegistry` 取 `Stage.RESUMED` 的宿主实例；`@After` finish Activity 并 `compose.waitForIdle()`。
- 构建与运行：使用仓库 [build_workspace_isolation_host.py](../../../scripts/verification/build_workspace_isolation_host.py) 的 `--init-script` 方案构建包名为 `app.androidrik.rikkahub.nativeverification.debug` 的隔离 APK；设备测试 `am instrument -w` 只针对隔离测试 runner。
- 状态与权限恢复：
  - 读取或修改 `SettingsStore` 的测试：在开始时 `settingsStore.awaitLoaded()` 并快照 `settingsStore.settingsFlow.value`，`@After` / `try-finally` 中 `settingsStore.update { snapshot }`（用 `settingsStore` 公开的字段级或整对象恢复 API 以仓库实际签名为准，只作用于隔离包）。
  - 改运行时权限的测试：记录测试前 `context.checkSelfPermission(...)` 原值，`finally` 里只对 `context.packageName` 执行恢复授权状态的 `pm grant` 或 `pm revoke`。

### 6.2 验收用例矩阵（JVM 穷举 + 隔离包 6 个设备用例）

| 编号 | 覆盖欠账项（对应 Round-A §9.2） | 验证方式与通过标准 |
|---|---|---|
| **JVM-M1** | 标准/圆环 × 盒开关 × 单聊/群聊（自动化部分） | 纯 JVM 参数化穷举 8 组（`STANDARD`/`HUB_RING` × `chatInputConfigBox` true/false × 单聊/群聊）：调用 `resolveChatInputSlots(...)` 与 `FilesPicker` 的纯面板判定逻辑（若 `pureAttachmentsOnly` 内联在 Composable 中不便直调，则对其条件表达式抽一个同文件 `internal fun resolvePureAttachmentsOnly(interactionMode, configBox, isGroupChat): Boolean` 并在**纯重构或同表达式提取说明**下使用——为严格守「不在验收测试里夹带行为改动」，优先直接用表达式等价的生产判定函数；若必须抽函数，放在 RB11 前的独立小重构提交并说明零行为差异）。断言：群聊下 `configBoxOwnsConfig` 恒 false 且 `pureAttachmentsOnly` 恒 false；单聊开盒或 HUB_RING 下 `pureAttachmentsOnly` 为 true。 |
| **D3-1** | 经典抽屉 / IM 四 Tab 下首页与个人快捷入口一致性 | 以路由目标与入口注册映射为锚点（避免整页重型 `HomePage` 挂载依赖 Koin 过多）：核对设置首页「聊天与输入」「应用与系统」等入口与抽屉/IM 快捷入口在解析后的 `Screen` 目标路由集合上一致，并对设置首页关键入口在 `SketchTestHostActivity` 内挂载存在性核验（若某些项依赖整套导航图难以稳定挂载，则在报告中如实写「路由映射核对 + 关键卡片挂载」的粒度）。 |
| **D3-2** | 群聊两弹窗名称区分 | 在隔离包挂载群聊配置/能力弹窗或触发群聊入口回调，用 `onNodeWithText` 断言两个弹窗标题分别等于 `context.getString(R.string.group_config_sheet_title)` 与 `context.getString(R.string.grp_cap_title)`（默认语言下即「群聊发言与规则」与「群聊能力与扩展」），断言二者文本不相等且各自只显示对应内容；若完整弹窗依赖群聊数据库会话较重，可挂载 `GroupConfigSheet` 可独立预览的分段或直接挂载其标题栏 Composable，并在报告注明挂载粒度。 |
| **D3-3** | 简中 / 繁中 / English 切换后搜索别名与折叠 hint 即时刷新 | 结合纯 JVM `SettingSearchPreparer` 缓存键测试（不同 `cacheKey` 必然重解析）+ 隔离包 Compose 测试：在 `CompositionLocalProvider(LocalConfiguration provides ...)` 切换 `zh-CN` / `zh-TW` / `en` 三语，触发重组后断言搜索框结果标题文字随语言变化、`chat.input_interaction_mode` 等条目仍能搜到、折叠 hint 文本非空且不残留上一语言的字面片段（用三语预期 `resources.getString` 校验）。 |
| **D3-4** | 权限未授予 / 已授予两态与返回刷新 | 仅针对隔离包 `android.permission.POST_NOTIFICATIONS`（设备 API 35）：用 `uiAutomation` shell `pm revoke ${context.packageName} android.permission.POST_NOTIFICATIONS` 与 `pm grant ...` 切两态，挂载权限提示/状态组件并断言 `rememberPermissionState`（或对应权限状态读取）刷新结果正确；返回刷新验证：触发宿主 lifecycle `ON_PAUSE`→`ON_RESUME` 事件模拟从系统页返回，断言带 `LifecycleResumeEffect` / `ON_RESUME` 刷新的权限或保活状态重新读取（例如 overlay 权限缓存 `canDrawOverlays` 对应组件 `LifecycleResumeEffect` 重新执行）。报告写明这是「隔离包权限切换 + 生命周期事件模拟返回」，不伪称点击了系统设置页按钮。 |
| **D3-5** | 中文 IME 120ms/字符注入防回灌/跳字 | 挂载 2 个已迁移 `rememberPersistedTextFieldState` 的真实文本输入框（如名称/prompt 编辑字段组件或在其真实页面局部内挂载；先用源码确认目标字段确实使用 `rememberPersistedTextFieldState` 再选）：`performClick` 聚焦后用 `onNodeWithTag`/语义焦点节点以**每字符间隔 120ms** 顺序执行文本插入（拼音字符序列 `abcdefghj` 及含中文标点/词组输入），断言编辑器 `TextFieldState.text` 最终与输入序列完全一致、无丢字/无 `bcdefghija` 式回灌、焦点仍在输入框。另对 1 个数字输入字段做纯数字序列（如 `1`、`12`、`123`）分步注入回读一致性检查（不向纯数字键盘字段注入字母）。 |
| **D3-6** | 浅色/深色 + 默认与一套差异皮肤的对比度、徽标与省略 | 在 `RikkahubTheme` 下组合 `ColorMode.LIGHT` / `ColorMode.DARK` × `appSkinId` 为 **`builtin.default`** 与 **`builtin.paper`**（两者均在 [AppSkinRegistry.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/theme/AppSkinRegistry.kt) 的 `builtInAppSkins` 中已核实存在；设置皮肤字段名以 `DisplaySetting` 中实际皮肤字段如 `appSkinId` 为准）共 4 组，挂载带 `SettingScopeBadge` 的样本行、`settingAdvancedGroup` 长 hint 折叠头与行高亮样本：自动断言 `ScopeBadge` 节点无 `ToggleableState` 且非可点击按钮语义、折叠头触控热区高度 ≥48dp、hint 单行省略配置正确；同时用 `compose.onRoot().captureToImage()` 或 `UiDevice.takeScreenshot` 抓图保存并 `adb pull` 到本地 `build/roundb-screenshots/`（gitignored）。随后由执行者用图像读取工具逐张查看 4 张截图，在报告中记录实际观察（对比度是否清晰、徽标是否挤压换行、hint 省略是否可接受）；PNG 不提交 git。若发现真实可读性缺陷，另开独立 `fix` 提交修复并复测后再收口。 |

### 6.3 验收报告内容与落点

- 报告路径：`docs/design/verification/settings-round-b-acceptance-<实施完成日期>.md`（实施时取当天实际日期，不预写未来日期）。
- 必含章节：测试环境（设备型号/序列号、Android API、隔离包 applicationId 确认截图或 `adb shell pm list packages` 输出片段）、每条命令及退出码、JUnit XML 计数（总 tests/skipped/failures/errors）、隔离包 instrument 原始结果（`OK (n tests)` 或明确 skipped 原因）、D3 用例逐项「验证方式 + 实测结果 + 证据类型（自动化 / 截图读图 / 映射核对）」、迁移前后数据一致性证明、未覆盖或留人工复核项的诚实清单。

---

## 7. 风险登记与对策

| # | 风险 | 实证来源 | 对策 |
|---|---|---|---|
| R1 | V8 漏跑 `RecoverySettings` 临时副本，安全模式备份丢旧注入 | `RecoverySettings.readForBackup()` 只挂 V1–V5 | §2.3 第 4 条明确只追加 V8 到临时副本列表，并在 JVM/集成测试覆盖「仅含 `mode_injections` 的副本经 `readForBackup` 路径折叠不丢」 |
| R2 | 直接删 codec 回退导致未写过新键的老用户注入回落默认 | codec 注释「无需迁移器」+ 写入只落新键 | 禁止不经 V8 直接删回退；V8 先写 `prompt_presets` 再删旧键，新旧并存时新键优先（含空列表） |
| R3 | 删 `developerMode` 字段忘删 ledger 排除项导致测试崩 | `SettingOwnershipLedgerTest` 调 `resolveOwnershipFieldPath` | 同一原子提交内同步删除，提交前跑 `SettingOwnershipLedgerTest` |
| R4 | 迁移写坏畸形用户设置导致 DataStore 打不开 | `DataMigration` 抛异常会阻断 DataStore | 映射走 `runCatching` 纯函数返回 `null` 兜底，不抛异常；测试用例 5 强制验证 |
| R5 | `ChatInput` 搬运误移 `TextFieldState` 或引入状态重置导致 IME 丢焦点/回灌 | AGENTS 四次 IME 事故教训 | 只平移顶层函数 `TextInputRow`（`state` 走形参），`ChatInput` 状态创建不动；IME `A=A'=0` + D3-5 120ms 注入真机测试 |
| R6 | ZH 文案替换时把 `operation == "导入"` 改成英文字符串比较导致英文 locale 分支失效 | `AssistantRegexFileActions` 字符串分支判断 | 改 `RegexFileOperation` 枚举 `when` 分支，单测断言无字符串相等比较 |
| R7 | 新 `strings.xml` 占位符三语不一致导致运行时格式化崩溃 | 多语言 `%1$d`/`%1$s` 漏参 | 新 key 全用位置参数；JVM DOM 测试逐 key 比对三语占位符集合 |
| R8 | ZH 扩门禁使 CI（`daily-build.yml`/`release.yml`）变红 | CI 直接跑 `--format json --strict` | 先独立提交 RB2 把 4 个超标文件清到低于旧基线再扩围；基线/豁免零改动；保持 JSON 与 CLI 完全兼容；本地模拟 CI 命令验证 exit 0 |
| R9 | 纯搬运清理 import 误删 `getValue`/`setValue` 隐式委托 import | B6 实战踩坑 | 编译验证 + 显式保留规则写进 §3.1 纪律 |
| R10 | 长文件纯搬运提交夹带文案/台账/行为改动 | 重构纪律 | 每批 `git show --stat` 与 diff 核对只含 `.kt` 块平移；台账清理单独 RB10 |
| R11 | 隔离测试误跑在默认包影响用户数据 | 共享设备环境 | `assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")` 硬门禁 + 仅对 `context.packageName` 执行 `pm` 命令 |

---

## 8. 回滚方案汇总

1. **C 迁移回滚**：revert RB4 单个提交即可，无需回滚用户数据（完整证明见 §2.5：`data_version=8` 使旧 V1–V7 迁移跳过，`prompt_presets` 已就位且旧 codec 新键优先）。若 RB4 与 RB5–RB9 都已完成，D1 纯搬运位于独立 UI 文件、不依赖 `developerMode` 或 `mode_injections`，与 RB4 revert 无代码冲突；若个别文件 import 交叉按常规冲突解决即可。
2. **D1 纯抽取回滚**：按 RB9 → RB5 逆序逐个 `git revert`（纯函数平移、无顺序交叉）；若回滚后某文件重新 ≥800 且尚未到 RB10 移除台账，原 `split` 台账仍在，无需补写；若发生在 RB10 之后，需在回滚提交中同步恢复对应 `split` 条目与 `longfile_baseline.json`（确保台账与实际一致）。
3. **门禁脚本与 ZH 回滚**：RB3 与 RB2 解耦——若只想撤回 ZH 门禁扩围，单独 revert RB3 即恢复原 `ui/pages/setting` 门禁，已落地的三语本地化文案（RB2）保留无妨；RB1 脚本机制与 RB10 基线如撤回需注意 AGENTS 命令一致性，应成对检查。
4. **文档回滚**：本轮现在提交的仅是规划草案本身，不含代码变更，revert 该规划提交不影响仓库任何运行行为。

---

## 9. 本轮规划定稿后的边界

- 当前这份文档是 Round-B 的**实施依据定稿**，其本地 commit 已在用户授权下执行；**不会因此自动开始改代码**。
- 用户下一步如说「开始实施 Round-B」，则按 §5 RB0 → RB11 顺序逐批推进、每批通过门禁后本地 commit（如需分批 push 仍须另行明确授权，默认一律不 push）。

---

## 10. Decision Log（协商裁决全记录）

| # | 议题 | 最终裁决 | 备选与否决理由 |
|---|---|---|---|
| D1 | Round-B 范围 | 只纳入 **C（持久化残骸清理）+ D（长文件与门禁/验收收尾）** | 用户多选明确排除 A（`chatInputConfigBox` 退役）、B（护栏/重试/预算收敛）、E（`taskCenterEnabled`/IM 双主壳）——避免改默认值/产品形态决策与迁移同轮放大风险 |
| D2 | `enableDiagramRendering` 去留 | **保留**字段、`@Deprecated`、`SettingLegacyCompatTest` 与台账排除项 | T1 §8.4 不变量 4 与现有测试明确要求「反序列化后再序列化不变」；删它会推翻已验收契约、改动 7+ 测试夹具 |
| D3 | 迁移机制 | **标准 DataStore V8 `DataMigration` 一次性原子迁移**（`data_version` 7→8） | 排除「codec 读时内存映射 + 异步回写、下版再删旧键」（拖尾债、与 `updateMutex` 并发面）；排除「直接删键不映射」（丢未写过新键老用户的自定义注入） |
| D4 | V8 映射与容错细节 | 映射抽为共享纯函数 `foldLegacyModeInjections`（`asSinglePreset` 外包 `listOf`）；**新键优先（含空列表）**；畸形 JSON `runCatching` 返回 null 回落默认、不抛异常；无条件删 `mode_injections` 与 `developer_mode` | 避免迁移器与 codec 两份映射逻辑漂移；保护用户主动清空与新值不被覆盖；绝不让 DataStore 启动被迁移异常卡死 |
| D5 | `RecoverySettings` 临时副本 | `readForBackup()` 临时副本迁移列表末尾**只补 V8**，不补 V6/V7 | 副本没跑过 V8 的极端时序下若 codec 已删回退会丢旧注入；V6/V7 刻意不挂是为避免动离线数据库引用配对，V8 纯设置键转换无此问题，且只作用于临时副本 |
| D6 | `developerMode` 删除联动与测试夹具 | 同提交删字段、codec 读写、键常量与 `SettingOwnershipLedger` 排除项；`RecoveryBackupInstrumentedTest` 透传夹具改用 `SettingsStore.THEME_ID` | `SettingOwnershipLedgerTest` 会解析排除项字段路径，拆开提交必败；`THEME_ID` 为普通持久化字段，同样能验证「Preferences → Settings → `settings.json`」透传与 sha256 一致性 |
| D7 | 长文件拆分范围与切法 | 3 个本轮 `split` **全拆到 <800** 并移出台账：MCP 分 3 个子包 3 个纯搬运提交；`ChatInput` 仅移 `resolveComposerMaxLines` + `TextInputRow`；`Typography` 抽约 249 行字体段（不抽余量过小的导出卡） | 用户选定全拆；MCP 单拆一块不够 <800 且 AGENTS 要求一次一个子包一提交；Typography 导出卡仅 75 行拆后约 782 行太贴 800 线；不动 `ChatPage`/`ChatDrawer`；台账单独提交清理 |
| D8 | 批次顺序 | **尺子先行（脚本机制 RB1 → ZH 清零扩围 RB2/RB3）→ C 迁移 RB4 → D1 纯搬运 RB5–RB9 → 台账与基线 RB10 → 验收 RB11**；RB0 表征测试最先提交 | 让 C 和 D1 每个提交都能直接用新门禁与测试尺子验收；C（数据层）与 D1（UI 纯搬运）文件零重叠、回滚互不干扰 |
| D9 | `audit_longfile.py` 棘轮 | 新增 `--baseline`/`--write-baseline`；`--fail-on-new --baseline` **只卡新增 pending**，基线缺失/版本或 threshold 不符 **fail closed**；不传 baseline 保持旧「零 pending」语义；非法组合 exit 2 | 旧 flag 原义有歧义（全零 pending 恒败），但直接改坏默认行为或把所有存量 59 个超标文件行数永久锁死都会误伤无关开发；`longfile_baseline.json` 在 D1 完成后生成，AGENTS 命令同步放 RB10 保证引用存在 |
| D10 | `audit_docs_status.py` `--strict` | `L>0` 或 `N>0` 即 exit 1，`P` 只报告 | 直接对齐 AGENTS 明文「`L` and `N` must end at zero; `P` must be triaged」 |
| D11 | `audit_hardcoded_zh.py` 扩门禁方式 | **先真清 23 处正则 UI 中文（改三语资源 + 枚举修分支）与 VM 2 处用户可见文案，再把 `assistant/detail/`、`components/ui/` 纳入 `GATED_PREFIXES`**；**基线与豁免文件零改动**；补 `test_audit_hardcoded_zh.py`；CLI 与 JSON 字段不变 | 拒绝一次性上调基线把 23 处英文下可见的中文 Toast 洗进基线；全仓直接无差别扩门禁实测有 30 个旧回归会失败；CI 正在调用 `--strict` 故签名必须不变 |
| D12 | `AssistantDetailVM.kt` 降到 ≤15 的方式 | 注入 `Context`（构造末尾加参数、`ViewModelModule` 传 `get()`），真实本地化 1 处用户可见任务标题 + 1 处时间校验提示，使计数 **16→14** | 无测试直接构造它，加参数成本仅 1 处 DI；不用「提取重复中文常量」凑计数（那只是降字面量个数而不改善用户可见本地化），也不动 AI prompt 文本与其余存量 `require` 基线 |
| D13 | Round-A §9.2 真机欠账验收口径 | **隔离包自动化全覆盖**（入口映射/8 组合、群聊弹窗标题、三语刷新、权限两态与生命周期返回刷新、文本框 120ms/字符注入与数字框数字注入）+ **皮肤视觉截图读图核验**（`builtin.default` 与 `builtin.paper` × 深浅色） | 明确区分自动化实测、截图读图核验与映射/生命周期模拟的覆盖粒度；不伪称用户亲手点过，不把 PNG 入库，不碰常规包 |
| D14 | 授权与交付边界 | 本次仅把定稿规划写入 `docs/design/completed/design-settings-round-b-2026-12-31.md` 并做一次**本地 `git commit`** | 用户原指令「协商后定稿提交」与「暂不推送」纪律；实施代码与后续分批提交待用户另行明确启动授权 |

---

## 11. 实施与验收记录（2026-12-31，本地 commit，未 push）

> 授权依据：用户在规划定稿提交后指令「按最新提交的规划准备实施」。全部成果只执行本地 `git commit`，**未执行 `git push`**，未做任何文档外部提交或发布；未向任何常规包名安装 APK。完整验收数据与诚实清单见 [Round-B 验收报告](../verification/settings-round-b-acceptance-2026-12-31.md)。

### 11.1 提交链（规划定稿 `188da2c3fc` 之后共 12 个实施/收口提交，全部本地）

| 批次 | 完整哈希 | 类型 | 说明 |
|---|---|---|---|
| RB0 | `38320822d01ebb9ffb1b9a353590086d0f5a7b2b` | test | 表征先行：`ModeInjectionLegacyFallbackCharacterizationTest`（6 例）+ `SettingsRoundBPExtractionContractTest`（3 例），零生产源码改动 |
| RB1 | `c1e1ad37081d9679f785fd52faf02b5244297bf1` | chore(scripts) | `audit_docs_status.py --strict` 卡 L+N；`audit_longfile.py` 新增 `--baseline`/`--write-baseline`；自测 13→19、19→22 |
| RB2 | `a7824c0c314b308f7fd917bff79f93b0a8aa1fd8` | fix(settings) | 三份 `strings.xml` 新增 20 key；正则导入导出与助手详情提示三语化；`RegexFileOperation` 枚举分支；`AssistantDetailVM` 注入 `Context`，计数 16→14 |
| RB3 | `8d71a0176cca5459ac2325edb63f1965c4bfd5f9` | chore(scripts) | ZH 门禁扩至 `pages/setting`、`pages/assistant/detail`、`components/ui`；新增 `test_audit_hardcoded_zh.py`（7 例）；基线/豁免零改动 |
| RB4 | `62fc09f4a1a167bca7d99a759129419b38ef2a47` | feat(settings) | `PreferenceStoreV8Migration`（7→8 原子迁移）；删除 `developerMode` 字段与 `mode_injections` 回退；`RecoverySettings` 临时副本补 V8；新增 `PreferenceStoreV8MigrationTest`（8 例） |
| RB5 | `4c30b933c8cd17e8225fa1f85b4a20cd400c5fdf` | refactor(settings) | MCP 工具/技能配置 → `McpToolsSection.kt`；宿主 1472→1240 |
| RB6 | `b1980882c4403d151c1cc2a15acabbb14566fa64` | refactor(settings) | MCP 通用选项 → `McpCommonOptionsSection.kt`；宿主 1240→728 |
| RB7 | `fad9529aa711e6ad2cc4661b4bb1572b9b5ef18f` | refactor(settings) | MCP 导入解析与弹窗 → `McpImportSection.kt`；宿主 728→634 |
| RB8 | `35e55f08ac8ee95d10f7873c2e01850140dbc070` | refactor(chat) | `ChatInput` 的 `resolveComposerMaxLines` + `TextInputRow` → `ChatInputTextRow.kt`；宿主 896→620 |
| RB9 | `82ead26a15635b0a6158a976ac0d0dce3f5e51bc` | refactor(settings) | Typography 字体/字号段 → `TypographyFontSection.kt`；宿主 851→589 |
| RB10 | `7950c139485f85333f362af9d71189e7e32f6f45` | chore(settings) | 移除 3 条 `split` 台账；生成 `scripts/longfile_baseline.json`（version 1、threshold 800、pending 46）；更新 `AGENTS.md` 命令 |
| RB11 测试 | `cce06fc326bb5890fc13913bfc2576c1ec6c1fad` | test(settings) | 新增 `SettingsRoundBAcceptanceDeviceTest`（6 例）与 `SettingsRoundBAcceptanceJvmTest`（3 例） |
| RB11 收口 | 本文件所在提交（`git log -1`） | docs(settings) | 验收报告、本文状态与 §11、IA-RoundA §12 第 4/5 项落地标注；无源码改动 |

### 11.2 验收结论（RB11 收口实测）

- **JVM 全量与构建**：`./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest :app:assembleDebug` exit 0；JUnit XML 汇总 `suites=753 tests=5662 skipped=2 failures=0 errors=0`。
- **四个脚本自测**：`test_audit_ime_trap.py` 16、`test_audit_longfile.py` 19、`test_audit_docs_status.py` 22、`test_audit_hardcoded_zh.py` 7，全部 `OK` 且 exit 0。
- **静态门禁**：`audit_ime_trap.py` `A=0 A'=0` exit 0；`audit_hardcoded_zh.py --format json --strict` exit 0（`scanned=1449 total=1569 gated_regressions=[]`）；`audit_docs_status.py --strict` exit 0 且 `L=P=N=0`；`audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json` exit 0（`hit=58 pending=46 kept=12`，与基线 46 条一致、无新增 pending）；ZH 基线与豁免文件及两个 CI workflow 自实施起点 diff 为空。
- **隔离包（`app.androidrik.rikkahub.nativeverification.debug`，设备 `23076RA4BC`，Android 15 / API 35）**：`SettingsRoundBAcceptanceDeviceTest` `OK (6 tests)`（0 skipped）；`SettingSearchRevealDeviceTest` `OK (8 tests)`；D3-4 在宿主预置 `pm revoke` / `pm grant` 两态下各 `OK (1 test)`，已恢复设备初态。RB4 阶段 `RecoveryBackupInstrumentedTest` `OK (7 tests)`（RB11 未重跑）。
- **视觉读图**：`builtin.default` / `builtin.paper` × 浅色 / 深色 4 张截图（存本地忽略目录 `build/roundb-screenshots/`，未入库）逐张读图，未发现真实可读性缺陷，无额外 `fix` 提交。
- **诚实边界**：所有设备侧结论为自动化实测、生命周期/权限预置与测试框架逐字符注入，非用户手工点击；覆盖粒度与未覆盖项见验收报告 §8。
- **工作区**：`git status --porcelain` 在收口提交后为空。
