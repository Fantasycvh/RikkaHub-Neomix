# 修复、重构提交与下一轮整合候选

2027-01-01 · 提交历史审查报告 · master `198159372bc4b84f35872630a32843727d946eb0` · [734 条分类明细](commit-refactor-audit-2027-01-01.csv)

**建议先做两件事：把五个供应商入口的流式结束行为放进同一套测试；把聊天的立即发送和权限降档放进同一套任务交接测试。** 前者有反复跨协议修改的成本，后者有明确的顺序约束。先验证共同规则，再判断是否需要抽代码。不要因聊天服务改动多就再拆一轮。

## 1. 统计范围和变化

本地是浅克隆。只统计当前提交可达的 2026-06-15 至 2027-01-01 历史，不把上游、标签、实验分支的独立历史混进来。2,910 条记录去掉 7 条合并，余 2,903 条。每条提交只计一次，含已回退的历史工作，不等同于缺陷数或仍在运行的功能数。

| 窗口（提交者日期，含首尾） | 非合并 | feat | fix | fix 占比 | refactor | refactor 占比 | perf | test | docs | 其余 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 全期 | 2903 | 822 | 612 | 21.1% | 122 | 4.2% | 59 | 87 | 862 | 339 |
| 前 30 天 · 11-03 至 12-02 | 508 | 214 | 86 | 16.9% | 27 | 5.3% | 26 | 16 | 102 | 37 |
| 近 30 天 · 12-03 至 01-01 | 673 | 191 | 220 | 32.7% | 53 | 7.9% | 21 | 48 | 114 | 26 |

近 30 天修复从 86 增至 220，占比从 16.9% 升至 32.7%；功能提交从 214 降到 191。变化不只是总提交量增长。分批提交、集中审查、上游吸收都可能抬高修复数，不能据此判断缺陷率或重构成败。

### 修复按主要问题分类

| 主类 | 全期 | 占该类型 | 前 30 天 | 近 30 天 | 近 30 天占比 |
| --- | --- | --- | --- | --- | --- |
| 界面布局、交互与输入 | 123 | 20.1% | 30 | 36 | 16.4% |
| 协议、序列化与格式兼容 | 91 | 14.9% | 11 | 25 | 11.4% |
| 内容解析、渲染与导出保真 | 88 | 14.4% | 5 | 40 | 18.2% |
| 业务规则、配置与功能接线 | 81 | 13.2% | 10 | 22 | 10.0% |
| 持久化、并发与状态一致性 | 77 | 12.6% | 13 | 33 | 15.0% |
| 生命周期、取消、失败恢复与崩溃 | 68 | 11.1% | 9 | 23 | 10.5% |
| 权限、隐私与隔离 | 27 | 4.4% | 2 | 20 | 9.1% |
| 构建、依赖与工程检查 | 25 | 4.1% | 4 | 8 | 3.6% |
| 性能、容量与资源上限 | 24 | 3.9% | 2 | 12 | 5.5% |
| 跨领域打包修复 | 8 | 1.3% | 0 | 1 | 0.5% |

全期界面类最多，但其近期占比从 30/86（34.9%）降至 36/220（16.4%）。近 30 天内容保真从 5 增至 40，权限隔离从 2 增至 20。内容类也含历史实现：全期该类有 22 条标题含 TikZ，原生编译链已在 `a7fa2ca6f7` 移除，不应按旧故障量恢复旧管线。

### 重构按主要动作分类

| 主类 | 全期 | 占该类型 | 前 30 天 | 近 30 天 | 近 30 天占比 |
| --- | --- | --- | --- | --- | --- |
| 拆文件、抽职责与委托 | 62 | 50.8% | 15 | 44 | 83.0% |
| 删除旧链路、功能或冗余项 | 21 | 17.2% | 2 | 1 | 1.9% |
| 共享实现、统一契约或入口 | 16 | 13.1% | 3 | 3 | 5.7% |
| 依赖注入、分层与归属调整 | 9 | 7.4% | 6 | 3 | 5.7% |
| 交互或行为调整 | 8 | 6.6% | 0 | 1 | 1.9% |
| 实现迁移与替换 | 6 | 4.9% | 1 | 1 | 1.9% |

近 30 天的 53 条重构中，44 条以拆分为主，3 条以共享实现或统一契约为主。`refactor` 也被用于功能删除和行为变化，不能把全部 122 条视作无行为变化的纯重构。

## 2. 哪些文件反复一起改

