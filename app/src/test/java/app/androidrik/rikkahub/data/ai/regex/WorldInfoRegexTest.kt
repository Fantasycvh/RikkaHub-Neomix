package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.transformers.transformMessages
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.InjectionPosition
import app.androidrik.rikkahub.data.model.Lorebook
import app.androidrik.rikkahub.data.model.PromptInjection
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
}
