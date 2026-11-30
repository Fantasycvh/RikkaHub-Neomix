package app.androidrik.rikkahub.data.rag

import android.content.Context
import android.net.Uri
import android.util.Log
import app.androidrik.ai.provider.EmbeddingGenerationParams
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.db.dao.KnowledgeBaseDAO
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseDocumentEntity
import app.androidrik.rikkahub.data.db.entity.KnowledgeBaseEntity
import app.androidrik.rikkahub.data.db.entity.KnowledgeEmbeddingEntity
import app.androidrik.document.DocumentReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

private const val TAG = "RagRepository"

/** 单文档解析后的纯文本上限（与 DocumentAsPromptTransformer 同数量级的保守值） */
private const val MAX_DOCUMENT_CHARS = 500_000

/** embedding 批大小：一次请求携带的块数（太大易触发请求体/token 上限） */
private const val EMBED_BATCH_SIZE = 20

/**
 * 知识库检索（RAG-as-tool）仓储：文档解析入库、分块向量化、余弦检索。
 *
 * 依赖 fork ai 模块现成的 `generateEmbedding`（OpenAI /embeddings，多 key 轮换）；
 * 模型解析用 [Model.findProvider]——embedding 模型必须挂在 OpenAI 型提供商下
 * （Google/Claude 的 generateEmbedding 未实现，调用会抛错并如实记到文档 [KnowledgeBaseDocumentEntity.error]）。
 */
