package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.db.entity.MemoryFileEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MAX_MEMORY_FILE_BYTES
import app.androidrik.rikkahub.data.repository.MemoryFileException
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.normalizeMemoryFilePath
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

const val ASSISTANT_MEMORY_BUNDLE_VERSION = 1
const val MAX_MEMORY_BUNDLE_BYTES = 16 * 1024 * 1024
private const val MAX_MEMORY_FILES_COUNT = 200

private val memoryTransferJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

@Serializable
data class AssistantMemoryBundle(
    val formatVersion: Int = ASSISTANT_MEMORY_BUNDLE_VERSION,
    val exportedAt: Long = 0L,
    val assistantName: String = "",
    val sourceMode: String = MemoryMode.ENTRIES.name,
    val entries: List<ExportedMemoryEntry> = emptyList(),
    val files: List<ExportedMemoryFile> = emptyList(),
    val relations: List<ExportedMemoryRelation> = emptyList(),
)

@Serializable
data class ExportedMemoryRelation(val fromIndex: Int, val toIndex: Int, val type: String)

@Serializable
data class ExportedMemoryEntry(
    val content: String,
    val description: String = "",
    val importance: Float = MemoryEntity.DEFAULT_IMPORTANCE,
    val aliases: List<String> = emptyList(),
    val kind: String = MemoryKind.TOPIC.storage,
    val taskStatus: String = MemoryTaskStatus.OPEN.storage,
    val dueAt: Long = 0L,
    val isAnchor: Boolean = false,
    val updatedAt: Long = 0L,
)

@Serializable
data class ExportedMemoryFile(
    val path: String,
    val content: String,
    val pinned: Boolean = false,
    val updatedAt: Long = 0L,
)

enum class MemoryImportConflictPolicy {
    OVERWRITE,
    SKIP,
}

data class MemoryImportCounts(
    val added: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
    val skipped: Int = 0,
    val relationsAdded: Int = 0,
) {
    operator fun plus(other: MemoryImportCounts) = MemoryImportCounts(
        added = added + other.added,
        updated = updated + other.updated,
        unchanged = unchanged + other.unchanged,
        skipped = skipped + other.skipped,
        relationsAdded = relationsAdded + other.relationsAdded,
    )
}

data class MemoryImportConflict(
    val isFile: Boolean,
    val label: String,
    val detail: String,
)

data class NormalizedImportEntry(
    val content: String,
    val description: String,
    val importance: Float,
    val aliases: List<String>,
    val kind: MemoryKind,
    val taskStatus: MemoryTaskStatus,
    val dueAt: Long,
    val isAnchor: Boolean,
)

data class NormalizedImportFile(
    val path: String,
    val content: String,
    val pinned: Boolean,
)

sealed interface EntryImportAction {
    data class Add(val entry: NormalizedImportEntry) : EntryImportAction
    data class Update(val existing: AssistantMemory, val entry: NormalizedImportEntry) : EntryImportAction
}

sealed interface FileImportAction {
    val file: NormalizedImportFile
    val expectedRevision: String?
    data class Add(override val file: NormalizedImportFile) : FileImportAction {
        override val expectedRevision: String? get() = null
    }
    data class Update(val existing: MemoryFileEntity, override val file: NormalizedImportFile) : FileImportAction {
        override val expectedRevision: String get() = existing.revision
    }
}

/** 用预览时的版本进行事务内校验，null 只允许创建，不允许覆盖。 */
internal suspend fun MemoryFileRepository.applyImportAction(storeId: String, action: FileImportAction) =
    writeFile(storeId, action.file.path, action.expectedRevision, action.file.pinned) { action.file.content }

data class PendingRelation(
    val from: NormalizedImportEntry,
    val to: NormalizedImportEntry,
    val type: MemoryRelationType,
)

/** Only entries confirmed by this import are eligible. Never resolve by a source store ID. */
internal fun List<PendingRelation>.resolveRelations(
    accepted: Map<NormalizedImportEntry, AssistantMemory>,
): List<MemoryRelation> = mapNotNull { edge ->
    val a = accepted[edge.from] ?: return@mapNotNull null
    val b = accepted[edge.to] ?: return@mapNotNull null
    if (a.id == b.id) return@mapNotNull null
    MemoryRelation(a.id, b.id, edge.type).canonical()
}.distinct()

