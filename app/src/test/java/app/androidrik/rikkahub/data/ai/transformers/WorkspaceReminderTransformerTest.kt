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
}
