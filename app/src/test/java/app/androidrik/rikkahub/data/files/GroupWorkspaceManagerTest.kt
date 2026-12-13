package app.androidrik.rikkahub.data.files

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** design-chatservice-responsibility-refactoring-2026-12-13 P11a · data/files/GroupWorkspaceManager.kt */
class GroupWorkspaceManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val payload = LinuxImageManifest.REQUIRED_FILES.associateWith { name ->
        when (name) {
            "sources.json" -> """{"ok":true}""".toByteArray()
            "NOTICE.txt" -> "Notice body".toByteArray()
            else -> "fixture:$name".toByteArray()
        }
    }
    private val manifest = LinuxImageManifest(
        format = 1,
        id = "fixture-v1",
        displayName = "Debian Fixture",
        kernel = "6.12",
        python = "3.12",
        engine = "v86-0.5.494",
        memoryMiB = 256,
        files = payload.map { (name, bytes) ->
            LinuxImageFile(name, bytes.size.toLong(), GroupLinuxImageStore.sha256(bytes))
        },
    )
    private val rawManifest = Json.encodeToString(manifest).toByteArray()
    private val catalogEntry = LinuxImageCatalogEntry(GroupLinuxImageStore.sha256(rawManifest), manifest)

    private fun imageZip(): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            (mapOf("manifest.json" to rawManifest) + payload).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun `workspace operations delegate to store and enforce authorize gate`() = runBlocking {
        val filesDir = temp.newFolder("files")
        val manager = GroupWorkspaceManager(filesDir = filesDir)
        val convId = Uuid.random()

        val deny = suspend { throw IllegalArgumentException("群聊不存在") }
        assertTrue(runCatching { manager.listFiles(convId, deny) }.isFailure)
        assertTrue(runCatching { manager.writeFile(convId, "notes.md", "secret", null, deny) }.isFailure)
        assertTrue(File(filesDir, "workspaces/${GroupWorkspaceStore.rootName(convId)}/files").listFiles().isNullOrEmpty())

        var authCalls = 0
        val created = manager.writeFile(convId, "notes.md", "hello workspace", null) { authCalls++ }
        assertEquals("notes.md", created?.path)
        assertEquals(listOf("notes.md"), manager.listFiles(convId) { authCalls++ }.map { it.path })
        val snapshot = manager.readFile(convId, "notes.md") { authCalls++ }
        assertEquals("hello workspace", snapshot.content)

        val exported = ByteArrayOutputStream()
        manager.exportWorkspace(convId, exported) { authCalls++ }
        val entries = mutableListOf<String>()
        ZipInputStream(exported.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries += entry.name
            }
        }
        assertEquals(listOf("notes.md"), entries)
        assertTrue(authCalls >= 4)

        val deleted = manager.writeFile(convId, "notes.md", null, created?.sha256)
        assertNull(deleted)
        assertTrue(manager.listFiles(convId).isEmpty())
    }

    @Test
    fun `linux image lifecycle delegates to image store and gracefully handles null dependencies`() = runBlocking {
        val filesDir = temp.newFolder("files-linux")
        val imagesRoot = temp.newFolder("images")
        val store = GroupLinuxImageStore(imagesRoot, listOf(catalogEntry))
        val manager = GroupWorkspaceManager(filesDir = filesDir, linuxImages = store, skillManager = null)

        assertEquals(LinuxImageStatus.MISSING, manager.listLinuxImages().single().status)
        assertEquals("Debian Fixture", manager.linuxImageDisplayName(catalogEntry.fingerprint))
        assertNull(manager.linuxImageDisplayName("unknown-id"))
        assertTrue(runCatching { manager.ensureLinuxImageInstalled(catalogEntry.fingerprint) }.isFailure)

        val installed = manager.installLinuxImage(imageZip().inputStream())
        assertEquals(catalogEntry.fingerprint, installed.fingerprint)
        manager.ensureLinuxImageInstalled(catalogEntry.fingerprint)
        assertEquals("""{"ok":true}""" + "\n\nNotice body", manager.readLinuxImageInfo(catalogEntry.fingerprint))
        assertNull(manager.readGroupSkill("any-skill"))

        manager.removeLinuxImage(catalogEntry.fingerprint)
        assertEquals(LinuxImageStatus.MISSING, manager.listLinuxImages().single().status)

        val bareManager = GroupWorkspaceManager(filesDir = filesDir)
        assertNull(bareManager.linuxImageDisplayName(catalogEntry.fingerprint))
        assertTrue(runCatching { bareManager.listLinuxImages() }.isFailure)
    }
}
