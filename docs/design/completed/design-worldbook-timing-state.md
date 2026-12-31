# 世界书 sticky / cooldown 持久化与分支校正（仅时序语义）

日期：2026-12-07。状态：**P0–P4 已实施并完成本轮核心验收：4605 项 JVM 测试（0 失败、2 跳过），PJX110 同包隔离宿主 7 项迁移/备份测试全部通过**。范围：只补世界书 `sticky` / `cooldown` 的持久化与分支校正；不引入概率、分组、递归、预算百分比、AN/EM 原位等 ST 的其他能力。

---

## 参考项目与取证口径

本计划只做「行为对齐」，不复制参考项目代码。三个参考项目均为 AGPL-3.0 系；引用范围限于字段语义、状态模型、执行时机与边界条件。

| 项目 | 在本计划中的角色 | 取证位置（公开仓库相对路径） |
|---|---|---|
| SillyTavern | 语义上游：世界书条目字段、timed effects、预算/递归/分组等完整规则 | `public/scripts/world-info.js`（条目字段、激活、sticky/cooldown/delay、预算、递归） |
| Kelivo | 持久化 + 分支校正蓝本：effects + historyHash、按历史长度计算 elapsed | `lib/core/models/world_book.dart`、`lib/core/services/world_book_activation.dart`、`lib/features/home/services/message_builder_service.dart`、`lib/features/world_book/utils/world_book_import.dart` |
| 华灯（rikkahub-sillytavern-android） | Kotlin 先例：ST 时序语义、按用户轮推进、按轮冻结激活集合 | `me/rerere/rikkahub/data/ai/transformers/PromptInjectionTransformer.kt` |

借鉴结论：

- SillyTavern：`sticky` 表示触发后保持、`cooldown` 表示保持结束后冷却；首次命中不应被冷却吞掉。
- Kelivo：效果以「条目 → `activatedAt`（历史长度）」记录；每次按当前历史长度计算 `elapsed`；用历史前缀哈希做分支校正；效果持久化在会话侧。
- 华灯：真正维护剩余轮数，并按用户轮推进，避免工具循环消耗计时器；激活集合按轮冻结，稳定前缀。

脱敏口径：本文只保留公开项目名与仓库相对路径；不记录本机克隆位置、账号名、构建环境或任何本机绝对路径。

---

## 〇、拍板项

| 编号 | 决策 | 结论 |
|---|---|---|
| D1 | 持久化位置 | **独立表**，不给 `conversations` 加列。避免整行元信息保存与列表轻投影把新列写回 null（与 `frozen_anchors` / `export_display_overrides` 同一条教训） |
| D2 | 时钟身份 | **消息 id 序列哈希**。分支切换/节点替换会改变 id；正文编辑若保持 id，计时继续（历史长度未变） |
| D3 | 备份 / 导出 / 局域网同步 | **v1 不包含**计时状态；恢复或同步后计时器从零开始，作为已知边界记录 |
| D4 | sticky 边界 | 采用 Kelivo 口径：`elapsed <= sticky` 期间保持；`sticky` 为「触发轮之后继续保持的条数」 |
| D5 | 常驻条目 | `constantActive` 仅免除关键词 / 次键匹配，并跳过 `sticky` / `cooldown` 的保持与冷却（不写时序 effect）；`delay` 仍是激活前置门槛，历史不足时不注入 |
| D6 | 非主聊天路径 | 预览只读推演不落库；子代理 / 群聊 v1 不接持久化，按「无时序」处理，避免写错状态 |

---

## 一、实施前问题与迁移基线

本节保留实施前的问题背景，用于对照验收；并非实施后的行为说明。实施前为**无状态近似**，位于：

- `app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt`：`RegexInjection.isTriggered` 把 `sticky` 当作「扩大关键词扫描窗口」，把 `cooldown` 当作「最近 N 条消息提过关键词就静音」。
- `app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/PromptInjectionTransformer.kt`：`collectInjections` 每次请求重新计算，没有会话级状态。

由此产生的行为：

1. 关键词出现在当前用户消息时，`cooldown` 判定会把首次触发直接吞掉；`cooldown >= scanDepth + sticky` 时条目永远无法通过关键词触发。
2. `sticky` 不能表达「触发后保持」；关键词滑出窗口后条目立刻消失。
3. 压缩、工具消息、分支切换都会改变扫描上下文，导致条目在多轮之间闪烁。
4. ST 世界书导入后，`sticky/cooldown` 数值被保留，但语义被改写，且没有提示。

迁移前基线：

- `conversations` 表没有 extras 字段；数据库版本 88（`app/src/main/java/app/androidrik/rikkahub/data/db/AppDatabase.kt`）。
- `GenerationHandler` 的请求处理链通过 `transforms(...)` 构造 `TransformerContext`（`app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/Transformer.kt`），当前没有会话 id 与历史时钟。
- `ChatService` 在发起生成前持有 `conversation`、`generationMessages`（全量基线）与 `conversationId`（`app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt`），具备构建时钟与读写状态的条件。

