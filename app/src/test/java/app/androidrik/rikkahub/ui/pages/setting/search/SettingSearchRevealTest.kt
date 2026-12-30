package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingSearchRevealTest {

    @Test
    fun `token request completes only matching token and clears pending state`() {
        val channel = SettingSearchRevealChannel()
        val target = LegacyRevealRouteMap.resolve(Screen.SettingAppearanceInteraction, SettingAdvancedSection.UI_GLASS)
        channel.request(target)

        val first = channel.pending.value
        assertNotNull(first)
        assertEquals(SettingAdvancedSection.UI_GLASS, first!!.target.foldId)
        assertEquals(target, first.target)

        // 旧 token 迟到 complete 不影响当前请求
        channel.complete(first.token + 999)
        assertEquals(first.token, channel.pending.value?.token)

        // 匹配 token 完成后清空
        channel.complete(first.token)
        assertNull(channel.pending.value)
    }

    @Test
    fun `legacy request overload maps SettingPreferencesUI to canonical route on single bus`() {
        val channel = SettingSearchRevealChannel()
        channel.request(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_GLASS)
        assertEquals(Screen.SettingAppearanceInteraction, channel.pending.value?.target?.route)

        channel.request(Screen.SettingModels, null)
        assertNull(channel.pending.value)

        channel.request(Screen.SettingModels, SettingAdvancedSection.MODEL_OCR_BACKEND)
        val t1 = channel.pending.value!!.token
        channel.request(Screen.SettingModels, "   ")
        assertNull(channel.pending.value)
        assertTrue(channel.pending.value == null || t1 >= 0)
    }

    @Test
    fun `search index entries have unique ids and valid advanced section mappings`() {
        val entries = SettingSearchIndex.entries
        assertEquals(
            "Duplicate entry IDs in SettingSearchIndex",
            entries.size,
            entries.map { it.id }.toSet().size,
        )

        val expectedRouteBySection = mapOf(
            SettingAdvancedSection.USER_PROFILE to Screen.Setting,
            SettingAdvancedSection.UI_GLASS to Screen.SettingAppearanceInteraction,
            SettingAdvancedSection.UI_CODE_DISPLAY to Screen.SettingAppearanceTypography,
            SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE to Screen.SettingModels,
            SettingAdvancedSection.MODEL_OCR_BACKEND to Screen.SettingModels,
        )

        val tagged = entries.filter { it.advancedSection != null }
        assertTrue(tagged.isNotEmpty())
        tagged.forEach { entry ->
            val expectedRoute = expectedRouteBySection[entry.advancedSection]
            assertEquals(
                "Unexpected route for advancedSection=${entry.advancedSection}",
                expectedRoute,
                entry.route,
            )
        }
        assertEquals(
            expectedRouteBySection.keys,
            tagged.mapNotNull { it.advancedSection }.toSet(),
        )
    }
}
