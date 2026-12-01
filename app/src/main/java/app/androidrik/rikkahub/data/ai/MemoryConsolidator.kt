package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.provider.ModelAbility
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.applyFileChange

import android.util.Log
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.MemoryConsolidationRepository
import app.androidrik.rikkahub.data.repository.MemoryProposalStore
import app.androidrik.rikkahub.data.repository.MemoryTransactionRunner
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.data.repository.MemoryProposalApplyResult
import kotlin.uuid.Uuid
import kotlinx.datetime.toInstant

/**
 * 做梦（V3）的 worker：实现 [MemoryConsolidationWorker] 契约。
 *
 * 四条数据面直接委托给 [MemoryConsolidationRepository]（门控/基线/粗筛+精算都在那儿），
 * 这里只做 [consolidate] 这一件「需要模型」的事，以及围绕它的决策：
 *
 * 1. **切轮次**（[buildConsolidationTranscript]）：按 token 预算装新轮次，装不下的不推进水位；
 * 2. **给库现状**：复用聊天注入的两层披露（换更小预算）+ 一张校准表（重要度 vs 被读次数）；
 * 3. **模型**：优先全局「做梦（记忆整理）模型」，没配再回落到快速模型、助手的聊天模型；
 * 4. **审批降级**：库的任一参与助手开着写入审批 ⇒ 整轮**只提案不改库**（见设计稿 §7.2）；
 * 5. **水位只推进到真正带进模型的位置**，失败一律不推进（内容不丢，下一轮对话或手动会再试）。
 *
 * 三条刻意的取舍：
 * - **没模型可用时不发请求、但记成一次失败**：记成「没可做的事」会让调度器每 2 分钟重扫同一批内容
 *   （空转）；记成失败会换来调度器的退避（`failed` ⇒ 不再自动重试，直到下一轮对话结束或手动触发），
 *   而**水位没推进 ⇒ 内容不丢**。这是对 §7.3「离线跳过」的实现修正，已就地更新设计稿；
 * - **自动 ≤16 步 / 手动 ≤32 步**：后台跑飞比对话里更难看，而用户显式手动的整理允许更彻底；
 * - **幂等**：重复调用时新轮次已为空 ⇒ transcript 为空且非手动 ⇒ 直接返回 null（**不发请求**）。
 */
