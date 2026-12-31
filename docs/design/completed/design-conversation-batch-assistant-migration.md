# 会话批量迁移到指定助手（设计稿）

> 状态（2026-11-22 定稿，2026-12-05 按提交回填）：**已实现** `19317bcd74`——`ChatService.moveConversationsToAssistant` + `FolderFollowResolver`（同名归并/无同名克隆），抽屉多选入口 `ChatDrawer.kt` 落地；两条核心语义（文件夹跟随、单会话入口统一为同一语义）按稿实施。
> 来源：单会话「移动到助手」已存在但只能逐条操作；本稿补多选批量入口，并把文件夹处理语义一并定死。

## 1. 这份稿子要解决什么

抽屉多选和单会话入口共用迁移逻辑。文件夹隶属助手，跨助手保留源 folderId 会使会话在目标助手的抽屉中不可见。迁移时根据源文件夹名称解析目标归属，并同步已加载会话与数据库。

## 2. 语义定案（勿回退）

**D1 文件夹跟随：同名归并，无同名则克隆。**
- 会话带 folderId 且 `getFolderById` 命中时：在**目标助手**的文件夹里找**同名**文件夹——
  命中 → 会话 folderId 指向该文件夹 id（归并）；未命中 → 在目标助手下克隆同名文件夹
  （`createFolder(target, name)`，sortIndex 追加到末尾，不复制源排序），会话指向克隆体。
- **原文件夹永远不动**（哪怕迁空了也不删除、不改名）。
- 多个会话来自同一个源文件夹 → 克隆/归并只做一次，映射复用；多个源文件夹同名 → 归并到同一个目标文件夹（同名即同义，可接受）。

**D2 单会话入口统一为同一语义。**
`moveConversationToAssistant` 委托批量操作处理单个 ID，沿用相同的文件夹跟随逻辑。

**D3 已属于目标助手的会话整条跳过**（assistantId 与 folder 都不动），计入「跳过数」用于 toast。

**D4 冻结锚点照旧清空**（frozenAnchors / frozenFileAnchors，跨助手串味防回归，沿用现状）。

**D5 usage 统计不回填**：历史 usage 按写入时的 assistantId 归属，迁移不改历史口径。

**D6 逐条走 `ChatSessionStore.updateMetadata`，保留字段级写入。**
每条会话都从当前内存态或未加载时的库记录出发。各项依次写入，出现异常后不处理余下项，已完成项保留。

**D7 workspaceCwd / upstreamConfig / 其他会话级配置一律不动**：它们是会话属性，不是助手属性。

## 3. 数据层落点

2026-12-16 P15 将归档逻辑移入 [ConversationOrganizer](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationOrganizer.kt)。
[ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 保留原入口，批量操作返回 `AssistantMoveResult(moved, skipped)`。

1. 精确匹配目标助手 ID。目标不存在时全跳过。对每批新建一个 [FolderFollowResolver](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationAssistantMove.kt)。
2. 逐条读取，跳过缺失、群聊和已归属目标助手的会话。保留原文件夹 ID 供稍后解析。
3. 通过会话元数据入口切换助手并清空两种内存锚点。数据库的 `ConversationDAO.updateAssistantId` 同时清空文件夹和文件锚点，再单列清空普通锚点。
4. 按需查询目标助手的同名文件夹。每批按源 ID 与名称缓存，源文件夹已删除时回落到未归档。先同步已加载会话，再写入目标文件夹 ID。

## 4. UI 落点

- 多选操作条（ChatDrawer.kt:554-595）：在「删除所选」左侧加「移动」TextButton（非 error 色），
  与删除共享 `enabled = selectedIds.isNotEmpty()`。
- 复用现有「移动到助手」ModalBottomSheet（ChatDrawer.kt:1025）：触发态从单会话
  `conversationToMove: Conversation?` 扩展为「单条或多条」；助手列表项的 `isCurrentAssistant`
  高亮语义改为「选中会话已全部属于该助手」；**不置灰**——点下去由 service 按 D3 跳过，
  toast 明确反馈「所选会话已属于该助手」，比无反馈的禁点更清楚。
- 确认弹窗：不加。迁移不丢数据且语义可逆（再迁回来即可），保持操作轻量；Sheet 内文案列出
  「n 条会话 → 目标助手名」。
- 结果 toast：moved=0 且 skipped>0 → 「所选会话已属于该助手」；否则「已迁移 n 条」（skip>0 时追加）。
- 迁移后 `conversations.refresh()`（与删除链路一致）；若当前打开的会话在迁移名单里，
  沿用 ChatVM.kt:724 的 `settingsStore.updateAssistant(target)` 联动切换当前助手。

## 5. 字符串

新增键（en/zh/zh-rTW，走 locale-tui）：`conversation_multi_select_move_selected`、
`conversation_move_sheet_batch_title(n)`、`conversation_move_result_moved(n)`、
`conversation_move_result_skipped(n)`、`conversation_move_result_noop`、
`conversation_move_result_all_same`。

## 6. 测试

- Folder 解析映射（纯逻辑抽函数便于单测）：同名归并 / 无同名克隆 / 源文件夹已删 / folderId 为空 /
  多源同名归并到同一目标。
- ChatService：skip 判定（D3）；目标助手不存在全跳过；冻结锚点清空；返回计数正确。
- `ConversationSessionMetadataTest`：单会话迁移语义从「folderId = null」更新为「文件夹跟随」。

## 7. 不做

- 不做跨助手文件夹批量整体搬迁（把整个文件夹及其全部会话一起迁）——本稿只动被选中的会话。
- 不做目标侧同名文件夹的模糊匹配（仅精确同名）。
- 不做 usage 回填（D5）。
