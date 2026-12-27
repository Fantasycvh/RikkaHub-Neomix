package app.androidrik.rikkahub.data.ai.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class McpBasicSettingsTest {
    private val oauth =
        McpOAuthState(enabled = true, clientId = "client", accessToken = "token-a", refreshToken = "refresh-a")
    private val saved = McpServerConfig.StreamableHTTPServer(
        commonOptions = McpCommonOptions(
            name = "demo",
            tools = listOf(McpTool(name = "search", description = "server desc")),
            oauth = oauth,
        ),
        url = "https://a.example/mcp",
    )

    @Test
    fun `changing url drops oauth so the token is not sent to the new server`() {
        val result = saved.withBasicSettings(saved.copy(url = "https://b.example/mcp"))

        assertNull(result.commonOptions.oauth)
        assertNull(saved.withBasicSettings(saved.copy(url = "https://a.example/other")).commonOptions.oauth)
    }

    @Test
    fun `editing other fields keeps synced oauth and tools`() {
        // 草稿是打开页面时的快照，里面的 OAuth 和工具可能已经过期
        val draft = saved.copy(
            commonOptions = McpCommonOptions(
                name = "renamed",
                enable = false,
                headers = listOf("X-Key" to "1"),
                tools = listOf(McpTool(enable = false, name = "search", description = "stale", needsApproval = true)),
                clientCertificate = McpClientCertificate(enabled = true, certData = "cert"),
            ),
        )
        val result = saved.withBasicSettings(draft)

        assertEquals("renamed", result.commonOptions.name)
        assertFalse(result.commonOptions.enable)
        assertEquals(listOf("X-Key" to "1"), result.commonOptions.headers)
        assertEquals(oauth, result.commonOptions.oauth)
        assertEquals("server desc", result.commonOptions.tools.single().description)
        assertFalse(result.commonOptions.tools.single().enable)
        assertEquals(true, result.commonOptions.tools.single().needsApproval)
        assertEquals("cert", result.commonOptions.clientCertificate.certData)
    }

    @Test
    fun `switching transport with the same url keeps oauth`() {
        val draft = McpServerConfig.SseTransportServer(
            id = saved.id,
            commonOptions = saved.commonOptions,
            url = saved.url,
        )

        assertEquals(oauth, saved.withBasicSettings(draft).commonOptions.oauth)
    }
}
