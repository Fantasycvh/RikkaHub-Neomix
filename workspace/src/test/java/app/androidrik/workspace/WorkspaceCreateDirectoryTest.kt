package app.androidrik.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceCreateDirectoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fs = WorkspaceFileSystem()

    @Test
    fun `createDirectory creates nested directory under existing parent`() {
        val root = tempFolder.newFolder("ws")
        val first = fs.createDirectory(root, "notes")
        assertTrue(first.isDirectory)
        assertEquals("notes", first.path)
        assertEquals("notes", first.name)
        assertTrue(File(root, "notes").isDirectory)

        val second = fs.createDirectory(root, "notes/2026")
        assertTrue(second.isDirectory)
        assertEquals("notes/2026", second.path)
        assertEquals("2026", second.name)
        assertTrue(File(root, "notes/2026").isDirectory)
    }

    @Test(expected = WorkspacePathExistsException::class)
    fun `createDirectory throws when directory already exists`() {
        val root = tempFolder.newFolder("ws-exists-dir")
        fs.createDirectory(root, "docs")
        fs.createDirectory(root, "docs")
    }

    @Test(expected = WorkspacePathExistsException::class)
    fun `createDirectory throws when file with same name already exists`() {
        val root = tempFolder.newFolder("ws-exists-file")
        File(root, "docs").writeText("hello")
        fs.createDirectory(root, "docs")
    }

    @Test
    fun `createDirectory rejects invalid names and traversal`() {
        val root = tempFolder.newFolder("ws-invalid")
        val invalidPaths = listOf("", ".", "..", "../escape", "/abs", "a\\b", ".l2s.hidden", "a//b")
        invalidPaths.forEach { bad ->
            val failed = runCatching { fs.createDirectory(root, bad) }.isFailure
            assertTrue("Expected failure for invalid path '$bad'", failed)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `createDirectory rejects missing parent directory`() {
        val root = tempFolder.newFolder("ws-missing-parent")
        fs.createDirectory(root, "missing/child")
    }
}
