# 会话级权限三档（plan / guarded / full）设计稿

> 来源：MineChat 二轮交互 #6（[design-minechat-round2-adoption.md](../drafts/design-minechat-round2-adoption.md) §九.6，2026-11-29 拍板）。
> 状态：**已实施并验收（2026-12-31 自 `drafts/` 归档）**——初稿 2026-11-30；后在第五轮 Phase 1 统一控制内核落地（`2e70d947fc`，
> `SessionControl.kt` / `SessionPermissionPolicy.kt` / `ChatSessionControlSection.kt`），加固提交 `52e33863e1`、`0f7c8fda39`、`8558d486dd`；
> 第五轮 Phase 5 三语齐平与真机验收（`057293e343`，含 `Round5SessionControlDeviceTest`）见
> [验收报告](../verification/ui-round5-yuihub-minechat-synthesis-2026-12-25.md)。边界注记：群聊默认维持 `GUARDED`，群级档位覆写与工具白名单级 override 属后续扩展（与 §1.4 / 非目标一致）。

## 1. 背景与问题

现行审批是**工具级**的：每个工具带 `needsApproval` 闭包（行为由助手开关/入参分档，
`ApprovalBaselines` 表只描述不判定）。用户无法用一个开关表达「这个会话整体多大胆」：

- 想让 AI 放手干（连续工具链不再逐个点批准），只能逐工具开白名单；
- 想让 AI 只读调研（如「先看代码别改」），没有整会话的只读约束；
- 二期自动化事件触发（§十挂账）需要**低档位作为默认敢开的前提**——无人值守的 run
  必须有一个比「每工具审批」更强的整会话闸。

MineChat 的三档（plan 文件只读 / guarded 常规 / full 全放行）是竞品已验证的形态，
本稿按本仓管线落地，语义不照抄其文案。

## 2. 目标 / 非目标

**目标**
1. 会话级三档：`PLAN`（只读调研）/ `GUARDED`（现状）/ `FULL`（动态审批全放行）；
2. 降档 = **终止在跑操作**（状态清理，非仅 UI 切换）；
3. 空会话锁定（首条消息发送前不可改档）；
4. 升档一次风险确认，告知里写明「降档可随时收回」（降低升档心理负担）；
5. 无头 run（定时任务/自动化）尊重档位，作为事件触发的安全前提。

**非目标**
- 不改工具级审批闭包本体与 `ApprovalBaselines` 描述表（单行保持单一真源）；
- 不做档位模板/预设绑定（二期再议）；
- 不做文件级/工具白名单级 override（guarded 档复用现有助手开关即可）。

## 3. 三档语义

| 档位 | 语义 | 写类工具 | 动态审批 |
|------|------|----------|----------|
| `PLAN` | **文件只读调研**。写/执行类工具**不注册**（模型看不见，而非调用后拒绝）；system prompt 附加一段只读说明，引导模型产出「建议 + 证据」而非直接动手 | 不注册（见 §5 清单） | 无需——没有可写的 |
| `GUARDED` | **现状**。`ApprovalBaselines` 所描述的现行行为，一个字不改 | 注册，按各工具 `needsApproval` | 按现行闭包 |
| `FULL` | **全放行**。动态审批闭包在组装点被短路（`requiresApproval` 恒 false），工具连续执行不问 | 注册且直接执行 | 全部放行 |

三档共享的**不变层**：工作区边界守卫（writable roots / 二进制拒绝）、写冲突检测
（expectedMtimeMs）、工具超时、轮预算、子代理上限——这些是**守卫不是审批**，
FULL 档照常生效。MCP/PROVIDER 类工具在 FULL 档是否放行见 §10 开放问题 1。

## 4. 数据模型

会话级新列（对齐 `goal` / `custom_system_prompt` 的既有模式）：

- `ConversationEntity`：`@ColumnInfo("permission_mode", defaultValue = "guarded") val permissionMode: String = "guarded"`
  （NOT NULL + DEFAULT ⇒ AutoMigration 无需 spec，DB **85→86**）；
- `Conversation` 模型加 `permissionMode: SessionPermissionMode = GUARDED`；
- **逐列存储坑**（memory: conversation-column-storage-pitfall）：`conversationToConversationEntity`
  单一映射点 + `ConversationDAO.updateMetadata` SQL + model↔entity 双向 + mapper 测试，六处同步；
- `ConversationDAO.updatePermissionMode(id, mode)` 单列 UPDATE（`updateGoal` 同款）；
- 解析：未知串一律回退 `GUARDED`（防御手工改库/回滚降级）。

枚举（`data/model/Conversation.kt` 旁）：

```kotlin
enum class SessionPermissionMode { PLAN, GUARDED, FULL }
```

## 5. PLAN 档的工具过滤清单

过滤发生在 `ChatToolFactory.createTools`（`ChatService.kt:1798` 的组装点），按**工具名穷举**：

```kotlin
/** PLAN 档不注册的写/执行类工具；新增写类工具不进清单 ⇒ 守卫测试编译不过 */
internal val planModeExcludedTools = setOf(
    "workspace_write_file", "workspace_edit_file", "workspace_shell",
    "workspace_run_background", "workspace_kill_task", "workspace_present_file",
    // memory 写 action 走同一工具名（memory_tool），不能按名排除 → 见下「闭包级排除」
)
```