以下是针对候选问题选取的固定文件组，不是整模块统计。括号为其中同时修改组内至少两个文件的提交数。组内去重，组间可重叠；例如一条修复改了五个适配器仍只算一次。

| 文件组 | 全期 feat | 全期 fix（共改） | 全期 refactor | 近 30 天 fix（共改） |
| --- | --- | --- | --- | --- |
| 供应商协议 | 35 | 51（20） | 2 | 13（6） |
| 聊天服务与状态 | 143 | 58（16） | 45 | 26（8） |
| Android 可读导出 | 17 | 13（4） | 2 | 12（4） |
| 备份快照与恢复 | 29 | 22（6） | 2 | 11（6） |
| 聊天列表与视口 | 41 | 20（4） | 2 | 6（1） |

- 供应商协议：[ChatCompletionsAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt)、[ResponseAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ResponseAPI.kt)、[ClaudeProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/ClaudeProvider.kt)、[GoogleProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt)、[InteractionsAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/google/InteractionsAPI.kt)。
- 聊天服务与状态：[ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt)、[ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt)、[ChatVM](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt)。
- Android 可读导出：[ExportMarkdown](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportMarkdown.kt)、[ExportHtml](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt)、[ExportImage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt)。
- 备份快照与恢复：[BackupArchiveEngine](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveEngine.kt)、[BackupArchiveWriter](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveWriter.kt)、[BackupArchiveRestorer](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveRestorer.kt)、[BackupDatabaseValidation](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupDatabaseValidation.kt)、[IncrementalBackupService](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/repo/IncrementalBackupService.kt)。
- 聊天列表与视口：[ChatListScrollController](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatListScrollController.kt)、[AnchorReplyStartEffect](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/AnchorReplyStartEffect.kt)、[ConversationScrollAnchor](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ConversationScrollAnchor.kt)、[ChatList](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt)。

### 单文件热点（选列）

| 文件 | feat | fix | refactor | 近 30 天 fix | 近 30 天 refactor |
| --- | --- | --- | --- | --- | --- |
| [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) | 131 | 52 | 43 | 21 | 36 |
| [GenerationHandler](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt) | 93 | 31 | 6 | 10 | 2 |
| [ChatCompletionsAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt) | 19 | 30 | 1 | 7 | 0 |
| [ChatPage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) | 84 | 27 | 6 | 15 | 1 |
| [ResponseAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ResponseAPI.kt) | 24 | 26 | 1 | 6 | 0 |
| [ConversationRepository](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt) | 42 | 21 | 1 | 7 | 0 |
| [ChatList](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt) | 40 | 20 | 2 | 6 | 1 |
| [BackupArchiveEngine](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveEngine.kt) | 19 | 17 | 2 | 6 | 0 |
| [GoogleProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt) | 24 | 17 | 1 | 7 | 0 |
| [ChatMessage](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessage.kt) | 57 | 16 | 2 | 7 | 0 |
| [PreferencesStore](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt) | 96 | 15 | 7 | 3 | 1 |
| [ClaudeProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/ClaudeProvider.kt) | 18 | 14 | 1 | 5 | 0 |
| [ChatVM](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt) | 63 | 14 | 2 | 8 | 0 |
| [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) | 24 | 13 | 1 | 8 | 1 |

聊天服务近 30 天的 36 次重构全部集中在 12 月 13、14、16、17 日，最后一批已将流收集和检查点清理委托给 runner（`b260c1994d`）。12 月 18 日至今该文件仍有 8 次修复，但包括权限、后台命令、压缩失败提示等不同问题，不能视为 8 次拆分回归。

## 3. 建议顺序与验收条件

优先级依据：跨文件反复修复、当前仍存在的相同规则、出错影响，以及是否能用小范围测试固定行为。以下是供选择的方案，不是已确认缺陷。

### 第一批 A · 流式接口：共用场景测试，不统一所有结束语义

