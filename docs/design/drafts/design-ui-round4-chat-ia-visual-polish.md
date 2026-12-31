# UI 第四轮改造设计稿：止血修复 / 对话主界面体验 / 设置与抽屉 IA 二次收敛 / 视觉与本地化收口

> **状态**：**A–C 已实施；D 与旧生图 Stage 0 正在收口，真机验收分项记录**（2026-12-06）· 合并覆盖 **Batch A + B + C + D**，含 `ChatTopBar` 点击切助手/模型改法与旧版 `ImgGenPage` 分阶段退役条件；实施期按批次在头部与 §10 进度表回填提交号与验收记录（本次结果见[验收记录](../verification/ui-round4-2026-12-06.md)）。
> **上游**：[UI 精简核查快照](../../research/ui-simplification-proposal.md) · [UI 改造调研](../completed/design-ui-overhaul-research.md) · [第三轮皮肤/几何/动效设计](../completed/design-ui-round3-skins-geometry-motion.md) · [第二批工程感/iOS 风](design-skins-batch2-engineering-ios.md) · [第三批浅蓝皮肤](design-skins-batch3-premium-dark.md) · [皮肤↔聊天绑定](../completed/design-skin-chat-binding.md) · [导航统计埋点](../completed/design-nav-stats.md) · [会话配置盒方案](../completed/design-chat-config-consolidation.md) · [统一媒体生成](../in-progress/design-unified-media-generation.md) · [超长文件周度基线](../verification/longfile-audit-2026-12-05.md)
> **硬约束**：严格遵守 [AGENTS.md](../../../AGENTS.md) 全部红线——TextField/IME 宿主五条规范（`audit_ime_trap.py` `A=0, A'=0`）、`CardGroup` `supportingContent` 单子节点必须包 `Column`、架构与超长文件维护四纪律（纯拆分与功能变更分提交、characterization test 先行、超标文件不净增）、`MaterialExpressiveTheme` + `AppSkin` + `LocalMotionTokens` 单一主题权威、默认皮肤逐像素不变、旧 JSON/路由零破坏、长文本增量渲染优先。

---

## 0. 拍板记录（2026-12-06，用户逐项确认）

| # | 拍板议题 | 裁决结论 | 对应章节 |
|---|---|---|---|
| 1 | 改造范围与立项形态 | **Batch A + B + C + D 合并编写为本轮正式设计文档**，按优先级分批实施与验收 | §1、§3–§6、§9 |
| 2 | `ChatTopBar` 标题区交互 | **单击标题/副标题区改为切换助手/模型**（群聊进群详情），**编辑标题收进 `⋮` 溢出菜单与长按标题区** | §4.1 |
| 3 | 旧版 `ImgGenPage` 去留 | **定下可量化的 4 阶段退役条件**（前置硬解耦 → `NavStats` 观测 → 软退役宽限 → 移除与路由兜底） | §7.1 |
| 4 | 群聊入口与主导航边界 | **抽屉 `GROUPS` 页签为群聊列表主入口**（`ChatTopBar` 溢出菜单去掉重复列表项，`Screen.GroupChats` 路由保留兼容）；P2 主导航（抽屉 vs 底栏）与抽屉排序由 `NavStats` 达标后再复评 | §4.1、§5.2、§7.2 |
| 5 | 外部组件库与皮肤边界 | 不引入 SaltUI / miuix / compose-cupertino（延续第三轮/SaltUI spike 结论）；不推翻 `AppSkin` 8 档预设与会话配置盒核心语义 | §1、§8 |

---

## 1. 目标、非目标与优先级总览

### 1.1 四批次总览

| 批次 | 优先级 | 主题 | 核心价值 |
|---|---|---|---|
| **Batch A** | **P0 止血** | 视觉基座止血（A.1）+ 会话配置盒/附件面板回归修复（A.2）+ 任务中心可达性与抽屉宽幅对齐（A.3）+ 全局搜索与语音路由收口（A.4） | 修复 56 页顶栏不折叠、`onUpdateConversation` 静默丢世界书/注入、7 套皮肤隐藏任务中心、抽屉露底缝、搜索缺项与语音双壳分裂 |
| **Batch B** | **P1 核心体验** | `ChatTopBar` 与新对话空态（B1）+ Composer 状态可读性/配置盒单层子视图/IME 宿主全量合规（B2）+ 消息动作面板与群聊控制条收敛（B3） | 打通高频聊天的模型/助手直切、消除 `LazyColumn` 文本框与 `[G]/[C]` IME 隐患、去二层叠 Sheet、压实消息与群聊操作密度 |
| **Batch C** | **P1 IA 收敛** | 外观与主题归拢 + 色源修复与皮肤色板透明化（C1）+ 抽屉首屏减厚（C2）+ 原提案尾账清偿（P0-3 / 全局记忆触发 / 存储与缓存合一，C3） | 主题路径 5→4 跳、视觉/TTS 归位一项一家、抽屉首屏多露 2–3 条会话、清偿原提案 P0-3 且设置首页总行数维持 16 行 |
| **Batch D** | **P2 抛光与收口** | 共享组件与动效抛光（`FormItem`/`SegmentedPill`/`CardGroup`/`ExpressivePopup`/`GlassTopBarScaffold` 底色/`LocalMotionTokens`，D1）+ 215 处生产硬编码中文分批清偿与防回归脚本（D2） | 消灭零散视觉断层与旧 `MotionTokens` 双源、解封全局设置搜索与外置语言包覆盖面 |

### 1.2 明确不做（范围红线）

- 不在无 `NavStats` 有效样本前改动主导航骨架（不推翻抽屉换应用级底部导航栏）。
- 不引入 SaltUI / miuix / compose-cupertino 或叠加第二套全局主题/导航栈。
- 不推翻 `DisplaySetting.chatInputConfigBox`（默认开 / 关态 pre-box）的核心语义，不引入「经典 / 薄盒 / 合并」三态。
- 不为了表观简洁删除进阶能力入口（工作区、MCP、扩展、子代理、定时任务、提示词预览全部保留且可达）。
- 不改动消息流式增量渲染与 `bettertext` / `longtext` 切片契约；不做逐字打字机或正文扫光。
- 不破坏默认皮肤（`builtin.default`）逐像素观感，不引入破坏性 DB 迁移或旧备份/旧皮肤 JSON 不兼容改动。

---

## 2. 架构与超长文件维护约束（AGENTS.md 纪律前置）

按 `AGENTS.md`「重构与架构维护」与 `python scripts/audit_longfile.py`（阈值 800 行，2026-12-06 实时基线：hit=59, pending=53, kept=6），本轮触达的以下 12 个 UI 相关文件**均已超过 800 行且处于待裁决状态**：

