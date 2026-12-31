# ChatService 下一轮职责划分 · P15–P21

2026-12-16 · P15–P21b 已实施 · 变更前基线 `572f7118ae`

第一阶段已将会话迁移、文件夹管理和手动记忆锚点刷新从聊天生命周期中分离。`ChatService` 从 3,011 行降至 2,822 行，构造参数从 20 个降至 19 个。第二阶段分离字段写回、翻译和历史加载，门面降至 2,582 行。三个新组件直接注入，构造参数增至 22 个。第三阶段分离工具审批决策和生成收尾中的消息变换，门面降至 2,449 行，仍有 22 个构造参数。P21b 将流式消息和通知交给每次收集独立的处理器，保留原协程边界。门面现有 2,406 行。

## 1. 实施前基线

[ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 已从早期的 6,022 行缩至 3,011 行。上一轮 P9–P14 的 3,520 行对应 `1962cc82c5`。此后完成 Koin 装配、会话访问接口合并和共享注册表约束。下表以本次基线为准。

| 观察 | 对下一步的影响 |
|---|---|
| 构造参数 20 个，类内公开方法 110 个。按四空格缩进的 `fun` 和 `suspend fun` 声明统计，包含已有委托 | 公开方法多有兼容性原因。保留 UI、Web、定时任务调用入口，衡量迁出后仍留在门面的业务决策和直接依赖 |
| `folderRepository` 只用于迁移和文件夹管理，`memoryRepository`、`memoryFiles` 只用于手动冻结和刷新 | 三者都有清晰归属。业务层可以独立测试，门面无需知道文件夹如何匹配或快照如何编码 |
| `handleMessageComplete` 仍约 380 行。请求准备已在 [ChatGenerationRequestFactory](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt)，流式更新、检查点、失败与成功收尾仍在一起 | 再拆请求工厂无法解决回写问题。先固定各条退出路径的行为，最后才动收尾 |
| [ChatCoordinatorFactories](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatCoordinatorFactories.kt) 已组合 6 个依赖生命周期的组件，构造参数 17 个。34 个 JVM 测试文件提到 `ChatService.kt` | 控制工厂职责，保留共享实例。迁移时核对源码断言的实际目标，不能只让字符串匹配通过 |

现有 [GenerationHandler](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt) 仍有 2,249 行，另有 [SubagentRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/SubagentRunner.kt) 和 [ScheduledTaskRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/ScheduledTaskRunner.kt) 超过 800 行。本轮不把会话业务下沉到这些文件，也不同时修改生成循环、工具执行、定时任务和 UI。

## 2. 依赖方向与生命周期

```text
UI / Web / 定时任务
  └─ ChatService（稳定入口、会话生命周期、跨组件顺序）
       ├─ 会话业务组件（迁移、锚点、字段、翻译、加载）
       │    ├─ ChatSessionReadAccess 或 ChatSessionStore
       │    └─ 该业务使用的仓库操作
       ├─ 现有协调器（发送、编辑、压缩、群聊、请求准备）
       └─ 保留的核心（创建与释放、主任务切换、停止恢复、最终保存）
```

- 沿用 [ChatServiceModule](../../../app/src/main/java/app/androidrik/rikkahub/di/ChatServiceModule.kt) 与 [ChatSessionAccess](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatSessionAccess.kt) 的装配方式。无会话私有状态、无生命周期回调的组件由 Koin 注入。构造时不能访问延迟会话代理。只读场景用已有读接口，读取已存在会话优先用 `sessionOrNull`。`currentConversation` 可以创建占位会话，二者不能互换。
- 只有需要捕获当前服务回调的组件才由门面延迟构造。借鉴 [ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt) 的按需装配，按操作传入必要参数，禁止子组件持有 `ChatService`、工厂或 Koin 容器。若要给总工厂追加一组仅供单项业务使用的仓库，改为该业务自己的构造依赖。
- 复用现有会话、锁、任务和错误流。业务组件不维护第二份会话表，不自行创建 `AuxJobRegistry`、`ManualCompressionRegistry`、`ChatErrorReporter`。状态仅在一次调用内有效时就在方法内创建。
- 仅在 `app` 现有 `service` 包内逐个迁移，配套调整现有 DI 绑定与测试。保持公开签名、默认参数、调用点和数据格式。未来若要缩减对外接口，先按消费者分析，再独立迁移调用方。

## 3. 第一阶段职责与验收

### P15 · 会话迁移与文件夹管理

**边界**　[ConversationOrganizer](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationOrganizer.kt)。接管 `moveConversationsToAssistant`、`moveConversationToAssistant`、`moveConversationToFolder`、`hasGeneratingConversationInFolder`、`deleteFolder`。复用 [FolderFollowResolver](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationAssistantMove.kt)。移除门面参数 `folderRepository`，保留门面中其余业务仍需的会话仓库。

**先锁定的行为**

1. 精确检查目标助手存在。不存在时全部跳过，不能回退到首个助手。按输入顺序逐个读取，并发处理可能改变源文件夹缓存和计数。缺失、群聊、同助手均跳过。
2. 每批创建一次解析器。在当前会话元数据更新中切助手、清两种内存锚点。[DAO](../../../app/src/main/java/app/androidrik/rikkahub/data/db/dao/ConversationDAO.kt) 的助手更新同时重置文件夹和文件锚点。随后单列清普通锚点，再按迁移前的文件夹解析目标并写入。保持现有逐项写入和异常传播方式。
3. 单独移入文件夹仍拒绝群聊。只改已有会话的内存，未加载会话不能因移动而创建。删除文件夹先清已加载会话的归属，再删除文件夹。查询生成状态保持原有只读语义。

**验收**　先扩展 `FolderFollowResolverTest` 并用隔离 Room 固定旧入口行为。混合一批有效、缺失、群聊、同助手会话，覆盖同名合并、源文件夹已删、无目标助手。核对返回计数、两种锚点、内存、数据库和重开结果。迁移后用假存储记录写入顺序，在第二项抛错时检查不会继续处理第三项。跨两个目标助手连续调用，验证解析缓存不会跨批复用。

### P16 · 手动冻结和刷新记忆锚点

**边界**　[ConversationAnchorManager](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationAnchorManager.kt)。接管 `freezeAnchorsForConversation`、`refreshFrozenAnchorsForAssistant`，直接复用 `loadMemoriesForAssistant`。移除门面参数 `memoryRepository`、`memoryFiles`。复用已有记忆加载和快照函数。生成时的首次自动冻结仍归 [DefaultGenerationMemoryGateway](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatServiceKoinAdapters.kt)，不让手动刷新顺带开启共享记忆或世界书流程。

**先锁定的行为**

- 单会话冻结保留群聊短路、助手解析和实际返回数量。分别验证普通记忆、全局记忆与文件记忆的来源、存储标识和空快照。未冻结与已冻结为空的表示不能互换。
- 批量刷新只计算一次快照，遍历现有会话，仅对匹配助手逐个调用 `session.updateMetadata`，再执行助手范围的数据库更新，返回仓库更新数。区分内存过滤条件与 DAO 的 direct 条件，不在搬迁时顺手改变。
- 当前遍历的是注册表的实时视图，`allSessions()` 返回列表快照。优先从原调用点传入本次遍历所需的只读集合视图，保持遍历时机，不将会话集合保存在单例内。

**验收**　用可控挂起点让流式正文先于锚点写回到达，并验证正文、标题和其他助手不变。补已加载与未加载会话共存、切助手后重新冻结、文件模式与普通模式互不覆盖的测试。保留 `MemoryAnchorWiringTest` 和 `ChatGenerationRequestFactoryTest` 对生成时冻结顺序的约束。

**阶段复核**　7 个公开入口只保留委托，3 个仓库从门面移除，新增 2 个业务依赖，构造参数由 20 降至 19。核对 [AppModule](../../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt) 和实际解析结果。若业务仍需反向持有服务，或总工厂开始承接上述业务判断，暂停下一批并重新划界。

## 4. 第二、三阶段职责与验收

P17–P19 的实现及验证见第 8 节。P20、P21a 的实现及验证见第 9 节。P21b 的流式事件边界和退出路径验证见第 10 节。

| 批次 | 迁出目标 | 需先证明的行为 |
|---|---|---|
| P17 会话字段 | `ConversationMetadataEditor` 接管标题、置顶、注入、目标、工作目录、上游配置、记忆开关、隐藏及两种导出配置。共用 `ChatSessionStore.updateMetadata` | 活跃会话从锁内最新值生成更新，先更新内存再持久化。统一元数据入口在会话未加载时读库，缺失时无操作。记忆开关保留原有的 `currentConversation` 群聊检查，该检查可能创建占位会话。保留各字段的单列写入。系统提示词单独保留在门面，空白归一化后只有更新 0 行且内容非空才 `force = true`，不为此扩大会话接口 |
| P18 消息翻译 | `MessageTranslationController` 接管开始、流式回调、清除和报错。先抽出按消息 ID 写入可空翻译值的纯函数，覆盖所有节点中的候选 | 只取文本段，空文本直接返回。保留 IO 启动、动态资源字符串、加载提示、最后回调与最终保存顺序。失败清空再报告。手动清除保持原来的内存更新语义，不在本批改变取消处理或并发策略 |
| P19 历史加载 | `ConversationHistoryLoader` 接管初始化、后台加载、稀疏路径选取、节点合并及树信息读取。保留 `initializeConversation`、`ensureConversationLoaded` 两个语义不同的入口 | 页面初始化允许按条件同步当前助手。后台加载只读库，不创建缺失记录，不覆盖生成中或有排队消息的现场。稀疏补载从最新值合并、按 ID 去重、按摘要排序。全量加载保留生成守卫。LAN 刷新独立保留前后两次生成检查 |
| P20 审批 | 单项、批量和 Phone Use 的消息变换集中在 `ChatToolApproval` 文件。批量批准通过回调在原遍历位置设置回合授权。定时记忆审批沿用现有桥接。等待前任任务、持久化和恢复生成留在门面 | 单项等待前任后重新定位消息、工具序号和工具内容，保留 `cancelPrevious = false`。全批批准有独立的取消路径。超时复查待批状态，定时决策按 owner 隔离，保存完成后按剩余待批项决定是否续跑。群聊恢复原发言者 |
| P21 生成收尾 | P21a 已提取消息投影和失败草稿标注。P21b 提取流式消息合并、通知更新和结束预览。保留一个可读的 `handleMessageComplete` 编排入口 | 对正常、空回复、半截失败、OOM、群聊预算取消、用户停止与保存失败分别断言事件、保存次数、队列和辅助任务。缺少任一路径的行为证据时，不移动协程边界 |

P17 后检查 [ConversationRouteMetadataWriteBackGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/web/routes/ConversationRouteMetadataWriteBackGuardTest.kt)。它目前直接检查三个门面方法内的仓库调用，届时应分别验证路由到门面、门面到编辑器、编辑器到单列原语。同步保留 `TitleWriteBackSourceGuardTest` 对标题与建议回写的约束。禁止将所有文件拼接后仅判断字符串存在。

## 5. 暂留在同一处的顺序契约

这些是各批次都必须守住的边界。若修改需要越过它们，应另开行为变更或架构评审。

| 场景 | 必须保持 |
|---|---|
| 会话与保存 | [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) 持有每个会话的状态和互斥锁。保留同步创建、发布、引用计数及空闲释放。普通更新检查附件及草稿引用，流式更新跳过清理。保存保留空新会话短路、删除节点收藏、更新内存、插入或更新数据库的顺序 |
| 轮次开始与结束 | 当前三个文件合计 5 个 `beginNewTurn`，分别为发送、群聊请求、工作区续跑、重生成和继续。群聊另有 2 个 `beginGroupSpeakerTurn`。保持任务启动前登记所属轮次，审批续跑不另开轮次。生成结束按条件暂停队列、处理语音等待者，再派发队列、通知、按条件预压缩 |
| 准备生成 | `prepareBase` 在当前异常捕获范围外。其后依次为 `preparePreCompression`、按条件自动压缩、重新获取会话、`prepareContext`。先登记当前回复并清旧恢复快照，后读取可能挂起的文件锚点。历史重生成与群聊的压缩、通知和轮中引导开关分别保持 |
| 流式与退出 | 保留 Main.immediate 和结构化协程范围。合并未送达片段，完成回调先恢复中断流，再结束思考、移除空候选、发结束事件。检查点正常等待，异常在不可取消区取消并等待后重抛。失败兜底事件与完成事件不能擅自去重。群聊预算取消向上抛，半截失败保留草稿，OOM 暂停队列。正常结束先尝试保存，单聊再启动标题和建议 |
| 停止与删除 | 手动停止、即时发送、群聊删除共用非重入的 `immediateSendMutex`。已持锁路径直接调用 `stopGenerationLocked`。保持会话身份与删除检查，暂停队列、按需交接、取消并等待、恢复工具和流式内容、处理剩余待批项、按条件保存。删除路径不回写已删会话 |
| 后台投递 | 继续由 [WorkspaceNoticeInbox](../../../app/src/main/java/app/androidrik/rikkahub/service/WorkspaceNoticeInbox.kt) 和既有投递逻辑处理。保留投递标记与父会话更新的同一数据库事务。工作区续跑沿用锁内判断、登记轮次、注册惰性 Job、再启动的顺序 |

## 6. 实施和验收

1. **先固定旧行为。** 每批先写注明本稿批次号的特征测试并在旧实现运行。纯计算用输入和预期值，涉及仓库、协程或通知的路径用顺序记录、可控挂起与真实 Room 分别覆盖。已有 `ChatServiceDeviceTest` 覆盖依赖解析、共享任务取消、本地消息保存与世界书写入，不能代替迁移和冻结场景。
2. **再按批次迁移。** 先移纯逻辑，再将原入口改成薄委托。保持包名、参数、异常、日志、提示词、消息顺序、协程调度器、事务和锁范围。一次只处理一个业务范围，独立提交、可独立回退。发现既有缺陷单独记录，修复另批处理。
3. **验证接线。** 用生产 Koin 模块分别覆盖先解析业务组件与先解析服务，检查无构造环、共享实例相同。门面委托测试和组件行为测试同时保留。重点复核 `ChatServiceModuleTest`、`ChatServiceLifecycleWiringTest`、`ChatTurnWiringTest`、`StopGenerationRecoveryGuardTest`、`TurnBackgroundTaskCancelGuardTest` 和 `ScheduledCancelIsolationGuardTest`。
4. **每批检查。** 运行相关 JVM 测试、`python -X utf8 -B scripts/audit_ime_trap.py`、`git diff --check`。第一阶段收口运行 `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin`，再运行长文件与文档审计。报告实际行数、直接依赖、剩余业务规则及新增组件大小，不以单文件达标替代行为验收。
5. **真机复核。** 使用 `-PnativeIsolatedTests=true`，核对包名，等待应用启动完成再访问 Koin。用随机会话、测试助手及临时文件夹，清理本次夹具。先明确加载目标会话并断言助手身份，再发送本地消息。复跑聊天服务与草稿用例，补 P15、P16 的进程重启后重开会话的验证。独立 runner 不可用时可参照已有同包隔离宿主，报告实际运行方式和遗漏场景。

## 7. P15、P16 实施结果

| 范围 | 实现与测试 |
|---|---|
| P15 | 五个公开方法委托给 `ConversationOrganizer`。通过 `ConversationOrganizationStore` 分离仓库访问，沿用每批一次的文件夹解析器。[迁移测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ConversationOrganizerTest.kt) 固定跨批解析、逐条写入、中途失败和删除顺序 |
| P16 | 两个公开方法委托给 `ConversationAnchorManager`。普通和文件记忆共用 `refreshAnchorSnapshots`，只在调用期间传入实时会话视图。[刷新测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ConversationAnchorManagerTest.kt) 验证挂起期间的最新正文与标题、助手隔离及写入失败的中止行为 |
| 装配 | 两个组件在 `ChatServiceModule` 注册，复用延迟的 `ChatSessionStore`。总工厂仍负责原有六个组件。各组件不持有 `ChatService`，门面不再直接持有文件夹、普通记忆和文件记忆仓库 |
| 设备 | [会话管理用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ConversationManagementDeviceTest.kt) 使用隔离包与真实 Room。应用启动和设置加载各自等待完成后再创建临时助手和会话 |

P15、P16 保留 110 个公开方法，生成、停止、删除互斥和流式保存范围未迁移。

### 2026-12-16 验证记录

- 迁移前在原入口运行 28 项定向 JVM 测试和 8 项隔离真机测试。P15 单独完成时，40 项定向 JVM 测试通过。
- P15、P16 完成后，Debug 构建、Android 测试编译及全量 JVM 回归通过。602 份 XML 共 4,736 项，4,734 项通过，2 项跳过，0 失败。跳过项来自 `PurgeCausalityExperimentTest` 和 `StorageUsageManagerTest`。初次并行构建耗尽主机内存，串行重跑时工作区并发测试 15 项全部通过。
- 小米 23076RA4BC，Android 15，使用 `app.androidrik.rikkahub.nativeverification.debug` 同包测试宿主。独立构建目录重新打包并核对 DEX 后，聊天服务 3 项、草稿 3 项、会话管理 2 项全部通过。会话管理单独冷启动复跑 2 项通过。设置夹具须先等待 `SettingsStore.awaitLoaded()`，仅等待应用启动可能导致临时助手写入被跳过。
- 临时宿主另做跨进程检查。先迁移会话并冻结空记忆，再强制停止隔离应用，由不同 PID 加载同一条记录。目标助手、目标文件夹名称及归属、普通锚点空串、文件锚点 null 全部符合预期，随后清理夹具。该检查独立于上述 8 项常规用例。
- IME 审计 A 和 A' 均为 0，文档审计 L、P、N 均为 0。长文件审计仍命中 58 个文件，46 个待裁决。两个新组件分别为 140、97 行。

## 8. P17–P19 实施结果

| 范围 | 实现与测试 |
|---|---|
| P17 | [ConversationMetadataEditor](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationMetadataEditor.kt)（116 行）接管十个字段入口。复用现有会话锁和分列持久化。[Web 写回测试](../../../app/src/test/java/app/androidrik/rikkahub/web/routes/ConversationRouteMetadataWriteBackGuardTest.kt) 分别检查路由、门面和编辑器。系统提示词更新 0 行后的强制保存保留在门面 |
| P18 | [MessageTranslationController](../../../app/src/main/java/app/androidrik/rikkahub/service/MessageTranslationController.kt)（66 行）复用应用协程域、动态文案和错误流。[翻译测试](../../../app/src/test/java/app/androidrik/rikkahub/service/MessageTranslationControllerTest.kt) 用可控回调验证分支、文本筛选、更新期间标题变更及失败清理 |
| P19 | [ConversationHistoryLoader](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationHistoryLoader.kt)（140 行）接管六个入口。[历史加载测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ConversationHistoryLoaderTest.kt) 覆盖按激活路径取页、合并去重、生成与排队期间的空占位保护。LAN 刷新仍独立执行两次生成检查 |

相对 `280567d05d`，门面减少 240 行，保留 110 个公开方法。三个组件由 Koin 直接注入，共用原有会话代理。这样每项业务都有独立的依赖声明，代价是门面的构造参数从 19 个增加到 22 个。`ChatCoordinatorFactories` 仍有 17 个构造参数，没有增加生命周期回调。

### 2026-12-16 验证记录

- 迁移前在隔离真机上运行 [会话操作用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatConversationOperationsDeviceTest.kt)，4 项通过。覆盖十个字段入口和系统提示词空值、群聊记忆限制、清除指定候选译文、按压缩边界补载和恢复全量历史。迁移后在原用例中追加群聊初始化不切换助手、后台加载缺失记录不创建占位两项断言。
- 迁移后 14 组定向 JVM 测试共 78 项通过。Debug 构建、Android 测试编译及全量 JVM 回归通过。604 份 XML 共 4,743 项，4,741 项通过，0 失败，2 项跳过，仍为 `PurgeCausalityExperimentTest` 的三组实验与 `StorageUsageManagerTest` 的目录符号链接用例。
- 与 `280567d05d` 对照，公开方法名称、参数和默认值保持一致。`handleMessageComplete`、`stopGeneration`、`refreshLanConversations`、`saveConversation`、`setConversationSystemPrompt` 的实现未改动。
- 小米 23076RA4BC，Android 15。核对隔离包 `app.androidrik.rikkahub.nativeverification.debug`、测试目标和 DEX 后，使用同包宿主运行 12 项，全部通过。会话操作 4 项、聊天服务 3 项、草稿 3 项、会话管理 2 项。强制停止隔离应用后，单独复跑会话操作 4 项通过。真机覆盖清除译文，翻译流使用 JVM 可控回调，未调用线上翻译服务。
- 临时宿主分别在两次冷启动后先请求业务组件或先请求服务，两次检查均通过。三个组件均与门面实际注入的实例相同，且共享 `ChatSessionStore`。翻译控制器复用同一 `ChatErrorReporter` 和文案实例。这两项临时检查不计入常规 12 项。
- IME 审计 A、A' 均为 0。更新注入字段的过期行号引用后，文档审计 L、P、N 均为 0。长文件审计命中 58 个文件，46 个待裁决，`ChatService` 继续标记为拆分。

## 9. P20、P21a 实施结果

相对 `ac125899d2`，`ChatService` 由 2,582 行缩至 2,449 行，公开方法仍为 110 个。两个文件只处理一次调用内的消息变换，无需扩展 Koin 或 `ChatCoordinatorFactories`。定时记忆审批桥接、Phone Use 超时复查、停止恢复和保存实现均未移动。

### P20 工具审批

[ChatToolApproval](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatToolApproval.kt)（121 行）保留三种不同的操作范围。

- 单项审批先在激活路径捕获唯一目标，等待前任后重新按消息 ID、工具序号和内容校验。通过校验后使用最新树中的工具实例，以引用身份匹配待修改的 part。回答优先于普通批准，跳过则写入原有合成结果。
- Phone Use 的回合授权和拒绝覆盖整棵树，包括未选候选中的同类待批项。已执行工具与其他工具保持不变。单项审批保存后只检查激活路径是否仍有待批项。
- 批量批准先处理定时记忆专用路径，常规路径取消前任并批准整棵树的待批项。发言者取自变更前激活路径的最后一条待批消息。批量遍历每次遇到待批 Phone Use 时，通过同步回调设置原会话的回合授权。没有待批项时不保存、不续跑。

[决策测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatToolApprovalTest.kt) 覆盖内容变化、等值新实例、工具序号、分支、跳过和群聊发言者。[接线测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatApprovalWiringTest.kt) 约束等待、取消、保存、让出主线程、恢复和完成事件的顺序。

### P21a 生成结束时的消息变换

[GenerationMessageProjection](../../../app/src/main/java/app/androidrik/rikkahub/service/GenerationMessageProjection.kt)（25 行）负责收尾各候选的思考计时和标注末条助手草稿。门面在恢复中断流后取得最新会话，收尾后再读取回复 ID。内存写入使用清理空候选后的结果，通知预览仍取清理前的快照。半截失败仍先逐条收尾思考并转换内嵌图片，再标注草稿、读取最新会话、合并、保存。

[消息变换测试](../../../app/src/test/java/app/androidrik/rikkahub/service/GenerationMessageProjectionTest.kt) 覆盖未选候选、已完成的思考、空回复及末条非助手消息。[退出路径顺序测试](../../../app/src/test/java/app/androidrik/rikkahub/service/GenerationCompletionWiringTest.kt) 覆盖取消、失败兜底、OOM 暂停队列和保存失败后的辅助任务顺序。

### 验证记录

- 拆分前，13 组定向 JVM 测试共 84 项通过。[隔离审批用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatApprovalDeviceTest.kt) 在原实现上 4 项通过。使用真实 Room 和临时群聊，故意省略发言者，在工具批准持久化后触发群聊恢复校验，避免调用模型或实际执行工具。
- 拆分后，Debug 构建、Android 测试编译和全量 JVM 回归通过。608 份 XML 共 4,756 项，4,754 项通过，0 失败，2 项既有跳过（`PurgeCausalityExperimentTest` 和 `StorageUsageManagerTest`）。新增的 13 项包括 7 项消息变换行为测试和 6 项调用顺序检查。
- IME 审计 A 和 A' 均为 0，文档审计 L、P、N 均为 0，长文件审计仍命中 58 个文件，46 个待裁决。
- 小米 23076RA4BC，Android 15。核对包名、测试目标及新类的 DEX 定义后，安装隔离包 `app.androidrik.rikkahub.nativeverification.debug`。同包宿主运行 16 项，全部通过（审批 4 项、会话操作 4 项、聊天服务 3 项、草稿 3 项、会话管理 2 项）。强制停止隔离应用后，4 项审批用例单独复跑通过。

## 10. P21b 流式消息和通知

[ChatGenerationStream](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationStream.kt)（71 行）在每次收集开始前创建。通过 `ChatSessionStore` 读写最新会话，回复 ID 和通知归属仍从本次生成的 `ConversationSession` 取得。处理器不启动任务，构造参数不接收 `ChatService` 实例或 Koin 容器。与 `e58e594c66` 对比，门面减少 43 行，保留 110 个公开方法和 22 个构造参数。

| 入口 | 保留的时序 |
|---|---|
| `onUndelivered` | 合并取消时未送达的尾部快照，只更新内存。跳过记忆同步、检查点和通知 |
| `onChunk` 消息 | 读取最新会话、合并、流式更新。按需同步定时记忆证据，增量用合并后激活路径，全量用原消息列表。随后登记回复 ID、调度检查点、尝试发送更新事件 |
| `onChunk` 提示 | 终止类提示先抑制当前作用域的工作区通知再上报。输出缩减提示只上报 |
| `finish` | 门面先恢复中断流。处理器收尾思考并清理空候选，通过常规更新入口发布，按需回调空回复提示，返回摘除前快照的预览。门面保留群聊取消时的提示判断及可挂起的结束事件发送 |

`ChatService` 仍负责 `Main.immediate`、结构化协程范围、生成请求、合并窗口、收集耗时记录和检查点生命周期。正常路径等待写入，异常路径在不可取消区取消并等待后原样抛出。失败兜底事件、预算取消、草稿、队列、最终保存与辅助任务没有迁移。

[处理器行为测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationStreamTest.kt) 覆盖挂起的记忆同步、全量与增量、空增量、未送达尾部、通知作用域、空候选和失败前最后一条快照。[真机流式用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/service/ChatGenerationStreamDeviceTest.kt) 使用隔离应用和内存提供商，在首段更新后放行或手动停止，通过实际事件总线和 Room 核对结果。

### 退出路径验证

在迁移前后分别从当时的 `ChatService` 取出生成流收集、检查点等待、成功与失败分支、停止后保存的代码段，编译为临时 JVM 测试。使用可控 Flow、真实消息合并和会话队列，以记录器代替应用事件、保存、通知抑制和辅助任务启动。手动停止模拟暂停队列、取消并等待，再运行中断恢复及停止保存。OOM 为主动抛出的异常，保存失败为写入回调抛错。此测试不覆盖整机内存耗尽、真实数据库故障或全部停止交接流程。

以下记录只列结束事件，所有场景此前都有一次更新事件。空串与 null 的通知含义不同。保存次数指尝试次数，辅助任务指启动请求。

| 场景 | 结束预览顺序 | 保存 | 队列暂停 | 标题和建议 |
|---|---|---:|---|---|
| 单聊正常 | 正文 | 1 | 否 | 依次启动 |
| 群聊正常 | 正文 | 1 | 否 | 无 |
| 空回复 | 空串 | 1 | 否 | 依次启动 |
| 半截失败 | 正文 → null | 1 | 否 | 无 |
| 模拟 OOM | 正文 → null | 0 | 是 | 无 |
| 群聊预算取消 | 正文 → null，随后向上抛出 | 0 | 否 | 无 |
| 手动停止 | 恢复的尾部 → null | 1 | 是 | 无 |
| 正常保存失败 | 正文 | 1 | 否 | 报错后依次启动 |
| 草稿保存失败 | 正文 → null | 1 | 否 | 报错后结束 |

### 验证记录

- 拆分前 29 项定向 JVM 测试通过，包含 9 项临时退出路径验证。拆分后对比两次输出，9 条路径的事件顺序与预览、保存尝试次数、队列暂停状态和辅助任务记录一致。
- Debug 构建、Android 测试编译和全量 JVM 回归通过。常规测试 4,763 项，4,761 项通过，2 项既有跳过，0 失败。新增的 7 项处理器行为测试均通过。包含临时验证时，610 份 XML 共 4,772 项，4,770 项通过，2 项跳过。临时验证取自当次源码，不计入后续默认测试数量。
- IME 审计 A 和 A' 均为 0，文档审计 L、P、N 均为 0。长文件审计命中 58 个文件，46 个待裁决，`ChatService` 保留拆分标记。
- 小米 23076RA4BC，Android 15。核对 DEX、包名及测试目标后，在 `app.androidrik.rikkahub.nativeverification.debug` 同包宿主上运行 18 项联合测试，全部通过。强制停止隔离应用后，2 项流式测试单独复跑通过。内存提供商发出首段后挂起，收到真实更新事件后分别放行和手动停止。正常路径验证完整回复、预览和队列未暂停，手动停止验证首段预览、保留已显示的正文、未写入后半段及队列暂停。未访问线上模型。
