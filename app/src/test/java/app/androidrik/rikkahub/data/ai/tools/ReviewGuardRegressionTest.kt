package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.decodePolymorphicListLeniently
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantAffectScope
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.service.QueuedMessage
import app.androidrik.rikkahub.service.appendMidTurnSteeringMessages
import app.androidrik.rikkahub.service.preprocessUserInputParts
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class ReviewGuardRegressionTest {
    @Test fun effectfulArgumentsNeverReceiveReadOnlyExemption() {
        listOf(
            "command rm -rf /workspace -v", "command -- rm -v file", "command -p rm -V file",
            "xxd -r patch.hex important.bin", "uniq input.txt output.txt", "uniq -f 1 input output",
            "rg --pre helper needle .", "rg --pre=helper needle .", "ack --pager=helper needle",
            "tree -o listing.txt", "file -C -m magic", "date -s tomorrow", "hostname changed",
            "sort --compress-program=helper data", "tar -t -I helper -f data.tar",
            "git -ccore.pager=helper log", "git --config-env=core.pager=PAGER log",
            "git diff --output=patch.txt", "RIPGREP_CONFIG_PATH=/tmp/config rg needle .",
        ).forEach { command ->
            assertTrue(command, shellCommandNeedsApproval(command, true))
            assertNotEquals(command, ShellCommandRisk.READ_ONLY, classifyShellCommand(command))
        }
        listOf("command rm -rf /workspace -v", "rg --pre helper needle .").forEach {
            assertTrue(it, shellCommandNeedsApproval(it, false))
        }
        listOf("command -pv rm", "command -V rm", "command -- ls -l", "uniq -c", "uniq -f 1 input",
            "uniq --skip-fields=1 input", "rg -n needle .").forEach {
            assertEquals(it, ShellCommandRisk.READ_ONLY, classifyShellCommand(it))
        }
    }

    @Test fun removedOrNewRulesCannotOpenAnApprovalGap() {
        val rule = ShellCommandBlockRule(pattern = "printf *")
        assertNotNull(matchShellBlockRuleAtExecution("printf blocked", listOf(rule), emptyList()))
        assertNotNull(matchShellBlockRuleAtExecution("printf blocked", emptyList(), listOf(rule)))
        assertNotNull(matchShellBlockRuleAtExecution("printf blocked", listOf(rule), listOf(rule.copy(enabled = false))))
        assertNull(matchShellBlockRuleAtExecution("ls", listOf(rule), emptyList()))
        assertNull(matchShellBlockRuleAtExecution("printf allowed", emptyList(), emptyList()))
    }

    @Test fun sourceTextIsOpaqueWhileMetadataIsMasked() {
        val masker = WorkspacePathMasker(homeDir = "/home/alice")
        val source = "config=/home/alice/project\n"
        val result = buildJsonObject { put("path", "/home/alice/project/config"); put("text", source); put("sha256", "abc") }
        val read = masker.maskToolResult("workspace_read_file", result)
        assertEquals(source, read.getValue("text").jsonPrimitive.content)
        assertEquals("~/project/config", read.getValue("path").jsonPrimitive.content)
        assertEquals("abc", read.getValue("sha256").jsonPrimitive.content)
        val grep = masker.maskToolResult("workspace_grep", buildJsonObject { put("matches", JsonArray(listOf(result))) })
        assertEquals(source, grep.getValue("matches").jsonArray.single().jsonObject.getValue("text").jsonPrimitive.content)
        assertEquals("config=~/project\n", masker.maskToolResult("workspace_shell", result).getValue("text").jsonPrimitive.content)
    }

    @Test fun steeringUsesTheSameOneTimeUserTransformationAndLengthLimit() {
        val assistant = Assistant(regexes = listOf(
            AssistantRegex(Uuid.random(), findRegex = "secret", replaceString = "masked", affectingScope = setOf(AssistantAffectScope.USER)),
            AssistantRegex(Uuid.random(), findRegex = "x", replaceString = "xx", affectingScope = setOf(AssistantAffectScope.USER)),
            AssistantRegex(Uuid.random(), findRegex = "masked", replaceString = "visual", affectingScope = setOf(AssistantAffectScope.USER), visualOnly = true),
        ))
        val image = UIMessagePart.Image("file:///attachment.png")
        val parts = listOf(UIMessagePart.Text("secret x"), image, UIMessagePart.Text("x".repeat(200_001)))
        val queued = QueuedMessage(parts = parts, steer = true)
        val actual = appendMidTurnSteeringMessages(emptyList(), listOf(queued), assistant).single()
        assertEquals(preprocessUserInputParts(parts, assistant), actual.parts)
        assertEquals("masked xx", (actual.parts[0] as UIMessagePart.Text).text)
        assertEquals(image, actual.parts[1])
        assertEquals(200_000, (actual.parts[2] as UIMessagePart.Text).text.length)
        assertEquals("secret x", (queued.parts[0] as UIMessagePart.Text).text)
    }

    @Test fun malformedSettingsNeverLogExceptionPayloadOrDiscriminator() {
        val warnings = mutableListOf<String>()
        listOf(
            """[{"type":"openai","apiKey":"synthetic-secret","models": }]""",
            """[{"type":"synthetic-secret","apiKey":"synthetic-secret"}]""",
            """[{"type":"openai","apiKey":"synthetic-secret","models":"bad"}]""",
        ).forEach { raw ->
            decodePolymorphicListLeniently(raw, ProviderSetting.serializer(), "providers", onWarning = warnings::add)
        }
        assertEquals(3, warnings.size)
        assertTrue(warnings.any { "providers[0]" in it })
        warnings.forEach {
            assertFalse(it, "synthetic-secret" in it)
            assertFalse(it, "apiKey" in it)
            assertFalse(it, "JSON input" in it)
        }
    }
}
