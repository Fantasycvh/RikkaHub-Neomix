package app.androidrik.rikkahub.data.repository

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal enum class FailureReason { EMPTY, NETWORK, HTTP, UNKNOWN }

/** Only identifiers and closed categories. Never serialize a Throwable, prompt or provider response. */
@Serializable
internal data class GenerationFailure(
    val conversationId: Uuid,
    val sourceId: Uuid,
    val branch: String,
    val leafId: Uuid,
    val attemptId: Uuid,
    val reason: FailureReason,
    val status: Int?,
    val retryable: Boolean,
    val timestamp: Long,
)

/** Device-local, bounded UI state. Not a message, preference, or part of the Room/backup graph. */
class GenerationFailureStore(noBackupDir: File) {
    private val file = File(noBackupDir, FILE_NAME)
    private val mutex = Mutex()
    private val state = MutableStateFlow<List<GenerationFailure>?>(null)

    internal fun observe(id: Uuid) = state.onStart { access { } }
        .map { rows -> rows.orEmpty().filter { it.conversationId == id } }
        .distinctUntilChanged()

    internal fun isCurrent(record: GenerationFailure) = state.value?.contains(record) == true

    // A cold store may contain records on disk. Avoid a second tree walk on ordinary saves after loading.
    internal fun mayHaveRecords(id: Uuid) = state.value?.any { it.conversationId == id } != false

    internal suspend fun current(id: Uuid, branch: String, leafId: Uuid): GenerationFailure? {
        // Regeneration can start before the UI's first collector has loaded the on-disk records.
        if (state.value == null) access { }
        return rows.find { it.conversationId == id && it.branch == branch && it.leafId == leafId }
    }

    internal suspend fun save(record: GenerationFailure, stillCurrent: () -> Boolean): Boolean = access {
        if (!stillCurrent()) return@access false
        val kept = rows.filterNot {
            it.conversationId == record.conversationId && it.branch == record.branch && it.leafId == record.leafId
        }
        val updated = kept.takeLast(MAX_RECORDS - 1) + record
        write(updated)
        if (!stillCurrent()) {
            write(rows)
            return@access false
        }
        state.value = updated
        true
    } == true

    internal suspend fun dismiss(id: Uuid, attempt: Uuid) = remove {
        it.conversationId == id && it.attemptId == attempt
    }

    internal suspend fun clearConversation(id: Uuid) = remove { it.conversationId == id }

    internal suspend fun removeMessages(id: Uuid, removed: Set<Uuid>) = remove {
        it.conversationId == id && (it.sourceId in removed || it.leafId in removed)
    }

    private suspend fun remove(matches: (GenerationFailure) -> Boolean) {
        access {
            val next = rows.filterNot(matches)
            if (next.size != rows.size) {
                write(next)
                state.value = next
            }
        }
    }

    private val rows get() = state.value.orEmpty()

    private suspend fun <T> access(block: () -> T): T? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (state.value == null) {
                    state.value = if (file.length() in 1L..MAX_BYTES) {
                        runCatching { Json.decodeFromString<List<GenerationFailure>>(file.readText()) }
                            .getOrNull().orEmpty().takeLast(MAX_RECORDS)
                    } else emptyList()
                }
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Diagnostics are best effort: never fail generation, deletion, or dispatch because of them.
                null
            }
        }
    }

    private fun write(next: List<GenerationFailure>) {
        if (next.isEmpty()) {
            Files.deleteIfExists(file.toPath())
            return
        }
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        try {
            temp.outputStream().use {
                it.write(Json.encodeToString(next).toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "generation-failures-v1.json"
        private const val MAX_RECORDS = 512
        private const val MAX_BYTES = 512L * 1024

        /** Called before Koin starts, never concurrently with the live store. */
        fun clearForDatabaseChange(noBackupDir: File) {
            runCatching { File(noBackupDir, FILE_NAME).delete() }
            runCatching { File(noBackupDir, "$FILE_NAME.tmp").delete() }
        }
    }
}