class RagRepository(
    private val context: Context,
    private val dao: KnowledgeBaseDAO,
    private val settingsStore: SettingsStore,
    private val providerManager: ProviderManager,
    private val json: Json,
) {
    // ---- 知识库 ----

    /**
     * 知识库字段写的进程内串行锁（同 `SettingsStore.updateMutex` 思路）。
     *
     * DAO 的 UPDATE 会**写全部 5 个字段**，两个并发的「读-改-写」（典型：离页时多个输入框
     * 同时补写）会各自读到旧快照，后写者把先写者的字段覆盖回旧值。Mutex 把「读最新 →
     * 应用 transform → 写」串行化，消除这类丢更新。
     *
     * 为什么不用 Room 事务：`db.withTransaction` 需要把 `AppDatabase` 注入本仓储（DI/DAO 不在
     * 本次改动范围）；本仓储是知识库行的唯一字段写入口，进程内串行已足够。
     */
    private val updateMutex = Mutex()

    fun getAllKnowledgeBasesFlow() = dao.getAllKnowledgeBasesFlow()

    /** kb.id → 文档数（列表页展示用） */
    fun observeDocumentCounts() = dao.getDocumentCountsFlow()
        .map { counts -> counts.associate { it.kbId to it.count } }

    /** kb.id → embedding 模型显示名（列表页展示用；模型已删时回退原始 id 前缀） */
    fun observeEmbeddingModelNames() = combine(
        dao.getAllKnowledgeBasesFlow(),
        settingsStore.settingsFlow,
    ) { bases, settings ->
        val models = settings.providers.flatMap { it.models }.associateBy { it.id.toString() }
        bases.associate { kb ->
            kb.id to models[kb.embeddingModelId]?.let { "${it.displayName}" }.orEmpty()
        }
    }

    suspend fun getKnowledgeBases(ids: Set<String>): List<KnowledgeBaseEntity> =
        if (ids.isEmpty()) emptyList() else dao.getKnowledgeBases(ids)

    suspend fun createKnowledgeBase(name: String): KnowledgeBaseEntity {
        val kb = KnowledgeBaseEntity(
            id = java.util.UUID.randomUUID().toString(),
            name = name.ifBlank { "知识库" },
            createdAt = System.currentTimeMillis(),
        )
        dao.insertKnowledgeBase(kb)
        return kb
    }

    /**
     * 知识库字段级读-改-写：在锁内读盘上**最新**实体后应用 [transform] 再落盘。
     *
     * 页面侧不再传组合期实体快照（`onUpdate(kb.copy(...))` 会用旧实体覆盖并发字段），
     * 改为传 `{ it.copy(field = ...) }`。
     *
     * 嵌入配置（模型 / 维度）变更时把存量向量作废（PurrCat 判据）：不同 embedding 空间的
     * 向量不可比——[cosineSimilarity] 维度不一致恒 0，旧库会静默检索失效而不报错。按文档
     * 实体注释里「源内容变更或模型更换后需重建」的既有约定落盘：清向量、文档打回未索引，
     * 重建入口就是现有的按文档 reindex（向量化只依赖 chunk_text，无需源文件还在）。
     */
    suspend fun updateKnowledgeBase(
        id: String,
        transform: (KnowledgeBaseEntity) -> KnowledgeBaseEntity,
    ) {
        updateMutex.withLock {
            val current = dao.getKnowledgeBase(id) ?: return
            val updated = transform(current).normalizedIndexing()
            val embeddingConfigChanged = !updated.hasSameEmbeddingConfiguration(current)
            if (embeddingConfigChanged) {
                val docs = dao.getDocumentsOfKnowledgeBase(id)
                dao.deleteEmbeddingsOfKnowledgeBase(id)
                docs.forEach { doc ->
                    dao.updateDocumentIndexState(doc.id, indexed = false, chunkCount = 0, error = null)
                }
            }
            dao.updateKnowledgeBase(
                id = updated.id,
                name = updated.name,
                embeddingModelId = updated.embeddingModelId,
                topK = updated.topK,
                similarityThreshold = updated.similarityThreshold,
                dimensions = updated.dimensions,
                chunkSize = updated.chunkSize,
                chunkOverlap = updated.chunkOverlap,
                importMaxChars = updated.importMaxChars,
                embeddingBatchSize = updated.embeddingBatchSize,
            )
        }
    }

    suspend fun deleteKnowledgeBase(id: String) {
        dao.deleteEmbeddingsOfKnowledgeBase(id)
        dao.deleteDocumentsOfKnowledgeBase(id)
        dao.deleteKnowledgeBase(id)
    }

    // ---- 文档 ----

    fun getDocumentsFlow(kbId: String) = dao.getDocumentsOfKnowledgeBaseFlow(kbId)

    /**
     * 导入文档：读取 SAF Uri → 按类型解析为纯文本 → 落库（未索引状态）。
     * 返回 null = 解析失败（错误信息写入文档行的 error 列，仍保留行以便重试或删除）。
     */
    suspend fun importDocument(
        kb: KnowledgeBaseEntity,
        uri: Uri,
        displayName: String,
        /** 展示用溯源（批次 4b）：URL 或导入说明；本地文件导入暂为 null（fileName 已是溯源） */
        source: String? = null,
    ): KnowledgeBaseDocumentEntity? =
        withContext(Dispatchers.IO) {
            val doc = KnowledgeBaseDocumentEntity(
                id = java.util.UUID.randomUUID().toString(),
                kbId = kb.id,
                fileName = displayName.ifBlank { "document" },
                source = source,
                content = "",
                createdAt = System.currentTimeMillis(),
            )
            dao.insertDocument(doc)

            val content = runCatching { readAndParseDocument(uri, displayName) }.getOrElse {
                Log.w(TAG, "importDocument: failed to parse $displayName", it)
                null
            }
            if (content.isNullOrBlank()) {
                dao.updateDocumentIndexState(doc.id, indexed = false, chunkCount = 0, error = "无法读取文件内容")
                return@withContext doc.copy(error = "无法读取文件内容")
            }
            val currentKb = (dao.getKnowledgeBase(kb.id) ?: kb).normalizedIndexing()
            val trimmed = content.take(currentKb.importMaxChars)
            dao.updateDocumentContent(doc.id, trimmed)
            doc.copy(content = trimmed)
        }

    suspend fun updateDocumentContent(documentId: String, content: String): Unit = updateMutex.withLock {
        val doc = dao.getDocument(documentId) ?: return@withLock
        // 内容变化使既有向量失效
        dao.deleteEmbeddingsOfDocument(documentId)
        dao.updateDocumentIndexState(documentId, indexed = false, chunkCount = 0, error = null)
        dao.updateDocumentContent(documentId, content)
        Log.i(TAG, "updateDocumentContent: ${doc.fileName} → ${content.length} chars, embeddings invalidated")
    }

    suspend fun deleteDocument(documentId: String) {
        dao.deleteEmbeddingsOfDocument(documentId)
        dao.deleteDocument(documentId)
    }

    // ---- 索引 ----

    /**
     * 对单个文档（重新）向量化：删除旧向量 → 分块 → 分批调 embedding → 写入。
     * 结果写回文档行（indexed/chunkCount/error），**不抛异常**——UI/工具都按状态行消费。
     */
    suspend fun embedDocument(kb: KnowledgeBaseEntity, documentId: String) = withContext(Dispatchers.IO) {
        val doc = dao.getDocument(documentId) ?: return@withContext
        val indexingKb = dao.getKnowledgeBase(kb.id)?.normalizedIndexing() ?: return@withContext
        try {
            val (model, providerSetting) = resolveEmbeddingModel(indexingKb)
                ?: throw IllegalStateException("未配置嵌入模型")
            val provider = providerManager.getProviderByType(providerSetting)

            val chunks = TextChunker.chunk(doc.content, indexingKb.chunkSize, indexingKb.chunkOverlap)
            if (chunks.isEmpty()) throw IllegalStateException("文档内容为空，无法索引")

            val entities = mutableListOf<KnowledgeEmbeddingEntity>()
            for (batchStart in chunks.indices step indexingKb.embeddingBatchSize) {
                val batch = chunks.subList(batchStart, (batchStart + indexingKb.embeddingBatchSize).coerceAtMost(chunks.size))
                val result = provider.generateEmbedding(
                    providerSetting = providerSetting,
                    params = EmbeddingGenerationParams(
                        model = model,
                        input = batch,
                        dimensions = indexingKb.dimensions,
                    ),
                )
                require(result.embeddings.size == batch.size) { "嵌入结果数量不匹配：期望 ${batch.size}，实际 ${result.embeddings.size}" }
                result.embeddings.forEachIndexed { i, vector ->
                    entities += KnowledgeEmbeddingEntity(
                        kbId = indexingKb.id,
                        documentId = documentId,
                        chunkIndex = batchStart + i,
                        chunkText = batch[i],
                        vector = vector.toLittleEndianBlob(),
                    )
                }
            }
            val committed = updateMutex.withLock {
                val latest = dao.getKnowledgeBase(kb.id)?.normalizedIndexing()
                val latestDoc = dao.getDocument(documentId)
                if (latest == null || latestDoc == null ||
                    !indexingKb.hasSameEmbeddingConfiguration(latest) || latestDoc.content != doc.content) {
                    return@withLock false
                }
                dao.replaceDocumentEmbeddings(documentId, entities)
                true
            }
            Log.i(TAG, "embedDocument: ${doc.fileName} committed=$committed chunks=${chunks.size}")
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "embedDocument: failed for ${doc.fileName}", e)
            updateMutex.withLock {
                val latest = dao.getKnowledgeBase(kb.id)?.normalizedIndexing()
                if (latest != null && indexingKb.hasSameEmbeddingConfiguration(latest) &&
                    dao.getDocument(documentId)?.content == doc.content) {
                    dao.updateDocumentIndexState(documentId, indexed = false, chunkCount = 0, error = e.message ?: e.toString())
                }
            }
        }
    }

    // ---- 检索 ----

    /**
     * 跨库语义检索：查询文本向量化后与所选库全部向量算余弦，按相似度排序取 topK。
     * 任一环节失败返回空列表（工具侧如实告知模型「检索不可用/无结果」）。
     */
    suspend fun search(
        kbIds: Set<String>,
        query: String,
        topK: Int,
    ): List<KbSearchResult> = withContext(Dispatchers.IO) {
        if (kbIds.isEmpty() || query.isBlank()) return@withContext emptyList()
        val kbs = dao.getKnowledgeBases(kbIds).associateBy { it.id }
        if (kbs.isEmpty()) return@withContext emptyList()

        // 各库可能绑定不同 embedding 模型，查询向量必须按库分别生成
        kbs.values.mapNotNull { kb ->
            runCatching { searchInKnowledgeBase(kb, query) }.getOrElse { emptyList() }
        }.flatten()
            .sortedByDescending { it.similarity }
            .take(topK)
    }

    private suspend fun searchInKnowledgeBase(kb: KnowledgeBaseEntity, query: String): List<KbSearchResult> {
        val (model, providerSetting) = resolveEmbeddingModel(kb)
            ?: return emptyList()
        val provider = providerManager.getProviderByType(providerSetting)
        val result = provider.generateEmbedding(
            providerSetting = providerSetting,
            params = EmbeddingGenerationParams(
                model = model,
                input = listOf(query),
                dimensions = kb.dimensions,
            ),
        )
        val queryVector = result.embeddings.firstOrNull() ?: return emptyList()

        // 溯源（批次 4a）：一次取文档表建 id→(fileName, source) 映射，chunk 级结果带出
        // 「来自哪个文档哪一片段」——DAO 行一直有 documentId/chunkIndex，此前被 mapNotNull 丢弃
        val documents = dao.getDocumentsOfKnowledgeBase(kb.id).associateBy { it.id }
        return rankEmbeddings(
            kb = kb,
            queryVector = queryVector,
            embeddings = dao.getEmbeddingsOfKnowledgeBases(listOf(kb.id)),
            documents = documents,
        )
    }

    private fun resolveEmbeddingModel(kb: KnowledgeBaseEntity): Pair<Model, app.androidrik.ai.provider.ProviderSetting>? {
        if (kb.embeddingModelId.isBlank()) return null
        // Model.id 是 kotlin.uuid.Uuid——必须用 Uuid.parse，java.util.UUID 与其 == 永远为 false
        val modelId = runCatching { kotlin.uuid.Uuid.parse(kb.embeddingModelId) }.getOrNull() ?: return null
        val settings = settingsStore.settingsFlow.value
        val model = settings.providers.flatMap { it.models }.firstOrNull { it.id == modelId } ?: return null
        val providerSetting = model.findProvider(settings.providers, checkOverwrite = false) ?: return null
        return model to providerSetting
    }

    // ---- 解析 ----

    private fun readAndParseDocument(uri: Uri, fileName: String): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        // 先按扩展名分流：文本直读对二进制格式会「成功」读出乱码文本，绝不能先走
        when (ext) {
            "pdf", "docx", "pptx", "epub" -> return parseBinaryDocument(uri, ext, fileName)
        }
        return readTextLike(uri) ?: parseBinaryDocument(uri, ext, fileName)
    }

    /** 二进制文档格式：复制到缓存目录再走 document 模块解析（解析器只吃 File） */
    private fun parseBinaryDocument(uri: Uri, ext: String, fileName: String): String? {
        val tmp = File.createTempFile("kb_import", ".$ext", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: return null
            // readAllText 失败抛异常：损坏文件显式落到文档状态行（此前旧 API 把错误串当正文切块嵌入）
            return runCatching { DocumentReader.readAllText(tmp, tmp.name) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
        } finally {
            tmp.delete()
        }
    }

    /** 文本类类型直接读取；返回 null = 非文本类型，交给文档解析器 */
    private fun readTextLike(uri: Uri): String? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader().readText()
            }
        }.getOrNull()
    }
}

