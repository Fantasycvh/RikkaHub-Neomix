package app.androidrik.workspace

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RootfsBindTargetsTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun preparesNestedTargetsBeforeProotAndCanBeRepeated() {
        val root = temp.newFolder()
        repeat(2) { prepareRootfsBindTargets(root, listOf("/workspace", "/mnt/custom")) }
        assertTrue(File(root, "workspace").isDirectory)
        assertTrue(File(root, "mnt/custom").canRead())
        assertTrue(File(root, "mnt/custom").canExecute())
        assertFalse(File(root, "mnt/custom").listFiles().orEmpty().isNotEmpty())
    }
    @Test fun guestSymlinkCannotCreateOrChmodAnExternalTarget() {
        val root = temp.newFolder(); val outside = temp.newFolder()
        val stamp = outside.lastModified()
        try { Files.createSymbolicLink(File(root, "mnt").toPath(), outside.toPath()) }
        catch (error: Exception) { assumeNoException(error) }
        prepareRootfsBindTargets(root, listOf("/mnt/child"))
        assertFalse(File(outside, "child").exists())
        assertEquals(stamp, outside.lastModified())
    }
}
