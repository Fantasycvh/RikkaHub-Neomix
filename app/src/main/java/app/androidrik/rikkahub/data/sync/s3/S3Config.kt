package app.androidrik.rikkahub.data.sync.s3

import kotlinx.serialization.Serializable

@Serializable
data class S3Config(
    val endpoint: String = "",
    val accessKeyId: String = "",
    val secretAccessKey: String = "",
    val bucket: String = "",
    val region: String = "auto",
    val pathStyle: Boolean = true,
    // 备份文件所在的目录（key 前缀），只用于备份；多台设备共用一个 bucket 时各填一个。
    // 默认保留本仓既有前缀，升级后旧备份仍可见。
    val path: String = "rikkahub_plus_backups",
) {
    val host: String
        get() = endpoint
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')

    val isHttps: Boolean
        get() = endpoint.startsWith("https://")

    /**
     * endpoint 没写协议时补上 https://，给不需要兼容旧行为的配置用。
     *
     * 显式写了 http:// 的保持原样（兼容备份等旧配置）；[RemoteFileStore] 的素材上传另行严格要求 HTTPS，
     * 显式 http 的配置会被它判为不可用。
     */
    fun withHttpsByDefault(): S3Config =
        if (endpoint.isBlank() || "://" in endpoint) this else copy(endpoint = "https://$endpoint")

    /** 备份文件的 key 前缀，path 为空时放在 bucket 根下。 */
    fun backupPrefix(): String = path.trim().trim('/').let { if (it.isEmpty()) "" else "$it/" }

    /** 仅管理当前目录的直属备份，避免根目录误纳入 backup_x/ 下其它设备的文件。 */
    internal fun containsBackup(key: String): Boolean {
        val prefix = backupPrefix()
        return key.startsWith(prefix + "backup_") && key.endsWith(".zip") && '/' !in key.drop(prefix.length)
    }

    fun bucketUrl(): String {
        return if (pathStyle) {
            "${endpoint.trimEnd('/')}/$bucket"
        } else {
            val scheme = if (isHttps) "https://" else "http://"
            "$scheme$bucket.$host"
        }
    }

}
