# MineChat 第二轮借鉴吸收改进计划设计稿

日期：2026-11-28。状态：draft，待实施。## 〇、拍板记录与报告校准

**用户拍板（2026-11-28）**：
- global 记忆作用域 = 助手级开关门控（核实后确认**已存在**：`Assistant.useGlobalMemory`，`Assistant.kt:69`，`__global__` store 语义 entries/files 双模式已打通——本计划零新增）。
- flow 可视化编排：**搁置**。
- mobile/browser use、A2UI、AppFunctions、Rhino 插件：维持报告的「观察」判定。

**用户拍板（2026-11-29，交互线四问）**：
- 会话级权限三档（plan/guarded/full）：**立项，排在五批次之后，先出设计稿**（动审批管线核心 `ApprovalBaselines`，须设计评审）。
- 会话配置盒：**做薄版**——思考档位 / 工具开关 / 立即压缩三件起步。
- 工具 diff 预览：**覆盖写入类 + shell 命令预览都做**（两种形态）。
- 队列插话：**销项**——插队发送 `ChatInput.onInterruptSendClick` 已有（2026-10-13 拍板语义），MineChat 的入队/停止语义本仓持平偏领先。

**报告「我们现状」列校准（已逐项核实）**：
| 报告声称 | 实况 |
|---|---|
| 缺自动化调度层（§8#1 预估 1-2 周） | 调度层已很厚：5 种 ScheduleType + 多时段 + RandomWindow + MissPolicy + idle 门控 + 乐观锁 sweeper + 交付物闸；真实增量只有 cron 触发/按轮次/事件触发/任务级绑定/插入位置 hook 五件 |
| 压缩无独立模型绑定（§8#4） | 已有 `compressModelId` + refine 回退链 + 手动入口 + UI——**销项** |
| 备份无加密无预览（§8#5） | 已有 AES-256 口令加密 + 导入预览——**销项**（残缺仅 manifest 无设备名） |
| 记忆整顿无用户可见层（§8#2） | file memory 体系成套已有；增量收窄为**别名召回** |
| 会话检索缺跨会话 | `conversation_search` 本就是跨会话全文搜索——**销项** |
| RAG 无溯源 | chunk→documentId/chunkIndex 在 DAO 有、被 `RagRepository` mapNotNull 丢弃——补透传即可 |

许可边界：MineChat 是 AGPL 衍生却闭源分发，**只做功能/设计层吸收，零代码移植**。

---

## 一、批次总览

| 批次 | 内容 | DB | 量级 |
|---|---|---|---|
| 1 | goal 连跑（goal_set/goal_complete 工具 + 轮末自唤醒 + 轮次上限） | 无 | 中 |
| 2 | 定时任务一期：CRON 触发 + 任务级模型绑定 | 82→83 | 中 |
| 3 | 记忆别名召回（entries 模式） | 83→84 | 小-中 |
| 4 | RAG 溯源透传 + source 列 + 向量 TEXT(JSON)→BLOB | 84→85 | 中 |
| 5 | 四小项打包：SSE 分块视图 / workspace grep+glob 工具 / 备用开场白 / 崩溃归档+列表 | 无 | 小×4 |

二期挂账（不在本计划）：自动化事件触发+按轮次触发、任务级预设绑定、RAG ANN 选型、文件记忆 frontmatter 别名、工具搜索 meta-tool（与 senera §7.1 四元工具路线汇合）、SSE 响应体导出、flow 编排（搁置）。交互线三件（权限三档设计稿 / 会话配置盒薄版 / diff+命令预览）2026-11-29 拍板立项，见 §九，排五批次之后。

---

## 二、批次 1：goal 连跑

### 现状
- `Conversation.goal` 已存在（DB v51→52，`""`=未设置，`Conversation.kt:104`，注释语义即「多次自唤醒围绕同一目标」）；`ScheduledTaskEntity.withGoal` + `ScheduledTaskGoalTest` 在档——定时任务已有自唤醒，缺的是**对话内模型自主设目标**。
- `ToolCallLoopGuard`（`data/ai/ToolCallLoopGuard.kt`）三档灵敏度、滑窗 12、优雅停止（`stopNotice` → 结果照常回填 → `GenerationChunk.Notice` 后 break，`GenerationHandler.kt:1229/1610`）；护栏挂 `ConversationSession`（`:115-122`）、`beginNewTurn`（:226）统一重置。
- 生成主循环 `for (stepIndex in 0 until maxSteps=256)`（GenerationHandler:653）：同轮多步工具循环天然支持连跑；轮结束出口在无工具调用分支（:944-971）与 `endTurnAfterTools`（:1622）；`ConversationSession` 有 `messageQueue`（:69）与队列派发钩子。

