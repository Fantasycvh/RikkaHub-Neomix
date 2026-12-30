package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun `channel request target resolves legacy aliases to canonical destinations on single bus`() {
        val channel = SettingSearchRevealChannel()
        channel.request(LegacyRevealRouteMap.resolve(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_GLASS))
        assertEquals(Screen.SettingAppearanceInteraction, channel.pending.value?.target?.route)

        channel.clear()
        assertNull(channel.pending.value)

        channel.request(LegacyRevealRouteMap.resolve(Screen.SettingModels, SettingAdvancedSection.MODEL_OCR_BACKEND))
        val t1 = channel.pending.value!!.token
        channel.request(LegacyRevealRouteMap.resolve(Screen.SettingModels, SettingAdvancedSection.MODEL_OCR_BACKEND))
        val t2 = channel.pending.value!!.token
        assertNotEquals(t1, t2)
        assertEquals(Screen.SettingModels, channel.pending.value?.target?.route)
        channel.clear()
        assertNull(channel.pending.value)
    }

    @Test
    fun `legacy fold aliases resolve to canonical specs and declared anchors without mutating Settings`() {
        val specsByRoute = canonicalSettingPageSpecs.associateBy { it.route }
        val s = Settings()
        val cases = listOf(
            Triple(Screen.Setting, SettingAdvancedSection.USER_PROFILE, Screen.Setting),
            Triple(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_GLASS, Screen.SettingAppearanceInteraction),
            Triple(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_CODE_DISPLAY, Screen.SettingAppearanceTypography),
            Triple(Screen.SettingModels, SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE, Screen.SettingModels),
            Triple(Screen.SettingModels, SettingAdvancedSection.MODEL_OCR_BACKEND, Screen.SettingModels),
        )
        for ((legacyRoute, section, expectedCanonicalRoute) in cases) {
            val target = LegacyRevealRouteMap.resolve(legacyRoute, section)
            assertEquals(expectedCanonicalRoute, target.route)
            assertTrue(target.route !in legacyAliasRoutes)
            val spec = specsByRoute.getValue(expectedCanonicalRoute)
            val before = s
            val decision = resolveSettingRevealTarget(s, spec, target) as SettingRevealDecision.Execute
            assertEquals(before, s)
            if (section == SettingAdvancedSection.USER_PROFILE) {
                // 旧别名锚点为 user_profile，解析器展开 user_profile fold（宿主打开用户资料 Sheet）
                assertEquals(SettingAdvancedSection.USER_PROFILE, decision.toExpandFold)
            } else {
                assertNull(decision.fallbackReason)
                assertTrue(spec.anchorIds.contains(decision.primaryAnchorId) || decision.primaryAnchorId == spec.pageTopAnchorId)
            }
        }

        // 目录条目均有唯一 id，且用户资料条目落 fold 与行锚点
        val entries = SettingSearchCatalog.entries
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        val profile = entries.single { it.title == R.string.setting_page_user_profile }
        assertEquals(SettingAdvancedSection.USER_PROFILE, profile.target.foldId)
        val profileSpec = app.androidrik.rikkahub.ui.pages.setting.homePageSpec
        val profileDecision = resolveSettingRevealTarget(s, profileSpec, profile.target) as SettingRevealDecision.Execute
        assertNull(profileDecision.fallbackReason)
        assertEquals(SettingAdvancedSection.USER_PROFILE, profileDecision.toExpandFold)
        assertEquals("home.user_profile", profileDecision.primaryAnchorId)
    }
}
