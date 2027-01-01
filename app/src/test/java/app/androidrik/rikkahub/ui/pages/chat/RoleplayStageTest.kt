package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.withRoleplayStage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRoleplayMode
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.BubbleStack
import app.androidrik.rikkahub.data.model.resolveRoleplayModeEnabled
import app.androidrik.rikkahub.data.model.toChatAppearance
import app.androidrik.rikkahub.ui.components.message.ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX
import app.androidrik.rikkahub.ui.components.message.ThinkingStep
import app.androidrik.rikkahub.ui.components.message.innerBubbleWindow
import app.androidrik.rikkahub.ui.components.message.roleplayStepRuns
import app.androidrik.ai.ui.UIMessagePart
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoleplayStageTest {

    @Test
    fun `assistant roleplay override beats global default`() {
        // 跟随全局
        assertFalse(resolveRoleplayModeEnabled(false, AssistantRoleplayMode.FOLLOW_GLOBAL))
        assertTrue(resolveRoleplayModeEnabled(true, AssistantRoleplayMode.FOLLOW_GLOBAL))
        assertTrue(resolveRoleplayModeEnabled(true, null))
        // 强制开启不受全局关闭影响
        assertTrue(resolveRoleplayModeEnabled(false, AssistantRoleplayMode.ENABLED))
        assertTrue(resolveRoleplayModeEnabled(true, AssistantRoleplayMode.ENABLED))
        // 强制关闭不受全局开启影响
        assertFalse(resolveRoleplayModeEnabled(true, AssistantRoleplayMode.DISABLED))
        assertFalse(resolveRoleplayModeEnabled(false, AssistantRoleplayMode.DISABLED))
    }

    @Test
    fun `roleplay stage display projection enables solid paragraph bubbles and never mutates source`() {
        val base = DisplaySetting(
            enableBlurEffect = true,
            enableGlassTheme = true,
            enableTopBarBlur = true,
            bubbleOpacity = 0.75f,
            showAssistantBubble = false,
            wholeTurnFolding = true,
            splitAssistantBubbleByParagraph = false,
            roleplayReasoningBubbles = false,
        )
        val projected = base.withRoleplayStage(true)
        assertFalse(projected.enableBlurEffect)
        assertFalse(projected.enableGlassTheme)
        assertFalse(projected.enableTopBarBlur)
        assertFalse(projected.wholeTurnFolding)
        assertTrue(projected.splitAssistantBubbleByParagraph)
        assertTrue(projected.showAssistantBubble)
        assertEquals(1f, projected.bubbleOpacity, 1e-5f)

        val appearance = projected.toChatAppearance()
        assertTrue(appearance.assistantBubble.visible)
        assertEquals(1f, appearance.assistantBubble.opacity, 1e-5f)
        assertTrue(appearance.userBubble.visible)
        assertEquals(1f, appearance.userBubble.opacity, 1e-5f)
        // 内存副本解绑皮肤预设遮蔽，保证 resolveAppSkin 走 toChatAppearance 而非预设 visible=false
        assertTrue(projected.chatAppearanceDetached)
        assertEquals(null, projected.chatAppearancePresetId)
        // 内心泡子开关保留用户选择，不被舞台投影改写
        assertFalse(projected.roleplayReasoningBubbles)
        assertTrue(DisplaySetting().roleplayReasoningBubbles)

        // 源对象保持不变，证明是纯投影
        assertTrue(base.enableBlurEffect)
        assertTrue(base.enableGlassTheme)
        assertTrue(base.enableTopBarBlur)
        assertTrue(base.wholeTurnFolding)
        assertFalse(base.showAssistantBubble)
        assertEquals(0.75f, base.bubbleOpacity, 1e-5f)
        assertTrue(base.withRoleplayStage(false) === base)
    }

    @Test
    fun `stage keeps active preset colors but removes glass and custom layers from both bubbles`() {
        val base = DisplaySetting(chatAppearancePresetId = "custom")
        val original = base.toChatAppearance()
        val glass = original.userBubble.copy(
            material = BubbleMaterial.GLASS,
            stack = BubbleStack(glass = true),
            colorHex = "#335577",
        )
        val preset = original.copy(userBubble = glass, assistantBubble = glass.copy(visible = false))
        val stage = base.withRoleplayStage(true, preset).toChatAppearance()

        for (bubble in listOf(stage.userBubble, stage.assistantBubble)) {
            assertEquals(glass.copy(material = BubbleMaterial.SOLID, stack = null), bubble)
        }
        assertTrue(base.withRoleplayStage(false, preset) === base)
        assertEquals("custom", base.chatAppearancePresetId)
        assertTrue(preset.assistantBubble.stack?.glass == true)
    }

    @Test
    fun `inner bubble window folds long thoughts with non-overlapping head and tail`() {
        assertEquals(emptyList<Int>(), innerBubbleWindow(0, showAll = false).indices)
        assertEquals(0, innerBubbleWindow(0, showAll = false).hiddenCount)

        // 边界：恰好 maxVisible(30) 不折叠
        val exact = innerBubbleWindow(30, showAll = false)
        assertEquals((0 until 30).toList(), exact.indices)
        assertEquals(0, exact.hiddenCount)

        // 50 段折叠：前 8 + 占位(-1) + 后 14，隐藏 28 段且首尾不重叠
        val folded = innerBubbleWindow(50, showAll = false)
        assertEquals(8 + 1 + 14, folded.indices.size)
        assertEquals(28, folded.hiddenCount)
        assertEquals((0 until 8).toList(), folded.indices.take(8))
        assertEquals(ROLEPLAY_INNER_BUBBLE_COLLAPSE_INDEX, folded.indices[8])
        assertEquals((36 until 50).toList(), folded.indices.drop(9))
        val visibleIndices = folded.indices.filter { it >= 0 }
        assertEquals(visibleIndices.size, visibleIndices.distinct().size)

        // 展开后全量可见、无占位
        val expanded = innerBubbleWindow(50, showAll = true)
        assertEquals((0 until 50).toList(), expanded.indices)
        assertEquals(0, expanded.hiddenCount)

        // 防御：head + tail >= total 时不插入负占位，直接全显
        val degenerate = innerBubbleWindow(15, showAll = false, maxVisible = 10, head = 9, tail = 9)
        assertEquals((0 until 15).toList(), degenerate.indices)
        assertEquals(0, degenerate.hiddenCount)
    }

    @Test
    fun `roleplay step runs group adjacent reasoning without swallowing tool or narration order`() {
        val r1 = ThinkingStep.ReasoningStep(UIMessagePart.Reasoning(reasoning = "第一段想法"))
        val r2 = ThinkingStep.ReasoningStep(UIMessagePart.Reasoning(reasoning = "第二段想法"))
        val t1 = ThinkingStep.ToolStep(
            UIMessagePart.Tool(toolCallId = "tc1", toolName = "search_web", input = "{}", output = emptyList())
        )
        val r3 = ThinkingStep.ReasoningStep(UIMessagePart.Reasoning(reasoning = "工具后想法"))
        val input = listOf(r1, r2, t1, r3)

        val runs = roleplayStepRuns(input)
        assertEquals(3, runs.size)
        assertEquals(listOf(r1, r2), runs[0])
        assertEquals(listOf(t1), runs[1])
        assertEquals(listOf(r3), runs[2])
        // 拍平后顺序与原始完全一致：不丢步骤、不重排审批
        assertEquals(input, runs.flatten())
        assertTrue(roleplayStepRuns(emptyList()).isEmpty())
    }

    @Test
    fun `roleplay mode defaults to follow global and is omitted when default in json`() {
        assertEquals(AssistantRoleplayMode.FOLLOW_GLOBAL, Assistant().roleplayMode)
        val defaultJson = Json { encodeDefaults = false }.encodeToString(Assistant.serializer(), Assistant())
        assertFalse(defaultJson.contains("roleplayMode"))

        val explicit = Json.encodeToString(
            Assistant.serializer(),
            Assistant(roleplayMode = AssistantRoleplayMode.ENABLED),
        )
        val decoded = Json.decodeFromString(Assistant.serializer(), explicit)
        assertEquals(AssistantRoleplayMode.ENABLED, decoded.roleplayMode)
    }

    @Test
    fun `edge color sampling extracts dominant top and bottom colors`() {
        val width = 16
        val height = 16
        val pixels = IntArray(width * height) { -0x1 }.toMutableList() // 默认白色
        // bandRows = 16 / 8 = 2：第 0..1 行为顶部边缘带
        val red = 0xFFCC2020.toInt()
        for (y in 0 until 2) {
            for (x in 0 until width) pixels[y * width + x] = red
        }
        val bottomColor = 0xFF202830.toInt()
        for (y in 14 until 16) {
            for (x in 0 until width) pixels[y * width + x] = bottomColor
        }
        val result = sampleRoleplayEdgeColors(pixels.toIntArray(), width, height, fallbackArgb = 0xFF123456.toInt())
        assertEquals(red, result.topArgb)
        assertEquals(bottomColor, result.bottomArgb)
    }

    @Test
    fun `edge color sampling ignores transparent pixels and weights saturated pixels higher`() {
        val transparentFallback = 0xFF334455.toInt()
        val emptyBand = IntArray(64 * 64) { 0x00FFFFFF }
        val emptyResult = sampleRoleplayEdgeColors(emptyBand, 64, 64, transparentFallback)
        assertEquals(transparentFallback, emptyResult.topArgb)
        assertEquals(transparentFallback, emptyResult.bottomArgb)

        // 一行 5 像素：4 白 + 1 纯蓝，蓝色饱和度加权应使平均色偏蓝
        val mixed = intArrayOf(
            -0x1, -0x1, -0x1, -0x1, 0xFF0000FF.toInt(),
            -0x1, -0x1, -0x1, -0x1, 0xFF0000FF.toInt(),
        )
        val mixedResult = sampleRoleplayEdgeColors(mixed, 5, 2, fallbackArgb = 0)
        val blue = mixedResult.topArgb and 0xFF
        val red = (mixedResult.topArgb ushr 16) and 0xFF
        assertTrue("Expected blue ($blue) channel to exceed red ($red)", blue > red + 50)
    }
}
