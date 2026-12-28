package app.androidrik.rikkahub.data.ai.mcp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `a new resource cannot inherit secrets or approvals without consent`() {
        val a = saved.copy(commonOptions = saved.commonOptions.copy(
            headers = listOf("X-Private" to "sentinel"),
            clientCertificate = McpClientCertificate(enabled = true, certData = "certificate"),
            skills = listOf(McpSkill(uri = "skill:a")), instructions = "from A",
        ))
        for (url in listOf("https://b.example/mcp", "https://a.example/other")) {
            val draft = a.copy(url = url)
            val b = a.withBasicSettings(draft)
            assertEquals(McpCommonOptions(name = "demo"), b.commonOptions)
            assertFalse(a.acceptsCatalog(b))
            val confirmed = a.withBasicSettings(draft, transferCredentials = true)
            assertEquals(a.commonOptions.headers, confirmed.commonOptions.headers)
            assertEquals(a.commonOptions.clientCertificate, confirmed.commonOptions.clientCertificate)
            assertNull(confirmed.commonOptions.oauth)
            assertTrue(confirmed.commonOptions.tools.isEmpty())
        }
    }

    @Test
    fun `catalog writes require current identity transport credentials and enabled state`() {
        assertFalse(saved.acceptsCatalog(null))
        assertFalse(saved.acceptsCatalog(saved.copy(id = kotlin.uuid.Uuid.random())))
        assertFalse(saved.acceptsCatalog(saved.copy(commonOptions = saved.commonOptions.copy(enable = false))))
        assertFalse(saved.acceptsCatalog(saved.copy(commonOptions = saved.commonOptions.copy(
            clientCertificate = McpClientCertificate(enabled = true, certData = "new"),
        ))))
        val sse = saved.withBasicSettings(McpServerConfig.SseTransportServer(saved.id, saved.commonOptions, saved.url))
        assertFalse(saved.acceptsCatalog(sse))
        assertTrue(sse.commonOptions.tools.isEmpty())
        assertTrue(saved.acceptsCatalog(saved.copy(commonOptions = saved.commonOptions.copy(
            tools = listOf(McpTool(name = "search", needsApproval = true)),
        ))))
    }

    @Test
    fun `delayed A listing cannot publish after switching to B or back to A`() = runBlocking {
        val session = McpSession(saved)
        val listed = CompletableDeferred<Unit>()
        val lateReply = async(start = CoroutineStart.UNDISPATCHED) {
            val generation = session.generation
            listed.await()
            session.matches(generation, saved)
        }
        session.config = saved.withBasicSettings(saved.copy(url = "https://b.example/"))
        assertTrue(session.config.commonOptions.skills.isEmpty())
        assertNull(session.config.commonOptions.instructions)
        session.config = saved
        listed.complete(Unit)
        assertFalse(lateReply.await())
        val generation = session.generation
        session.config = saved.copy(commonOptions = saved.commonOptions.copy(tools = emptyList()))
        assertTrue(session.matches(generation, saved))
        assertTrue(session.config.withBasicSettings(saved).commonOptions.tools.isEmpty())
        assertFalse(McpSession(saved).matches(generation, saved))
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
