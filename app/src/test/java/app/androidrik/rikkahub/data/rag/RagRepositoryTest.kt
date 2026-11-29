package app.androidrik.rikkahub.data.rag

import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseDocumentEntity
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseEntity
import app.androidrik.rikkahub.data.db.entity.KnowledgeEmbeddingEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RAG 检索纯函数后段的首建测试面（design-minechat-round2-adoption.md 批次 4；
 * 此前 RagRepository 零单测）：
 *
 * 1. Little-Endian BLOB 编解码往返 + 损坏行淘汰；
 * 2. [rankEmbeddings]：阈值过滤 / 溯源字段透传 / topK / 相似度排序。
 *
 * provider/settings 的装配链路不在本面（那是网络编排，mock 全链路由工具层消费方覆盖）；
 * 这里锁的是「BLOB 换格式后检索语义逐位不变」与「溯源从丢弃变透传」两件事。
 */
class RagRepositoryTest {

    private fun blob(vararg floats: Float): ByteArray = floats.toList().toLittleEndianBlob()

    private fun embedding(
        id: Long,
        documentId: String,
        chunkIndex: Int,
        vector: ByteArray,
        chunkText: String = "chunk $chunkIndex",
    ) = KnowledgeEmbeddingEntity(
        id = id,
        kbId = "kb",
        documentId = documentId,
        chunkIndex = chunkIndex,
        chunkText = chunkText,
        vector = vector,
    )

    private fun kb(threshold: Float = 0.5f, topK: Int = 5) = KnowledgeBaseEntity(
        id = "kb",
        name = "测试库",
        similarityThreshold = threshold,
        topK = topK,
    )

    // ---- 向量编解码（批次 4c）----

    @Test
    fun `little endian blob roundtrip preserves floats`() {
        val vector = listOf(0.25f, -1.5f, 3.75f, 0f, Float.MIN_VALUE)
        val decoded = vector.toLittleEndianBlob().toFloatVector()!!.toList()
        assertEquals(vector, decoded)
    }

    @Test
    fun `damaged blob is rejected instead of crashing the search path`() {
        assertNull(ByteArray(0).toFloatVector())
        assertNull(byteArrayOf(1, 2, 3).toFloatVector()) // 长度非 4 的倍数
    }

    @Test
    fun `blob is smaller than the json encoding it replaced`() {
        // 768 维：JSON 每元素约 6-8 字符（"0.0123",）+ 分隔符，BLOB 恒 4 字节/维
        val vector = List(768) { 0.0123f }
        val jsonSize = vector.joinToString(",", "[", "]") { "0.0123" }.length
        assertEquals(768 * 4, vector.toLittleEndianBlob().size)
        assertTrue("BLOB 应小于 JSON 文本（768 维）", vector.toLittleEndianBlob().size < jsonSize)
    }

    // ---- rankEmbeddings（溯源 + 阈值 + topK）----

    @Test
    fun `rankEmbeddings carries provenance and filters below threshold`() {
        // 与查询同向 = 相似度 1（命中）；正交 ≈ 0（低于阈值被淘汰）；反向 = -1（淘汰）
        val query = listOf(1f, 0f, 0f)
        val docs = mapOf(
            "doc1" to KnowledgeBaseDocumentEntity(id = "doc1", kbId = "kb", fileName = "spec.pdf", source = "https://example.com/spec"),
            "doc2" to KnowledgeBaseDocumentEntity(id = "doc2", kbId = "kb", fileName = "notes.md"),
        )
        val embeddings = listOf(
            embedding(1, "doc1", 3, blob(1f, 0f, 0f), chunkText = "alpha"),
            embedding(2, "doc2", 0, blob(0f, 1f, 0f), chunkText = "beta"),  // 正交：0 < 0.5 → 淘汰
            embedding(3, "missing-doc", 7, blob(-1f, 0f, 0f), chunkText = "gamma"), // 反向 + 文档行已被删
        )
        val results = rankEmbeddings(kb(threshold = 0.5f, topK = 5), query, embeddings, docs)

        assertEquals(1, results.size)
        val hit = results.single()
        assertEquals("doc1", hit.documentId)
        assertEquals("spec.pdf", hit.documentName)
        assertEquals("https://example.com/spec", hit.documentSource)
        assertEquals(3, hit.chunkIndex)
        assertEquals("alpha", hit.chunkText)
        assertEquals(1f, hit.similarity, 0.0001f)
    }

    @Test
    fun `rankEmbeddings sorts by similarity and respects topK`() {
        val query = listOf(1f, 0f)
        val embeddings = listOf(
            embedding(1, "d", 0, blob(0.8f, 0.6f)),   // ≈0.8
            embedding(2, "d", 1, blob(1f, 0f)),       // 1.0
            embedding(3, "d", 2, blob(0.6f, 0.8f)),   // ≈0.6
        )
        val results = rankEmbeddings(kb(threshold = 0.5f, topK = 2), query, embeddings, emptyMap())
        // 相似度降序 [2:1.0, 1:0.8, 3:0.6]，topK=2 截到前两
        assertEquals(listOf(1, 0), results.map { it.chunkIndex })
    }

    @Test
    fun `deleted document row degrades to blank name instead of crashing`() {
        val query = listOf(1f, 0f)
        val results = rankEmbeddings(
            kb(), query,
            listOf(embedding(1, "gone", 0, blob(1f, 0f))),
            emptyMap(),
        )
        assertEquals("", results.single().documentName)
        assertNull(results.single().documentSource)
    }
}
