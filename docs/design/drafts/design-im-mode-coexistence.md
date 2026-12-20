# IM 模式首页与现行模式共存设计方案（阶段 1 + 阶段 2）

> 状态：草稿（阶段 1 已提交于 `9d9d3f6892`，阶段 2 均已实施并验证）
> 日期：2026-12-21
> 参考：上游 `3fd69c8423`（#2432，`feat(chat): 新增 IM 模式首页，会话不再按助手拆分`）

## 1. 目标、非目标与分期

### 目标
- 引入可免重启热切换的 **IM 模式首页**，与 Neomix 现行经典抽屉模式零破坏共存。
- 默认关闭（`im_mode = false`），存量用户零感知；经典模式下的 `ChatScalingDrawer` / `PermanentNavigationDrawer`、文件夹、手工排序（`sort_order`）、多选批量管理、抽屉工作区文件面板保持不变。

### 非目标
- 不改动经典模式任何现有行为，不擅自执行阶段 2 的 `git commit` / `git push`。

### 两阶段拆分
- **阶段 1（已完成，提交 `9d9d3f6892`）**：导航底座与热切换、显式 `assistantId` 透传、`ChatDraftStore` 实时草稿首行预览、IM 0 消息空草稿占位清理、跨助手全量时间流（含群聊筛选与管理）、工作区文件 BottomSheet、个人页、`AppSkin` 对齐、三语 i18n、全量导航入口收口、单元测试与审计门禁。
- **阶段 2（本轮已实施）**：
  - **Batch 2A（DB `v90 → v91` `preview` 列）**：`ConversationEntity` 新增可空 `preview` 列、`Conversation` 增加只读 `@Transient val preview: String? = null` 与基于激活分支 `currentMessages` 的 `computePreview()` / `conversationPreview()`（过滤系统/工具/非文本/检查点/外部通知并剥离常见 Markdown）；同步 6 处护栏点（实体、模型、`LightConversationEntity`、`ConversationEntityMapper`、`ConversationDAO` 全 9 条轻投影查询 + `updateMetadata` `COALESCE`、`AppDatabase` `SCHEMA_VERSION = 91`）。`DataSourceModule` 注册了 `Migration_90_91`。回填沿 `active_leaf_node_id` 最多读取 8 个节点，旧线性节点缺父指针时取创建序前驱，仅无激活叶子时按 `node_index DESC` 倒查。查询跳过超过 1 MiB 的正文，避免超出游标窗口。迁移会跳过损坏的 JSON，并修复孤立的代理字符。明确删除最后一条消息时清空预览和消息时间，轻量元信息更新则保留。`HomeConversationsTab` 按「正在回复 > 草稿 > 消息预览 > 助手名或群成员摘要」展示副标题。
  - **Batch 2B（宽屏 `≥840dp` 双栏与多活跃页签）**：引入 `androidx.compose.material3.adaptive:adaptive-navigation3:1.3.0`（同步 `material3AdaptiveNav3 = "1.3.0"`）；新增 `HomePane.kt`（`homePaneDirective()` / `isHomeTwoPane()` / `HomeDetailPlaceholder()`）；`RouteActivity` 接入 `rememberListDetailSceneStrategy(BackNavigationBehavior.PopLatest, directive)`、`AppNavHost` 绑定 `listPane` 与 IM `detailPane`；`Navigator.isChatDirectlyOverHome` 区分直连双栏与深层设置压栈聊天页；`HomePage` 仅直连双栏时高亮当前会话，`ChatTopBar` 新增 `showDrawerButton` 避免宽屏 IM 隐藏返回键时回落显示经典抽屉图标；`NavigationVisualWork` 升级为 `activeContentKeys: State<Set<Any>>` 并抽离纯函数 `resolveActiveNavEntries`，保证 `[Home, Chat]` 并排时左右两栏同时保持活跃。

## 2. 已确认决策

- **A1（群聊呈现）**：方案 A — 群聊并入 `HomeConversationsTab` 统一时间流；存在可见群聊时顶部显示「全部 / 私聊 / 群聊」筛选芯片；`NewChatAssistantSheet` 附带「新建群聊」入口唤起 `GroupChatSheet`。
- **A2（实施范围）**：仅实施阶段 1，不升 DB 版本、不引入宽屏双栏。
- **A3（空草稿占位清理）**：IM 模式只清理本次聊天页为草稿新建的私聊占位。离页等待索引写入结束并确认无生成任务，再在同一事务里核对行未改动、无原始消息节点、无新草稿。已有空会话和无法解析的消息都保留。

