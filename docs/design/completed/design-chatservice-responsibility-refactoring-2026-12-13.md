# ChatService 职责划分架构重构实施规划稿（第四轮 · P9–P14）· 2026-12-13

> **2026-12-16 复核至 `1962cc82c5`**。P9–P14 已完成本地提交。第 0–7 节保留当时的设计及基线行号，第 8–9 节记录各阶段的验证。最新变更见第 9.5 节及[长文件对照表](../verification/longfile-audit-2026-12-13.md)。
> 基线提交：`39ff5b6df1`（紧接[前三轮架构整理规划稿](design-longfile-architecture-2026-12-13.md) P1–P8）

## 0. 已核实的现状基线（开工前基准）

| 检查项 | 实测基线 |
|---|---|
| [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) | **5,492 行**，构造参数 23 个，最长方法 `handleMessageComplete` **605 行**（L2491–L3095） |
| [ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt) | **834 行**（当前在长文件盘点中标为「待裁决」，且同时承担部分群聊工作区/镜像/技能读取宿主职责） |
| 定向 JVM 单测（P9–P11 覆盖域） | 25 个测试类共 **134 项用例全部通过**（0 失败，0 跳过） |
| IME 审计（`python scripts/audit_ime_trap.py`） | 阻断项 **A = 0 / A' = 0**；非阻断告警 B=1、C=39、E=29、G=1 |
| 长文件审计（`--threshold 801`） | 命中 **58** 个文件（47 待裁决 / 11 已裁决） |
| 文档严格审计（`python scripts/audit_docs_status.py --strict`） | **L = 0 / P = 0 / N = 0** |

---

## 1. 源码核查发现：相对提案初稿的 6 项关键纠偏与架构决策

对照当前真实源码逐行核查后，在实施 P9–P11 前必须明确以下 6 项纠偏，避免拆分过程中引入跨层依赖环、静默退化或破坏源码守卫：

