package app.androidrik.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.androidrik.rikkahub.data.db.DatabaseMigrationTracker
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "Migration_84_85"

/**
 * RAG 两件事合一迁移（MineChat 二轮批次 4，本仓 DB 84→85）：
 *
 * 1. `knowledge_base_documents` 加 `source`（展示用溯源——URL 或导入说明；运行时不依赖取内容）。
 * 2. `knowledge_base_embeddings.vector` **JSON 文本 → BLOB**：旧行是 JSON 浮点数组字符串，
 *    逐行 decode 后按 Little-Endian float 字节序列回写。收益：存储约省 60-70%（"0.0123456,"×768
 *    → 4 字节/维）、检索路径从逐行 JSON parse 换 `ByteBuffer.wrap`。
 *
 * 手写而非 AutoMigration：需要**回填**存量行（AutoMigration 只能加列不能转换数据）。
 * 损坏行（JSON 非法/维度非整）置 0 字节——cosine 对空向量恒 0，检索自然淘汰，
 * 比中断整库升级诚实（坏一行不该挡住其余行迁移）。
 */
val Migration_84_85 = object : Migration(84, 85) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(84, 85)
        db.beginTransaction()
        try {
            db.execSQL("ALTER TABLE `knowledge_base_documents` ADD COLUMN `source` TEXT DEFAULT NULL")

            // Binding a BLOB into a TEXT column changes the value, not its declared type.
            // Rebuild the table so Room also sees the BLOB affinity, including for empty databases.
            db.execSQL("""
                CREATE TABLE `knowledge_base_embeddings_new` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `kb_id` TEXT NOT NULL,
                    `document_id` TEXT NOT NULL,
                    `chunk_index` INTEGER NOT NULL,
                    `chunk_text` TEXT NOT NULL,
                    `vector` BLOB NOT NULL
                )
            """.trimIndent())
            var converted = 0
            var damaged = 0
            db.compileStatement("""
                INSERT INTO knowledge_base_embeddings_new
                (id, kb_id, document_id, chunk_index, chunk_text, vector) VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent()).use { insert ->
                db.query("SELECT id, kb_id, document_id, chunk_index, chunk_text, vector FROM knowledge_base_embeddings").use { cursor ->
                    while (cursor.moveToNext()) {
                        val blob = decodeJsonVectorToBlob(cursor.getString(5))
                        if (blob == null) damaged++ else converted++
                        insert.bindLong(1, cursor.getLong(0))
                        insert.bindString(2, cursor.getString(1))
                        insert.bindString(3, cursor.getString(2))
                        insert.bindLong(4, cursor.getLong(3))
                        insert.bindString(5, cursor.getString(4))
                        insert.bindBlob(6, blob ?: ByteArray(0))
                        insert.executeInsert()
                    }
                }
            }
            // Keep AUTOINCREMENT's high-water mark even when the highest old row was deleted.
            db.execSQL("""
                INSERT INTO sqlite_sequence (name, seq)
                SELECT 'knowledge_base_embeddings_new', 0
                WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = 'knowledge_base_embeddings_new')
            """.trimIndent())
            db.execSQL("""
                UPDATE sqlite_sequence SET seq = MAX(seq, COALESCE(
                    (SELECT seq FROM sqlite_sequence WHERE name = 'knowledge_base_embeddings'), 0))
                WHERE name = 'knowledge_base_embeddings_new'
            """.trimIndent())
            db.execSQL("DROP TABLE `knowledge_base_embeddings`")
            db.execSQL("ALTER TABLE `knowledge_base_embeddings_new` RENAME TO `knowledge_base_embeddings`")
            db.execSQL("CREATE INDEX `index_knowledge_base_embeddings_kb_id` ON `knowledge_base_embeddings` (`kb_id`)")
            db.execSQL("CREATE INDEX `index_knowledge_base_embeddings_kb_id_document_id` ON `knowledge_base_embeddings` (`kb_id`, `document_id`)")
            db.setTransactionSuccessful()
            Log.i(TAG, "migrate: docs.source added; vectors json->blob converted=$converted damaged=$damaged")
        } finally {
            db.endTransaction()
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }

    /**
     * JSON 浮点数组 → Little-Endian float BLOB；损坏输入返回 null（调用方置 0 字节）。
     * 与 [app.androidrik.rikkahub.data.rag.toFloatVector] 同一编解码约定。
     */
    private fun decodeJsonVectorToBlob(json: String?): ByteArray? {
        if (json.isNullOrBlank()) return null
        val floats = runCatching {
            kotlinx.serialization.json.Json.decodeFromString<List<Float>>(json)
        }.getOrNull() ?: return null
        if (floats.isEmpty()) return null
        val buffer = ByteBuffer.allocate(floats.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asFloatBuffer().put(floats.toFloatArray())
        return buffer.array()
    }
}
