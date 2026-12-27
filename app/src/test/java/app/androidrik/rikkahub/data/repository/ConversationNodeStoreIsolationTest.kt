package app.androidrik.rikkahub.data.repository

import android.database.sqlite.SQLiteBlobTooBigException
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.db.dao.FavoriteDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDAO
import app.androidrik.rikkahub.data.db.dao.MessageNodeDiffRow
import app.androidrik.rikkahub.data.db.dao.MessageNodeRefRow
import app.androidrik.rikkahub.data.db.dao.MessageNodeSummaryRow
import app.androidrik.rikkahub.data.db.dao.MessageNodeTreeRow
import app.androidrik.rikkahub.data.db.entity.FavoriteEntity
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.pathToLeaf
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 节点坏行隔离测试（#2418）：验证 JSON 解码失败、非法 UUID 与 SQLite 游标失败
 * 均只跳过坏行，不拖垮整页或整个会话，且不吞掉 [CancellationException]。
 */
class ConversationNodeStoreIsolationTest {

    private val passthroughTransaction = object : NodeStoreTransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    }

    private fun validEntity(
        conversationId: String,
        nodeIndex: Int,
        text: String,
        id: Uuid = Uuid.random(),
        parentId: Uuid? = null,
    ): MessageNodeEntity = MessageNodeEntity(
        id = id.toString(),
        conversationId = conversationId,
        nodeIndex = nodeIndex,
        messages = JsonInstant.encodeToString(listOf(UIMessage.user(text))),
        selectIndex = 0,
        parentId = parentId?.toString(),
    )

    private fun storeWith(
        rows: List<MessageNodeEntity>,
        favoriteNodeIds: List<String> = emptyList(),
        pagedHook: ((limit: Int, offset: Int) -> Unit)? = null,
        byIdsHook: ((ids: List<String>) -> Unit)? = null,
    ): ConversationNodeStore {
        val dao = FakeMessageNodeDAO(rows, pagedHook, byIdsHook)
        val favoriteDao = FakeFavoriteDAO(favoriteNodeIds)
        return ConversationNodeStore(dao, favoriteDao, passthroughTransaction)
    }

    @Test
    fun `loadMessageNodes isolates corrupted json and malformed uuid rows within the same page`() = runTest {
        val convId = Uuid.random().toString()
        val firstId = Uuid.random()
        val lastId = Uuid.random()
        val rows = listOf(
            validEntity(convId, 0, "hello", id = firstId),
            MessageNodeEntity(
                id = Uuid.random().toString(),
                conversationId = convId,
                nodeIndex = 1,
                messages = """[{"role":"user","parts":[{"type":"text","text":"truncated""",
                selectIndex = 0,
            ),
            MessageNodeEntity(
                id = "not-a-valid-uuid",
                conversationId = convId,
                nodeIndex = 2,
                messages = JsonInstant.encodeToString(listOf(UIMessage.user("bad id"))),
                selectIndex = 0,
            ),
            MessageNodeEntity(
                id = Uuid.random().toString(),
                conversationId = convId,
                nodeIndex = 3,
                messages = """[{"role":"user","parts":[{"type":"unknown_part_v999"}]}]""",
                selectIndex = 0,
            ),
            validEntity(convId, 4, "world", id = lastId),
        )

        val loaded = storeWith(rows, favoriteNodeIds = listOf(lastId.toString())).loadMessageNodes(convId)

        assertEquals(listOf(firstId, lastId), loaded.map { it.id })
        assertEquals(listOf("hello", "world"), loaded.map { it.currentMessage.toText() })
        assertFalse(loaded[0].isFavorite)
        assertTrue(loaded[1].isFavorite)
    }

    @Test
    fun `loadMessageNodes isolates both sqlite cursor error and json decode failure in one conversation`() = runTest {
        val convId = Uuid.random().toString()
        val good1 = validEntity(convId, 0, "first")
        val oversized = validEntity(convId, 1, "oversized")
        val corruptJson = MessageNodeEntity(
            id = Uuid.random().toString(),
            conversationId = convId,
            nodeIndex = 2,
            messages = "{not-an-array}",
            selectIndex = 0,
        )
        val good2 = validEntity(convId, 3, "fourth")
        val rows = listOf(good1, oversized, corruptJson, good2)

        val store = storeWith(
            rows = rows,
            pagedHook = { limit, offset ->
                // 任何覆盖下标 1 的页都抛 SQLiteBlobTooBigException（模拟超大行撑爆 CursorWindow）
                if (offset <= 1 && offset + limit > 1) {
                    throw SQLiteBlobTooBigException("Row too big to fit into CursorWindow")
                }
            },
        )

        val loaded = store.loadMessageNodes(convId)

        assertEquals(listOf("first", "fourth"), loaded.map { it.currentMessage.toText() })
    }

    @Test
    fun `loadMessageNodes rethrows CancellationException instead of isolating it`() = runTest {
        val convId = Uuid.random().toString()
        val store = storeWith(
            rows = listOf(validEntity(convId, 0, "first")),
            pagedHook = { _, _ -> throw CancellationException("cancelled") },
        )

        var caughtCancellation = false
        try {
            store.loadMessageNodes(convId)
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue("CancellationException must propagate", caughtCancellation)
    }

    @Test
    fun `loadNodeBodies isolates corrupted json and oversized rows in a chunk`() = runTest {
        val convId = Uuid.random().toString()
        val goodId = Uuid.random()
        val corruptId = Uuid.random()
        val oversizedId = Uuid.random()
        val rows = listOf(
            validEntity(convId, 0, "good", id = goodId),
            MessageNodeEntity(
                id = corruptId.toString(),
                conversationId = convId,
                nodeIndex = 1,
                messages = "corrupt-json",
                selectIndex = 0,
            ),
            validEntity(convId, 2, "oversized", id = oversizedId),
        )
        val store = storeWith(
            rows = rows,
            byIdsHook = { ids ->
                if (oversizedId.toString() in ids) {
                    throw SQLiteBlobTooBigException("Row too big")
                }
            },
        )

        val bodies = store.loadNodeBodies(convId, listOf(goodId, corruptId, oversizedId))

        assertEquals(setOf(goodId), bodies.keys)
        assertEquals("good", bodies.getValue(goodId).currentMessage.toText())
    }

    @Test
    fun `loadNodesBefore isolates corrupted json rows and preserves ascending order`() = runTest {
        val convId = Uuid.random().toString()
        val rows = listOf(
            validEntity(convId, 0, "older"),
            MessageNodeEntity(
                id = Uuid.random().toString(),
                conversationId = convId,
                nodeIndex = 1,
                messages = "broken",
                selectIndex = 0,
            ),
            validEntity(convId, 2, "newer"),
        )

        val loaded = storeWith(rows).loadNodesBefore(convId, beforeIndex = 10, limit = 10)

        assertEquals(listOf("older", "newer"), loaded.map { it.currentMessage.toText() })
    }

    @Test
    fun `skipped corrupted json node on active path does not mix sibling branches into pathNodes`() = runTest {
        val convId = Uuid.random()
        val rootId = Uuid.random()
        val badId = Uuid.random()
        val activeLeafId = Uuid.random()
        val sideBranchId = Uuid.random()
        val rows = listOf(
            validEntity(convId.toString(), 0, "root", id = rootId, parentId = null),
            MessageNodeEntity(
                id = badId.toString(),
                conversationId = convId.toString(),
                nodeIndex = 1,
                messages = "{corrupted-json",
                selectIndex = 0,
                parentId = rootId.toString(),
            ),
            validEntity(convId.toString(), 2, "active-leaf", id = activeLeafId, parentId = badId),
            validEntity(convId.toString(), 3, "side-branch", id = sideBranchId, parentId = rootId),
        )

        val loaded = storeWith(rows).loadMessageNodesWithTopology(convId.toString())
        assertEquals(mapOf(badId to rootId), loaded.missingNodeParents)

        val conversation = Conversation.ofId(convId, Uuid.random()).copy(
            messageNodes = loaded.nodes,
            activeLeafNodeId = activeLeafId,
            missingNodeParents = loaded.missingNodeParents,
        )

        assertFalse("Full-loaded conversation must not enter sparse mode", conversation.isSparse)
        assertEquals(0, conversation.omittedNodeCount)
        assertEquals(
            listOf("root", "active-leaf"),
            conversation.pathNodes().map { it.currentMessage.toText() },
        )
        assertEquals(
            listOf(rootId, activeLeafId),
            conversation.currentMessages.map { msg -> loaded.nodes.first { it.currentMessage.id == msg.id }.id },
        )
    }

    @Test
    fun `skipped sqlite oversized node preserves topology via summaries and excludes sibling branches`() = runTest {
        val convId = Uuid.random()
        val rootId = Uuid.random()
        val oversizedId = Uuid.random()
        val activeLeafId = Uuid.random()
        val sideBranchId = Uuid.random()
        val rows = listOf(
            validEntity(convId.toString(), 0, "root", id = rootId, parentId = null),
            validEntity(convId.toString(), 1, "oversized", id = oversizedId, parentId = rootId),
            validEntity(convId.toString(), 2, "active-leaf", id = activeLeafId, parentId = oversizedId),
            validEntity(convId.toString(), 3, "side-branch", id = sideBranchId, parentId = rootId),
        )

        val store = storeWith(
            rows = rows,
            pagedHook = { limit, offset ->
                if (offset <= 1 && offset + limit > 1) {
                    throw SQLiteBlobTooBigException("Row too big to fit into CursorWindow")
                }
            },
        )

        val loaded = store.loadMessageNodesWithTopology(convId.toString())
        assertEquals(mapOf(oversizedId to rootId), loaded.missingNodeParents)

        val conversation = Conversation.ofId(convId, Uuid.random()).copy(
            messageNodes = loaded.nodes,
            activeLeafNodeId = activeLeafId,
            missingNodeParents = loaded.missingNodeParents,
        )
        assertEquals(
            listOf("root", "active-leaf"),
            conversation.pathNodes().map { it.currentMessage.toText() },
        )
    }

    @Test
    fun `consecutive bad nodes, bad root, bad active leaf, and cycles are handled safely`() = runTest {
        val convId = Uuid.random()
        val rootBadId = Uuid.random()
        val midBad1Id = Uuid.random()
        val midBad2Id = Uuid.random()
        val goodMidId = Uuid.random()
        val badLeafId = Uuid.random()
        val sideBranchId = Uuid.random()

        val rows = listOf(
            MessageNodeEntity(
                id = rootBadId.toString(),
                conversationId = convId.toString(),
                nodeIndex = 0,
                messages = "bad-root",
                selectIndex = 0,
                parentId = null,
            ),
            MessageNodeEntity(
                id = midBad1Id.toString(),
                conversationId = convId.toString(),
                nodeIndex = 1,
                messages = "bad-mid-1",
                selectIndex = 0,
                parentId = rootBadId.toString(),
            ),
            MessageNodeEntity(
                id = midBad2Id.toString(),
                conversationId = convId.toString(),
                nodeIndex = 2,
                messages = "bad-mid-2",
                selectIndex = 0,
                parentId = midBad1Id.toString(),
            ),
            validEntity(convId.toString(), 3, "good-mid", id = goodMidId, parentId = midBad2Id),
            MessageNodeEntity(
                id = badLeafId.toString(),
                conversationId = convId.toString(),
                nodeIndex = 4,
                messages = "bad-leaf",
                selectIndex = 0,
                parentId = goodMidId.toString(),
            ),
            validEntity(convId.toString(), 5, "side-branch", id = sideBranchId, parentId = rootBadId),
        )

        val loaded = storeWith(rows).loadMessageNodesWithTopology(convId.toString())
        val convWithBadLeaf = Conversation.ofId(convId, Uuid.random()).copy(
            messageNodes = loaded.nodes,
            activeLeafNodeId = badLeafId,
            missingNodeParents = loaded.missingNodeParents,
        )
        assertEquals(
            listOf("good-mid"),
            convWithBadLeaf.pathNodes().map { it.currentMessage.toText() },
        )

        // 环防御：missingNodeParents 成环时 pathToLeaf 返回 null 而非死循环
        val a = Uuid.random()
        val b = Uuid.random()
        val cyclicResult = loaded.nodes.pathToLeaf(
            leafId = a,
            missingNodeParents = mapOf(a to b, b to a),
        )
        assertEquals(null, cyclicResult)
    }

    private class FakeMessageNodeDAO(
        private val rows: List<MessageNodeEntity>,
        private val pagedHook: ((limit: Int, offset: Int) -> Unit)?,
        private val byIdsHook: ((ids: List<String>) -> Unit)?,
    ) : MessageNodeDAO {
        override suspend fun getNodesOfConversationPaged(
            conversationId: String,
            limit: Int,
            offset: Int,
        ): List<MessageNodeEntity> {
            pagedHook?.invoke(limit, offset)
            val filtered = rows.filter { it.conversationId == conversationId }.sortedBy { it.nodeIndex }
            return filtered.drop(offset).take(limit)
        }

        override suspend fun getNodesByIds(nodeIds: List<String>): List<MessageNodeEntity> {
            byIdsHook?.invoke(nodeIds)
            val idSet = nodeIds.toSet()
            return rows.filter { it.id in idSet }
        }

        override suspend fun getNodesBefore(
            conversationId: String,
            beforeIndex: Int,
            limit: Int,
        ): List<MessageNodeEntity> = rows
            .filter { it.conversationId == conversationId && it.nodeIndex < beforeIndex }
            .sortedByDescending { it.nodeIndex }
            .take(limit)

        override suspend fun countAll(): Int = rows.size
        override suspend fun getNodesOfConversation(conversationId: String): List<MessageNodeEntity> =
            rows.filter { it.conversationId == conversationId }
        override suspend fun getNodeSummaries(conversationId: String): List<MessageNodeSummaryRow> = rows
            .filter { it.conversationId == conversationId }
            .sortedBy { it.nodeIndex }
            .map {
                MessageNodeSummaryRow(
                    id = it.id,
                    parentId = it.parentId,
                    nodeIndex = it.nodeIndex,
                    selectIndex = it.selectIndex,
                    messageBytes = it.messages.length.toLong(),
                    selectedMessageId = it.selectedMessageId,
                )
            }
        override suspend fun getNodeTreeRows(conversationId: String): List<MessageNodeTreeRow> = emptyList()
        override suspend fun insertAll(nodes: List<MessageNodeEntity>) = Unit
        override suspend fun insert(node: MessageNodeEntity) = Unit
        override suspend fun update(node: MessageNodeEntity) = Unit
        override suspend fun deleteByConversation(conversationId: String) = Unit
        override suspend fun deleteById(nodeId: String) = Unit
        override suspend fun getNodeDiffRows(conversationId: String): List<MessageNodeDiffRow> = emptyList()
        override suspend fun deleteByIds(conversationId: String, nodeIds: List<String>) = Unit
        override suspend fun getNodeIndexOf(nodeId: String): Int? = null
        override suspend fun getMaxNodeIndex(conversationId: String): Int = -1
        override suspend fun hasFileReference(encodedFileUrl: String): Boolean = false
        override suspend fun getAllRefRows(): List<MessageNodeRefRow> = emptyList()
        override suspend fun countTikzCandidateConversations(): Int = 0
        override suspend fun findTikzCandidateConversationIds(afterId: String, limit: Int): List<String> = emptyList()
    }

    private class FakeFavoriteDAO(
        private val favoriteNodeIds: List<String>,
    ) : FavoriteDAO {
        override suspend fun getFavoriteNodeIdsOfConversation(conversationId: String): List<String> = favoriteNodeIds
        override suspend fun upsert(favorite: FavoriteEntity) = Unit
        override fun listAll(): Flow<List<FavoriteEntity>> = emptyFlow()
        override fun listByType(type: String): Flow<List<FavoriteEntity>> = emptyFlow()
        override suspend fun getRefKeysByType(type: String): List<String> = emptyList()
        override suspend fun deleteNodeFavoritesOfConversation(conversationId: String): Int = 0
        override suspend fun deleteByRefKeys(refKeys: List<String>): Int = 0
        override suspend fun getByRefKey(refKey: String): FavoriteEntity? = null
        override suspend fun existsByRefKey(refKey: String): Boolean = false
        override suspend fun deleteByRefKey(refKey: String): Int = 0
        override suspend fun deleteById(id: String): Int = 0
    }
}
