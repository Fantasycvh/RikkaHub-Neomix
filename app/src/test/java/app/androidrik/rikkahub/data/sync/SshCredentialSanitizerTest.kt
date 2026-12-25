package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.model.SshJumpSettings
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.data.repository.normalizeNewFolderName
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshHostKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshCredentialSanitizerTest {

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
}
