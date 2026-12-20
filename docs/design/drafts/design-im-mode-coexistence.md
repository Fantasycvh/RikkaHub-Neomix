# IM 模式首页与现行模式共存设计方案（阶段 1）

> 状态：草稿（已确认决策，待阶段 1 实施与验收）
> 日期：2026-12-20
> 参考：上游 `3fd69c8423`（#2432，`feat(chat): 新增 IM 模式首页，会话不再按助手拆分`）

## 1. 目标、非目标与分期

### 目标
- 引入可免重启热切换的 **IM 模式首页**，与 Neomix 现行经典抽屉模式零破坏共存。
- 默认关闭（`im_mode = false`），存量用户零感知；经典模式下的 `ChatScalingDrawer` / `PermanentNavigationDrawer`、文件夹、手工排序（`sort_order`）、多选批量管理、抽屉工作区文件面板保持不变。

### 非目标（阶段 1）
- 不升级数据库版本（保持 DB v90，不新增 `preview` 列）。
- 不引入 `adaptive-navigation3` / 宽屏双栏 `ListDetailSceneStrategy`。
- 不改动经典模式任何现有行为，不做 `git commit` / `git push`。

### 两阶段拆分
- **阶段 1（本轮）**：导航底座与热切换、显式 `assistantId` 透传、`ChatDraftStore` 实时草稿首行预览、IM 0 消息空草稿占位清理、跨助手全量时间流（含群聊筛选与管理）、工作区文件 BottomSheet、个人页、`AppSkin` 对齐、三语 i18n、全量导航入口收口、单元测试与审计门禁。
- **阶段 2（后续可选）**：DB `v90 → v91` 增加 `preview` 列（迁移从 `message_node` 表倒序回填）、恢复 `adaptive-navigation3` 实现 `≥840dp` 双栏并排并升级 `NavigationVisualWork` 为多活跃 key。

## 2. 已确认决策

- **A1（群聊呈现）**：方案 A — 群聊并入 `HomeConversationsTab` 统一时间流；存在可见群聊时顶部显示「全部 / 私聊 / 群聊」筛选芯片；`NewChatAssistantSheet` 附带「新建群聊」入口唤起 `GroupChatSheet`。
- **A2（实施范围）**：仅实施阶段 1，不升 DB 版本、不引入宽屏双栏。
- **A3（空草稿占位清理）**：IM 模式下新建私聊会话曾触发 `ensureDraftConversation` 索引落库，但用户清空草稿且未发送任何消息即离开时，离页后二次校验 DB/草稿/生成状态并静默删除该 0 消息占位行。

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
4. **消息预览解耦**：阶段 1 副标题优先级为「正在回复…」>「[草稿] 首行预览」>「助手名 / 群聊成员摘要」；阶段 2 再单独做 DB `v90 → v91` `preview` 列。
5. **宽屏双栏延后**：阶段 1 不引入 `adaptive-navigation3`，阶段 2 恢复依赖并升级 `NavigationVisualWork`。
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
- 群聊删除必须走 `ChatService.deleteGroupConversation`，私聊删除加载完整实体后走 `ConversationRepository.deleteConversation`。
- 验收门禁：
  - `:app:compileDebugKotlin`
  - 定向单测：`NavigatorImModeTest`、`ConversationHistoryLoader*`、`ConversationHeadersTest`、`ChatDraftStore*`、`ConversationSchemaGuardsTest`、`SchemaVersionConsistencyTest`
  - `:app:generateDebugI18nBaseline`（零重复 string key）
  - `python scripts/audit_app_skin.py`
  - `python scripts/audit_ime_trap.py`
  - `python scripts/audit_hardcoded_zh.py`
  - `python scripts/audit_longfile.py`
  - `python scripts/audit_docs_status.py`
