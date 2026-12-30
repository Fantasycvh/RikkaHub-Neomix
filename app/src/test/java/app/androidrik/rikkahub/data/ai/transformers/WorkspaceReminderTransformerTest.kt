package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.rikkahub.data.model.SandboxService
import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceReminderTransformerTest {

    @Test
    fun `sandbox links are only offered with public access`() {
        val settings = SandboxWorkspaceSettings(
            service = SandboxService.CUSTOM,
            apiUrl = "https://api.example.com",
            domain = "example.com",
            template = "base",
            workspaceDir = "/home/user",
        )
        assertTrue(!sandboxPortsLine(settings).contains("https://"))

        assertTrue(sandboxPortsLine(settings.copy(publicAccess = true)).contains("https://<port>-<sandbox host>"))
    }

    @Test
    fun `file links are only offered where the app can open them`() {
        val local = fileLinksLine("/workspace", canOpen = true, showsImages = true)
        assertTrue(local.contains("](/workspace/report.html)"))
        assertTrue(local.contains("![description](/workspace/chart.png)"))

        val remote = fileLinksLine("/home/user", canOpen = true, showsImages = false)
        assertTrue(remote.contains("](/home/user/report.html)"))
        assertTrue(!remote.contains("!["))

        assertTrue(!fileLinksLine("/home/user", canOpen = false, showsImages = false).contains("]("))
    }
}
