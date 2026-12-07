package app.androidrik.rikkahub.data.ai.regex

import android.app.Application
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.PromptInspectionLabels
import app.androidrik.rikkahub.data.ai.PromptSegmentKind
import app.androidrik.rikkahub.data.ai.inspectPrompt
import app.androidrik.rikkahub.data.ai.transformers.PromptInjectionTransformer
import app.androidrik.rikkahub.data.ai.transformers.TavernMacroTransformer
import app.androidrik.rikkahub.data.ai.transformers.TavernRegexPromptTransformer
import app.androidrik.rikkahub.data.ai.transformers.transformMessages
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.InjectionPosition
import app.androidrik.rikkahub.data.model.Lorebook
import app.androidrik.rikkahub.data.model.PromptInjection
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class WorldInfoRegexTest {

    @Test
    fun `WORLD_INFO regex runs before token budget trimming and allows default and promptOnly per D2`() {
        val lorebookId = Uuid.random()
        val longNoise = "NOISE ".repeat(100)
        val entry = PromptInjection.RegexInjection(
            id = Uuid.random(),
            name = "World Entry",
            enabled = true,
            priority = 10,
            position = InjectionPosition.AFTER_SYSTEM_PROMPT,
            content = "${longNoise}KEEP_THIS",
            keywords = listOf("dragon"),
            injectDepth = 2,
        )
        val lorebook = Lorebook(id = lorebookId, name = "L", enabled = true, entries = listOf(entry))

        // D2 放宽：默认脚本（markdownOnly=false, promptOnly=false）和 promptOnly=true 都生效；markdownOnly-only 不生效
        val assistant = Assistant(
            lorebookIds = setOf(lorebookId),
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "(?:NOISE )+",
                    replaceString = "",
                    placement = setOf(RegexPlacement.WORLD_INFO),
                    markdownOnly = false,
                    promptOnly = false, // 默认脚本（D2 放宽！）
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "KEEP_THIS",
                    replaceString = "FINAL_FACT",
                    placement = setOf(RegexPlacement.WORLD_INFO),
                    promptOnly = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "FINAL_FACT",
                    replaceString = "SHOULD_NOT_RUN",
                    placement = setOf(RegexPlacement.WORLD_INFO),
                    markdownOnly = true,
                    promptOnly = false,
                ),
            ),
        )

        // 若没有在预算前先裁剪 NOISE，这条原本 > 100 tokens 的条目会被 20 token 预算丢弃；
        // 裁剪后只剩 "FINAL_FACT"（仅数个 token），能够通过 20 token 预算！
        val result = transformMessages(
            messages = listOf(UIMessage.user("Tell me about the dragon.")),
            assistant = assistant,
            modeInjections = emptyList(),
            lorebooks = listOf(lorebook),
            lorebookBudgetTokens = 20,
        )
        val fullText = result.joinToString("\n") { it.toText() }
        assertTrue("裁剪后应命中预算并保留正文：$fullText", "FINAL_FACT" in fullText)
        assertFalse("markdownOnly-only 规则不应在 WORLD_INFO 生效", "SHOULD_NOT_RUN" in fullText)
        assertFalse("NOISE 应在预算裁剪前已被清除", "NOISE" in fullText)
    }

    @Test
    fun `WORLD_INFO uses entry injectDepth for minDepth and maxDepth filtering`() {
        val lorebookId = Uuid.random()
        val entryInRange = PromptInjection.RegexInjection(
            id = Uuid.random(),
            name = "In Range",
            enabled = true,
            priority = 20,
            position = InjectionPosition.AT_DEPTH,
            injectDepth = 2,
            content = "tag-in",
            keywords = listOf("go"),
        )
        val entryOutRange = PromptInjection.RegexInjection(
            id = Uuid.random(),
            name = "Out Range",
            enabled = true,
            priority = 10,
            position = InjectionPosition.AT_DEPTH,
            injectDepth = 5,
            content = "tag-out",
            keywords = listOf("go"),
        )
        val lorebook = Lorebook(
            id = lorebookId,
            name = "L",
            enabled = true,
            entries = listOf(entryInRange, entryOutRange),
        )
        val assistant = Assistant(
            lorebookIds = setOf(lorebookId),
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "tag",
                    replaceString = "MATCHED",
                    placement = setOf(RegexPlacement.WORLD_INFO),
                    minDepth = 1,
                    maxDepth = 3,
                )
            ),
        )

        val result = transformMessages(
            messages = listOf(UIMessage.user("go")),
            assistant = assistant,
            modeInjections = emptyList(),
            lorebooks = listOf(lorebook),
        )
        val combined = result.joinToString("\n") { it.toText() }
        assertTrue(combined.contains("MATCHED-in"))
        assertTrue(combined.contains("tag-out"))
        assertFalse(combined.contains("MATCHED-out"))
    }

    @Test
    fun `PromptInspector attributes system lorebook injection transformed by preset and macro WORLD_INFO regex`() = runTest {
        val lorebookId = Uuid.random()
        val presetId = Uuid.random()
        val entry = PromptInjection.RegexInjection(
            id = Uuid.random(),
            name = "Dragon Lore",
            enabled = true,
            priority = 10,
            position = InjectionPosition.AFTER_SYSTEM_PROMPT,
            // WORLD_INFO 匹配原始条目；substituteRegex 只展开查找模板，不预展开输入。
            content = "RAW_Alice_LORE",
            keywords = listOf("dragon"),
        )
        val lorebook = Lorebook(id = lorebookId, name = "Lore", enabled = true, entries = listOf(entry))
        val preset = PromptPreset(
            id = presetId,
            name = "Preset",
            enabled = true,
            regexScripts = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "/RAW_{{user}}_LORE/",
                    replaceString = "CLEANED_BY_PRESET_FOR_{{char}}",
                    placement = setOf(RegexPlacement.WORLD_INFO),
                    substituteRegex = RegexSubstitute.ESCAPED,
                    promptOnly = true,
                )
            ),
        )
        val assistant = Assistant(
            name = "Luna",
            systemPrompt = "Base system",
            lorebookIds = setOf(lorebookId),
            promptPresetIds = setOf(presetId),
        )
        val baseSettings = Settings.dummy()
        val settings = baseSettings.copy(
            displaySetting = baseSettings.displaySetting.copy(
                userNickname = "Alice",
                enableDiagramRendering = false,
                enableLatexRendering = false,
            ),
            lorebooks = listOf(lorebook),
            promptPresets = listOf(preset),
        )
        val conversation = Conversation(
            assistantId = assistant.id,
            messageNodes = listOf(UIMessage.user("Tell me about the dragon").toMessageNode()),
        )
        val inspection = inspectPrompt(
            context = Application(),
            settings = settings,
            assistant = assistant,
            model = Model(modelId = "gpt-4o", displayName = "GPT-4o"),
            conversation = conversation,
            memories = emptyList(),
            tools = emptyList(),
            inputTransformers = listOf(
                PromptInjectionTransformer,
                TavernMacroTransformer,
                TavernRegexPromptTransformer,
            ),
            labels = PromptInspectionLabels(
                system = "System",
                checkpoint = "Checkpoint",
                injection = "Injection",
                history = "History",
                memory = "Memory",
                toolGuidance = "ToolGuidance",
                toolSchema = "ToolSchema",
                renderHint = "RenderHint",
            ),
        )

        val injectionSegments = inspection.segments.filter { it.kind == PromptSegmentKind.INJECTION }
        assertEquals(1, injectionSegments.size)
        assertEquals("CLEANED_BY_PRESET_FOR_Luna", injectionSegments.single().content)
        // 不应因 collectInjections 与实发不一致产生多余的残余 system 合成段
        val systemSegments = inspection.segments.filter { it.kind == PromptSegmentKind.SYSTEM }
        assertEquals(1, systemSegments.size)
        assertEquals("Base system", systemSegments.single().content)
    }
}