| 当前行数 | 文件路径 | 本轮触达批次 | 治理纪律（硬红线） |
|---:|---|---|---|
| 1934 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt` | A.3 / B1 / B2 / B3 | 只做薄接线与回调转发，**不净增行数**；新 Sheet/状态逻辑落伴生文件 |
| 1573 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt` | B1 / B2 / B3 | 移除 `LazyColumn` 内联提示词/目标后行数**净减**；新空态落独立文件 `ChatEmptyState.kt`（新） |
| 1332 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt` | A.1 / C3 | 仅增 1 处跳转行与 helper 替换，不堆新表单段 |
| 1308 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt` | A.1 / C1 / D2 | C1 从通用页迁入的模糊/玻璃/浮动输入栏组**独立成伴生文件**（如 `SettingUiGlassSection.kt`（新）），本文件只挂 1 行调用，严禁膨胀 |
| 1222 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingThemePage.kt` | A.1 / C1 | C1 迁入的动态色/AMOLED 组与 `SkinPaletteOverrideBanner.kt`（新）走伴生组件，严禁大块内联堆砌 |
| 1189 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatDrawer.kt` | A.1 / A.3 / C2 | C2 删独立排序/定位两行后行数**净减** |
| 1129 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt` | A.1 / C1 | C1 迁出玻璃/视觉与 TTS 规则组后大幅**净减** |
| 1122 | `app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessage.kt` | B3 | 仅清理硬编码文案与微调，**不净增行数** |
| 1118 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndex.kt`（已于 IA-RoundA B5 删除） | A.4 / C1 / D2 | 按域可拆子表（如扩展/外观/通用分段伴生文件）或控制纯索引增量 |
| 1108 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSpeechPage.kt` | A.4 / C1 | A.4 清理独立 Scaffold 分支、C1 迁入的 TTS 朗读规则落伴生段，净行数受控 |
| 1073 | `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt` | B2 / B3 | B2 抽出 `ChatInputActionRow.kt`（新），推动本文件**净减并逼近/回落 800 线** |
| 907 | `app/src/main/java/app/androidrik/rikkahub/ui/pages/imggen/ImgGenPage.kt` | D1 / §7.1 | 仅补底色与后续退役公告，达标后按 §7.1 整文件移除 |

**执行纪律**：
1. 凡对超标文件进行纯结构拆分（如拆出 `ChatInputActionRow.kt`（新）、`SettingUiGlassSection.kt`（新）），必须遵守 `AGENTS.md` 重构四原则：**characterization test 先行（顺序/行为契约优先）→ 纯搬运独立提交 → 行为修改另立提交**。
2. 每次提交后复跑 `python scripts/audit_longfile.py` 与 `python scripts/audit_ime_trap.py`，确保**零新增超 800 行文件**、既有超标文件不失控回涨。

---

## 3. Batch A：P0 止血与回归修复

### 3.1 A.1 视觉基座止血（顶栏折叠 + 间距令牌落页 + Squircle 贯通）

#### 1. `GlassTopBarScaffold` `modifier` 丢弃修复
- **文件与改动点**：`app/src/main/java/app/androidrik/rikkahub/ui/components/haze/GlassTopBarScaffold.kt`（签名 `:49-58` 保持不变）：
  - `:71` 将 `Surface(color = containerColor, modifier = Modifier.fillMaxSize())` 改为 `Surface(color = containerColor, modifier = modifier.fillMaxSize())`。
- **原理**：`Surface` 位于 `SubcomposeLayout` 外层，是滚动内容父节点；补挂 `modifier` 后，全仓 56 个已传 `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)` 的页面立即恢复 `LargeFlexibleTopAppBar` 滚动折叠。
- **验证**：新增 `app/src/androidTest/java/app/androidrik/rikkahub/ui/components/haze/GlassTopBarScaffoldScrollTest.kt`（新），分别在 `enablePageGlassTheme = false / true` 下 `swipeUp()` 断言 `scrollBehavior.state.collapsedFraction > 0.5f`；真机抽检 `SettingPage`、`AssistantDetailPage`、`MediaCreationSessionsPage`、`SettingThemePage`、`SettingPreferencesPage`（普通 / 页面玻璃 / AMOLED）。

#### 2. `AppSkinSpacing` 轻量 Helper 与首批 9 页接入
- **文件与新增符号**：`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/AppSkinComponents.kt`：
  - `@Composable fun appSkinPagePadding(extraHorizontal: Dp = 0.dp, extraTop: Dp = 0.dp, extraBottom: Dp = 0.dp): PaddingValues`（基值取 `LocalAppSkin.current.skin.spacing.pageDp.dp`，默认 `8.dp`）。
  - `@Composable fun appSkinSectionSpacing(): Dp = LocalAppSkin.current.skin.spacing.sectionDp.dp`（默认 `16.dp`）。
- **默认皮肤零差异**：`AppSkin().spacing` 默认 `pageDp = 8f, sectionDp = 16f`（`app/src/main/java/app/androidrik/rikkahub/data/model/AppSkin.kt:117-118`），替换 `PaddingValues(8.dp)` 与 `Arrangement.spacedBy(16.dp)` 后默认皮肤像素不变。
- **首批接入清单（9 处）**：
  1. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt:142-143`
  2. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt:73-74`
  3. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt`
  4. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesThemePage.kt`（已随 C1 并入 `SettingThemePage`，仅保留兼容薄入口）
  5. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt:205`
  6. `app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt:90-91`
  7. `app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/ExtensionsPage.kt:62-63`
  8. `app/src/main/java/app/androidrik/rikkahub/ui/pages/mediacreation/MediaCreationSessionsPage.kt:111`（用 `appSkinPagePadding(extraHorizontal = 8.dp, extraBottom = 88.dp)` 保留原 `16/8/16/96dp` 与 FAB 让位）
  9. `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt`（第五轮 Phase 4 已拆分为 `SettingAppearance*Page.kt` 薄委托）与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingThemePage.kt`（原行号 248-249 / 196-197）统一改调新 helper 去重。
- **约束**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingProviderPage.kt:287` 的拖拽列表继续保持 `cardGroupItemShape()` 与 `ListItemDefaults.SegmentedGap` 契约不动。

#### 3. `SmoothCornerShape` 贯通替换清单与 Lerp 红线
- **精确替换（4 核心文件 + 4 处面板宿主）**：
  1. `app/src/main/java/app/androidrik/rikkahub/ui/components/ui/AppSkinComponents.kt`：
     - `appSkinButtonShape`（`:28-29`）改用 `shapes.shapeForRadius(it)`；
     - `appSkinRoundedShape(defaultDp: Float)`（`:33-34`）返回类型由 `RoundedCornerShape` 拓宽为 `CornerBasedShape`，实现改为 `shapes.shapeForRadius(shapes.scaledCornerRadius(defaultDp))`（已核查全仓 0 处显式 `: RoundedCornerShape` 注解，3 处 `.copy(...)` 源码兼容）；
     - `appSkinInputShape`（`:42`）改用 `shapes.shapeForRadius(shapes.inputDp)`；
     - `appSkinFilledInputShape`（`:46-48`）改用 `shapes.shapeForRadius(shapes.inputDp).copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))`。
  2. `app/src/main/java/app/androidrik/rikkahub/ui/theme/AppSkinPanel.kt`：
     - `AppSkinPanel.shape(fallback: Shape, continuous: Boolean = false): Shape`（`:32`，默认参数保 `AppSkinPanelsTest` 零改动）：`radiusDp?.let { if (continuous) SmoothCornerShape(it.dp) else RoundedCornerShape(it.dp) } ?: fallback`；
     - `AppSkinPanelBox`（`:65`）、`AppSkinPanelSurface`（`:81`）及 4 处 Compose 宿主（`ChatTopBar.kt:150`、`ChatDrawer.kt:498`、`ConversationList.kt:379`、`ChainOfThought.kt:98`）透传 `continuous = LocalAppSkin.current.skin.shapes.continuous`。
  3. `app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt:509`：`OUTLINED / INSET` 整组容器改用 `LocalAppSkin.current.skin.shapes.shapeForRadius(LocalAppSkin.current.skin.shapes.cardGroupOuterDp)`（直接点亮 `builtin.ios` 连续曲率）。
  4. `app/src/main/java/app/androidrik/rikkahub/ui/components/haze/TopBarCapsule.kt:132`：`val shape = panel.radiusDp?.let { LocalAppSkin.current.skin.shapes.shapeForRadius(it) } ?: CircleShape`。
- **规避 Lerp 退化与性能红线**（对齐 `app/src/main/java/app/androidrik/rikkahub/ui/theme/SmoothCornerShape.kt:19`）：
  - **禁止替换（保持 `RoundedCornerShape`）**：① `appSkinButtonShapes`（`AppSkinComponents.kt:52-57`，M3E 按压形变触发 `lerp`）；② `CardGroupListItem`（`CardGroup.kt:327-334, 371`，按压 `animateDpAsState` 圆角）；③ `cardGroupItemShape()`（`CardGroup.kt:225-229`，公开契约与拖拽列表）；④ `ChatBubbleSurface.kt:54-65` 与 `ChatScalingDrawer.kt:208`（高频/每帧渲染不增 `Path` 构造）。
  - **默认皮肤不变**：`continuous == false` 时 `shapeForRadius` 返回 `RoundedCornerShape`。

---

### 3.2 A.2 会话配置盒与附件面板回归修复

