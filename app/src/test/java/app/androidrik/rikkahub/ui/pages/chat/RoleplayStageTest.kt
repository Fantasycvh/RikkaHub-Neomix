package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.withRoleplayStage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRoleplayMode
import app.androidrik.rikkahub.data.model.resolveRoleplayModeEnabled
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
    fun `roleplay stage display projection only disables blur and never mutates source`() {
        val base = DisplaySetting(
            enableBlurEffect = true,
            enableTopBarBlur = true,
            bubbleOpacity = 0.75f,
            splitAssistantBubbleByParagraph = true,
        )
        val projected = base.withRoleplayStage(true)
        assertFalse(projected.enableBlurEffect)
        assertFalse(projected.enableTopBarBlur)
        assertEquals(0.75f, projected.bubbleOpacity, 1e-5f)
        assertTrue(projected.splitAssistantBubbleByParagraph)
        // 源对象保持不变，证明是纯投影
        assertTrue(base.enableBlurEffect)
        assertTrue(base.enableTopBarBlur)
        assertTrue(base.withRoleplayStage(false) === base)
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
