package app.androidrik.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** 工作区内的软链可能指向共享存储，任何清理和删除都不能波及链接指向的内容（上游 5b0ce0008 / #2513） */
class SymlinkDeletionTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val root = "test-workspace"
    private lateinit var sdcard: File
    private lateinit var photo: File
    private lateinit var manager: WorkspaceManager

    @Before
    fun setUp() {
        sdcard = tempFolder.newFolder("sdcard")
        photo = File(sdcard, "tmp/DCIM/a.jpg").apply {
            parentFile!!.mkdirs()
            writeText("photo")
        }
        manager = WorkspaceManager(baseDir = tempFolder.newFolder("workspaces")).also { it.ensureWorkspace(root) }
    }

    @Test
    fun deletingTempDirsDoesNotFollowLinksInside() {
        val linux = manager.linuxDir(root)
        val tempDirs = listOf(manager.tempDir(root), File(linux, "tmp"), File(linux, "var/tmp"))
        tempDirs.forEach { dir ->
            File(dir, "nested").mkdirs()
            File(dir, "nested/file").writeText("temp")
            link(File(dir, "sdcard"), sdcard)
            link(File(dir, "nested/photo"), photo)
            link(File(dir, "dangling"), File("/does/not/exist"))
        }

        tempDirs.forEach { assertTrue("$it should be deleted", it.deleteRecursivelyNoFollow()) }

        assertPhotoIntact()
        tempDirs.forEach {
            assertFalse("$it should be removed", Files.exists(it.toPath(), LinkOption.NOFOLLOW_LINKS))
        }
    }

    @Test
    fun startupTempDirsSkipsLinksToExternalOrOtherDirs() {
        val linux = manager.linuxDir(root)
        link(File(linux, "tmp"), sdcard)
        link(File(linux, "var"), sdcard)

        val candidates = manager.startupTempDirs()

        assertEquals(listOf(manager.tempDir(root)), candidates)
        assertPhotoIntact()
        assertTrue(Files.isSymbolicLink(File(linux, "tmp").toPath()))
        assertTrue(Files.isSymbolicLink(File(linux, "var").toPath()))
    }

    @Test
    fun deleteWorkspaceDoesNotFollowLinks() {
        link(File(manager.filesDir(root), "phone"), sdcard)
        link(File(manager.linuxDir(root), "sdcard"), sdcard)

        assertTrue(manager.deleteWorkspace(root))

        assertPhotoIntact()
        assertFalse(manager.workspaceDir(root).exists())
    }

    @Test
    fun deleteAndOverwriteDirectoryDoNotFollowNestedLinks() {
        val files = manager.filesDir(root)
        listOf("deleted", "overwritten").forEach { name ->
            File(files, name).mkdirs()
            link(File(files, "$name/phone"), sdcard)
        }
        File(files, "source").writeText("new")

        assertTrue(manager.deleteFile(root, "deleted", recursive = true))
        manager.moveFile(root, "source", "overwritten", overwrite = true)

        assertPhotoIntact()
        assertFalse(File(files, "deleted").exists())
        assertEquals("new", File(files, "overwritten").readText())
    }

    @Test
    fun deletingLinkRemovesOnlyTheLink() {
        val link = File(tempFolder.root, "link")
        link(link, sdcard)

        assertTrue(link.deleteRecursivelyNoFollow())

        assertPhotoIntact()
        assertFalse(Files.exists(link.toPath(), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun deletingDanglingSymlinkRemovesIt() {
        val dir = tempFolder.newFolder("contains-dangling")
        val dangling = File(dir, "dangling")
        link(dangling, File("/does/not/exist"))
        assertTrue(dangling.deleteRecursivelyNoFollow())
        assertFalse(Files.exists(dangling.toPath(), LinkOption.NOFOLLOW_LINKS))

        link(File(dir, "nested/dangling"), File("/does/not/exist"))
        assertTrue(dir.deleteRecursivelyNoFollow())
        assertFalse(Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun deletingMissingPathSucceeds() {
        assertTrue(File(tempFolder.root, "missing").deleteRecursivelyNoFollow())
    }

    private fun link(link: File, target: File) {
        link.parentFile?.mkdirs()
        Files.createSymbolicLink(link.toPath(), target.toPath())
    }

    private fun assertPhotoIntact() {
        assertTrue("linked content must survive", photo.isFile)
        assertEquals("photo", photo.readText())
    }
}