#### 1. 修复 `onUpdateConversation` 静默丢失 `modeInjectionIds` / `lorebookIds`
- **根因**：`ExtensionSelector`（`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ExtensionSelector.kt:66-67, 153-154, 192-193`）在 `assistant.allowConversationPromptInjection == true` 时通过 `onUpdateConversation` 回写注入/世界书 ID；但 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt:379` 与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatFilesPickerSheet.kt:285-289` 均将其写成 `{ vm.setWorkspaceCwd(it.workspaceCwd) }`，导致静默丢写。
- **修复契约（严禁整对象覆盖在途流）**：
  - 复用 `ChatService.setConversationInjections(conversationId, modeInjectionIds, lorebookIds)`。P17 后由 [ConversationMetadataEditor](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationMetadataEditor.kt) 执行原子双列更新。
  - 在 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt` 新增 `fun setConversationInjections(modeInjectionIds: Set<Uuid>, lorebookIds: Set<Uuid>)`（空新会话尚未建 DB 行时确保内存态更新并在首条发送/落库时保留，与 `setWorkspaceCwd` 同口径）。
  - 在 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatExtensionsSection.kt` 中将 `ChatExtensionsRow` / `ChatExtensionsTile` / `ChatExtensionsSheet` 的歧义回调 `onUpdateConversation: (Conversation) -> Unit` 改为显式 `onUpdateConversationInjections: (Set<Uuid>, Set<Uuid>) -> Unit`，内部转接 `ExtensionSelector` 时仅提取双字段。
  - `ChatConfigSheet.kt:379`、`ChatFilesPickerSheet.kt:285-289` 与 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt:103, 236` 分别显式接线：`ChatWorkspace*` 只接 `onUpdateWorkspaceCwd`，`ChatExtensions*` 只接 `onUpdateConversationInjections`。

#### 2. `ChatConfigSheet` 思考项恢复预设与冲突警示
- **根因**：`ChatConfigSheet.kt` 内嵌的 `ReasoningInlinePicker`（`app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ReasoningPicker.kt`）仅保留了变形图标与紧凑滑块，丢掉了原 `ChatInput.kt:416, 426` 的 `reasoningPresets` 自定义预设选择与 `reasoningOverrideKeys()` 冲突警示。
- **改动规格（遵守 `supportingContent` 必须包 `Column` 红线）**：
  - 在 `ChatConfigSheet` 内从 `settings.getCurrentChatModel()` 计算 `presets = reasoningPresets(model, provider)` 与 `overrideKeys = (assistant.customBodies + model.customBodies).reasoningOverrideKeys()`。
  - 在 `ReasoningInlinePicker` 中自上而下排布（外层 `Column`）：
    1. 若 `overrideKeys.isNotEmpty()`，渲染紧凑 `errorContainer` 警示条（复用 `R.string.reasoning_picker_custom_body_conflict`）；
    2. 保留 `PickerHero + PickerValueLabel + ReasoningSlider(compact = true)`，在绑定自定义预设且未拖离当前档位时于 `PickerValueLabel` 展示预设名称；
    3. 若 `presets.isNotEmpty()`，滑块下方追加 `FlowRow(spacedBy(6.dp))` 展示 `FilterChip` 预设（选预设写 `reasoningLevel = preset.level, reasoningPresetId = preset.id`；拖动切档清 `reasoningPresetId = null`）。

#### 3. 排版毛刺与单图 `skipCropImage` 一致性修复
- **悬空分割线**：`app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt:176-182` 将 `HorizontalDivider(modifier = Modifier.fillMaxWidth())` 移入 `if (!configBox) { ... }` 分支首行，开盒纯附件态不再留悬空底线。
- **无 MCP 左侧留洞**：`ChatConfigSheet.kt:356-383` 改为组装实际存在的 `envTiles` 列表（`[McpTile(条件), ChatExtensionsTile]`），仅渲染有效项并按需在尾部补 `Spacer(Modifier.weight(1f))`，禁止左侧留白把扩展挤到右半屏。
- **单图 `skipCropImage` 一致性**：`ChatFilesPickerSheet.kt:172-181` 统一判断：当 `setting.displaySetting.skipCropImage == true` 时，**无论 `selectedUris.size == 1` 还是 `> 1`**，均直接 `inputState.addImages(importAttachments(selectedUris)); dismissAll()`；仅 `skipCropImage == false` 时进入单图/多图裁剪流程。

---

### 3.3 A.3 解除「皮肤门控功能可达性」与 `ChatScalingDrawer` 宽度对齐

#### 1. 设置首页「任务中心 / 定时任务」全皮肤常驻（单入口不重复）
- **根因**：`app/src/main/java/app/androidrik/rikkahub/data/datastore/Settings.kt:388` 默认 `taskCenterEnabled = true` 导致 `SettingPage.kt:319` 隐藏「定时任务」行，而顶部的 `SettingFeatureShortcut`（`SettingPage.kt:105, 152-160`）仅在存在 `hero` 渐变的皮肤（8 套中仅 `builtin.premium-dark`）渲染，其余 7 套皮肤设置首页无直达入口。
- **改动规格**：
  - `SettingPage.kt:319-326`（`aiAndGeneration` 组）改为**当 `!showFeatureShortcut` 时常驻渲染**：
    - `settings.taskCenterEnabled == true` → 跳 `Screen.TaskCenter`（`HugeIcons.Rocket01`、`R.string.task_center_title`、`R.string.task_center_desc`）；
    - `settings.taskCenterEnabled == false` → 跳 `Screen.SettingScheduledTasks`。
  - 当 `showFeatureShortcut == true`（浅蓝等启用 Hero 皮肤）时，由顶部 `SettingFeatureShortcut`（`AppSkinHeroCard`，`:499-511`）作为唯一快捷入口承载同一跳转，列表内不再重复——**任意皮肤下设置首页有且仅有 1 处入口**，严守 `AppSkinHeroCard` 单入口红线。

#### 2. `ChatScalingDrawer` 与 `ModalDrawerSheet` 宽度对齐
- **根因**：`app/src/main/java/app/androidrik/rikkahub/ui/components/drawer/ChatScalingDrawer.kt:77` 面板宽 `(maxWidth * 0.8f).coerceAtMost(360.dp)`，但 `ChatDrawer.kt:506` 硬编码 `ModalDrawerSheet(modifier = Modifier.width(300.dp))`，导致 >375dp 手机右侧露 20–60dp 底色缝隙。
- **改动规格**：
  - `ChatDrawerContent`（`ChatDrawer.kt:132`）新增 `drawerModifier: Modifier = Modifier.width(300.dp)` 替换 `:506` 硬编码宽度；
  - `ChatPage.kt:515`（大屏 `PermanentNavigationDrawer`）保持默认 `300.dp`；
  - `ChatPage.kt:556`（小屏 `ChatScalingDrawer`）传 `drawerModifier = Modifier.fillMaxWidth()` 贴满 `DrawerSlidePanel`（`ChatScalingDrawer.kt:174`）。

---

### 3.4 A.4 全局设置搜索止血 + `Screen.SettingSpeech` 双壳统一

#### 1. 统一 `Screen.SettingSpeech` 与 `SettingMediaPage`（零路由破坏）
- `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingMediaPage.kt:116`：`SettingMediaPage(initialTab: Int = 0, vm: SettingVM = koinViewModel())`，`:125` 改为 `rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }`。
- `app/src/main/java/app/androidrik/rikkahub/AppNavHost.kt:319-321`：**保留 `Screen.SettingSpeech` 路由类不变**，`entry<Screen.SettingSpeech>` 直接渲染 `SettingMediaPage(initialTab = 2)`。
- 清理 `SettingSpeechPage.kt:178-218` 独立 `else` Scaffold 分支（或标 `@Deprecated` 仅留 `embedded = true` 主体），消灭顶部 Tab vs 底部 NavigationBar 双壳分裂。

#### 2. 补齐 `SettingSearchIndex.kt` 缺失条目 + 去重 + 防漂移单测
- **补齐清单**（`SettingSearchIndex.kt`，现 167 条）：
  - 扩展页全量入口：`Extensions`、`TaskCenter`、`Plugins`、`Workspaces`、`Skills`、`SubagentPresets`、`QuickMessages`、`Prompts` / `Worldbooks`；
  - 遗漏核心设置项：`AppSkinSettings`（→ `SettingPreferencesUI`）、`ChatAppearanceSettings`（→ `SettingPreferencesUI`）、`uiScale`（→ `SettingPreferencesUI`）、`AppLockSettingGroup`（→ `SettingPreferencesGeneral`）、`ProviderGuardOption`（→ `SettingProvider`）（其中 `uiScale`、`AppLock`、`ProviderGuard` 随 D.2 Batch 1 提取 `R.string.*` 后入索引；`SettingPreferencesAppIdentity` / `SettingPreferencesLanguage` 已有索引保持覆盖）。
- **去重**：删除 `SettingSearchIndex.kt:650-679` 指向父页 `Screen.SettingPreferences` 的 5 条冗余代理条目，避免搜「主题」出 3 条同义结果。
- **防漂移单测**：新建 `app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndexIntegrityTest.kt`（新），断言：① `entries.map { it.id }` 唯一；② 设置首页全直达路由 + 偏好子页 + 扩展 7 子页均被覆盖；③ 非空 `advancedSection` 均属 `SettingAdvancedSection` 公开常量且路由匹配。

---

## 4. Batch B：P1 对话主界面体验升级

### 4.1 B1 `ChatTopBar` 交互重塑 + 溢出菜单收敛 + 新对话空态

#### 1. `ChatTopBar` 标题区排版与点击/长按契约（用户已拍板）
- **文件**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatTopBar.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/components/haze/TopBarCapsule.kt`。
- **副标题可读性**：`ChatTopBar.kt:273-288` 与 `ContextUsageReadout`（`:105-116`）字号由 `appSkinTextSize(8.sp)` 提至 **`11.sp`**；副标题紧凑显示 `助手名 · 模型名`（省略冗余 `(provider)` 括号以给 11sp 与上下文读数腾宽，完整供应商名在点开后的切换面板展示）。
- **手势契约**：
  - `TopBarCapsule`（`TopBarCapsule.kt:119-127, 222-233`）新增可选参数 `onLongClick: (() -> Unit)? = null`，使用 `Modifier.clip(shape).combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)`；`FULL_BAR` 模式（`ChatTopBar.kt:307`）同改 `combinedClickable`。
  - **单击标题区**：单聊调用 `onOpenIdentitySwitcher: () -> Unit` 打开统一身份/模型切换面板；群聊直接进 `onGroupDetails()`。
  - **长按标题区** & **`⋮` 溢出菜单新增「编辑标题」**：触发原 `onEditTitleClick`（空会话仍弹 `chat_page_edit_title_warning` toast）。
