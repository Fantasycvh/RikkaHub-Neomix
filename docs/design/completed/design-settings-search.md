# 设置页全局搜索设计

> **现行版本**：2026-12-31（IA-RoundA B5 切流后）。现行方案为「**同文件 `SettingPageSpec` 同源聚合 + 强类型 `SettingDestination` + token `StateFlow` 定位总线 + 行级锚点高亮**」，支持落到具体行并展开折叠、切换 Tab、短暂高亮；不再是 v1 的「手抄索引 + 只跳到页面」。
> **历史注记（v1）**：早期手抄索引文件 `SettingSearchIndex.kt`（删除前 1359 行、约 198 条手抄记录）已于 IA-RoundA B5（commit `d046eb792e`）删除，不存在第二套手工维护的索引。旧 198 条手抄记录中，193 条映射到 168 个目标 `SettingItemSpec`（15 组多源合并走显式 `mergeWhitelist` 白名单并校验 `backingFields` 一致），另 5 条（3 个零引用幽灵标题 + 2 个参数化详情边界项）按显式理由退役原条目、不再单独成行；**全部 198 条的搜索别名（keywords）零丢失**（含退役 5 条的 keywords 也经 `retiredKeywordSink` 汇入承接真行，`SettingSearchMigrationGateTest` 逐词断言）。考古恢复命令（仅只读查看历史，禁止恢复进源码）：

```bash
git show 61e9a7290e:app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndex.kt
```

## 1. 问题与目标

设置项分散在 20 多个页面与助手、扩展、任务中心里，用户常「知道有这功能，但不知道藏在哪一页」。目标：

1. 在设置首页或全局搜索页一次搜索，命中具体设置项；
2. 点击后直达 **canonical 目标页**，按需切换 Tab、展开所在折叠、滚动到具体行并做 1200ms 短时高亮；
3. 当目标因父开关关闭或条件渲染不可见时，**降级落到父开关行（或兜底锚点 / 页首）并给出提示，绝不自动替用户打开 Switch**；
4. 索引数据与页面 UI 同源（PageSpec），不再靠人工在另一份大列表里同步维护，防止幽灵条目、错 Tab、页面改名漂移。

## 2. 方案取舍与现行结构

| 方案 | 评价 |
|---|---|
| A. 只搜页面标题 | 成本最低，但「回车发送」「玻璃模糊」这类具体项搜不到，价值有限 |
| B. 独立手抄「页面 + 条目」索引（v1 原方案） | 能搜具体项，但与页面真实挂载长期漂移（幽灵条目、旧路由、错折叠），且只能跳到页面顶部；**已于 B5 淘汰** |
| B+. **同文件 PageSpec 聚合 + 强类型落点 + 行锚点 Reveal**（✅ 现行） | 搜索条目与页面锚点/折叠/Tab 在同一 spec 声明，由纯校验器和单测对账；落点可展开折叠、切 Tab、滚动高亮 |
| C. 运行时反射 / 遍历 Compose 语义树建索引 | 设置页大量条件渲染与懒组合，抓不全且抓到当前未组合节点；落点不可静态验证，不采用 |
| D. 每个设置页内各自带搜索框 | 用户得先猜页面，与全局搜索需求相反，不采用 |

核心解耦：目录数据（`canonicalSettingPageSpecs`）→ 纯聚合（`SettingSearchCatalog`）→ 预解析与纯匹配（`SettingSearchPreparer` / `SettingSearchMatcher`）→ 统一打开与 token 通道（`openSettingSearchResult` / `SettingSearchReveal`）→ 页面执行器（`rememberSettingRevealHost`）。匹配与解析均为纯函数，可在 JVM 单测。

## 3. 目录与核心数据结构

代码位置：`ui/pages/setting/` 下各页面的 `*PageSpec.kt`，以及 `ui/pages/setting/search/` 包：