---

## 二、语义定义

| 项 | 规则 |
|---|---|
| 时钟 | 全量激活路径上的 user / assistant 文本消息，按顺序计数。排除 system、tool、压缩摘要、流式临时消息 |
| 时钟快照 | 在每次发送开始时取一次，工具循环的中间步骤不改变时钟 |
| 首次触发 | 关键词命中（含次键 / 整词 / 正则）即触发，**不再被 cooldown 吞掉** |
| sticky | 在时钟计数 `C` 触发后，`elapsed = 当前计数 - C`；`elapsed <= sticky` 期间持续注入，**不再看关键词** |
| cooldown | `sticky < elapsed <= sticky + cooldown` 期间不注入；超过后条目可重新触发 |
| delay | 只约束首次触发（历史条数不足时跳过）；sticky 保持期内不检查 |
| 常驻条目 | 免除关键词 / 次键匹配；跳过 `sticky` / `cooldown`；仍受 `delay` 约束 |
| 两者为 0 | 不写状态，走现有无状态路径，行为零变化 |
| 条目编辑 | 条目签名变化视为新条目，丢弃旧 effect |
| 条目禁用 / 删除 | 丢弃 effect |
| 预算 | 时序只决定「是否激活」；预算、排序、位置仍是后置过滤器。sticky 激活但被预算裁掉，不重置 effect |

### 边界示例

设一次「用户消息 + 助手回复」为 2 个时钟条目，条目在 `u1` 时触发（`C = 1`）：

| sticky | cooldown | 行为 |
|---|---|---|
| 0 | 0 | 只按关键词触发，不写状态 |
| 2 | 0 | `u1/a1/u2` 期间保持；`u3` 起需要重新命中 |
| 0 | 2 | 触发轮注入；`a1/u2` 冷却；`u3` 起可重新触发 |
| 2 | 2 | `u1/a1/u2` 保持；`a2/u3` 冷却；`u4` 起可重新触发 |

---

## 三、状态模型

```text
WorldBookTimingState(
  version = 1,
  messageCount = 当前时钟长度,
  historyHash = 该长度下历史前缀的哈希,
  effects = { "bookId:entryId" -> Effect(signature, activatedAt) }
)
```

- `entryKey`：世界书 id + 条目 id；角色卡内嵌条目使用稳定条目 id 与助手 id 组合，避免不同来源同 id 冲突。
- `signature`：条目触发相关字段的哈希（`sticky/cooldown/delay/findRegex/keywords/secondaryKeys/useRegex/caseSensitive/matchWholeWords/constantActive/content`），任何语义编辑都会让旧 effect 失效。
- 只保留 `sticky/cooldown > 0` 且尚未过期的 effect；effects 为空时删除状态行，避免无意义写入。
- 状态大小有上限（例如 256 KB）；超限或 JSON 损坏时按空状态处理，不阻断生成。

---

## 四、持久化

独立表，DB v88 → v89：

```sql
CREATE TABLE conversation_world_book_state (
  conversation_id TEXT NOT NULL PRIMARY KEY,
  state_json TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  FOREIGN KEY(conversation_id) REFERENCES conversationentity(id) ON DELETE CASCADE
)
```

落地文件：

- 新 Entity：`ConversationWorldBookStateEntity`（加入 `AppDatabase` 的 `entities`）。
- 新 DAO：按 `conversation_id` 读取、upsert、删除。
- `AppDatabase`：`version = 89`，`AutoMigration(from = 88, to = 89)`，同步 `SCHEMA_VERSION`。
- 新 Repository：封装「读取 → 反序列化 → 失败回空」「写入 → 仅在变化时 upsert」「effects 为空 → 删除」。
- 会话删除依赖外键级联；同时补一条显式删除测试，防止外键未启用时留下孤儿行。

写入纪律：

- 生成前读取；时序计算后回写。
- 同一时钟长度重复计算是幂等的，不额外推进；状态未变化时跳过写入。
- 写库失败 fail-open：记录日志，本轮按计算值继续，不阻断生成。
- v1 不进入备份、导出、局域网同步；恢复/同步后计时器从零开始。

---

## 五、分支校正

哈希输入：按时钟顺序拼接 `role + ":" + messageId`，做 SHA-256。

| 场景 | 判定 |
|---|---|
| 当前时钟长度 < 旧 `messageCount` | 整体丢弃 effects（删除 / 回退） |
| 当前历史前 `messageCount` 条哈希 ≠ 旧 `historyHash` | 整体丢弃 effects（激活点之前分叉） |
| 前缀一致 | 保留 effects，按 `elapsed` 继续计时 |
| 激活点之后分叉 | 前缀一致，effects 继续有效（与 Kelivo 一致：激活发生在共同历史里） |
| 重生成同一用户轮 | 长度与前缀不变，计算幂等，不额外推进 |
| 压缩 | 时钟取压缩前全量基线，摘要不进入时钟，压缩不影响计时 |
| 工具循环 | 时钟使用发送起点的快照，工具步骤不推进计时 |

