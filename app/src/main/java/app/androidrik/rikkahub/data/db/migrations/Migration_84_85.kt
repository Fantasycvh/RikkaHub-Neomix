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

            val columns = db.query("SELECT id, vector FROM knowledge_base_embeddings").use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow("id")
                val vectorIdx = cursor.getColumnIndexOrThrow("vector")
                val rows = mutableListOf<Pair<Long, String?>>()
                while (cursor.moveToNext()) {
                    rows += cursor.getLong(idIdx) to (cursor.getString(vectorIdx))
                }
                rows
            }
            val update = db.compileStatement("UPDATE knowledge_base_embeddings SET vector = ? WHERE id = ?")
            var converted = 0
            var damaged = 0
            for ((id, json) in columns) {
                val blob = decodeJsonVectorToBlob(json)
                if (blob == null) {
                    damaged++
                } else {
                    converted++
                }
                update.bindBlob(1, blob ?: ByteArray(0))
                update.bindLong(2, id)
                update.executeUpdateDelete()
            }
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
