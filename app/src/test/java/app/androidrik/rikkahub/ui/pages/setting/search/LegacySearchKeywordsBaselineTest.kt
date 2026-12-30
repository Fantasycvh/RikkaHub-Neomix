package app.androidrik.rikkahub.ui.pages.setting.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SPEC IA-RoundA §6.5 / §7.2.4：旧 198 条手抄搜索索引的关键词对照夹具。
 */
class LegacySearchKeywordsBaselineTest {

    @Test
    fun `baseline has exactly 198 unique stable keys and title-route pairs`() {
        val entries = LegacySearchKeywordsBaseline.entries
        assertEquals(198, entries.size)
        assertEquals(198, entries.map { it.stableKey }.toSet().size)
        assertEquals(198, entries.map { it.title to it.route }.toSet().size)
        assertTrue(entries.all { it.title > 0 && it.pageTitle > 0 && it.keywords.all { kw -> kw.isNotBlank() } })
    }

    @Test
    fun `baseline captures the five legacy advanced sections`() {
        val adv = LegacySearchKeywordsBaseline.entries.mapNotNull { it.advancedSection }.toSet()
        assertEquals(
            setOf(
                SettingAdvancedSection.USER_PROFILE,
                SettingAdvancedSection.UI_GLASS,
                SettingAdvancedSection.UI_CODE_DISPLAY,
                SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE,
                SettingAdvancedSection.MODEL_OCR_BACKEND,
            ),
            adv,
        )
    }

    // B5 起旧手抄 SettingSearchIndex 已删除；旧 198 条 → canonical 迁移门禁见 SettingSearchMigrationGateTest。

}
