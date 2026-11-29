package app.androidrik.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 向量块：一个文档分块后的每块文本与其 embedding（**BLOB**：Little-Endian float 字节序列，
 * 批次 4c 由 JSON 文本列迁移而来——存储省 60-70%、检索路径去掉逐行 JSON parse）。
 *
 * 个人规模（每库几十~几百块）全量载入内存算余弦即可，无需向量索引/近似检索——
 * 真到十万块量级再考虑 SQLite vector 扩展或 HNSW。
 */
@Entity(
    tableName = "knowledge_base_embeddings",
    indices = [
        Index("kb_id"),
        Index("kb_id", "document_id"),
    ],
)
data class KnowledgeEmbeddingEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo("id")
    val id: Long = 0,
    @ColumnInfo("kb_id")
    val kbId: String,
    @ColumnInfo("document_id")
    val documentId: String,
    @ColumnInfo("chunk_index")
    val chunkIndex: Int,
    @ColumnInfo("chunk_text")
    val chunkText: String,
    /** Little-Endian float 字节序列（见 [app.androidrik.rikkahub.data.rag.toFloatVector] / toLittleEndianBlob） */
    @ColumnInfo("vector")
    val vector: ByteArray,
)
