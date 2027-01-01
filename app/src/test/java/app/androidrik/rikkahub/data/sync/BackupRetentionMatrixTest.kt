package app.androidrik.rikkahub.data.sync

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.draft.CHAT_DRAFTS_FILE_NAME
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.sync.repo.captureSnapshotSettings
import app.androidrik.rikkahub.data.sync.repo.collectSnapshotFiles
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid

/** commit-refactor-audit-2027-01-01 §3 第二批 A：快照、覆盖与合并共享样本，不强求各路径相同策略。 */
class BackupRetentionMatrixTest {
    @get:Rule val temp = TemporaryFolder()

    private val sharedId = Uuid.parse("11111111-1111-1111-1111-111111111111")
    private val otherId = Uuid.parse("22222222-2222-2222-2222-222222222222")

    @Test fun bothSnapshotsKeepPortableSettingsAndRestoreLocalDeviceStateEvenFromOldPayloads() {
        val source = Settings(
            launchCount = 80,
            totalLaunchCount = 90,
            assistants = listOf(Assistant(id = sharedId, name = "remote"), Assistant(id = otherId, name = "new")),
        )
        val local = Settings(launchCount = 5, assistants = listOf(Assistant(id = sharedId, name = "local")))
        val current = JsonInstant.encodeToJsonElement(local).jsonObject
        val archive = encodeBackupSettings(JsonInstant, source, source.backupScope)
        val incremental = captureSnapshotSettings(temp.newFolder(), JsonInstant, source).file.readText()
        for (payload in listOf(archive, incremental)) {
            val packed = JsonInstant.parseToJsonElement(payload).jsonObject
            assertFalse("launchCount" in packed)
            assertEquals(JsonPrimitive(90), packed["totalLaunchCount"])
            val legacy = JsonObject(packed + ("launchCount" to JsonPrimitive(80)))
            for (incoming in listOf(packed, legacy)) {
                val restored = BackupPortability.preserveDeviceState(incoming, current)
                val overwrite = JsonInstant.decodeFromString<Settings>(restored.toString())
                val merge = BackupContentFilter.mergeSettingsById(overwrite, local)
                assertEquals(listOf("remote", "new"), overwrite.assistants.map { it.name })
                assertEquals(listOf("local", "new"), merge.assistants.map { it.name })
                for (result in listOf(overwrite, merge)) {
                    assertEquals(5, result.launchCount)
                    assertEquals(90, result.totalLaunchCount)
                }
            }
        }
    }

    @Test fun archiveIncludesVirtualDraftsButIncrementalCollectorOnlyPicksWorkspaceFiles() {
        val files = temp.newFolder()
        val roots = temp.newFolder()
        val isolated = "isolated-$otherId"
        for (root in listOf("main", isolated)) {
            val file = roots.resolve("$root/files/note.txt")
            file.parentFile.mkdirs()
            file.writeText(root)
        }
        val payload = DraftBackup.encode(mapOf(sharedId.toString() to "remote")).toByteArray()
        DraftBackup.importBytes(files, payload, RestoreMode.OVERWRITE)
        val draft = DraftBackup.encode(DraftBackup.exportTexts(files)).toByteArray()
        val items = listOf(BackupItem.FILES, BackupItem.WORKSPACE_FILES)
        val captured = collectSnapshotFiles(files, roots, items)
        val expected = "workspace_files/main/note.txt"
        assertEquals(listOf(expected), captured.map { it.path })
        val archive = temp.newFile()
        ZipOutputStream(archive.outputStream()).use { zip ->
            assertEquals(1, WorkspaceBackupHelper.addWorkspaceFilesToZip(zip, roots, listOf("main", isolated)))
        }
        ZipFile(archive).use { zip ->
            val entry = zip.entries().asSequence().single()
            assertEquals(expected, entry.name)
            val content = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            assertEquals(captured.single().file.readText(), content)
        }
        for (mode in RestoreMode.entries) {
            val dest = temp.newFolder()
            dest.resolve(CHAT_DRAFTS_FILE_NAME).writeText(
                """{"version":1,"drafts":{"$sharedId":{"text":"old"},"$otherId":{"text":"local"}}}""",
            )
            DraftBackup.importBytes(dest, draft, mode)
            val texts = DraftBackup.exportTexts(dest)
            assertEquals("remote", texts[sharedId.toString()])
            assertEquals(if (mode == RestoreMode.MERGE) "local" else null, texts[otherId.toString()])
        }
    }

    @Test fun legacyManifestMayOmitDigestButModernManifestRequiresMatchingSettings() {
        val section = BackupManifestSection.SETTINGS
        val digest = sha256Hex("{}".toByteArray())
        val manifest = BackupManifest(
            createdAt = "20270101_120000",
            items = emptyList(),
            sections = mapOf(section to BackupSectionStats(1, 2)),
        )
        fun verify(input: BackupManifest) = verifyBackupManifest(
            input, digest, 2L, null, 0L, false, mapOf(section to 1), sectionBytes = mapOf(section to 2L),
        )
        verify(manifest.copy(formatVersion = 2))
        assertThrows(IllegalArgumentException::class.java) { verify(manifest) }
        val current = manifest.copy(settingsSha256 = digest, settingsBytes = 2L)
        verify(current)
        assertThrows(Exception::class.java) { verify(current.copy(settingsSha256 = "a".repeat(64))) }
    }
}