- **新建伴生面板 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatIdentitySwitcherSheet.kt`（新）**：
  - 单层 `AppModalBottomSheet`，顶部 `SegmentedPill`（`模型` / `助手`；空会话默认落「助手」或记住上次、有消息会话默认落「模型」；模型 Tab 顶置当前助手摘要条一键切去助手 Tab + 齿轮直达 `Screen.AssistantDetail`）。
  - **模型 Tab**：复用 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ModelList.kt:349`（透传 `modelProviderLock` 与 `notice`，选中调 `vm.setChatModel(assistant, model)`）。
  - **助手 Tab**：复用从 `AssistantPickerSheet` 抽出的 `AssistantPickerContent`，与 `ChatDrawer.kt:765-779` 保持同一切换契约（写 `settings.assistantId` 后按 `create_new_conversation_on_start` 切换；当前为未落库空会话则直接切至新助手新会话）。
- **右侧直出钮与 `⋮` 溢出菜单收敛（`ChatTopBar.kt:158-210`）**：
  - 消除 `Lucide.ListTree` 撞车：直出「本会话任务」（`:162`）改用 `HugeIcons.TaskDaily01`（与 `MessageAdd01` / `MoreVertical` 同图标家族）；「树视图」（`:181`）独占分支树图标。
  - 全部溢出项补齐 `leadingIcon`（消除左缘锯齿）：`编辑标题`、`树视图`、`消息概览`、`导出`。
  - **群聊入口协同收敛（对齐 C2 裁决）**：以抽屉 `GROUPS` 页签为群聊列表主入口；单聊下溢出菜单去掉重复的「群聊列表」，仅保留 1 项「新建群聊」（`GroupChatSheet`）；群聊下保留「群详情」（`GroupDetails`），配 `HugeIcons.UserGroup` 类图标。

#### 2. 轻量新对话空态
- **新建伴生文件**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatEmptyState.kt`（新）。
- **触发条件**：`ChatListNormal`（`ChatList.kt`）中 `visibleNodes.isEmpty() && activeCheckpoint == null && !hasLoadEarlier && !loading`。
- **内容（单聊）**：居中当前助手 `UIAvatar`（56dp）+ 助手名（点击触发 `onOpenIdentitySwitcher`）+ 助手简介/当前模型副标题 + 最多 3 条快捷消息 Chip（来自 `settings.getQuickMessagesOfAssistant(assistant)`，点选填入输入框）；仅在已设置会话系统提示词/目标时显示紧凑状态胶囊（点开编辑 Sheet），**移除空会话与非空会话底部无条件常驻的孤立「设定会话目标」按钮**。
- **`ChatRenderIndex` 同步**：从 `ChatList.kt:478-483` 的 `tailKeys` 移除 `"ConversationSystemPrompt"` 与 `"ConversationGoal"`（同步删 `ChatList.kt:914-935` 两项），保持 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt:244-260` 索引一致。

---

### 4.2 B2 Composer 状态可读性 + 配置盒单层子视图 + IME 宿主合规

#### 1. Composer 活跃状态 Pill 与右侧热区统一（顺带拆减 `ChatInput.kt`）
- **新建伴生文件**：`app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputActionRow.kt`（新），承接输入栏底部动作行装配，推动 `ChatInput.kt`（1073 行）净减。
- **活跃状态 Pill（参考 `MediaCreationComposer.kt:284-296`）**：开盒态（`slots.boxEntry == true`）且存在活跃覆写时，`SlidersHorizontal` 右侧渲染紧凑可点摘要 Pill（纯函数 `resolveChatConfigSummaryTokens(...)` 供单测）：最多 2 项（优先级：`搜索` / `思考档位或预设名` / `隐身记忆` / `MCP×N`，超出补 `+k`），整块点击打开 `ChatConfigSheet`；无覆写时退回纯图标保持克制。
- **右侧主按钮触控区**：`ActionIconButton`（`ChatInput.kt:838-855`）与发送/停止钮（`ChatInput.kt:765-826`）热区由 `30.dp` 扩至 **`40.dp`**（视觉圆底仍可 `32–34.dp` 居中），对齐左侧 `40.dp` 基线且不撑高输入栏。

#### 2. `ChatConfigSheet` 单层子视图导航（消除二层叠 Sheet）
- 参照 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ExtensionPicker.kt:48-64` 在 `ChatConfigSheet` 内部建立 `ChatConfigSubPage` 状态机（`Root / Search / Mcp / Extensions / Workspace / WorkspaceCwd / SystemPrompt / Goal`）。
- `AppModalBottomSheet`（`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/SheetDismiss.kt:96-108`）传 `ModalBottomSheetProperties(shouldDismissOnBackPress = subPage is ChatConfigSubPage.Root)`，挂 `BackHandler(enabled = subPage !is ChatConfigSubPage.Root)` 逐层回退（`Extensions` 详情页先 `extNavigation.back()` 再回 `Root`）。
- 抽出 `SearchPickerSheet` / `McpPickerSheet` / `ChatExtensionsSheet` / `WorkspaceSelectSheet` / `WorkspaceCwdPickerSheet` 的无外层壳 `*Content` 复用体（经典模式 `FilesPicker` 仍套原 Sheet 壳，零复制）；子页顶部统一返回箭头 + 标题栏；同时消除 `SearchPickerSheet` 关闭误关父盒问题。
- `SystemPrompt`（按 `assistant.allowConversationSystemPrompt` 条件显）与 `Goal`（常驻，带已设状态副标题）归入 `ChatConfigSheet`「会话」组。

#### 3. IME 宿主全量合规（清零聊天域 `[G]` 与 `[C]` 及规则 2 漏报）
- **迁出 `LazyColumn` 内联文本框**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ConversationSystemPromptCard.kt:29-153` 不再放进 `ChatList` 的 `LazyColumn`；改为 `ChatConfigSheet` 子页（及空态胶囊直达独立 `AppModalBottomSheet`），严格使用 `Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()))` + `rememberTextFieldState` + 显式保存/清除。
  - **同步补齐元数据安全写回**：在 `ChatService.kt` / `ConversationRepository.kt` / `ChatVM.kt` 补单列 `setConversationSystemPrompt(prompt: String?)`（走 `updateConversationMetadata` + 空会话 `force = true`），淘汰 `ChatPage.kt:1615-1618` 整对象 `vm.updateConversation(conversation.copy(...))`。
- **升级 `CompressContextDialog` → `ModalBottomSheet` 并清零 `[G]`**：
  - 参照 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/GroupCompressionSheet.kt:38-75`，将 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/CompressContextDialog.kt:106-249` 由 `AlertDialog` 升级为 `AppModalBottomSheet`（保留原函数名或薄委托平滑兼容），内容严格 `Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())`。
  - `NumericDialogField`（`:331-356`，现 `[G]` 命中点 `:337`）改用 `rememberSyncedPersistedTextFieldState`（`app/src/main/java/app/androidrik/rikkahub/ui/hooks/PersistedTextFieldState.kt:119`，`debounceMillis = 0L`，校验区间）+ `AppOutlinedTextField(state = ...)`，避免回声重置活跃 IME 且支持预设一键回填；`additionalPrompt` 改 `rememberTextFieldState("")`。