### 方案
1. **工具**：`LocalTools` 段新增两个工具，开关挂 `LocalToolOption` 新枚举值 `GOAL`（`assistant.localTools` 逐开关装配，`LocalTools.kt:77-116`）：
   - `goal_set(goal: String, max_rounds: Int?)`：写 `Conversation.goal`（走 `ConversationSession.updateMetadataSafely` 单列 UPDATE，`ConversationSession.kt:417`，禁整对象写回）+ 会话内初始化运行态（轮次计数、上限 = `max_rounds ?: 默认 5`）；返回确认文本（含第 0/N 轮）。
   - `goal_complete(result: String)`：清 `Conversation.goal` + 置完成态；结果文本回给模型。
2. **轮末自唤醒**：轮结束出口（无工具调用分支/endTurn）检查会话 goal 运行态：进行中 && 未完成 && 轮次 < 上限 → 注入一条合成续跑消息自派发（复用 scheduled withGoal 的自唤醒派发语义与文案模式「继续当前目标（第 X/N 轮）」）；达上限 → `GenerationChunk.Notice(已达轮次上限，目标挂起)` 并停止续跑（不自动失败，留用户接管）。`turnLoopGate` 与 goal 续跑的互斥关系实现时理清（goal 续跑属受控自唤醒，不走 LoopGate Retry 通道）。
3. **状态渲染**：`ChatStatusDock` 显示「目标进行中 X/N」；续跑消息在消息流可见（合成标记，照 scheduled 注入先例）。
4. **运行态生命周期**：轮次计数挂 `ConversationSession` 内存态（进程死亡即丢，goal 文本已持久化；重启后不自动续跑——可接受，注明）。新用户消息到达视为用户接管，停止自动续跑（`beginNewTurn` 清运行态）。

### 改动面
`ai`/`data/ai/`：LocalTools 注册、GenerationHandler 轮末出口钩子；`service/`：ConversationSession 运行态、ChatService 续跑派发；`data/model/`：LocalToolOption 枚举；UI：localTools 开关 + 状态 dock。测试：工具语义单测、GenerationHandler 续跑/上限 mock 全链路、LoopGuard 互扰测试。

---

## 三、批次 2：定时任务一期（CRON + 任务级模型绑定）

### 现状
- `ScheduleType{ONCE,DAILY,WEEKLY,MONTHLY,INTERVAL}`（`ScheduledTaskEntity.kt:120`）；payload 走 `SchedulePayload` JSON（`ScheduleSpec.kt:20`）；`nextRunAt` 为权威调度字段，`ScheduleMath.advance`（:78）认领推进。
- `CronExpression.parse/nextAfter`（`data/ai/CronExpression.kt`）纯 Kotlin、5 字段、`CronExpressionTest` 在档——**直接复用**。
- headless 派发 `SubagentPreset(modelId = assistant.chatModelId, ...)`（`ScheduledTaskRunner.kt:243-251`）；`SubagentPreset.modelId: Uuid?`（null=跟随对话）——任务级绑定有现成参数口。
- DB v82；nullable ADD COLUMN 走免 spec AutoMigration；任务编辑是整页表单（`ScheduledTaskCreatePage` + `ScheduledTaskForm`，触发类型 `SegmentedPill` :327）。

### 方案
1. **CRON 触发**：`ScheduleType` 加 `CRON`；`SchedulePayload` 加 `cronExpression: String? = null`（ignoreUnknownKeys + 默认值向后兼容）；`ScheduleMath.advance` 加 CRON 分支 = `CronExpression.nextAfter(now)` 严格大于语义；MissPolicy 语义：CRON 下 RUN_LATE/SKIP 等价（错过即跳到下一槽），保存时校验 `CronExpression.parse` 失败即表单报错。UI：SegmentedPill 加 CRON 段 + 表达式输入框（整页表单 IME 安全，`rememberTextFieldState` + 单向同步）。
2. **任务级模型绑定**：`scheduled_tasks` 加列 `model_id TEXT NULL`（AutoMigration 82→83）；`runHeadless` 改 `SubagentPreset(modelId = task.modelId?.let { Uuid.parse(it) } ?: assistant.chatModelId, ...)`；injected 模式不适用（走目标会话助手），UI 上仅 headless 任务显示模型选择。UI：表单加模型选择（整页内用现成 ModelSelector——**弹窗内禁用**，Miffan 坑在档）。

