package app.androidrik.rikkahub.data.sync

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** D596 ⑥：草稿文字进出备份与覆盖/合并语义（纯 JVM）。 */
class DraftBackupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var filesDir: File

    private fun draftsFile(): File = File(filesDir, app.androidrik.rikkahub.data.draft.CHAT_DRAFTS_FILE_NAME)

    @Test
    fun `exports only non blank draft texts`() {
        filesDir = tmp.newFolder("files")
        draftsFile().writeText(
            """
            {"version":1,"drafts":{
              "11111111-1111-1111-1111-111111111111":{"text":"hello","attachments":[{"type":"text"}],"updatedAt":5},
              "22222222-2222-2222-2222-222222222222":{"text":"   ","attachments":[{"type":"text"}],"updatedAt":6},
              "33333333-3333-3333-3333-333333333333":{"text":"world","updatedAt":7}
            }}
            """.trimIndent()
        )

        val texts = DraftBackup.exportTexts(filesDir)

        assertEquals(
            mapOf(
                "11111111-1111-1111-1111-111111111111" to "hello",
                "33333333-3333-3333-3333-333333333333" to "world",
            ),
            texts,
        )
    }

    @Test
    fun `overwrite applies backup texts keeps attachments and clears missing drafts`() {
        filesDir = tmp.newFolder("files")
        draftsFile().writeText(
            """
            {"version":1,"drafts":{
              "11111111-1111-1111-1111-111111111111":{"text":"local","attachments":[{"type":"text"}],"updatedAt":1},
              "22222222-2222-2222-2222-222222222222":{"text":"gone"},
              "33333333-3333-3333-3333-333333333333":{"text":"outside with attachment","attachments":[{"type":"text"}]}
            }}
            """.trimIndent()
        )
        val payload = DraftBackup.encode(
            mapOf(
                "11111111-1111-1111-1111-111111111111" to "restored",
                "44444444-4444-4444-4444-444444444444" to "new",
            )
        ).toByteArray()

        val applied = DraftBackup.importBytes(filesDir, payload, RestoreMode.OVERWRITE)

        assertEquals(2, applied)
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(draftsFile().readText()).jsonObject
        val drafts = parsed["drafts"]!!.jsonObject
        val first = drafts["11111111-1111-1111-1111-111111111111"]!!.jsonObject
        assertEquals("restored", first["text"]!!.jsonPrimitive.content)
        assertTrue(first["attachments"]!!.jsonArray.isNotEmpty())
        assertFalse(drafts.containsKey("22222222-2222-2222-2222-222222222222"))
        val third = drafts["33333333-3333-3333-3333-333333333333"]!!.jsonObject
        assertEquals("", third["text"]!!.jsonPrimitive.content)
        assertTrue(third["attachments"]!!.jsonArray.isNotEmpty())
        assertEquals("new", drafts["44444444-4444-4444-4444-444444444444"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `merge keeps local drafts and applies backup texts`() {
        filesDir = tmp.newFolder("files")
        draftsFile().writeText(
            """
            {"version":1,"drafts":{
              "11111111-1111-1111-1111-111111111111":{"text":"local"},
              "22222222-2222-2222-2222-222222222222":{"text":"keep"}
            }}
            """.trimIndent()
        )
        val payload = DraftBackup.encode(
            mapOf(
                "11111111-1111-1111-1111-111111111111" to "from-backup",
                "33333333-3333-3333-3333-333333333333" to "added",
            )
        ).toByteArray()

        val applied = DraftBackup.importBytes(filesDir, payload, RestoreMode.MERGE)

        assertEquals(2, applied)
        val drafts = kotlinx.serialization.json.Json.parseToJsonElement(draftsFile().readText()).jsonObject["drafts"]!!.jsonObject
        assertEquals("from-backup", drafts["11111111-1111-1111-1111-111111111111"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("keep", drafts["22222222-2222-2222-2222-222222222222"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("added", drafts["33333333-3333-3333-3333-333333333333"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `empty backup overwrite clears all text but preserves attachments`() {
        filesDir = tmp.newFolder("files")
        draftsFile().writeText(
            """
            {"version":1,"drafts":{
              "11111111-1111-1111-1111-111111111111":{"text":"local","attachments":[{"type":"text"}]},
              "22222222-2222-2222-2222-222222222222":{"text":"plain"}
            }}
            """.trimIndent()
        )

        val applied = DraftBackup.importBytes(filesDir, DraftBackup.encode(emptyMap()).toByteArray(), RestoreMode.OVERWRITE)

        assertEquals(0, applied)
        val drafts = kotlinx.serialization.json.Json.parseToJsonElement(draftsFile().readText()).jsonObject["drafts"]!!.jsonObject
        assertFalse(drafts.containsKey("22222222-2222-2222-2222-222222222222"))
        val withAttachment = drafts["11111111-1111-1111-1111-111111111111"]!!.jsonObject
        assertEquals("", withAttachment["text"]!!.jsonPrimitive.content)
        assertTrue(withAttachment["attachments"]!!.jsonArray.isNotEmpty())
    }

    @Test
    fun `missing existing file creates drafts file from backup`() {
        filesDir = tmp.newFolder("files")
        val payload = DraftBackup.encode(mapOf("11111111-1111-1111-1111-111111111111" to "fresh")).toByteArray()

        assertEquals(1, DraftBackup.importBytes(filesDir, payload, RestoreMode.OVERWRITE))
        assertTrue(draftsFile().isFile)
        assertFalse(File(filesDir, "chat_drafts.json.tmp").exists())
    }

    @Test
    fun `invalid drafts payload fails and leaves local drafts untouched`() {
        filesDir = tmp.newFolder("files")
        val original = """{"version":1,"drafts":{"11111111-1111-1111-1111-111111111111":{"text":"local"}}}"""
        draftsFile().writeText(original)

        var failed = false
        try {
            DraftBackup.importBytes(filesDir, "{}".toByteArray(), RestoreMode.OVERWRITE)
        } catch (expected: IllegalStateException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(original, draftsFile().readText())
    }

    @Test
    fun invalidEntriesNeverBecomeAnEmptyOverwrite() {
        filesDir = tmp.newFolder("files")
        val id = "11111111-1111-1111-1111-111111111111"
        val original = """{"version":1,"drafts":{"$id":{"text":"local"}}}"""
        draftsFile().writeText(original)
        for (payload in listOf(
            """{"format":2,"drafts":{}}""",
            """{"format":1,"drafts":{"bad":"text"}}""",
            """{"format":1,"drafts":{"$id":false}}""",
            """{"format":1,"drafts":{"$id":{}}}""",
            """{"format":1,"drafts":{"$id":"  "}}""",
        )) {
            assertTrue(runCatching { DraftBackup.importBytes(filesDir, payload.toByteArray(), RestoreMode.OVERWRITE) }.isFailure)
            assertEquals(original, draftsFile().readText())
        }
    }

    @Test
    fun `drafts backup entry is counted under FILES manifest section`() {
        assertEquals(BackupManifestSection.FILES, classifyBackupEntry(DraftBackup.ZIP_ENTRY))
    }
}