```text
ui/pages/setting/
├── ChatInputPageSpec.kt / SettingInteractionPageSpec.kt / ...   20 个 SettingPageSpec 声明
├── SettingPage.kt                                             设置首页（内联实时搜索 + 4 组入口）
└── search/
    ├── SettingDestination.kt        SettingDestination / SettingItemSpec / SettingPageSpec / SettingTabTarget / 校验与纯解析
    ├── SettingSearchCatalog.kt      canonicalSettingPageSpecs（20 项）+ SettingSearchCatalog 纯聚合
    ├── SettingSearchMatcher.kt      SettingSearchEntry / SettingSearchMatcher 纯打分匹配
    ├── SettingSearchPreparer.kt     SettingSearchPreparer 预解析缓存
    ├── SettingSearchKeywordData.kt  迁移后保留的关键词/别名数据（硬编码中文门禁唯一豁免文件）
    ├── SettingSearchReveal.kt       SettingSearchRevealChannel / SettingSearchReveal 单例 / 高亮时长常量
    ├── SettingSearchNavigator.kt    openSettingSearchResult 与 formatSettingSearchBreadcrumb
    ├── LegacyRevealRouteMap.kt      旧代理路由与旧折叠意图到 canonical 落点的兼容映射
    ├── SettingAnchorRegistry.kt     SettingAnchorRegistry / Modifier.settingAnchor / settingAnchorColors
    ├── SettingRevealHost.kt         rememberSettingRevealHost 页面执行器
    ├── SettingFoldSummary.kt        buildFoldHint 与折叠摘要
    ├── SettingSearchBar.kt          搜索输入框组件
    └── SettingGlobalSearchPage.kt   独立全局搜索页（Screen.SettingGlobalSearch）
```

关键源码链接（相对本文件）：

- [SettingDestination.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingDestination.kt)：`SettingDestination` / `SettingItemSpec` / `SettingPageSpec` / `SettingTabTarget` / `MediaTab` / `StorageTab` / `legacyAliasRoutes` / `validateSettingCatalogSpecs` / `resolveSettingRevealTarget`；
- [SettingSearchCatalog.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchCatalog.kt)：`canonicalSettingPageSpecs`、`buildSettingSearchCatalogEntries`、`SettingSearchCatalog`；
- [ChatInputPageSpec.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/ChatInputPageSpec.kt) 与 [SettingInteractionPageSpec.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingInteractionPageSpec.kt)：页面 spec 实例（「聊天与输入」与「玻璃与交互」）；
- [SettingSearchMatcher.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchMatcher.kt) 与 [SettingSearchPreparer.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchPreparer.kt)：条目模型、匹配打分与预解析缓存；
- [SettingSearchReveal.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchReveal.kt)、[SettingSearchNavigator.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchNavigator.kt)、[SettingRevealHost.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingRevealHost.kt)、[SettingAnchorRegistry.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingAnchorRegistry.kt)：通道、跳转与页面定位高亮。

### 3.1 `SettingPageSpec` 与 `SettingItemSpec`

- `SettingPageSpec`：`route`（canonical `Screen`）、`pageTitleRes`、`supportedTabs: Set<SettingTabTarget>`、`folds: Set<String>`、`anchorIds: Set<String>`、`items: List<SettingItemSpec>`、`ownershipKeys: Set<String>`、`pageTopAnchorId`（默认 `pageTopAnchorFor(route)`，即 `"<RouteSimpleName>.top"`，如 `SettingPreferencesGeneral.top`）。
- `SettingItemSpec`：`id`（全局唯一稳定字符串，非内容 hash）、`title` / `description`（字符串资源 id）、`keywords: List<String>`、`target: SettingDestination`、`backingFields: Set<String>`（如 `DisplaySetting.chatInputConfigBox`，用于防重复挂载对账）、`visibleWhen: (Settings) -> Boolean`（纯谓词，默认恒 true）、`parentSwitchTitle: Int?`（父开关标题资源 id，供降级时说明）、`ownershipKey: String?`（与测试台账 `SettingOwnershipLedger` 的所有权键对齐；纯导航入口可为 null）。
- 现行共 **20 个 `SettingPageSpec`**（原 7 个加 IA-RoundA 新增/接管的 13 个），聚合出 **245 条** `SettingSearchEntry`（`SettingSearchIndexIntegrityTest` 断言 PageSpec 数与路由数均为 20）。

