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

    /**
     * B0 基线钉死：未开始迁移前 `SettingSearchIndex.entries` 与冻结快照逐字段一致。
     * 注意：B2/B3 开始增量切流、B5 删除旧手抄列表时，本方法按规划替换为 B5 迁移完整性门禁
     * （非退役旧条目 keywords 全部并入目标 SettingItemSpec），其余 baseline 自检测试保留到 B5 后仍可校验快照本身。
     */
    @Test
    fun `current legacy SettingSearchIndex matches frozen B0 baseline before migration`() {
        // 逐字段元组比较（stableKey 是独立常量键，不参与 route.toString() 派生）
        data class Fields7(
            val title: Int, val route: Any, val pageTitle: Int,
            val description: Int?, val section: Int?,
            val keywords: List<String>, val advancedSection: String?,
        )
        val current = SettingSearchIndex.entries.map {
            Fields7(it.title, it.route, it.pageTitle, it.description, it.section, it.keywords, it.advancedSection)
        }
        val frozen = LegacySearchKeywordsBaseline.entries.map {
            Fields7(it.title, it.route, it.pageTitle, it.description, it.section, it.keywords, it.advancedSection)
        }
        assertEquals(frozen, current)
    }
}
