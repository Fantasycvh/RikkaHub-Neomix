package app.androidrik.rikkahub.utils

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileShareStageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `stages exact bytes under batch directory with sanitized display name`() {
        val source = tempFolder.newFile("uuid-1234.md")
        val payload = "# Hello\n世界".toByteArray(Charsets.UTF_8)
        source.writeBytes(payload)
        val shareRoot = tempFolder.newFolder("share")

        val staged = stageFileForShare(
            source = source,
            displayName = "项目:讨论*2026-12-25_10-30-05.md",
            shareRootDir = shareRoot,
            batchId = "batch-1",
        )

        assertNotNull(staged)
        staged!!
        assertEquals("项目_讨论_2026-12-25_10-30-05.md", staged.name)
        assertEquals(File(shareRoot, "batch-1").canonicalFile, staged.parentFile?.canonicalFile)
        assertArrayEquals(payload, staged.readBytes())
    }

    @Test
    fun `deduplicates colliding display names within the same batch`() {
        val sourceA = tempFolder.newFile("a.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val sourceB = tempFolder.newFile("b.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val shareRoot = tempFolder.newFolder("share")

        val stagedA = stageFileForShare(sourceA, "chat.png", shareRoot, batchId = "batch-2")!!
        val stagedB = stageFileForShare(sourceB, "chat.png", shareRoot, batchId = "batch-2")!!

        assertEquals("chat.png", stagedA.name)
        assertEquals("chat (2).png", stagedB.name)
        assertArrayEquals(byteArrayOf(1, 2, 3), stagedA.readBytes())
        assertArrayEquals(byteArrayOf(4, 5, 6), stagedB.readBytes())
    }

    @Test
    fun `returns null for oversized or missing source files`() {
        val source = tempFolder.newFile("large.bin").apply { writeBytes(ByteArray(32)) }
        val missing = File(tempFolder.root, "does-not-exist.md")
        val shareRoot = tempFolder.newFolder("share")

        assertNull(
            stageFileForShare(
                source = source,
                displayName = "large.bin",
                shareRootDir = shareRoot,
                batchId = "batch-3",
                maxStageBytes = 16L,
            ),
        )
        assertNull(
            stageFileForShare(
                source = missing,
                displayName = "missing.md",
                shareRootDir = shareRoot,
                batchId = "batch-3",
            ),
        )
    }

    @Test
    fun `keeps path traversal display name strictly inside batch directory`() {
        val source = tempFolder.newFile("uuid-5678.txt").apply { writeText("ok") }
        val shareRoot = tempFolder.newFolder("share")

        val staged = stageFileForShare(
            source = source,
            displayName = "../../escape/name.txt",
            shareRootDir = shareRoot,
            batchId = "batch-4",
        )

        assertNotNull(staged)
        staged!!
        val batchDir = File(shareRoot, "batch-4").canonicalFile
        assertEquals(batchDir, staged.parentFile?.canonicalFile)
        assertEquals("name.txt", staged.name)
        assertTrue(staged.canonicalPath.startsWith(batchDir.path + File.separator))
    }
}
