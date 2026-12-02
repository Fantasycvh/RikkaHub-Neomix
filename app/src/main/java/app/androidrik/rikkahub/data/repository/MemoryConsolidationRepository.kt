package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.ai.PendingMemoryConversation
import app.androidrik.rikkahub.data.ai.MemoryTriggerConfig
import app.androidrik.rikkahub.data.ai.MemoryTriggerMode
import app.androidrik.rikkahub.data.ai.TriggerPath
import app.androidrik.rikkahub.data.ai.consolidationMemoryId
import app.androidrik.rikkahub.data.ai.consolidationSince
import app.androidrik.rikkahub.data.ai.fileConsolidationStoreId
import app.androidrik.rikkahub.data.ai.inTriggerScope
import app.androidrik.rikkahub.data.ai.memoryConsolidationBaseline
import app.androidrik.rikkahub.data.ai.memoryConsolidationEnabled
import app.androidrik.rikkahub.data.ai.totalUserTurns
import app.androidrik.rikkahub.data.ai.unconsolidatedTurns
import app.androidrik.rikkahub.data.db.dao.MemoryConsolidationDAO
import app.androidrik.rikkahub.data.db.dao.MemoryFileProgressDAO
import app.androidrik.rikkahub.data.db.dao.MemoryReviewCursorDAO
import app.androidrik.rikkahub.data.db.entity.MemoryReviewCursorEntity
import app.androidrik.rikkahub.data.db.entity.MemoryConsolidationEntity
import app.androidrik.rikkahub.data.db.entity.MemoryFileProgressEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

/**
 * 做梦（整理，V3）的**数据面**：进度表读写 + 「哪些会话有新内容要整理」的查询。
 *
 * 实现的是 `MemoryConsolidationWorker` 契约里**与模型无关的那四条**（`pendingOf` /
 * `memoryIdsWithUpdates` / `findPending` / `markConsolidated`）。真正吃模型的 `consolidate`
 * 属下一批（V3-b2），所以本类**暂时不实现那个接口**——半实现的接口比不实现更容易让人误以为
 * 「已经能整理了」。
 *
 * **本批不接线**（没有调用方）：接上就要求 `consolidate` 存在，否则调度器每 2 分钟空跑一次。
 *
 * 门控与基线的判据在 `data/ai/MemoryConsolidation.kt`（纯函数，可单测）；这里只管"查什么、怎么查"。
 */