- **修复 `MessageQueuePanel.kt:190` `[C]` 告警**：`app/src/main/java/app/androidrik/rikkahub/ui/components/ai/MessageQueuePanel.kt:190-216` 队列编辑改 `AppModalBottomSheet`（或 `AlertDialog` 内包 `imePadding().verticalScroll(...)`）+ `rememberTextFieldState`；同步把 `:104, 140` 与 `ChatInput.kt:636` 硬编码中文入三语 `strings.xml`。

---

### 4.3 B3 消息动作面板重排 & 群聊控制条收敛

#### 1. `ChatMessageActionsSheet` 分层紧凑化 & 行内动作条热区
- **文件**：`app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageActions.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageBranch.kt`、`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ConversationTreeSheet.kt`。
- **面板分层**：
  - **顶部 4 列高频动作格**：`选段复制` / `引用`（条件）/ `编辑` / `收藏`（条件），首屏免滚动直达。
  - **多段工具消息编辑收敛**（`ChatMessageActions.kt:378-438`）：不再把多文本段裂成 N 张 64dp 大卡；单段直接编辑，多段点击「编辑」在同面板展开紧凑分段选择列表。
  - **下方分组 `CardGroup`**：
    - 分支与分享组明确图标与副标题区分：「复制到新会话（创建分支）」用 `HugeIcons.GitFork` + 副标题；「在此开新时间线（树内分叉）」**停用与定时任务撞车的 `HugeIcons.Time02`**（`ChatMessageActions.kt:510` 与 `ConversationTreeSheet.kt:276`），改用分支/路径图标（如 `HugeIcons.GitBranch` / `HugeIcons.Route02`）+ 副标题「在本会话内新增兄弟分支」；接「WebView 预览」（条件）、「多选分享/导出」。
    - 危险区：`删除` 独立置底（`errorContainer`）。
- **行内触控**：行内动作图标（`ChatMessageActions.kt:108-222`）水平热区由 `32.dp` 提至 `36–40.dp`；候选 `x/y` 与兄弟时间线 `时间线 x/y`（`ChatMessageBranch.kt:63-172`）并存时加细竖分隔线或轻底色胶囊区分。

#### 2. 群聊控制条收敛（对齐单聊配置盒范式）
- **文件**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/GroupChatControls.kt` + 新建 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/GroupConfigSheet.kt`（新）。
- **常驻条收紧为最多 2 紧凑行**：
  - 行 1：成员横滚 `FilterChip`（含「点名发言」紧凑图标钮）；
  - 行 2：回复模式胶囊（`选定 / 顺序 / 多成员点名 / 有界轮询 / 主持人`，摘要内联）+ 右侧统一「群配置」按钮（`HugeIcons.SlidersHorizontal`，带覆盖提示点）。
- **`GroupConfigSheet`（新）**：将原 `GroupChatControls.kt:58-63` 滑出屏外的 6 项（`成员管理 / 成员参数 / 群记忆 / 群工具权限 / 群工作区 / 群压缩`）收为两列 `ConfigTileGrid`（复用 `ChatConfigTile`），优先单层子视图切换不叠二层 Sheet。
- 同步将 `GroupChatControls.kt`、`ChatStatusDock.kt:224-280`、`ChatMessage.kt:330-340`、`ChatPage.kt:810`、`ChatList.kt:1010, 1024, 1041` 的硬编码文案迁入三语 `strings.xml`。

---

## 5. Batch C：P1 设置与抽屉 IA 二次收敛

### 5.1 C1 外观与主题归拢 + 色源修复与皮肤色板透明化

#### 1. 合并 `SettingPreferencesThemePage` → `SettingThemePage`（5 跳 → 4 跳）
- 将原 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesThemePage.kt`（已迁出至 `ThemePreferencesSection.kt`）全部 4 项（动态取色开关、动态种子色 + `AlertDialog`、AMOLED 纯黑）迁入 `SettingThemePage.kt` 顶部第一个 `CardGroup`（以独立伴生组件承载，避免 `SettingThemePage.kt` 膨胀）。
- `SettingPreferencesPage.kt:88` 改为 `navController.navigate(Screen.SettingTheme)`；**路由兼容**：`Screen.kt:123` 保留 `Screen.SettingPreferencesTheme`，`AppNavHost.kt:249-251` 改为渲染 `SettingThemePage()`；`SettingGlobalSearchPage.kt:243` 与 `SettingSearchIndex.kt:681-698` 同步改为 `Screen.SettingTheme`。

#### 2. 纯视觉项与 TTS 规则归位（一项一家）
- **视觉项迁移**：将 `SettingPreferencesGeneralPage.kt:255-430` 的模糊/液态玻璃/浮动胶囊输入栏/图标淡出/顶栏模糊/页面玻璃/可读性开关整块抽出至伴生文件 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/SettingUiGlassSection.kt`（新），挂载到 `SettingPreferencesUIPage.kt`（`ChatAppearanceSettings` 下方）。
- **TTS 规则迁移**：将 `SettingPreferencesGeneralPage.kt:725-783` 的 `setting_page_tts_settings` 组（只读引号内 / 读括号外 / 自动朗读）迁入 `SettingSpeechPage.kt:126-140`（Tab 0 列表上方 `TTSPlaybackSpeedSetting` 下方）。
- **搜索定位同步**：`SettingSearchReveal.kt:19` 同步 `GENERAL_GLASS` / 新增 `UI_GLASS = "ui_glass"` 由 `SettingPreferencesUIPage.kt:212` 消费高亮；`SettingSearchIndex.kt:403-445`（6 条视觉项）路由改 `Screen.SettingPreferencesUI`、`pageTitle` 改 `R.string.setting_page_preferences_ui`；`SettingSearchIndex.kt:521-540`（3 条 TTS 规则）路由改 `Screen.SettingSpeech`（重定向至 `SettingMediaPage(initialTab = 2)`）、`pageTitle` 改 `R.string.speech_page_title`。

#### 3. 色源修复与 `skin.palette != null` 接管透明化（含一键停用皮肤配色）
- **中性灰阶派生修复（`app/src/main/java/app/androidrik/rikkahub/ui/theme/Theme.kt:130-149`）**：
  - 抽纯函数 `internal fun deriveExtendGrayScale(base: ExtendColors, surface: Color, onSurface: Color): ExtendColors`；
  - 触发条件改为 `val shouldDeriveGray = skin.skin.palette != null || (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)`；
  - 用 `remember(extendColors, colorSchemeOverridden.surface, colorSchemeOverridden.onSurface, shouldDeriveGray)` 缓存（取 AMOLED 覆盖前 `colorSchemeOverridden` 防止纯黑塌缩 `gray1..gray3`；默认皮肤关动态色逐像素不变）。
- **SUCCESS 标签色修复**：`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/Tag.kt:44` 将 `TagType.SUCCESS -> MaterialTheme.extendColors.gray8` 修复为 `MaterialTheme.extendColors.green8`。
- **`AppSkinOverrides.ignoreSkinPalette`（旧 JSON 零迁移）**：`app/src/main/java/app/androidrik/rikkahub/data/model/AppSkin.kt:174-215` 新增 `val ignoreSkinPalette: Boolean = false`：
  - `applyTo(base)`：`palette = if (ignoreSkinPalette) null else (palette ?: base.palette)`；
  - `withEdits(before, after)`：`before.palette != null && value.palette == null` 时置 `ignoreSkinPalette = true, palette = null`；`value.palette != null` 时置 `ignoreSkinPalette = false`；切全量皮肤/重置写新 `AppSkinOverrides()` 自动恢复 `false`，与 `SkinTrialController` 天然一致。