data class MemoryImportPlan(
    val bundle: AssistantMemoryBundle,
    val policy: MemoryImportConflictPolicy,
    val entryActions: List<EntryImportAction>,
    val fileActions: List<FileImportAction>,
    val entryCounts: MemoryImportCounts,
    val fileCounts: MemoryImportCounts,
    val conflicts: List<MemoryImportConflict>,
    val warnings: List<String>,
    val relations: List<PendingRelation> = emptyList(),
    val unchangedEndpoints: Map<NormalizedImportEntry, AssistantMemory> = emptyMap(),
    val targetStoreId: String? = null,
) {
    val totalCounts: MemoryImportCounts get() = entryCounts + fileCounts
    val mutationCount: Int get() = entryActions.size + fileActions.size + relations.size
}

fun encodeAssistantMemoryBundle(
    assistantName: String,
    sourceMode: MemoryMode,
    entries: List<AssistantMemory>,
    files: List<MemoryFileEntity>,
    now: Long = System.currentTimeMillis(),
    relations: List<MemoryRelation> = emptyList(),
): String {
    val indices = entries.indices.groupBy { entries[it].id }.mapValues { it.value.singleOrNull() }
    val bundle = AssistantMemoryBundle(
        formatVersion = ASSISTANT_MEMORY_BUNDLE_VERSION,
        exportedAt = now,
        assistantName = assistantName,
        sourceMode = sourceMode.name,
        relations = relations.mapNotNull { relation ->
            val from = indices[relation.fromId] ?: return@mapNotNull null
            val to = indices[relation.toId] ?: return@mapNotNull null
            ExportedMemoryRelation(from, to, relation.type.name)
        },
        entries = entries.map { entry ->
            ExportedMemoryEntry(
                content = entry.content,
                description = entry.description,
                importance = entry.importance,
                aliases = entry.aliases,
                kind = entry.kind.storage,
                taskStatus = entry.taskStatus.storage,
                dueAt = entry.dueAt,
                isAnchor = if (entry.kind == MemoryKind.TASK) false else entry.isAnchor,
                updatedAt = entry.updatedAt,
            )
        },
        files = files.map { file ->
            ExportedMemoryFile(
                path = file.path,
                content = file.content,
                pinned = file.anchorId != null,
                updatedAt = file.updatedAt,
            )
        },
    )
    return memoryTransferJson.encodeToString(AssistantMemoryBundle.serializer(), bundle)
}

fun decodeAssistantMemoryBundle(rawJson: String): AssistantMemoryBundle {
    val bytes = rawJson.toByteArray(Charsets.UTF_8)
    require(bytes.size <= MAX_MEMORY_BUNDLE_BYTES) {
        "Memory bundle exceeds ${MAX_MEMORY_BUNDLE_BYTES / (1024 * 1024)} MiB limit"
    }
    val element = memoryTransferJson.parseToJsonElement(rawJson)
    require(element is JsonObject) { "Memory bundle must be a JSON object" }
    val hasKnownKey = "formatVersion" in element || "entries" in element || "files" in element
    require(hasKnownKey) { "Unrecognized memory bundle format" }
    val version = element["formatVersion"]?.jsonPrimitive?.intOrNull ?: ASSISTANT_MEMORY_BUNDLE_VERSION
    require(version in 1..ASSISTANT_MEMORY_BUNDLE_VERSION) {
        "Unsupported memory bundle version: $version"
    }
    return memoryTransferJson.decodeFromJsonElement(AssistantMemoryBundle.serializer(), element)
        .copy(formatVersion = version)
}

private data class EntryKey(val content: String, val kind: MemoryKind)

