package app.androidrik.rikkahub.data.repository

import android.util.Log
import app.androidrik.rikkahub.data.ai.memoryQueryTokens
import app.androidrik.rikkahub.data.ai.memoryScoreBucket
import app.androidrik.rikkahub.data.ai.rankMemoriesForSearch
import app.androidrik.rikkahub.data.db.dao.MemoryDAO
import app.androidrik.rikkahub.data.db.dao.MemoryHistoryDAO
import app.androidrik.rikkahub.data.db.dao.MemoryTrashDAO
import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.db.entity.MemoryHistoryEntity
import app.androidrik.rikkahub.data.db.entity.MemoryTrashEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.model.MemoryReadSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

class MemoryRevisionConflictException(message: String) : IllegalStateException(message)

data class MemoryHistoryRecord(val event: MemoryHistoryEntity, val snapshot: MemoryEntity) {
    val chatSource: MemoryChatSource? by lazy {
        Json.chatSourceOrNull(event.snapshot)?.takeIf { it.matchesStore(event.assistantId) }
    }
}
data class MemoryTrashRecord(val tombstone: MemoryTrashEntity, val snapshot: MemoryEntity)

/** Every business write, its history, and any quota tombstones share the same Room transaction. */
class MemoryRepository(
    private val memoryDAO: MemoryDAO,
    private val transactions: MemoryTransactionRunner,
    private val historyDAO: MemoryHistoryDAO,
    private val trashDAO: MemoryTrashDAO,
    private val scheduledTasks: app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository? = null,
) {
    companion object {
        private const val TAG = "MemoryRepository"
        const val GLOBAL_MEMORY_ID = "__global__"
        const val MAX_MEMORY_COUNT = 200
        const val MAX_HISTORY_COUNT = 20
        const val MAX_DESCRIPTION_LENGTH = 150
        const val DEFAULT_SEARCH_LIMIT = 5
        const val MAX_SEARCH_LIMIT = 20
        /** 别名条数上限（工具 schema 与 UI 提示同口径，批次 3） */
        const val MAX_ALIASES = 8
        /** 单条别名长度上限 */
        const val MAX_ALIAS_LENGTH = 32
        private const val PUBLIC_ID_LENGTH = 8
        private const val PUBLIC_ID_ALPHABET = "0123456789abcdef"
    }

    private val snapshotJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * 别名（批次 3）：归一化（去空白/去重/截断）后编码成 JSON 数组列。
     * 上限 8 条、每条 <=32 字——超限静默截断而不是报错：别名是召回增益，不值得让一次写入失败。
     */
    private fun encodeAliases(aliases: List<String>): String {
        val normalized = aliases.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_ALIASES)
            .map { it.take(MAX_ALIAS_LENGTH) }
        return snapshotJson.encodeToString<List<String>>(normalized)
    }

    internal fun decodeAliases(raw: String): List<String> = runCatching {
        snapshotJson.decodeFromString<List<String>>(raw)
            .map { it.trim() }.filter { it.isNotEmpty() }
    }.getOrDefault(emptyList())

    private fun MemoryEntity.toModel() = AssistantMemory(
        id = publicId.ifBlank { id.toString() },
        content = content,
        revision = revision,
        importance = importance,
        description = description,
        aliases = decodeAliases(aliases),
        sortKey = id,
        displayOrder = displayOrder ?: id.toLong() * MEMORY_ORDER_STEP,
        updatedAt = updatedAt,
        readCount = readCount,
        lastReadAt = lastReadAt,
        isAnchor = isAnchor,
        chatReadCount = chatReadCount,
        lastChatReadAt = lastChatReadAt,
        consolidationReadCount = consolidationReadCount,
        lastConsolidationReadAt = lastConsolidationReadAt,
        kind = MemoryKind.fromStorage(kind),
        taskStatus = if (MemoryKind.fromStorage(kind) == MemoryKind.TASK) MemoryTaskStatus.fromStorage(taskStatus) else MemoryTaskStatus.OPEN,
        dueAt = if (MemoryKind.fromStorage(kind) == MemoryKind.TASK) dueAt else 0L,
    )

    /** Sharing grants access to the approved text and recall terms, never to the owner's controls or telemetry. */
    internal fun sharedProjection(row: MemoryEntity): AssistantMemory = row.toModel().copy(
        sharedReadOnly = true, isAnchor = false, displayOrder = 0,
        readCount = 0, lastReadAt = 0, chatReadCount = 0, lastChatReadAt = 0,
        consolidationReadCount = 0, lastConsolidationReadAt = 0,
    )

    private suspend fun nextDisplayOrder(storeId: String): Long = Math.addExact(
        memoryDAO.getMemoriesOfAssistant(storeId).maxOfOrNull { it.displayOrder ?: it.id.toLong() * MEMORY_ORDER_STEP } ?: 0L,
        MEMORY_ORDER_STEP,
    )

    /** Insert before a stable id (null = end). Re-read in the transaction to retain concurrent additions. */
    suspend fun moveMemory(storeId: String, memoryId: String, beforeId: String?) = transactions.run {
        val rows = memoryDAO.getMemoriesOfAssistant(storeId).sortedWith(
            compareBy<MemoryEntity> { it.displayOrder ?: it.id.toLong() * MEMORY_ORDER_STEP }.thenBy { it.id }
        )
        val moved = rows.firstOrNull { it.publicId.ifBlank { it.id.toString() } == memoryId } ?: return@run
        val others = rows.filter { it.id != moved.id }
        val target = if (beforeId == null) others.size else others.indexOfFirst {
            it.publicId.ifBlank { it.id.toString() } == beforeId
        }.takeIf { it >= 0 } ?: return@run
        val reordered = others.toMutableList().apply { add(target, moved) }
        if (reordered.map { it.id } == rows.map { it.id }) return@run
        val updates = planMemoryDisplayOrder(reordered.map {
            it.id to (it.displayOrder ?: it.id.toLong() * MEMORY_ORDER_STEP)
        }, target)
        updates.forEach { (id, order) -> check(memoryDAO.updateDisplayOrder(storeId, id, order) == 1) }
    }

    private suspend fun generatePublicId(): String {
        repeat(16) {
            val candidate = buildString(PUBLIC_ID_LENGTH) {
                repeat(PUBLIC_ID_LENGTH) { append(PUBLIC_ID_ALPHABET[Random.nextInt(PUBLIC_ID_ALPHABET.length)]) }
            }
            // Deleted public ids remain reserved so old tools/history can never reference a new record.
            if (!memoryDAO.publicIdExists(candidate) && !trashDAO.publicIdExists(candidate)) return candidate
        }
        error("Failed to generate a unique memory public id after 16 attempts")
    }

    fun getMemoriesOfAssistantFlow(assistantId: String): Flow<List<AssistantMemory>> =
        memoryDAO.getMemoriesOfAssistantFlow(assistantId).map { entities -> entities.map { it.toModel() } }

    suspend fun getMemoriesOfAssistant(assistantId: String): List<AssistantMemory> =
        memoryDAO.getMemoriesOfAssistant(assistantId).map { it.toModel() }

    fun getGlobalMemoriesFlow(): Flow<List<AssistantMemory>> = getMemoriesOfAssistantFlow(GLOBAL_MEMORY_ID)
    suspend fun getGlobalMemories(): List<AssistantMemory> = getMemoriesOfAssistant(GLOBAL_MEMORY_ID)

    /** Trusted compatibility lookup. Model-facing callers must supply a store. */
    suspend fun getMemoryById(id: String): AssistantMemory? = findEntityByPublicId(id)?.toModel()

    suspend fun getMemoryInStore(storeId: String, id: String): AssistantMemory? =
        findEntityInStore(storeId, id)?.toModel()

    /** Serialize authorization with completion, cancellation and deletion of the same memory. */
    internal suspend fun withCurrentTask(
        storeId: String, expected: AssistantMemory, authorize: suspend (AssistantMemory) -> Unit,
    ) = transactions.run {
        val latest = requireNotNull(getMemoryInStore(storeId, expected.id)) { "记忆已删除" }
        require(latest.revision == expected.revision) { "记忆已变化，请重新打开待办" }
        require(latest.kind == MemoryKind.TASK && latest.taskStatus == MemoryTaskStatus.OPEN) { "待办已结束" }
        authorize(latest)
    }

    suspend fun deleteMemoriesOfAssistant(
        assistantId: String,
        actor: String = "USER",
        reason: String = "",
    ) = transactions.run {
        memoryDAO.getMemoriesOfAssistant(assistantId).forEach {
            moveToTrash(it, System.currentTimeMillis(), "DELETE", actor, reason)
        }
    }

    suspend fun updateContent(
        id: String,
        content: String,
        importance: Float? = null,
        description: String? = null,
        now: Long = System.currentTimeMillis(),
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
        kind: MemoryKind? = null,
        dueAt: Long? = null,
        allowKindChange: Boolean = true,
        allowOpenTaskKindChange: Boolean = true,
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityByPublicId(id)) { "Memory record $id not found" }
        checkRevision(old, expectedRevision, actor)
        updateEntityContent(
            old, content, importance, description, now, actor, reason, kind, dueAt,
            allowKindChange, allowOpenTaskKindChange,
        )
    }

    suspend fun updateContentInStore(
        storeId: String,
        id: String,
        content: String,
        importance: Float? = null,
        description: String? = null,
        now: Long = System.currentTimeMillis(),
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
        kind: MemoryKind? = null,
        dueAt: Long? = null,
        allowKindChange: Boolean = true,
        allowOpenTaskKindChange: Boolean = true,
        aliases: List<String>? = null,
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityInStore(storeId, id)) { "Memory record $id not found in store" }
        checkRevision(old, expectedRevision, actor)
        updateEntityContent(
            old, content, importance, description, now, actor, reason, kind, dueAt,
            allowKindChange, allowOpenTaskKindChange, aliases, chatSource,
        )
    }

    private suspend fun updateEntityContent(
        old: MemoryEntity,
        content: String,
        importance: Float?,
        description: String?,
        now: Long,
        actor: String,
        reason: String,
        kind: MemoryKind?,
        dueAt: Long?,
        allowKindChange: Boolean,
        allowOpenTaskKindChange: Boolean,
        aliases: List<String>? = null,
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory {
        val oldKind = MemoryKind.fromStorage(old.kind)
        val nextKind = kind ?: oldKind
        // 整理开关关闭时这是第二道门禁：提示词已经禁止改类，这里保证模型即使给出 kind 也写不进去。
        // 仅「设置成同一个 kind」仍然放行（edit 常带当前类型，不应因此失败）。
        require(allowKindChange || nextKind == oldKind) {
            "Changing memory kind is disabled for this write"
        }
        // 未完成事务不能靠 edit 改类绕过 complete/drop：那样会同时丢掉状态、截止日和淘汰保护。
        // 置空/保持同类型不受影响；已关闭事务与普通记录仍可由调用方决定是否允许改类。
        val convertingOpenTask = oldKind == MemoryKind.TASK && nextKind != MemoryKind.TASK &&
            MemoryTaskStatus.fromStorage(old.taskStatus) == MemoryTaskStatus.OPEN
        require(allowOpenTaskKindChange || !convertingOpenTask) {
            "Open tasks cannot change kind; complete or drop them first"
        }
        require(nextKind != MemoryKind.TASK || !old.isAnchor) { "Task memories cannot be anchors" }
        require(dueAt == null || dueAt >= 0L) { "Invalid due date" }
        val nextStatus = if (nextKind == MemoryKind.TASK && oldKind == MemoryKind.TASK) old.taskStatus else MemoryTaskStatus.OPEN.storage
        val nextDue = if (nextKind == MemoryKind.TASK) dueAt ?: old.dueAt else 0L
        ensureRevisionAvailable(old.revision)
        requireCas(memoryDAO.updateContentFields(
            old.id, old.assistantId, content, importance?.coerceIn(0f, 1f),
            description?.let(::normalizeDescription), now, old.revision,
            nextKind.storage, nextStatus, nextDue,
            aliases?.let(::encodeAliases),
        ))
        recordHistory(old, "UPDATE", actor, reason, now, chatSource)
        return requireNotNull(memoryDAO.getMemoryById(old.id)).toModel()
    }

    suspend fun updateImportance(
        id: String,
        importance: Float,
        now: Long = System.currentTimeMillis(),
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
    ): AssistantMemory? = transactions.run {
        val old = findEntityByPublicId(id) ?: return@run null
        checkRevision(old, expectedRevision, actor)
        ensureRevisionAvailable(old.revision)
        requireCas(memoryDAO.updateImportanceFields(
            old.id, old.assistantId, importance.coerceIn(0f, 1f), now, old.revision,
        ))
        recordHistory(old, "IMPORTANCE", actor, reason, now)
        memoryDAO.getMemoryById(old.id)?.toModel()
    }

    /** Anchor changes advance revision, but never refresh content recency or overwrite telemetry. */
    suspend fun setAnchor(
        id: String,
        isAnchor: Boolean,
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
    ) = transactions.run {
        val old = findEntityByPublicId(id) ?: return@run
        checkRevision(old, expectedRevision, actor)
        require(!isAnchor || MemoryKind.fromStorage(old.kind) != MemoryKind.TASK) { "Task memories cannot be anchors" }
        if (old.isAnchor == isAnchor) return@run
        ensureRevisionAvailable(old.revision)
        requireCas(memoryDAO.updateAnchor(old.id, old.assistantId, isAnchor, old.revision))
        recordHistory(old, "ANCHOR", actor, reason, System.currentTimeMillis())
    }

    /** A single UI save: no split content/anchor writes or partially committed save. */
    suspend fun updateMemoryInStore(
        storeId: String,
        id: String,
        content: String,
        importance: Float,
        description: String,
        isAnchor: Boolean,
        expectedRevision: Long,
        now: Long = System.currentTimeMillis(),
        actor: String = "USER",
        reason: String = "",
        kind: MemoryKind? = null,
        dueAt: Long? = null,
        aliases: List<String> = emptyList(),
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityInStore(storeId, id)) { "Memory record $id not found in store" }
        checkRevision(old, expectedRevision, actor)
        replaceBusiness(old, content, importance, description, isAnchor, now, "UPDATE", actor, reason,
            kind ?: MemoryKind.fromStorage(old.kind), MemoryTaskStatus.fromStorage(old.taskStatus), dueAt ?: old.dueAt,
            aliases)
    }

    private suspend fun replaceBusiness(
        old: MemoryEntity,
        content: String,
        importance: Float,
        description: String,
        isAnchor: Boolean,
        now: Long,
        operation: String,
        actor: String,
        reason: String,
        kind: MemoryKind = MemoryKind.fromStorage(old.kind),
        taskStatus: MemoryTaskStatus = MemoryTaskStatus.fromStorage(old.taskStatus),
        dueAt: Long = old.dueAt,
        aliases: List<String> = emptyList(),
    ): AssistantMemory {
        require(kind != MemoryKind.TASK || !isAnchor) { "Task memories cannot be anchors" }
        require(dueAt >= 0L) { "Invalid due date" }
        ensureRevisionAvailable(old.revision)
        requireCas(memoryDAO.replaceBusinessFields(
            old.id, old.assistantId, content, importance.coerceIn(0f, 1f), normalizeDescription(description),
            isAnchor, now, old.revision, kind.storage,
            if (kind == MemoryKind.TASK) taskStatus.storage else MemoryTaskStatus.OPEN.storage,
            if (kind == MemoryKind.TASK) dueAt else 0L,
            encodeAliases(aliases),
        ))
        recordHistory(old, operation, actor, reason, now)
        if (kind != MemoryKind.TASK || taskStatus != MemoryTaskStatus.OPEN) stopPolicies(old)
        return requireNotNull(memoryDAO.getMemoryById(old.id)).toModel()
    }

    /** Same-content reuse is idempotent; an actual description backfill is a versioned mutation. */
    suspend fun addMemory(
        assistantId: String,
        content: String,
        importance: Float? = null,
        description: String? = null,
        now: Long = System.currentTimeMillis(),
        actor: String = "USER",
        reason: String = "",
        kind: MemoryKind = MemoryKind.TOPIC,
        dueAt: Long = 0L,
        aliases: List<String> = emptyList(),
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory = transactions.run {
        require(dueAt >= 0L) { "Invalid due date" }
        val normalized = content.trim()
        memoryDAO.getMemoriesOfAssistant(assistantId).firstOrNull {
            it.content.trim() == normalized && MemoryKind.fromStorage(it.kind) == kind &&
                (kind != MemoryKind.TASK || (MemoryTaskStatus.fromStorage(it.taskStatus) == MemoryTaskStatus.OPEN && it.dueAt == dueAt))
        }?.let { old ->
            if (!description.isNullOrBlank() && old.description.isBlank()) {
                ensureRevisionAvailable(old.revision)
                requireCas(memoryDAO.backfillDescription(
                    old.id, assistantId, normalizeDescription(description), old.revision,
                ))
                recordHistory(old, "BACKFILL", actor, reason, now, chatSource)
                return@run requireNotNull(memoryDAO.getMemoryById(old.id)).toModel()
            }
            return@run old.toModel()
        }
        val newMemory = MemoryEntity(
            assistantId = assistantId,
            content = normalized,
            publicId = generatePublicId(),
            importance = importance?.coerceIn(0f, 1f) ?: MemoryEntity.DEFAULT_IMPORTANCE,
            description = description?.let(::normalizeDescription) ?: "",
            aliases = encodeAliases(aliases),
            updatedAt = now,
            kind = kind.storage,
            dueAt = if (kind == MemoryKind.TASK) dueAt else 0L,
            displayOrder = nextDisplayOrder(assistantId),
        )
        val insertedId = memoryDAO.insertMemory(newMemory).toInt()
        recordHistory(newMemory.copy(id = insertedId), "CREATE", actor, reason, now, chatSource)
        enforceMaxCount(assistantId, now, actor, reason)
        checkNotNull(memoryDAO.getMemoryById(insertedId)) {
            "Memory capacity exceeded: new record would be evicted"
        }.toModel()
    }

    /** User-only combined create/anchor command. Tool-facing addMemory never accepts an anchor. */
    suspend fun createMemoryInStore(
        storeId: String,
        content: String,
        importance: Float = MemoryEntity.DEFAULT_IMPORTANCE,
        description: String = "",
        isAnchor: Boolean = false,
        now: Long = System.currentTimeMillis(),
        reason: String = "",
        kind: MemoryKind = MemoryKind.TOPIC,
        dueAt: Long = 0L,
        aliases: List<String> = emptyList(),
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory = transactions.run {
        require(kind != MemoryKind.TASK || !isAnchor) { "Task memories cannot be anchors" }
        val created = addMemory(
            storeId, content, importance, description, now, actor = "USER", reason = reason,
            kind = kind, dueAt = dueAt, aliases = aliases, chatSource = chatSource,
        )
        if (isAnchor && !created.isAnchor) {
            setAnchor(created.id, true, expectedRevision = created.revision, actor = "USER", reason = reason)
        }
        requireNotNull(getMemoryInStore(storeId, created.id))
    }

    suspend fun setTaskStatusInStore(
        storeId: String, id: String, status: MemoryTaskStatus, expectedRevision: Long,
        actor: String = "USER", reason: String = "", now: Long = System.currentTimeMillis(),
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityInStore(storeId, id)) { "Memory record $id not found in store" }
        setEntityTaskStatus(old, status, expectedRevision, actor, reason, now, chatSource)
    }

    suspend fun setTaskStatus(
        id: String, status: MemoryTaskStatus, expectedRevision: Long,
        actor: String = "USER", reason: String = "", now: Long = System.currentTimeMillis(),
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityByPublicId(id)) { "Memory record $id not found" }
        setEntityTaskStatus(old, status, expectedRevision, actor, reason, now)
    }

    private suspend fun setEntityTaskStatus(
        old: MemoryEntity, status: MemoryTaskStatus, expectedRevision: Long,
        actor: String, reason: String, now: Long,
        chatSource: MemoryChatSource? = null,
    ): AssistantMemory {
        checkRevision(old, expectedRevision, actor)
        require(MemoryKind.fromStorage(old.kind) == MemoryKind.TASK) { "not a task" }
        if (MemoryTaskStatus.fromStorage(old.taskStatus) == status) return old.toModel()
        ensureRevisionAvailable(old.revision)
        requireCas(memoryDAO.updateTaskStatus(old.id, old.assistantId, status.storage, old.revision))
        recordHistory(old, "TASK_STATUS", actor, reason, now, chatSource)
        if (status != MemoryTaskStatus.OPEN) stopPolicies(old)
        return requireNotNull(memoryDAO.getMemoryById(old.id)).toModel()
    }

    /** Reads change only scoped usage counters; consolidation never earns chat credit or recency. */
    suspend fun readMemory(
        id: String,
        now: Long = System.currentTimeMillis(),
        source: MemoryReadSource = MemoryReadSource.CHAT,
    ): AssistantMemory? = transactions.run {
        val old = findEntityByPublicId(id) ?: return@run null
        readEntity(old, now, source)
    }

    suspend fun readMemoryInStore(
        storeId: String,
        id: String,
        now: Long = System.currentTimeMillis(),
        source: MemoryReadSource = MemoryReadSource.CHAT,
    ): AssistantMemory? = transactions.run {
        val old = findEntityInStore(storeId, id) ?: return@run null
        readEntity(old, now, source)
    }

    private suspend fun readEntity(old: MemoryEntity, now: Long, source: MemoryReadSource): AssistantMemory? {
        val updated = when (source) {
            MemoryReadSource.CHAT -> memoryDAO.recordReadInStore(old.id, old.assistantId, now)
            MemoryReadSource.CONSOLIDATION -> memoryDAO.recordConsolidationReadInStore(old.id, old.assistantId, now)
        }
        if (updated == 0) return null
        return memoryDAO.getMemoryById(old.id)?.toModel()
    }

    /** Search is not a read-credit event. */
    suspend fun searchMemories(
        assistantId: String,
        query: String,
        limit: Int = DEFAULT_SEARCH_LIMIT,
    ): List<AssistantMemory> {
        if (limit <= 0) return emptyList()
        val tokens = memoryQueryTokens(query)
        if (tokens.isEmpty) return emptyList()
        return rankMemoriesForSearch(
            memoryDAO.getMemoriesOfAssistant(assistantId).map { it.toModel() }, tokens, limit,
        )
    }

    suspend fun copyMemories(
        fromAssistantId: String,
        toAssistantId: String,
        now: Long = System.currentTimeMillis(),
        actor: String = "USER",
        reason: String = "",
    ): Int = transactions.run {
        if (fromAssistantId == toAssistantId) return@run 0
        val memories = memoryDAO.getMemoriesOfAssistant(fromAssistantId)
        memories.forEach { source ->
            val copy = MemoryEntity(
                assistantId = toAssistantId, content = source.content, publicId = generatePublicId(),
                importance = source.importance, description = source.description,
                isAnchor = source.isAnchor, updatedAt = now,
                kind = source.kind, taskStatus = source.taskStatus, dueAt = source.dueAt,
                aliases = source.aliases,
                displayOrder = nextDisplayOrder(toAssistantId),
            )
            val id = memoryDAO.insertMemory(copy).toInt()
            recordHistory(copy.copy(id = id), "CREATE", actor, reason, now)
        }
        enforceMaxCount(toAssistantId, now, actor, reason)
        memories.size
    }

    /** Scores choose which live records move to durable trash; they never permanently destroy content. */
    private suspend fun enforceMaxCount(assistantId: String, now: Long, actor: String, reason: String) {
        val all = memoryDAO.getMemoriesOfAssistant(assistantId)
        if (all.size <= MAX_MEMORY_COUNT) return
        val excess = all.size - MAX_MEMORY_COUNT
        // Hard quota never licenses deleting anchors, profiles, or open commitments.
        // If no unprotected victims suffice, the enclosing transaction rolls back explicitly.
        val candidates = all.filter { row ->
            !row.isAnchor && MemoryKind.fromStorage(row.kind) != MemoryKind.PROFILE &&
                !(MemoryKind.fromStorage(row.kind) == MemoryKind.TASK && MemoryTaskStatus.fromStorage(row.taskStatus) == MemoryTaskStatus.OPEN)
        }
        check(candidates.size >= excess) { "Memory capacity exceeded: protected records fill the store" }
        val closed = candidates.filter { MemoryKind.fromStorage(it.kind) == MemoryKind.TASK }
        // Completion does not touch updatedAt. Its history event supplies the closing time.
        val closedAt = closed.associate { row ->
            row.id to (historyDAO.list(assistantId, row.id).firstOrNull { it.operation == "TASK_STATUS" }?.recordedAt ?: row.updatedAt)
        }
        val ordered = closed.sortedWith(compareBy<MemoryEntity> { closedAt[it.id] }.thenBy { it.id }) +
            candidates.filter { MemoryKind.fromStorage(it.kind) != MemoryKind.TASK }
                .sortedWith(compareBy<MemoryEntity> { memoryScoreBucket(it.toModel(), now) }.thenBy { it.id })
        ordered.take(excess).forEach { moveToTrash(it, now, "EVICT", actor, reason.ifBlank { "memory quota" }) }
        Log.i(TAG, "moved $excess unprotected memory(ies) to trash over $MAX_MEMORY_COUNT cap")
    }

    suspend fun deleteMemory(
        id: String,
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
    ) = transactions.run {
        val old = findEntityByPublicId(id) ?: return@run
        checkRevision(old, expectedRevision, actor)
        moveToTrash(old, System.currentTimeMillis(), "DELETE", actor, reason)
    }

    suspend fun deleteMemoryInStore(
        storeId: String,
        id: String,
        expectedRevision: Long? = null,
        actor: String = "USER",
        reason: String = "",
        chatSource: MemoryChatSource? = null,
    ): Boolean = transactions.run {
        val old = findEntityInStore(storeId, id) ?: return@run false
        checkRevision(old, expectedRevision, actor)
        moveToTrash(old, System.currentTimeMillis(), "DELETE", actor, reason, chatSource)
        true
    }

    private suspend fun moveToTrash(
        old: MemoryEntity, now: Long, operation: String, actor: String, reason: String,
        chatSource: MemoryChatSource? = null,
    ) {
        ensureRevisionAvailable(old.revision)
        // Insert uses ABORT, not REPLACE: conflicting tombstones must never be silently overwritten.
        trashDAO.insert(MemoryTrashEntity(
            memoryId = old.id, assistantId = old.assistantId, publicId = old.publicId,
            revision = old.revision + 1, snapshot = snapshotJson.encodeToString(old),
            actor = actor, reason = reason, deletedAt = now,
        ))
        requireCas(memoryDAO.deleteMemoryInStore(old.id, old.assistantId, old.revision))
        recordHistory(old, operation, actor, reason, now, chatSource)
        stopPolicies(old)
    }

    private suspend fun stopPolicies(old: MemoryEntity) {
        if (MemoryKind.fromStorage(old.kind) == MemoryKind.TASK) {
            scheduledTasks?.stopPoliciesForMemory(old.assistantId, old.publicId.ifBlank { old.id.toString() })
        }
    }

    suspend fun listHistory(storeId: String, id: String): List<MemoryHistoryRecord> = transactions.run {
        val memoryId = findEntityInStore(storeId, id)?.id ?: trashDAO.list(storeId)
            .firstOrNull { it.publicId == id || it.memoryId.toString() == id }?.memoryId ?: return@run emptyList()
        historyDAO.list(storeId, memoryId).map { event ->
            MemoryHistoryRecord(event, decodeSnapshot(event.snapshot, storeId, memoryId, event.publicId))
        }
    }

    /** Bounded, library-scoped audit history; snapshots describe the state before each mutation. */
    fun timeline(storeId: String): Flow<List<MemoryHistoryRecord>> = historyDAO.timeline(storeId).map { events ->
        events.map { event ->
            MemoryHistoryRecord(event, decodeSnapshot(event.snapshot, storeId, event.memoryId, event.publicId))
        }
    }

    suspend fun listTrash(storeId: String): List<MemoryTrashRecord> = transactions.run {
        trashDAO.list(storeId).map { tombstone ->
            MemoryTrashRecord(tombstone, decodeSnapshot(
                tombstone.snapshot, storeId, tombstone.memoryId, tombstone.publicId,
            ))
        }
    }

    /** Restore an old business state as a NEW revision, preserving the live row's current telemetry. */
    suspend fun restoreRevision(
        storeId: String,
        id: String,
        targetRevision: Long,
        expectedRevision: Long,
        now: Long = System.currentTimeMillis(),
        actor: String = "USER",
        reason: String = "",
    ): AssistantMemory = transactions.run {
        val old = requireNotNull(findEntityInStore(storeId, id)) { "Memory record $id not found in store" }
        checkRevision(old, expectedRevision, actor)
        val event = requireNotNull(historyDAO.getRevision(storeId, old.id, targetRevision)) {
            "Memory revision $targetRevision is not available"
        }
        val snapshot = decodeSnapshot(event.snapshot, storeId, old.id, old.publicId)
        replaceBusiness(
            old, snapshot.content, snapshot.importance, snapshot.description, snapshot.isAnchor,
            now, "RESTORE_REVISION", actor, reason,
            MemoryKind.fromStorage(snapshot.kind), MemoryTaskStatus.fromStorage(snapshot.taskStatus), snapshot.dueAt,
            aliases = decodeAliases(snapshot.aliases),
        )
    }

    /** A full library refuses restoration; restoring never evicts another record implicitly. */
    suspend fun restoreTrash(
        storeId: String,
        memoryId: Int,
        expectedRevision: Long,
        now: Long = System.currentTimeMillis(),
        actor: String = "USER",
        reason: String = "",
    ): AssistantMemory = transactions.run {
        val tombstone = requireNotNull(trashDAO.get(storeId, memoryId)) { "Memory trash record not found in store" }
        if (expectedRevision != tombstone.revision) {
            throw MemoryRevisionConflictException("Memory trash revision conflict")
        }
        ensureRevisionAvailable(tombstone.revision)
        check(memoryDAO.getMemoriesOfAssistant(storeId).size < MAX_MEMORY_COUNT) {
            "Memory capacity exceeded: restore requires a free slot"
        }
        check(memoryDAO.getMemoryById(memoryId) == null) { "Memory restore numeric id conflict" }
        // Legacy blank tokens are addressed by their distinct numeric IDs, not by the empty token.
        check(tombstone.publicId.isBlank() || !memoryDAO.publicIdExists(tombstone.publicId)) {
            "Memory restore public id conflict"
        }
        val snapshot = decodeSnapshot(tombstone.snapshot, storeId, memoryId, tombstone.publicId)
        check(tombstone.revision > snapshot.revision) { "Invalid memory trash revision" }
        val restored = snapshot.copy(revision = tombstone.revision + 1, updatedAt = now, displayOrder = nextDisplayOrder(storeId))
        memoryDAO.insertMemory(restored)
        requireCas(trashDAO.delete(storeId, memoryId, tombstone.revision))
        recordHistory(restored, "RESTORE_TRASH", actor, reason, now)
        restored.toModel()
    }

    private suspend fun recordHistory(
        old: MemoryEntity, operation: String, actor: String, reason: String, now: Long,
        chatSource: MemoryChatSource? = null,
    ) {
        historyDAO.insert(MemoryHistoryEntity(
            assistantId = old.assistantId, memoryId = old.id, publicId = old.publicId,
            revision = old.revision, snapshot = snapshotJson.historySnapshot(old, chatSource), operation = operation,
            actor = actor, reason = reason, recordedAt = now,
        ))
        historyDAO.prune(old.assistantId, old.id, MAX_HISTORY_COUNT)
    }

    private fun decodeSnapshot(json: String, storeId: String, memoryId: Int, publicId: String): MemoryEntity {
        val snapshot = snapshotJson.decodeFromString<MemoryEntity>(json)
        check(snapshot.assistantId == storeId && snapshot.id == memoryId && snapshot.publicId == publicId) {
            "Memory snapshot identity mismatch"
        }
        return snapshot
    }

    private fun checkRevision(old: MemoryEntity, expectedRevision: Long?, actor: String) {
        if (actor != "USER" && expectedRevision == null) {
            throw MemoryRevisionConflictException("Expected memory revision is required for $actor")
        }
        if (expectedRevision != null && old.revision != expectedRevision) {
            throw MemoryRevisionConflictException(
                "Memory revision conflict: expected $expectedRevision, found ${old.revision}",
            )
        }
    }

    private fun requireCas(affected: Int) {
        if (affected != 1) throw MemoryRevisionConflictException("Memory changed concurrently or left its store")
    }

    private fun ensureRevisionAvailable(revision: Long) {
        check(revision in 1 until Long.MAX_VALUE) { "Memory revision exhausted" }
    }

    private suspend fun findEntityInStore(storeId: String, id: String): MemoryEntity? =
        findEntityByPublicId(id)?.takeIf { it.assistantId == storeId }

    /** Public token first; legacy numeric references only fall back if that token does not exist. */
    private suspend fun findEntityByPublicId(id: String): MemoryEntity? {
        memoryDAO.getMemoryByPublicId(id)?.let { return it }
        return id.toIntOrNull()?.let { memoryDAO.getMemoryById(it) }
    }

    private fun normalizeDescription(raw: String): String = raw.trim().take(MAX_DESCRIPTION_LENGTH)
}