### 改动面
`data/db/entity/ScheduledTaskEntity.kt`、`data/scheduled/ScheduleSpec.kt`（SchedulePayload+ScheduleMath）、`service/ScheduledTaskRunner.kt`、`ui/pages/setting/scheduled/`（Form+CreatePage+DetailPage 展示）。测试：ScheduleMathTest CRON 用例、repository 往返、runner 绑定优先级单测、表单状态测试。

---

## 四、批次 3：记忆别名召回（entries 模式）

### 现状
- global 作用域已存在（`Assistant.useGlobalMemory` + `MemoryRepository.GLOBAL_MEMORY_ID`），注入/检索/工具/UI 过滤点全部摸清——本批不动。
- `MemoryEntity` 无别名字段；召回 = `MemoryRelevance` 词元重叠打分（NFKC + CJK bigram，`MemoryQuery.relevanceOf` :119 只看 content+description，无向量无 FTS）。
- 记忆编辑 UI 是 AlertDialog（`AssistantMemoryPage` entries 分支）——AGENTS.md 规则 3：多字段 AlertDialog 必须 `verticalScroll + imePadding`；规则 4：一律 `rememberPersistedTextFieldState`。

### 方案
1. `MemoryEntity` 加列 `aliases: String = "[]"`（JSON 数组字符串，@Serializable 一致）→ AutoMigration 83→84。
2. `MemoryRelevance.relevanceOf` 把 aliases 并入覆盖度计算文本（别名命中视为强信号：先做并入，加权增益后置观察）。
3. `memory_tool` 的 create/update 动作加可选 `aliases` 参数（上限如 8 条、每条 ≤32 字符）；`searchMemories` 结果无需改（打分已含）。
4. UI：编辑弹窗加「别名（换行或逗号分隔，用于召回）」输入框——`rememberPersistedTextFieldState` + 弹窗内容 `verticalScroll + imePadding`；`audit_ime_trap.py` 必须过。

### 改动面
`data/db/entity/MemoryEntity.kt`、`data/ai/MemoryRelevance.kt`、`data/ai/tools/`（memory_tool 定义）、`AssistantMemoryPage` 编辑弹窗。测试：MemoryRelevanceTest 别名用例、MemoryRepositoryTest 往返、MemorySearchWiringTest 扩展。

文件记忆（frontmatter aliases 解析）挂账二期。

---

## 五、批次 4：RAG 溯源 + source 列 + 向量 BLOB 化

### 现状
- 溯源缺口 = 丢弃不是缺失：DAO 行有 `documentId/chunkIndex`，`RagRepository.searchInKnowledgeBase`（:239-269）mapNotNull 处丢掉，`KbSearchResult`（:318）只剩 kbId/kbName/chunkText/similarity。
- 向量存 `vector: String`（JSON 浮点数组，写入 :203 / 读取 :255-257 逐行 JSON parse，无缓存）；`KnowledgeBaseEntity.dimensions` 只是请求参数。
- `KnowledgeBaseDocumentEntity` 无 source/url（kdoc 明确「不保留对源文件 URI 的依赖」）；`updateKnowledgeBase` 是显式全字段 UPDATE（DAO :34-42，加字段要同步）。
- `RagRepository` **零单测**（仅 TextChunkerTest）；DB 迁移手写样例 `Migration_71_72.kt`（事务 + DatabaseMigrationTracker）；`DatabaseObjectRealSchemaInstrumentedTest` 有 schema 断言。

### 方案（4a/4b/4c 同批同版本 84→85）
1. **4a 溯源透传**：`KbSearchResult` 加 `documentId/documentName/chunkIndex`；检索时一次取文档表建 id→fileName 映射；`search_knowledge_base` 工具返回渲染加「文档： {fileName} · 片段 {chunkIndex}」。
2. **4b source 列**：`knowledge_base_documents` 加 `source TEXT NULL`（设计说明：存**展示用**溯源——URL 或导入说明，运行时不依赖该字段取内容，与 kdoc 决定不冲突）；`importDocument` 写入、文档列表 UI 展示、工具返回附带。
3. **4c BLOB 化**：实体 `vector: String` → `vector: ByteArray`（Room 原生 ByteArray↔BLOB）；手写 Migration：游标遍历旧行 decode JSON → Little-Endian `ByteBuffer` float 字节，批量事务 UPDATE + tracker 包裹（收益：存储约省 60-70%、检索去 JSON parse 换 `ByteBuffer.wrap`）；写入路径 `encodeToString` 改 putFloat 循环。ANN 索引不本批做（选型挂账）。

