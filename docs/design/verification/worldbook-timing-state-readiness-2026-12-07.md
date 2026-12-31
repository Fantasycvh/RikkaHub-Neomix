# 世界书 sticky / cooldown 实施准备核对

日期：2026-12-07。状态：**实施前准备快照**；本记录中的 v88、未接线等描述仅对应准备时点，后续实施状态以设计稿为准。依据：设计稿 docs/design/completed/design-worldbook-timing-state.md。

## 范围与基线

- 仅覆盖世界书条目 sticky / cooldown 持久化、计时与分支校正；不扩展设计稿明确排除的 SillyTavern 能力。
- 当前 Room 数据库为 v88；AppDatabase 的 schema 常量也是 88，导出 schema 位于 app/schemas/app.androidrik.rikkahub.data.db.AppDatabase/88.json。
- 当前时序是无状态消息扫描：RegexInjection 触发判定把 sticky 并入 scanDepth，并用最近提及实现 cooldown。
- PromptInjectionTransformer 统一收集条目、跑内容正则、按预算裁剪；实施时应只替换激活判定，不移动后置过滤顺序。
- 主请求入口可提供 conversationId、活动历史、生成消息；GenerationHandler 构建转换上下文并运行工具循环。
- PromptInspector 也运行同一转换链，是只读预览的接入点；预览传状态只能用于推演，不能提供写库回调。
- 现有覆盖包括 LorebookTimingTriggerTest；迁移后还要同步更新 schema、版本一致性及 v88→v89 的迁移验收。

## 实施前必须纳入计划的差异

1. 常驻条目的 delay 语义已对齐：D5 规定 constantActive 先受 delay 前置门槛约束，再免除关键词 / 次键匹配并绕过 sticky/cooldown（不写时序 effect）。当前实现先检查 delay，现有测试也验证常驻条目仍受 delay 限制；P0 引擎须保持这个判定顺序，并确保 constantActive 不建立或更新 effect。
2. “不备份 / 不同步”不会由独立表自动实现：全量备份快照整个 SQLite 数据库；增量 DB 对象流程默认纳入未排除表。DatabaseObjectProtocol 当前排除集不含新表。D3 要求需明确落实到全量快照与增量对象捕获/恢复路径，并测试恢复、跨设备合并后时序状态为空；仅添加 Entity / DAO 不满足要求。
3. 时钟来源必须早于发送窗口/压缩裁剪：实施核对后明确，全量生成基线是普通发送的完整活动历史，或历史重生成时目标之前的完整前缀（promptMessages）；不得把仍保留的下游未来消息计入历史重生成，也不得从发送窗口、压缩摘要或工具循环 live 列表推导。群聊消息占位符不得进入计时器。
4. 幂等与分支判定按整份状态处理：同一时钟重复转换不额外推进；历史缩短或旧前缀消息 id/role 哈希不同，清空全部 effects；仅在旧前缀之后分叉时保留。覆盖重新生成、正文编辑但 id 不变、节点/分支替换等边界。
5. 预览与主聊天隔离：预览即便读取会话快照也只能产生临时推演结果；群聊、子代理、标题/翻译等非主聊天调用保持可选参数为空，不读写本状态。检查所有转换链调用点，不能只在 ChatService 入口接线。

## 分阶段落地顺序

| 批次 | 变更 | 验收门槛 |
|---|---|---|
| P0 | data.ai.worldbook 纯 Kotlin 时序引擎、版本化状态模型、签名与时钟哈希、确定性单测；暂不接入调用链 | sticky/cooldown 所有边界、同长度幂等、过期后再触发、条目编辑失效、分支回滚/分叉用例通过；零 I/O |
| P1 | 新 Entity / DAO / Repository，Room v88→v89 与 schema 导出 | v88→v89 迁移、读写/无变化跳写、空 effects 删除、坏 JSON 与 DAO 故障 fail-open、会话删除清理、备份排除测试通过 |
| P2 | TransformerContext 经 transforms / GenerationHandler 接入 ChatService；连接主聊天 Repository 读写；预览只读快照 | 主聊天可持久化；完整活动历史建时钟；同轮工具循环冻结时钟；预览无写入；子代理/群聊不读写 |
| P3 | 在 PromptInjectionTransformer 替换旧 sticky/cooldown 近似 | sticky 直接保留、cooldown 直接抑制、首次关键词命中不被 cooldown 吞掉；零时序条目沿旧分支逐项保持；预算/排序/位置/内容正则顺序不变 |
| P4 | 全量回归、审计、文档与发布说明 | 世界书、预算、顺序、迁移、备份/同步测试通过；说明新行为及恢复/同步不保留计时器的限制 |

## 验收重点

- 表驱动覆盖 sticky/cooldown 为 0 或正数的组合，校验边界上的第 N / N+1 个时钟条目。
- 时钟只统计设计稿规定的 user / assistant 文本消息；使用角色与消息 id 序列生成 SHA-256 前缀校验。压缩摘要、system、tool 与临时占位内容不得计入。
- 条目签名覆盖设计稿列出的触发语义字段；编辑或停用后丢弃旧 effect；只持久化未过期的正时序 effect，状态超限或损坏按空状态处理。
- 时序决策只能决定“是否激活”。统一预算、排序、内容正则、注入位置保持现有先后次序；sticky 命中后即使被预算裁掉也不能重置激活点。
- 状态读取/写入错误 fail-open 并可观测；相同状态不重复 upsert；效果为空删除状态行。
- 全量备份、增量备份/同步和恢复均不带回时序 effect；此项需要独立的 DB 快照与对象协议测试，不能以外键级联测试替代。

## 实施启动检查表

- [ ] 先为纯函数引擎补测试，再实现 P0；该阶段不改 Transformer 行为。
- [ ] DB 版本、SCHEMA_VERSION、Room schema JSON 与自动迁移声明保持同步。
- [ ] Repository 写入使用当前会话键，序列化失败/超限有界处理；会话删除补显式清理测试，不仅依赖 SQLite 外键。
- [ ] 将只读预览和主聊天写入能力分开使用，不让 PromptInspector 获得持久化回调。
- [ ] 分别验证完整 DB 备份 BackupArchiveWriter 与增量对象协议 DatabaseObjectProtocol 的排除策略。
- [ ] 最后运行 :app:testDebugUnitTest、相关 instrumented migration/backup 测试，以及世界书预算/顺序回归；若环境无可用设备，明确记录未执行的设备验收。

## 本轮改动与后续

本轮更新了 D5 与语义表，并同步修正本准备核对记录；未改动应用代码或既有工作区改动。实施时保留 delay 前置判定，同时确保 constantActive 不写 sticky/cooldown effect；D3 的备份/同步排除仍需具体落实到全量快照与增量对象两条管线。