- **主题页提示条组件**：新建 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/SkinPaletteOverrideBanner.kt`（新）挂入 `SettingThemePage.kt`：
  - `LocalAppSkin.current.skin.palette != null` 时：展示 `secondaryContainer` 提示卡写明当前皮肤名已接管配色，提供按钮「使用下方主题配色（保留皮肤布局）」（经 `settingsStore.update {}` + `AppScope` 写 `palette = null, ignoreSkinPalette = true`）；下方动态取色/主题行降权 `alpha = 0.55f` 并说明；
  - `baseSkin.palette != null && ignoreSkinPalette` 时：展示一行轻量恢复条「已停用“{skinName}”自带配色 · [恢复]」（写回 `ignoreSkinPalette = false`）。

---

### 5.2 C2 抽屉首屏减厚 + 触控热区 + 群聊入口边界

- **合并排序与定位行（省 2 整行）**：将 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/DrawerFolderUi.kt:46` 的 `FolderBar` 包装为 `Row(verticalAlignment = Alignment.CenterVertically)`，`LazyRow` 占 `Modifier.weight(1f)`，右侧紧跟 1–2 个 `40–44.dp` 紧凑 `IconButton`（带 `Tooltip`）：「定位当前对话」（`Lucide.LocateFixed`，保留原可见条件）+「排序」（`HugeIcons.ArrowUpDown`，`!selectionMode` 时显示）；删除 `ChatDrawer.kt:459-480` 与 `:526-546` 两块独立行，首屏多露 2–3 条会话。
- **修复搜索按钮热区**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/DrawerChrome.kt:161-168` 将 `trailingIcon` 容器由 `size(32.dp)` 提至 `Modifier.minimumInteractiveComponentSize()`（或 `size(44.dp)` 内嵌 `18.dp` 图标），消除误点进「历史记录」。
- **群聊双入口关系**：抽屉 `GROUPS` 页签（`ChatDrawer.kt:442-455, 548-550`）为唯一常驻列表入口；`Screen.GroupChats` 路由保留兼容，但 `ChatTopBar` 溢出菜单移除重复列表项（见 §4.1）。

---

### 5.3 C3 清偿原提案尾账（P0-3 + 全局记忆触发 + 双存储合一）

1. **原提案 P0-3（默认对话模型改名 + 提供商页反向链接）**：
   - 三语 `strings.xml`：`setting_page_default_model` 改为「默认对话模型与提示词」（`Default Chat Models & Prompts` / `預設對話模型與提示詞`）；
   - `SettingProviderPage.kt:186`（`CatalogBatchControls` 下方、`LazyColumn` 顶部）增加一行紧凑跳转卡，显示当前 `defaultModelName`，点击直达 `Screen.SettingModels`。
2. **`SettingModelPage` 补全局记忆整理触发入口（5 跳 → 3 跳）**：
   - `SettingModelPage.kt:286`（`memoryConsolidationModelId` 下方）新增 `CardGroup` 行（`R.string.memory_trigger_page_title` + 当前全局触发模式副标题 → `Screen.SettingMemoryTrigger`）；`AssistantMemoryPage.kt:739` 入口保留作快捷跳转并注明「全局配置」。
3. **合并 `SettingFiles` + `SettingStorage` 为「存储与缓存」双 Tab 页（设置首页维持 16 行）**：
   - 新建 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingStorageHubPage.kt`（新）：仿 `SettingMediaPage` 的 `embedded: Boolean = false` 范式，底部 `BottomAppBar` 双 Tab（Tab 0「聊天文件」嵌 `SettingFilesPage(embedded = true)`，Tab 1「缓存管理」嵌 `SettingStoragePage(embedded = true)`；`TopAppBar` 动作随 `selectedTab` 与 `selectionMode` 切换）。
   - **路由兼容**：`Screen.kt:203, 206` 保留 `Screen.SettingFiles` 与 `Screen.SettingStorage`，`AppNavHost.kt:345-351` 分别映射 `SettingStorageHubPage(initialTab = 0 / 1)`。
   - `SettingPage.kt:397-420` 合并为 1 行「存储与缓存」（跳 `Screen.SettingFiles`，副标题留文件数/体积，消除 `HugeIcons.Package` 撞车）；与 A.3「任务中心」常驻行相抵，设置首页维持 **16 行**。

---

## 6. Batch D：P2 共享组件、动效抛光与本地化清偿

### 6.1 D1 共享组件与动效体系收口

1. **`FormItem` 修复与层级收敛（`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/Form.kt:24-60`）**：
   - `:38` 内层 `Column` 去掉重复的 `modifier`（改为 `Modifier.weight(1f)`），修复 5 文件 20 处带 `modifier` 调用（含 `AssistantBasicPage.kt:228, 254, 278` 等 11 处）的 padding 翻倍错位；
   - `description == null` 时不发射空 `Column`（`:45-55`），消除多余 4dp 空隙；
   - `description` 字阶由 `labelSmall` 改为 `bodySmall`（`onSurfaceVariant`），避免 `engineering` 皮肤 `monoLabels = true` 把全部表单说明变等宽字体。
2. **`SegmentedPill` 抛光（`app/src/main/java/app/androidrik/rikkahub/ui/components/ui/SegmentedPill.kt:23-72`）**：
   - 外层 `Row` 统一 `padding(2.dp)`，内部项去单边 `padding(vertical = 2.dp)` 且保 `.heightIn(min = 48.dp)`；
   - 同心圆角：`outer = shapes.buttonDp ?: shapes.scaledCornerRadius(24f)`，外层 `shapes.shapeForRadius(outer)`、内层 `shapes.shapeForRadius((outer - 2f).coerceAtLeast(0f))`；
   - 选中背景/文字色走 `animateColorAsState(tween(LocalMotionTokens.current.quickMs))`。
3. **`CardGroup` 展开过渡 & `CardGroupValueChip`（`CardGroup.kt:444-528`）**：
   - 分组内部 items `Column` 加 `Modifier.animateContentSize(animationSpec = tween(LocalMotionTokens.current.collapseMs))`（无越界弹簧、移除动画归零）；
   - `CardGroupValueChip`（`:453`）形状改 `appSkinButtonShape(RoundedCornerShape(999.dp))`。
4. **`ExpressivePopup` 收敛（替代 26 文件 28 处 `DropdownMenu`）**：
   - 首批 9 处核心页：`MediaCreationSessionsPage.kt:303`、`MediaCreationComposer.kt:691`、`MediaCreationRecordItem.kt:501`、`DrawerFolderUi.kt:79`、`GroupChatsPage.kt:124`、`FavoritePage.kt:147`、`SearchPage.kt:236`、`SettingMediaPage.kt:151`、`SettingKnowledgeBasePage.kt:204`；
   - 第二批其余 19 处（`SettingSpeechPage`、`SettingSearchPage`、`LorebookPage`、`WorkspacePage`、`StatsPage` 等）；
   - 同步补齐 `ExpressivePopup.kt:65` 走 `CornerBasedShape` squircle 与 `LocalMotionTokens` 归零。
5. **`GlassTopBarScaffold` 底色断层清理**：
   - 6 个内容页补传 `containerColor = CustomColors.topBarColors.containerColor`：`HistoryPage.kt:119`、`MediaCreationPage.kt:129`、`ImgGenPage.kt:154`、`TranslatorPage.kt:106`、`ShareHandlerPage.kt:62`、`DebugPage.kt:75`；
   - 2 页按设计豁免：`WorkspaceTerminalPage.kt:99`（`AppSkinTerminal` 接管）、`WebViewPage.kt:87`（全幅网页）。
6. **`LocalMotionTokens` 接入 `LocalSystemReduceMotion` + 清理废弃 `MotionTokens`**：
   - `app/src/main/java/app/androidrik/rikkahub/ui/theme/MotionTokens.kt:55-70`：`rememberResolvedMotionTokens` 改为读取 `rememberSystemReduceMotion()`（复用 `RouteActivity.kt:479` 根级 `ContentObserver`），替代一次性 `Settings.Global.getFloat(...)`；
   - 迁移剩余 6 个 Compose 文件共 10 处旧 `ui.components.motion.MotionTokens` 引用至 `LocalMotionTokens.current`：`Switch.kt:80`（`quickMs`）、`ChainOfThought.kt:126`（`pressMs`）、`ContextUsageRingButton.kt:68`（`emphasizedMs`）、`PlanBar.kt:69`（`quickMs`）、`AsrButton.kt:79, 84, 107, 140`（`standardMs`/`quickMs`/`slowMs` + `reduced` 静止守卫）、`ChatMessageTranslation.kt:272`（补 `reduced` 静止守卫）。`ui/components/motion/MotionTokens.kt` 保留仅作跨模块/非 Compose 冻结兜底；
   - 可选平滑增强：`RouteActivity.kt:513-527` 的 `NavDisplay` 与 `ChatScalingDrawer.kt:54` 在 `standardMs == 0` 时退化 `snap()`，`AppSkinMotion.STANDARD` 下转场去掉大幅 `scaleOut(0.7f)` 改轻量位移+淡出。

### 6.2 D2 生产硬编码中文分批清偿（215 处）+ 防回归脚本

同步补齐 `app/src/main/res/values/strings.xml`、`values-zh/strings.xml`、`values-zh-rTW/strings.xml`，分 3 批清偿：