`memory_tool` 是单工具多 action（read/search/edit/create…），按名排除会连读一起禁掉。
PLAN 档对它的处理：**闭包级排除**——组装点给 `needsApproval` 之外再给工厂一个
`planMode: Boolean`，工厂内把 memory 工具的写 action 闭包替换为「策略拒绝」
（复用 `ToolApprovalState.Denied` 文本契约：「PLAN 档只读，写 action 不可用」），
读/search action 不受影响。

同款检查：`phone_use`（screen_time 之外的真机操作类）在 PLAN 档不注册；
`chart_display` / `todo_write` 属产出展示类非文件写入，**注册**（todo 是会话内数据）。

**守卫测试**：单测断言 `planModeExcludedTools` 与 `WorkspaceToolDefaultApprovals`
键集的交集关系——新增写类工具（如未来 `workspace_move_file`）若出现在默认审批表
却不在 PLAN 排除清单，测试失败。

## 6. FULL 档的短路点

不改 `markPendingApprovals`（`GenerationHandler.kt:283`）本体。短路在**组装点**：

```kotlin
// ChatToolFactory.createTools 增参 mode: SessionPermissionMode = GUARDED
// FULL：把每个工具的 needsApproval 闭包包一层 mode 短路（Tool 是 data class，copy 替换）
val tools = if (mode == SessionPermissionMode.FULL) {
    assembled.map { it.copy(needsApproval = { false }) }
} else assembled
```

效果链：`requiresApproval(tool)` → false ⇒ `markPendingApprovals` 的 `Auto` 不再转
`Pending` ⇒ 连续执行不问。诊断行（`approvalDiagnostic`）天然可见 `requiresApproval=false`，
无需新增诊断。`PROVIDER`（MCP 自带闭包）是否同样短路见 §10 开放问题 1。

## 7. 降档 = 终止在跑操作

`ChatService.setPermissionMode(conversationId, mode)`：

1. 写 DB（`updatePermissionMode`）+ 更新内存 conversation 副本；
2. **降档时**（FULL→GUARDED/PLAN、GUARDED→PLAN）：若该会话有在跑生成 job，走既有
   `stopGeneration`（半截回复落为可编辑候选、工具循环随协程取消、已产出结果按
   `onMessagesCommitted` 旁路保留——与插队打断同一语义，不新造终止路径）；
   在跑的 background task（`workspace_run_background`）**不自动杀**（任务独立于轮次，
   已在跑的进程属于上一轮 scope；PLAN 档之后不再能**新起**任务）；
3. 升档：不动在跑轮次（新档位下一轮生效）；
4. `session.goalRun` 与档位正交，不受影响。

排队消息（message queue）保留不撤（§10 开放问题 3 讨论是否连带撤队）。

## 8. UI

- **入口**：`ChatTopBar` 常驻档位 chip（GUARDED 中性色 / PLAN 蓝系 / FULL 橙警示系），
  点击开三档单选 sheet（`ModalBottomSheet + CardGroup`，AGENTS.md 规则 2 同款）；
- **空会话锁定**：会话无任何消息时 chip 禁用 + supporting 提示「发送首条消息后可调整」
  （拍板原文语义：首条消息发送前不可改档——防止「先设 FULL 再发首条」的无感知全放行）；
- **升档风险确认**：升档弹 AlertDialog 一次确认，文案含「降档可随时收回，收回时会
  终止在跑的操作」；降档不确认（收紧是安全方向）；
- 档位持久化即时生效（写库），跨重启保留。

## 9. 实施批次（评审通过后）

| 批 | 内容 | 量 |
|----|------|----|
| P1 | 枚举 + DB 86（六处同步）+ DAO 单列 UPDATE + 单列守卫测试 | 小 |
| P2 | createTools 接线（PLAN 过滤清单 + FULL 短路 + memory 闭包级排除）+ 守卫测试 + ChatService.setPermissionMode（降档终止） | 中 |
| P3 | UI（顶栏 chip + 三档 sheet + 空会话锁定 + 升档确认）×3 locale 文案 | 中 |
| P4 | 无头 run 配套：ScheduledTaskRunner 透传会话档位（`autoDenyApproval` 只拦「需要审批」者，FULL 下自然全跑、PLAN 下写类不注册——自动化语义自动成立）；子代理工具组装点核对同一 mode 透传 | 小 |

单测清单：PLAN 过滤清单守卫、FULL 短路后 `markPendingApprovals` 行为、未知档位串
回退 GUARDED、降档终止走 stopGeneration、空会话锁定判据。
真机验证清单（§拍板对应）：三档切换各一轮带工具对话、降档打断在跑工具循环、
空会话锁定、升档确认弹窗、定时任务在 PLAN/GUARDED/FULL 各跑一条。

## 10. 开放问题（评审点）

1. **FULL 档是否放行 MCP/PROVIDER 闭包**？拍板倾向「全放行」，但 MCP 工具语义是
   外部系统，实施前需确认（建议：FULL 也放行，与「全放行」字面一致；风险由 §3 不变层守卫兜）。
2. **PLAN 档是否允许 memory 写 action**？本稿建议禁止（与只读一致，§5 闭包级排除）；
   若评审认为记忆是「用户资产非文件系统」，可放行 create 但禁 delete/drop。
3. **降档是否连带撤掉排队消息**？本稿建议不撤（队列是用户明确提交的输入）。
4. 档位 chip **常驻顶栏** vs **只在偏差档（PLAN/FULL）显示**？本稿建议常驻
   （GUARDED 中性小 chip），降低「当前处于什么档位」的歧义。
