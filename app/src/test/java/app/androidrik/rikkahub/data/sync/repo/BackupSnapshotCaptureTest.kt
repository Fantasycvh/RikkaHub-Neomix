package app.androidrik.rikkahub.data.sync.repo

import app.androidrik.rikkahub.data.sync.BackupItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupSnapshotCaptureTest {
    @get:Rule val temp = TemporaryFolder()
    private fun put(path: String) = temp.root.resolve(path).also { requireNotNull(it.parentFile).mkdirs(); it.writeText("content") }

    @Test fun legacyCardStateRespectsScopeAndSkipsPendingWrites() {
        val id = "23400000-a123-4267-8910-0123456789ab"
        val legacy = put("files/$id.json").apply { writeText("""{"version":1,"cards":{},"vars":{"a":1}}""") }
        put("files/card_states/$id.json.tmp")
        val files = temp.root.resolve("files")
        val workspace = temp.root.resolve("workspaces")
        assertTrue(collectSnapshotFiles(files, workspace, emptyList()).isEmpty())
        assertTrue(legacy.isFile)
        val input = collectSnapshotFiles(files, workspace, listOf(BackupItem.FILES)).single()
        assertEquals("card_states/$id.json", input.path)
        assertTrue(input.file.isFile)
        assertFalse(legacy.exists())
    }

    @Test fun isolatedTaskCopiesAreExcludedFromIncrementalSnapshots() {
        put("workspaces/main/files/main.txt")
        put("workspaces/isolated-${java.util.UUID.randomUUID()}/files/unmerged.txt")
        val inputs = collectSnapshotFiles(temp.root.resolve("files"), temp.root.resolve("workspaces"), listOf(BackupItem.WORKSPACE_FILES))
        assertEquals(listOf("workspace_files/main/main.txt"), inputs.map { it.path })
    }

    @Test fun managedTempsSkippedButWorkspaceTempFilesPreserved() {
        put("files/upload/atomic-file.random.tmp")
        put("files/upload/real.txt")
        put("files/skills/.example.staging.123.tmp/SKILL.md")
        put("files/media_creation/session/clip.part")
        put("workspaces/my-work/files/important.tmp")
        put("workspaces/my-work/files/important.part")
        val inputs = collectSnapshotFiles(temp.root.resolve("files"), temp.root.resolve("workspaces"),
            listOf(BackupItem.FILES, BackupItem.WORKSPACE_FILES))
        assertEquals(setOf("upload/real.txt", "workspace_files/my-work/important.tmp", "workspace_files/my-work/important.part"), inputs.map { it.path }.toSet())
    }

    @Test fun registryIncludesBackgroundsAndAvatarFramesAndHonorsScope() {
        put("files/backgrounds/bg.png"); put("files/avatar-frames/frame.png")
        put("files/tool_outputs/no.txt"); put("files/backup_index/state.json")
        val files = temp.root.resolve("files"); val workspaces = temp.root.resolve("workspaces")
        assertTrue(collectSnapshotFiles(files, workspaces, emptyList()).isEmpty())
        assertEquals(setOf("backgrounds/bg.png", "avatar-frames/frame.png"),
            collectSnapshotFiles(files, workspaces, listOf(BackupItem.FILES)).map { it.path }.toSet())
    }
}