## 3. 模式状态机与路由契约

- 同步开关：`const val IM_MODE_PREFERENCE = "im_mode"`（`SharedPreferences`，默认 `false`），确保 `RouteActivity` 启动期同步决定 `startScreen`，无需等待异步 `SettingsStore`。
- 栈底即真相：
  - `Navigator.isImMode = backStack.firstOrNull() == Screen.Home`
  - `Navigator.currentChat = backStack.lastOrNull() as? Screen.Chat`
- 切换与跳转：
  - `navigateToChat(screen)`：经典模式走 `clearAndNavigate(screen)`；IM 模式保留 `backStack[0]`（不调用 `clear()`，保全 `Home` 的 `ViewModelStore` 与滚动位置），清理 `1..last` 后压入 `screen`。
  - `applyImMode(enabled)`：开启时在 `index = 0` 插入 `Screen.Home`；关闭时移除 `backStack[0]`，若新栈底非 `Screen.Chat` 则在 `index = 0` 补一个 `Screen.Chat(Uuid.random().toString())`。
  - `replaceDeletedConversationInBackStack(deletedId, fallback)`：经典模式保留替换逻辑；IM 模式直接移除匹配的 `Screen.Chat`（保留栈底 `Screen.Home`，若意外为空则补回 `Screen.Home`）。
- 路由增量：`Screen.Home`、`Screen.Profile`；`Screen.Chat` 新增向后兼容可空字段 `assistantId: String? = null`。
- 转场策略：经典模式 `Screen.Chat` 保留淡入淡出 metadata；IM 模式 `Screen.Chat` 使用默认横滑推入/弹出。

## 4. 六大差异点方案

1. **抽屉独有能力分工**：
   - 跨助手会话流：`HomeConversationsTab` 走 `ConversationDAO.getAllLightConversationsPaging(kind)`，固定 `WHERE hidden = 0 AND (:kind IS NULL OR conversation_kind = :kind) ORDER BY $CONVERSATION_ORDER_BY_TIME`，严守单点排序常量护栏，不混入单助手 `sort_order`。
   - 群聊：统一时间流 + 条件筛选芯片；长按支持置顶 / 群详情（`GroupChatSheet`） / 删除（`ChatService.deleteGroupConversation`）。
   - 工作区文件：IM 模式下 `ChatTopBar`「更多」菜单在绑定工作区且非群聊时显示「工作区文件」，点击弹出 `AppModalBottomSheet` 复用 `WorkspaceFilesPanel`（通过 `ChatDrawerVM` 可选 `workspaceIdOverride` 保证读取当前会话助手工作区）。
   - 抽屉头部/底部入口收敛至 `ProfilePage`（头像昵称编辑、`Greeting`、`BackupReminderCard`、历史/收藏/统计磁贴、媒体创作/AI 翻译/按开关显示的任务中心、设置）。助手管理从「助手」Tab 顶栏进入 `Screen.Assistant`。
2. **显式 `assistantId` 透传**：`Screen.Chat.assistantId` → `ChatPage` → `ChatVM` → `ChatService.initializeConversation(id, assistantId)` → `ConversationHistoryLoader`；仅在新建未落库会话时使用显式 `assistantId` 并同步全局当前助手，已存在会话忽略该参数，无效/已删 id 回退当前助手。
3. **草稿生命周期**：`ChatDraftStore` 维护 `draftPreviews: StateFlow<Map<Uuid, String>>` 与 `draftConversationIds` 原子发布；IM 首页会话行有草稿时展示 `[草稿]` + 单行预览；结合决策 A3 清理 0 消息空草稿占位行。
4. **消息预览与 DB `v90 → v91`**：阶段 1 先行解耦；阶段 2 落地可空 `preview` 列、`Migration_90_91` 树形分支感知回填、`COALESCE` 保原值与首页副标题优先级「正在回复…」>「[草稿] 首行预览（回退消息预览/摘要）」>「助手名: 消息预览（群聊直接显示预览）」>「助手名 / 群聊成员摘要」。
5. **宽屏双栏与多活跃页签**：阶段 2 恢复 `adaptive-navigation3`（`1.3.0`），以 `homePaneDirective()` 统一驱动 `ListDetailSceneStrategy` 与页面内双栏判定；通过 `isChatDirectlyOverHome` 保留深层设置聊天页的返回键，通过 `ChatTopBar.showDrawerButton` 防止隐藏返回键时误显抽屉图标，并升级 `NavigationVisualWork` 为多活跃 key。
6. **`AppSkin`、i18n 与审计红线**：新增 `ui/pages/home/*` 统一走 `App*` 皮肤封装、禁止 `RoundedCornerShape(...)` 与硬编码中文、控制单文件 ≤ 350 行；`CardGroup`/`ListItem` 的 `supportingContent` 多块内容统一包 `Column`。

