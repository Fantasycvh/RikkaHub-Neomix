package app.androidrik.rikkahub.data.sync

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveRestoreTransactionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = tmp.root
    private val live get() = root.resolve("live.db")
    private val attachment get() = root.resolve("upload/old")
    private val added get() = root.resolve("upload/new")

    private fun stage(dir: File, tag: String, digest: String? = null) {
        val source = tmp.newFile().apply { writeText("SQLite format 3\u0000" + tag.padEnd(100)) }
        PendingRestoreStore.stage(dir, source, null, null, digest)
    }

    private fun prepare(replace: Boolean = false, digest: String? = null): ArchiveRestoreTransaction {
        live.writeText("live")
        attachment.parentFile!!.mkdirs()
        attachment.writeText("original")
        val tx = ArchiveRestoreTransaction.begin(root, replace)
        stage(tx.directory, "stage", digest)
        tx.incoming.resolve("upload").mkdirs()
        tx.incoming.resolve("upload/old").writeText("replacement")
        tx.incoming.resolve("upload/new").writeText("new")
        return tx
    }

    private fun assertOldState() {
        assertFalse(PendingRestoreStore.applyIfPending(root, live) {})
        assertEquals("live", live.readText())
        assertEquals("original", attachment.readText())
        assertFalse(added.exists())
    }

    @Test fun failedEditDoesNotArmNextBoot() = runBlocking {
        val tx = prepare()
        try {
            tx.commit {
                assertFalse(PendingRestoreStore.hasPending(root))
                assertEquals("replacement", attachment.readText())
                throw IOException("write failed")
            }
            fail("expected failed write")
        } catch (_: IOException) {
            tx.abort()
        }
        assertOldState()
    }

    @Test fun interruptedEditRollsBackOnBootUnlessReceiptMatches() = runBlocking {
        val tx = prepare()
        runCatching { tx.commit { throw IOException("process killed before edit") } }
        repeat(2) { ArchiveRestoreTransaction.recover(root) { "unrelated" } }
        assertOldState()
        val next = prepare()
        var receipt: String? = null
        runCatching {
            next.commit { receipt = it; throw IOException("process killed after edit") }
        }
        repeat(2) { ArchiveRestoreTransaction.recover(root) { receipt } }
        assertEquals("replacement", attachment.readText())
        assertTrue(added.isFile)
        assertTrue(PendingRestoreStore.applyIfPending(root, live) {})
        assertTrue(live.readText().contains("stage"))
        assertFalse(PendingRestoreStore.applyIfPending(root, live) {})
    }

    @Test fun failureDuringFileInstallDoesNotWriteSettings() = runBlocking {
        val tx = prepare()
        tx.incoming.resolve("blocked/file").apply { parentFile!!.mkdirs(); writeText("input") }
        root.resolve("blocked").writeText("not a directory")
        var edited = false
        val failure = runCatching { tx.commit { edited = true } }.exceptionOrNull()
        assertNotNull(failure)
        tx.abort()
        assertFalse(edited)
        assertOldState()
    }

    @Test fun failedRecoveryLeavesOlderPendingAlone() = runBlocking {
        stage(root, "previous")
        val tx = prepare(replace = true)
        runCatching { tx.commit { throw IOException("failed") } }
        tx.abort()
        assertTrue(PendingRestoreStore.applyIfPending(root, live) {})
        assertTrue(live.readText().contains("previous"))
    }

    @Test fun safeModeCannotReplaceADifferentPendingOfTheSameSize() = runBlocking {
        stage(root, "earlier")
        val tx = prepare(replace = true)
        PendingRestoreStore.clearPending(root)
        stage(root, "newer")
        var wrote = false
        val result = runCatching { tx.commit { wrote = true } }
        assertTrue(result.isFailure)
        tx.abort()
        assertFalse(wrote)
        assertTrue(PendingRestoreStore.applyIfPending(root, live) {})
        assertTrue(live.readText().contains("newer"))
    }

    @Test fun mergeFingerprintSurvivesPublication() = runBlocking {
        val tx = prepare(digest = "original")
        assertNull(tx.commit(null))
        assertThrows(PendingRestoreStore.PendingRestoreExpiredException::class.java) {
            PendingRestoreStore.applyIfPending(root, live, {}, { "changed" })
        }
        assertEquals("live", live.readText())
        assertFalse(PendingRestoreStore.hasPending(root))
    }
}
