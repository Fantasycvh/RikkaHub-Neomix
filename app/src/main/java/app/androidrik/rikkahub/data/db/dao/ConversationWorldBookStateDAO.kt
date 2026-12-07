package app.androidrik.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.androidrik.rikkahub.data.db.entity.ConversationWorldBookStateEntity

@Dao
interface ConversationWorldBookStateDAO {
    @Query("SELECT * FROM conversation_world_book_state WHERE conversation_id = :conversationId")
    suspend fun get(conversationId: String): ConversationWorldBookStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: ConversationWorldBookStateEntity)

    @Query("DELETE FROM conversation_world_book_state WHERE conversation_id = :conversationId")
    suspend fun delete(conversationId: String)
}
