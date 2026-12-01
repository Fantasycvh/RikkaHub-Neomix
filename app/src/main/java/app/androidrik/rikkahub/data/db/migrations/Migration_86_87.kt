package app.androidrik.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.androidrik.rikkahub.data.db.DatabaseMigrationTracker
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig

/** Index existing valid group configs without replacing identities, nodes or attachments. */
val Migration_86_87 = object : Migration(86, 87) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(86, 87)
        try {
            db.execSQL("ALTER TABLE conversationentity ADD COLUMN conversation_kind TEXT NOT NULL DEFAULT 'direct'")
            db.query("SELECT id, upstream_config FROM conversationentity WHERE upstream_config IS NOT NULL").use { rows ->
                while (rows.moveToNext()) {
                    val group = runCatching { UpstreamConversationConfig.fromLegacyJson(rows.getString(1))?.groupChat }.getOrNull()
                    if (group != null) db.execSQL(
                        "UPDATE conversationentity SET conversation_kind = 'group', folder_id = '' WHERE id = ?", arrayOf(rows.getString(0)),
                    )
                }
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS index_conversationentity_conversation_kind ON conversationentity(conversation_kind)")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
