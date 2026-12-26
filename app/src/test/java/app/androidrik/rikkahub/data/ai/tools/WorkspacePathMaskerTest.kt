package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.workspace.WorkspaceLayout
import app.androidrik.workspace.WorkspaceType
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class WorkspacePathMaskerTest {

    @Test
    fun `presented paths round trip even when a directory name ends in a text delimiter`() {
        val masker = WorkspacePathMasker(homeDir = "/home/alice")
        val path = "/home/alice/backup=/home/alice/report.txt"
        val result = masker.maskToolResult("workspace_present_file", buildJsonObject {
            put("path", path)
            put("note", "saved in /home/alice/backup")
        })
        val masked = result.getValue("path").jsonPrimitive.content
        assertEquals("~/backup=/home/alice/report.txt", masked)
        assertEquals(path, masker.expandPath(masked))
        assertEquals("saved in ~/backup", result.getValue("note").jsonPrimitive.content)
    }

    @Test
    fun `ssh masker expands tilde bidirectionally and respects path boundaries`() {
        val entity = WorkspaceEntity(
            id = "ssh-1",
            name = "Remote",
            root = "ssh-1",
            createdAt = 1L,
            updatedAt = 1L,
            type = WorkspaceType.SSH.name,
        )
        val layout = WorkspaceLayout(
            workspaceDir = "/home/alice/projects/demo",
            writableRoots = listOf("/home/alice/projects/demo", "/tmp"),
        )
        val masker = buildWorkspacePathMasker(entity, layout)

        assertEquals("/home/alice", masker.homeDir)
        assertEquals("/home/alice", masker.expandPath("~"))
        assertEquals("/home/alice/projects/demo/main.kt", masker.expandPath("~/projects/demo/main.kt"))
        // Other user's home syntax must not be rewritten
        assertEquals("~bob/file.txt", masker.expandPath("~bob/file.txt"))
        assertEquals("/etc/hosts", masker.expandPath("/etc/hosts"))

        assertEquals("~", masker.maskPath("/home/alice"))
        assertEquals("~/projects/demo", masker.maskPath("/home/alice/projects/demo"))
        // Must NOT corrupt sibling username sharing prefix (/home/alice2)
        assertEquals("/home/alice2/projects/demo", masker.maskPath("/home/alice2/projects/demo"))

        val output = "Opened /home/alice/projects/demo/a.kt; sibling=/home/alice2/b.kt; PATH=/home/alice/bin:/usr/bin"
        assertEquals(
            "Opened ~/projects/demo/a.kt; sibling=/home/alice2/b.kt; PATH=~/bin:/usr/bin",
            masker.maskText(output),
        )
    }

    @Test
    fun `local workspace masker hides android host prefixes and maps root home`() {
        val entity = WorkspaceEntity(
            id = "local-1",
            name = "Local",
            root = "local-1",
            createdAt = 1L,
            updatedAt = 1L,
            type = WorkspaceType.LOCAL.name,
        )
        val layout = WorkspaceLayout(
            workspaceDir = "/workspace",
            writableRoots = listOf("/workspace", "/tmp"),
        )
        val appFiles = "/data/user/0/app.androidrik.rikkahub/files"
        val hostWs = "$appFiles/workspaces/local-1"
        val masker = buildWorkspacePathMasker(
            workspace = entity,
            layout = layout,
            hostWorkspacePath = hostWs,
            appDataPath = appFiles,
        )

        assertEquals("/root/.bashrc", masker.expandPath("~/.bashrc"))
        assertEquals("~/.bashrc", masker.maskPath("/root/.bashrc"))
        assertEquals("/workspace/notes.md", masker.maskPath("$hostWs/files/notes.md"))
        assertEquals("/etc/os-release", masker.maskPath("$hostWs/rootfs/etc/os-release"))
        assertEquals(
            "IOException: /workspace/report.pdf (root: ~/cache/tmp)",
            masker.maskText("IOException: $hostWs/files/report.pdf (root: $appFiles/cache/tmp)"),
        )
    }

    @Test
    fun `maskJsonElement masks nested strings without changing numbers or booleans`() {
        val masker = WorkspacePathMasker(homeDir = "/Users/dev")
        val payload = buildJsonObject {
            put("exitCode", 0)
            put("timedOut", false)
            put("stdout", "cwd=/Users/dev/app\nother=/Users/dev2/app")
            put("files", buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive("/Users/dev/app/a.kt"))
            })
        }

        val masked = masker.maskJsonElement(payload).jsonObject
        assertEquals(0, masked["exitCode"]?.jsonPrimitive?.int)
        assertEquals("false", masked["timedOut"]?.jsonPrimitive?.content)
        assertEquals("cwd=~/app\nother=/Users/dev2/app", masked["stdout"]?.jsonPrimitive?.content)
        assertEquals("~/app/a.kt", masked["files"]?.jsonArray?.first()?.jsonPrimitive?.content)
    }

    @Test
    fun `inferHomeDirFromPath returns null for non-home system directories`() {
        assertEquals("/home/ubuntu", inferHomeDirFromPath("/home/ubuntu/work"))
        assertEquals("/Users/jane", inferHomeDirFromPath("/Users/jane"))
        assertEquals("/root", inferHomeDirFromPath("/root/scripts"))
        assertNull(inferHomeDirFromPath("/srv/www/app"))
    }
}
