package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.model.SshJumpSettings
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.data.repository.normalizeNewFolderName
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshHostKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SshCredentialSanitizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `temporary failure preserves ciphertext independently of a confirmed invalid jump secret`() {
        val settings = SshWorkspaceSettings(
            host = "server", username = "user", remoteDir = "/srv", encryptedPassword = "temporarily locked",
            jump = SshJumpSettings(host = "jump", username = "user", encryptedPassword = "invalid"),
        )
        val result = SshCredentialSanitizer.dropUnreadable(settings) {
            if (it == "invalid") throw javax.crypto.AEADBadTagException()
            throw java.security.KeyStoreException("try again")
        }
        assertTrue(result.verificationPending)
        assertFalse(result.droppedTargetCredentials)
        assertEquals(settings.encryptedPassword, result.settings.encryptedPassword)
        assertTrue(result.droppedJumpCredentials)
        assertNull(result.settings.jump?.encryptedPassword)
        assertEquals("invalid", settings.jump?.encryptedPassword)
    }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun `cancelled verification never clears secrets`() {
        val settings = SshWorkspaceSettings(host = "server", username = "user", remoteDir = "/srv", encryptedPassword = "cipher")
        SshCredentialSanitizer.dropUnreadable(settings) { throw kotlinx.coroutines.CancellationException() }
    }

    @Test
    fun `dropUnreadable clears only broken target and jump secrets and preserves endpoints`() {
        val hostKey = SshHostKey(type = "ssh-ed25519", key = "AAAA")
        val jumpHostKey = SshHostKey(type = "ssh-ed25519", key = "BBBB")
        val settings = SshWorkspaceSettings(
            host = "target.example.com",
            port = 2222,
            username = "alice",
            authType = SshAuthType.PRIVATE_KEY,
            remoteDir = "/srv/app",
            hostKey = hostKey,
            encryptedPassword = "bad-target-password",
            encryptedPrivateKey = "bad-target-key",
            encryptedPassphrase = "good-target-passphrase",
            jump = SshJumpSettings(
                host = "jump.example.com",
                port = 22,
                username = "bastion",
                authType = SshAuthType.PASSWORD,
                hostKey = jumpHostKey,
                encryptedPassword = "good-jump-password",
                encryptedPrivateKey = "bad-jump-key",
                encryptedPassphrase = "good-jump-passphrase",
            ),
        )

        val result = SshCredentialSanitizer.dropUnreadable(settings) { cipher ->
            cipher.startsWith("good-")
        }

        assertTrue(result.changed)
        assertTrue(result.droppedTargetCredentials)
        assertTrue(result.droppedJumpCredentials)

        // Target secrets cleared; passphrase dropped because its private key was dropped
        assertNull(result.settings.encryptedPassword)
        assertNull(result.settings.encryptedPrivateKey)
        assertNull(result.settings.encryptedPassphrase)
        assertEquals("target.example.com", result.settings.host)
        assertEquals(2222, result.settings.port)
        assertEquals("alice", result.settings.username)
        assertEquals("/srv/app", result.settings.remoteDir)
        assertEquals(hostKey, result.settings.hostKey)

        // Jump good password preserved; bad key and its passphrase cleared
        val jump = result.settings.jump!!
        assertEquals("good-jump-password", jump.encryptedPassword)
        assertNull(jump.encryptedPrivateKey)
        assertNull(jump.encryptedPassphrase)
        assertEquals("jump.example.com", jump.host)
        assertEquals(jumpHostKey, jump.hostKey)
    }

    @Test
    fun `dropUnreadable leaves valid credentials untouched`() {
        val settings = SshWorkspaceSettings(
            host = "host.example.com",
            username = "bob",
            remoteDir = "/home/bob",
            encryptedPassword = "good-password",
        )
        val result = SshCredentialSanitizer.dropUnreadable(settings) { true }
        assertFalse(result.changed)
        assertFalse(result.droppedTargetCredentials)
        assertFalse(result.droppedJumpCredentials)
        assertEquals(settings, result.settings)
    }

    @Test
    fun `dropUnreadable drops unreadable passphrase even when private key decrypts`() {
        val settings = SshWorkspaceSettings(
            host = "host.example.com",
            username = "bob",
            authType = SshAuthType.PRIVATE_KEY,
            remoteDir = "/home/bob",
            encryptedPrivateKey = "good-key",
            encryptedPassphrase = "bad-passphrase",
        )
        val result = SshCredentialSanitizer.dropUnreadable(settings) { it.startsWith("good-") }
        assertTrue(result.changed)
        assertTrue(result.droppedTargetCredentials)
        assertEquals("good-key", result.settings.encryptedPrivateKey)
        assertNull(result.settings.encryptedPassphrase)
    }

    @Test
    fun `normalizeNewFolderName validates folder names`() {
        assertEquals("reports", normalizeNewFolderName("  reports  "))
        val bad = listOf("", "   ", ".", "..", "a/b", "a\\b", ".l2s.meta", "bad\nname")
        bad.forEach { name ->
            assertTrue("Expected failure for '$name'", runCatching { normalizeNewFolderName(name) }.isFailure)
        }
    }

    @Test
    fun `consolidateStagedWalIntoMain pairs sidecars before checkpoint and cleans up map`() {
        val dir = tempFolder.newFolder("wal-merge")
        val main = File(dir, "restore_rikka_hub.db").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val wal = File(dir, "restore_rikka_hub-wal").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val shm = File(dir, "restore_rikka_hub-shm").apply { writeBytes(byteArrayOf(7, 8)) }
        val staged = linkedMapOf(
            "rikka_hub.db" to main,
            "rikka_hub-wal" to wal,
            "rikka_hub-shm" to shm,
        )

        var observedWalBytes: ByteArray? = null
        var observedShmBytes: ByteArray? = null
        val consolidated = consolidateStagedWalIntoMain(staged) { dbFile ->
            observedWalBytes = File(dbFile.parentFile, "${dbFile.name}-wal").readBytes()
            observedShmBytes = File(dbFile.parentFile, "${dbFile.name}-shm").readBytes()
        }

        assertTrue(consolidated)
        assertArrayEquals(byteArrayOf(4, 5, 6), observedWalBytes)
        assertArrayEquals(byteArrayOf(7, 8), observedShmBytes)
        assertFalse(File(dir, "restore_rikka_hub.db-wal").exists())
        assertFalse(File(dir, "restore_rikka_hub.db-shm").exists())
        assertFalse(wal.exists())
        assertFalse(shm.exists())
        assertEquals(setOf("rikka_hub.db"), staged.keys)
    }

    @Test
    fun `consolidateStagedWalIntoMain restores original sidecar paths if checkpoint fails`() {
        val dir = tempFolder.newFolder("wal-fail")
        val main = File(dir, "restore_rikka_hub.db").apply { writeBytes(byteArrayOf(1)) }
        val wal = File(dir, "restore_rikka_hub-wal").apply { writeBytes(byteArrayOf(2, 3)) }
        val shm = File(dir, "restore_rikka_hub-shm").apply { writeBytes(byteArrayOf(4)) }
        val staged = linkedMapOf(
            "rikka_hub.db" to main,
            "rikka_hub-wal" to wal,
            "rikka_hub-shm" to shm,
        )

        val failure = runCatching {
            consolidateStagedWalIntoMain(staged) {
                error("checkpoint failure")
            }
        }
        assertTrue(failure.isFailure)
        assertTrue(wal.exists())
        assertTrue(shm.exists())
        assertEquals(setOf("rikka_hub.db", "rikka_hub-wal", "rikka_hub-shm"), staged.keys)
    }

    @Test
    fun `consolidateStagedWalIntoMain returns false when no wal exists`() {
        val dir = tempFolder.newFolder("no-wal")
        val main = File(dir, "restore_rikka_hub.db").apply { writeBytes(byteArrayOf(1)) }
        val staged = linkedMapOf("rikka_hub.db" to main)

        var checkpointCalled = false
        assertFalse(consolidateStagedWalIntoMain(staged) { checkpointCalled = true })
        assertFalse(checkpointCalled)
        assertEquals(setOf("rikka_hub.db"), staged.keys)
    }
}