### 3.2 `SettingDestination` 与 `SettingSearchEntry`

- `SettingDestination(route, tab, foldId, anchorId, fallbackAnchorId)`：
  - `route` 必须是 canonical 路由，**禁止**落入 `legacyAliasRoutes`（含 `Screen.SettingSpeech`、`Screen.SettingStorage`、`Screen.SettingPreferencesUI`、`Screen.SettingPreferencesNotification`、`Screen.SettingMemoryTrigger`、`Screen.SettingPreferencesTheme`）；
  - `tab` 实现 `SettingTabTarget`（显式声明 `index`，禁止依赖 enum ordinal）：如 `MediaTab`（PROVIDERS=0 / ASSET_STORAGE=1 / SPEECH=2）、`StorageTab`（FILES=0 / CACHE=1）；
  - `foldId` 必须在所属 `SettingPageSpec.folds` 中声明；`anchorId` 与 `fallbackAnchorId` 必须在 `anchorIds` 中或等于 `pageTopAnchorId`。
- `SettingSearchEntry(id, title, description, pageTitle, section, target, keywords)`：由内部扩展 `SettingItemSpec.toSearchEntry(pageTitle)` 生成，其中 `section` 现行聚合为 `null`（不再手填分组字符串），面包屑只显示页面名（与标题相同则省略）。`buildSettingSearchCatalogEntries(canonicalSpecs, taskCenterEnabled)` 是纯函数；`SettingSearchCatalog.entriesFor(taskCenterEnabled)` 在 `taskCenterEnabled == false` 时过滤直接前往任务中心的条目，并将首页共用行 `home.task_or_schedule` 切换为定时任务的标题、描述与关键词。两种目录各自惰性缓存。

## 4. 匹配规则与预解析缓存（沿用并保留）

- 查询按空白切 token，**全部 token 命中**才算命中（AND）；
- 每个 token 在「标题 > 别名（keywords）> 描述」中取最高分：
  - 标题完全相同 **120** > 标题前缀 **90** > 标题包含 **70** > 别名相同 **65** > 别名包含 **55** > 描述包含 **30**；
- 大小写不敏感（英文），中文天然子串匹配；不做模糊纠错（拼错/拼音首字母缩写不做字典纠错，宁可搜不到也不给似是而非的结果）；
- 结果按分数降序、同分保持目录顺序（即 `canonicalSettingPageSpecs` 列表顺序），默认上限 **80 条**（`SettingSearchMatcher.DEFAULT_LIMIT`）；
- `title` / `description` / `pageTitle` 都是字符串资源 id，匹配与展示都按当前语言包解析；
- `SettingSearchPreparer` 以 `(cacheKey, entries)` 为键缓存 `PreparedSettingSearchEntry`（预 lowercase、预解析标题/描述/别名）：语言包 cacheKey 与目录实例不变时，击键只跑 `searchPrepared`，不重复调 `titleOf`/`descriptionOf`。

## 5. 入口、统一跳转与 Reveal 管线

### 5.1 两处 UI 入口与旧路由兼容

- **设置首页内联实时搜索**（[SettingPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt)）：顶部搜索框输入即原地展示结果，使用 `rememberTextFieldState` 持有编辑态（不在 IME 会话中回写覆盖）；清空或返回恢复原 4 组入口（对话与个性化 4 行 / 模型与生成 4 行 / 记忆与能力 4 行 / 系统与数据 5 行，共 17 行）。
- **独立全局搜索页**（[SettingGlobalSearchPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingGlobalSearchPage.kt)）：路由 `Screen.SettingGlobalSearch` 保留（在 [AppNavHost.kt](../../../app/src/main/java/app/androidrik/rikkahub/AppNavHost.kt) 注册），向后兼容外部深链与旧入口。
- 两处消费同一份数据 `SettingSearchCatalog.entriesFor(settings.taskCenterEnabled)`，共用匹配与打开逻辑。条件行隐藏时，带有 `parentSwitchTitle` 的条目在副标题提示需要先配置的选项。动态取色需先关闭，输入胶囊按皮肤实际生效值判断。
- **旧代理路由直接渲染目标分区**（`AppNavHost` 实测），不做二次跳转动画套娃：
  - `Screen.SettingPreferencesTheme` → 直渲 `SettingThemePage()`；
  - `Screen.SettingPreferencesNotification` → 直传 `initialFoldId = "system.notification_keepalive"` 与 `initialAnchorId` 渲染 `SettingPreferencesPage`，页内本地滚动定位（不重新 `navigate`）；
  - `Screen.SettingPreferencesUI` → 渲染 14 行薄壳 `SettingPreferencesUIPage`，内部直接调用 `SettingAppearancePage`；旧折叠意图由 `LegacyRevealRouteMap` 在请求源头归一，不靠兼容页 `peekRoute` 猜测；
  - `Screen.SettingSpeech` → 直渲 `SettingMediaPage(initialTab = 2)`；`Screen.SettingStorage` → 直渲 `SettingStorageHubPage(initialTab = 1)`。