1. **D.2-1（最高优先，~30 处，前置解锁全局搜索与外置语言包）**：`AppLockSettingGroup.kt`(12) + `AppLockGate.kt`(3) + `ProviderGuardOption.kt`(9) + `SettingPreferencesUIPage.kt`(5，含「界面缩放」「导出脱敏」) + `ModelSettingsForm.kt`(4) + `QuotaQueryOption.kt`(3) + `PluginsPage.kt`(1)；完成后把「应用锁」「界面缩放」「请求守卫」补入 `SettingSearchIndex.kt`。
2. **D.2-2（~37 处，记忆与定时任务）**：`MemoryEvidenceSheet.kt`(9) + `ScheduledTasksPage.kt`(9) + `FollowUpTimeControls.kt`(8) + `MemoryGarden.kt`(6) + `FollowUpTaskActions.kt`(5) + `MemoryStarMap.kt`(1)。
3. **D.2-3（~120 处，群聊与聊天杂项）**：`GroupWorkspaceSheet.kt`(22) / `GroupMemorySheet.kt`(20) / `GroupDiscussionSheet.kt`(19) / `GroupLinuxImagesSheet.kt`(14) / `GroupChatControls.kt`(10) / `GroupCapabilitiesSheet.kt`(8) / `GroupMcpCapabilitiesSheet.kt`(8) / `GroupReplyOrderSheet.kt`(8) / `GroupSkillCapabilitiesSheet.kt`(7) / `GroupMemberSettingsSheet.kt`(2) + `ChatStatusDock.kt`(2) + `ChatInput.kt`(1)（可与 B3 群聊收敛合并清偿）。
- **防回归检查**：新增只读脚本 `scripts/audit_hardcoded_zh.py`（新）（排除 `@Preview` / 注释 / `debug/` / `Perf*.kt`，维护基线豁免白名单），对 `ui/pages/setting/` 启用零新增门禁。

---

## 7. 专项演进门槛：旧版 `ImgGenPage` 退役与 `NavStats` 复评

### 7.1 旧版 `ImgGenPage` 分阶段退役条件（用户已拍板）

实码核查确认 `ImgGenPage` 存在 **3 项不可直接强删的硬依赖**：
1. `ImgGenPage.kt:488` 是全仓**唯一写入 `Settings.imageGenerationModelId` 的 UI**（聊天生图工具 `ImageTools.kt:33` 依赖该字段）；
2. `ImgGenPage.kt:186`（`ImageGalleryScreen`，读 `GenMediaRepository.getAllMedia()`）是全仓**唯一的全局扁平生图图库**（`MediaCreationService.kt:428` 仍双写 `genmediaentity`，旧备份还原也写此表）；
3. `app/src/main/res/xml/shortcuts.xml:26-34` 静态桌面快捷方式 `image_gen` 指向 `ACTION_IMAGE_GEN`（`RouteActivity.kt:308`）。

据此确立 **4 阶段退役门槛**：

| 阶段 | 准入 / 触发门槛 | 具体动作与兼容策略 |
|---|---|---|
| **Stage 0：前置解耦（必达硬门槛）** | 功能与数据 100% parity | ① `SettingMediaPage` Tab 0 顶部新增「默认聊天生图模型」选择器（写 `Settings.imageGenerationModelId`）；② `MediaCreationSessionsPage` 增加「全部图库 / 历史图库」Tab 或顶部入口（消费 `GenMediaRepository.getAllMedia()`，支持查看/保存/删除存量及备份恢复图）；③ 核验多图数量（1–4）、尺寸、多参考图编辑在 `MediaCreationPage` 齐平；④ `shortcuts.xml:26-34` 改绑 `ACTION_MEDIA_CREATION`。 |
| **Stage 1：量化观测期** | 基于 `NavStats`（`app/src/main/java/app/androidrik/rikkahub/utils/NavStats.kt`） | 连续观测 **≥ 30 天**（或 ≥ 2 个公开测试版本），在样本量 `pageCounts["ImageGen"] + pageCounts["MediaCreation"] >= 50` 时：`ImageGen` 占比 **`< 5%`**，且 `MediaCreation` 无未闭环 P0/P1 生图回归。 |
| **Stage 2：软退役宽限期** | 达标后持续 **≥ 1 个正式小版本** | `ImgGenPage` 顶部展示一次性公告条（「旧版图像生成将于下版本移除，历史图片已在媒体创作图库保留」+ 一键跳转）；`RouteActivity.kt:308` 将 `ACTION_IMAGE_GEN` 转发至 `openNewMediaCreation(backStack)`（兼容老用户桌面固定快捷方式）。 |
| **Stage 3：代码移除与路由兜底** | 宽限期满且零阻塞反馈 | 移除 `ImgGenPage.kt`、`ImgGenVM.kt` 与 `MediaCreationSessionsPage.kt:114` 兼容入口；**保留 `Screen.ImageGen` 路由类不删**，`AppNavHost.kt:225` 改为直接渲染 `MediaCreationSessionsPage()`；**保留 `GenMediaEntity` / `GenMediaDAO` / `GeneratedImage`** 服务全局图库与旧备份导入；更新 `ModelSettingsForm.kt:486` 提示。 |

### 7.2 基于 `NavStats` 复评抽屉排序与 P2 主导航的触发条件

- **最小有效样本门槛**：`System.currentTimeMillis() - NavStats.snapshot().startedAt >= 30 天`，且总进入 `pageCounts.values.sum() >= 300`、`pageCounts["Chat"] >= 100`。
- **抽屉动作重排/收纳触发**：抽屉出站转移集合 `Chat>{Assistant, Favorite, Stats, Setting, History, MessageSearch, MediaCreationSessions, Translator}` 中，某项连续两周期占比 `< 3%` 时允许降级收纳或重排。
- **P2 主导航（抽屉 vs 底部导航）立项触发**：仅当非设置高频顶层目的地（`MediaCreationSessions` / `History` / `Assistant` / `Translator`）合计占 `Chat>` 出站转移 **`> 40%`** 且存在明显高频双向回切（`Chat>X` 与 `X>Chat` 比值接近 `1:1`）时，才立项做可选皮肤/实验开关评估，不破坏默认抽屉骨架。

---

## 8. 风险、不可破坏红线与回滚策略

| # | 风险 / 红线 | 守卫与对策 |
|---|---|---|
| 1 | **默认皮肤视觉漂移** | `builtin.default`（`continuous = false`、`pageDp = 8f`、`sectionDp = 16f`、`palette = null`、`ignoreSkinPalette = false`）逐像素不变；新能力只在显式 token 或用户操作下生效 |
| 2 | **旧备份 / 皮肤 JSON / Nav3 返回栈不兼容** | `ignoreSkinPalette` 默认 `false` 零迁移；**所有被合并/退役页面均保留原 `Screen.*` 类**（`SettingSpeech`、`SettingPreferencesTheme`、`SettingStorage`、`ImageGen`、`GroupChats`），在 `AppNavHost` 重定向，防反序列化崩溃 |
| 3 | **IME 宿主回归** | 全程守住 `audit_ime_trap.py` `A=0, A'=0(豁免 0), D=0`，并清零 `CompressContextDialog.kt:337`（`[G]`）与 `MessageQueuePanel.kt:190`（`[C]`）；禁止把 `TextField` 放回 `LazyColumn`；主题页写操作走 `settingsStore.update {}` + `AppScope` |
| 4 | **`CardGroup` 单子节点坑 & Lerp 退化** | `supportingContent` 多块必包 `Column`（重点复查 `ChatConfigSheet` 思考项）；§3.1 明列 4 类禁止换 `SmoothCornerShape` 的动态/高频路径 |
| 5 | **在途流数据覆盖** | `setConversationInjections` 与 `setConversationSystemPrompt` 一律走原子单/双列 `updateConversationMetadata`，禁止整对象 `updateConversation(conversation.copy(...))` |
| 6 | **关盒回退破坏** | `DisplaySetting.chatInputConfigBox = false` 时经典输入栏与 `FilesPicker` 完好，且同步享受 A.2 注入回调修复与单图 `skipCropImage` 修复 |
| 7 | **分批独立回滚** | Batch A（A.1–A.4）、B（B1–B3）、C（C1–C3）、D（D1–D2）均无破坏性 DB schema 变更，每子批独立提交、独立可 `git revert` |

---

## 9. 分期执行顺序与验证矩阵

### 9.1 推荐执行顺序

1. **Batch A（P0 止血，优先合入）**：A.1（顶栏折叠/间距/Squircle）→ A.2（配置盒/附件回归）→ A.3（任务中心可达/抽屉宽幅）→ A.4（搜索补全/语音单壳）。
2. **Batch B（P1 对话主界面）**：B1（TopBar 切助手模型 + 轻量空态）→ B2（状态 Pill + 拆 `ChatInputActionRow` + 单层子视图 + IME 合规）→ B3（消息动作面板 + 群聊配置盒）。
3. **Batch C（P1 设置与抽屉 IA）**：C1（主题合并 + 色源/提示条 + 视觉/TTS 归位）→ C2（抽屉首屏减厚 + 热区）→ C3（P0-3 + 记忆触发 + 双存储合一）+ 顺带推进 §7.1 Stage 0 前置解耦。
4. **Batch D（P2 抛光与本地化）**：D1（共享组件 + 动效收口）与 D2-1/2/3（硬编码中文清偿 + `audit_hardcoded_zh.py`（新））；其中 D2-1 可提前至 A.4 同步执行以一次性解锁全局搜索条目。