1. **`GroupWorkspaceManager` 必须落在 `data/files/`，严禁落入 `service/` 造成 `data → service` 反向依赖**
   - 现状：[ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt#L139-L146)（位于 `data/ai/tools`）内部直接持有 `groupWorkspaces = GroupWorkspaceStore(File(filesDirPath, "workspaces"))`、`groupLinuxImages` 与 `readGroupSkill(...)`，而 [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L813-L867) 直接通过工具工厂属性穿透访问这些群聊底层资源。此外 [ConversationRepository](../../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L88) 也单独构造了一份 `GroupWorkspaceStore`。
   - 风险：底层存储类 [GroupWorkspaceStore](../../../app/src/main/java/app/androidrik/rikkahub/data/files/GroupWorkspaceStore.kt)、`GroupLinuxImageStore` 和 `SkillManager` 均位于 `data/files/`。若把 `GroupWorkspaceManager` 放进 `service/chat/group/`，会迫使 `data/ai/tools` 反向 import `service`，直接恶化[前三轮架构稿 §3](design-longfile-architecture-2026-12-13.md) 记录的跨层依赖问题。
   - 决策：将 `GroupWorkspaceManager` 落在 `app.androidrik.rikkahub.data.files` 包下并注册为 Koin 单例，由 `ChatToolFactory` 与 `GroupChatManager`（`service` 层）共同向下依赖。会话归属权限校验（`requireGroupFileOwner`）继续留在 `service` 层，通过 `authorize: suspend () -> Unit` 回调传入，不让 `data/files` 依赖 `ConversationRepository`。本轮暂不动 `ConversationRepository.kt:88` 的既有延迟字段，避免扩大变更面。

2. **P9（`ChatAuxiliaryGenerator`）的真实依赖比初稿更丰富，需显式建模资源、去重错误与单列写回**
   - 现状：初稿示意签名仅列 `(settingsStore, providerManager, usageRecorder)`，但实际 `generateTitle`（L3206–L3298）与 `generateSuggestion`（L3302–L3381）还强依赖：
     - 3 项本地化提示资源（`error_title_model_unconfigured`、`error_title_model_unconfigured_desc`、`error_title_generate_title`）；
     - [ChatErrorReporter](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatErrorReporter.kt) 的 `addConfigErrorOnce(..., ChatErrorSolution.CheckTitleModelSettings)` 去重错卡与 `addError`（其中 `generateTitle` 异常会上报错误卡，而 `generateSuggestion` 异常仅 `printStackTrace()` 不报错卡）；
     - `generateSuggestion` 在发起模型请求**之前**先调 `sessions[id]?.updateMetadata({ it.copy(chatSuggestions = emptyList()) }, {})` 仅清内存态旧建议、不写库；
     - 回写必须通过 `updateConversationMetadata` + `conversationRepo.updateTitle` / `conversationRepo.updateChatSuggestions` 单列原语，绝不能走 `getConversationById` 或 `saveConversation`。
   - 决策：通过窄接口 `AuxGenerationStrings` + `AuxMetadataStore` + `AuxTextCompleter`（生产侧由 `ChatService` 适配 `usageRecorder.wrap(providerManager.getProviderByType(provider), tag)`）解耦 `Application` / `Room` / `DataStore`，使 `ChatAuxiliaryGenerator` 首次具备零 Android 依赖的纯 JVM 并发回写与去重单测能力。

3. **P10 边界纠偏：`prepareGroupRound` 归属 P11 群聊协调，不并入 `ChatCompressionController`**
   - 现状：`ChatService.kt:3941–3976` 的 `prepareGroupRound` 虽然位于压缩区域内，但它接收 `List<GroupTurnParameters>`、做全员预算计算与状态提示 `"正在压缩群公开历史"`，属于群聊轮前调度编排。
   - 决策：P10 不吸纳 `prepareGroupRound`（P10 期间暂留 `ChatService` 原位并调用 `compressionController.compressToCheckpoint(..., groupRoundStart = true)`）；P11c 再连同 `runGroupRound` / `runGroupDiscussionTurn` 一起迁入 `GroupDiscussionCoordinator`，保持 `ChatCompressionController` 边界单一清晰。

4. **P10 跨组件隐性耦合点与异常 / 取消边界必须显式透传、原位保序**
   - 必须显式接入的 4 个窄回调：`hydrateAll(conversationId)`、`notifyNoticeDelivery()`（即 `noticeRequests.trySend(Unit)`，必须在 `commit()` 落库更新内存后、savings 估算之前触发）、`forkFromCompressionWindow(conversationId)`（P10b 阶段暂接 `ChatService::forkConversationFromCompressionWindow`，P12 迁出后再无缝切到 `ChatMessageEditor`）、`onManualCompressionFinished(conversationId)`（`startManualCompression` 的 `job.invokeOnCompletion { appScope.launch { dispatchNextQueuedMessage(conversationId) } }`）。
   - 必须对外暴露的 3 个窄查询/协调方法（供 `ChatService` 群聊 11 处守卫、`dispatchNextQueuedMessage`、`handleMessageComplete`、`deleteGroupConversation` 使用）：`isManualCompressionActive(id)`、`groupCompressionBlocksHistory(session)`、`cancelAndJoinPreCompress(id)`。
   - 取消与异常契约：`compressToCheckpoint` 外层保留 `runCatching`（返回 `Result<CompressionSummary?>`），仅在提交段按 `if (midTurn || groupCompression) withContext(NonCancellable) { commit() } else commit()` 保护，网络摘要请求保持可取消；`runManualCompression` 保留 `if (it is CancellationException) throw it`；`maybePreCompress` 的 `finally { preCompressJobs.remove(conversationId) }` 按纯搬运原样迁移（若后续加 ABA 防护需另立功能修复提交）。

5. **P11 源码守卫红线：[TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt#L76-L115)**
   - 该守护测试目前对 `ChatService.kt` 做精确数量断言：`session.beginNewTurn(` **恰好 5 处**、`session.beginGroupSpeakerTurn()` **至少 2 处**、直接单个护栏 `.reset()` **0 处**。
   - P11c 将 `requestGroupReply`（含 1 处 `beginNewTurn`）、`runGroupRound` 与 `executeGroupDiscussionSpeakerTurn`（各含 1 处 `beginGroupSpeakerTurn`）迁入 `GroupDiscussionCoordinator` 时，必须同步更新该守护测试为联合扫描 `ChatService.kt + GroupDiscussionCoordinator.kt`，维持总计恰好 5 处 / ≥ 2 处 / 0 处不变，并将 `requestGroupReply` 纳入 `beginNewTurn < appScope.launch` 时序断言。

6. **P13 两阶段装配模型与 `ChatTranslationController` 取舍**
   - `handleMessageComplete`（L2491–L3095）不能在 `maybeAutoCompress` 之前提前冻结全部请求参数为单一不可变对象：自动压缩会落库新检查点，压缩完成后必须重读 `liveConversation`（L2610）再打 `memoryContext`、取媒体快照、载入记忆、装配工具、冻结锚点并构造 `TurnCompression`。未来 P13 应显式拆分为「压缩前基础解析（Phase 1）→ 压缩后上下文/工具装配（Phase 2）」两阶段。
   - `translateMessage` / `updateTranslationField` / `clearTranslationField`（L4685–L4745、L5156–L5174）仅约 60 行，P9 严禁混入翻译逻辑；后续是否在 P12 之后独立为 `ChatTranslationController` 单独评估，不在第四轮首批占用优先级。

---

## 2. 目标架构、生命周期归属与窄接口设计

### 2.1 目标组件协作拓扑（第四轮重点落地 P9–P11，预留 P12–P14 演进位）

```mermaid
flowchart TD
    UI["ChatVM / GroupChatsVM / UI"] --> CS
    WEB["Web Routes"] --> CS
    SCHED["ScheduledTaskRunner / Work"] --> CS

    CS["ChatService（门面 + 跨组件协调 + 停止恢复核）"]

    subgraph "P9–P11 第四轮首批实施"
        AUX["ChatAuxiliaryGenerator（P9）"]
        COMP["ChatCompressionController（P10b）"]
        COMPR["CompressionSummaryRunner（P10a）"]
        GRP["GroupChatManager（P11b）"]
        GRPD["GroupDiscussionCoordinator（P11c）"]
        GWS["data/files/GroupWorkspaceManager（P11a · Koin 单例）"]
    end

    subgraph "已有独立协作组件（P1–P8）"
        SR["ConversationSessionRegistry"]
        PI["PromptInspectionController"]
        ERR["ChatErrorReporter"]
        AUXREG["AuxJobRegistry"]
        MCREG["ManualCompressionRegistry"]
        TC["TurnCompression"]
        SCW["StreamCheckpointWriter"]
        CGN["ChatGenerationNotices"]
        TF["ChatToolFactory"]
    end

    subgraph "后续规划（P12–P14）"
        ME["ChatMessageEditor（P12）"]
        GF["ChatGenerationRequestFactory（P13）"]
        MQ["ChatMessageDispatcher（P14）"]
    end

    CS --> SR
    CS --> PI
    CS --> ERR
    CS --> AUXREG
    CS --> AUX
    CS --> COMP
    CS --> GRP
    CS --> GRPD
    CS --> ME
    CS --> GF
    CS --> MQ

    COMP --> COMPR
    COMP --> MCREG
    GRP --> GWS
    TF --> GWS
    GRPD --> COMP
    GRPD --> GWS
```

### 2.2 生命周期与 Koin 注册纪律

沿用[P1–P8 规划稿](design-longfile-architecture-2026-12-13.md)总原则：**不把子控制器全部注册成 Koin 全局单例**。第四轮 P9–P11 仅新增 **1 个** Koin 单例，其余全部由 `ChatService` 内部按需组合：

| 生命周期层级 | 第四轮组件 | 理由 |
|---|---|---|
| 应用级 Koin 单例（[AppModule](../../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt)） | `GroupWorkspaceManager`（位于 `data/files`） | 同时被 `ChatToolFactory` 与 `ChatService` / `GroupChatManager` 共享依赖；必须跨服务唯一且无状态泄漏 |
| `ChatService` 内部持有（`internal` 协作者） | `ChatAuxiliaryGenerator`、`CompressionSummaryRunner`、`ChatCompressionController`、`GroupChatManager`、`GroupDiscussionCoordinator` | 与既有 `PromptInspectionController`、`ConversationSessionRegistry` 一致；共享会话态真源与窄接口，避免 Koin 构造环及测试强绑定 |
| 会话级（`ConversationSession`） | `MessageQueue`、`GoalRunController`、四项护栏、`GroupReplyRound`、`GroupDiscussionSession` | 生命周期跟随会话引用与空闲回收，保持原位不变 |
| 单轮级 / 单批级 | `TurnCompression`、`StreamCheckpointWriter`、`GenerationToolExecutor` | 与单次 `handleMessageComplete` / 单批工具绑定，保持原位不变 |

### 2.3 共享窄接口草图（杜绝反向依赖 `ChatService` 与万能 Context）

所有新协作者仅依赖显式数据参数与窄接口回调，不持有 `ChatService` 引用，且保持现有包名 `app.androidrik.rikkahub.service`（`GroupWorkspaceManager` 位于 `app.androidrik.rikkahub.data.files`）。

```kotlin
// ---- P9：标题与建议生成窄接口（app/androidrik/rikkahub/service/ChatAuxiliaryGenerator.kt，待建）----
internal interface AuxGenerationStrings {
    val modelUnconfiguredTitle: String
    val modelUnconfiguredDesc: String
    val generateTitleFailedTitle: String
}

internal interface AuxMetadataStore {
    suspend fun clearSuggestionsInMemory(conversationId: Uuid)
    suspend fun updateTitle(conversationId: Uuid, title: String)
    suspend fun updateSuggestions(conversationId: Uuid, suggestions: List<String>)
}

// ---- P10：压缩会话存取窄接口（app/androidrik/rikkahub/service/ChatCompressionController.kt，待建）----
internal interface CompressionConversationAccess {
    fun currentConversation(conversationId: Uuid): Conversation
    fun sessionOrNull(conversationId: Uuid): ConversationSession?
    fun getOrCreateSession(conversationId: Uuid): ConversationSession
    fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation)
    suspend fun hydrateAll(conversationId: Uuid)
}

// ---- P11b：群聊管理与删除协作窄接口（app/androidrik/rikkahub/service/GroupChatManager.kt，待建）----
internal interface GroupConversationAccess {
    fun getOrCreateSession(conversationId: Uuid): ConversationSession
    fun sessionOrNull(conversationId: Uuid): ConversationSession?
    fun currentConversation(conversationId: Uuid): Conversation
    fun updateConversation(conversationId: Uuid, conversation: Conversation)
    suspend fun updateConversationMetadata(
        conversationId: Uuid,
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    )
    fun isManualCompressionActive(conversationId: Uuid): Boolean
}

internal interface GroupDeletionHooks {
    fun cancelAuxJobs(conversationId: Uuid)
    suspend fun cancelAndJoinPreCompress(conversationId: Uuid)
    suspend fun stopGenerationWithoutPersist(conversationId: Uuid)
    fun cleanupQueuedAttachments(previous: QueuedMessage)
    fun dismissConversationErrors(conversationId: Uuid)
    fun removeSession(conversationId: Uuid)
}
```

> [!IMPORTANT]
> **目录与包名暂不迁移**：P9–P14 实施期间所有新文件沿用既有 Kotlin 包名（`app.androidrik.rikkahub.service` 与 `app.androidrik.rikkahub.data.files`），保留 `ChatService`、`ChatToolFactory`、`ChatVM`、`GroupChatsVM`、Web 路由及定时任务的全部既有公开签名与调用方式；待全部职责边界在单测和真机稳定后，再单开一次纯目录移动提交整理到 `service/chat/{session,generation,compression,message,group,auxiliary}/`。

---

## 3. 第四轮优先实施计划详解（P9 → P10 → P11，共 6 个原子提交）

### 批次 P9 · `ChatAuxiliaryGenerator`（标题与建议生成，1 个提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/service/ChatAuxiliaryGenerator.kt`（待建，约 175 行）
  - `app/src/test/java/app/androidrik/rikkahub/service/ChatAuxiliaryGeneratorTest.kt`（待建，纯 JVM 行为特征测试）
  - 修改 `ChatService.kt`：保留公开 `suspend fun generateTitle(...)` 与 `suspend fun generateSuggestion(...)` 委托、`auxJobs`（L316）及 `launchAuxJob`（L551–L558）；净减少约 165 行。
- **迁移清单**：
  - `generateTitle(conversationId, conversation, force)`（L3206–L3298）
  - `generateSuggestion(conversationId, conversation)`（L3302–L3381）
- **核心契约红线**：
  1. `generateTitle` 读取 `enableAutoTitle` 失败时仍按默认 `true` 继续（防读盘抖动改变语义）；`shouldGenerateTitle` 返回 `false` 时返回 `true`。
  2. 模型/供应商缺失均调用 `errorReporter.addConfigErrorOnce(..., ChatErrorSolution.CheckTitleModelSettings)` 并返回 `false`；仅在成功进入模型请求时置 `started = true`；保留原 `Log.w(TAG, ...)` 与异常时 `addError(..., error_title_generate_title, CheckTitleModelSettings)`。
  3. `generateSuggestion` 在发起网络请求**之前**先调用 `metadataStore.clearSuggestionsInMemory(conversationId)`（仅内存态清空 `chatSuggestions = emptyList()`，不落库）；失败仅 `printStackTrace()` 不新增错误卡；结果解析维持 `split("\n").map(trim).filter(isNotBlank).take(10)`。
  4. 标题与建议回写**严格通过 `AuxMetadataStore` 落入 `updateConversationMetadata` + 单列更新原语**（`conversationRepo.updateTitle` / `conversationRepo.updateChatSuggestions`），绝不调用 `getConversationById` 或 `saveConversation`。
- **拆前特征测试（先在现状或新测组件覆盖、再迁移）**：
  - `generateTitle`：`enableAutoTitle=false` 跳过并返回 `true`；读取设置异常降级为允许；模型缺失 / 供应商缺失返回 `false` 且同会话不重复报错卡；生成异常报错卡并返回 `false`；模拟慢请求期间外部修改内存消息节点，写回后仅改 `title` 且消息节点不回滚。
  - `generateSuggestion`：`enableSuggestion=false` 跳过；与标题共用 `CheckTitleModelSettings` 去重；请求发射前断言内存 `chatSuggestions` 已清空；过滤空行与截断前 10 条；请求失败不报错卡；慢请求期间不覆盖流式消息节点。
- **既有源码守卫适配**：更新 [TitleWriteBackSourceGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TitleWriteBackSourceGuardTest.kt)，在保留对 `ChatService.kt` 的 `generateTitle` / `generateSuggestion` 委托及 `AuxMetadataStore` 实现体内 `updateConversationMetadata(` + `conversationRepo.updateTitle(` / `conversationRepo.updateChatSuggestions(`、禁用 `getConversationById(` / `saveConversation(` 断言的基础上，增加对 `ChatAuxiliaryGenerator.kt` 回写走 `metadataStore.updateTitle(` / `metadataStore.updateSuggestions(` 且不含 `saveConversation(` 的跨文件守卫。

---

### 批次 P10 · 上下文压缩域（拆为 2 个原子提交：P10a → P10b）

#### P10a · `CompressionSummaryRunner`（纯摘要阶梯、脱敏与附录拼接，独立提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/service/CompressionSummaryRunner.kt`（待建，约 230 行）
  - `app/src/test/java/app/androidrik/rikkahub/service/CompressionSummaryRunnerTest.kt`（待建）
  - 修改 `ChatService.kt`：将 L3532–L3790（密钥收集、prior 脱敏、单块格式化/请求构造、`refineProviderHandler` 复用、`runCompressionLadder`、`attachTraceSection` / `groupSummaryEnvelope` 与审计日志）替换为调用 `compressionSummaryRunner.summarize(...)`；净减少约 210 行。
- **核心契约红线**：
  1. `priorSummary` 必须先 `stripTraceSection(priorSummary)` 再 `Redactor.redact(..., credentials)`，计数并入 `totalRedactionCounts`。
  2. `compressChunk` 在 `Dispatchers.IO` 执行格式化、截断后脱敏与占位符替换；`MID_TURN_COMPRESS_INSTRUCTION` 与 `ANCHOR_EXTRACTION_INSTRUCTION` 严格追加在用户模板之后。
  3. 仅当 `refineModel != null && refineProvider != null` 且 `!groupCompression` 时执行 refine；同模型同供应商直接复用 `providerHandler`；`refine` 在 `runCompressionLadder` 内按原顺序执行，降档至非滚动档仍打印 `compressToCheckpoint fell to tier=` 警告；群聊落入 `CompressionTier.TRUNCATED` 抛 `IllegalArgumentException`。
  4. `attachTraceSection`（或 `groupSummaryEnvelope`）**必须位于 `runCompressionLadder` 完成之后**，脱敏审计日志仅记 `kind×次数`。
- **特征测试**：覆盖 prior 去旧附录与脱敏累计、midTurn 指令顺序、同模型/跨模型 handler 复用、群聊跳过 refine 且截断抛错、`attachTraceSection` 晚于阶梯执行、`CancellationException` 穿透传播。

#### P10b · `ChatCompressionController`（压缩互斥锁、检查点提交、自动/预压缩与手动后台任务，独立提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/service/ChatCompressionController.kt`（待建，约 430 行）
  - `app/src/test/java/app/androidrik/rikkahub/service/ChatCompressionControllerTest.kt`（待建）
  - 修改 `ChatService.kt`：迁出 `preCompressJobs`、`manualCompressRegistry`、`_compressionEvents`、`compressionMutexes` 及 L3394–L4151（**保留 `prepareGroupRound` L3941–L3976 在原位**，待 P11c 迁出）；保留公开属性 `compressionStates` / `compressionEvents` 与方法 `previewCompressionPlan`、`compressToCheckpoint`、`updateCompressionSummaryContent`、`deleteCompressionCheckpoint`、`startManualCompression`、`cancelManualCompression` 为薄委托，并将 `maybeAutoCompress` / `maybePreCompress` / `groupCompressionBlocksHistory` 委托到控制器。净减少约 380 行。
- **核心契约红线（严禁改变顺序）**：
  1. `previewCompressionPlan`、`compressToCheckpoint`、`deleteCompressionCheckpoint` 共享会话级 `compressionMutexes.getOrPut(conversationId) { Mutex() }.withLock`。
  2. `compressToCheckpoint` 的群聊校验（`!midTurn`、`!groupRoundStart` 要求空闲且队列空）→ `awaitSettings()` → `midTurn && midTurnMessages != null` 无挂起点先 `updateConversationState { mergeGenerationMessages(...) }` → `planCompressionWindow`（稀疏先 `hydrateAll`，再 `Dispatchers.IO` 算窗口计划）→ 估算 `windowTokensBefore`。
  3. 网络请求层（`CompressionSummaryRunner.summarize`）始终保持可取消；提交前 `currentCoroutineContext().ensureActive()`；`if (midTurn || groupCompression) withContext(NonCancellable) { commit() } else commit()`。
  4. `commit()` 内部保序：群聊二次 `ensureActive()` + `areaFingerprintFor(boundaryIndex)` 校验 → `addCompressionCheckpoint` → `trimCompressionCheckpoints` → 条件 `pruneCompressedPrefix`（且 `!groupCompression`）并回写 `prune.fingerprint` → `updateConversationState { withCompressionCheckpoint(saved, prune) }`。
  5. `commit()` 结束后立即触发 `notifyNoticeDelivery()`（`noticeRequests.trySend(Unit)`），再估算并触发 `onSavings`（估算失败不阻断返回结果）。
  6. `updateCompressionSummaryContent` 保留群聊忙检与 `editGroupSummary`；`deleteCompressionCheckpoint` 在锁内拦截生成中/群聊队列非空，删后稀疏态 `hydrateAll`；`maybeAutoCompress` 先 `join` 活跃 `preCompressJobs`；`startManualCompression` 保留群聊忙报错、参数幂等、`CoroutineStart.LAZY` + `replace` + `invokeOnCompletion { dispatchNextQueuedMessage }` + `job.start()`。
- **特征测试**：顺序桩验证全套 10 条顺序红线（含 `midTurn` 先写回再规划、取消发生在摘要阶段时不进 `commit`、`NonCancellable` 仅包裹 `commit`、群聊指纹变更拒绝提交、`deleteCompressionCheckpoint` 拒绝生成中撤回、`startManualCompression` 幂等去重与结束派发队列）。
- **既有源码守卫适配**：按 §5 矩阵同步扩展 [CompressionLadderWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionLadderWiringTest.kt)、[CompressionTraceWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionTraceWiringTest.kt)、[MultiPassCompressionTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/MultiPassCompressionTest.kt)、[MidTurnCompressionWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MidTurnCompressionWiringTest.kt)、[ChatServiceLifecycleWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatServiceLifecycleWiringTest.kt)、[CompressionCheckpointRevertTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionCheckpointRevertTest.kt) 的扫描目标到新文件，不降低任何一条断言强度。

---

### 批次 P11 · 群聊业务域与工作区资源解耦（拆为 3 个原子提交：P11a → P11b → P11c）

#### P11a · `GroupWorkspaceManager`（`data/files/` 共享资源管理器，独立提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/data/files/GroupWorkspaceManager.kt`（待建，约 60 行）
  - `app/src/test/java/app/androidrik/rikkahub/data/files/GroupWorkspaceManagerTest.kt`（待建）
  - 修改 [AppModule](../../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt)：新增 `single { GroupWorkspaceManager(workspaces = GroupWorkspaceStore(File(get<Context>().filesDir, "workspaces")), linuxImages = get(), skillManager = get()) }`，并注入 `ChatToolFactory` 与 `ChatService`。
  - 修改 [ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt)：移除内部创建的 `groupWorkspaces`、`groupLinuxImages`、`readGroupSkill`，改为通过构造函数接收 `groupWorkspaceManager: GroupWorkspaceManager`（可用默认构造保测试兼容）；`ChatToolFactory.kt` 同步瘦身（约 834 → 815 行）。
  - 修改 `ChatService.kt`：增加构造参数 `groupWorkspaceManager: GroupWorkspaceManager`（23 → 24，紧接着将在 P11b/P11c 收敛），替换 L813、L849–L867 对 `chatToolFactory` 的直接资源访问。
- **核心契约红线**：零 `data → service` 依赖；`readGroupSkill` 仍在 `Dispatchers.IO` 执行；`linuxImages == null` 时 `requireNotNull` 失败语义与原先完全等价；不影响 `GroupTools` / `GroupLinuxTools` / `GroupShellTools` 测试构造函数兼容性。

#### P11b · `GroupChatManager`（群聊配置、授权、工作区/镜像门面、群记忆与删除流程，独立提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/service/GroupChatManager.kt`（待建，约 290 行）
  - `app/src/test/java/app/androidrik/rikkahub/service/GroupChatManagerTest.kt`（待建）
  - 修改 `ChatService.kt`：迁出 L648–L926（`createGroupConversation`、`updateGroupChat`、`deleteGroupConversation`、`updateGroupMemberOverrides`、`captureGroupParameters`、`updateGroupCapabilities`、`updateGroupMcpGrants`、`updateGroupSkillGrants`、`updateGroupWorkspacePermissions`、`requireGroupFileOwner`、`groupLinuxImages`–`exportGroupWorkspace`、`changeGroupMemory`、`restoreGroupMemory`、`updateGroupReplySelection`），原公开入口保留一行薄委托；净减少约 255 行。
- **核心契约红线**：
  1. `updateGroupChat` 保留对成员已有 `overrides / allowedTools / mcpGrants / skillGrants / workspacePermissions` 的继承逻辑；`updateGroupReplySelection` 绝不复制 UI 传入的成员参数或名册。
  2. `updateGroupChat` 与 `updateGroupCapabilities` 继续使用 `database.withTransaction` 原子更新双列。
  3. `updateGroupSkillGrants` 保持 `requested.size <= 16 * 9` 上限与 `CancellationException` 穿透。
  4. `changeGroupMemory` 保持全部 7 条 actor 权限、公开来源、证据比对及版本乐观锁检查。
  5. `deleteGroupConversation` 严格保留 12 步顺序：校验非手动压缩中 → 校验群聊身份 → `cancelAuxJobs` → `synchronized { session?.deleting = true }` → `cancelAndJoinPreCompress` → `drainSessionForDeletion` → `stopGenerationWithoutPersist` → 二次确认群聊并 `deleteConversation(deleteFiles = true)` → `resetDeletedSessionState` → `cleanupQueuedAttachments` → `dismissConversationErrors` → `removeSession`。
- **特征测试**：覆盖 `updateGroupChat` 不覆写成员权限、`updateGroupReplySelection` 隔离名册、`changeGroupMemory` 证据校验与拒绝路径、`deleteGroupConversation` 完整 12 步调用序与文件清理断言。

#### P11c · `GroupDiscussionCoordinator`（点名回复、轮播/主持人讨论、轮前轮间压缩协调与审批恢复，独立提交）

- **目标文件**：
  - `app/src/main/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinator.kt`（待建，约 420 行）
  - `app/src/test/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinatorTest.kt`（待建）
  - 修改 `ChatService.kt`：迁出 `requestGroupReply`（L929–L951）、`sendQueuedMessage` 内群聊调度分支（L1582–L1606，抽取为 `coordinator.executeQueuedGroupTurn(...)`）、`runGroupRound` / `runGroupDiscussionTurn` / `ensureGroupDiscussionMemberContextFits` / `callGroupDiscussionModerator` / `executeGroupDiscussionSpeakerTurn` / `resumeAfterGroupApproval`（L2152–L2489）、`prepareGroupRound`（L3941–L3976）、`observeGroupDiscussionState` / `dismissGroupDiscussionState`（L4245–L4253）；`stopGeneration`（L5274–L5287）内清扫 `groupReplyRound` 与 `groupDiscussionSession` 逻辑保持原位不动。净减少约 380 行。
- **核心契约红线**：
  1. `requestGroupReply` 在 `synchronized(session)` 内且于 `appScope.launch` **之前**同步调用 `session.beginNewTurn()` 和 `session.messageQueue.resume()`。
  2. `runGroupRound` 与 `executeGroupDiscussionSpeakerTurn` 仅在 `!resume` 时调用 `session.beginGroupSpeakerTurn()`（不更换用户轮令牌）。
  3. `runGroupDiscussionTurn` 捕获异常后暂停时钟、标记 `finished = true`、根据 `CancellationException` 写入 `USER_STOPPED` 或 `MEMBER_ERROR`、清空 `session.groupDiscussionSession` 并重抛。
  4. `resumeAfterGroupApproval` 保持非群聊直落生成恢复、群聊按 `groupDiscussionSession` → `groupReplyRound` → 单发言者兜底的优先级恢复，且 `!approved` 时正确置 `stopAfterCurrent = true`（讨论模式附带 `GroupDiscussionStopReason.TOOL_DENIED`）。
- **既有源码守卫适配**：同步扩展 [TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt)，联合检查 `ChatService.kt + GroupDiscussionCoordinator.kt`，保持 `session.beginNewTurn(` 总计 5 处、`session.beginGroupSpeakerTurn()` ≥ 2 处、单个护栏 `.reset()` 0 处，并确保 `requestGroupReply` 的 `beginNewTurn < appScope.launch` 顺序被守护。

---

## 4. 后续批次前瞻与接口衔接（P12–P14 与长期整理）

本节为后续轮次预留明确接缝，保证 P9–P11 的设计不产生返工：

| 后续批次 | 拟独立组件 | 拟迁移范围 | 关键衔接与设计约束 |
|---|---|---|---|
| **P12** | `ChatMessageEditor` | L4758–L5218（消息编辑、子树删改、分支切换、会话/窗口分叉、编辑推理，约 420 行） | 先提取纯消息树变换函数再迁移附件复制（`filesManager`）与 DB 操作；完成后将 P10b 的 `forkFromCompressionWindow` 回调直接换接到 `messageEditor::forkConversationFromCompressionWindow` |
| **P13** | `ChatGenerationRequestFactory` | `handleMessageComplete` L2491–L2800（准备段约 300 行） | **必须采用两阶段准备**：Phase 1 压缩前解析基础助手/模型与检查无效消息；待 `maybeAutoCompress` 结束后 Phase 2 再重读 `liveConversation`、加载记忆/共享记忆会话、装配 `ChatToolFactory` 工具、冻结锚点与构建 `TurnCompression`（不得跨压缩冻结单一上下文对象） |
| **P14** | `ChatMessageDispatcher` | L1133–L1641（插队/保任务发送、排队调度、轮中引导消费、定时记忆审批桥接与队列附件清理，约 480 行） | 风险最高，放到业务域之后；需严守 `LoopGateWiringGuardTest`、`InterruptSemanticsTest`、`ScheduledCancelIsolationGuardTest` 及语音 `queued.reply` 完成语义 |
| **长期不动区** | `ChatService` 核心生命周期与停止恢复 | `stopGeneration` / `persistStoppedGeneration` / `restoreInterruptedStream` / `withRestoredToolOutputs`（L5255–L5492） | 保持在 `ChatService` 核心协调层，避免与业务域拆分混改引发半截回复/工具恢复回归 |
| **目录整理** | `service/chat/...` 子目录布局 | 全部 P9–P14 组件稳定后 | 单独一次纯搬家提交迁入 `service/chat/{session,generation,compression,message,group,auxiliary}/`；此前保持包名与调用方零变化 |

---

## 5. 全量源码守卫测试影响矩阵（P9–P14）

> 本仓现有约 20 个源码扫描类单测直接读取 `ChatService.kt` / `ChatToolFactory.kt` 字符串断言接线与顺序。每次拆分搬运源码时，必须**同步调整对应守卫测试的文件目标**，严禁删弱断言。

| 批次 | 受影响测试文件 | 当前断言定位方式 | 拆分时的适配要求 |
|---|---|---|---|
| **P9** | [TitleWriteBackSourceGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TitleWriteBackSourceGuardTest.kt) | 扫描 `ChatService.kt` 内 `suspend fun generateTitle` / `generateSuggestion` 是否调单列写原语及 `updateConversationMetadata` | 改为校验 `ChatService.kt` 委托及 `AuxMetadataStore` 实现走 `updateConversationMetadata` + 单列原语，且 `ChatAuxiliaryGenerator.kt` 不得出现 `getConversationById` / `saveConversation` |
| **P10a/b** | [CompressionLadderWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionLadderWiringTest.kt) | 读取 `ChatService.kt` 检查 `runCompressionLadder`、`COMPRESS_SINGLE_STEP_MAX_CHARS`、`buildTruncatedFallback` | P10a 改指 `CompressionSummaryRunner.kt` |
| **P10a/b** | [CompressionTraceWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionTraceWiringTest.kt) | 读取 `ChatService.kt` 检查 `stripTraceSection` 与 `attachTraceSection` 晚于 `runCompressionLadder` | P10a 改指 `CompressionSummaryRunner.kt` |
| **P10a/b** | [MultiPassCompressionTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/MultiPassCompressionTest.kt) | L356 读取 `ChatService.kt` 检查滚动/精炼/分块预算接线 | P10a 改指 `CompressionSummaryRunner.kt`（或联合 `ChatCompressionController.kt`） |
| **P10a/b** | [MidTurnCompressionWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MidTurnCompressionWiringTest.kt) | L52/L78 读取 `ChatService.kt` 检查 `midTurnMessages` 写回与 `compressChunk` 指令追加顺序 | P10a 把 `compressChunk` 断言迁至 `CompressionSummaryRunner.kt`；P10b 把 `midTurnMessages` 写回断言迁至 `ChatCompressionController.kt`；`handleMessageComplete` 接线仍在 `ChatService.kt` |
| **P10b** | [ChatServiceLifecycleWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatServiceLifecycleWiringTest.kt) | 读取 `ChatService.kt` 校验 `planCompressionWindow`、`previewCompressionPlan`、`compressToCheckpoint` 保序 | P10b 将压缩分段序断言迁至 `ChatCompressionController.kt`，保留 `ChatService.kt` 委托与会话生命周期序断言 |
| **P10b** | [CompressionCheckpointRevertTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/compression/CompressionCheckpointRevertTest.kt) | L126 检查 `ChatService.kt` 暴露 `deleteCompressionCheckpoint(` | `ChatService` 保留 `suspend fun deleteCompressionCheckpoint(` 薄委托，再补充 `ChatCompressionController.kt` 走压缩互斥锁校验 |
| **P11a/b/c** | [TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt) | 检查 `ChatService.kt` 中 `beginNewTurn(` 恰好 5 次、`beginGroupSpeakerTurn()` ≥ 2 次、单护栏 `.reset()` 0 次 | P11c 扩展为联合扫描 `ChatService.kt + GroupDiscussionCoordinator.kt`，维持总计 5 处 / ≥ 2 处 / 0 处，并将 `requestGroupReply` 纳入顺序检查 |
| **全批次** | [R8SimpleNameSourceGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/r8/R8SimpleNameSourceGuardTest.kt) | 禁止源码新增 `::class.simpleName`（混淆后失效） | 新增 Kotlin 文件不得引入 `simpleName` |
| P12–P14 | [ChatTurnWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatTurnWiringTest.kt)、[LoopGateWiringGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/LoopGateWiringGuardTest.kt)、[MemoryAnchorWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MemoryAnchorWiringTest.kt)、[MemoryConsolidationWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MemoryConsolidationWiringTest.kt)、[RuleReminderWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/RuleReminderWiringTest.kt)、[ThinkingDegenerationWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/ThinkingDegenerationWiringTest.kt)、[InterruptSemanticsTest](../../../app/src/test/java/app/androidrik/rikkahub/service/InterruptSemanticsTest.kt)、[ScheduledCancelIsolationGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledCancelIsolationGuardTest.kt)、[StopGenerationRecoveryGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/StopGenerationRecoveryGuardTest.kt)、[ConversationRouteMetadataWriteBackGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/web/routes/ConversationRouteMetadataWriteBackGuardTest.kt) | 分别守护 `handleMessageComplete`、发信/插队/中断、定时取消、元数据单列写回 | P9–P11 不触及上述锚点；P12–P14 实施前逐一核对并做同级迁移 |

---

## 6. 实施纪律、验收清单与止损条款

### 6.1 实施四条铁律（对齐 `AGENTS.md`）

1. **特征测试先行**：每批先补纯 JVM 行为/顺序特征测试并跑绿，再执行纯搬运；`ChatService` 全部对外公开方法与 `StateFlow`/`SharedFlow` 签名保持不变，调用方零改动。
2. **只搬不顺手改**：搬运提交中**禁止改动**提示词字符串、错误提示文案、`Log.*` 日志前缀与措辞、重试次数、锁粒度或异常吞吐语义；发现潜在 Bug 另开独立 `fix` 提交。
3. **小步原子提交**：按 **P9 → P10a → P10b → P11a → P11b → P11c** 共 6 次独立本地提交落地；经人工确认后方可将对应文件裁决更新至[裁决台账](../../../scripts/longfile_decisions.json)。
4. **结构收敛预期**：仅完成 P9–P11 后，`ChatService.kt` 预计由 **5,492 行**收敛至 **~3,900–4,100 行**（净减少 ~1,400–1,600 行）；`ChatToolFactory.kt` 由 **834 行**收敛至 **~815 行**（资源解耦先行落地，后续可按需另拆群工具胶水层压到 800 以下）。

### 6.2 每批必跑验收门禁

```powershell
# 1. 本批定向行为测试 + 受影响源码守卫
.\gradlew.bat :app:testDebugUnitTest --tests "<batch targeted tests>"

# 2. 全量应用 JVM 单测与 Debug 包编译
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug

# 3. 三项仓库级只读审计
python scripts/audit_ime_trap.py
python scripts/audit_longfile.py --threshold 801
python scripts/audit_docs_status.py --strict
```

### 6.3 止损条款

满足以下任一条件时，**立即停止扩大当前子批范围**，停留在可独立单测与验证的安全边界：
- 某拆分出的控制器需要超过 6–8 个碎片回调（且无法归并为 1–2 个高内聚窄接口），或被迫反过来引用 `ChatService` 实例；
- 抽出后无法做到脱离 Android `Context` / `Room` 的纯 JVM 独立单测，反而使调用链路变长；
- 触及 `stopGeneration`、`persistStoppedGeneration` 或跨消息打断恢复时序出现任何未覆盖的边界分支。

---

## 7. 人工拍板确认清单（开工门禁）

请确认以下 4 项后，即按本规划启动 P9 实施：

1. **首批范围与提交粒度**：确认第四轮按 **P9 → P10a → P10b → P11a → P11b → P11c** 共 6 个独立本地提交依次推进（每批跑通单测+构建+三项审计，不主动 `git push`）。
2. **`GroupWorkspaceManager` 层级与裁决登记**：确认将其落在 `data/files/` 作为 P9–P11 唯一新增的 Koin 单例（供 `ChatToolFactory` 与 `GroupChatManager` 共同向下依赖），并确认是否在 P11a 同步于[裁决台账](../../../scripts/longfile_decisions.json)为 `ChatToolFactory.kt` 登记 `split` 裁决。
3. **边界取舍**：确认 `prepareGroupRound` 归入 P11c、翻译逻辑不并入 P9、P9–P11 期间保持原有 Kotlin 包名与 `ChatService` 公开签名不变、`stopGeneration` 停止恢复核原位保留。
4. **推进方式**：确认拍板后是**连续完成 P9–P11 全部 6 个提交后统一汇报验收**，还是**每完成一大批（P9 / P10 / P11）暂停汇报一次**。

---

## 8. 第四轮验证记录（P9–P11）· 2026-12-13

本批已严格按 `P9 → P10a → P10b → P11a → P11b → P11c` 顺序连续完成全部 6 个本地原子提交（均未执行 `git push`），每批均通过定向单测、受影响源码守卫、全量 `:app:testDebugUnitTest :app:assembleDebug` 与三项仓库只读审计。

### 8.1 本地提交清单

| 批次 | 提交哈希 | 新增生产文件 / 职责 | 主要修改点 |
|---|---|---|---|
| **P9** | `bd6168d070` | [ChatAuxiliaryGenerator](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatAuxiliaryGenerator.kt)（189 行） | 抽出标题与建议生成、`AuxGenerationStrings` / `AuxMetadataStore` / `AuxTextCompleter`；同步扩展 [TitleWriteBackSourceGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TitleWriteBackSourceGuardTest.kt) |
| **P10a** | `0d77ade4a4` | [CompressionSummaryRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/CompressionSummaryRunner.kt)（330 行） | 抽出密钥脱敏、C0–C4 失败阶梯、覆盖率闸与 `TRACE_SECTION_HEADER` 附录装配；同步迁移 5 份压缩源码守卫 |
| **P10b** | `1b14f20719` | [ChatCompressionController](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatCompressionController.kt)（553 行） | 抽出每会话压缩互斥锁、预压缩与手动后台任务状态、`planCompressionWindow`、`NonCancellable` 提交段及编辑/撤回逻辑；同步扩展 6 份压缩守卫 |
| **P11a** | `bd2e231fc9` | [GroupWorkspaceManager](../../../app/src/main/java/app/androidrik/rikkahub/data/files/GroupWorkspaceManager.kt)（68 行） | 落入 `data/files/` 并注册为 [AppModule](../../../app/src/main/java/app/androidrik/rikkahub/di/AppModule.kt) Koin 单例，彻底消除 `ChatService -> ChatToolFactory` 群工作区/Linux 镜像/群技能反向读取；台账登记 `ChatToolFactory.kt` 为 `split` |
| **P11b** | `a2fd42396e` | [GroupChatManager](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupChatManager.kt)（474 行） | 抽出群创建/更新/授权/工作区与镜像门面、群记忆变更恢复与 12 步安全删除序列，`ChatService` 保留 20 个单行委托与 `captureGroupParameters` |
| **P11c** | `7eade11bbd` | [GroupDiscussionCoordinator](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinator.kt)（561 行） | 抽出点名回复、队列群聊调度、轮播/主持人讨论、轮前/轮间预算裁剪及工具审批续跑；联合扩展 [TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt) 与 [RuleReminderWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/RuleReminderWiringTest.kt)；同步修正 [design-ui-round4-chat-ia-visual-polish](../drafts/design-ui-round4-chat-ia-visual-polish.md) 因文件瘦身引起的行号引用 |

### 8.2 结构收敛实测对比（全量通过 P11c 后实测）

| 文件 | 变更前 | 变更后 | 说明 |
|---|---:|---:|---|
| [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) | 5,492 行 | **4,269 行** | 净减少 **1,223 行**；对外公开接口与 `StateFlow`/`SharedFlow` 签名 100% 不变 |
| [ChatToolFactory](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt) | 834 行 | **833 行** | 移除群底层资源宿主职责，改为向下依赖共享 `GroupWorkspaceManager` |
| 新增 6 个生产类（总计 2,175 行） | — | 68 ~ 561 行 | 全部低于 800 行阈值（[GroupWorkspaceManager](../../../app/src/main/java/app/androidrik/rikkahub/data/files/GroupWorkspaceManager.kt) 68、[ChatAuxiliaryGenerator](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatAuxiliaryGenerator.kt) 189、[CompressionSummaryRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/CompressionSummaryRunner.kt) 330、[GroupChatManager](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupChatManager.kt) 474、[ChatCompressionController](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatCompressionController.kt) 553、[GroupDiscussionCoordinator](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinator.kt) 561） |
| 新增 6 个纯 JVM 单测文件（总计 1,901 行） | — | 115 ~ 557 行 | [ChatAuxiliaryGeneratorTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatAuxiliaryGeneratorTest.kt)（235）、[CompressionSummaryRunnerTest](../../../app/src/test/java/app/androidrik/rikkahub/service/CompressionSummaryRunnerTest.kt)（219）、[ChatCompressionControllerTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatCompressionControllerTest.kt)（557）、[GroupWorkspaceManagerTest](../../../app/src/test/java/app/androidrik/rikkahub/data/files/GroupWorkspaceManagerTest.kt)（115）、[GroupChatManagerTest](../../../app/src/test/java/app/androidrik/rikkahub/service/GroupChatManagerTest.kt)（380）、[GroupDiscussionCoordinatorTest](../../../app/src/test/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinatorTest.kt)（395） |

### 8.3 终态门禁验证结果

- **全量构建与 JVM 单测**（`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`，耗时 3m56s，退出码 `0`）：
  - 全量 XML 汇总：**共 4,700 项，通过 4,698 项，跳过 2 项，失败 0 项，错误 0 项**。
  - 既有跳过的 2 项：`PurgeCausalityExperimentTest#threeArmCausalityExperiment` 与 `StorageUsageManagerTest#symlinked directories are not followed`（均与本轮重构无关）。
  - 注：过程中 `ChatCompressionControllerTest` 的群聊指纹用例曾在一轮全量跑与 `--rerun-tasks` 中出现两次偶发 `CompressionTier.TRUNCATED`，已查明 P10a/P10b 压缩代码自 `1b14f20719` 起零改动；随后在恢复干净测试文本的最终全量 `:app:testDebugUnitTest :app:assembleDebug` 中已完整通过（0 失败）。
- **IME 陷阱审计**（`python scripts/audit_ime_trap.py`）：退出码 `0`，**A = 0 / A' = 0（豁免 0）**（非阻断历史告警 B=1、C=39、E=29、G=1）。
- **超长文件审计**（`python scripts/audit_longfile.py --threshold 801`）：命中 **58** 项（待裁决 46 / 已裁决 12），新增 6 个生产类无一超标；[裁决台账](../../../scripts/longfile_decisions.json)已登记 `ChatToolFactory.kt` 为 `split` 并更新 `ChatService.kt` P9–P11 进展。
- **文档与现实一致性审计**（`python scripts/audit_docs_status.py --strict`）：**L = 0 / P = 0 / N = 0**。

---

## 9. 第四轮续批验证记录（P12–P14）· 2026-12-13

本续批按 `P12 → P13 → P10b 单测抖动修复 → P14` 顺序完成全部本地原子提交（均未执行 `git push`），`stopGeneration`、`persistStoppedGeneration`、`restoreInterruptedStream`、`withRestoredToolOutputs` 与翻译相关方法保持原地不动。

### 9.1 续批本地提交清单

| 批次 | 提交哈希 | 新增 / 修改内容 | 主要变更摘要 |
|---|---|---|---|
| **P12** | `ed5bbc7630` | [ChatMessageEditor](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageEditor.kt)（480 行）、[ChatMessageEditorTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatMessageEditorTest.kt)（557 行） | 抽出 `editMessage`、`deleteMessage`、`deleteNodeSubtree`、`switchMessageBranch`、`selectMessageNode`、`forkBranchAtMessage`、`forkConversationAtMessage`、`forkConversationFromCompressionWindow` 与 `updateMessageReasoning`；`ChatService` 收敛为委托调用 |
| **P13** | `15b13fb926` | [ChatGenerationRequestFactory](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt)（562 行）、[ChatGenerationRequestFactoryTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactoryTest.kt)（513 行） | 抽出两阶段请求制备（`prepareBase`、`preparePreCompression`、`prepareContext` 与 `filterInvalidMessageNodes`），保持压缩后重读最新会话的契约；同步更新 [MemoryAnchorWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MemoryAnchorWiringTest.kt)、[MemoryConsolidationWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/MemoryConsolidationWiringTest.kt)、[ChatTurnWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatTurnWiringTest.kt)、[TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt) |
| **Test Fix** | `bebc572e65` | [ChatCompressionControllerTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatCompressionControllerTest.kt) | 修复 §8.3 既有偶发失败的根因：群聊路径经 `publicGroupMessages`（见 [GroupCompression](../../../app/src/main/java/app/androidrik/rikkahub/data/ai/compression/GroupCompression.kt)）序列化 `speaker_id=$assistantId`，随机 UUID 有 27.8% 概率含 ≥4 段 3 位以上数字并触发覆盖率门禁，在假摘要中补回 `speaker_id=$assistantId` 彻底消除抖动 |
| **P14** | `cebea808dc` | [ChatMessageDispatcher](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt)（549 行）、[ChatMessageDispatcherTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ChatMessageDispatcherTest.kt)（510 行） | 抽出发送、插队/保任务打断、队列调度、轮中引导消费与排队附件清理；同步更新 [LoopGateWiringGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/LoopGateWiringGuardTest.kt)、[RuleReminderWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/RuleReminderWiringTest.kt)、[ThinkingDegenerationWiringTest](../../../app/src/test/java/app/androidrik/rikkahub/data/ai/ThinkingDegenerationWiringTest.kt)、[InterruptSemanticsTest](../../../app/src/test/java/app/androidrik/rikkahub/service/InterruptSemanticsTest.kt)、[ScheduledCancelIsolationGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/ScheduledCancelIsolationGuardTest.kt)、[TurnBackgroundTaskCancelGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TurnBackgroundTaskCancelGuardTest.kt)、[StopGenerationRecoveryGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/StopGenerationRecoveryGuardTest.kt)、[design-ui-round4-chat-ia-visual-polish](../drafts/design-ui-round4-chat-ia-visual-polish.md) 与[裁决台账](../../../scripts/longfile_decisions.json) |

### 9.2 结构收敛实测对比（第四轮 P9–P14 累计）

| 文件 | 第四轮前 | P11c 后 | P12–P14 后 | 说明 |
|---|---:|---:|---:|---|
| [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) | 5,492 行 | 4,269 行 | **3,512 行** | 第四轮累计净减 **1,980 行**（其中 P12→P14 净减 **757 行**：4,269 → 3,929 → 3,780 → 3,512） |
| P12–P14 新增 3 个生产类（总计 1,591 行） | — | — | 480 / 562 / 549 行 | 全部低于 800 行阈值（[ChatMessageEditor](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageEditor.kt) 480、[ChatGenerationRequestFactory](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt) 562、[ChatMessageDispatcher](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt) 549） |
| P12–P14 新增 3 个纯 JVM 单测（总计 1,580 行） | — | — | 557 / 513 / 510 行 | 均以窄接口与伪桩运行，无 Android / Room / `Dispatchers.Main` 硬依赖 |

### 9.3 终态门禁验证结果（`cebea808dc` 基线）

- **全量构建与 JVM 单测**（`.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`，耗时 3m 35s，退出码 `0`）：
  - 全量 XML 汇总（599 份报告）：**共 4,718 项，通过 4,716 项，跳过 2 项，失败 0 项，错误 0 项**。
  - 既有跳过的 2 项：`PurgeCausalityExperimentTest#threeArmCausalityExperiment` 与 `StorageUsageManagerTest#symlinked directories are not followed`（均与本轮重构无关）。
  - 过程记录：在应用 `bebc572e65` 修复前，P14 阶段两次全量跑曾命中上述 `ChatCompressionControllerTest` 27.8% 随机 UUID 覆盖率抖动（单跑通过）；补回 `speaker_id` 后全量 4,716 项可运行单测一次性全部通过。
- **IME 陷阱审计**（`python scripts/audit_ime_trap.py`）：退出码 `0`，**A = 0 / A' = 0（豁免 0）**。
- **超长文件审计**（`python scripts/audit_longfile.py --threshold 801`）：退出码 `0`，命中 **58** 项（待裁决 46 / 已裁决 12），`ChatService.kt` 已降至 **3,512** 行，P12–P14 新增 3 个生产类无一超标。
- **文档与现实一致性审计**（`python scripts/audit_docs_status.py --strict`）：退出码 `0`，**L = 0 / P = 0 / N = 0**。

### 9.4 审查收口提交（2026-12-14）

针对 P9–P14 提交的逐行审查收口，拆为两笔本地原子提交落地（均未执行 `git push`）：

| 批次 | 提交哈希 | 主要变更 | 实测结果 |
|---|---|---|---|
| **审查收口** | `f0e94430db` | 将 [GroupChatStrings](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupChatManager.kt)、[GenerationRequestStrings](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt)、[MessageDispatcherStrings](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt) 改为动态 `interface` 解决进程内语言切换冻结；加固 [TitleWriteBackSourceGuardTest](../../../app/src/test/java/app/androidrik/rikkahub/service/TitleWriteBackSourceGuardTest.kt) 匿名适配器切分边界；移除 [ChatAuxiliaryGenerator](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatAuxiliaryGenerator.kt)、[CompressionSummaryRunner](../../../app/src/main/java/app/androidrik/rikkahub/service/CompressionSummaryRunner.kt)、[ChatCompressionController](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatCompressionController.kt)、[GroupDiscussionCoordinator](../../../app/src/main/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinator.kt) 中遗留的 `android.util.Log` / `SystemClock` 依赖；清理 [ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 冗余 import（降至 **3,509** 行）并更新 [design-ui-round4-chat-ia-visual-polish](../drafts/design-ui-round4-chat-ia-visual-polish.md) 行号引用 | 定向 13 个测试类 **52/52** 通过；全量 9 个拆出类实现零 `android.*`/`androidx.*` import |
| **既有竞态修复** | `c41915e717` | 修复 [ChatMessageDispatcher](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt) `sendRetainingTasks` 中 `session.deleting` 仅退出 `synchronized` 块的问题，以及 [ChatCompressionController](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatCompressionController.kt) `maybePreCompress` `finally` 中 `preCompressJobs.remove(conversationId, job)` 的 ABA 防护，并分别补齐单元测试 | 全量 `:app:testDebugUnitTest :app:assembleDebug` 通过（599 份报告：**4,720 项，通过 4,718 项，跳过 2 项，0 失败 / 0 错误**）；IME `A=0/A'=0`、长文件命中 58（待裁决 46 / 已裁决 12）、文档 `L=0/P=0/N=0` |

### 9.5 后续提交与验证范围 · 2026-12-16 复核

12 月 14 日在 `c41915e717` 之后还有四笔提交。[ChatService](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 当前为 3,520 行，其中 [handleMessageComplete](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L1957) 为 380 行，原始基线为 871 行。

| 提交 | 当前行为及测试 |
|---|---|
| `cdfd9bb19e` | 压缩测试独立验证等待预压缩任务及后继任务注册，避免互斥锁本身的等待掩盖缺陷。 |
| `c550716009` | ChatService 与 ChatToolFactory 要求显式注入共享 GroupWorkspaceManager，移除各自创建默认实例的路径。 |
| `3d60de6256` | [准备生成上下文](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt#L459)时先登记当前回复并清除旧恢复快照，再执行可能挂起的文件记忆锚点读取。 |
| `1962cc82c5` | 群聊删除、即时发送及[手动停止](../../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L3277)使用同一会话锁。停止持久化沿用已锁定的会话，避免删除完成后重新写回。 |

本次复核读取了本地 599 份 Debug JVM 测试 XML，共 4,725 项，通过 4,723 项，跳过 2 项，失败和错误均为 0。已逐名核对上述提交新增的 5 项测试均在报告中。报告未绑定 Git 提交，不能独立证明当前 HEAD 已重新构建及全量通过。本次未重跑 Gradle 或设备测试。IME 审计 A 和 A' 均为 0。