### 5.2 统一打开与 token 通道

- `openSettingSearchResult(navController, currentRoute, target/entry, clearInlineQuery, channel = SettingSearchReveal)`（[SettingSearchNavigator.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchNavigator.kt)）顺序：
  1. `LegacyRevealRouteMap.resolveEntryTarget(target)` 把旧代理路由归一为 canonical `SettingDestination`；
  2. `channel.request(resolved)` 写入总线；
  3. 仅当 `resolved.route != currentRoute` 时调用 `navController.navigate(resolved.route)`——**同路由内点搜索结果不重复压栈**；
  4. 调用 `clearInlineQuery()` 收起首页内联结果列表。
- `SettingSearchRevealChannel`（`SettingSearchReveal` 单例）：内部是单调递增 `AtomicLong` + `MutableStateFlow<SettingRevealRequest?>`。`request(target)` 每次分配新 token 覆盖旧请求（连点同一项也产生新 token，可重新触发定位与高亮）；`complete(token)` 只清除 token 相等的 pending（旧协程迟到完成不会误清新请求）；`clear()` 清空。通道**不持久化**，进程被杀重建后不会误展开或误定位。

### 5.3 页面执行器顺序红线（`rememberSettingRevealHost`）

接入页通过 `rememberSettingRevealHost(spec, settings, onSelectTab, onExpandFold, pageTopAnchorId, registry, currentTab, channel, prepareAnchor)` 提供真实 `onSelectTab` / `onExpandFold` setter 与可选 `currentTab` 查询，拿到 `SettingRevealHostHandle(registry, highlightedAnchor, lastResolutionError)`，并用 `CompositionLocalProvider(LocalSettingAnchorRegistry provides ..., LocalActiveSettingAnchorHighlight provides ...)` 下发给子树。

执行顺序严格固定（顺序断言由 `SettingSearchRevealTest` / `SettingsOwnershipSliceTest` 等守护）：

1. **纯解析** `resolveSettingRevealTarget(settings, spec, target, pageTopAnchorId)`：无副作用、绝不修改 `Settings`。
   - `target.route != spec.route` → `SettingRevealDecision.Ignore`，忽略且不消费 token；
   - `tab` / `foldId` 不在 spec 声明内 → 落兜底锚点，`fallbackReason = "unsupported_tab_or_fold"`；
   - `visibleWhen(settings)` 为真 → 主锚点直达；
   - 条件不可见 / 父开关关闭 → 展开父项所在 `foldId`（若在 `folds` 内）并落 `fallbackAnchorId`，带上 `item.parentSwitchTitle`，`fallbackReason = "parent_disabled"`（无父开关标题则为 `"condition_not_visible"`）；**绝不自动打开 Switch**；
   - 未声明在 `items` 中的裸锚点直达：若在 `anchorIds`/`pageTopAnchorId` 中则直接用，否则落兜底（`undeclared_anchor`）。
