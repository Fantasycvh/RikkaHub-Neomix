package app.androidrik.rikkahub.data.ai.mcp

import app.androidrik.rikkahub.ui.pages.setting.parseMcpServersFromJson
import app.androidrik.rikkahub.ui.pages.setting.parseMcpTimeoutInput
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolTimeoutTest {
    @Test
    fun `incomplete or out of range timeout cannot be saved as a previous prefix`() {
        assertNull(parseMcpTimeoutInput(""))
        assertNull(parseMcpTimeoutInput("9"))
        assertNull(parseMcpTimeoutInput("3601"))
        assertEquals(10, parseMcpTimeoutInput("10"))
        assertEquals(3600, parseMcpTimeoutInput("3600"))
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `default timeout preserves legacy 120s request and 180s outer budget`() {
        val options = McpCommonOptions()
        assertEquals(120, options.timeoutSeconds)
        assertEquals(120, options.effectiveTimeoutSeconds())
        assertEquals(180_000L, options.toolExecutionTimeoutMillis())
        assertTrue(MCP_TRANSPORT_READ_TIMEOUT_MILLIS > MAX_MCP_TIMEOUT_SECONDS * 1000L)
    }

    @Test
    fun `timeout uses selected server for both limits and preserves caller cancellation`() = runTest {
        val options = McpCommonOptions(timeoutSeconds = 10)
        val failure = runCatching {
            options.withMcpToolTimeout<Unit>("slow") { seconds ->
                assertEquals(10, seconds)
                awaitCancellation()
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException && failure.message.orEmpty().contains("70s"))
        assertEquals(70_000L, testScheduler.currentTime)
        val cancelled = withTimeoutOrNull(100) {
            options.withMcpToolTimeout<Unit>("slow") { awaitCancellation() }
        }
        assertNull(cancelled)
        assertEquals(70_100L, testScheduler.currentTime)
    }

    @Test
    fun `custom timeout drives outer budget and out-of-range values are coerced`() {
        assertEquals(360_000L, McpCommonOptions(timeoutSeconds = 300).toolExecutionTimeoutMillis())
        assertEquals(70_000L, McpCommonOptions(timeoutSeconds = 0).toolExecutionTimeoutMillis())
        assertEquals(70_000L, McpCommonOptions(timeoutSeconds = -5).toolExecutionTimeoutMillis())
        assertEquals(10, McpCommonOptions(timeoutSeconds = -5).effectiveTimeoutSeconds())
        assertEquals(3600, McpCommonOptions(timeoutSeconds = 99_999).effectiveTimeoutSeconds())
    }

    @Test
    fun `withBasicSettings keeps timeout edits on merge url change and transport switch`() {
        val oauth = McpOAuthState(enabled = true, clientId = "c", accessToken = "t")
        val saved = McpServerConfig.StreamableHTTPServer(
            commonOptions = McpCommonOptions(name = "demo", oauth = oauth),
            url = "https://a.example/mcp",
        )
        val merged = saved.withBasicSettings(
            saved.copy(commonOptions = saved.commonOptions.copy(timeoutSeconds = 600)),
        )
        assertEquals(600, merged.commonOptions.timeoutSeconds)
        assertEquals(oauth, merged.commonOptions.oauth)

        val newUrl = saved.withBasicSettings(
            saved.copy(
                url = "https://b.example/mcp",
                commonOptions = saved.commonOptions.copy(timeoutSeconds = 600),
            ),
        )
        assertEquals(600, newUrl.commonOptions.timeoutSeconds)
        assertNull(newUrl.commonOptions.oauth)

        val switched = saved.withBasicSettings(
            McpServerConfig.SseTransportServer(
                id = saved.id,
                url = saved.url,
                commonOptions = saved.commonOptions.copy(timeoutSeconds = 45),
            ),
        )
        assertEquals(45, switched.commonOptions.timeoutSeconds)
    }

    @Test
    fun `timeout change neither alters connectionKey nor invalidates catalog`() {
        val base = McpServerConfig.StreamableHTTPServer(
            commonOptions = McpCommonOptions(name = "demo"),
            url = "https://a.example/mcp",
        )
        val updated = base.copy(commonOptions = base.commonOptions.copy(timeoutSeconds = 900))
        assertEquals(base.connectionKey(), updated.connectionKey())
        assertTrue(updated.acceptsCatalog(base))
    }

    @Test
    fun `serialized config is backward compatible and round trips custom timeout`() {
        val legacy = json.decodeFromString(
            McpCommonOptions.serializer(),
            """{"enable":true,"name":"demo","headers":[],"tools":[]}""",
        )
        assertEquals(DEFAULT_MCP_TIMEOUT_SECONDS, legacy.timeoutSeconds)

        val custom = legacy.copy(timeoutSeconds = 240)
        val encoded = json.encodeToString(McpCommonOptions.serializer(), custom)
        assertEquals(240, json.decodeFromString(McpCommonOptions.serializer(), encoded).timeoutSeconds)
    }

    @Test
    fun `parseMcpServersFromJson accepts optional timeoutSeconds and defaults to 120`() {
        val imported = parseMcpServersFromJson(
            """
            {
              "mcpServers": {
                "slow": { "url": "https://slow.example/mcp", "timeoutSeconds": 300 },
                "defaulted": { "url": "https://def.example/mcp" },
                "outOfRange": { "url": "https://low.example/mcp", "timeoutSeconds": 1 },
                "nonNumber": { "url": "https://str.example/mcp", "timeoutSeconds": "bad" }
              }
            }
            """.trimIndent(),
        ).associateBy { it.commonOptions.name }

        assertEquals(300, imported.getValue("slow").commonOptions.timeoutSeconds)
        assertEquals(120, imported.getValue("defaulted").commonOptions.timeoutSeconds)
        assertEquals(MIN_MCP_TIMEOUT_SECONDS, imported.getValue("outOfRange").commonOptions.timeoutSeconds)
        assertEquals(120, imported.getValue("nonNumber").commonOptions.timeoutSeconds)
    }
}
