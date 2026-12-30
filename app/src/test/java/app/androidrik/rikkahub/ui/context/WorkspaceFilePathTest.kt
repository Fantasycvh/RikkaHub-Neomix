package app.androidrik.rikkahub.ui.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceFilePathTest {

    @Test
    fun `sandbox scheme always resolves decoded absolute path`() {
        assertEquals(
            "/workspace/dir/报告 1.html",
            workspaceFilePath("sandbox:/workspace/dir/%E6%8A%A5%E5%91%8A%201.html", hasWorkspace = false),
        )
        assertEquals(
            "/workspace/dir/报告 1.html",
            workspaceFilePath("SANDBOX:/workspace/dir/%E6%8A%A5%E5%91%8A%201.html", hasWorkspace = true),
        )
        assertEquals(
            "/workspace/chart.png",
            workspaceFilePath("sandbox:///workspace/chart.png?v=1#top", hasWorkspace = false),
        )
        assertEquals(
            "/workspace/a+b.txt",
            workspaceFilePath("sandbox:/workspace/a+b.txt", hasWorkspace = false),
        )
    }

    @Test
    fun `absolute paths require a bound workspace and ignore protocol relative urls`() {
        assertEquals(
            "/workspace/dir/报告 1.html",
            workspaceFilePath("/workspace/dir/报告 1.html?foo=1#sec", hasWorkspace = true),
        )
        assertEquals(
            "/home/user/out 1.txt",
            workspaceFilePath("/home/user/out%201.txt", hasWorkspace = true),
        )
        assertNull(workspaceFilePath("/workspace/a.html", hasWorkspace = false))
        assertNull(workspaceFilePath("//example.com/a.html", hasWorkspace = true))
        assertNull(workspaceFilePath("https://example.com/a.html", hasWorkspace = true))
        assertNull(workspaceFilePath("sandbox:relative.html", hasWorkspace = true))
        assertNull(workspaceFilePath("sandbox://host-only", hasWorkspace = true))
    }

    @Test
    fun `invalid percent escape sequences are preserved literally`() {
        assertEquals(
            "/workspace/100%ZZ%.txt",
            workspaceFilePath("/workspace/100%25ZZ%25.txt", hasWorkspace = true),
        )
        assertEquals(
            "/workspace/bad%ZZ.txt",
            workspaceFilePath("/workspace/bad%ZZ.txt", hasWorkspace = true),
        )
    }
}
