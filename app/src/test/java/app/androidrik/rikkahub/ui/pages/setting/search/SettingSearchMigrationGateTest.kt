package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SPEC IA-RoundA §6.2 / §6.5 / §6.10：旧 198 条手抄搜索记录 → canonical `SettingItemSpec` 的无损迁移门禁。
 */
class SettingSearchMigrationGateTest {

    private val itemsById = canonicalSettingPageSpecs.flatMap { it.items }.associateBy { it.id }

    @Test
    fun `mapping and retired partition the 198 frozen baseline keys exactly`() {
        val baselineKeys = LegacySearchKeywordsBaseline.entries.map { it.stableKey }.toSet()
        assertEquals(198, baselineKeys.size)
        assertTrue(LegacySearchMigrationMap.mapping.keys.intersect(LegacySearchMigrationMap.retiredWithReasons.keys).isEmpty())
        assertEquals(baselineKeys, LegacySearchMigrationMap.mapping.keys + LegacySearchMigrationMap.retiredWithReasons.keys)
        assertEquals(setOf(
            "R.string.setting_retry_auto_continue_title|Screen.SettingPreferencesGeneral",
            "R.string.setting_skin_section_title|Screen.SettingAppearanceMessage",
            "R.string.setting_files_page_clean_title|Screen.SettingFiles",
            "R.string.provider_guard_title|Screen.SettingProvider",
            "R.string.setting_kb_indexing_title|Screen.SettingKnowledgeBase",
        ), LegacySearchMigrationMap.retiredWithReasons.keys)
        assertTrue(LegacySearchMigrationMap.retiredWithReasons.values.all { it.isNotBlank() })
        assertEquals(LegacySearchMigrationMap.retiredWithReasons.keys, LegacySearchMigrationMap.retiredKeywordSink.keys)
    }

    @Test
    fun `non-retired legacy keywords and non-redundant descriptions are preserved and targets appear once`() {
        val baselineByKey = LegacySearchKeywordsBaseline.entries.associateBy { it.stableKey }
        assertTrue(LegacySearchMigrationMap.mapping.isNotEmpty())
        for ((sk, targetId) in LegacySearchMigrationMap.mapping) {
            val legacy = baselineByKey.getValue(sk)
            val target = itemsById[targetId]
            assertNotNull("Missing target item $targetId for legacy $sk", target)
            target!!
            assertTrue("Target $targetId route must not be legacy alias", target.target.route !in legacyAliasRoutes)
            for (kw in legacy.keywords) {
                assertTrue("Keyword '$kw' of $sk lost in $targetId", kw in target.keywords)
            }
            if (target.description == null) {
                assertNull("Legacy description of $sk dropped without target replacement", legacy.description)
            }
            val hits = SettingSearchCatalog.entries.filter { it.id == targetId }
            assertEquals("Target $targetId must appear exactly once in catalog", 1, hits.size)
            assertEquals(target.target, hits.single().target)
        }
    }

    @Test
    fun `multi-source merges are explicitly whitelisted with matching backingFields`() {
        val sourcesByTarget = LegacySearchMigrationMap.mapping.entries.groupBy({ it.value }, { it.key })
        val multiTargetIds = sourcesByTarget.filterValues { it.size > 1 }.keys
        assertEquals(multiTargetIds, LegacySearchMigrationMap.mergeWhitelist.keys)
        for ((targetId, wl) in LegacySearchMigrationMap.mergeWhitelist) {
            val target = itemsById.getValue(targetId)
            assertEquals("backingFields must match target for merged $targetId", target.backingFields, wl.backingFields)
            assertEquals(sourcesByTarget.getValue(targetId).toSet(), wl.legacyStableKeys)
        }
    }

    @Test
    fun `retired entries keywords all sink to real target rows`() {
        val baselineByKey = LegacySearchKeywordsBaseline.entries.associateBy { it.stableKey }
        for ((sk, sinkId) in LegacySearchMigrationMap.retiredKeywordSink) {
            val legacy = baselineByKey.getValue(sk)
            val sink = itemsById[sinkId]
            assertNotNull("Missing sink item $sinkId for retired $sk", sink)
            sink!!
            for (kw in legacy.keywords) {
                assertTrue("Retired keyword '$kw' of $sk missing from sink $sinkId", kw in sink.keywords)
            }
            assertEquals(1, SettingSearchCatalog.entries.count { it.id == sinkId })
        }
        // 退役旧错标题不作为结果标题复活（退役条目原 title 不是被承接真行的 title 时）
        assertFalse(SettingSearchCatalog.entries.any { it.title == R.string.setting_retry_auto_continue_title })
        assertFalse(SettingSearchCatalog.entries.any { it.title == R.string.permission_mode_title })
    }
}