fun planAssistantMemoryImport(
    bundle: AssistantMemoryBundle,
    existingEntries: List<AssistantMemory>,
    existingFiles: List<MemoryFileEntity>,
    policy: MemoryImportConflictPolicy = MemoryImportConflictPolicy.OVERWRITE,
): MemoryImportPlan {
    val warnings = mutableListOf<String>()
    val conflicts = mutableListOf<MemoryImportConflict>()

    // 1. Entries planning: normalize, deduplicate inside bundle (keep last), then diff against existing.
    var entrySkipped = 0
    val dedupedEntries = linkedMapOf<EntryKey, NormalizedImportEntry>()
    val sourceIndices = mutableMapOf<EntryKey, Int>()
    val unchangedEndpoints = mutableMapOf<NormalizedImportEntry, AssistantMemory>()
    bundle.entries.forEachIndexed { index, raw ->
        val normalized = normalizeEntry(raw)
        if (normalized == null) {
            entrySkipped++
            warnings += "Entry #${index + 1}: empty content skipped"
            return@forEachIndexed
        }
        val key = EntryKey(normalized.content, normalized.kind)
        sourceIndices[key] = if (key in sourceIndices) -1 else index
        if (key in dedupedEntries) {
            entrySkipped++
            warnings += "Entry duplicate in bundle: ${normalized.content.take(40)}"
        }
        dedupedEntries[key] = normalized
    }

    val existingEntryMap = existingEntries.groupBy { EntryKey(it.content.trim(), it.kind) }
    val entryActions = mutableListOf<EntryImportAction>()
    var entryAdded = 0
    var entryUpdated = 0
    var entryUnchanged = 0
    var projectedEntryCount = existingEntries.size

    dedupedEntries.forEach { (key, incoming) ->
        val existing = existingEntryMap[key]?.last()
        if (existing != null) {
            if (entryMatches(existing, incoming)) {
                entryUnchanged++
                unchangedEndpoints[incoming] = existing
            } else {
                conflicts += MemoryImportConflict(
                    isFile = false,
                    label = incoming.description.ifBlank { incoming.content.take(48) },
                    detail = buildEntryConflictDetail(existing, incoming),
                )
                if (policy == MemoryImportConflictPolicy.OVERWRITE) {
                    entryActions += EntryImportAction.Update(existing, incoming)
                    entryUpdated++
                } else {
                    entrySkipped++
                }
            }
        } else {
            if (projectedEntryCount >= MemoryRepository.MAX_MEMORY_COUNT) {
                entrySkipped++
                warnings += "Entry limit (${MemoryRepository.MAX_MEMORY_COUNT}) reached; skipped: ${incoming.content.take(40)}"
            } else {
                entryActions += EntryImportAction.Add(incoming)
                entryAdded++
                projectedEntryCount++
            }
        }
    }

    // 2. Files planning: validate path/size, deduplicate inside bundle (keep last), then diff against existing.
    var fileSkipped = 0
    val dedupedFiles = linkedMapOf<String, NormalizedImportFile>()
    bundle.files.forEachIndexed { index, raw ->
        val normalizedPath = try {
            normalizeMemoryFilePath(raw.path)
        } catch (error: MemoryFileException) {
            fileSkipped++
            warnings += "File #${index + 1} (${raw.path}): ${error.reason.detail}"
            return@forEachIndexed
        }
        if (raw.content.toByteArray(Charsets.UTF_8).size > MAX_MEMORY_FILE_BYTES) {
            fileSkipped++
            warnings += "File $normalizedPath: exceeds 48 KiB limit"
            return@forEachIndexed
        }
        if (normalizedPath in dedupedFiles) {
            fileSkipped++
            warnings += "File duplicate in bundle: $normalizedPath"
        }
        dedupedFiles[normalizedPath] = NormalizedImportFile(
            path = normalizedPath,
            content = raw.content,
            pinned = raw.pinned,
        )
    }

    val existingFileMap = existingFiles.associateBy { it.path }
    val fileActions = mutableListOf<FileImportAction>()
    var fileAdded = 0
    var fileUpdated = 0
    var fileUnchanged = 0
    var projectedFileCount = existingFiles.size

    dedupedFiles.forEach { (path, incoming) ->
        val existing = existingFileMap[path]
        if (existing != null) {
            val existingPinned = existing.anchorId != null
            if (existing.content == incoming.content && existingPinned == incoming.pinned) {
                fileUnchanged++
            } else {
                conflicts += MemoryImportConflict(
                    isFile = true,
                    label = path,
                    detail = buildFileConflictDetail(existing, incoming),
                )
                if (policy == MemoryImportConflictPolicy.OVERWRITE) {
                    fileActions += FileImportAction.Update(existing, incoming)
                    fileUpdated++
                } else {
                    fileSkipped++
                }
            }
        } else {
            if (projectedFileCount >= MAX_MEMORY_FILES_COUNT) {
                fileSkipped++
                warnings += "File limit ($MAX_MEMORY_FILES_COUNT) reached; skipped: $path"
            } else {
                fileActions += FileImportAction.Add(incoming)
                fileAdded++
                projectedFileCount++
            }
        }
    }

    // Entry deduplication keeps the last record; it must not also merge graph identities.
    val eligible = unchangedEndpoints.keys + entryActions.map { action ->
        when (action) {
            is EntryImportAction.Add -> action.entry
            is EntryImportAction.Update -> action.entry
        }
    }
    val endpoints = sourceIndices.mapNotNull { (key, index) ->
        val entry = dedupedEntries.getValue(key)
        if (index < 0 || existingEntryMap[key].orEmpty().size > 1 || entry !in eligible) null else index to entry
    }.toMap()
    val relations = bundle.relations.mapNotNull { edge ->
        val a = endpoints[edge.fromIndex] ?: return@mapNotNull null
        val b = endpoints[edge.toIndex] ?: return@mapNotNull null
        val type = MemoryRelationType.entries.find { it.name == edge.type } ?: return@mapNotNull null
        if (a == b) return@mapNotNull null
        if (type.symmetric && edge.fromIndex > edge.toIndex) PendingRelation(b, a, type)
        else PendingRelation(a, b, type)
    }.distinct()
    val discarded = bundle.relations.size - relations.size
    if (discarded > 0) warnings += "Skipped $discarded duplicate, invalid or ambiguous memory relations"

    return MemoryImportPlan(
        bundle = bundle,
        policy = policy,
        entryActions = entryActions,
        fileActions = fileActions,
        entryCounts = MemoryImportCounts(
            added = entryAdded,
            updated = entryUpdated,
            unchanged = entryUnchanged,
            skipped = entrySkipped,
        ),
        fileCounts = MemoryImportCounts(
            added = fileAdded,
            updated = fileUpdated,
            unchanged = fileUnchanged,
            skipped = fileSkipped,
        ),
        conflicts = conflicts,
        warnings = warnings,
        relations = relations,
        unchangedEndpoints = unchangedEndpoints,
    )
}

