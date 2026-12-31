# ChatService 生成主流程与定时记忆审批 · P27–P31

2026-12-17 · 已实施并完成本轮验收 · 基线 `94ca22cdc3` · 承接 [P22–P26](design-chatservice-session-stop-2026-12-17.md)

## 1. 决策与范围

先分离定时记忆的证据写入和审批等待，再拆生成结果处理、模型调用与流收集。最后保留一段能从上到下读懂的 `handleMessageComplete`。生产改动限定在现有 app 的 service 包，沿用公开入口、构造注册、调用方和数据格式。按功能划分可独立回退的改动，验证结果按阶段记录。

基线 [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 有 2,004 行、110 个公开方法、20 个构造参数。生成入口从 325 行降到 95 行，定时记忆的三个私有方法约 70 行，还有单项与批量审批的分流。最容易误改的地方在于三个不同的生命周期。

| 生命周期 | 现有归属 | 拆分后约束 |
|---|---|---|
| 一次用户轮次 | [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) | owner、审批决定、证据缓存、工具护栏与预算跨审批续跑保留。沿用原有换轮和群成员切换规则 |
| 一个定时生成 Job | [ChatMessageDispatcher](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt) | 首次生成、等待记忆审批、按决定续跑都在原 Job 内。取消要能到达等待者，用户队列不因此暂停 |
| 一次生成调用 | `handleMessageComplete` | 每次重新制备请求、创建 `TurnCompression`、流状态和检查点写入器。一次定时 Job 可包含多次调用 |

**取舍**　整段迁入一个新的协调器仍会耦合通知、Room、工具参数、检查点和错误策略。扩充已有总工厂也会增加它的依赖面。本轮保留门面上的阶段顺序，使用按服务创建的少量组件和无状态函数。每次调用的可变状态仅放在局部变量或原会话中。行数作为结果记录，低于 800 行不作为本轮验收条件。

**不扩展范围**　不动模型工具循环、消息变换、普通审批串行化、Phone Use 超时策略、群讨论驱动、外部通知事务、定时任务调度及最终证据结算。保持 UI、Web 和后台调用点不变。不更改提示词、日志、错误文案、数据库、事件频率或协程调度策略。发现行为问题另立修复。

## 2. 调用关系

| 调用方 | 目标 | 传递的内容 |
|---|---|---|
| 门面及派发器现有 hook | `ScheduledMemoryCoordinator` | 定时单项和批量决定，按 owner 等待、保存与续跑。续跑操作仅在调用桥接时传入 |
| 门面 `handleMessageComplete` | 现有 [ChatGenerationRequestFactory](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt) | 保留准备、自动压缩、重新获取会话、组装上下文的原顺序 |
| 门面 `handleMessageComplete` | `ChatGenerationRunner` | 本次会话、已有 `ChatGenerationOptions`、`PreparedGenerationBase`、`PreparedChatGeneration`、请求观察者及本次 `TurnCompression` |
| 生成执行器 | 现有 [ChatGenerationStream](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationStream.kt) | 仅按需注入证据写入操作，沿用合并、回复 ID、检查点和通知顺序。流组件不接触审批队列 |
| 门面原 `onSuccess` / `onFailure` | `ChatGenerationCompletion` | 成功时读取最终会话，失败时按原异常和观察者处理。此组件不接管流的 `onCompletion` |

新组件只接收需要的存储接口或操作，不接收整个服务、Koin 容器、总工厂或完整数据库。沿用实际 `sessionStore` 和延迟装配，不在构造时调用门面。证据写入只传 `updateMemoryEvidence` 操作，通知对象和计时起点按每次桥接创建。生成执行器只拿证据记录组件，审批续跑只回到门面的生成入口，避免两个组件相互持有。保留通知投递仍需的 `AppDatabase`。不新增门面构造参数，不扩大 `ChatCoordinatorFactories` 的 17 个构造依赖。

## 3. 实施边界与验收标准

以下记录拆分约束及验收标准，实际执行结果和限制见第 4 节。

### P27 · 定时记忆证据

先将 `recordScheduledMemorySync` 的判断与写入提为独立操作，保留原调用位置。复用 [RunEvidence](../../../app/src/main/java/app/androidrik/rikkahub/data/scheduled/RunEvidence.kt)，仅处理生成中的 `finished = false`。

- 保留请求工厂的两个判断。是否安装同步回调与记忆写入是否可用互相独立。增量块传合并后的激活路径，全量块传块内消息。未送达尾块只合并，不同步证据。
- 入口核对 owner。优先使用 `sched:` 后的 runId，否则只取最后一条语义为 USER 的消息上的最后一个定时触发注解。不能向前搜索更早的触发轮次。
- 状态或回执之一变化才写库。DAO 返回后才更新两项缓存，仍由 `beginNewTurn` 清空。保持同步挂起与原异常传播，不改成后台异步写入。

**验收**　覆盖 owner 失配、注解回退、后续普通用户消息、记忆不可用、仅回执变化、重复块、写入异常及换轮。核对写入发生在流式更新之后、回复 ID 和检查点登记之前。用受控挂起点记录写库期间切换 owner 的实际结果，若需改变并发语义另行处理。

### P28 · 定时审批与续跑

提取 `resolveScheduledMemory` 与桥接适配逻辑。保留 [ScheduledMemoryApprovalBridge](../../../app/src/main/java/app/androidrik/rikkahub/data/task/ScheduledMemoryApprovalBridge.kt) 的轮次控制和 [BackgroundApprovalPolicy](../../../app/src/main/java/app/androidrik/rikkahub/data/task/BackgroundApprovalPolicy.kt) 的通知路由、等待与清理。普通审批仍走原分支。

1. 单项先定位唯一待批目标。仅当 owner 为定时、已有 Job、目标为记忆工具且 `answer == null` 时走专用分支，跳过按拒绝处理。批量仅在有定时记忆待批时提前返回，保留普通批量取消前任 Job 的行为。
2. 等待键使用 owner、消息 ID 和工具序号。队列副本可替换调用 ID，数据库和模型回放保留原 ID。提前点击沿用 `putIfAbsent`，注册后发通知前再检查。通知不可用时按既有策略拒绝。
3. 三轮共用从桥接开始计算的五分钟等待预算，每次剩余时间至少 1 毫秒。每轮按决定合并最新消息并保存，保存后移除对应决定，再用默认参数续跑。达到上限后拒绝剩余项并报错，不再续跑。
4. 在查询、应用、续跑和等待取消收尾处保留各自的 owner 检查。等待阶段被取消时在 `NonCancellable` 下复用 P26 的待批收尾，再传播取消。禁止改走公开停止入口、创建替代 Job 或扩大异常捕获范围。

**验收**　覆盖单批混合工具、同 ID 不同消息、重复决定、注册前后点击、通知失败与超时、三轮上限、保存失败、换 owner、等待期间取消。确认没有遗留等待者，检查 Room 中的工具 ID 和队列状态。验证派发器先完成首次生成，再桥接，最后才发完成信号和处理语音回复。定时续跑与普通审批的 `resumeToolApproval = true` 路径分开断言。

### P29 · 成功与失败处理

只迁出原有两个结果分支，保持 `prepareBase ?: return` 在外层 `runCatching` 之前。流末尾的消息整理和事件仍在原协程。按下表记录调用顺序，尤其区分流结束事件、失败兜底事件和各入口的 `generationDoneFlow`。

| 情形 | 要固定的行为 |
|---|---|
| 准备阶段提前返回 | 不进入普通成功保存或失败兜底。准备阶段自己产生的提示仍保留 |
| 正常及空回复 | 流收尾后取最新会话保存。即使保存报错，单聊仍按标题、建议的次序启动辅助任务，群聊均不启动 |
| 进入失败分支 | 先按当前会话的通知 root 或 owner 抑制通知，再尝试发送空预览兜底事件。保留此前流结束事件可能已经发出的行为 |
| 取消 | 有请求观察者且为取消异常时，在兜底之后重抛。普通取消保持现有错误上报过滤，不统一改写取消策略 |
| 半截失败 | 完成思考、逐条转换内嵌图片、标注草稿、合入最新会话、更新内存、尝试保存。保存失败可见，不启动成功辅助任务 |
| OOM 与其他失败 | OOM 先暂停已有队列再报错。共享记忆变化沿用专用标题。其他异常保留日志和错误上报 |

**验收**　通过受控提供商和存储替身记录事件、保存次数、候选、队列、异常传播和辅助任务启动次序。OOM 用注入异常模拟。复测流中途停止，确认停止保存仍由 P26 负责。

### P30 · 生成请求执行

先在 `ChatGenerationRunner` 中封装对 `GenerationHandler.generateText` 的调用，返回原流。保持调用位置在创建流处理器之后、合并更新之前。此批不移动收集协程，不复制请求工厂和工具工厂的逻辑。

- 分开验证回写基线 `generationMessages`、发送窗口 `compressionWindow` 与实时窗口刷新。保留文件锚点冻结的求值时机、记忆组合、变换器、工具顺序、用量归属、增量开关及群聊观察者。
- 轮前自动压缩、轮中压缩、超窗恢复、步间通知与插队均以 `messageRange == null && groupContext == null` 为条件。刷新窗口回调只判断 `messageRange == null`。不能把这些条件合并成一个开关。
- 按实参测试重生成。仅本条通常带范围，含后续的有效分支传 `null`，根部回退另测。手动继续保留首轮补救提示。护栏、预算和授权复用会话实例，轮中压缩计数随调用重建。
- 保留 `onMessagesCommitted` 和 `onStreamInterrupted` 在生产协程同步记录快照，停止仍先补工具结果再恢复流尾。

**验收**　对单聊、两个重生成范围、手动继续、群成员、普通审批续跑、定时续跑、工作区通知续跑分别核对启用的回调、请求观察者、实际发送内容与持久化候选。保留原工具循环和压缩重建次序。

### P31 · 流收集与检查点

最后才把 `Main.immediate` 和内部 `coroutineScope` 连同检查点及收集主体整体迁入同一执行器的挂起方法。沿用调用者的 Job 关系，禁止另起应用级任务。门面保留清空回复 ID、构造选项、准备基础信息、压缩前处理、按条件压缩、重新取会话、准备上下文、构造本次压缩策略、调用执行器和分派结果。

1. [StreamCheckpointWriter](../../../app/src/main/java/app/androidrik/rikkahub/service/StreamCheckpointWriter.kt) 仍在本次结构化作用域内创建。生产流保持 IO，消费与前台编辑保持主线程串行。保留每块计时与日志。
2. 保持 `coalesceMessageUpdates → onCompletion → collect` 的操作符次序。未送达块只补消息。完成时先恢复流尾，再完成思考和移除空候选，预览取移除前快照，保留群聊取消时的提示条件与挂起发送。
3. 正常路径等待检查点后再进入成功保存。异常路径在 `NonCancellable` 中取消并等待检查点，重抛原异常后进入原失败分支。不得把最终保存挪到 `finally`。

**验收**　用可控检查点分别阻塞正常结束和取消，断言最终保存前写入器已退出。覆盖合并窗口内取消、流失败、群聊预算取消、空回复、长回复、前台改标题、插队和删除。

## 4. 实施与验证

| 阶段 | 生产代码与边界 | 门面行数 |
|---|---|---:|
| P27 | [ScheduledMemoryEvidence](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidence.kt) 只接收一项挂起写入操作，复用原证据计算和会话缓存 | 1,996 |
| P28 | [ScheduledMemoryCoordinator](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledMemoryCoordinator.kt) 处理提前决定、通知与同一 Job 内的续跑。普通审批分流仍在门面 | 1,948 |
| P29 | [ChatGenerationCompletion](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationCompletion.kt) 处理结果分支。标题和建议仍通过原辅助任务入口启动 | 1,887 |
| P30 | [ChatGenerationRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRunner.kt) 按既有参数调用生成器。文件锚点仍在调用前冻结 | 1,798 |
| P31 | 同一执行器接管流的创建、收集与结束。文件内的 `withStreamCheckpoints` 负责 Main、结构化作用域和写入器的正常等待或异常清理 | 1,739 |

### 关键证据

- **定时记忆**　[证据测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledMemoryEvidenceTest.kt) 覆盖轮次对象身份、触发注解、去重、写入失败与取消重试，以及挂起期间换轮隔离。[协调器测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledMemoryCoordinatorTest.kt) 复用真实等待队列，用受控通知与时钟验证先点先得、注册间隙、同一轮取消、保存失败和共享超时。
- **保留的并发边界（已于 P32–P33 解决，以下为 `9ab89f0906` 历史记录）**　P27–P31 基线阶段保留了「进入记录操作后若旧写入挂起、此时调用 `beginNewTurn`，旧写入返回后仍会更新共享会话缓存」以及「进度 SQL 无终态条件保护」的边界，当时未改变核对 owner 的时机与 DAO 条件。后续评估与 P32a–P32b、P33（方案 A）修复见 [定时记忆证据跨轮隔离与终态保护](design-scheduled-memory-evidence-isolation-2026-12-17.md)：已改为由 `ConversationSession` 按轮持有独立 `ConversationTurn` 对象，仅面向所捕获轮次更新不可变的 `(runId, state, receipts)` 快照，并在 `ScheduledTaskDAO.updateMemoryEvidence` 增加 `AND finished_at IS NULL`（返回 `0` 行时停止本轮对该 `runId` 的后续追踪）；原特征测试已按新语义拆分更新。
- **生成退出**　[结果测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationCompletionTest.kt) 注入保存失败、取消、内存不足和共享记忆冲突。[检查点作用域测试](../../../app/src/test/java/app/androidrik/rikkahub/service/GenerationCheckpointScopeTest.kt) 阻塞写入器清理，核对成功、失败和取消三条路径都等待退出。
- **跨文件接线**　[生成顺序守卫](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatTurnWiringTest.kt) 分别核对门面、请求工厂、执行器与收尾方法。锚点、护栏、压缩、图片转换与取消快照的守卫跟随实际调用位置。公开方法 110 个，构造参数 20 个，原有 Koin 注册保持不变。

### 验证记录

- **分组验证**　原实现通过 1,035 项定向 JVM 测试及 15 项真机测试。P27–P28 完成后通过 1,042 项定向 JVM 测试，P29–P30 完成后通过 1,048 项。各组共用同一组过滤条件，新增测试随阶段纳入。
- **接口与请求**　从基线到 P31，对照 110 个公开方法的参数与默认值、构造声明以及生成调用的 43 个具名实参。将局部变量与委托还原到原来源后，实参和回调顺序一致。P28 与 P31 的 `javap -public` 输出（去除编译器合成访问器）一致。
- **真机**　小米 23076RA4BC 上，独立测试包启动提示找不到 instrumentation。沿用隔离同包宿主，核对包名、目标与 DEX 内容。一次增量打包复用了旧 APK，旧版的 24 项结果未计入。重新打包后，P28 与 P31 均通过 26/26 项，P31 另以两个独立进程分别验证存储优先、服务优先的初始化。
- **覆盖边界**　[审批用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatApprovalDeviceTest.kt) 通过真实会话、等待队列和 Room 验证原 Job 内的回执与保存顺序，使用受控通知和续跑回调。[流式用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatGenerationStreamDeviceTest.kt) 通过本地提供商验证首块证据、流中改标题、重做单条、另开分支、停止和图片半截失败。未连接外部模型，未实际点击系统通知或运行远程工作区命令。群聊预算、手动继续及通知续跑的部分条件由组件或接线测试覆盖，未逐项在设备上端到端执行。
- **全量回归**　`:app:testDebugUnitTest` 共 4,799 项，4,797 项通过，`PurgeCausalityExperimentTest` 与 `StorageUsageManagerTest` 各跳过一项。首轮发现慢分块日志守卫仍检查旧文件，以及协程恢复堆栈时可能复制异常对象。更新守卫位置、核对异常类型和原始根因后，全量重跑零失败。`:app:assembleDebug` 和 `:app:compileDebugAndroidTestKotlin` 通过。
- **维护检查**　IME 无阻断项，文档审计 L、P、N 全部为零。长文件审计命中 58 项，其中 46 项待裁决。`ChatService` 仍保留拆分标记。