---

## 六、接入点

1. **纯函数引擎**：新增 `WorldBookTiming`（包 `data.ai.worldbook`，P0 创建），只做 `effect + clock + count → 决策 + 新状态`，不碰 I/O；配套表驱动单测。
2. **状态传递**：`TransformerContext`、`transforms(...)` 与 `GenerationHandler` 增加可选的 `worldBookTimingSession`，默认 null。冻结时钟、可变 effect 和持久化回调封装在 `WorldBookTimingSession` 内，由 `ConversationSession` 持有，跨工具审批复用；`beginNewTurn` 在新发送、重生成、手动续写时清空。会话 id 仍由 ChatService 闭包捕获，不传给纯函数引擎。审批恢复若已无内存 session，优先使用通过消息哈希校验的持久化冻结前缀；无有效前缀则截到最近用户消息，排除本轮未完成的助手/工具尾部。未持久化时钟的手动续写在进程重建后无法精确还原续写前的助手尾部，恢复精度受此限制。
3. **ChatService**：在 `generationMessages` 生成后、调用生成链前：
   - 用全量生成基线构建时钟（不是发送窗口）；历史重生成取目标之前的完整历史前缀，不包含保留在会话中的下游未来消息；
   - 从 Repository 读取状态；
   - 传入生成链；
   - 回调在 AppScope 上按会话 FIFO 写回新状态，保留取消语义、日志降级；下一次发送或预览在读取前等待已排队的写入。
4. **PromptInjectionTransformer**：
   - 先计算 timing 决策；
   - `STICKY` 直接注入，跳过关键词扫描；
   - `COOLDOWN` 直接跳过；
   - 其余走现有 `isTriggered`；
   - 删除当前 `scanDepth + sticky` 扩窗与「最近提及就静音」逻辑；`delay` 保留。
5. **只读路径**：预览读取现有状态做只读推演，不写库；子代理 / 群聊 v1 按「无时序」处理。

---

## 七、明确不做

- 概率 `probability` / `useProbability`；
- 分组 `group` / `groupWeight` / `groupOverride` / `useGroupScoring`；
- 递归 `excludeRecursion` / `preventRecursion` / `delayUntilRecursion` / `maxRecursionSteps`；
- `minActivations`、`ignoreBudget`、预算百分比；
- AN/EM/outlet 原位；
- 世界书导入策略调整（继续保留字段、近似行为）；
- 世界书编辑器改版。

---

## 八、迁移与兼容

- 无历史计时状态需要迁移；升级后首次发送从空状态开始。
- 行为变化只发生在 `sticky/cooldown > 0` 的条目：cooldown 条目不再「永不触发」，sticky 条目开始真正保持。发布说明需明确。
- ST 世界书导入字段不变；导入后的时序行为与 ST 对齐。
- 现有世界书单测、顺序断言、预算测试必须全部保持通过。

---

## 九、测试清单

- 首次触发 + cooldown 不吞首次命中；
- `sticky` 保持期内关键词消失仍注入；
- sticky 到期后进入 cooldown，冷却结束可重新触发；
- `sticky=0/cooldown=0`、`sticky>0/cooldown=0`、`sticky=0/cooldown>0` 边界表；
- elapsed 边界（第 N 条、第 N+1 条）；
- 条目编辑 / 禁用 / 删除后 effect 失效；
- 时钟追加、分支切换（激活前 / 激活后分叉）、消息删除、重生成幂等；
- 工具循环多次调用 transformer 不推进计时；
- 压缩前后时钟不变；
- 状态 JSON 损坏、DAO 写失败时 fail-open；
- 数据库迁移、删除会话级联清理、预览不写库；
- 预览 / 子代理路径不产生状态行。

---

## 十、实施阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| P0 | 纯函数引擎 + 状态模型 + 表驱动单测 | 不接线，现有行为零变化 |
| P1 | 新表 / Entity / DAO / 迁移 / Repository | 迁移测试、读写与级联删除测试通过 |
| P2 | `TransformerContext` → `GenerationHandler` → `ChatService` 打通读写 | 主聊天路径状态可持久化；预览只读 |
| P3 | 替换旧 sticky / cooldown 逻辑，删除无状态近似 | 时序边界测试与集成测试通过 |
| P4 | 回归、文档、发布说明 | 世界书相关测试与审计全部通过 |

---

## 十一、红线

- `sticky=cooldown=0` 时行为与现在逐字节一致。
- 预览、子代理、导入、备份路径绝不写状态。
- 同一历史长度重复计算不得推进计时器。
- 时钟必须用全量基线，禁止用发送窗口或压缩摘要。
- 分支前缀不匹配必须整体丢弃 effects，不能单条猜测。
- 状态损坏、写库失败不得阻断生成。
- 时序只决定是否激活，不得改变预算、位置、排序与内容正则的既有顺序。