class MemoryConsolidationRepository(
    private val consolidationDAO: MemoryConsolidationDAO,
    /** 当前设置里的助手列表：只有它知道「助手启用 / 记忆开关 / 做梦开关 / 全局记忆」 */
    private val assistants: suspend () -> List<Assistant>,
    /** 载入完整会话（数轮次要消息时间）：生产接 `ConversationRepository::getConversationById` */
    private val conversationLoader: suspend (Uuid) -> Conversation?,
    /**
     * 「全量复核」游标（每记忆库一行）。**为什么在这里而不是调度器**：它是**整理进度**，
     * 与 `memory_consolidation` 的每会话水位是同一类东西；调度器不许认识存储形态。
     */
    private val reviewCursorDAO: MemoryReviewCursorDAO,
    private val limitPerRun: Int = DEFAULT_LIMIT_PER_RUN,
    /** 判定「自动整理间隔」用的时钟；测试注入固定时刻，生产用真实时间 */
    private val now: () -> Long = System::currentTimeMillis,
    /** 触发方式配置（全局，Settings 注入）；决定「第 N 轮」阈值与范围门控 */
    private val config: suspend () -> MemoryTriggerConfig = { MemoryTriggerConfig() },
    private val fileProgressDAO: MemoryFileProgressDAO? = null,
    private val minimumAutoIntervalMillis: suspend () -> Long = { MIN_AUTO_INTERVAL_MS },
) {
    /**
     * 该记忆库的**全库复核水位**（已复核到的 `sortKey`，含）。无行 = 0 = 从头。
     *
     * 见 `docs/design/design-memory-retrieval-and-consolidation.md` §7：没有它，
     * 每次「整理一下」都从同一位置取一页 ⇒ 预算之外的那 3/4 永远不看。
     */
    suspend fun reviewCursor(memoryId: String): Long =
        reviewCursorDAO.getCursor(memoryId) ?: 0L

    internal suspend fun fileReviewPath(memoryId: String): String? =
        requireNotNull(fileProgressDAO).reviewPath(memoryId)

    internal suspend fun setFileReviewPath(memoryId: String, path: String?) =
        reviewCursorDAO.upsert(MemoryReviewCursorEntity(memoryId, 0L, now(), path))

    /** 推进复核水位；[cursor] 传 0 表示一轮走完、下次从头开始 */
    suspend fun setReviewCursor(memoryId: String, cursor: Long) =
        reviewCursorDAO.upsert(
            MemoryReviewCursorEntity(memoryId = memoryId, cursor = cursor, updatedAt = now()),
        )

    companion object {
        /**
         * 一次整理最多带走多少个会话（契约里「一次能处理的数量」由这里定）。
         *
         * 取 8 的理由：整理本身是一次多步模型调用，一次带太多会话会让单次运行又长又贵，
         * 而没处理完的部分下次扫库还会被捞出来（调度器每次整理后都会重扫）。
         */
        const val DEFAULT_LIMIT_PER_RUN = 8

        /**
         * **自动**整理同一记忆库的最小间隔。
         *
         * 为什么必须有：`onTurnFinished` 的规则是「一轮结束 + 空闲 2 分钟」就整理——不设间隔的话，
         * 活跃会话会变成**每 2 分钟一次后台模型调用**（一轮对话就够触发）。6 小时把上限压到
         * 每库每天 ≤4 次，同时保证「今天聊的，今晚就被整理」。
         *
         * **只约束自动路径**：`pendingOf` / `memoryIdsWithUpdates` / 自动的 `findPending` 判它，
         * 手动整理的 `findPending(manual = true)` 不判（用户显式点击即授权）。见设计稿 §7.3。
         */
        const val MIN_AUTO_INTERVAL_MS = 6L * 60 * 60 * 1000
    }

    /**
     * [conversation] 有多少轮还没整理；不需要整理时返回 null。
     *
     * 四道门控：助手存在 → 做梦开启（助手启用 + 开记忆 + 开关拨开）→ 对话不是隐身 →
     * 基线之后确实有新轮次。前三道是"要不要"，第四道是"有没有东西整理"——
     * 后者的失败必须返回 null 而不是 0 轮，否则调度器会把"没东西整理"记成一次成功的整理。
     */
    suspend fun pendingForExtraction(conversation: Conversation): PendingMemoryConversation? {
        val cfg = config()
        val assistant = assistants().firstOrNull { it.id == conversation.assistantId } ?: return null
        if (!assistant.memoryConsolidationEnabled() || !assistant.inTriggerScope(cfg)) return null
        return pendingOfIgnoringInterval(conversation, assistant, cfg = cfg.copy(mode = app.androidrik.rikkahub.data.ai.MemoryTriggerMode.IDLE))
    }

    suspend fun pendingOf(conversation: Conversation): PendingMemoryConversation? {
        val cfg = config()
        val assistant = assistants().firstOrNull { it.id == conversation.assistantId } ?: return null
        // 范围门控（决议 #5）：空集 = 全部助手；不在范围内的会话在**任何**模式下都不触发
        if (!assistant.memoryConsolidationEnabled() || !assistant.inTriggerScope(cfg)) return null
        if (!autoIntervalElapsed(listOf(assistant))) return null
        return pendingOfIgnoringInterval(conversation, assistant, cfg = cfg)
    }

    /**
     * 门控的第二层（**不含**自动频次上限）。
     *
     * 为什么拆开：上限只约束**自动**路径，而手动整理（`organize`）走的是 `findPending(manual = true)`
     * → 也会调用本函数。把上限留在公共点会让「手动整理」被静默挡住——正是契约里明确要避免的那件事。
     */
    private suspend fun pendingOfIgnoringInterval(
        conversation: Conversation,
        assistant: Assistant,
        /**
         * 手动整理：**丢掉「开关开启时刻」那一半基线**，只保留每会话的 `consolidated_at`。
         *
         * 语义是「把手动整理定义为『所有还没整理过的轮次』，不论多老」——这正是「存量历史整理」
         * 的诉求（详见 `design-memory-retrieval-and-consolidation.md` §4）。进度行仍然生效，
         * 所以不会把已整理过的轮次再灌一遍。
         */
        ignoreSince: Boolean = false,
        /** 触发配置（调用方已读则传入，免重复读 Settings）；TURN_N 判据与范围都来自它 */
        cfg: MemoryTriggerConfig? = null,
    ): PendingMemoryConversation? {
        // Group public memory is independent, even when its conversation memory switch is enabled.
        if (conversation.upstreamConfig?.groupChat != null) return null
        val memoryId = assistant.consolidationMemoryId()
        val fileStore = memoryId.fileConsolidationStoreId()
        if (!assistant.memoryConsolidationEnabled() &&
            !(fileStore != null && ignoreSince && assistant.enabled && assistant.enableMemory)
        ) return null
        if (conversation.memoryDisabled) return null
        val triggerConfig = cfg ?: config()
        val baseline = if (ignoreSince) {
            baselineOf(conversation, assistant, ignoreSince = true)
        } else {
            baselineOf(conversation, assistant)
        }
        val turns = unconsolidatedTurns(conversation, baseline, memoryId)
        if (turns <= 0) return null
        // 「第 N 轮」（决议 #1）：会话累计用户轮数首次达到阈值才触发，命中过（fired=1）不再触发。
        // 命中标记与水位在同一行提交（见 markConsolidated），这里读不到半提交状态。
        // 手动整理（ignoreSince）不受它约束——「整理所有还没整理过的轮次」不挑时机。
        if (triggerConfig.mode == MemoryTriggerMode.TURN_N && !ignoreSince) {
            val conversationId = conversation.id.toString()
            val fired = if (fileStore == null) {
                consolidationDAO.getProgress(conversationId)?.triggerTurnFired
            } else {
                requireNotNull(fileProgressDAO).get(conversationId, fileStore)?.triggerTurnFired
            }
            if ((fired ?: 0) != 0) return null
            if (totalUserTurns(conversation, memoryId.takeIf { fileStore != null }) < triggerConfig.effectiveTriggerTurn) return null
        }
        return PendingMemoryConversation(conversation.id, memoryId, turns)
    }

    /**
     * 按 id 载入完整会话（worker 要把新轮次拼成正文）。
     *
     * 暴露在仓库里而不是让 worker 直接依赖 `ConversationRepository`：worker 的策略要能用 JVM 单测
     * 钉死，而 `ConversationRepository` 是个构造很重的具体类、在单测里造不出来。
     */
    suspend fun loadConversation(id: Uuid): Conversation? = conversationLoader(id)

    /**
     * 该会话的整理基线：`max(助手开关的开启时刻, 该会话的整理进度)`（见 `memoryConsolidationBaseline`）。
     *
     * 公开给 worker：它要把水位推进到「最后一条带进模型的消息时间」，得先知道从哪儿算起。
     */
    suspend fun baselineOf(conversation: Conversation, manual: Boolean = false): Long {
        val assistant = assistants().firstOrNull { it.id == conversation.assistantId } ?: return 0L
        // Use the same mode as candidate selection; manual historical backfills ignore the enable time.
        return baselineOf(conversation, assistant, ignoreSince = manual)
    }

    internal suspend fun baselineOf(
        conversation: Conversation,
        assistant: Assistant,
        /** 见 [pendingOfIgnoringInterval]：手动整理丢掉「开启时刻」那一半，只留进度行。 */
        ignoreSince: Boolean = false,
    ): Long {
        val id = conversation.id.toString()
        val fileStore = assistant.consolidationMemoryId().fileConsolidationStoreId()
        val watermark = if (fileStore == null) consolidationDAO.getConsolidatedAt(id)
            else requireNotNull(fileProgressDAO).get(id, fileStore)?.consolidatedAt
        return memoryConsolidationBaseline(if (ignoreSince) 0L else assistant.consolidationSince(), watermark ?: 0L)
    }

    /**
     * 可能有新内容的记忆库（**粗筛**：只按会话的末尾消息时间，不保证真有新轮次）。
     *
     * 应用启动补漏用：进程被杀前没整理完的会话靠它捞回来。
     */
    suspend fun memoryIdsWithUpdates(): List<String> =
        participantsByStore()
            .filter { (_, participants) ->
                if (!autoIntervalElapsed(participants)) return@filter false
                val baseline = storeBaseline(participants)
                participants.any { assistant ->
                    candidateIds(assistant, baseline, 1).isNotEmpty()
                }
            }
            .keys
            .toList()

    /**
     * 记忆库 [memoryId] 下待整理的会话（最多 [limitPerRun] 个，新内容优先）。
     *
     * 粗筛之后**逐条精算轮数**：`last_message_at` 只能说明"可能聊了新东西"（改标题不算，
     * 但迁移/恢复旧库会让它撒谎），真正算数的是消息时间；精算为 0 的会话直接丢掉，不写进度行
     * （写了就把还没整理的内容标记成整理过了）。
     */
    suspend fun findPending(memoryId: String, path: TriggerPath = TriggerPath.AUTO, configOverride: MemoryTriggerConfig? = null): List<PendingMemoryConversation> {
        val cfg = configOverride ?: config()
        val assistants = assistants()
        val fileStore = memoryId.fileConsolidationStoreId()
        val participants = assistants.filter {
            it.consolidationMemoryId() == memoryId && (it.memoryConsolidationEnabled() ||
                (fileStore != null && path == TriggerPath.MANUAL && it.enabled && it.enableMemory))
        }
        if (participants.isEmpty()) return emptyList()
        // 6h 自动频次上限只约束 AUTO 路径：手动是用户显式授权，墙钟是用户配置的明确指令（决议 #3）。
        // 限流按**整库**参与助手算（而不是范围内的）——它是每库节流，与「整理谁」无关；
        // 共享全局库时若只看范围内助手，刚被别的助手跑过的库会被误判为「已过间隔」
        if (path == TriggerPath.AUTO && !autoIntervalElapsed(participants)) return emptyList()
        // **范围门控下沉到会话层**（rev 5）：共享全局库时，范围内助手的触发不能把同库其他
        // 助手的会话一起整理。候选查询按助手发 SQL，所以过滤参与者即可精确到「谁的会话」。
        // 基线/限流仍用全体参与者（共享库的保守语义：取最晚开启，不因范围而放宽）
        val inScopeParticipants = participants.filter { it.inTriggerScope(cfg) }
        if (inScopeParticipants.isEmpty()) return emptyList()
        // MANUAL 丢掉「开启时刻」基线（只留每会话进度行）⇒ 「所有还没整理过的轮次，不论多老」。
        // AUTO / SCHEDULED 仍用完整基线（否则刚拨开开关就会把几百个历史会话一次性灌进队列——
        // 那正是基线存在的理由；墙钟的内容口径与自动路径一致，见 TriggerPath 的表）。
        val ignoreSince = path == TriggerPath.MANUAL
        val baseline = if (ignoreSince) 0L else storeBaseline(participants)
        val byId = assistants.associateBy { it.id }
        if (fileStore != null) {
            val pending = mutableListOf<PendingMemoryConversation>()
            for (assistant in inScopeParticipants) {
                var offset = 0
                while (pending.size < limitPerRun) {
                    val page = candidateIds(assistant, baseline, limitPerRun, offset)
                    for (id in page) {
                        val conversation = Uuid.parseOrNull(id)?.let { conversationLoader(it) } ?: continue
                        if (conversation.assistantId != assistant.id) continue
                        pendingOfIgnoringInterval(conversation, assistant, ignoreSince, cfg)?.let(pending::add)
                        if (pending.size == limitPerRun) return pending
                    }
                    if (page.size < limitPerRun) break
                    offset += page.size
                }
            }
            return pending
        }
        return inScopeParticipants
            .flatMap { assistant ->
                candidateIds(assistant, baseline, limitPerRun)
            }
            .distinct()
            .mapNotNull { id ->
                val conversation = Uuid.parseOrNull(id)?.let { conversationLoader(it) } ?: return@mapNotNull null
                val assistant = byId[conversation.assistantId] ?: return@mapNotNull null
                pendingOfIgnoringInterval(conversation, assistant, ignoreSince = ignoreSince, cfg = cfg)
            }
            .take(limitPerRun)
    }

    /**
     * 把 [conversation] 现有内容都算作已整理（分叉时用）。
     */
    suspend fun markConsolidated(conversation: Conversation, now: Long = System.currentTimeMillis()) {
        markConsolidated(conversation.id, now)
        if (fileProgressDAO != null) {
            markConsolidated(conversation.id, now, "files:${conversation.assistantId}")
            markConsolidated(conversation.id, now, "files:${MemoryRepository.GLOBAL_MEMORY_ID}")
        }
    }

    /**
     * 把会话的进度推进到 [watermark]（epoch millis）。
     *
     * 整理 agent 用的是这个重载：它推进的是「最后一条**真正带进模型**的消息时间」，而不是 `now`——
     * 用 `now` 会把没装进这一轮预算、或期间刚产生的新消息一起标记成整理过了（静默漏掉）。
     */
    suspend fun markConsolidated(conversationId: Uuid, watermark: Long, memoryId: String? = null) {
        val fired = if (config().mode == MemoryTriggerMode.TURN_N) 1 else 0
        val fileStore = memoryId?.fileConsolidationStoreId()
        if (fileStore != null) {
            val dao = requireNotNull(fileProgressDAO)
            val id = conversationId.toString()
            val previous = dao.get(id, fileStore)
            dao.upsert(MemoryFileProgressEntity(id, fileStore, maxOf(watermark, previous?.consolidatedAt ?: 0), fired))
            return
        }
        consolidationDAO.upsertProgress(
            MemoryConsolidationEntity(
                conversationId = conversationId.toString(),
                consolidatedAt = watermark,
                // 「第 N 轮」的命中标记与水位**同一行同一次 REPLACE**（认领即失效，决议 #1）——
                // 不存在「水位进了、标记没进」的半提交。非 TURN_N 模式恒 0：模式切走后，
                // 下一次任何路径的水位提交会把旧标记自然归一（该模式下没人读它）。
                triggerTurnFired = fired,
            ),
        )
    }

    /**
     * 自动路径的频次上限是否已过（按库算：参与助手里最近一次整理完成的时间）。
     *
     * 从没整理过 ⇒ 允许（第一次总要跑）；否则要隔 [MIN_AUTO_INTERVAL_MS]。
     */
    private suspend fun autoIntervalElapsed(participants: List<Assistant>): Boolean {
        val last = participants.maxOf { assistant ->
            val store = assistant.consolidationMemoryId().fileConsolidationStoreId()
            val assistantId = assistant.id.toString()
            if (store == null) consolidationDAO.getLastConsolidatedAt(assistantId) ?: 0L
            else requireNotNull(fileProgressDAO).latest(assistantId, store) ?: 0L
        }
        return last <= 0L || now() - last >= minimumAutoIntervalMillis().coerceAtLeast(0L)
    }

    /**
     * 开了做梦的助手，按**记忆库**分组（同一个全局库可能被多个助手共用）。
     *
     * 分组而不是逐个助手处理：契约里整理的粒度是记忆库，一次 run 要覆盖库里所有助手的待整理会话。
     */
    private suspend fun participantsByStore(): Map<String, List<Assistant>> =
        assistants().filter {
            it.memoryConsolidationEnabled() && it.inTriggerScope(config())
        }.groupBy { it.consolidationMemoryId() }

    private suspend fun candidateIds(assistant: Assistant, baseline: Long, limit: Int, offset: Int = 0): List<String> {
        val id = assistant.id.toString()
        val store = assistant.consolidationMemoryId().fileConsolidationStoreId()
        return if (store == null) consolidationDAO.getCandidateConversationIds(id, baseline, limit)
        else requireNotNull(fileProgressDAO).candidates(id, store, baseline, limit, offset)
    }

    /**
     * 一个记忆库的基线取**参与助手的最晚开启时刻**。
     *
     * 为什么取最晚而不是最早：全局库被多个助手共用时，若取最早，某个助手刚拨开开关就会给**整库**
     * 倒灌历史——而它本来只需要对"自己开启之后"负责。取最晚是保守方向：宁可少整理，不许多花钱。
     */
    private fun storeBaseline(participants: List<Assistant>): Long =
        participants.maxOf { it.consolidationSince() }
}