2. **真实切 Tab**：有 `toSelectTab` 时先调 `onSelectTab(tab)`；若 `currentTab` 非 null，用 `snapshotFlow` 等待切到 `tab.index`，超时 1500ms 记 `tab_switch_timeout` 但继续后续定位。
3. **展开折叠**：有 `toExpandFold` 时调 `onExpandFold(foldId)`（接入页实现为同级手风琴单开 `activeFold = fold`）。
4. **等待锚点注册**。主题页会先通过 `prepareAnchor` 将屏幕外的懒加载目标滚入布局，让目标行有机会注册。主锚点 `snapshotFlow { registry.get(id) }` 最多等 1500ms；未到则先试已注册的 `fallbackAnchorId` 或再等 500ms；仍无则找 `pageTopAnchorId`（已注册或再等 500ms）。
5. **布局与滚动**：等 2 帧（`withFrameNanos`）后调 `BringIntoViewRequester.bringIntoView()`（`CancellationException` 原样重抛，其余异常捕获并记 `bring_into_view_failed`）。
6. **高亮与清 token**：设置 `highlightedAnchor` 与 `highlightTimerToken = request.token`，然后 `channel.complete(request.token)`。连主/兜底/页首都拿不到时记 `anchor_not_registered` 并立即 `complete(token)` 清脏请求，不弹技术 Toast。
- **高亮计时独立协程**（commit `cfff959ecf` 修复 + `SettingRevealHighlightTimerTest` 守护）：`LaunchedEffect(highlightTimerToken)` 单独 `delay(1200L)` 后清空 `highlightedAnchor`（仅当 token 未变），因此步骤 6 的 `complete(token)` 清空 `pending` 导致定位协程重启时，**不会取消正在进行的 1200ms 高亮**；同项再点产生新 token 会重启计时。
- **行锚点与高亮绘制**（[SettingAnchorRegistry.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingAnchorRegistry.kt)）：`Modifier.settingAnchor(anchorId)` 在 `DisposableEffect` 里向 `LocalSettingAnchorRegistry` 注册/注销 `BringIntoViewRequester`（底层是 Compose `mutableStateMapOf`，`snapshotFlow` 可直接观察；未提供 registry 时安全降级为原 modifier；不写 `testTag`、不改读屏文本）。`CardGroup.item` / 折叠头通过原生 `ListItem.colors` 或 `settingAnchorColors` 消费 `LocalActiveSettingAnchorHighlight`（命中时给 `primaryContainer` 35% 透明度的容器色）。`CardGroup.formItem` 使用相同的原生容器色，保留行自身形状。独立按钮等没有行容器的目标用主题色边框提示，定位不改变控件尺寸。

## 6. 已知边界（现行仍刻意不做）

1. **动态业务实例不逐条建静态索引**：提供商、搜索服务实例、MCP 服务器实例、知识库文档、自定义主题列表等由用户数据动态决定，只索引到承载它们的页面 / Tab / 管理入口，不枚举每条实例。
2. **会话专属与助手实例私有项不进全局设置搜索**：如某条对话的权限档位、单助手 prompt 内容等归会话内配置盒或助手详情页；全局搜索只覆盖全局设置树与跨助手共享能力目录。
3. **父开关关闭的条件子项不代开开关**：搜索能命中并带你到父开关行（`parentSwitchTitle` 供 UI/诊断说明原因），需要用户确认后自行开启。
4. **不做拼音全拼/首字母字典**：靠 `keywords` 别名覆盖常见中英文口语、缩写与拼音说法。
5. **卡片/列表之外的新 UI 结构需同步声明**：新增或挪动设置项时若不更新对应 PageSpec 的 `items` / `anchorIds` / `folds` / `supportedTabs`，`validateSettingCatalogSpecs` 或守护测试会失败——这是有意的强约束，不再允许绕过 PageSpec 私加索引。

## 7. 维护规范与验证

### 7.1 新增 / 移动 / 改名设置项步骤

