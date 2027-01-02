package app.androidrik.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import app.androidrik.rikkahub.data.db.entity.MemoryRelationEntity
import app.androidrik.rikkahub.data.model.MemoryRelation
import kotlinx.coroutines.flow.Flow

private const val LIVE_RELATIONS = """
    SELECT r.* FROM memory_relation r
    JOIN MemoryEntity a ON a.id = r.fromRow AND a.assistant_id = r.storeId
        AND COALESCE(NULLIF(a.public_id, ''), CAST(a.id AS TEXT)) = r.fromId
    JOIN MemoryEntity b ON b.id = r.toRow AND b.assistant_id = r.storeId
        AND COALESCE(NULLIF(b.public_id, ''), CAST(b.id AS TEXT)) = r.toId
    WHERE r.storeId = :storeId ORDER BY r.fromRow, r.toRow, r.type
"""

data class RelationEndpoint(val id: Int, val publicId: String, val revision: Long)

@Dao
abstract class MemoryRelationDAO {
    @Query(LIVE_RELATIONS)
    abstract fun observe(storeId: String): Flow<List<MemoryRelationEntity>>

    @Query(LIVE_RELATIONS)
    abstract suspend fun list(storeId: String): List<MemoryRelationEntity>

    @Query("SELECT id, public_id AS publicId, revision FROM MemoryEntity WHERE assistant_id = :storeId")
    protected abstract suspend fun endpoints(storeId: String): List<RelationEndpoint>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insert(edge: MemoryRelationEntity): Long

    @Delete
    protected abstract suspend fun delete(edge: MemoryRelationEntity): Int

    private suspend fun resolve(storeId: String, expected: Map<String, Long>? = null) =
        endpoints(storeId).groupBy { it.publicId.ifBlank { it.id.toString() } }
            .mapNotNull { (id, rows) ->
                val row = rows.singleOrNull() ?: return@mapNotNull null
                if (expected != null && expected[id] != row.revision) null else id to row.id
            }.toMap()

    private fun MemoryRelation.bind(storeId: String, rows: Map<String, Int>): MemoryRelationEntity? {
        if (fromId == toId) return null
        val (from, to, kind) = canonical()
        val a = rows[from] ?: return null
        val b = rows[to] ?: return null
        return MemoryRelationEntity(storeId, a, b, from, to, kind)
    }

    @Transaction
    open suspend fun change(storeId: String, before: MemoryRelation?, after: MemoryRelation?): Boolean {
        if (before == null && after == null) return false
        val rows = resolve(storeId)
        val old = before?.let { it.bind(storeId, rows) ?: return false }
        val next = after?.let { it.bind(storeId, rows) ?: return false }
        val live = list(storeId)
        if (old != null && old !in live) return false
        if (old == next) return true
        if (next != null && insert(next) == -1L) return false
        if (old != null) check(delete(old) == 1)
        return true
    }

    /** Proposals never edit existing relations, even if the other direction or type was just added. */
    @Transaction
    open suspend fun acceptProposal(
        storeId: String, edge: MemoryRelation, snapshot: List<RelationEndpoint>, stillAllowed: () -> Boolean,
    ): Boolean {
        if (snapshot.size !in 2..6) return false
        val rows = resolve(storeId, snapshot.associate { it.publicId to it.revision })
        if (rows.size != snapshot.size || snapshot.any { rows[it.publicId] != it.id }) return false
        val next = edge.bind(storeId, rows) ?: return false
        val pair = setOf(next.fromRow, next.toRow)
        if (list(storeId).any { it.fromRow in pair && it.toRow in pair }) return false
        return stillAllowed() && insert(next) != -1L
    }

    /** Recheck both endpoint revisions inside the same transaction as the insert. Never overwrite local edges. */
    @Transaction
    open suspend fun merge(
        storeId: String,
        edges: List<MemoryRelation>,
        expected: Map<String, Long>,
    ): Int {
        val rows = resolve(storeId, expected)
        var added = 0
        for (edge in edges) {
            val bound = edge.bind(storeId, rows) ?: continue
            if (insert(bound) != -1L) added++
        }
        return added
    }
}
