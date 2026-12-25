package app.androidrik.rikkahub.data.sync

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Log
import app.androidrik.rikkahub.data.model.SshJumpSettings
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.SecretCipher
import java.io.File
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.CancellationException

private const val TAG = "SshCredentialSanitizer"

data class SshCredentialSanitizeResult(
    val settings: SshWorkspaceSettings,
    val droppedTargetCredentials: Boolean,
    val droppedJumpCredentials: Boolean,
    val verificationPending: Boolean = false,
) {
    val changed: Boolean get() = droppedTargetCredentials || droppedJumpCredentials
}

/**
 * Strips SSH credential ciphertexts that can no longer be decrypted with the current device's
 * Android Keystore key (for example after restoring a backup on another device).
 */
object SshCredentialSanitizer {

    fun dropUnreadable(
        settings: SshWorkspaceSettings,
        canDecrypt: (String) -> Boolean = ::canDecryptWithSecretCipher,
    ): SshCredentialSanitizeResult {
        // 只有明确的密钥失效或认证失败才允许移除密文。服务忙、设备锁定及未知格式均留待重试。
        var pending = false
        fun keep(ciphertext: String): Boolean = try {
            canDecrypt(ciphertext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: AEADBadTagException) {
            false
        } catch (_: KeyPermanentlyInvalidatedException) {
            false
        } catch (_: Exception) {
            pending = true
            true
        }
        val (targetSettings, droppedTarget) = sanitizeTarget(settings, ::keep)
        val originalJump = settings.jump
        val (jumpSettings, droppedJump) = if (originalJump != null) {
            sanitizeJump(originalJump, ::keep)
        } else {
            null to false
        }
        return SshCredentialSanitizeResult(
            settings = targetSettings.copy(jump = jumpSettings),
            droppedTargetCredentials = droppedTarget,
            droppedJumpCredentials = droppedJump,
            verificationPending = pending,
        )
    }

    fun sanitizeDatabaseFile(
        snapshot: File,
        canDecrypt: (String) -> Boolean = ::canDecryptWithSecretCipher,
    ): Int {
        SQLiteDatabase.openDatabase(snapshot.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            if (!db.hasTable("workspaces") || !db.hasColumn("workspaces", "ssh_config")) {
                return 0
            }
            val updates = mutableListOf<Pair<String, String>>()
            db.rawQuery(
                "SELECT id, ssh_config FROM workspaces WHERE ssh_config IS NOT NULL AND ssh_config != ''",
                null,
            ).use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow("id")
                val cfgIdx = cursor.getColumnIndexOrThrow("ssh_config")
                while (cursor.moveToNext()) {
                    val id = cursor.getString(idIdx)
                    val raw = cursor.getString(cfgIdx) ?: continue
                    val parsed = runCatching {
                        JsonInstant.decodeFromString<SshWorkspaceSettings>(raw)
                    }.getOrNull() ?: continue
                    val result = dropUnreadable(parsed, canDecrypt)
                    if (result.changed) {
                        updates += id to JsonInstant.encodeToString(result.settings)
                    }
                }
            }
            if (updates.isEmpty()) return 0
            db.beginTransaction()
            try {
                updates.forEach { (id, encoded) ->
                    val values = ContentValues().apply { put("ssh_config", encoded) }
                    db.update("workspaces", values, "id = ?", arrayOf(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            Log.i(TAG, "sanitizeDatabaseFile: cleared unreadable SSH credentials for ${updates.size} workspace(s)")
            return updates.size
        }
    }

    private fun sanitizeTarget(
        settings: SshWorkspaceSettings,
        canDecrypt: (String) -> Boolean,
    ): Pair<SshWorkspaceSettings, Boolean> {
        var dropped = false
        val password = settings.encryptedPassword?.let { cipher ->
            if (canDecrypt(cipher)) cipher else { dropped = true; null }
        }
        val originalPrivateKey = settings.encryptedPrivateKey
        var droppedPrivateKey = false
        val privateKey = originalPrivateKey?.let { cipher ->
            if (canDecrypt(cipher)) cipher else { dropped = true; droppedPrivateKey = true; null }
        }
        val passphrase = if (droppedPrivateKey) {
            null
        } else {
            settings.encryptedPassphrase?.let { cipher ->
                if (canDecrypt(cipher)) cipher else { dropped = true; null }
            }
        }
        return settings.copy(
            encryptedPassword = password,
            encryptedPrivateKey = privateKey,
            encryptedPassphrase = passphrase,
        ) to dropped
    }

    private fun sanitizeJump(
        jump: SshJumpSettings,
        canDecrypt: (String) -> Boolean,
    ): Pair<SshJumpSettings, Boolean> {
        var dropped = false
        val password = jump.encryptedPassword?.let { cipher ->
            if (canDecrypt(cipher)) cipher else { dropped = true; null }
        }
        val originalPrivateKey = jump.encryptedPrivateKey
        var droppedPrivateKey = false
        val privateKey = originalPrivateKey?.let { cipher ->
            if (canDecrypt(cipher)) cipher else { dropped = true; droppedPrivateKey = true; null }
        }
        val passphrase = if (droppedPrivateKey) {
            null
        } else {
            jump.encryptedPassphrase?.let { cipher ->
                if (canDecrypt(cipher)) cipher else { dropped = true; null }
            }
        }
        return jump.copy(
            encryptedPassword = password,
            encryptedPrivateKey = privateKey,
            encryptedPassphrase = passphrase,
        ) to dropped
    }

    private fun canDecryptWithSecretCipher(ciphertext: String): Boolean {
        SecretCipher.decrypt(ciphertext)
        return true
    }

    private fun SQLiteDatabase.hasTable(tableName: String): Boolean =
        rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE",
            arrayOf(tableName),
        ).use { it.moveToFirst() }

    private fun SQLiteDatabase.hasColumn(tableName: String, columnName: String): Boolean =
        rawQuery("PRAGMA table_info(`$tableName`)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx).equals(columnName, ignoreCase = true)) {
                    return@use true
                }
            }
            false
        }
}
