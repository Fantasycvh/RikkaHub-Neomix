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
    val messages: String,
    val selectIndex: Int,
    val parentId: String?,
    val nodeIndex: Int,
)

/**
 * 会话表加可空 `preview` 列并从 `message_node` 倒序回填（本仓 DB 90→91）。
 *
 * 手写而非 AutoMigration：需要**回填**存量会话摘要；回填优先沿 `active_leaf_node_id`
 * 向上最多回溯 [LOOKBACK_NODES] 跳（尊重树形分支），未命中且未到达真正的根节点时再按
 * `node_index DESC` 补查最近 [LOOKBACK_NODES] 个未访问节点。解析失败的节点跳过，不影响迁移。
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
        val visited = HashSet<String>()
        var reachedTrueRoot = false

        if (!activeLeafId.isNullOrBlank()) {
            var currentId: String? = activeLeafId
            repeat(LOOKBACK_NODES) {
                val nodeId = currentId ?: return@repeat
                if (!visited.add(nodeId)) return@repeat
                val row = db.query(
                    "SELECT messages, select_index, parent_id, node_index FROM message_node " +
                        "WHERE id = ? AND conversation_id = ?",
                    arrayOf(nodeId, conversationId),
                ).use { cursor ->
                    if (!cursor.moveToFirst()) null
                    else MigrationNodeRow(
                        messages = cursor.getString(0),
                        selectIndex = cursor.getInt(1),
                        parentId = if (cursor.isNull(2)) null else cursor.getString(2),
                        nodeIndex = cursor.getInt(3),
                    )
                } ?: run {
                    currentId = null
                    return@repeat
                }
                extractPreviewFromNodeJson(row.messages, row.selectIndex)?.let { return it }
                if (row.parentId == null) {
                    reachedTrueRoot = (row.nodeIndex == 0)
                    currentId = null
                } else {
                    currentId = row.parentId
                }
            }
        }

        if (!reachedTrueRoot) {
            db.query(
                "SELECT id, messages, select_index FROM message_node " +
                    "WHERE conversation_id = ? ORDER BY node_index DESC LIMIT ?",
                arrayOf<Any>(conversationId, LOOKBACK_NODES),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val nodeId = cursor.getString(0)
                    if (nodeId in visited) continue
                    extractPreviewFromNodeJson(cursor.getString(1), cursor.getInt(2))?.let { return it }
                }
            }
        }

        return null
    }
}
