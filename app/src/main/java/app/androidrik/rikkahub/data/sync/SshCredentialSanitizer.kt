package app.androidrik.rikkahub.data.sync

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import app.androidrik.rikkahub.data.model.SshJumpSettings
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.SecretCipher
import java.io.File

private const val TAG = "SshCredentialSanitizer"

data class SshCredentialSanitizeResult(
    val settings: SshWorkspaceSettings,
    val droppedTargetCredentials: Boolean,
    val droppedJumpCredentials: Boolean,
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
        val (targetSettings, droppedTarget) = sanitizeTarget(settings, canDecrypt)
        val originalJump = settings.jump
        val (jumpSettings, droppedJump) = if (originalJump != null) {
            sanitizeJump(originalJump, canDecrypt)
        } else {
            null to false
        }
        return SshCredentialSanitizeResult(
            settings = targetSettings.copy(jump = jumpSettings),
            droppedTargetCredentials = droppedTarget,
            droppedJumpCredentials = droppedJump,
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

    private fun canDecryptWithSecretCipher(ciphertext: String): Boolean =
        runCatching { SecretCipher.decrypt(ciphertext) }.isSuccess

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
