package app.androidrik.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.uuid.Uuid

/** A library holds permissions, never a second copy of a memory. */
@Entity(tableName = "shared_memory_library")
data class SharedMemoryLibrary(
    @PrimaryKey val id: String = Uuid.random().toString(),
    val name: String,
    val revision: Long = 1,
)

@Entity(
    tableName = "shared_memory_member",
    primaryKeys = ["library_id", "assistant_id"],
    indices = [Index("assistant_id")],
    foreignKeys = [
        ForeignKey(
            entity = SharedMemoryLibrary::class,
            parentColumns = ["id"], childColumns = ["library_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SharedMemoryMember(
    @ColumnInfo("library_id") val libraryId: String,
    @ColumnInfo("assistant_id") val assistantId: String,
    // A remove/re-add cycle must never authorize replay of a previous tool result.
    @ColumnInfo("membership_id") val membershipId: String = Uuid.random().toString(),
)

@Entity(
    tableName = "shared_memory_grant",
    primaryKeys = ["library_id", "memory_id"],
    indices = [Index("memory_id"), Index("source_store_id")],
    foreignKeys = [
        ForeignKey(
            entity = SharedMemoryLibrary::class,
            parentColumns = ["id"], childColumns = ["library_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MemoryEntity::class,
            parentColumns = ["id"], childColumns = ["memory_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SharedMemoryGrant(
    @ColumnInfo("library_id") val libraryId: String,
    @ColumnInfo("memory_id") val memoryId: Int,
    @ColumnInfo("source_store_id") val sourceStoreId: String,
    @ColumnInfo("source_public_id") val sourcePublicId: String,
    @ColumnInfo("approved_revision") val approvedRevision: Long,
    @ColumnInfo("grant_id") val grantId: String = Uuid.random().toString(),
)