### 9.2 静态与自动化验证命令

- **构建与单测**：
  - `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest`
  - 定向单测：
    - 视觉/主题：`./gradlew :app:testDebugUnitTest --tests "app.androidrik.rikkahub.ui.theme.*" --tests "app.androidrik.rikkahub.ui.components.haze.*" --tests "app.androidrik.rikkahub.ui.components.motion.*"`（含 `AppSkinTest` `ignoreSkinPalette`、`deriveExtendGrayScale`、`AppSkinPanelsTest`）
    - 聊天域：`./gradlew :app:testDebugUnitTest --tests "app.androidrik.rikkahub.ui.components.ai.ChatInputSlotPolicyTest" --tests "app.androidrik.rikkahub.ui.components.ai.ExtensionPickerNavigationTest" --tests "app.androidrik.rikkahub.ui.pages.chat.ChatMessageEditGuardTest"` + 新增 `ChatConfigSummaryTest`（新）、`ChatServiceMetadataSafetyTest`（新）、`ChatConfigSubPageNavigationTest`（新）
    - 设置搜索：`./gradlew :app:testDebugUnitTest --tests "*SettingSearch*"`（含新增 `SettingSearchIndexIntegrityTest.kt`（新））
- **仪表测试**：
  - `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.androidrik.rikkahub.ui.components.ui.SegmentedPillTest,app.androidrik.rikkahub.ui.components.haze.LiquidGlassSmokeTest,app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffoldScrollTest`
- **静态脚本门禁**：
  - `python scripts/audit_ime_trap.py`（`A=0, A'=0`，且 `[G]` 去掉 `CompressContextDialog.kt:337`、`[C]` 去掉 `MessageQueuePanel.kt:190`）
  - `python -B scripts/test_audit_ime_trap.py`
  - `python scripts/audit_longfile.py`（零新增超 800 行文件，触达超标文件不净增）
  - `python scripts/audit_docs_status.py --strict`（`L=0 P=0 N=0`）
  - `python scripts/audit_hardcoded_zh.py`（待建）（`ui/pages/setting/` 为 0）
  - 源码收口检查：`ui/components` 与 `ui/pages` 中 `import app.androidrik.rikkahub.ui.components.motion.MotionTokens` 归零；`AppSkinComponents.kt` 除 `appSkinButtonShapes` 外零 `RoundedCornerShape(`。

### 9.3 真机验收矩阵（PJX110）

1. **Batch A**：5 高频页顶栏折叠（普通/玻璃/AMOLED）；8 套内置皮肤（深/浅色）下设置首页均有且仅有 1 个任务中心入口；411dp 手机与 ≥1100dp 平板抽屉贴合无露缝；开 `allowConversationPromptInjection` 开关世界书/注入杀进程重启落库；360dp + 200% 字号核查 `ChatConfigSheet` 思考标尺/预设/冲突警示不挤爆；单图选图 `skipCropImage = true/false` 一致。
2. **Batch B**：`ChatTopBar` 单击切助手/模型、长按与 `⋮` 改标题（`FULL_BAR` & `CAPSULES` 两档）；空会话显示轻量空态、非空会话底部无孤立目标钮；`ChatConfigSheet` 进 搜索/MCP/扩展/工作区 按系统返回逐层回根再关闭（无二层暗幕）；`CompressContextDialog` Sheet + 会话系统提示词/目标 + 队列编辑在系统中文 IME 连续输入无抖动/丢字/回声重置；群聊配置盒与消息动作面板首屏高频可达。
3. **Batch C & D**：主题页合并 4 跳直达 + 浅蓝/纸质感/工程感/iOS 下 `SkinPaletteOverrideBanner` 停用与恢复；搜索模糊/玻璃/TTS 规则跳转自动展开高亮；抽屉首屏工具条与搜索热区 44dp；系统「移除动画」切换即时生效（无需重启进程）；旧路由（`SettingSpeech` / `SettingPreferencesTheme` / `SettingStorage` / `ImageGen`）恢复零崩溃。

---

## 10. 实施进度与验收回填

| 批次 | 状态 | 提交号 | 验收记录 |
|---|---|---|---|
| Batch A.1 视觉基座止血 | 已实施（待真机抽检） | `1bd0060c51` | 编译与 `AppSkinPanelsTest` 通过；`GlassTopBarScaffoldScrollTest` 已提交，PJX110 instrumentation 启动失败已记录待复测 |
| Batch A.2 会话配置盒/附件回归修复 | 已实施（待真机抽检） | `3b8e2b4cec` | 编译与 `ui.components.ai.*` 单测通过 |
| Batch A.3 任务中心可达 & 抽屉宽幅 | 已实施（待真机抽检） | `1bd0060c51` | 编译通过 |
| Batch A.4 全局搜索 & 语音单壳 | 已实施（待真机抽检） | `507fea3938` | `SettingSearchIndexIntegrityTest` 通过 |
| Batch B1 `ChatTopBar` & 轻量空态 | 已实施（待真机抽检） | `7f511fc30c` | 编译、`ui.pages.chat.*` 与 `ui.components.ai.*` 单测及 IME/长文件门禁通过 |
| Batch B2 Composer Pill / 单层子视图 / IME 合规 | 已实施（待真机抽检） | `0028a630ee` | 编译、`ui.components.ai.*`/`ui.pages.chat.*`/`service.*` 单测通过；`audit_ime_trap` `[G]` 清除 `CompressContextDialog`、`[C]` 清除 `MessageQueuePanel`；`ChatInput.kt` 减至 905 行 |
| Batch B3 消息动作面板 & 群聊配置盒 | 已实施（待真机抽检） | `c60110eb5f` | 编译、`ui.components.ai.*`/`ui.components.message.*`/`ui.pages.chat.*` 单测及 `audit_ime_trap`/`audit_longfile`/`audit_docs_status` 门禁通过；聊天域硬编码文案已入三语资源 |
| Batch C1 外观主题归拢 & 色源透明化 | 已实施（待真机抽检） | `3b2dd8c47e` | 编译、`ui.theme.*`/`*SettingSearch*` 单测及 IME/长文件/文档门禁通过；主题页合并、玻璃/TTS 归位、`deriveExtendGrayScale`、`Tag.green8` 与 `ignoreSkinPalette` 提示条已落地 |
| Batch C2 抽屉首屏减厚 & 热区 | 已实施（待真机抽检） | `41ae5538e7` | 编译、`ui.pages.chat.*` 单测及 IME/长文件门禁通过；排序/定位并入 `FolderBar` 行尾（40dp 图标钮 + Tooltip），`ChatDrawer.kt` 1189→1165 行；搜索入口热区 32→44dp |
| Batch C3 原提案尾账（P0-3 / 记忆触发 / 双存储合一） | 已实施（待真机抽检） | `938196f13b` | 编译、`*SettingSearch*` 单测及 IME/长文件/文档门禁通过；`setting_page_default_model` 三语改名 + 提供商页反向链接卡、`SettingModelPage` 记忆触发直达行（含「全局」标注）、新增 `SettingStorageHubPage.kt` 双 Tab 页并保留 `SettingFiles` / `SettingStorage` 路由，设置首页两行合一行 |
| Batch D1 共享组件 & 动效收口 | 已实施 | `c4a1b3d074`、`1bb9ab3282`、`e76606ba7c` | 基础组件、动效、首批 9 处与剩余 19 处均已提交；生产 UI 原生 DropdownMenu 调用归零 |
| Batch D2 硬编码中文分批清偿 & 审计脚本 | 已实施 | `de7932f6f3`、`b87966ec7a`、`58056fd15c`、`a39f83163e`、`6003a4da02` | 设置门禁排除搜索关键词数据；不以全仓硬编码命中数代替本轮范围核验 |
| §7.1 旧版 `ImgGenPage` Stage 0 前置解耦 | 四项已实现，验收分项记录 | `814424cb81` | 模型设置、独立历史图库、多图/尺寸/参考图与静态桌面入口；[验证范围及待实测项](../verification/ui-round4-2026-12-06.md)，Stage 1–3 未启动 |