### 改动面
`data/rag/RagRepository.kt`、`data/db/entity/KnowledgeEmbeddingEntity.kt` + `KnowledgeBaseDocumentEntity.kt`、`data/db/migrations/Migration_84_85.kt`、`data/ai/tools/KnowledgeBaseTools.kt`、AppDatabase 注册。测试：**首建 RagRepository 测试面**（fake DAO 检索路径/溯源字段/阈值过滤）、迁移 androidTest（照 Migration_40_41_Test 模式）、schema 断言同步。

---

## 六、批次 5：四小项

### 5a 请求日志 SSE 分块视图
- 约束：`RequestLoggingInterceptor` 读不到响应体（SSE chunk 切分在 okhttp-sse 库层，旁路）；ai 模块**刻意不打 SSE 全文**（`LogRedaction.kt:34` summarizeSseEvent 只记 chars=N——隐私红线，沿用）。
- 方案：ai 模块 5 个 EventSourceListener 收口处（ChatCompletionsAPI/ResponseAPI/ClaudeProvider/GoogleProvider/InteractionsAPI）统一接一个 `SseTraceRecorder`：每事件记 `(event 名, 序号, 字符数)`，**流结束时** emit 一条新 `LogEntry.SseTraceLog`（url/method/时间/事件摘要列表，cap 200 条 + 截断标记），受 `requestLoggingEnabled` 门控、过 `sanitized()`。common `LogEntry` sealed 加子类（SerialName 判别式，JSON 兼容）。LogPage：`UnifiedLogList` 加卡片类型，详情 sheet 渲染分块列表（对齐 MineChat「event + 序号 + 字符数」三列视图）。
- 测试：序列化兼容、Recorder 聚合/cap、脱敏路径。

### 5b workspace grep/glob AI 工具
- 能力已在模块层：`WorkspaceFileSystem.grep/glob`（`WorkspaceFileSystem.kt:269/285`，Kotlin 实现，glob 递归 + grep 逐行 regex，受 maxListEntries=500 / maxSearchResults=100 / 512KB 每文件上限约束），Manager 层 `WorkspaceManager.kt:326-337` 已包装。rootfs 镜像不可预知 → **走 Kotlin 实现而非 shell 调 rg**（与镜像差异解耦）。
- 方案：`WorkspaceTools.kt` 加 `workspace_glob(pattern, path?)` 与 `workspace_grep(query, path?, regex?, ignore_case?, include_glob?)`：照 `workspace_read_file` 模式（absolutePath 校验、`error()` 惯例、JSON 返回），`concurrentSafe=true`、免审批（对齐 read_file），描述注明上限与「仅 FILES 区」。
- 测试：工具层用例（fake workspace，照 WorkspaceManagerTest 断言模式）。

### 5c 角色卡备用开场白
- 现状：`parseCardData` 只读 `first_mes`（`AssistantImporter.kt:209`）→ `presetMessages = listOf(UIMessage.assistant(firstMessage))`；开场白无独立字段，消费点 `ChatService.initializeConversation`（:620）merge presetMessages。
- 方案：解析 `data["alternate_greetings"]`（V2/V3 的 data 对象内字符串数组）；`Assistant` 加 `alternateGreetings: List<String> = emptyList()`（@Serializable 默认值，JSON 列零迁移）；导入解析出 N>1 条时弹**选择对话框**（AlertDialog 单选列表——无文本编辑，IME 安全；沿用 `pendingDuplicate` 确认框模式挂 AssistantImporter），选中项成为 `presetMessages[0]`，其余入 alternateGreetings；`AssistantPromptPage` 预设消息区加「从备用开场白替换」入口（低成本则带上）。
- 测试：AssistantImporterTest 加 alternate_greetings 用例（多/零/超长截断）。

### 5d 崩溃自动归档 + 列表
- 现状：`CrashHandler` 写 `crash-*.txt`（堆栈脱敏、留 5 份）+ prefs 截断版；SafeModeActivity 只展示最近一次；无当次日志归档、无列表 UI。
- 方案：`writeCrashFile` 后 `runCatching` 把 `Logging.getRecentLogs()`（内存 ring ≤100 条，`formatLogEntry` 格式化）追加进同一 crash 文件（`===== recent logs =====` 分节）——uncaught handler 内零外部依赖约束保持。LogPage 顶部（现有两张开关卡旁）加「崩溃报告」卡：列 logs/ 下 crash-*.txt（时间+大小），点击 detail sheet 文本分节展示 + 分享（复用 FileProvider 模式，LogPage.kt:90）。
- 测试：CrashHandler 归档单测（temp dir）——该区现状零测试，首建。

---

## 七、DB 版本与横切约束

