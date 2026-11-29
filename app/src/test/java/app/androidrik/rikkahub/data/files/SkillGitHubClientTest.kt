package app.androidrik.rikkahub.data.files

import org.junit.Assert.*
import org.junit.Test

class SkillGitHubClientTest {
    @Test fun `raw connection failure falls back to exact blob and preserves binary bytes`() {
        val bytes = byteArrayOf(0, -1, -128, 13, 10)
        val hash = skillBlobHash(bytes)
        val urls = mutableListOf<String>()
        val client = HttpSkillGitHubClient { url ->
            urls += url
            if (url.startsWith("https://raw.githubusercontent.com/")) throw java.io.IOException("Connection reset")
            """{"encoding":"base64","content":"${java.util.Base64.getEncoder().encodeToString(bytes)}"}""".toByteArray()
        }
        val repo = SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/main/skills")!!
        assertArrayEquals(bytes, client.download(repo, SkillRemoteSnapshot("a".repeat(40), mapOf("image.bin" to hash)), "image.bin"))
        assertEquals("https://api.github.com/repos/o/r/git/blobs/$hash", urls.last())
    }

    @Test fun `all directory requests and binary downloads use pinned commit and encoded paths`() {
        val commit = "a".repeat(40)
        val urls = mutableListOf<String>()
        val client = HttpSkillGitHubClient { url ->
            urls += url
            when {
                "/commits/" in url -> """{"sha":"$commit"}""".toByteArray()
                "/contents/skills?" in url -> """[
                    {"type":"file","path":"skills/SKILL.md","sha":"mdhash","size":10},
                    {"type":"dir","path":"skills/资源 +"}
                ]""".toByteArray()
                "/contents/skills/" in url -> """[
                    {"type":"file","path":"skills/资源 +/a.png","sha":"imagehash","size":2}
                ]""".toByteArray()
                else -> byteArrayOf(0, -1)
            }
        }
        val repo = SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/feature%2Fskills/skills")!!
        val snapshot = client.snapshot(repo)
        assertEquals(mapOf("SKILL.md" to "mdhash", "资源 +/a.png" to "imagehash"), snapshot.hashes)
        assertTrue(urls.first().endsWith("/commits/feature%2Fskills"))
        assertTrue(urls.drop(1).all { it.endsWith("?ref=$commit") })
        assertTrue(urls.last().contains("%E8%B5%84%E6%BA%90%20%2B"))
        assertArrayEquals(byteArrayOf(0, -1), client.download(repo, snapshot, "资源 +/a.png"))
        assertEquals("https://raw.githubusercontent.com/o/r/$commit/skills/%E8%B5%84%E6%BA%90%20%2B/a.png", urls.last())
    }

    @Test fun `oversized files reserved metadata and escaped paths are rejected before downloading`() {
        val repo = SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/main/skills")!!
        listOf(
            """{"type":"file","path":"skills/large.bin","sha":"hash","size":16777217}""",
            """{"type":"file","path":"skills/.rikka-source.json","sha":"hash","size":1}""",
            """{"type":"file","path":"skills/../escape","sha":"hash","size":1}""",
            """{"type":"file","path":"other/SKILL.md","sha":"hash","size":1}""",
            """{"type":"symlink","path":"skills/link","sha":"hash","size":1}""",
        ).forEach { entry ->
            val client = HttpSkillGitHubClient { url ->
                (if ("/commits/" in url) """{"sha":"${"a".repeat(40)}"}""" else "[$entry]").toByteArray()
            }
            assertTrue(runCatching { client.snapshot(repo) }.isFailure)
        }
    }

    @Test fun `missing skill file is an explicit failure`() {
        val repo = SkillInstaller.parseGitHubUrl("https://github.com/o/r")!!
        val client = HttpSkillGitHubClient { url ->
            (if ("/commits/" in url) """{"sha":"${"a".repeat(40)}"}""" else "[]").toByteArray()
        }
        assertTrue(runCatching { client.snapshot(repo) }.exceptionOrNull()!!.message!!.contains("SKILL.md"))
    }
}
