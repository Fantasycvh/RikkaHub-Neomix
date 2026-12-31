# 聊天与设置架构整理规划稿 · 2026-12-13

**2026-12-16 复核**。从 `749381a04c` 到 `1962cc82c5`，P1–P14 已在本地完成。前三轮 P1–P8 的方案与当时的验收数据保留在下文。第四轮及后续修复见[聊天服务实施记录](design-chatservice-responsibility-refactoring-2026-12-13.md)，六个入口的最新行数见[盘点对照表](../verification/longfile-audit-2026-12-13.md)。

## 1. 范围和目标

P1 至 P3 依次执行。P1 和 P2 限于同包已有的独立函数。P3 和 P4 共享聊天 UI 子包，可以分别验收。P5 单独验证持久化兼容性。其余 40 个拆分建议保留为候选。

先在现有 Gradle 模块内明确每份可变状态由谁维护。调用方继续使用原入口，纯计算只接收必要的数据。任何一步如果需要把整个服务、VM、可变会话表或一长串回调传给新文件，就停在此前可独立验证的边界。

| 责任 | 保持原有所有权 | 适合独立维护的内容 |
|---|---|---|
| 聊天页面和 [ChatVM](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt) | 页面持有输入、焦点、导航和弹层，VM 协调草稿与会话操作 | 预览条目、搜索片段、命令条件判断和确认弹层的展示 |
| [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 和 [ConversationSession](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt) | 服务协调会话、队列和持久化，单个会话持有运行状态和取消恢复快照 | 输入和编辑转换、压缩窗口与检查点计算、会话注册与状态观察、轮中压缩、流式检查点与通知 |
| [GenerationHandler](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt) | 生成循环、上下文组装、退出条件及事件发射 | 审批标记、执行候选筛选、批内调度与结果合并 |
| [SettingsStore](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt) | 迁移、更新锁、写事务及内存发布 | 成对的字段编解码 |

[11 月拆分记录](design-longfile-split-refactoring.md)的第 8、10 批已抽出错误报告、提示词检查、重试策略、翻译及预算计算。原计划的会话注册表和生成循环整体拆分曾因回调环及取消时序而暂缓。第二轮将会话集合的维护与观察移出。第三轮沿用原有取消与审批边界，将单轮压缩和工具批次分别拆出。`handleMessageComplete` 仍持有收集与恢复顺序，`runLoop` 仍嵌在 Flow 内，负责执行前后决策。

## 2. 分批方案和验收

### P1 · service · 消息进入会话前的处理

从 ChatService 抽出 `appendMidTurnSteeringMessages`、`preprocessUserInputParts`、`preprocessEditedMessageParts`、`applyEditReasoningRegex` 及其私有长度常量，落在同包 [ChatMessagePreprocessing.kt](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessagePreprocessing.kt)。保留 Kotlin 包名、签名、默认参数和调用点。约 120 行，范围小且可单独验证。队列消费、文件复制、审批、停止恢复和数据库写回留在原处。

- 复用 `RegexEditRunOnEditTest`、`AssistantRegexGoldenEquivalenceTest`、`ReviewGuardRegressionTest` 和 `MidTurnSteeringTest`。先补齐以下未覆盖的组合，再移动。
- 验收普通发送与轮中引导仅处理一次，正则处理后再按 200,000 字符截断用户文本。编辑助手正文与推理分别走原规则，附件、引用、宏解析、预设顺序及空队列行为保持一致。

**复评结果**。P1 完成后服务仍有 5,891 行。第二轮 P6 已把[压缩检查点构造](../../../app/src/main/java/app/androidrik/rikkahub/service/CompressionCheckpointState.kt)与写入分离。保留互斥锁、群聊二次校验、写新检查点 → 裁旧检查点 → 按条件清理前缀 → 更新内存的顺序，以及原有不可取消区间。该项不纳入 P1。

### P2 · data/ai · 工具调用状态

将 GenerationHandler 中 `finalizeToolOutput`、`markPendingApprovals`、`toolsToExecute` 和 `applyToolOutput` 归入同包 [ToolCallUpdates.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolCallUpdates.kt)。保留原常量值和对外入口。审批判定回调有日志副作用，保持调用次数和顺序。P2 保留 `runLoop`、`generateInternal`、串并行边界及预算结算。批次执行在 P8 另行提取。

- 复用 `GenerationToolLoopTest`、`ToolCallIdReuseTest`、`SharedMemorySessionTest`、`StopGenerationRecoveryGuardTest`。用事件序列覆盖自动与待批混合、无头拒绝、空输出、重复 ID、提交后立即取消。
- [正常提交](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationToolExecutor.kt#L291)先合并结果，再同步调用 `onMessagesCommitted`，退出不可取消区间后才发射。保留其他并发路径各自的提交点。
- [停止恢复](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L3483)只为同一消息、相同工具序号且 ID、名称、输入一致的未执行项补回结果。先恢复工具和流式内容，再处理剩余待批项，最后按现有条件落库。验证旧结果及更新的正文不被覆盖。

### P3 · ui/pages/chat · 预览列表

[ChatList](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt) 的预览区约 400 行。先在真机运行搜索和检查点用例，再将 `ChatListPreview`、`PreviewEntry`、高亮、时间格式和检查点卡片归入 [ChatListPreview.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatListPreview.kt)。原入口保持委托，`ChatSuggestionsRow`、普通列表、滚动控制器、现有 [ChatRenderIndex](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRenderIndex.kt) 均留在原处。

- 验收全文搜索和展示截断分开，原生摘要跳到保留窗口首节点，导入检查点跳到自身。边界未加载时不插入虚假卡片。命中项按节点 ID 跳转。
- 复用 `ChatRenderIndexTest`，另补预览专用测试。设备上覆盖深滚动后搜索、清空、压缩、切分支、切换预览、键盘输入。录屏逐帧检查中间位置、焦点和光标，保留异步过滤及已有结果的显示时机。

### P4 · ui/pages/chat · 命令与弹层

[ChatPageContent](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt#L597) 仍维护输入状态。复用现有 [SlashCommandParser](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/completion/SlashCommandParser.kt)，只从 `executeSlashCommand` 抽出重试、继续、停止的目标选择与条件判断。保留清空输入、弹窗、VM 调用和导航的原始顺序。删除与凭据确认弹层独立接收数据和回调，页面继续持有确认状态。

- `SlashCommandParserTest` 只作为解析基线。补测生成与压缩并存时优先停止生成、有后续消息时重试先选范围、含服务端工具时无法继续、失败时输入保留规则。
- 复用 `ChatMessageEditGuardTest` 和草稿生命周期测试。设备检查输入法组合输入、附件、技能与凭据确认、返回页面后的草稿。保留原有稳定输入宿主和单向写回。

### P5 · data/datastore · 设置读写

[PreferencesStore](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt#L244) 的实际类名为 `SettingsStore`。先选自动标题与建议的模型、开关、提示词作为样本，读写两端一起验证。保留 `SettingsStore` 的键定义和入口，以及 [updateLocked](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/PreferencesStore.kt#L801) 内的校正、注册前回调、单次 `dataStore.edit` 和成功后发布。为保留交错的翻译及生图字段顺序，成对移动整个编解码函数体。

- 先核对 [SettingsFieldGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/data/datastore/SettingsFieldGuardTest.kt)、`TitleSettingWiringTest`、`PreferencesStoreTest` 与 `SettingsThreadingWiringTest`。字段守护必须继续分别验证写入和读取路径，保留遗漏字段时测试会失败的能力。
- 验收缺键默认开启、显式关闭、空模型清除旧键、旧备份往返、并发更新不丢字段、写失败不发布新内存态。若试点只增加逐字段转发，保留现状。

### P6 · service · 检查点与会话管理

[窗口与预览](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationCompressionPlan.kt)共享预览和执行的切分规则。检查点构造和裁剪后的会话投影单独计算。[会话注册表](../../../app/src/main/java/app/androidrik/rikkahub/service/ConversationSessionRegistry.kt)负责插入、空闲清理与观察流。保留 ChatService 入口、原同步锁、初始化回调和队列调度。压缩阶梯、群组校验、数据库写入、裁剪、内存更新、通知和不可取消区间均原地保序。

- 用分支与导入摘要验证路径、指纹、序号和消息数，检查裁剪后保留最新会话属性。
- 验证重复获取、使用中保护、空闲清理、任务与悬浮状态观察，以及完成回调顺序。

## 3. 依赖关系的后续整理

在 app 主源码目录按显式 import 统计，6 个 data 文件引用 service，2 个引用 ui。这个口径不含全限定名、运行期注入或其他模块，不能据此推断 Gradle 依赖环。建议将下列变更与纯搬运分开评审。

| 现有依赖 | 后续可选方向 | 保留条件 |
|---|---|---|
| [DefaultProviders](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DefaultProviders.kt) 直接构建 Markdown 描述，[SkinPackageStore](../../../app/src/main/java/app/androidrik/rikkahub/data/files/SkinPackageStore.kt) 直接更新 UI 主题注册表 | 优先确认提供商描述的类型约束，再考虑由 UI 渲染。皮肤安装结果与预设注册分开评估 | 预设身份、资源语言、字体路径、安装失败回滚一致 |
| [NoticeDelivery](../../../app/src/main/java/app/androidrik/rikkahub/data/task/NoticeDelivery.kt#L102) 接收完整会话，[TaskCenter](../../../app/src/main/java/app/androidrik/rikkahub/data/task/TaskCenter.kt) 依赖运行器 | 优先隔离通知正文与预算判定，运行协调保留一处 | Main 线程检查与内存追加之间不可挂起，保留防重复投递和失败恢复 |
| [ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt#L127) 与子代理运行器相互需要 | 延续现有延迟解析，将工具段构建和最终装配分开 | 不引入构造环，不改变同名冲突决策、声明顺序及审批范围 |

## 4. 开工与复核

1. 确认范围和方案后才更新[裁决台账](../../../scripts/longfile_decisions.json)。每次只处理一个子包，独立提交。新增行为测试标注本稿批次与台账路径，先在原实现运行，再做纯搬运。
2. 以 `app/src/test` 中非整行注释的文件名引用粗筛，分别有 18、6、0、3、5 个测试文件提到 P1 至 P5 的原文件名。逐个核对源码断言。仅在目标确实迁移时调整路径，保持顺序、字段和异常分支的断言强度。
3. 每批运行相关单测、应用单测、IME 审计、构建与长文件复盘。UI 批次另做设备验收。记录改动行数、调用方变化、测试结果和未覆盖场景。若需要改提示词、日志、协议、排序或行为，另开修复批次。
4. 复盘时比较入口的新增职责、状态写入点及跨层依赖，再看行数。若独立测试能力没有改善且调用更复杂，停止扩大拆分。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
python scripts/audit_ime_trap.py
python scripts/audit_longfile.py --threshold 801
python scripts/audit_docs_status.py --strict
```

首轮设备测试使用独立包名，构建参数为 `-PlongTextBaseline=true`，入口为 `LongTextBaselineRunner`。

## 5. 首轮验证记录 · 2026-12-13

| 批次 | 原文件行数变化 | 独立文件 | 本地提交 |
|---|---:|---|---|
| P1 | 6,022 → 5,891 | ChatMessagePreprocessing.kt（138 行） | `664af12842` |
| P2 | 2,855 → 2,750 | ToolCallUpdates.kt（110 行） | `1edfdd54da` |
| P3 | 1,581 → 1,155 | ChatListPreview.kt（467 行） | `296261ca02` |

三个入口合计减少 662 行。新文件有独立包声明、导入和注释，项目总代码量没有减少。三个入口都仍超过 800 行。审计共命中 58 个，49 个待裁决、6 个 keep、3 个 split。与基线逐段比对，迁移函数体一致。预览函数由文件私有变为模块内可见，调用点不变。

- 拆分前、P1 后、P2 后分别执行 11 个测试类的 80 项定向单测，全部通过。P3 后运行应用 Debug 完整单测，4,650 项中通过 4,648 项，跳过外部因果实验和平台符号链接用例，失败 0 项。常规 Debug APK 与 AndroidTest APK 构建成功。
- 三批 IME 审计结果一致，A 和 A' 均为 0，非阻断告警 B 1、C 39、E 29、G 1。文档审计 L、P、N 均为 0。
- 设备为 23076RA4BC，Android API 35。独立测试 APK 注册成功后目标进程仍报 `Unable to find instrumentation info`，未执行用例。改用本地临时 Gradle 初始化脚本，将同一份测试、`BaselineTts.kt` 和 `LongTextBaselineRunner.kt` 加入隔离 Debug 的 Kotlin 源集，让运行器与受测应用共用 `app.androidrik.rikkahub.longtextbaseline.debug`。测试使用空 Application、内存数据库和固定消息，未安装到正常用户包。系统阻止后台启动时，通过 ADB 将已有测试页移至前台。
- [预览设备用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/ChatLazyRenderingInstrumentedTest.kt)在 P3 前后均通过。覆盖深滚动、分段输入、搜索第 400 字符以后的文本、焦点、清空、原生和导入检查点的跳转回调、失效边界以及两种列表模式互切。另抽查录屏，退出预览时键盘收起，列表位置随之调整。测试连续触发三个回调后再切换普通模式，未逐项验证每个目标在真实聊天页面的最终像素位置。
- 相邻分支用例最初因硬编码 `Next` 和 `Prev` 无法定位已本地化按钮。改用当前资源键后，真机通过 `canSwitchBackFromEmptyHistoricalCandidate` 及预览用例。保留版本序号、空白回复的用量显示和原回复恢复断言。

## 6. 第二轮验证记录 · 2026-12-13

| 批次 | 原文件行数变化 | 独立文件 | 本地提交 |
|---|---:|---|---|
| P4 | 1,946 → 1,881 | [ChatSlashCommandPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatSlashCommandPolicy.kt)（36 行）、[ChatConfirmationDialogs.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfirmationDialogs.kt)（80 行） | `d9f837d0fd` |
| P5 | 1,508 → 1,004 | [SettingsPreferencesCodec.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/SettingsPreferencesCodec.kt)（522 行） | `30f6f1b463` |
| P6 | 5,891 → 5,793 | ConversationCompressionPlan.kt（57 行）、CompressionCheckpointState.kt（62 行）、ConversationSessionRegistry.kt（85 行） | `19b04fa5fa` |

三个入口共缩短 667 行，均仍超过 800 行。没有变更 Gradle 模块或外部调用入口。审计仍命中 58 个，47 个待裁决、6 个 keep、5 个 split。拆分后的单独文件均低于阈值。

- P4、P5 每批 86 项定向单测通过。设置读写和删除标记处理逐段对比过原实现，仅缩进、函数边界和返回形式有变化。字段守护分别读取编码、解码实现，并检查原入口的委托。
- 设备使用 23076RA4BC 的隔离包 `app.androidrik.rikkahub.refactorverification.debug`。临时 Gradle 初始化脚本把运行器和测试放入同一个 Debug APK，使用真实应用、临时设置文件与本机模拟流式回复。常规构建不含这个运行器配置。
- [聊天命令真机用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/ImeChatPageDeviceAcceptanceTest.kt)拆分前后通过。涵盖键盘打开、取消凭据确认、保存笔记、继续命令被拒后保留输入、重试及停止。首次基线测试在历史消息加载前读取了计数，已改为等待历史记录就绪。
- [设置事务真机用例](../../../app/src/androidTest/java/app/androidrik/rikkahub/data/datastore/SettingsTransactionInstrumentedTest.kt)拆分前后通过。并发更新标题与建议提示词后，注入无法序列化的数值，确认两字段均保留，且失败的修改没有进入内存或持久化读回结果。

- P6 先运行原实现的压缩提交与会话生命周期顺序断言，再验证分支路径、导入摘要计数、序号接力、并发元数据、待审批可见性、引用和排队保护、活跃任务取消。补充分离窗口计划时，在迁移前后检查预览和执行共用同一切分入口。最终定向测试共 170 项通过。
- 最终隔离版在同一设备通过 6 项测试。除命令与设置事务外，[草稿生命周期](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/ChatDraftLifecycleTest.kt)的临时副本仅替换了允许的隔离包名，验证离开后重开、撤销和编辑草稿附件保留。另验证快速与延迟流式回复时关闭键盘、列表定位和下一轮发送。完成后已卸载本轮临时验证包。未在设备上逐项操作技能、分支删除确认、中文输入法候选组合或真实远端压缩请求。
- 三批 IME 审计均为 A 和 A' 零命中，告警 B 1、C 39、E 29、G 1。将[酒馆正则设计稿](../drafts/design-tavern-regex-parity.md)的越界引用改指实际输入预处理函数，严格文档审计 L、P、N 均为 0。
- 常规 Debug 应用单测共 4,666 项，通过 4,664 项，失败 0 项。跳过项与首轮一致，分别为外部因果实验和平台符号链接测试。Debug 应用和 AndroidTest APK 构建成功，常规应用包名为 `app.androidrik.rikkahub.debug`。

## 7. 第三轮方案与验收 · 2026-12-13

用户确认继续整理 handleMessageComplete 与生成循环。范围限定在 service 和 data/ai 两个现有包，按 P7、P8 顺序执行，分别独立提交。公开入口、提示词、日志、模型参数和持久化结构保持不变。

- P7 从 handleMessageComplete 拆出每轮压缩状态与超窗恢复、通知处理和流式检查点。群聊和重生成的禁用条件、先落库后更新、流结束时的快照恢复、消费通知前的抑制和异常退出时不可取消的清理继续保序。验证同回复去重、压缩失败恢复、取消传播、流式节流及结束顺序。
- P8 从 runLoop 提取工具批次执行。请求、审批筛选、群聊权限、退出条件、压缩、引导和主备模型切换留在循环中。验证同批去重与审批恢复、并发上限、冲突排空、预算结算、先提交再发射、取消和停止结果恢复。
- 先在现状运行新增特征用例和既有生成循环测试。迁移后跑定向和完整 Debug 应用单测、构建、IME 审计、长文件及文档审计，核查旧源码断言的路径和覆盖面。

## 8. 第三轮验证记录 · 2026-12-13

| 批次 | 原文件行数 | 核心方法行数 | 新文件 | 本地提交 |
|---|---:|---:|---|---|
| P7 | ChatService.kt 5,793 → 5,492 | [handleMessageComplete](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L1957) 871 → 604 | [TurnCompression](../../../app/src/main/java/app/androidrik/rikkahub/service/TurnCompression.kt) 167 行、[ChatGenerationNotices](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationNotices.kt) 147 行、[StreamCheckpointWriter](../../../app/src/main/java/app/androidrik/rikkahub/service/StreamCheckpointWriter.kt) 82 行 | `afffed367b` |
| P8 | GenerationHandler.kt 2,750 → 2,249 | [runLoop](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt#L529) 1,446 → 964 | [GenerationToolExecutor](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationToolExecutor.kt) 624 行 | `39ff5b6df1` |

两个入口文件共缩短 802 行。工具执行器每次模型尝试创建一次，复用原来的护栏与预算对象。每一步创建新的批次，去重表、并发队列、提交快照、输出预算预留仅在该批内有效。提前停止、等待审批、轮中压缩、引导、备用模型切换都保留在原循环。每个批次使用的消息预算和压缩触发判定共用同一窗口投影。

- 拆分前 342 项定向单测通过，P7 和 P8 拆分后各 347 项通过。对原实现和迁移结果逐段核对，工具执行、结果提交、冲突时刷新并发队列、批次预算结清顺序一致。处理压缩预算时保留同一窗口和溢出淘汰规则。未修改外部调用方。
- [服务层特征测试](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatTurnWiringTest.kt)核对流的提交、恢复和取消顺序。[压缩测试](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnCompressionTest.kt)覆盖同回复失败后跳过、首次检查仍超窗、保护用户输入及后续消息、恢复旧状态和取消传播。[检查点测试](../../../app/src/test/java/app/androidrik/rikkahub/service/StreamCheckpointWriterTest.kt)验证写入不重叠、节流与取消清理。[真实生成循环单测](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/GenerationToolLoopTest.kt)用模拟提供商验证重复调用复用、串行屏障、先保存再发射。
- 23076RA4BC 使用上一轮相同隔离包与临时运行器，运行 [ToolCallCompatDeviceTest](../../../app/src/androidTest/java/app/androidrik/rikkahub/data/ai/ToolCallCompatDeviceTest.kt) 的四个用例及 [ImeChatPageDeviceAcceptanceTest](../../../app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/ImeChatPageDeviceAcceptanceTest.kt) 的命令停止与快慢回复两个用例，6 项通过。工具用例的临时副本仅调整隔离包名校验。测试使用模拟流和应用私有测试文件。已卸载测试包。未调用真实外部模型或真实 MCP 服务，未在设备上强制制造上下文超窗。
- 两批 IME 审计阻断项 A 与 A' 均为 0，非阻断项 B 1、C 39、E 29、G 1。严格文档审计 L、P、N 均为 0。超过 800 行的文件仍为 58 个，含 47 个待裁决、6 个 keep、5 个 split。新文件均未达到阈值。
- 常规 Debug 全量应用单测 4,676 项，通过 4,674 项，失败 0 项。外部因果实验及平台符号链接测试按条件跳过。新增的并发用例已在全量测试实际执行，验证六个可并行调用最高同时执行四个，下一步重复同一签名仍重新执行。常规 Debug 和 AndroidTest APK 均构建成功。