- 版本序列：批次 2 → **83**、批次 3 → **84**、批次 4 → **85**（4b+4c 同一迁移）；批次 1/5 无 DB 变更。每批落库时 `AppDatabase.version` 与 `SCHEMA_VERSION` 两处同步（`SchemaVersionConsistencyTest` 对账）。
- Settings 新字段三处同步模式（键声明/写入/读取，`PreferencesStore.kt`）——本计划批次 5a 的 `SseTraceLog` 不入 Settings；批次 2 若加「任务默认模型」全局项才需要。
- VM 提交一律走 `AppScope`（进程同寿命），禁 `viewModelScope` 离页取消；新 TextField 一律 `rememberPersistedTextFieldState`；`python scripts/audit_ime_trap.py` 与 `python -B scripts/test_audit_ime_trap.py` 作为批次收尾门禁。
- 全程不移植 MineChat 代码；文案措辞不照抄其字符串。

## 八、验证方案

每批收尾：全量单测（`gradlew` test，五模块）→ 真机验证（PJX110，`adb-device-verification-workflow` 在档）：
1. 批次 1：goal_set 实弹连跑 ≥3 轮 + goal_complete 终止 + 达上限挂起三场景；
2. 批次 2：CRON 表达式任务到点触发 + 任务级模型覆盖生效（对账 AgentRun 记录的模型）；旧库升级路径（82→83）装机验证；
3. 批次 3：设别名后召回命中（原先不命中）对照；
4. 批次 4：检索结果带文档/片段溯源显示 + 旧向量库升级（84→85）后检索正常、体积对账；
5. 批次 5：真实供应商流式请求在日志页看到分块视图；grep/glob 工具实弹命中；双开场白卡导入选择；人为崩溃后归档文件含 recent logs + 日志页列表可见。

---

## 九、交互线后续批次（2026-11-29 拍板，排在五批次之后）

| # | 内容 | 关键设计点 | 量级 |
|---|---|---|---|
| 6 | 会话级权限三档（plan 文件只读 / guarded 常规放行危险批准 / full 全放行） | **先出设计稿再实施**。要点：审批管线加会话级 mode 字段，guarded 档复用 `ApprovalBaselines` 危险工具分级；**降档 = 终止在跑操作**（状态清理，非仅 UI 切换）；空会话锁定（首条消息发送前不可改档）；升档一次风险确认（把「切换档位可收回」写进告知，降低升档心理负担）。与二期自动化事件触发强配套——低档位是自动化敢默认开的前提。**设计稿已落地并归档：`design-session-permission-modes.md`（初稿 2026-11-30，后并入第五轮 Phase 1 实施并验收，见 `design/completed/`）** | 大 |
| 7 | 会话配置盒薄版 | 宿主 ModalBottomSheet + CardGroup（AGENTS.md 规则 2，Column 实现天然免疫 IME 坑）；三件起步：思考档位（`Assistant.reasoningLevel`，`Assistant.kt:165`）、工具开关（`localTools`）、立即压缩；每项标注值来源层（借鉴「预设 · 默认预设/助手绑定」标注思路，文案不照抄）；写回语义实现时拍板（薄版建议直达助手编辑，会话级覆盖语义不进薄版）；入口用常规控件，**不照抄其长按扇弧手势**（可发现性差到其 README 需写记忆口诀）。**已实施（2026-11-30，ba5cd61a0a）**：写回=直达助手编辑；工具开关只收无权限门槛的 8 件，需系统权限的三件留助手设置页 | 中 |
| 8 | 工具审批 diff/命令预览 | 两形态：①覆盖写入类（workspace `write_file`/`edit_file`）审批卡片内嵌**行级 diff**（Kotlin 手写行 diff 即可）；②shell 类审批卡片显示**命令预览**（指令文本高亮，非 diff 形态）。截断兜底文案模式（「已截断，完整内容见请求参数」）。MineChat 只对覆盖写入触发 diff + shell 另有「仅放行此条」，本仓两形态收进统一审批面。**已实施（2026-11-30，fbd31a8bb4）**：`utils/LineDiff.kt`（公共前后缀剥离+中段 LCS，超大中段退化不对齐）+ `ToolApprovalPreview` 只在 Pending 时渲染；write_file 旧值实时读盘、读不到退化为仅显新内容 | 小-中 |

> 背景证据：MineChat 手势操作手册仅存 git 历史（重写链 `c208baf`/`3fdc229` 的 README，`8ba8b7d` 起已删），字符串挖掘不可见。其配置盒入口=长按扇弧手势，清单=思考等级/运行模式/工具/记忆/注入/压缩；发送按钮三态（发送/入队/停止）本仓已有等价或更细语义（`onSendClick` 生成中=排队 + `onInterruptSendClick` 插队打断 + ask-user 待答时「跳过提问并发送」）。
