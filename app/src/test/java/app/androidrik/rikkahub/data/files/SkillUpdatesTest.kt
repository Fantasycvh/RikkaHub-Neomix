package app.androidrik.rikkahub.data.files

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkillUpdatesTest {
    @get:Rule val temp = TemporaryFolder()
    private val url = "https://github.com/owner/repo/tree/main/skills/demo"
    private fun md(name: String = "demo", body: String = "body") =
        "---\nname: $name\ndescription: example\n---\n$body".toByteArray()

    private inner class Store : SkillUpdateStore {
        var files: Map<String, ByteArray>? = null
        var failSave = false
        var failBackup = false
        override fun readForUpdate(name: String) = files?.mapValues { it.value.copyOf() }
        override fun commitUpdate(name: String, expected: Map<String, String>?, files: Map<String, ByteArray>, backup: Boolean): SkillCommitResult {
            val backupDir = File(temp.root, "backups")
            if (failBackup) backupDir.writeText("blocked")
            return commitSkillUpdate(name, this.files, expected, files, backup, backupDir) {
                if (!failSave) this.files = it
                !failSave
            }
        }
    }

    private class GitHub(var files: Map<String, ByteArray>) : SkillGitHubClient {
        var commit = "a".repeat(40)
        val versions = mutableMapOf<String, Map<String, ByteArray>>()
        var downloads = mutableListOf<Pair<String, String>>()
        var failPath: String? = null
        var corruptPath: String? = null
        var cancellation = false
        override fun snapshot(repo: SkillInstaller.GitHubRepoInfo): SkillRemoteSnapshot {
            if (cancellation) throw CancellationException("cancelled")
            versions[commit] = files
            return SkillRemoteSnapshot(commit, skillHashes(files))
        }
        override fun download(repo: SkillInstaller.GitHubRepoInfo, snapshot: SkillRemoteSnapshot, path: String): ByteArray {
            downloads += snapshot.commit to path
            if (path == failPath) throw IOException("network disconnected")
            if (path == corruptPath) return "corrupt".toByteArray()
            return versions.getValue(snapshot.commit).getValue(path)
        }
    }

    @Test fun `install records source and preserves binary bytes`() = runBlocking {
        val binary = byteArrayOf(0, -1, -128, 13, 10)
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md(), "image.png" to binary))
        assertEquals("demo", SkillUpdateService(store, github).install(url).getOrThrow())
        assertArrayEquals(binary, store.files!!["image.png"])
        val source = SkillSource.decode(store.files!![SKILL_SOURCE_FILE])!!
        assertEquals(url, source.url)
        assertEquals(github.commit, source.commit)
        assertEquals(skillHashes(github.files), source.hashes)
        assertEquals(2, github.downloads.size)
    }

    @Test fun `check is metadata only and ignores unrelated repository commits`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        github.downloads.clear()
        github.commit = "b".repeat(40)
        val plan = service.check("demo").getOrThrow()
        assertFalse(plan.changes.any)
        assertFalse(plan.localChanges.any)
        assertTrue(github.downloads.isEmpty())
    }

    @Test fun `update applies additions modifications and deletions from checked commit`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md(), "old.txt" to byteArrayOf(1)))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        github.commit = "b".repeat(40)
        github.files = mapOf("SKILL.md" to md(body = "new"), "new.bin" to byteArrayOf(-1, 2))
        val plan = service.check("demo").getOrThrow()
        assertEquals(SkillChanges(1, 1, 1), plan.changes)
        github.commit = "c".repeat(40)
        github.files = mapOf("SKILL.md" to md(body = "too new"))
        github.downloads.clear()
        service.update(plan).getOrThrow()
        assertFalse("old.txt" in store.files!!)
        assertArrayEquals(md(body = "new"), store.files!!["SKILL.md"])
        assertArrayEquals(byteArrayOf(-1, 2), store.files!!["new.bin"])
        assertTrue(github.downloads.all { it.first == "b".repeat(40) })
    }

    @Test fun `local changes require consent and backup contains exact old content and receipt`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md(), "deleted.txt" to byteArrayOf(1)))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        store.files = store.files!! - "deleted.txt" + mapOf("SKILL.md" to md(body = "local"), "local.bin" to byteArrayOf(-1))
        val old = store.files!!
        github.files = mapOf("SKILL.md" to md(body = "remote"))
        github.commit = "b".repeat(40)
        val plan = service.check("demo").getOrThrow()
        assertEquals(SkillChanges(1, 1, 1), plan.localChanges)
        assertTrue(service.update(plan).isFailure)
        assertArrayEquals(md(body = "local"), store.files!!["SKILL.md"])
        val result = service.update(plan, true).getOrThrow()
        ZipFile(result.backupPath!!).use { zip ->
            assertEquals(old.size, zip.size())
            old.forEach { (path, bytes) -> assertArrayEquals(bytes, zip.getInputStream(zip.getEntry("demo/$path")).readBytes()) }
        }
        assertFalse("local.bin" in store.files!!)
    }

    @Test fun `editing after check rejects stale overwrite even with consent`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        val plan = service.check("demo").getOrThrow()
        store.files = store.files!! + ("SKILL.md" to md(body = "typed later"))
        assertTrue(service.update(plan, true).isFailure)
        assertArrayEquals(md(body = "typed later"), store.files!!["SKILL.md"])
    }

    @Test fun `download failure or corrupted bytes leaves all old files and receipt intact`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        val oldReceipt = store.files!![SKILL_SOURCE_FILE]
        github.commit = "b".repeat(40)
        github.files = mapOf("SKILL.md" to md(body = "remote"), "attachment" to byteArrayOf(4))
        val plan = service.check("demo").getOrThrow()
        github.failPath = "attachment"
        assertTrue(service.update(plan).isFailure)
        github.failPath = null
        github.corruptPath = "attachment"
        assertTrue(service.update(plan).isFailure)
        assertArrayEquals(md(), store.files!!["SKILL.md"])
        assertArrayEquals(oldReceipt, store.files!![SKILL_SOURCE_FILE])
    }

    @Test fun `renamed remote skill cannot replace existing identity`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        github.files = mapOf("SKILL.md" to md(name = "renamed"))
        github.commit = "b".repeat(40)
        assertTrue(service.update(service.check("demo").getOrThrow()).isFailure)
        assertArrayEquals(md(), store.files!!["SKILL.md"])
    }

    @Test fun `attaching legacy source preserves files and identifies differences`() = runBlocking {
        val store = Store().apply { files = mapOf("SKILL.md" to md(body = "legacy"), "my.bin" to byteArrayOf(3)) }
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        assertTrue(service.check("demo").isFailure)
        service.attach("demo", url).getOrThrow()
        assertArrayEquals(md(body = "legacy"), store.files!!["SKILL.md"])
        assertTrue("my.bin" in store.files!!)
        assertTrue(service.check("demo").getOrThrow().localChanges.any)
    }

    @Test fun `source attachment validates identity without replacing existing receipt`() = runBlocking {
        val store = Store().apply { files = mapOf("SKILL.md" to md()) }
        val github = GitHub(mapOf("SKILL.md" to md(name = "other")))
        assertTrue(SkillUpdateService(store, github).attach("demo", url).isFailure)
        assertFalse(SKILL_SOURCE_FILE in store.files!!)
    }

    @Test fun `backup failure prevents replacement`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        store.files = store.files!! + ("SKILL.md" to md(body = "local"))
        val plan = service.check("demo").getOrThrow()
        store.failBackup = true
        assertTrue(service.update(plan, true).isFailure)
        assertArrayEquals(md(body = "local"), store.files!!["SKILL.md"])
    }

    @Test fun `save failure retains old source and content`() = runBlocking {
        val store = Store()
        val github = GitHub(mapOf("SKILL.md" to md()))
        val service = SkillUpdateService(store, github)
        service.install(url).getOrThrow()
        val receipt = store.files!![SKILL_SOURCE_FILE]
        github.files = mapOf("SKILL.md" to md(body = "new"))
        store.failSave = true
        assertTrue(service.update(service.check("demo").getOrThrow()).isFailure)
        assertArrayEquals(md(), store.files!!["SKILL.md"])
        assertArrayEquals(receipt, store.files!![SKILL_SOURCE_FILE])
    }

    @Test fun `reinstall cannot silently overwrite an existing local skill`() = runBlocking {
        val store = Store().apply { files = mapOf("SKILL.md" to md(body = "precious")) }
        val github = GitHub(mapOf("SKILL.md" to md()))
        assertTrue(SkillUpdateService(store, github).install(url).isFailure)
        assertArrayEquals(md(body = "precious"), store.files!!["SKILL.md"])
    }

    @Test fun `cancellation propagates instead of becoming update failure`() = runBlocking {
        val store = Store().apply { files = mapOf("SKILL.md" to md()) }
        val github = GitHub(mapOf("SKILL.md" to md())).apply { cancellation = true }
        try {
            SkillUpdateService(store, github).install(url)
            fail("expected cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun `bounded downloads accept exact limit and reject overflow without truncation`() {
        assertArrayEquals(byteArrayOf(1, 2), readSkillDownload(ByteArrayInputStream(byteArrayOf(1, 2)), 2))
        assertThrows(IllegalArgumentException::class.java) {
            readSkillDownload(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2)
        }
    }

    @Test fun `fingerprints match git blob object format`() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", skillBlobHash(byteArrayOf()))
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", skillBlobHash("hello\n".toByteArray()))
    }

    @Test fun `receipt survives serialization and invalid receipt remains local only`() {
        val repo = SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/feature%2Fskills/%E6%8A%80%E8%83%BD/a%2Bb")!!
        val source = SkillSource(repo, "a".repeat(40), mapOf("SKILL.md" to "hash"))
        assertEquals(source, SkillSource.decode(source.encode()))
        assertEquals(repo, SkillInstaller.parseGitHubUrl(source.url))
        assertNull(SkillSource.decode("garbage".toByteArray()))
        assertNull(SkillSource.decode(null))
        assertNull(SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/main/%2e%2e/secrets"))
        assertNull(SkillInstaller.parseGitHubUrl("https://github.com/o/r/tree/main/a%2Fb"))
    }
}