/** 单条检索结果（跨库扁平化后交给工具层分组渲染；批次 4a 起带文档级溯源） */
data class KbSearchResult(
    val kbId: String,
    val kbName: String,
    val chunkText: String,
    val similarity: Float,
    /** 来源文档 id/名称；文档行已被删除时名称为空串 */
    val documentId: String,
    val documentName: String,
    /** 展示用溯源（URL/导入说明；批次 4b），null = 未记录 */
    val documentSource: String?,
    /** 块在文档内的序号（TextChunker 顺序） */
    val chunkIndex: Int,
)

/**
 * 检索的**纯函数后段**（批次 4 接缝，便于 JVM 单测）：BLOB 解码 → 余弦 → 阈值过滤 →
 * 溯源透传 → 排序取 topK。provider/settings 的装配留在 [searchInKnowledgeBase]。
 */
internal fun rankEmbeddings(
    kb: KnowledgeBaseEntity,
    queryVector: List<Float>,
    embeddings: List<KnowledgeEmbeddingEntity>,
    documents: Map<String, KnowledgeBaseDocumentEntity>,
): List<KbSearchResult> = embeddings
    .mapNotNull { entity ->
        val vector = entity.vector.toFloatVector() ?: return@mapNotNull null
        val similarity = cosineSimilarity(queryVector, vector.toList())
        if (similarity < kb.similarityThreshold) return@mapNotNull null
        val document = documents[entity.documentId]
        KbSearchResult(
            kbId = kb.id,
            kbName = kb.name,
            chunkText = entity.chunkText,
            similarity = similarity,
            documentId = entity.documentId,
            documentName = document?.fileName.orEmpty(),
            documentSource = document?.source,
            chunkIndex = entity.chunkIndex,
        )
    }
    .sortedByDescending { it.similarity }
    .take(kb.topK)

// ---- 向量编解码（批次 4c：Little-Endian float BLOB）----

/**
 * FloatArray → Little-Endian 字节（Room ByteArray↔BLOB 原生映射）。
 * Little-Endian 与 Migration_84_85 的 JSON→BLOB 回填约定一致，两端不可各写各的。
 */
internal fun List<Float>.toLittleEndianBlob(): ByteArray {
    val buffer = java.nio.ByteBuffer.allocate(size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    buffer.asFloatBuffer().put(FloatArray(size) { this[it] })
    return buffer.array()
}

/** BLOB → FloatArray；长度非 4 的倍数或为空 = 损坏行，返回 null（检索侧淘汰该块） */
internal fun ByteArray.toFloatVector(): FloatArray? {
    if (isEmpty() || size % 4 != 0) return null
    val floats = FloatArray(size / 4)
    java.nio.ByteBuffer.wrap(this).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
    return floats
}
