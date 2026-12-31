# 定时记忆证据写入的跨轮隔离与终态保护 · P32–P33

2026-12-17 · 基线 `9ab89f0906` · P32a–P32b（`636540ef5a`、`01a9646b59`）与 P33 方案 A（`2ca8811e53`）已全部实施并完成验收。承接 [P27–P31 的并发边界记录](design-chatservice-generation-scheduled-memory-2026-12-17.md#关键证据)。

## 1. 结论与范围

已分两阶段落地：**P32（按用户轮次隔离流式证据缓存）** 与 **P33 方案 A（严格冻结已结算运行记录并在本轮 0 行终止追踪）**。

- **P32（缓存隔离）**：基线 `9ab89f0906` 下旧轮写入晚返回能使新轮相同证据漏写，也能使已写入的不同证据重复写，两种结果均在受控 JVM 实验中复现。修复限定在 `app` 的 `service` 包，由每轮独立的 `ConversationTurn` 持有三元组去重快照，去重行为可确定地验证。
- **P33（终态保护，方案 A）**：针对进度 SQL 晚于结算 SQL 执行或历史消息重生成/续写改写已结算记录的路径，在 DAO 更新语句增加 `AND finished_at IS NULL` 并返回受影响行数 `Int`；保留进程重启后未结算待批行（`finished_at IS NULL`）的可更新性，同时在流式回调收到 `0` 行时停止本轮对该 `runId` 的后续追踪，并清理无生产调用且无终态保护的 `updateMemorySync` 接口。

以下第 2–3 节与第 6 节前段保留基线 `9ab89f0906` 实施前的评估与受控实验快照（评估时没有证据表明线上已出现记忆丢失、跨任务写错行或任务被错误停用）；最终落地设计与验收见第 4–5 节与第 7 节。

## 2. 失效路径和影响

[请求工厂](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt) 在准备生成时读取 owner。[执行器](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRunner.kt) 按需向流处理传入证据回调。[记录器](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidence.kt) 在入口核对 owner，解析 runId，计算未结算证据。它只比较状态和回执，挂起写入正常返回后把两项分别赋给会话字段。

[ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) 在 `beginNewTurn` 中清空这两个字段并切换 owner。若 A 已通过入口校验，B 换轮清空缓存后 A 才返回，A 仍持有同一个会话引用。下一次比较就可能读到 A 的值。该路径要求复用同一会话实例，两个独立会话没有共享这份缓存。

- **最直接的影响**　B 的首次进度可能一直被跳过，直到状态或回执发生变化。若 B 已写入不同进度，下一块也可能触发多余写库。运行历史展示的记忆状态可能滞后。这里的写入记录进度与回执，不执行记忆工具。
- **影响的上限**　写入参数在挂起前已经确定，A 仍按自己的 runId 更新。[定时任务执行器](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskRunner.kt) 正常结算时会根据消息重新计算证据，有机会补齐进度。取消结算另读持久化数据，需单独验证。只有异常状态持续到清理阶段，才有必要进一步评估来源保留和任务停用风险。
- **现实触发条件**　普通队列派发有活动 Job 检查，部分停止路径会等待旧 Job 退出。[重新生成和继续](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 会取消后同步换轮，未在此处等待旧 Job 结束。取消也可能直接阻止挂起调用正常返回。连续两个定时任务通常有不同 runId，实际是否会在同一会话跨轮重叠仍需设备验证。不能用受控实验推算发生频率。

## 3. 本轮验证

用现有编译产物运行 [ScheduledMemoryEvidenceTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidenceTest.kt) 和 RunEvidenceTest，8 项通过。旧特征测试明确断言换轮后回填 `disabled` 与 `[]`，没有继续检查 B 的下一次写入。

临时 JVM 探针使用真实记录器与测试会话，在替代写入函数处挂起 A，按表中顺序放行。记录的是调用序列，未连接 Room，也未取消 A。D 表示记忆不可用时的 `disabled`，U 表示可用但尚无工具证据的 `unassessed`，两者回执均为 `[]`。

| 同一会话内的时序 | 当前调用序列 | P32 应有序列 |
| --- | --- | --- |
| A 返回，换轮，B 首次提交 D | A(D)、B(D) | A(D)、B(D) |
| 换轮，A 返回，B 首次提交 D | A(D) | A(D)、B(D) |
| 换轮，B 写入 U，A 返回，B 再次提交 U | A(D)、B(U)、B(U) | A(D)、B(U) |
| 显式复用相同 owner 换轮，A 返回，新轮提交 D | A(D) | A(D)、A(D)，每轮各一次 |
| 换为普通轮，A 返回，最新用户消息携带任务 last，提交 D | A(D) | A(D)、last(D) |

后两项是防御性用例。独立的 SQLite 实验见第 6 节。临时探针未纳入仓库，实施时将这些时序转成可重复运行的测试。

## 4. P32 设计与契约

目标是在任意换轮时序下，旧轮回调都不能改变新轮的去重结果。同一轮内，连续相同的成功写入仍只记一次。

1. **由会话持有当前轮次对象。** 对象包含不可变的 owner 和一个可见性受保障的最近成功记录引用。记录为不可变的 `(runId, state, receipts)`。会话初始化和每次 `beginNewTurn` 都创建新对象，即使显式 owner 相同。以一次 volatile 引用替换发布新轮次，沿用原 owner 的切换点。保留 `backgroundTaskOwner` 的读取接口、令牌生成规则和 `turnRevision` 的通知时机。审批续跑和群成员切换沿用当前对象。
2. **生成时一次捕获。** 在请求工厂读取 `generationOwner` 的原位置取得对象，从同一对象派生 owner，经 `PreparedChatGeneration` 和执行器传给记录器。这样即使 A 的首次回调在换轮之后才到达、两轮 owner 文本相同，也能识别旧请求。既有工作区通知、引导和取消逻辑仍使用原字符串。
3. **只读写捕获的对象。** 入口用引用身份核对当前轮次，过期就结束本次证据回调。解析 runId 后比较完整三元组。挂起写入正常返回后，只向捕获的对象发布单个快照。旧对象即便在返回时已被替换，也无法污染当前轮次。异常和取消照常传播，未正常返回的写入不刷新缓存。P32 阶段 DAO 仍返回 `Unit`（成功仅指正常返回）；P33 起 DAO 改为返回受影响行数 `Int`，仅影响行数 `> 0` 时刷新快照，返回 `0` 行则在当前轮次停止追踪该 `runId`（见第 6–7 节）。
4. **保持流式顺序。** [流处理](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationStream.kt) 仍先合并消息，再同步证据，再处理回复 ID、检查点和更新通知。跳过证据时继续处理当前块。保留增量块与全量块的取值差异，未送达尾块只合并。保留 `sched:` 优先、仅最新语义用户消息的最后一个触发注解可回退，以及回调启用和记忆能力的独立判断。

仅在写入后复查 owner 的改动更小，但遇到同名轮次无法判别，检查与写共享字段之间也可能再次换轮。若复用 `turnRevision` 做版本校验，需要协调版本、owner 与缓存更新的同步边界。推荐用对象身份隔离，代价是请求准备和执行链多传一个内部引用。每轮只保留最近一个快照，无全局表，无跨挂起点持锁。

**范围限制**　不改变生成调度、工具审批、会话停止策略、消息和提示词、数据库或 UI。不排序同一轮内并发写入，不取消已发出的 SQL，也不承诺处理生成上下文捕获前已发生的换轮。若发现这些路径存在独立问题，单独记录。

## 5. 实施顺序与验收

| 批次 | 工作与通过条件 |
| --- | --- |
| P32a · 回归与行为修复 | 先用可控挂起点重现第 3 节，确认旧版失败。拆开旧特征测试，保留写入前与失败重试断言，将跨轮断言改为新轮实际调用序列。再接入轮次对象，测试与修复同批提交，避免留下失败的中间版本。 |
| P32b · 接线与设备回归 | 验证从请求准备到流回调一直使用同一轮次。用隔离测试应用和本地提供商覆盖重新生成、继续、取消和正常结束。对真实 Room 写入后延迟返回，再放行旧回调，核对两行进度及结算结果。区分受控交错与自然取消的实测结果。 |

补充验收条件如下。

- 旧回调在新轮才首次进入时，写入次数为零，包括相同 owner。B 写入后 A 返回，B 相同块仍然去重。普通 owner 在同轮回退到不同 runId 时，相同内容也各写一次。
- 仅状态或仅回执改变都要写。抛异常或挂起时取消后，下一次仍可重试。审批续跑、群成员切换保留去重，新会话实例不继承旧缓存。用挂起屏障控制顺序，避免依赖延时。
- 定向运行证据、请求工厂、流处理、会话与注册表、轮次接线、定时审批测试。再运行 `:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin` 和 `python scripts/audit_ime_trap.py`。设备验证扩展 [ChatGenerationStreamDeviceTest](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatGenerationStreamDeviceTest.kt)，分别记录调用次数、实际行内容与取消是否到达返回点。
- 实施后更新 P27 的历史边界说明和本规划的验收记录。如需回退，按批次逆序撤回即可，无数据迁移。

## 6. P33 · 已结算记录的写入规则（方案 A 已落地）

**区别在于执行顺序。** A 的 SQL 已执行、仅协程晚返回，足以引发缓存问题。要覆盖数据库终态，则需要同一 runId 的进度 SQL 在结算 SQL 之后实际执行。基线 `9ab89f0906` 下 [ScheduledTaskDAO](../../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt) 的更新语句只按 `id` 匹配（P33 已为 `updateMemoryEvidence` 加上 `AND finished_at IS NULL` 并移除无生产调用的 `updateMemorySync`）。

从 DAO 提取更新语句，在内存 SQLite 的最小表上对同一行执行。先写进度再结算，最终为 `saved / final`。先结算再写进度，后者影响 1 行，记忆状态与回执变为 `writing / interim`，结束时间、任务状态和摘要仍保留结算值。试加 `AND finished_at IS NULL` 后，迟到更新影响 0 行，保留 `saved / final`。这是 SQL 语义验证，未使用真实用户数据，也未证明生产调度必然产生该顺序。

**决策点**　历史消息重新生成、手动继续或事后审批是否允许修改已结算任务的记忆证据？普通 owner 仍可从消息注解找到旧 runId，直接封闭所有终态更新可能改变这些行为。

- 推荐默认冻结已结算任务的自动进度。若允许事后更正，明确授权来源与更正入口，避免普通流式回调隐式修订历史。
- 政策确认后再评估将条件更新改为返回影响行数，同步调整 DAO 替身与写入回调。零行更新需区分已结束和记录缺失，避免误记为成功或每块重复发出无效写入。
- 单独用 Room 验证正常结束、取消、超时、历史续写和相反 SQL 顺序。确认进度字段与结算摘要一致，再核对运行历史及来源清理。P33 独立审批、提交和回退。

## 7. 实施与验收记录

### P32a · 红测复现与缓存隔离

- **基线红测（修复前）**：在未修改生产代码前向 [ScheduledMemoryEvidenceTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidenceTest.kt) 加入第 3 节的 4 项交错用例并执行 `:app:testDebugUnitTest --tests app.androidrik.rikkahub.service.ScheduledMemoryEvidenceTest`，7 项中 4 项按预期失败（Row 2/4/5 新轮漏写，`expected:<[(A, disabled, []), (...)]>` 实际仅 `<[(A, disabled, [])]>`；Row 3 新轮重复写入，`expected:<[(A, disabled, []), (B, unassessed, [])]>` 实际 `<[(A, disabled, []), (B, unassessed, []), (B, unassessed, [])]>`）。
- **生产改动**：在 [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) 引入普通类 `ConversationTurn`（以引用身份 `===` 隔离不同轮次）与不可变三元组快照 `ScheduledMemoryEvidenceSnapshot(runId, state, receipts)`，将原共享字段收敛为 `@Volatile currentTurn`，`backgroundTaskOwner` 委托读取 `currentTurn.owner`，`beginNewTurn` 每次构造新 `ConversationTurn`（`beginGroupSpeakerTurn` 与审批续跑沿用当前对象）。[ScheduledMemoryEvidence](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidence.kt) 入口以 `session.currentTurn !== turn` 判别过期轮次，比较完整三元组，仅在挂起写入正常返回后刷新 `turn.lastScheduledMemoryEvidence`。经 [请求工厂](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt) 的 `PreparedChatGeneration.generationTurn` 与 [执行器](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRunner.kt) 透传至流式回调；既有的通知抑制、引导与取消逻辑仍使用字符串 `generationOwner`。
- **修复后单测**：拆开原特征测试并补齐全部第 3 节交错、失败/取消重试、延迟首次进入、同轮普通回退切换 `runId`、审批续跑与群成员切换保留去重及新会话实例隔离；`ScheduledMemoryEvidenceTest`（11/11）、`RunEvidenceTest`（5/5）、`ConversationSessionTest`（9/9）、`ConversationTurnCancellationTest`（4/4）与 `ConversationSessionRegistryTest`（5/5）全部通过。

### P32b · 接线回归、全量 JVM 与真机验证

- **定向 JVM 套件（15 组共 89/89 通过，0 跳过、0 失败）**：含 [ChatGenerationRequestFactoryTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactoryTest.kt)（7/7）、[ChatGenerationStreamTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationStreamTest.kt)（8/8）、[ChatTurnWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatTurnWiringTest.kt)（4/4）及护栏/取消/隔离/协调器全部守卫测试。
- **全量回归与静态检查**：`:app:testDebugUnitTest` 共 616 个测试类、4,810 项测试，4,808 项通过、0 失败，2 项既有跳过（`PurgeCausalityExperimentTest.threeArmCausalityExperiment`、`StorageUsageManagerTest.symlinked directories are not followed`）；`:app:compileDebugAndroidTestKotlin` 通过；`python scripts/audit_ime_trap.py` 通过（`A=0`、`A'=0`）；`python scripts/audit_docs_status.py` 通过（`L=0`、`P=0`、`N=0`）。
- **真机验证（小米 23076RA4BC / Android 15 / 隔离包 `app.androidrik.rikkahub.nativeverification.debug`）**：清理旧产物并构建同包测试宿主后核对 `applicationId` 与 DEX 方法定义，安装运行共 24/24 通过（[ChatGenerationStreamDeviceTest](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatGenerationStreamDeviceTest.kt) 7/7、`ChatApprovalDeviceTest` 12/12、`ChatSessionLifecycleDeviceTest` 5/5），实测区分两类路径如下，验证完成后已恢复标准 `app.androidrik.rikkahub.debug` 构建产物：
  - **受控交错（真实 Room 写入后屏障延迟返回）**：`controlledInterleavingIsolatesRealRoomEvidenceAcrossTurnsAndSettlement` 记录 `totalCalls=5`（`abCalls=2`、`cdCalls=3`），延迟的 `runA` 与 `runC` 回调均在换轮后正常到达返回点（`aReturnedNormally=true`、`cReturnedNormally=true`），真实 Room 账本为 `rowA=disabled/[]`、`rowB=disabled/[]`；`runD` 未因 `runC` 延迟返回而重复写 `unassessed`，随后写入 `saved` 回执（`m-p32`）并经 `captureRunEvidence(..., finished = true)` 与 `finishWithEvidence` 结算为 `settledC=OK/disabled`、`settledD=OK/saved`。
  - **自然取消与生命周期（真实 `ChatService` + 本地脚本化 `Provider` + Room）**：`naturalLifecycleCoversTurnSwitchRegenerateContinueCancelAndApprovalResume` 覆盖连续定时轮 A→B（`runA=disabled/OK`、`runB=disabled/OK`）、流中 `regenerateAtMessage` 同步取消并发起新轮（`regenCancelled=true`、`regenCompletedNormally=false`，旧流在暂停点被自然取消未到达正常返回点；覆写 `sentinel` 后新轮回写 `runC=disabled`）、`stopGeneration` + `continueMessage`（`stopCancelled=true`、`stopCompletedNormally=false`，保留半截正文与中断提示，续写同消息并回写 `runD=disabled`）及 `handleToolApproval` 跳过续跑（保留同一 `ConversationTurn` 引用，Room 维持 `approvalRunDedup=sentinel`，未重复写入）。

### P33（方案 A）· 终态保护决策、实施与验收

- **决策依据与选型**：经对照分析，[RikkaHubApp](../../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt) 启动对账调用 [interruptOldApprovals](../../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt) 仅将超期未决的 `memory_sync_status` 标为 `interrupted`，`finished_at` 仍为 `NULL`；而对已结算历史行允许流式改写只会改状态与回执而不刷新 `run_summary`。最终确认采用 **方案 A（严格冻结已结算行）**：仅保护 `finished_at IS NOT NULL` 终态，保留重启后未结算待批工具（`finished_at IS NULL`）的可更新性，并在流式回调收到 `0` 影响行数时于当前轮次停止追踪该 `runId`。
- **生产改动**：
  - [ScheduledTaskDAO](../../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt)：`updateMemoryEvidence` 增加 `AND finished_at IS NULL` 并改为返回受影响行数 `Int`，同时移除无生产调用且无终态条件保护的 `updateMemorySync`（数据库表结构不变）。
  - [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt)：`ConversationTurn` 增加线程安全的已终止追踪集合（`isScheduledMemoryTrackingStopped` / `stopScheduledMemoryTracking`），按轮隔离 0 行终止状态。
  - [ScheduledMemoryEvidence](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidence.kt)：注入回调签名改为返回 `Int`；已终止追踪的 `runId` 直接返回；仅返回 `> 0` 时写入 `turn.lastScheduledMemoryEvidence`，返回 `0` 行时保留已提交快照并终止本轮对该 `runId` 的后续追踪（异常与取消仍按原路径抛回并保持可重试）。
- **JVM 单元与守卫回归**：
  - 同步更新 [ScheduledTaskRepositoryTest](../../../app/src/test/java/app/androidrik/rikkahub/data/scheduled/ScheduledTaskRepositoryTest.kt) 中的 `FakeScheduledTaskDAO` 语义与 DAO SQL 源码守卫，并在 [ScheduledMemoryEvidenceTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidenceTest.kt) 与 [ChatGenerationStreamTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationStreamTest.kt) 覆盖 0 行终止追踪、前置快照保留、不同 `runId` 回退、旧轮迟到 0 行不污染新轮及流处理继续交付。
  - 定向 7 组共 65/65 通过（`ScheduledMemoryEvidenceTest` 14/14、`ScheduledTaskRepositoryTest` 17/17、`RunEvidenceTest` 5/5、`ChatGenerationRequestFactoryTest` 7/7、`ChatGenerationStreamTest` 9/9、`ConversationSessionTest` 9/9、`ChatTurnWiringTest` 4/4）。
  - 全量 `:app:testDebugUnitTest`（616 个测试类、4,815 项测试）：4,813 项通过、0 失败、2 项既有跳过（`PurgeCausalityExperimentTest.threeArmCausalityExperiment`、`StorageUsageManagerTest.symlinked directories are not followed`）。`:app:compileDebugAndroidTestKotlin` 与 `python scripts/audit_ime_trap.py`（`A=0`、`A'=0`）均通过。
- **真实 Room 真机回归（小米 23076RA4BC / Android 15 / 隔离包 `app.androidrik.rikkahub.nativeverification.debug`）**：
  - 清理旧产物构建并核对包名与 DEX 后实测 25/25 通过（[ChatGenerationStreamDeviceTest](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatGenerationStreamDeviceTest.kt) 8/8、`ChatApprovalDeviceTest` 12/12、`ChatSessionLifecycleDeviceTest` 5/5）；验证后已删除临时宿主目录并恢复标准 `app.androidrik.rikkahub.debug` 构建产物。
  - 新增 `settledRunsResistLateSqlAndHistoricalRewriteWhileCrashRecoveryStillUpdates` 实测（`P33DeviceTest` 日志）：在 `OK`（`saved`）、`CANCELLED`（`interrupted`）、`TIMEOUT`（`failed`）三类已结算行及缺失 `runId` 上，`updateMemoryEvidence` 均返回 `0` 并保留原状态/回执/摘要，`daoCalls=4` 验证同一轮次第二次流块未再发出多余 SQL；`interruptOldApprovals` 后 `finished_at` 仍为 `NULL` 的崩溃行恢复写入返回 `1`（`crashRecovered=saved`）并扣减 `retainedSources`；在真实 `ChatService` 对已结算历史轮执行 `regenerateAtMessage` 与 `continueMessage` 后，`runHist` 保持 `histAfterRegenAndCont=saved/settled-hist-summary` 且 `pruneRuns(keep=1)` 正确裁剪已结算旧行同时保留未结算行（`prunedHist=true`、`keptUnsettled=true`）。
  - 后续审校加固：多阶段真机测试在持有局部 `ConversationSession` 期间显式执行 `acquire()` / `release()`，消除慢速环境下 5 秒空闲回收定时器的潜在干扰；DAO 源码守卫同步禁止无保护的 `updateMemorySync` 重新暴露。
  - 已回退边界说明：如需回退 P33，仅需恢复 `ScheduledTaskDAO.updateMemoryEvidence`（去掉 `AND finished_at IS NULL` 并改回 `Unit`）及对应 `ConversationTurn` / `ScheduledMemoryEvidence` 追踪代码与测试替身，无数据库表结构迁移。
