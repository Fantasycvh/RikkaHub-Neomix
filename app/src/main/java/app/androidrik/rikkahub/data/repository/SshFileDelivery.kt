package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import java.security.MessageDigest

/** Persist only metadata. Credentials can rotate without invalidating cards from the same endpoint. */
internal data class SshFileDelivery(
    val workspaceId: String,
    val path: String,
    val source: String,
    val sizeBytes: Long,
    val updatedAt: Long,
) {
    val name: String get() = path.substringAfterLast('/')
}

internal fun WorkspaceEntity.sshDeliverySource(): String {
    require(isSsh())
    val settings = requireNotNull(sshSettings())
    val identity = with(settings) {
        listOf(id, host, port, username, remoteDir, hostKey?.key, jump?.host, jump?.port, jump?.username, jump?.hostKey?.key)
            .joinToString("\u0000")
    }
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).toHexString()
}
