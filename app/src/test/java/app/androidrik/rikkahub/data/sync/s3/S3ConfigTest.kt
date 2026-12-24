package app.androidrik.rikkahub.data.sync.s3

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class S3ConfigTest {

    @Test
    fun backupKeysStayInTheirOwnDirectory() {
        val root = S3Config(path = "")
        val sub = S3Config(path = "backup_phone")
        val key = "backup_phone/backup_1.zip"
        assertEquals(false, root.containsBackup(key))
        assertEquals(true, sub.containsBackup(key))
        assertEquals(false, sub.containsBackup("backup_1.zip"))
        assertEquals(true, root.containsBackup("backup_1.zip"))
    }

    @Test
    fun signedUrlEscapesPathDelimitersWithoutChangingTheObjectKey() {
        val config = S3Config(endpoint = "https://s3.example.org", bucket = "mybucket")
        val signed = AwsSignatureV4.sign(config, "GET", "/a #?%+/备份/backup_1.zip")
        assertEquals("https://s3.example.org/mybucket/a%20%23%3F%25%2B/%E5%A4%87%E4%BB%BD/backup_1.zip", signed.url)
    }

    @Test
    fun `default path keeps legacy prefix visible after upgrade`() {
        // 默认保留本仓既有前缀，旧备份不用迁移也能被列出
        assertEquals("rikkahub_plus_backups/", S3Config().backupPrefix())
    }

    @Test
    fun `backup prefix trims spaces and slashes`() {
        assertEquals("backups/", S3Config(path = "backups").backupPrefix())
        assertEquals("backups/", S3Config(path = " /backups/ ").backupPrefix())
        assertEquals("a/b/", S3Config(path = "/a/b/").backupPrefix())
    }

    @Test
    fun `blank path puts backups at bucket root`() {
        assertEquals("", S3Config(path = "").backupPrefix())
        assertEquals("", S3Config(path = "   ").backupPrefix())
        assertEquals("", S3Config(path = "///").backupPrefix())
    }

    @Test
    fun `old config without path deserializes with legacy default`() {
        val legacy = """{"endpoint":"https://s3.example.com","accessKeyId":"a","secretAccessKey":"b","bucket":"c","region":"auto","pathStyle":true}"""
        val config = Json.decodeFromString<S3Config>(legacy)
        assertEquals("rikkahub_plus_backups", config.path)
        assertEquals("rikkahub_plus_backups/", config.backupPrefix())
    }
}