1. 在目标页面的 `*PageSpec.kt` 的 `SettingPageSpec` 中同步声明 `folds` / `supportedTabs` / `anchorIds` 与 `SettingItemSpec`（填齐 `target.anchorId`、`target.fallbackAnchorId`、必要时 `foldId`/`tab`/`visibleWhen`/`parentSwitchTitle`/`backingFields`/`ownershipKey`）。
2. 在实体页面对应行挂 `Modifier.settingAnchor(anchorId)` 与 `settingAnchorColors(anchorId)`；折叠头用 `settingAdvancedGroup`（必填 `foldId`/`expanded`/`onToggle`/`hint` 与 `highlighted`），折叠可见性由页面本地 `activeFold` 手风琴状态驱动。
3. 在接入页挂 `rememberSettingRevealHost`（`SettingPreferencesPage` 这类同时承接兼容路由参数页的页面，对 `initialAnchorId` 只做本地滚动、不二次 `navigate`）。
4. 若新增了整个 canonical 页面，把它的 `PageSpec` 加进 `canonicalSettingPageSpecs`；不要把代理/旧别名路由加进 `canonicalSettingPageSpecs` 或任何 `item.target.route`（`legacyAliasRoutes` 禁入）。
5. 别名统一放对应 `SettingItemSpec.keywords` 或 [SettingSearchKeywordData.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchKeywordData.kt) 的常量（该文件是 `audit_hardcoded_zh.py --strict` 在本目录唯一保留的豁免文件，不要新增豁免文件）。

### 7.2 静态校验器 `validateSettingCatalogSpecs`

返回错误列表（空列表为通过），检查：`PageSpec.route` 与 `item.target.route` 非 `legacyAliasRoutes`；`item.target.route == spec.route`（同页落点）；`tab ∈ supportedTabs`；`foldId ∈ folds`；主/兜底锚点已声明（或为 `pageTopAnchorId`）；`item.id` 跨全目录唯一；非空 `backingFields` 不跨条目重复（同一持久字段只能有一个主条目，防重复挂载）；`ownershipKeys` 跨页不重复归属。

### 7.3 测试与门禁清单

- 纯匹配与预算：[SettingSearchMatcherTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchMatcherTest.kt)（空白、中英文、大小写、别名、描述降权、AND、优先级、80 上限等）；
- 目录完整性与 canonical 约束：[SettingSearchIndexIntegrityTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndexIntegrityTest.kt)（断言 20 个 PageSpec / 20 条唯一路由、`validateSettingCatalogSpecs` 零错误、无 legacy 路由等）；
- keywords 无损迁移门禁：[SettingSearchMigrationGateTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchMigrationGateTest.kt) 与测试集台账 [LegacySearchMigrationMap.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/LegacySearchMigrationMap.kt)（198 条旧记录精确划分为 193 条映射〔落到 168 个目标项，15 组 `mergeWhitelist` 合并白名单〕+ 5 条退役记录，并逐词断言全部 keywords 存在于目标/承接行 keywords 中，防召回静默丢失）；
- 解析与通道/落点：[SettingSearchRevealTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchRevealTest.kt)、[SettingSearchRoundB2Test.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchRoundB2Test.kt)；
- 高亮计时不自我取消：[SettingRevealHighlightTimerTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingRevealHighlightTimerTest.kt)；
- 所有权与覆盖台账：[SettingOwnershipLedgerTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/SettingOwnershipLedgerTest.kt)、[SettingsOwnershipSliceTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/SettingsOwnershipSliceTest.kt)（对账 `SettingOwnershipLedger` 与 `canonicalSettingPageSpecs` 的 `ownershipKey` / `backingFields`）；
- 真机 Compose 定位与高亮：[SettingSearchRevealDeviceTest.kt](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchRevealDeviceTest.kt)（8 项，含条件行降级、折叠、快速切换、媒体页定位、屏外懒加载和高亮像素检查）。2026-12-31 在隔离包 `app.androidrik.rikkahub.nativeverification.debug` 上与抽屉导航 10 项合跑，全部通过。抽屉测试宿主通过 shell 启动，测试步骤和断言不变。

## 关联

- [design-ui-yuihub-inspired.md](design-ui-yuihub-inspired.md)（设置首页内联搜索与抽屉入口的原始来源）
- [design-settings-ia-round-a-2026-12-31.md](../drafts/design-settings-ia-round-a-2026-12-31.md)（IA-RoundA 搜索清债规格 §6、提交路线与实施验收记录）
- [design-chat-config-consolidation.md](../drafts/design-chat-config-consolidation.md)（会话配置盒与「聊天与输入」开关归属）