class MemoryConsolidator(
    private val repository: MemoryConsolidationRepository,
    /** 该记忆库当前的记录（做库现状与校准表用）。生产接 `MemoryRepository::getMemoriesOfAssistant` */
    private val memories: suspend (String) -> List<AssistantMemory>,
    private val agent: MemoryConsolidationAgent,
    private val settings: suspend () -> Settings,
    /**
     * 建议的落库与应用。**只做委托**：调度器不认识存储形态（契约第 1 条），
     * 而校验/按批原子/审计留痕都在 [MemoryProposalRepository] 里。
     */
    private val proposals: MemoryProposalStore,
    private val transactions: MemoryTransactionRunner,
    private val now: () -> Long = System::currentTimeMillis,
    private val memoryFiles: MemoryFileRepository? = null,
    private val fileOrganizer: FileMemoryOrganizer? = null,
) : MemoryConsolidationWorker {

    companion object {
        private const val TAG = "MemoryConsolidator"

        /** 自动整理的步数上限（后台任务，成本优先） */
        const val MAX_AUTO_STEPS = 16

        /** 手动整理的步数上限（用户显式要求，允许更彻底；上游同样分两档） */
        const val MAX_MANUAL_STEPS = 32
    }

    override suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? =
        repository.pendingOf(conversation)

    override suspend fun extractionMemoryIds(): Set<String> {
        val settings = settings()
        return settings.assistants.filter { it.memoryConsolidationEnabled() && it.inTriggerScope(settings.memoryTriggerConfig) }
            .mapTo(hashSetOf()) { it.consolidationMemoryId() }
    }

    override suspend fun extractionCandidates(memoryId: String) = repository.findPending(
        memoryId, TriggerPath.SCHEDULED, settings().memoryTriggerConfig.copy(mode = MemoryTriggerMode.IDLE),
    )

    override suspend fun pendingForExtraction(conversation: Conversation) = repository.pendingForExtraction(conversation)

    override suspend fun extract(conversation: Conversation): MemoryConsolidationRun? {
        if (!settings().memoryExtraction.enabled) return null
        val item = repository.pendingForExtraction(conversation) ?: return null
        if (proposals.pending(item.memoryId).isNotEmpty()) return null
        return consolidateInternal(item.memoryId, setOf(conversation.id), false, extraction = conversation)
    }

    override suspend fun reviewScheduled(memoryId: String, conversationIds: Set<Uuid>) =
        consolidateInternal(memoryId, conversationIds, fullReview = true, manual = false)

    override suspend fun memoryIdsWithUpdates(): List<String> = repository.memoryIdsWithUpdates()

    override suspend fun findPending(memoryId: String, path: TriggerPath): List<PendingMemoryConversation> =
        repository.findPending(memoryId, path)

    // ---- 建议的落库与应用：只做委托（存储侧知识不进调度器，见接口契约第 1 条） ----

    override suspend fun pendingProposals(memoryId: String): List<MemoryConsolidationProposal> =
        proposals.pending(memoryId)

    override suspend fun memoryIdsWithProposals(): List<String> = proposals.memoryIdsWithPending()

    override suspend fun applyProposals(memoryId: String, ids: Set<Long>): MemoryProposalApplyResult =
        proposals.apply(memoryId, ids)

    override suspend fun rejectProposals(memoryId: String, ids: Set<Long>): Int =
        proposals.reject(memoryId, ids)

    override suspend fun markConsolidated(conversation: Conversation) =
        transactions.run { repository.markConsolidated(conversation) }

    override suspend fun consolidate(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
    ): MemoryConsolidationRun? = consolidateInternal(memoryId, conversationIds, fullReview)

    private suspend fun consolidateInternal(
        memoryId: String,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        manual: Boolean = fullReview,
        extraction: Conversation? = null,
    ): MemoryConsolidationRun? {
        val settings = settings()
        val fileStore = memoryId.fileConsolidationStoreId()
        val participants = settings.assistants.filter { it.consolidationMemoryId() == memoryId }
        if (fileStore != null) {
            return consolidateFiles(settings, memoryId, fileStore, participants, conversationIds, fullReview, manual, extraction)
        }
        if (participants.isEmpty()) return null
        if (!fullReview && conversationIds.isEmpty()) return null

        val participantIds = participants.mapTo(hashSetOf()) { it.id }
        val conversations = conversationIds.mapNotNull { id ->
            if (extraction?.id == id) extraction else repository.loadConversation(id)
        }
            .filter { it.assistantId in participantIds && !it.memoryDisabled && it.upstreamConfig?.groupChat == null }
        if (conversations.isEmpty() && !fullReview) return null
        val baselines = conversations.associate { it.id to repository.baselineOf(it, manual = manual) }
        val transcript = buildConsolidationTranscript(conversations, baselines,
            budgetTokens = settings.memoryConsolidationBudget.effectiveTranscriptTokens,
            storeId = memoryId, selectedOnly = extraction != null)

        if (transcript.text.isBlank() && !fullReview) {
            // 有轮次但没有可整理的**正文**（例如整轮只有思考/工具结果）：把水位推过去。
            // 不推进的话它会永远算「待整理」——每 2 分钟被扫一次却什么也做不了。
            transactions.run {
                transcript.consumed.forEach { repository.markConsolidated(it.conversationId, it.watermark) }
            }
            return null
        }

        val extractionModelId = extraction?.let {
            settings.memoryExtraction.modelId ?: it.currentMessages.lastOrNull { message ->
                message.role == app.androidrik.ai.core.MessageRole.ASSISTANT
            }?.modelId
        }
        val model = settings.findModelById(extractionModelId)
            ?: settings.findModelById(settings.memoryConsolidationModelId)
            ?: settings.findModelById(settings.fastModelId)
            ?: settings.findModelById(participants.first().chatModelId)
        if (model == null) {
            Log.w(TAG, "consolidate($memoryId): no model available (memoryConsolidationModelId / fastModelId / chatModelId unset)")
            return MemoryConsolidationRun(
                memoryId = memoryId,
                finishedAt = now(),
                conversationIds = conversationIds,
                fullReview = fullReview,
                error = "no model available for consolidation",
            )
        }

        val library = memories(memoryId)
        // **库快照按页下发**（`docs/design/.../design-memory-retrieval-and-consolidation.md` §7）。
        // 真机库 49 条 ≈58,489 token，而快照预算是 4K（手动一页 12K）⇒ 一次看不完；
        // 分页 + 游标是「全量复核」唯一的做法：每轮推进一页，走完一轮从头再来。
        // 手动复核的页预算**按模型窗口放开**（用户 2026-10-16 定：上限 512K、输入占 60%），
        // 于是「全量」通常一轮走完；自动路径仍是 4K（它的本职是处理新轮次）。
        val libraryBudget = if (manual) {
            manualLibraryBudget(model.effectiveContextLength(settings), settings.memoryConsolidationBudget)
        } else {
            settings.memoryConsolidationBudget.effectiveLibraryTokens
        }
        val page = pageOfLibrary(
            memories = library,
            cursor = repository.reviewCursor(memoryId),
            budgetTokens = libraryBudget,
        )
        Log.i(
            TAG,
            "consolidate($memoryId): ${conversations.size} conversation(s), " +
                "${library.size} record(s), page=${page.from}-${page.to}/${page.total} " +
                "last=${page.isLast} budget=$libraryBudget remaining=${transcript.remainingTurns} fullReview=$fullReview",
        )
        // 共享记忆库（useGlobalMemory）时，改类纪律不能由某一个助手替其他人放宽：
        // 只有**真正参与整理**的助手（开启且记忆开）都显式开启，才允许调整类型。
        // 不能拿全部同库助手做 all：未开整理/已停用的助手不参与本次整理，其开关也永远看不到，
        // 否则用户在当前助手打开开关会被一个无法操作的隐藏状态静默否决。
        val enabledParticipants = participants.filter { it.memoryConsolidationEnabled() }
        val allowKindChange = enabledParticipants.isNotEmpty() &&
            enabledParticipants.all { it.memoryConsolidationReclassify }
        val approvalRequired = participants.any { it.memoryModifyApproval || it.memoryCreateApproval }
        val outcome = agent.run(
            MemoryConsolidationRequest(
                settings = settings,
                model = model,
                memoryId = memoryId,
                libraryPrompt = buildLibraryPagePrompt(page),
                initialRevisions = page.records.associate { it.id to it.revision },
                // 用户拒绝过的改动：不喂进去，模型下一轮会原地重提同一条
                // （真机实测：同一条 `delete` 被两轮整理重复提出）
                refusedChanges = refusedChangeLines(proposals.recentlyRejected(memoryId)),
                // **校准表只列本页**：它以前列全库（含读不到正文的 id）⇒ 模型「知道 id 却看不到内容」
                // ⇒ 盲改（真机实证：同一条 edit 被逐字节重复提出）。看不到的记录就**不该出现在它面前**；
                // 确实要看，走 `memory_tool action=search` / `read`（那两条路本来就在）。
                calibrationTable = buildMemoryCalibrationTable(page.records),
                transcript = transcript.text,
                maxSteps = if (manual) settings.memoryConsolidationBudget.effectiveManualSteps else settings.memoryConsolidationBudget.effectiveAutoSteps,
                extractionConversation = extraction,
                evidenceIds = extraction?.currentMessages?.filter { message ->
                    val timestamp = message.createdAt.toInstant(kotlinx.datetime.TimeZone.currentSystemDefault()).toEpochMilliseconds()
                    val consumed = transcript.consumed.firstOrNull { it.conversationId == extraction.id }
                    timestamp > (baselines[extraction.id] ?: 0L) && consumed != null && timestamp <= consumed.watermark
                }?.mapTo(hashSetOf()) { it.id }.orEmpty(),
                // 审批开着（任一相关开关）⇒ 整轮只提案：后台没有用户可等，而"直接拒绝"会丢掉
                // 模型原本想改的内容（见 docs/design/design-memory-consolidation.md §7.2）
                proposeOnly = extraction != null || approvalRequired,
                allowKindChange = allowKindChange,
            )
        )

        // The model runs outside the transaction. In proposal mode, its suggestions and the
        // progress that consumes their evidence must become durable together, or not at all.
        // Direct-write mode already commits tool mutations during agent.run; those changes cannot
        // be rolled back here if generation or this final commit fails (not run-level exactly-once). Nested proposal writes join
        // this same Room transaction; failures propagate to the scheduler (no in-memory fallback).
        val latestSettings = if (extraction != null) this.settings() else settings
        if (extraction != null) {
            check(latestSettings.memoryExtraction.enabled && latestSettings.assistants.any {
                it.id == extraction.assistantId && it.consolidationMemoryId() == memoryId &&
                    it.memoryConsolidationEnabled() && it.inTriggerScope(latestSettings.memoryTriggerConfig)
            }) { "Memory extraction settings changed during generation" }
        }
        val needsApproval = approvalRequired || latestSettings.assistants
            .filter { it.consolidationMemoryId() == memoryId }
            .any { it.memoryModifyApproval || it.memoryCreateApproval }
        var appliedChanges = outcome.appliedChanges
        val persistedProposals = transactions.run {
            proposals.savePending(memoryId, outcome.proposals)
            val saved = proposals.pending(memoryId)
            // Extraction stages all creates, so a failed candidate cannot leave partial writes behind.
            if (extraction != null && !needsApproval && saved.isNotEmpty()) {
                val result = proposals.apply(memoryId, saved.mapTo(hashSetOf()) { it.id })
                check(result.applied == saved.size && result.stale == 0 && result.blocked == 0) {
                    "Memory extraction could not atomically apply all candidates"
                }
                appliedChanges += result.applied
            }
            transcript.consumed.forEach { repository.markConsolidated(it.conversationId, it.watermark) }
            // Library reviews advance pagination; conversation extraction leaves it unchanged.
            if (fullReview) {
                repository.setReviewCursor(memoryId, page.nextCursor)
            }
            if (outcome.proposals.isEmpty()) emptyList() else proposals.pending(memoryId)
        }
        return MemoryConsolidationRun(
            memoryId = memoryId,
            finishedAt = now(),
            conversationIds = conversationIds,
            fullReview = fullReview,
            changedMemories = appliedChanges,
            proposals = persistedProposals,
            libraryReviewed = page.to,
            libraryTotal = page.total,
            libraryPageDone = page.isLast,
        )
    }

    private suspend fun consolidateFiles(
        settings: Settings,
        memoryId: String,
        storeId: String,
        participants: List<Assistant>,
        conversationIds: Set<Uuid>,
        fullReview: Boolean,
        manual: Boolean,
        extraction: Conversation?,
    ): MemoryConsolidationRun? {
        val active = participants.filter { assistant ->
            assistant.inTriggerScope(settings.memoryTriggerConfig) &&
                if (manual) assistant.enabled && assistant.enableMemory else assistant.memoryConsolidationEnabled()
        }.associateBy { it.id }
        if (active.isEmpty() || (!fullReview && conversationIds.isEmpty()) || proposals.pending(memoryId).isNotEmpty()) {
            return null
        }
        val conversations = conversationIds.mapNotNull { repository.loadConversation(it) }
            .filter { it.assistantId in active && !it.memoryDisabled && it.upstreamConfig?.groupChat == null }
        val baselines = conversations.associate {
            it.id to repository.baselineOf(it, active.getValue(it.assistantId), ignoreSince = manual)
        }
        val transcript = buildConsolidationTranscript(conversations, baselines,
            budgetTokens = settings.memoryConsolidationBudget.effectiveTranscriptTokens,
            storeId = memoryId, selectedOnly = extraction != null)
        if (!fullReview && transcript.text.isBlank()) {
            transactions.run {
                transcript.consumed.forEach { repository.markConsolidated(it.conversationId, it.watermark, memoryId) }
            }
            return null
        }

        val files = requireNotNull(memoryFiles)
        val catalog = files.list(storeId).sortedBy { it.path }
        if (catalog.isEmpty() && transcript.text.isBlank()) {
            return MemoryConsolidationRun(memoryId, now(), emptySet(), fullReview, libraryPageDone = true)
        }
        val modelIds = listOf(extraction?.let { settings.memoryExtraction.modelId ?: it.currentMessages.lastOrNull()?.modelId }, settings.memoryConsolidationModelId, settings.fastModelId) +
            active.values.map { it.chatModelId } + settings.chatModelId
        val model = modelIds.asSequence().distinct().mapNotNull { settings.findModelById(it) }
            .firstOrNull { ModelAbility.TOOL in it.abilities }
            ?: error("No tool-capable model is available for file memory review.")
        val cursor = if (fullReview) repository.fileReviewPath(memoryId) else null
        val nextIndex = cursor?.let { path -> catalog.indexOfFirst { it.path > path } } ?: 0
        val start = nextIndex.coerceAtLeast(0)
        val page = catalog.drop(start).take(settings.memoryConsolidationBudget.effectiveFilePageSize)
        val reviewed = start + page.size
        val lastPage = reviewed == catalog.size
        val changes = requireNotNull(fileOrganizer).propose(
            settings, model, storeId, page, transcript.text, proposals.recentlyRejected(memoryId), fullReview, manual,
        )
        val approvalRequired = participants.any { it.memoryModifyApproval || it.memoryCreateApproval }
        val needsReview = approvalRequired || this@MemoryConsolidator.settings().assistants
            .filter { it.consolidationMemoryId() == memoryId }
            .any { it.memoryModifyApproval || it.memoryCreateApproval }
        val pending = transactions.run {
            if (needsReview) {
                proposals.savePending(memoryId, changes)
            } else {
                changes.forEach { files.applyFileChange(storeId, it) }
            }
            transcript.consumed.forEach { repository.markConsolidated(it.conversationId, it.watermark, memoryId) }
            if (fullReview) repository.setFileReviewPath(memoryId, page.lastOrNull()?.path?.takeUnless { lastPage })
            if (needsReview && changes.isNotEmpty()) proposals.pending(memoryId) else emptyList()
        }
        return MemoryConsolidationRun(
            memoryId = memoryId,
            finishedAt = now(),
            conversationIds = transcript.consumed.mapTo(hashSetOf()) { it.conversationId },
            fullReview = fullReview,
            changedMemories = if (needsReview) 0 else changes.size,
            proposals = pending,
            libraryReviewed = if (fullReview) reviewed else 0,
            libraryTotal = if (fullReview) catalog.size else 0,
            libraryPageDone = fullReview && lastPage,
        )
    }
}
