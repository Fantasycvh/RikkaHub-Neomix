package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCommandBlockRulesTest {

    @Test
    fun `glob rules match full command and compound sub-segments including substitutions`() {
        val rules = listOf(
            ShellCommandBlockRule(pattern = "curl *", kind = ShellBlockRuleKind.GLOB, note = "no curl"),
            ShellCommandBlockRule(pattern = "wget *", kind = ShellBlockRuleKind.GLOB, enabled = false),
        )

        assertNotNull(matchShellBlockRule("curl https://example.com", rules))
        assertNotNull(matchShellBlockRule("echo hi && curl -s https://example.com", rules))
        assertNotNull(matchShellBlockRule("echo \$(curl https://example.com)", rules))
        assertNotNull(matchShellBlockRule("echo `curl https://example.com`", rules))
        assertNotNull(matchShellBlockRule("sh -c 'curl https://example.com'", rules))

        // Disabled rule is skipped
        assertNull(matchShellBlockRule("wget https://example.com", rules))
        // Unrelated command passes
        assertNull(matchShellBlockRule("ls -la /workspace", rules))
    }

    @Test
    fun `network isolation preset blocks common outbound network CLIs and ignores normal commands`() {
        val rules = listOf(NETWORK_BLOCK_RULE_PRESET)

        val blocked = listOf(
            "curl https://example.com",
            "ls && /usr/bin/wget -q https://example.com",
            "nc -zv 1.1.1.1 443",
            "ssh user@host ls",
            "scp a.txt user@host:/tmp/",
            "ping -c 1 8.8.8.8",
            "echo \$(dig example.com)",
        )
        blocked.forEach { cmd ->
            val hit = matchShellBlockRule(cmd, rules)
            assertNotNull("Expected blocked: $cmd", hit)
            assertTrue(formatBlockedCommandMessage(hit!!).contains("Block outbound network CLI tools"))
        }

        val allowed = listOf(
            "ls -la",
            "git status",
            "cat /workspace/curl_notes.txt",
            "rg -n \"network\" src/",
        )
        allowed.forEach { cmd ->
            assertNull("Expected allowed: $cmd", matchShellBlockRule(cmd, rules))
        }
    }

    @Test
    fun `validateShellBlockRule rejects blank, oversized, and malformed regex patterns`() {
        assertNotNull(validateShellBlockRule("   ", ShellBlockRuleKind.GLOB))
        assertNotNull(validateShellBlockRule("a".repeat(MAX_BLOCK_RULE_PATTERN_LENGTH + 1), ShellBlockRuleKind.GLOB))
        assertNotNull(validateShellBlockRule("[unclosed(", ShellBlockRuleKind.REGEX))

        assertNull(validateShellBlockRule("rm -rf *", ShellBlockRuleKind.GLOB))
        assertNull(validateShellBlockRule("""\b(curl|wget)\b""", ShellBlockRuleKind.REGEX))
    }

    @Test
    fun `malformed regex in persisted rules never crashes matching`() {
        val rules = listOf(
            ShellCommandBlockRule(pattern = "[broken(", kind = ShellBlockRuleKind.REGEX),
            ShellCommandBlockRule(pattern = "rm *", kind = ShellBlockRuleKind.GLOB),
        )
        assertNull(matchShellBlockRule("ls -la", rules))
        assertNotNull(matchShellBlockRule("rm foo.txt", rules))
    }

    @Test
    fun `WorkspaceEntity shellBlockRuleList round-trips and degrades safely on corrupt json`() {
        val rule = ShellCommandBlockRule(pattern = "curl *", kind = ShellBlockRuleKind.GLOB, note = "offline")
        val entity = WorkspaceEntity(
            id = "w1",
            name = "Test",
            root = "w1",
            createdAt = 1L,
            updatedAt = 1L,
            shellBlockRules = JsonInstant.encodeToString(listOf(rule)),
        )
        assertEquals(listOf(rule), entity.shellBlockRuleList())

        val corrupt = entity.copy(shellBlockRules = "{not-an-array")
        assertTrue(corrupt.shellBlockRuleList().isEmpty())
    }
}
