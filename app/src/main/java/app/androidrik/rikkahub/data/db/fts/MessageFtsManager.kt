package app.androidrik.rikkahub.data.db.fts

import android.util.Log
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GROUP_CONVERSATION_KIND
import app.androidrik.rikkahub.utils.replaceLoneSurrogates
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class MessageSearchResult(
    val nodeId: String,
    val messageId: String,
    val conversationId: String,
    val title: String,
    val updateAt: Instant,
    val snippet: String,
    val isGroupChat: Boolean = false,
    val groupSpeakerId: String? = null,
    val groupSpeakerName: String? = null,
)

enum class MessageSearchSort(val orderBy: String) {
    RELEVANCE("message_fts.rank, conversation.update_at DESC"),
    NEWEST_FIRST("conversation.update_at DESC, message_fts.rank"),
    OLDEST_FIRST("conversation.update_at ASC, message_fts.rank"),
}

private const val TAG = "MessageFtsManager"

/** DELETE ... IN (?) 的分批上限（SQLite 变量数上限 999，留余量）。 */
private const val SQLITE_CHUNK = 500

// Speaker labels are optional. Keep large group nodes out of Android's CursorWindow.
private const val MAX_SPEAKER_PROJECTION_BYTES = 512 * 1024

/**
 * 建立消息索引用到的表，每次打开数据库时调用。
 *
 * message_fts 是 FTS5 虚表，除 rowid 外的列都无法用索引定位，按 conversation_id 删除会扫描全部消息；
 * 所以另用普通表 message_fts_rowid 记录每行索引属于哪个会话，按会话增删都先经它查出 rowid。
 * title、update_at 两列已不再写入，搜索时从 conversationentity 读取，保留只是为了已有索引不用重建。
 */
