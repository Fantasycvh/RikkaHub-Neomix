package app.androidrik.rikkahub.data.repository

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.dao.FavoriteDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDiffRow
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分批序列化写入（上游 `7b028a40c` 本仓增量 diff 适配版）的批大小、事务与等价性验证。 */
class ConversationNodeStoreBatchSaveTest {

    private class FakeDao {
        val rows = linkedMapOf<String, MessageNodeEntity>()
        val insertBatches = mutableListOf<Int>()
        val deleteBatches = mutableListOf<Int>()
        var transactionRuns = 0

        val nodeDao: MessageNodeDAO = Proxy.newProxyInstance(
            MessageNodeDAO::class.java.classLoader,
            arrayOf(MessageNodeDAO::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getNodeDiffRows" -> {
                    val conv = args!![0] as String
                    rows.values.filter { it.conversationId == conv }
                        .map { MessageNodeDiffRow(it.id, it.nodeIndex, "${it.selectIndex}${it.messages}") }
                }
                "insertAll" -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = args!![0] as List<MessageNodeEntity>
                    insertBatches += list.size
                    list.forEach { rows[it.id] = it }
                    Unit
                }
                "deleteByIds" -> {
                    val ids = (args!![1] as Collection<*>).map { it.toString() }
                    deleteBatches += ids.size
                    ids.forEach { rows.remove(it) }
                    Unit
                }
                else -> throw UnsupportedOperationException("unexpected DAO call: ${method.name}")
            }
        } as MessageNodeDAO

        val favoriteDao: FavoriteDAO = Proxy.newProxyInstance(
            FavoriteDAO::class.java.classLoader,
            arrayOf(FavoriteDAO::class.java),
        ) { _, method, _ -> throw UnsupportedOperationException("unexpected favorite DAO call: ${method.name}") } as FavoriteDAO
    }

    private fun node(index: Int, text: String = "msg-$index"): MessageNode = MessageNode(
        id = Uuid.random(),
        messages = listOf(UIMessage.user(text)),
        selectIndex = 0,
    )

    @Test
    fun `seventy new nodes are serialized and written in batches of 32 inside one transaction`() = runTest {
        val dao = FakeDao()
        val store = ConversationNodeStore(dao.nodeDao, dao.favoriteDao, object : NodeStoreTransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T {
                dao.transactionRuns++
                return block()
            }
        })
        val chain = (0 until 70).map { node(it) }

        store.saveMessageNodes("conv-1", chain)

        assertEquals(1, dao.transactionRuns)
        assertEquals(listOf(32, 32, 6), dao.insertBatches)
        assertEquals(70, dao.rows.size)
        assertEquals((0 until 70).toSet(), dao.rows.values.map { it.nodeIndex }.toSet())
    }

    @Test
    fun `incremental diff semantics match computeNodeDiff and skip unchanged rows`() = runTest {
        val existingChain = (0 until 10).map { node(it) }
        val precomputed = computeNodeDiff("conv-1", emptyList(), existingChain)
        val dao = FakeDao()
        precomputed.toWrite.forEach { dao.rows[it.id] = it }
        val store = ConversationNodeStore(dao.nodeDao, dao.favoriteDao, object : NodeStoreTransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })

        val modified = existingChain[0].copy(messages = listOf(UIMessage.user("edited")))
        val additions = (10 until 40).map { node(it) }
        val chain = listOf(modified) + existingChain.drop(1) + additions
        val deletedId = Uuid.random()

        store.saveMessageNodes("conv-1", chain, deletedNodeIds = listOf(deletedId))

        // chain 前 32 条中 9 条未变跳过 -> 23 行写入；后 8 条全新 -> 8 行写入
        assertEquals(listOf(23, 8), dao.insertBatches)
        assertEquals(40, dao.rows.size)
        assertEquals(0, dao.rows[modified.id.toString()]!!.nodeIndex)
        assertEquals(listOf(1), dao.deleteBatches)
    }

    @Test
    fun `deletion ids over sqlite variable limit are chunked`() = runTest {
        val dao = FakeDao()
        val store = ConversationNodeStore(dao.nodeDao, dao.favoriteDao, object : NodeStoreTransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val deleted = (0 until 510).map { Uuid.random() }

        store.saveMessageNodes("conv-1", emptyList(), deletedNodeIds = deleted)

        assertEquals(listOf(500, 10), dao.deleteBatches)
    }
}