## 5. 全仓 `Screen.Chat` 导航入口收口矩阵

| 类别 | 位置 | 行为 |
|---|---|---|
| A 类（主聊天切换） | `ChatUtil.kt` `navigateToChatPage` | 增 `assistantId: Uuid? = null`，底层切为 `navigator.navigateToChat(...)`，覆盖 `ChatDrawer` / `HistoryPage` / `FavoritePage` / `SearchPage` / `ShareHandlerPage` |
| A 类（主聊天切换） | `RouteActivity.kt` `EXTRA_CONVERSATION_ID` | IM 模式下仅在 `currentChat?.id != conversationId` 时走 `navigator.navigateToChat(chat)` |
| A 类（主聊天切换） | `ChatPage.kt` 新建群聊保存 | 改走 `navigateToChatPage(navController, chatId = id)` |
| A 类（主聊天切换） | `ChatPage.kt` `/new` 与顶栏新聊天 | 私聊透传 `assistantId = conversation.assistantId`；IM 群聊且助手数 ≥ 2 时打开 `NewChatAssistantSheet` |
| A 类（主聊天切换） | `ChatIdentitySwitcherSheet.kt` | 透传 `assistantId = selected.id` |
| A 类（主聊天切换） | `GroupChatsPage.kt` | 改走 `navigateToChatPage(navigator, it)` |
| A 类（原地替换） | `ChatPage.kt` `CompressionEvent.ForkReady` | 保留 `popUpTo(Screen.Chat(id), inclusive = true)`，双模式天然兼容 |
| B 类（深层查看） | `SettingFilesPage`、`ScheduledTaskDetailPage`、`ScheduledTaskRunsPage`、`FollowUpTaskActions`、`AgentRunDetailPage` | 保留压栈 `navController.navigate(Screen.Chat(...))`，IM 模式 `ChatTopBar` 显示返回按钮可退回原详情页 |
| C 类（删除回退） | `ChatPage.kt` 删除当前群聊 | IM 模式 `popBackStack()` 回首页，经典模式 `navigateToChatPage(navController)` |
| C 类（删除回退） | `NavContext.kt` `replaceDeletedConversationInBackStack` | IM 模式直接移除已删会话条目，不补空白 `Chat` |

## 6. 契约红线与验收清单

- 经典模式行为零回归，不新增任何 `app_skin_coverage_exceptions.json` / `ime_trap_exceptions.json` / `hardcoded_zh_exceptions.json` 豁免。
- `ConversationDAO` 新查询强制使用 `$CONVERSATION_ORDER_BY_TIME` 与 `hidden = 0`。
- IM 首页删除群聊走 `ChatService.deleteGroupConversation`，删除私聊走 `ChatService.deleteDirectConversation`。两者都在会话发送锁内停止生成、清空待发队列并删除记录。删除成功后从返回栈移除对应聊天页，双栏下保留首页。
- 验收门禁：
  - `:app:compileDebugKotlin`
  - 定向单测：`ConversationPreviewTest`、`Migration_90_91_Test`（仪器测试，真机 23076RA4BC 经同包隔离宿主实跑 `OK (1 test)`，0.534s；跨包 runner 在该机报 `Unable to find instrumentation info`）、`NavigationVisualWorkTest`、`NavigatorImModeTest`、`ConversationHistoryLoader*`、`ConversationHeadersTest`、`ChatDraftStore*`、`ConversationSchemaGuardsTest`、`SchemaVersionConsistencyTest`
  - `:app:generateDebugI18nBaseline`（零重复 string key）
  - `python -B scripts/audit_app_skin.py`
  - `python -B scripts/audit_ime_trap.py`
  - `python -B scripts/audit_hardcoded_zh.py`
  - `python -B scripts/audit_longfile.py`
  - `python -B scripts/audit_docs_status.py`
