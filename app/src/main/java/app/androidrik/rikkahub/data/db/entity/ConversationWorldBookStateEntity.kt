package app.androidrik.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/** Local, disposable timing metadata, kept separate from conversation row updates. */
@Entity(
    tableName = "conversation_world_book_state",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ConversationWorldBookStateEntity(
    @PrimaryKey
    @ColumnInfo("conversation_id")
    val conversationId: String,
    @ColumnInfo("state_json")
    val stateJson: String,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
)
