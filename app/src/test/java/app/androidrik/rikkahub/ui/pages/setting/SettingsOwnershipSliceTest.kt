package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.MemoryTriggerConfig
import app.androidrik.rikkahub.data.ai.MemoryTriggerMode
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.pages.setting.search.LegacySearchKeywordsBaseline
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchCatalog
import app.androidrik.rikkahub.ui.pages.setting.search.canonicalSettingPageSpecs
import app.androidrik.rikkahub.ui.pages.setting.search.validateSettingCatalogSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §6.10 / §7.1：B3 各切片 ownership == spec 与锚点挂载一致性的增量门禁。
 * 每片迁移后在本测试中把该页 `PageSpec` 加入已迁移清单断言（B3 全程保持绿）。
 */
class SettingsOwnershipSliceTest {

    private fun readMain(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/$relativePath"),
            File("app/src/main/java/$relativePath"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("Missing source $relativePath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `SPEC 6-10 canonicalSettingPageSpecs pass validator and have unique catalog entries`() {
        assertEquals(emptyList<String>(), validateSettingCatalogSpecs(canonicalSettingPageSpecs))
        val catalog = SettingSearchCatalog.entries
        val ids = catalog.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertFalse(catalog.any { it.title == R.string.permission_mode_title })
    }

    @Test
    fun `SPEC 7-1 migrated slice ownership matches ledger route fold and anchors exactly`() {
        val expectations = mapOf(
            settingMemoryPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingMemory" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingMemoryPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/SettingMemoryTriggerPage.kt",
                ),
                0,
            ),
            app.androidrik.rikkahub.ui.pages.extensions.extensionsPageSpec to Triple(
                setOf("tools.enable_auto_approval"),
                listOf("app/androidrik/rikkahub/ui/pages/extensions/ExtensionsPage.kt"),
                1, // 仅断言本切片已迁移的键，剩余工具项在 3D 迁移后补齐
            ),
        )
        val byKey = SettingOwnershipLedger.entries.associateBy { it.ownershipKey }
        for ((spec, meta) in expectations) {
            val (expectedKeys, files, mode) = meta
            if (mode == 0) {
                assertEquals(expectedKeys, spec.ownershipKeys)
            } else {
                assertTrue(expectedKeys.all { it in spec.ownershipKeys })
            }
            val pageSources = files.joinToString("\n") { readMain(it) }
            for (item in spec.items) {
                if (item.ownershipKey != null) {
                    val ledger = byKey[item.ownershipKey]
                    assertNotNull("Missing ledger key ${item.ownershipKey}", ledger)
                    ledger!!
                    assertEquals(spec.route.javaClass.simpleName, ledger.canonicalRoute)
                    assertEquals(ledger.foldId, item.target.foldId)
                    assertEquals(ledger.anchorId, item.target.anchorId)
                    assertEquals(ledger.fallbackAnchorId, item.target.fallbackAnchorId)
                    assertEquals(ledger.backingFields, item.backingFields)
                }
                assertTrue("Anchor literal '${item.target.anchorId}' missing in source", pageSources.contains("\"${item.target.anchorId}\""))
                val hits = SettingSearchCatalog.entries.filter { it.id == item.id }
                assertEquals(1, hits.size)
                assertEquals(item.target, hits.single().target)
            }
        }
        // 旧触发页标题与记忆整理预算标题旧入口已被 canonical spec 接替，目录内不重复
        assertEquals(1, SettingSearchCatalog.entries.count { it.title == R.string.memory_trigger_page_title })
        assertEquals(1, SettingSearchCatalog.entries.count { it.title == R.string.setting_memory_consolidation_budget_title })
        assertEquals(1, SettingSearchCatalog.entries.count { it.title == R.string.setting_memory_inject_budget_title })
    }

    @Test
    fun `SPEC 6-3 Memory visibleWhen predicates match actual mode branches for every MemoryTriggerMode`() {
        val byId = settingMemoryPageSpec.items.associateBy { it.id }
        for (mode in MemoryTriggerMode.entries) {
            val settings = Settings(memoryTriggerConfig = MemoryTriggerConfig(mode = mode))
            val idleVisible = mode == MemoryTriggerMode.IDLE
            assertEquals(idleVisible, byId.getValue("memory.trigger_idle_delay").visibleWhen(settings))

            val everyNVisible = mode == MemoryTriggerMode.IDLE || mode == MemoryTriggerMode.EVERY_N_TURNS
            assertEquals(everyNVisible, byId.getValue("memory.trigger_every_n_turns").visibleWhen(settings))

            val turnNVisible = mode == MemoryTriggerMode.TURN_N
            assertEquals(turnNVisible, byId.getValue("memory.trigger_turn").visibleWhen(settings))

            val scheduleVisible = mode in setOf(
                MemoryTriggerMode.ONCE, MemoryTriggerMode.INTERVAL, MemoryTriggerMode.DAILY, MemoryTriggerMode.WEEKLY,
            )
            assertEquals(scheduleVisible, byId.getValue("memory.trigger_schedule").visibleWhen(settings))

            val cronVisible = mode == MemoryTriggerMode.CRON
            assertEquals(cronVisible, byId.getValue("memory.trigger_cron").visibleWhen(settings))
        }

        // 提取子项 visibleWhen 与父开关一致
        for (enabled in listOf(false, true)) {
            val s = Settings().copy(memoryExtraction = Settings().memoryExtraction.copy(enabled = enabled))
            assertEquals(enabled, byId.getValue("memory.extraction_model").visibleWhen(s))
            assertEquals(enabled, byId.getValue("memory.extraction_reuse_cache").visibleWhen(s))
        }
    }

    @Test
    fun `SPEC 6-5 all non-covered legacy entries still keep all legacy keywords`() {
        val covered = (settingMemoryPageSpec.coveredLegacyTitles + settingMemoryPageSpec.items.map { it.title }).toSet()
        val catalogByTitle = SettingSearchCatalog.entries.groupBy { it.title }
        val remainingLegacyBaseline = LegacySearchKeywordsBaseline.entries.filter { it.title !in covered }
        for (legacy in remainingLegacyBaseline) {
            val matches = catalogByTitle[legacy.title].orEmpty().filter { it.route == legacy.route || it.target.route == legacy.route }
            val hit = matches.firstOrNull { entry -> legacy.keywords.all { it in entry.keywords } }
            assertNotNull(
                "Unmigrated legacy entry ${legacy.stableKey} lost or keywords changed prematurely",
                hit,
            )
        }
    }

    @Test
    fun `SPEC 5-4 buildFoldHint never exceeds maxVisible and formats overflow token`() {
        assertEquals("a · b · c +2", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "b", "c", "d", "e")))
        assertEquals("a · b", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "", " ", "b")))
        assertEquals("fb", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(emptyList(), fallback = "fb"))
    }
}