private fun normalizeEntry(raw: ExportedMemoryEntry): NormalizedImportEntry? {
    val content = raw.content.trim()
    if (content.isEmpty()) return null
    val kind = MemoryKind.fromStorage(raw.kind)
    val importance = if (raw.importance.isFinite()) {
        raw.importance.coerceIn(0f, 1f)
    } else {
        MemoryEntity.DEFAULT_IMPORTANCE
    }
    val description = raw.description.trim().take(MemoryRepository.MAX_DESCRIPTION_LENGTH)
    val aliases = raw.aliases
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MemoryRepository.MAX_ALIASES)
        .map { it.take(MemoryRepository.MAX_ALIAS_LENGTH) }
    val isAnchor = if (kind == MemoryKind.TASK) false else raw.isAnchor
    val taskStatus = if (kind == MemoryKind.TASK) {
        MemoryTaskStatus.fromStorage(raw.taskStatus)
    } else {
        MemoryTaskStatus.OPEN
    }
    val dueAt = if (kind == MemoryKind.TASK) raw.dueAt.coerceAtLeast(0L) else 0L
    return NormalizedImportEntry(
        content = content,
        description = description,
        importance = importance,
        aliases = aliases,
        kind = kind,
        taskStatus = taskStatus,
        dueAt = dueAt,
        isAnchor = isAnchor,
    )
}

private fun entryMatches(existing: AssistantMemory, incoming: NormalizedImportEntry): Boolean {
    if (existing.description != incoming.description) return false
    if (abs(existing.importance - incoming.importance) >= 0.001f) return false
    if (existing.aliases != incoming.aliases) return false
    if (existing.isAnchor != incoming.isAnchor) return false
    if (incoming.kind == MemoryKind.TASK) {
        if (existing.taskStatus != incoming.taskStatus) return false
        if (existing.dueAt != incoming.dueAt) return false
    }
    return true
}

private fun buildEntryConflictDetail(existing: AssistantMemory, incoming: NormalizedImportEntry): String {
    val diffs = mutableListOf<String>()
    if (existing.description != incoming.description) diffs += "description"
    if (abs(existing.importance - incoming.importance) >= 0.001f) diffs += "importance"
    if (existing.aliases != incoming.aliases) diffs += "aliases"
    if (existing.isAnchor != incoming.isAnchor) diffs += "anchor"
    if (incoming.kind == MemoryKind.TASK) {
        if (existing.taskStatus != incoming.taskStatus) diffs += "status"
        if (existing.dueAt != incoming.dueAt) diffs += "dueAt"
    }
    return diffs.joinToString(", ")
}

private fun buildFileConflictDetail(existing: MemoryFileEntity, incoming: NormalizedImportFile): String {
    val diffs = mutableListOf<String>()
    if (existing.content != incoming.content) {
        diffs += "${existing.content.length} → ${incoming.content.length} chars"
    }
    if ((existing.anchorId != null) != incoming.pinned) {
        diffs += "pinned"
    }
    return diffs.joinToString(", ")
}