fun createMessageFtsTables(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS message_fts USING fts5(
            text,
            node_id UNINDEXED,
            message_id UNINDEXED,
            conversation_id UNINDEXED,
            title UNINDEXED,
            update_at UNINDEXED,
            tokenize = 'simple'
        )
        """.trimIndent()
    )
    val hasRowidTable = db.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'message_fts_rowid'")
        .use { it.moveToFirst() }
    if (hasRowidTable) return
    db.beginTransaction()
    try {
        db.execSQL("CREATE TABLE message_fts_rowid(fts_rowid INTEGER PRIMARY KEY, conversation_id TEXT NOT NULL)")
        db.execSQL("CREATE INDEX index_message_fts_rowid_conversation_id ON message_fts_rowid(conversation_id)")
        // 旧版本建好的索引只需补上对应关系，读一遍 message_fts 的内容表，不用重新分词
        db.execSQL(
            "INSERT INTO message_fts_rowid(fts_rowid, conversation_id) SELECT rowid, conversation_id FROM message_fts"
        )
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

private class IndexedMessage(val rowid: Long, val nodeId: String, val text: String)

class MessageFtsManager(private val database: AppDatabase) {

    private val db get() = database.openHelper.writableDatabase

    /**
     * 增量更新会话的索引：只重写新增或内容变了的消息，删掉已不存在的消息。
     * 每次保存会话都会调用，长会话里大部分消息没变，不必整份删掉重新分词。
     *
     * @param incremental 正常保存时为 true：只重写新增/内容变化的消息；全量重建（索引刚清空）时
     *   为 false，跳过「先查旧行 + 反向差集」的整轮查询——重建大库时 269 次查询纯属浪费。
     * @param removeMissing 是否删除「内存里不存在」的索引行。稀疏加载（会话只载入尾部窗口）时
     *   必须为 false：未加载前缀的消息行仍在库里，删掉会让它们永久退出搜索结果。
     */
    suspend fun indexConversation(
        conversation: Conversation,
        incremental: Boolean = true,
        removeMissing: Boolean = true,
    ) = database.withTransaction {
        val conversationId = conversation.id.toString()
        val indexed = if (incremental) HashMap<String, IndexedMessage>() else null
        val stale = mutableListOf<Long>()
        if (indexed != null) {
            db.query(
                """
                SELECT f.rowid, f.node_id, f.message_id, f.text
                FROM message_fts_rowid AS r JOIN message_fts AS f ON f.rowid = r.fts_rowid
                WHERE r.conversation_id = ?
                """.trimIndent(),
                arrayOf(conversationId)
            ).use {
                while (it.moveToNext()) {
                    val row = IndexedMessage(it.getLong(0), it.getString(1), it.getString(3))
                    if (indexed.putIfAbsent(it.getString(2), row) != null) stale.add(row.rowid)
                }
            }
        }
        conversation.messageNodes.forEach { node ->
            val nodeId = node.id.toString()
            node.messages.forEach { message ->
                val text = message.extractFtsText()
                if (indexed != null) {
                    val existing = indexed.remove(message.id.toString())
                    if (existing != null && existing.nodeId == nodeId && existing.text == text) return@forEach
                    existing?.let { stale.add(it.rowid) }
                }
                if (text.isNotBlank()) {
                    db.execSQL(
                        "INSERT INTO message_fts(text, node_id, message_id, conversation_id) VALUES (?, ?, ?, ?)",
                        arrayOf(text, nodeId, message.id.toString(), conversationId)
                    )
                    db.execSQL(
                        "INSERT OR REPLACE INTO message_fts_rowid(fts_rowid, conversation_id) VALUES (last_insert_rowid(), ?)",
                        arrayOf(conversationId)
                    )
                }
            }
        }
        if (removeMissing) indexed?.values?.forEach { stale.add(it.rowid) }
        stale.forEach { rowid ->
            db.execSQL("DELETE FROM message_fts WHERE rowid = ?", arrayOf(rowid))
            db.execSQL("DELETE FROM message_fts_rowid WHERE fts_rowid = ?", arrayOf(rowid))
        }
    }

    suspend fun deleteConversation(conversationId: String) = database.withTransaction {
        db.execSQL(
            "DELETE FROM message_fts WHERE rowid IN (SELECT fts_rowid FROM message_fts_rowid WHERE conversation_id = ?)",
            arrayOf(conversationId)
        )
        db.execSQL("DELETE FROM message_fts_rowid WHERE conversation_id = ?", arrayOf(conversationId))
    }

    /** 删除指定节点的索引行（压缩前缀物理清理；节点正文已从 message_node 删除）。 */
    suspend fun deleteNodes(conversationId: String, nodeIds: Collection<String>) =
        database.withTransaction {
            if (nodeIds.isEmpty()) return@withTransaction
            nodeIds.chunked(SQLITE_CHUNK).forEach { chunk ->
                val placeholders = chunk.joinToString(",") { "?" }
                val args = (listOf(conversationId) + chunk).toTypedArray()
                db.execSQL(
                    "DELETE FROM message_fts_rowid WHERE fts_rowid IN " +
                        "(SELECT rowid FROM message_fts WHERE conversation_id = ? AND node_id IN ($placeholders))",
                    args
                )
                db.execSQL(
                    "DELETE FROM message_fts WHERE conversation_id = ? AND node_id IN ($placeholders)",
                    args
                )
            }
        }

    suspend fun deleteAll() = database.withTransaction {
        db.execSQL("DELETE FROM message_fts")
        db.execSQL("DELETE FROM message_fts_rowid")
    }

    /**
     * 索引操作抛出 SQLITE_CORRUPT 后调用（上游 `a09e4dc54`）。FTS5 的倒排索引和内容对不上时也会报这个错
     * （SQLITE_CORRUPT_VTAB），此时主库本身是好的，丢掉索引表重建即可。先跑 quick_check：只有它报的
     * 问题全都出在 message_fts 上（FTS5 会在 quick_check 里报 "malformed inverted index for FTS5 table
     * main.message_fts"）才动手删表，返回 true。报了别的问题或检查本身出错，说明是真正的库文件损坏，
     * 返回 false，不做任何写入，交给调用方抛出。删表后索引是空的，调用方需要重新索引全部会话。
     */
    suspend fun resetIfOnlyIndexCorrupt(beforeReset: () -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        val problems = runCatching {
            db.query("PRAGMA quick_check").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        }.onFailure {
            Log.e(TAG, "resetIfOnlyIndexCorrupt: quick_check failed", it)
        }.getOrNull() ?: return@withContext false
        val onlyIndexBroken = when {
            problems == listOf("ok") -> {
                // 部分 SQLite 版本 quick_check 不校验虚表。健康索引不能因其它表的异常被清空。
                try {
                    db.execSQL("INSERT INTO message_fts(message_fts) VALUES('integrity-check')")
                    false
                } catch (_: android.database.sqlite.SQLiteDatabaseCorruptException) {
                    true
                }
            }
            else -> problems.isNotEmpty() && problems.all { it.endsWith("FTS5 table main.message_fts") }
        }
        if (!onlyIndexBroken) {
            Log.e(TAG, "resetIfOnlyIndexCorrupt: cannot isolate corruption to message index, quick_check = $problems")
            return@withContext false
        }
        database.withTransaction {
            beforeReset()
            db.execSQL("DROP TABLE IF EXISTS message_fts")
            db.execSQL("DROP TABLE IF EXISTS message_fts_rowid")
            createMessageFtsTables(db)
        }
        Log.w(TAG, "resetIfOnlyIndexCorrupt: message index dropped and recreated")
        true
    }

    suspend fun search(
        keyword: String,
        sort: MessageSearchSort = MessageSearchSort.RELEVANCE,
        // 只搜这些助手的对话，null 表示不限
        assistantIds: Collection<String>? = null,
    ): List<MessageSearchResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<MessageSearchResult>()
        if (assistantIds != null && assistantIds.isEmpty()) return@withContext results
        val matchQuery = buildFtsMatchQuery(keyword, ::simpleQuery) ?: return@withContext results
        val assistantFilter = if (assistantIds != null) {
            "AND conversation.conversation_kind = 'direct' AND conversation.assistant_id IN (${assistantIds.joinToString { "?" }})"
        } else {
            ""
        }
        // 标题和更新时间以会话表为准，改标题、发消息都不用改写索引
        val cursor = db.query(
            """
            SELECT message_fts.node_id, message_fts.message_id, message_fts.conversation_id,
                   conversation.title, conversation.update_at,
                   simple_snippet(message_fts, 0, '[', ']', '...', 30) AS snippet,
                   conversation.conversation_kind,
                   CASE WHEN conversation.conversation_kind = '$GROUP_CONVERSATION_KIND'
                        AND length(CAST(node.messages AS BLOB)) <= $MAX_SPEAKER_PROJECTION_BYTES
                        THEN node.messages ELSE NULL END
            FROM message_fts
            JOIN conversationentity AS conversation ON conversation.id = message_fts.conversation_id
            LEFT JOIN message_node AS node ON conversation.conversation_kind = '$GROUP_CONVERSATION_KIND'
                AND node.id = message_fts.node_id AND node.conversation_id = message_fts.conversation_id
            WHERE message_fts.text MATCH ?
            $assistantFilter
            ORDER BY ${sort.orderBy}
            LIMIT 50
            """.trimIndent(),
            arrayOf(matchQuery, *assistantIds.orEmpty().toTypedArray())
        )
        Log.i(TAG, "search: $keyword")
        cursor.use {
            while (it.moveToNext()) {
                val messageId = it.getString(1)
                val isGroup = it.getString(6) == GROUP_CONVERSATION_KIND
                val (speakerId, speakerName) = if (isGroup) {
                    extractGroupMessageSpeaker(it.getString(7), messageId)
                } else {
                    null to null
                }
                results.add(
                    MessageSearchResult(
                        nodeId = it.getString(0),
                        messageId = messageId,
                        conversationId = it.getString(2),
                        title = it.getString(3),
                        updateAt = Instant.ofEpochMilli(it.getLong(4)),
                        snippet = it.getString(5),
                        isGroupChat = isGroup,
                        groupSpeakerId = speakerId,
                        groupSpeakerName = speakerName,
                    )
                )
            }
        }
        results
    }

    // simple 扩展生成的查询，带拼音展开和前缀匹配
    private fun simpleQuery(text: String): String =
        db.query(
            "SELECT simple_query(?)",
            arrayOf(text)
        ).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
}

private val QUERY_RUN = Regex("[A-Za-z0-9]+|[^\\sA-Za-z0-9]+")

// 中文片段各字之间最多允许夹几个额外的字（如标点、“的”），再大就容易把散落各处的字也算作命中
private const val CJK_NEAR_SLACK = 2

/**
 * 把搜索词拼成 FTS5 查询，各段之间用 AND 连接：
 * 英文和数字交给 [asciiQuery]（simple_query，支持拼音和前缀匹配）；
 * 索引按单字切分中文，所以中文等其他字符的连续片段拆成单字，用 NEAR 要求它们挨得足够近，
 * 效果接近按词匹配，又不需要 jieba 词典。
 * 没有可搜索的内容时返回 null。
 */
internal fun buildFtsMatchQuery(keyword: String, asciiQuery: (String) -> String): String? {
    val terms = QUERY_RUN.findAll(keyword).mapNotNull { match ->
        val text = match.value
        val term = if (text.first().isAsciiLetterOrDigit()) asciiQuery(text) else nearQuery(text)
        term.takeIf { it.isNotBlank() }
    }.toList()
    return terms.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
}

private fun nearQuery(text: String): String {
    val chars = text.codePoints().toArray().map { "\"${String(Character.toChars(it)).replace("\"", "\"\"")}\"" }
    if (chars.size == 1) return chars.single()
    return "NEAR(${chars.joinToString(" ")}, ${chars.size - 2 + CJK_NEAR_SLACK})"
}

private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

private fun UIMessage.extractFtsText(): String =
    parts.filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text }
        .take(10_000)
        // 落单的代理字符会被 SQLite 和下一个字符拼在一起，存进去的内容和这里算出来的永远对不上
        .replaceLoneSurrogates()

@Serializable
private data class MessageSpeakerProjection(
    val id: String? = null,
    val role: String? = null,
    val groupSpeakerId: String? = null,
    val groupSpeakerName: String? = null,
)

private val lenientSpeakerJson = Json { ignoreUnknownKeys = true }

internal fun extractGroupMessageSpeaker(
    nodeMessagesJson: String?,
    messageId: String,
): Pair<String?, String?> {
    if (nodeMessagesJson.isNullOrBlank()) return null to null
    val candidates = runCatching {
        lenientSpeakerJson.decodeFromString<List<MessageSpeakerProjection>>(nodeMessagesJson)
    }.getOrNull() ?: return null to null
    val matched = candidates.firstOrNull { it.id == messageId } ?: return null to null
    val speakerId = matched.groupSpeakerId?.takeIf { it.isNotBlank() }
    val speakerName = matched.groupSpeakerName?.takeIf { it.isNotBlank() }
    if (speakerId == null && speakerName == null) return null to null
    return speakerId to speakerName
}
