package app.androidrik.rikkahub.data.cards

import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.data.sync.packAppFiles
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardBackupDeviceTest {
    @Test
    fun unopenedLegacyFileIsPackedOnAndroid() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "card-backup").toFile()
        try {
            val files = File(dir, "files")
            val id = "23400000-a123-4267-8910-0123456789ab"
            val state = CardStateStore(files)
            assertEquals(CardStateWrite.Success, state.updateVars(id, mapOf("count" to JsonPrimitive(7))))
            assertTrue(state.fileFor(id).renameTo(File(files, "$id.json")))
            val zip = File(dir, "state.zip")
            ZipOutputStream(zip.outputStream()).use { packAppFiles(files, it, {}) }
            ZipFile(zip).use { assertEquals("card_states/$id.json", it.entries().asSequence().single().name) }
            assertEquals(JsonPrimitive(7), CardStateStore(files).vars(id)["count"])
        } finally {
            dir.deleteRecursively()
        }
    }
}