- 依据：五入口涉及 51 次修复，20 次跨入口，其中两套 OpenAI API 共改 17 次（近 30 天 5 次）。五路接入流式追踪 `c979c40c`；相关改动包括终止与重试 `2dce9f93`、HTTP 错误和 429 `ad2355c1`、无 Content-Type 的事件流 `867451ed`。排除触及超过 20 个当前 `src/main` 下 Kotlin 文件的 4 条大批次修复后，两套 OpenAI API 仍共改 15 次。共改也涉及工具回放等，不全是流式问题。
- 已有边界：[ProviderMessageUtils](../../../ai/src/main/java/app/androidrik/ai/provider/providers/ProviderMessageUtils.kt#L18-L55) 已做工具回放 ID 与分组。[ResponseAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ResponseAPI.kt#L293-L311) 和 [ClaudeProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/ClaudeProvider.kt#L212-L228) 的失败、追踪和清理类似；但 Responses 裸关闭不能补 Finish，[GoogleProvider](../../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L316-L346) 和 [InteractionsAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/google/InteractionsAPI.kt#L181-L198) 需要询问解码器，[ChatCompletionsAPI](../../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt#L338-L355) 还管理重发连接。
- 候选：从 [StreamFinishSemanticsTest.kt](../../../ai/src/test/java/app/androidrik/ai/ui/StreamFinishSemanticsTest.kt#L58) 扩展到适配器层，复用模拟事件与断言工具，分别记录五种协议的期望。先试 Responses 与 Claude，仅在测试确认一致后抽失败转交、追踪收尾和取消清理。不要合并解码器、错误体映射或重试决策。
- 验收：正常完成、裸断流、用户取消、HTTP 失败、重发后取消均区分；尾片顺序及条数不变，无伪完成、无多发请求，每条连接均按原有约定清理。

### 第一批 B · 聊天任务交接：先固定顺序，再缩小写状态的入口

- 依据：三份聊天核心文件涉及 58 次修复，状态一致性和生命周期两类合计 30 次。服务与会话共改 11 次。权限三档与控制台 `2e70d947fc` 后接边界加固 `52e33863e1`、导入授权处理 `0f7c8fda39`、降档暂停投递 `a3d57b2755`。
- 现状：[ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L1619-L1637) 和 [ChatMessageDispatcher](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt#L187-L229) 都在立即发送锁内写 [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt#L355) 的交接标志；[NoticeDelivery](../../../app/src/main/java/app/androidrik/rikkahub/data/task/NoticeDelivery.kt#L112) 与 [GenerationFailureAttempt](../../../app/src/main/java/app/androidrik/rikkahub/service/GenerationFailureAttempt.kt#L53) 依赖它。降档需要停轮、保存权限后才放行；插队成功时要在派发下一条前先解除标记。
- 候选：扩展 [ChatMessageDispatcherTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatMessageDispatcherTest.kt#L300)、[GenerationStopCoordinatorTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/service/GenerationStopCoordinatorTest.kt#L115)、[NoticeDeliveryTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/task/NoticeDeliveryTest.kt#L34) 的事件顺序断言。仅把标志进入、显式提前释放与异常兜底限定在会话内部；保留两种调用方的锁、队列、投递条件与先后顺序。不要简单改成只在 finally 解锁。
- 验收：覆盖交接中到达后台结果、降档落库失败、插队时删除会话、取消和重试；不提前投递、不覆盖新权限、失败不丢队列、标志不残留。
- 相邻问题单独处理：审批与中断恢复都按消息 ID 和工具序号定位（`46a4f79a`、`508a9929`）。[SubagentApproval](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/SubagentApproval.kt#L47-L64) 与 [GenerationStopRecovery](../../../app/src/main/java/app/androidrik/rikkahub/service/GenerationStopRecovery.kt#L40-L49) 可共用序号遍历样例；[ChatToolApproval](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatToolApproval.kt#L17-L21) 只认激活路径上的原调用，恢复还检查执行状态、名称和入参。不要用协议 ID 替代本地身份，也不合并两个匹配条件。

### 第二批 A · 备份与恢复：统一数据保留规则，不统一事务

- 依据：22 次相关修复中有 6 次共改，均在近 30 天。草稿纳入备份 `7766abe6` 后补恢复与清单校验 `8523520d`；另有凭据清洗 `994a72dd`、解压量限制 `4884d09a`、中断事务恢复 `642ac4ea`。
- 现状：[BackupDatabaseValidation](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupDatabaseValidation.kt#L29-L71) 已提供沙箱会话清洗。[BackupArchiveWriter](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveWriter.kt#L219-L241) 清洗后校验再打包，[IncrementalBackupService](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/repo/IncrementalBackupService.kt#L221-L230) 从快照抽逻辑对象；[BackupArchiveRestorer](../../../app/src/main/java/app/androidrik/rikkahub/data/sync/BackupArchiveRestorer.kt#L263-L305) 先合并 WAL 再区分合并和覆盖。
- 候选：在 [BackupCoverageTest.kt](../../../app/src/test/java/app/androidrik/rikkahub/data/sync/BackupCoverageTest.kt#L32) 目录覆盖检查之外，建立“数据项 × 全量/增量/覆盖/合并”的保留、清除、重建用例表。用同一组草稿、工作区、历史格式和异常清单样本跑各路径，仅提取语义相同的校验步骤。
- 验收：可迁移数据能往返、本机专属授权不随包带出、合并不清除本机应保留项，中断前后不混用新旧数据。保留各路径的 WAL、校验、暂存和提交次序。

### 第二批 B · 可读导出：先统一内容清单，格式仍单独编码

- 依据：三种 Android 导出涉及的 13 条修复中有 12 条在近 30 天，10 条主类是内容保真。离线 HTML 与预览 `3cacf785`、图表 PNG `47a30ebc` 之外，工具参数和输出 `1ee7b3f4`、通知原文 `6c9ae3dc`、标签吞后文 `051fae42` 都跨展示路径。
- 现状：[ProactiveFollowUpDisplay](../../../app/src/main/java/app/androidrik/rikkahub/data/export/ProactiveFollowUpDisplay.kt#L8-L12) 已过滤空思考、处理主动跟进。[ExportMarkdown](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportMarkdown.kt#L101-L165)、[ExportHtml](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt#L361-L437) 分别遍历工具和通知，[ExportImage](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L510-L546) 再分组；[Web Markdown](../../../web-ui/app/lib/export-markdown.ts#L114-L144) 有独立实现。
- 候选：用相同脱敏消息样本对比各端的有序内容清单，再考虑在 Android 内抽取嵌套通知、工具输入输出与缺失结果的遍历。保留 Markdown 围栏、HTML 转义、图片分页和 Web 编码差异，不让可读导出替代原始 JSON 归档。
- 验收：按各格式支持范围核对原文顺序、空思考、未完成工具、嵌套通知、未闭合围栏；一条消息的标签不能吞掉下一条，敏感信息不能被重新引入。

### 观察项 · 聊天列表：只提取是否恢复跟随的判断

- 依据：流式滚动三态 `f1616e4a` 之后，有续写锚定 `5328dd93`、回复归属 `01294524`、审批跳转后恢复跟随 `05ce0de4`。列表组近 30 天 6 次修复只有 1 次组内共改，优先级低于上述链路。
- [ChatListScrollController](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatListScrollController.kt#L22-L37) 已持有审批目标，[ChatList](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L630-L655) 在交互时放弃跟随，[AnchorReplyStartEffect](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/AnchorReplyStartEffect.kt#L164-L192) 判断等待、放弃或继续。若再次调整，先把三种结果做成纯判断表，不搬动 Compose 副作用。
- 验收：原回复仍可见才恢复；手动离开、切分支不抢滚动，布局未稳定则等待。保留键盘、旋转和审批跳转的设备验证。

## 4. 复核方法与限制

- 主统计以非合并提交标题开头的类型为准，忽略大小写，允许作用域、感叹号、中英文冒号。只计 `fix` 和 `refactor`；不从发布说明、正文或 `feat` 二次抽取。另有 9 条以“修复”开头、1 条以 `fix+` 开头的非标准标题，不混入主表。未标作用域的 118 条标准修复仍保留。
- 主类按标题表达的主要目标人工单选，歧义样本参考涉及路径与代表代码，并非逐条完整审查差异。例如协议中的工具 ID 回放归兼容，停止后恢复同名工具归生命周期，展示工具输出缺失归内容保真。以拆职责为主、附带复用时归拆分；明确统一多个入口时归共享。批量提交不能拆成多个缺陷计数。明细可逐条调整后透视重算。
- 文件按当前提交中的完整相对路径精确匹配，使用 `--no-renames`，不追溯曾用路径。浅边界 `0408e293e6` 没有可见父提交，只计标题，不将整棵树当作新增。共改包括大批次，不表示因果关系；组内全期计数不是某项功能的缺陷总数。
- 复核示例（Git Bash，固定快照）：

```bash
rev=198159372bc4b84f35872630a32843727d946eb0
git rev-list --count "$rev"
git log --no-merges --format='%h%x09%cs%x09%s' "$rev"
git log --no-merges --no-renames --name-only --format='@@%h' "$rev" ^0408e293e6
```

本报告以所列提交为基准，不含实现变更。实施时，先确认目标与方案，再按单个子包补现有行为测试、保持入口委托；功能修正单独提交，不能与纯重构混在一起。
