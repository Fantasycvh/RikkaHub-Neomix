package app.androidrik.rikkahub.data.cards

import app.androidrik.rikkahub.data.sync.packAppFiles
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.util.concurrent.Executors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardStateStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun store(root: File = temp.newFolder()): CardStateStore = CardStateStore(root)

    @Test
    fun backupMigratesUnopenedLegacyStateAndRestoresVars() {
        val id = "23400000-a123-4267-8910-0123456789ab"
        val files = temp.newFolder()
        val first = store(files)
        val state = buildJsonObject { put("score", 7) }
        first.setCardState(id, "m:0", state)
        first.updateVars(id, mapOf("step" to JsonPrimitive(3)))
        val target = File(files, "card_states/$id.json")
        val legacy = File(files, "$id.json")
        assertTrue(target.renameTo(legacy))
        val unrelated = File(files, "33400000-a123-4267-8910-0123456789ab.json").apply { writeText("{}") }
        File(target.parentFile, "$id.json.tmp").writeText("pending")
        val zip = temp.newFile()
        ZipOutputStream(zip.outputStream()).use { packAppFiles(files, it, {}) }
        assertFalse(legacy.exists())
        assertTrue(unrelated.exists())
        val restored = temp.newFolder()
        ZipFile(zip).use { archive ->
            val entry = archive.entries().asSequence().single()
            assertEquals("card_states/$id.json", entry.name)
            val dest = File(restored, entry.name)
            requireNotNull(dest.parentFile).mkdirs()
            archive.getInputStream(entry).use { input -> dest.outputStream().use { input.copyTo(it) } }
        }
        val reader = store(restored)
        assertEquals(state, reader.cardState(id, "m:0"))
        assertEquals(JsonPrimitive(3), reader.vars(id)["step"])
        reader.deleteConversation(id)
        assertNull(store(restored).cardState(id, "m:0"))
    }

    @Test
    fun restoredStateWinsAndLegacyReadIsIdempotent() {
        val id = "23400000-a123-4267-8910-0123456789ab"
        val files = temp.newFolder()
        val store = store(files)
        store.updateVars(id, mapOf("n" to JsonPrimitive(1)))
        val target = store.fileFor(id)
        val legacy = File(files, "$id.json")
        assertTrue(target.renameTo(legacy))
        assertEquals(JsonPrimitive(1), store.vars(id)["n"])
        assertFalse(legacy.exists())
        target.copyTo(legacy)
        store.updateVars(id, mapOf("n" to JsonPrimitive(2)))
        repeat(2) { store.migrateBeforeBackup() }
        assertEquals(JsonPrimitive(2), store.vars(id)["n"])
        assertTrue(File(target.parentFile, "$id.json.legacy").exists())
        target.writeText("{invalid")
        assertEquals(JsonPrimitive(1), store.vars(id)["n"])
        store.deleteConversation(id)
        assertTrue(requireNotNull(target.parentFile).listFiles().isNullOrEmpty())
    }

    @Test
    fun `independent cards cannot lose concurrent increments`() {
        val store = store()
        val threads = Executors.newFixedThreadPool(4)
        try {
            List(4) {
                threads.submit { repeat(10) { store.incrementVariable("conv", "score", 1.0) } }
            }.forEach { it.get() }
            assertEquals(40.0, store.vars("conv").getValue("score").jsonPrimitive.content.toDouble(), 0.0)
        } finally {
            threads.shutdownNow()
        }
    }

    @Test
    fun `state and vars round trip across instances`() {
        val root = temp.newFolder()
        val first = store(root)
        first.setCardState("conv-1", "msg:0", buildJsonObject {
            put("step", JsonPrimitive(3))
            put("answer", JsonPrimitive("A"))
        })
        first.updateVars("conv-1", mapOf("score" to JsonPrimitive(10)))

        val second = CardStateStore(root)
        val state = second.cardState("conv-1", "msg:0")
        assertNotNull(state)
        assertEquals(3, state!!["step"]!!.jsonPrimitive.content.toInt())
        assertEquals(10, second.vars("conv-1")["score"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `prototype poisoning keys are stripped recursively`() {
        val store = store()
        store.setCardState(
            "conv",
            "card",
            buildJsonObject {
                put("__proto__", JsonPrimitive("polluted"))
                put("safe", JsonPrimitive(1))
                put("nested", buildJsonObject {
                    put("constructor", JsonPrimitive("evil"))
                    put("prototype", JsonPrimitive("evil"))
                    put("ok", JsonPrimitive(true))
                })
            },
        )
        val state = store.cardState("conv", "card")!!.toString()
        assertFalse(state.contains("__proto__"))
        assertFalse(state.contains("constructor"))
        assertFalse(state.contains("prototype"))
        assertTrue(state.contains("safe"))
    }

    @Test
    fun `oversized card state is rejected`() {
        val store = store()
        val huge = "x".repeat(MAX_CARD_STATE_BYTES + 32)
        val result = store.setCardState("conv", "card", buildJsonObject { put("blob", JsonPrimitive(huge)) })
        assertTrue(result is CardStateWrite.Rejected)
        assertNull(store.cardState("conv", "card"))
    }

    @Test
    fun `deeply nested json is rejected`() {
        val store = store()
        val nested = buildString {
            repeat(MAX_CARD_STATE_JSON_DEPTH + 4) { append("{\"a\":") }
            append("1")
            repeat(MAX_CARD_STATE_JSON_DEPTH + 4) { append("}") }
        }
        val result = store.setCardState("conv", "card", Json.parseToJsonElement(nested))
        assertTrue(result is CardStateWrite.Rejected)
    }

    @Test
    fun `card count is capped by lru eviction`() {
        val root = temp.newFolder()
        val store = store(root)
        repeat(MAX_TRACKED_CARDS + 6) { index ->
            store.setCardState("conv", "card-$index", buildJsonObject { put("i", JsonPrimitive(index)) })
        }
        val document = Json.parseToJsonElement(store.fileFor("conv").readText()).jsonObject
        assertEquals(MAX_TRACKED_CARDS, document["cards"]!!.jsonObject.size)
    }

    @Test
    fun `corrupt document is quarantined instead of crashing`() {
        val root = temp.newFolder()
        val store = store(root)
        store.setCardState("conv", "card", buildJsonObject { put("a", JsonPrimitive(1)) })
        val file = store.fileFor("conv")
        file.writeText("{not json")

        assertEquals(0, store.vars("conv").size)
        assertTrue(File(file.parentFile, file.name + ".corrupt").exists())
        assertNull(store.cardState("conv", "card"))
    }

    @Test
    fun `invalid variable names are rejected and replace mode drops old keys`() {
        val store = store()
        assertTrue(
            store.updateVars("conv", mapOf("bad key" to JsonPrimitive(1))) is CardStateWrite.Rejected,
        )
        store.updateVars("conv", mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2)))
        store.updateVars("conv", mapOf("c" to JsonPrimitive(3)), replace = true)
        val vars = store.vars("conv")
        assertEquals(1, vars.size)
        assertEquals("3", vars["c"]!!.jsonPrimitive.content)
    }

    @Test
    fun `delete conversation removes the document`() {
        val store = store()
        store.setCardState("conv", "card", buildJsonObject { put("a", JsonPrimitive(1)) })
        val file = store.fileFor("conv")
        assertTrue(file.exists())
        store.deleteConversation("conv")
        assertFalse(file.exists())
    }
}
