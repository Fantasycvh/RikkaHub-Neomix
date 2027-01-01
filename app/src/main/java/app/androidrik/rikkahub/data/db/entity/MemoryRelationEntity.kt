package app.androidrik.rikkahub.data.db.entity

import androidx.room.Entity
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType

/**
 * A soft-deleted endpoint lives in memory_trash, not MemoryEntity. Retain the edge while hidden;
 * the live join requires BOTH row and public identities in the same store on restoration.
 */
@Entity(
    tableName = "memory_relation",
    primaryKeys = ["storeId", "fromRow", "toRow", "fromId", "toId", "type"],
)
data class MemoryRelationEntity(
    val storeId: String,
    val fromRow: Int,
    val toRow: Int,
    val fromId: String,
    val toId: String,
    val type: MemoryRelationType,
) {
    fun relation() = MemoryRelation(fromId, toId, type)
}
