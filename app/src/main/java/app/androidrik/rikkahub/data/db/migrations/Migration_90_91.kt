package app.androidrik.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.DatabaseMigrationTracker
import app.androidrik.rikkahub.data.model.conversationPreview
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.decodeSqliteJson
import app.androidrik.rikkahub.utils.replaceLoneSurrogates

private const val TAG = "Migration_90_91"
private const val LOOKBACK_NODES = 8
// 在 SQLite 侧限幅，大节点连同正文读进 CursorWindow 后再捕获 JSON 异常已经太晚。
private const val PREVIEW_MESSAGES =
    "CASE WHEN length(CAST(messages AS BLOB)) <= 1048576 THEN messages END"

/**
 * 从单个 `message_node` 的 `messages` JSON 与 `select_index` 提取纯文本摘要。
 * 解析失败/空节点/非文本消息返回 null（迁移继续往前找，不中断升级）。
 */
internal fun extractPreviewFromNodeJson(raw: String, selectIndex: Int): String? {
    val messages = runCatching {
        raw.decodeSqliteJson { JsonInstant.decodeFromString<List<UIMessage>>(it) }
    }.getOrNull() ?: return null
    if (messages.isEmpty()) return null
    val selected = messages.getOrNull(selectIndex.coerceIn(messages.indices)) ?: return null
    return conversationPreview(sequenceOf(selected))
        .takeIf { it.isNotEmpty() }
        ?.replaceLoneSurrogates()
}

private data class MigrationNodeRow(
    val messages: String?,
    val selectIndex: Int,
    val parentId: String?,
    val nodeIndex: Int,
)

/**
 * 会话表加可空 `preview` 列并从 `message_node` 倒序回填（本仓 DB 90→91）。
 *
 * 手写而非 AutoMigration：需要**回填**存量会话摘要；回填优先沿 `active_leaf_node_id`
 * 向上最多回溯 [LOOKBACK_NODES] 跳。有激活叶子时绝不跨到旁支，旧线性数据缺父指针时
 * 与 healMissingParents 一样取创建序前驱。仅无激活叶子时按创建序倒查。
 */
val Migration_90_91 = object : Migration(90, 91) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(90, 91)
        db.beginTransaction()
        try {
            db.execSQL("ALTER TABLE `ConversationEntity` ADD COLUMN `preview` TEXT")
            val conversations = db.query("SELECT id, active_leaf_node_id FROM ConversationEntity").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(cursor.getString(0) to cursor.getString(1))
                    }
                }
            }
            var filled = 0
            db.compileStatement("UPDATE ConversationEntity SET preview = ? WHERE id = ?").use { update ->
                for ((conversationId, activeLeafId) in conversations) {
                    val preview = backfillPreview(db, conversationId, activeLeafId) ?: continue
                    update.clearBindings()
                    update.bindString(1, preview)
                    update.bindString(2, conversationId)
                    update.executeUpdateDelete()
                    filled++
                }
            }
            db.setTransactionSuccessful()
            Log.i(TAG, "migrate: ConversationEntity.preview added; filled=$filled/${conversations.size}")
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }

    private fun backfillPreview(
        db: SupportSQLiteDatabase,
        conversationId: String,
        activeLeafId: String?,
    ): String? {
        if (!activeLeafId.isNullOrBlank()) {
            val visited = HashSet<String>()
            var currentId: String? = activeLeafId
            repeat(LOOKBACK_NODES) {
                val nodeId = currentId ?: return null
                if (!visited.add(nodeId)) return null
                val row = db.query(
                    "SELECT $PREVIEW_MESSAGES, select_index, parent_id, node_index FROM message_node " +
                        "WHERE id = ? AND conversation_id = ?",
                    arrayOf(nodeId, conversationId),
                ).use { cursor ->
                    if (!cursor.moveToFirst()) null
                    else MigrationNodeRow(
                        messages = if (cursor.isNull(0)) null else cursor.getString(0),
                        selectIndex = cursor.getInt(1),
                        parentId = if (cursor.isNull(2)) null else cursor.getString(2),
                        nodeIndex = cursor.getInt(3),
                    )
                } ?: return null
                row.messages?.let { extractPreviewFromNodeJson(it, row.selectIndex) }?.let { return it }
                currentId = row.parentId ?: if (row.nodeIndex <= 0) null else db.query(
                    "SELECT id FROM message_node WHERE conversation_id = ? AND node_index < ? " +
                        "ORDER BY node_index DESC LIMIT 1",
                    arrayOf<Any>(conversationId, row.nodeIndex),
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }
            return null
        }

        db.query(
            "SELECT $PREVIEW_MESSAGES, select_index FROM message_node " +
                "WHERE conversation_id = ? ORDER BY node_index DESC LIMIT ?",
            arrayOf<Any>(conversationId, LOOKBACK_NODES),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.isNull(0)) continue
                extractPreviewFromNodeJson(cursor.getString(0), cursor.getInt(1))?.let { return it }
            }
        }

        return null
    }
}
