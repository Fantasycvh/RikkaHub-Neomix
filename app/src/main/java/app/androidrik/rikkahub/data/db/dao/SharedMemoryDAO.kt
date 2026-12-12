package app.androidrik.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.db.entity.SharedMemoryGrant
import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary
import app.androidrik.rikkahub.data.db.entity.SharedMemoryMember

// A restored database may contain a duplicate opaque ID, including in an ineligible store.
// Use the same lookup for the human preview and the runtime access check.
private const val AMBIGUOUS_PUBLIC_IDS = """
    SELECT public_id FROM MemoryEntity GROUP BY public_id HAVING COUNT(*) > 1
"""

/** Small enough to re-check before each request without loading the bodies again. */
data class SharedMemoryPath(
    val memoryId: Int,
    val sourceId: String,
    val publicId: String,
    val revision: Long,
    val membershipId: String,
    val grantId: String,
) {
    fun token(): String = "$membershipId:$grantId:$revision"
}

@Dao
interface SharedMemoryDAO {
    @Insert
    suspend fun insert(library: SharedMemoryLibrary)

    @Query("UPDATE shared_memory_library SET name = :name, revision = revision + 1 WHERE id = :id AND revision = :expected")
    suspend fun update(id: String, name: String, expected: Long): Int

    @Query("DELETE FROM shared_memory_library WHERE id = :id AND revision = :expected")
    suspend fun delete(id: String, expected: Long): Int

    @Insert
    suspend fun addMembers(members: List<SharedMemoryMember>)

    @Query("DELETE FROM shared_memory_member WHERE library_id = :libraryId AND assistant_id IN (:ids)")
    suspend fun removeMembers(libraryId: String, ids: List<String>)

    @Insert
    suspend fun addGrants(grants: List<SharedMemoryGrant>)

    @Query("DELETE FROM shared_memory_grant WHERE library_id = :libraryId AND memory_id IN (:ids)")
    suspend fun removeGrants(libraryId: String, ids: List<Int>)

    @Query("DELETE FROM shared_memory_member WHERE assistant_id IN (:ids)")
    suspend fun forgetMembers(ids: List<String>)

    @Query("DELETE FROM shared_memory_grant WHERE source_store_id IN (:ids)")
    suspend fun forgetSources(ids: List<String>)

    @Transaction
    suspend fun forgetAssistants(ids: Set<String>) {
        ids.chunked(500).forEach {
            forgetMembers(it)
            forgetSources(it)
        }
    }

    @Query("SELECT * FROM shared_memory_library ORDER BY name COLLATE NOCASE, id")
    suspend fun libraries(): List<SharedMemoryLibrary>

    @Query("SELECT * FROM shared_memory_member")
    suspend fun members(): List<SharedMemoryMember>

    @Query("SELECT * FROM shared_memory_grant")
    suspend fun grants(): List<SharedMemoryGrant>

    // Management UI only. Runtime queries always start from an authenticated member.
    @Query("""
        SELECT * FROM MemoryEntity
        WHERE assistant_id != '__global__' AND public_id != ''
          AND public_id NOT IN ($AMBIGUOUS_PUBLIC_IDS)
          AND (kind IN ('profile', 'topic') OR id IN (SELECT memory_id FROM shared_memory_grant))
        ORDER BY updated_at DESC, id DESC
    """)
    suspend fun candidates(): List<MemoryEntity>

    @Query("""
        SELECT m.id AS memoryId, m.assistant_id AS sourceId, m.public_id AS publicId,
               m.revision AS revision, member.membership_id AS membershipId, g.grant_id AS grantId
        FROM shared_memory_member AS member
        JOIN shared_memory_grant AS g ON g.library_id = member.library_id
        JOIN MemoryEntity AS m ON m.id = g.memory_id
        WHERE member.assistant_id = :recipient
          AND m.assistant_id != :recipient AND m.assistant_id != '__global__'
          AND m.assistant_id = g.source_store_id AND m.public_id = g.source_public_id
          AND m.revision = g.approved_revision AND m.kind IN ('profile', 'topic')
          AND m.public_id != '' AND m.public_id NOT IN ($AMBIGUOUS_PUBLIC_IDS)
        ORDER BY m.id
    """)
    suspend fun paths(recipient: String): List<SharedMemoryPath>

    @Query("SELECT * FROM MemoryEntity WHERE id IN (:ids) ORDER BY id")
    suspend fun rows(ids: List<Int>): List<MemoryEntity>
}
