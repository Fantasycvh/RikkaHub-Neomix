# ChatService 会话生命周期、停止恢复与依赖收敛 · P22–P26

2026-12-17 · P22–P23 已完成，P24–P26 待确认 · 基线 `55b7d1d0cb`

## 1. 推荐决策

先明确谁持有会话、谁能创建会话，再拆停止后的数据恢复，最后移动持锁编排。保留 [ChatService](../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 的公开入口。各批均在现有 `app` 模块内完成，不新增 Gradle 模块，不改 UI、Web、定时任务调用点、数据库结构和消息格式。

[上轮 P15–P21b](design-chatservice-business-boundaries-2026-12-16.md) 完成后，门面有 2,406 行、110 个公开方法、22 个构造参数。[ChatCoordinatorFactories](../../app/src/main/java/app/androidrik/rikkahub/service/ChatCoordinatorFactories.kt) 用 17 个构造参数装配 6 个协调器，其中时钟有默认值。当前有 36 个 JVM 测试文件引用 `ChatService.kt`。每批要核对源码守卫指向，并用实际行为验证补足字符串断言。

| 路线 | 优点 | 代价与决策 |
|---|---|---|
| 按生命周期、数据变换、外部操作分开 | 同一个会话实例贯穿停止和保存，可独立验证各阶段 | 推荐。保留少量门面委托和回调，逐批验证 |
| 把会话表直接提升为 Koin 全局单例 | 有机会去掉延迟代理 | 需同时变更构造顺序、完成回调注册、实例归属和清理语义。暂缓 |
| 将现有服务打包为依赖对象，或继续扩充总工厂 | 构造签名会更短 | 业务仍能访问同样多的仓库，依赖方向更难追踪。放弃 |

## 2. 目标分工与依赖方向

P22–P23 沿用方案中的组件名，后续批次仍为提案。新组件不接收整个服务或 Koin 容器。

| 归属 | 负责 | 明确保留在外部的职责 |
|---|---|---|
| `ChatService` | 公开入口、原同步入口、协程边界、最终保存原语、组件接线 | 生成循环、工具执行仍归各自已有实现 |
| `ChatSessionLifecycle` | 每个服务一份，持有现有注册表，按当前设置创建会话，处理引用及完成回调 | 不新增会话表，不自行从库加载，不接管发送与压缩 |
| `ChatSessionFiles` | 已删除附件的草稿引用检查，保存前的内嵌图片转换 | 普通更新与流式更新的选择、保存顺序仍由调用方决定 |
| 停止恢复函数 | 输入快照与中断原因，输出变更后的消息、提示和工具结果 | 不获取锁、不启动任务、不读写仓库 |
| `ChatTurnTasks` | 按归属处理后台任务查询、取消、保留与回执 | 通知抑制、事务提交和恢复派发时机由原编排决定 |
| `GenerationStopCoordinator` | 每个服务一份，执行已持锁的停止流程，串联恢复与按条件保存 | 不再次加锁，不替换当前会话，不负责下一条消息入队 |

**生命周期与装配**　门面持有生命周期组件。停止协调器只在首次需要时构造，使用已有 `sessionStore`、任务操作、文件操作和必要的通知回调。两者都不作为新构造参数。用操作级回调连接队列派发、通知请求和预压缩，构造阶段禁止触发这些回调。

保留 [ChatServiceModule](../../app/src/main/java/app/androidrik/rikkahub/di/ChatServiceModule.kt) 的 `DeferredChatSessionStore`。Koin 的 `ChatSessionReadAccess` 和 `ChatSessionStore` 解析为同一个代理，调用时才转给门面拥有的实际存储。不能把代理自身作为委托目标。门面内已有协调器仍可直接使用实际存储。组件先解析、服务先解析两种顺序都要验证。

## 3. 批次与验收

每批先写引用本稿批次号的特征测试并在原实现运行，再搬迁，独立提交和回退。P22、P23 是第一组，验证通过后再进入停止路径。P24、P25 的恢复和任务交接证据齐备后才移动 P26。遇到行为缺陷，另列修复，不混入搬迁。

### P22 · 会话生命周期

[ConversationSessionRegistry](../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSessionRegistry.kt) 保管唯一映射与发布版本。[ConversationSession](../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) 继续持有引用计数、空闲计时器、任务集合、队列、互斥锁和轮次状态。新组件接手门面中的创建配置、引用配对、空闲移除和任务完成策略。

- `getOrCreateSession` 保留原 `@Synchronized` 和服务监视器，查找与发布不能分开。引用新增也必须通过原同步入口获取实例，生命周期组件不能绕开它直接创建会话。创建时取设置快照，动态护栏配置仍按原时机读取。先插入再发布，先按实例移除、清理再发布。全局 `cleanup()` 仍按原顺序清理和清空，不额外改变通知投递生命周期或版本发布。
- `sessionOrNull` 只查已有对象。`currentConversation` 和 `getConversationFlow` 可以创建占位。页面初始化与后台补载保留 [ConversationHistoryLoader](../../app/src/main/java/app/androidrik/rikkahub/service/ConversationHistoryLoader.kt) 的差异。实时集合视图与 `allSessions()` 快照不能互换。
- 原入口取得引用后才请求通知，辅助任务在 `finally` 释放。释放后 5 秒执行空闲复查，注册表还要核对引用、生成和排队消息。待批无 Job 仍可能出现在浮窗观察流中，这与 `isInUse` 的判断不同。
- `setJob` 保留登记时捕获 owner、按 Job 身份清理及原同步范围。只有当前 Job 结束才触发完成策略。非取消异常先暂停队列，有待批工具时处理语音等待者，然后在原应用协程域依次派发队列、请求通知、仅在正常结束时尝试预压缩。

**验收**　先跑 `ConversationSessionRegistryTest`、`ConversationSessionTest`、`ChatServiceLifecycleWiringTest`。补虚拟时间 4,999/5,000 毫秒、超时前重获引用、仅队列占用、同 ID 移除后重建、旧 Job 晚完成、辅助任务取消和完成回调顺序。真机验证离页重开、浮窗待批及未加载会话。若出现旧回调影响新实例，记录为独立缺陷。

### P23 · 附件与草稿引用

将 `checkFilesDelete` 的差集和草稿保护，以及停止、半截失败两处共用的单消息图片转换交给 `ChatSessionFiles`。在 Koin 中使用同一份 `FilesManager` 和原有可选草稿存储。保持日志、目录、图片转换异常传播和逐条执行顺序。

**验收**　普通更新先检查被移除的文件再发布内存态，流式更新不扫描附件。草稿仍引用的文件不得删除。保存仍先判断空新会话，按内存前后差集清收藏，再更新内存、插入或更新数据库。检查稀疏窗口、`force` 建行、停止和半截失败路径，复跑 `ChatDraftLifecycleTest`、`DraftPersistenceWiringSourceGuardTest` 与 `ChatGenerationStreamDeviceTest`。队列附件清理保留原有独立规则。

### P24 · 停止后的消息恢复

先移动 `withRestoredToolOutputs`，再提取待批工具回填和中断提示的纯变换，保留原包和已有调用契约。把会话快照的读取与清空、流尾恢复和写库留在编排层。

- 已提交结果按消息 ID 和工具序号定位，并复核调用 ID、工具名和输入。仅在当前工具未执行、快照工具已执行时替换该工具片段，保留更新的正文、已执行结果和分支选择。没有变化时返回原实例。恢复工具结果后才合入中断流尾。`restoreInterruptedStream` 仍被生成完成与停止两处共用。
- 待批收尾保持末节点所选消息的现有范围。结果优先级依次为保留的子代理、工作区任务、群聊 MCP、群聊文件、普通取消。取消、插队与跳过的理由、状态和合成输出保持原样。群聊中断提示只改目标候选。
- 待批内容发生变化才调用其保存入口。最终半截落库另由 `persistStoppedContent` 控制。即便参数为 false，也不能据此跳过待批收尾。两次保存不可合并。

**验收**　覆盖正文比快照新、工具结果比正文新、重复恢复、工具顺序变化、未选分支、群聊发言者、无 Job 待批，以及两次保存各自失败时的行为。除手动停止外，检查定时记忆取消和发送前清理对 `finishInterruptedPendingTools` 的复用。

### P25 · 后台任务归属与交接

`ChatTurnTasks` 接手所有直接使用 `WorkspaceRepository` 和 `TaskHandoffRegistry` 的操作，包括通知终态观察及确认、待等任务查询、按 owner 取消、保留运行及收集交接回执。仅暴露这些操作，不返回仓库或 DAO。复用 [AppModule](../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt) 中与 `SubagentRunner` 共享的交接注册表。按需使用已有数据库绑定，保持外部通知事务和定时记忆写入在原位置。

**验收**　区分通知 root 与轮次 owner。旧轮任务不能被新轮取消，无法解析的归属不扩大取消范围。验证交接标记先于取消、已回执结果不重复注入、交接失败时输入留在暂停队列、通知只确认一次。覆盖 `TaskHandoffRegistryTest`、`TurnBackgroundTaskCancelGuardTest`、`ScheduledCancelIsolationGuardTest` 和 `WorkspaceNoticeInboxTest`。

### P26 · 持锁停止编排

只在前述测试通过后迁出 `stopGenerationLocked` 的主体。保留外部入口、调用方各自的锁与引用顺序。显式区分普通入口与已持锁入口，后者禁止回调普通入口。

| 路径 | 既有约束 |
|---|---|
| 手动停止、Web、浮窗 | 查不到会话直接返回。获取 `immediateSendMutex` 后复查实例身份和删除标记，再进入 `withRefSuspend` |
| 普通插队 | [ChatMessageDispatcher](../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt) 已持锁，先停止并保存，再复查并入队派发 |
| 保留任务插队 | 先设置交接状态并将新输入放至队首，再保留旧任务并停止。成功后恢复队列，失败保留输入。清理交接标记 |
| 群聊删除 | [GroupChatManager](../../app/src/main/java/app/androidrik/rikkahub/service/GroupChatManager.kt) 先持引用再加锁，设置删除标记、取消预压缩、排空队列后调用已持锁入口。不能因已有删除标记跳过停止，也不能在数据库删除后复活会话 |

**持锁顺序**

1. 收尾群聊讨论、关闭 Phone Use 显示，捕获 root、owner 和待批状态，先抑制通知。
2. 在 `synchronized(session)` 中暂停队列、按需标记保留、逆序取消活动任务。退出同步块后持久化通知抑制，再等待任务结束。不得在对象监视器内挂起等待。
3. 按需保留后台运行和工作区通知。取出并清空提交快照，补工具输出，再恢复中断流尾。随后按最新激活路径过滤已回执任务。
4. 收尾待批工具并按需保存。无 Job、仍有待批且不保留任务时，补做按轮次取消。即使任务列表为空，也不能提前返回。
5. 按参数决定是否保存半截回复。保留写前删除标记与实例身份复查、`NonCancellable` 范围、提示位置、思考收尾和图片转换顺序。不能将整个停止过程包进不可取消区。

**验收**　对四类入口分别记录锁、引用、取消与等待、快照合并、保存次数、队列暂停和投递顺序。使用可控挂起点模拟停止撞上审批保存、旧 Job 结束、群聊删除和交接失败。测试设置超时检测重入死锁，断言最终 Room 记录、消息候选和后台任务归属。复跑 `StopGenerationRecoveryGuardTest`、`ChatMessageDispatcherTest`、`GroupChatManagerTest`、`ChatServiceGroupDeleteSessionTest`、`ChatApprovalDeviceTest`。

## 4. 构造依赖预算与收口

| 预计变化 | 门面构造参数 |
|---|---:|
| 基线及 P22，复用服务已有设置、应用协程域和回调 | 22 |
| P23，`FilesManager` 与 `ChatDraftStore` 由 `ChatSessionFiles` 承接 | 21 |
| P24，纯消息变换 | 21 |
| P25，`WorkspaceRepository` 与 `TaskHandoffRegistry` 由 `ChatTurnTasks` 承接 | 20 |
| P26，已持锁协调器使用现有依赖按需构造 | 20 |

目标是移除门面对四个底层对象的直接访问。若仍有调用点需要原依赖，保留并记录原因，不用默认参数、服务定位器或通用容器隐藏依赖。保留 `mcpManager` 的公开属性供 `ChatVM` 使用。`AppDatabase`、`ConversationRepository` 仍负责跨表事务、消息保存等现有工作。总工厂保持 17 个参数，不接手生命周期或停止逻辑。

每批运行受影响的 JVM 测试、IME 审计和差异检查，源码断言同时覆盖门面接线和实际实现。阶段收口跑全量 `:app:testDebugUnitTest`、`:app:assembleDebug`、`:app:compileDebugAndroidTestKotlin`、长文件与文档审计。用隔离包复跑聊天、审批、草稿、流式停止与本轮新增用例，核对包名、应用启动、设置加载和会话助手身份。分别报告 JVM 故障注入与真实设备覆盖。最终核对 110 个公开方法的签名及默认参数、共享实例身份和调用方差异。

## 5. 首组实施记录

- **P22**　[ChatSessionLifecycle](../../app/src/main/java/app/androidrik/rikkahub/service/ChatSessionLifecycle.kt) 持有唯一注册表。引用新增通过门面的同步方法获取会话，回调仅在运行时访问派发器、通知和预压缩。保留 `ConversationSession` 的计时器、Job 身份检查和轮次归属。门面降至 2,351 行，构造参数仍为 22 个。
- **P23**　[ChatSessionFiles](../../app/src/main/java/app/androidrik/rikkahub/service/ChatSessionFiles.kt) 经 Koin 装配，使用已有的 `FilesManager` 与可选 `ChatDraftStore`。门面保留流式快速更新、普通更新的检查时机，以及停止与半截失败的思考收尾、逐条转换和保存顺序。门面降至 2,336 行，构造参数 22 → 21，未扩充 `ChatCoordinatorFactories`。
- **验证基线**　迁移前 34 项 JVM 测试及 3 项新增隔离真机用例通过。P22 后 38 项定向 JVM 测试通过，覆盖辅助任务取消、动态护栏、待批等待者与完成回调顺序。IME 审计无阻断项。移动附件逻辑前，真机复测 6 项通过，包含本地提供商输出正文和内嵌 PNG 后断流、半截草稿与图片文件落盘。

### 首组验收 · 2026-12-17

- **接口**　与基线逐一比较 110 个公开方法的参数及默认值，并用 `javap` 核对编译后的公开方法（排除构造器、编译器生成的私有访问桥），均一致。未修改 UI、Web 和定时任务调用点。
- **构建与 JVM**　`:app:testDebugUnitTest` 共 4,772 项，4,770 项通过，2 项既有条件跳过（`PurgeCausalityExperimentTest`、`StorageUsageManagerTest`）。`:app:assembleDebug` 与 `:app:compileDebugAndroidTestKotlin` 通过。
- **隔离真机**　小米 23076RA4BC，`app.androidrik.rikkahub.nativeverification.debug`，同包测试宿主 22/22 通过。另起两个冷进程分别先取会话存储、先取服务，两个用例均通过。覆盖占位补载、待批浮窗观察流、释放重获和 5 秒回收、审批、草稿附件保护、空会话强制建行、窗口保存保留前缀、正常流式结束、停止与图片断流。流式测试使用本地提供商，浮窗验证到状态流，未操作悬浮窗界面。
- **审计**　IME 阻断项为零。长文件审计命中 58 项，其中 46 项待裁决，本轮更新 `ChatService` 的拆分记录。

本组范围止于 P23。P24–P26 的停止恢复、后台任务与持锁编排需另行确认。
