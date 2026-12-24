package app.androidrik.rikkahub.data.sync.s3

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class S3ConfigTest {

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
