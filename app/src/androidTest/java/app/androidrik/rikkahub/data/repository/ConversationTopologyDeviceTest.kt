package app.androidrik.rikkahub.data.repository

import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.dao.MessageNodeDAO
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.sync.lan.captureLanConversation
import app.androidrik.rikkahub.data.sync.lan.materializeLanConversation
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.koin.core.context.GlobalContext
import java.io.File
import java.time.Instant
import kotlin.uuid.Uuid

/** Real app/Room/UI; the package guard prevents synthetic corruption in a daily-use profile. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ConversationTopologyDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val koin get() = GlobalContext.get()
    private val repo get() = koin.get<ConversationRepository>()
    private val db get() = koin.get<AppDatabase>()
    private val output get() = File(context.filesDir, "topology-acceptance").apply { mkdirs() }

    @Before fun ready(): Unit = runBlocking {
        check(context.packageName == "app.androidrik.rikkahub.topologyverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(45_000))
        koin.get<SettingsStore>().awaitLoaded()
    }

    private fun node(text: String, parent: Uuid? = null) =
        MessageNode(parentId = parent, messages = listOf(UIMessage.user(text)))

    private suspend fun seed(nodes: List<MessageNode>, leaf: Uuid): Conversation = Conversation(
        assistantId = koin.get<SettingsStore>().settingsFlow.value.getCurrentAssistant().id,
        title = "Topology acceptance ${Uuid.random()}", messageNodes = nodes, activeLeafNodeId = leaf,
    ).also { repo.insertConversation(it) }

    private suspend fun damage(id: Uuid, raw: String = "{topology-corrupt-json") {
        val row = db.messageNodeDao().getNodesByIds(listOf(id.toString())).single()
        db.messageNodeDao().update(row.copy(messages = raw))
    }

    private suspend fun load(id: Uuid) = requireNotNull(repo.getConversationById(id))
    private fun Conversation.texts() = currentMessages.map { it.toText() }

    private fun remember(conversation: Conversation, expected: List<String>) {
        File(output, "reload-${conversation.id}.json").writeText(buildJsonObject {
            put("id", conversation.id.toString())
            put("texts", buildJsonArray { expected.forEach { add(it) } })
            put("missing", conversation.missingNodeParents.size)
        }.toString())
    }

    private fun show(conversation: Conversation, visible: String, hidden: String, filename: String) {
        ActivityScenario.launch<RouteActivity>(Intent(context, RouteActivity::class.java)
            .putExtra("conversationId", conversation.id.toString())).use {
            compose.waitUntil(20_000) {
                compose.onAllNodesWithText(visible, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
            compose.onAllNodesWithText(hidden, substring = true).assertCountEquals(0)
            File(output, filename).outputStream().use { stream ->
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
    }

    @Test fun aCorruptAncestorKeepsSiblingOutOfProductionChat(): Unit = runBlocking {
        output.listFiles().orEmpty().filter { it.name.startsWith("reload-") }.forEach { it.delete() }
        val root = node("TOPO_ROOT_A")
        val side = node("TOPO_SIDE_MUST_NOT_APPEAR_A", root.id)
        val bad = node("will be damaged", root.id)
        val leaf = node("TOPO_ACTIVE_LEAF_A", bad.id)
        val source = seed(listOf(root, side, bad, leaf), leaf.id)
        damage(bad.id)
        val loaded = load(source.id)
        assertEquals(listOf("TOPO_ROOT_A", "TOPO_ACTIVE_LEAF_A"), loaded.texts())
        assertEquals(mapOf(bad.id to root.id), loaded.missingNodeParents)
        assertFalse(loaded.isSparse)
        show(loaded, "TOPO_ACTIVE_LEAF_A", "TOPO_SIDE_MUST_NOT_APPEAR_A", "corrupt-ancestor-chat.png")
        remember(loaded, loaded.texts())
        Log.i("TopologyAcceptance", "PASS corrupt JSON ancestor + production chat UI")
    }

    @Test fun bEntireActivePathUnreadableThenRealSendStaysOffSibling(): Unit = runBlocking {
        val root = node("root to damage")
        val badLeaf = node("leaf to damage", root.id)
        val side = node("TOPO_SIDE_MUST_NOT_APPEAR_B", root.id)
        val source = seed(listOf(root, badLeaf, side), badLeaf.id)
        damage(root.id)
        damage(badLeaf.id)
        val loaded = load(source.id)
        assertTrue(loaded.currentMessages.isEmpty())
        val service = koin.get<ChatService>()
        withContext(Dispatchers.Main) {
            assertTrue(service.ensureConversationLoaded(source.id))
            service.sendMessage(source.id, listOf(UIMessagePart.Text("TOPO_NEW_MESSAGE_B")), answer = false)
        }
        val continued = withTimeout(20_000) {
            var snapshot = load(source.id)
            while (snapshot.texts() != listOf("TOPO_NEW_MESSAGE_B")) {
                delay(100)
                snapshot = load(source.id)
            }
            snapshot
        }
        assertEquals(badLeaf.id, continued.messageNodes.last().parentId)
        for (id in listOf(root.id, badLeaf.id)) {
            assertEquals("{topology-corrupt-json", db.messageNodeDao().getNodesByIds(listOf(id.toString())).single().messages)
        }
        show(continued, "TOPO_NEW_MESSAGE_B", "TOPO_SIDE_MUST_NOT_APPEAR_B", "continued-empty-path-chat.png")
        remember(continued, continued.texts())
        Log.i("TopologyAcceptance", "PASS empty active path + actual ChatService send + original corrupt rows preserved")
    }

    @Test fun cExportImportAndRoomReloadPreserveMissingRootAndLeaf(): Unit = runBlocking {
        val root = Uuid.random()
        val badLeaf = Uuid.random()
        val active = node("TOPO_IMPORTED_ACTIVE_C", root)
        val side = node("TOPO_SIDE_MUST_NOT_APPEAR_C", root)
        val assistantId = koin.get<SettingsStore>().settingsFlow.value.getCurrentAssistant().id
        for (leafParent in listOf(active.id, root)) {
            val source = Conversation(assistantId = assistantId, messageNodes = listOf(active, side),
                activeLeafNodeId = badLeaf, missingNodeParents = mapOf(root to null, badLeaf to leafParent))
            val json = ConversationSerializer.toJson(source)
            File(output, "export-${source.id}.json").writeText(json)
            val imported = ConversationSerializer.parse(json).remapForImport(assistantId)
            repo.insertConversation(imported)
            val reloaded = load(imported.id)
            assertEquals(imported.missingNodeParents, reloaded.missingNodeParents)
            assertEquals(imported.activeLeafNodeId, reloaded.activeLeafNodeId)
            assertEquals(if (leafParent == root) emptyList<String>() else listOf("TOPO_IMPORTED_ACTIVE_C"), reloaded.texts())
            assertEquals(2, db.messageNodeDao().getNodesOfConversation(imported.id.toString()).count { it.messages == "[]" })
            assertEquals(2, reloaded.messageNodes.size)
            remember(reloaded, reloaded.texts())
        }
        Log.i("TopologyAcceptance", "PASS JSON export/import + ID remap + real Room placeholder reload (active and empty paths)")
    }

    @Test fun dOversizedSQLiteRowIsIsolatedAndTopologySurvives(): Unit = runBlocking {
        val root = node("TOPO_ROOT_D")
        val huge = node("will exceed CursorWindow", root.id)
        val leaf = node("TOPO_ACTIVE_LEAF_D", huge.id)
        val side = node("TOPO_SIDE_MUST_NOT_APPEAR_D", root.id)
        val source = seed(listOf(root, huge, leaf, side), leaf.id)
        damage(huge.id, JsonInstant.encodeToString(listOf(UIMessage.user("x".repeat(10 * 1024 * 1024)))))
        // The production Requery driver uses a 32 MiB default window. Give only these real
        // cursors a 2 MiB window; do not change globals or synthesize a database exception.
        val dao = db.messageNodeDao()
        var cursorFailures = 0
        val boundedDao = object : MessageNodeDAO by dao {
            override suspend fun getNodesOfConversationPaged(conversationId: String, limit: Int, offset: Int): List<MessageNodeEntity> {
                val cursor = db.openHelper.readableDatabase.query(
                    "SELECT id, conversation_id, node_index, messages, select_index, parent_id, selected_message_id " +
                        "FROM message_node WHERE conversation_id = ? ORDER BY node_index ASC LIMIT ? OFFSET ?",
                    arrayOf<Any>(conversationId, limit, offset),
                )
                check(cursor is io.requery.android.database.sqlite.SQLiteCursor)
                cursor.setWindow(io.requery.android.database.CursorWindow("topology-acceptance", 2 * 1024 * 1024))
                return cursor.use {
                    try {
                        buildList {
                            while (cursor.moveToNext()) add(MessageNodeEntity(
                                cursor.getString(0), cursor.getString(1), cursor.getInt(2), cursor.getString(3),
                                cursor.getInt(4), cursor.getString(5), cursor.getString(6),
                            ))
                        }
                    } catch (error: RuntimeException) {
                        cursorFailures++
                        throw error
                    }
                }
            }
        }
        val stored = ConversationNodeStore(boundedDao, db.favoriteDao(), db).loadMessageNodesWithTopology(source.id.toString())
        val loaded = conversationEntityToConversation(
            requireNotNull(db.conversationDao().getConversationById(source.id.toString())), stored.nodes,
            missingNodeParents = stored.missingNodeParents,
        )
        assertTrue("Real SQLite cursor failures must exercise the isolation path", cursorFailures > 0)
        assertEquals(listOf(root.id, leaf.id), loaded.pathNodes().map { it.id })
        assertEquals(mapOf(huge.id to root.id), loaded.missingNodeParents)
        val imported = ConversationSerializer.parse(ConversationSerializer.toJson(loaded)).remapForImport(source.assistantId)
        repo.insertConversation(imported)
        val restored = load(imported.id)
        assertEquals(loaded.texts(), restored.texts())
        remember(restored, restored.texts())
        Log.i("TopologyAcceptance", "PASS real oversized SQLite row (10 MiB) + topology recovery + export/import")
    }

    @Test fun eLanRoundTripAndRepositoryApplyKeepMissingTopology(): Unit = runBlocking {
        val root = Uuid.random()
        val missingLeaf = Uuid.random()
        val active = node("TOPO_LAN_ACTIVE_E", root)
        val side = node("TOPO_SIDE_MUST_NOT_APPEAR_E", root)
        val assistantId = koin.get<SettingsStore>().settingsFlow.value.getCurrentAssistant().id
        val persistedTime = Instant.ofEpochMilli(System.currentTimeMillis())
        val wireSource = Conversation(assistantId = assistantId, messageNodes = listOf(active, side),
            createAt = persistedTime, updateAt = persistedTime,
            activeLeafNodeId = missingLeaf, missingNodeParents = mapOf(root to null, missingLeaf to active.id))
        val wireFile = File(output, "lan-conversation.json")
        val capture = captureLanConversation(wireSource, context.filesDir, wireFile, JsonInstant)
        val received = materializeLanConversation(capture.manifest, context.filesDir, JsonInstant) { capture.objectFiles[it] }
        assertEquals(wireSource.missingNodeParents, received.missingNodeParents)
        db.withTransaction { repo.applyLanConversation(received, null) }
        val reloaded = load(received.id)
        assertEquals(listOf("TOPO_LAN_ACTIVE_E"), reloaded.texts())
        assertEquals(wireSource.missingNodeParents, reloaded.missingNodeParents)
        val recaptured = captureLanConversation(reloaded, context.filesDir, File(output, "lan-recaptured.json"), JsonInstant)
        assertEquals(capture.manifest.sha256, recaptured.manifest.sha256)
        remember(reloaded, reloaded.texts())
        Log.i("TopologyAcceptance", "PASS LAN wire/hash roundtrip + actual repository apply + Room reload")
    }

    /** Run again in a fresh instrumentation process after am force-stop. */
    @Test fun zVerifyColdRestart(): Unit = runBlocking {
        val states = output.listFiles().orEmpty().filter { it.name.startsWith("reload-") && it.extension == "json" }
        assertTrue("Seed device acceptance before cold restart verification", states.size >= 6)
        for (state in states) {
            val expected = JsonInstant.parseToJsonElement(state.readText()).jsonObject
            val reloaded = load(Uuid.parse(expected.getValue("id").jsonPrimitive.content))
            assertEquals(expected.getValue("texts").jsonArray.map { it.jsonPrimitive.content }, reloaded.texts())
            assertEquals(expected.getValue("missing").jsonPrimitive.int, reloaded.missingNodeParents.size)
            assertTrue(reloaded.pathNodes().none { it.currentMessage.toText().contains("SIDE_MUST_NOT_APPEAR") })
        }
        File(output, "cold-restart-result.txt").writeText("PASS ${states.size} persisted conversation snapshots")
        Log.i("TopologyAcceptance", "PASS ${states.size} persisted snapshots reloaded after process startup")
    }
}
