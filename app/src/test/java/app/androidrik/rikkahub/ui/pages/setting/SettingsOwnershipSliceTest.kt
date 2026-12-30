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
import org.junit.Assert.assertNull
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
            settingModelPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingModels" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelTaskFoldSections.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelOcrFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelCompressFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelRetryFoldSection.kt",
                ),
                0,
            ),
            typographyPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingAppearanceTypography" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelCardScaleFoldSection.kt",
                ),
                0,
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
        val covered = canonicalSettingPageSpecs
            .flatMap { it.coveredLegacyTitles + it.items.map { item -> item.title } }
            .toSet()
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
    fun `SPEC 6-5 model slice covered legacy titles are retired from duplicate results and keywords migrate losslessly`() {
        val coveredTitles = (settingModelPageSpec.coveredLegacyTitles + settingModelPageSpec.items.map { it.title }).toSet()
        for (legacy in LegacySearchKeywordsBaseline.entries.filter { it.title in coveredTitles }) {
            for (kw in legacy.keywords) {
                assertTrue(
                    "Keyword '$kw' of covered legacy ${legacy.stableKey} missing from settingModelPageSpec keywords",
                    settingModelPageSpec.items.any { item -> kw in item.keywords },
                )
            }
            // 非显式覆盖旧标题（子行标题承接者）在目录里由 canonical SettingModels 条目接替且不重复
            if (legacy.title !in settingModelPageSpec.coveredLegacyTitles) {
                val byTitle = SettingSearchCatalog.entries.filter { it.title == legacy.title }
                assertTrue("Covered legacy title missing in catalog: ${legacy.stableKey}", byTitle.isNotEmpty())
                assertTrue(byTitle.all { it.target.route == app.androidrik.rikkahub.Screen.SettingModels })
            }
        }
        // 幽灵「撞输出上限时自动续写」旧错路由记录退出结果，关键词由真实 Switch 行承接
        assertTrue(SettingSearchCatalog.entries.none { it.title == R.string.setting_retry_auto_continue_title })
        assertTrue(SettingSearchCatalog.entries.none { it.title == R.string.setting_generation_behavior_title })
    }

    @Test
    fun `SPEC 6-3 model page visibleWhen matches condition branches and reveal never mutates Settings`() {
        val byId = settingModelPageSpec.items.associateBy { it.id }
        for (autoTitle in listOf(false, true)) {
            val s = Settings(enableAutoTitle = autoTitle)
            assertEquals(autoTitle, byId.getValue("model.title_model").visibleWhen(s))
        }
        for (sug in listOf(false, true)) {
            val s = Settings(enableSuggestion = sug)
            assertEquals(sug, byId.getValue("model.suggestion_model").visibleWhen(s))
        }
        for (pure in listOf(false, true)) {
            val s = Settings(pureRequestEnabled = pure)
            assertEquals(pure, byId.getValue("model.pure_request_keep_tools").visibleWhen(s))
        }
        for (retryEnabled in listOf(false, true)) {
            val s = Settings(retrySetting = Settings().retrySetting.copy(enabled = retryEnabled))
            for (child in listOf("model.retry.delays", "model.retry.keep_partial", "model.retry.after_partial", "model.retry.partial_min_chars")) {
                assertEquals(retryEnabled, byId.getValue(child).visibleWhen(s))
            }
            assertTrue(byId.getValue("model.retry.first_chunk_timeout").visibleWhen(s))
            assertTrue(byId.getValue("model.retry.auto_continue_length").visibleWhen(s))
        }
        for (backend in listOf(app.androidrik.rikkahub.data.datastore.OcrBackend.MODEL, app.androidrik.rikkahub.data.datastore.OcrBackend.DEEPSEEK)) {
            val s = Settings(ocrBackend = backend)
            val deepseekVisible = backend == app.androidrik.rikkahub.data.datastore.OcrBackend.DEEPSEEK
            for (key in listOf(
                "model.ocr.deepseek_purpose", "model.ocr.deepseek_include_layout", "model.ocr.deepseek_provider",
                "model.ocr.deepseek_base_url", "model.ocr.deepseek_max_pages",
            )) {
                assertEquals(deepseekVisible, byId.getValue(key).visibleWhen(s))
            }
            assertTrue(byId.getValue("model.ocr.backend").visibleWhen(s))
        }

        val states = listOf(
            Settings(),
            Settings(enableAutoTitle = true, enableSuggestion = true, pureRequestEnabled = true),
            Settings(ocrBackend = app.androidrik.rikkahub.data.datastore.OcrBackend.DEEPSEEK),
        )
        for (s in states) {
            for (item in settingModelPageSpec.items) {
                val before = s
                val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
                    s, settingModelPageSpec, item.target,
                )
                assertTrue("Expected Execute for ${item.id}", decision is app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute)
                decision as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
                assertEquals("Settings must not be mutated by reveal", before, s)
                assertEquals(item.target.foldId, decision.toExpandFold)
                if (item.visibleWhen(s)) {
                    assertEquals(item.target.anchorId, decision.primaryAnchorId)
                    assertNull(decision.fallbackReason)
                } else {
                    assertEquals(item.target.fallbackAnchorId, decision.primaryAnchorId)
                    assertTrue(decision.fallbackReason == "parent_disabled" || decision.fallbackReason == "condition_not_visible")
                }
            }
        }
    }

    @Test
    fun `SPEC 2-4 and 6-6 legacy model advancedSection and UI_CODE_DISPLAY entries resolve to real folds and anchors`() {
        val channel = app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchRevealChannel()
        val stack = mutableListOf<androidx.navigation3.runtime.NavKey>(app.androidrik.rikkahub.Screen.Setting)
        val nav = app.androidrik.rikkahub.ui.context.Navigator(stack)

        val legacyModelTagged = app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchIndex.entries.filter {
            it.advancedSection == app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_OCR_BACKEND ||
                it.advancedSection == app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE
        }
        assertEquals(2, legacyModelTagged.size)
        for (legacy in legacyModelTagged) {
            app.androidrik.rikkahub.ui.pages.setting.search.openSettingSearchResult(
                navController = nav,
                currentRoute = app.androidrik.rikkahub.Screen.Setting,
                target = legacy.target,
                channel = channel,
            )
            val requested = channel.pending.value!!.target
            assertEquals(app.androidrik.rikkahub.Screen.SettingModels, requested.route)
            assertEquals(app.androidrik.rikkahub.Screen.SettingModels, stack.last())
            val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
                Settings(), settingModelPageSpec, requested,
            ) as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
            assertNull(decision.fallbackReason)
            when (legacy.advancedSection) {
                app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_OCR_BACKEND -> {
                    assertEquals("model.ocr", decision.toExpandFold)
                    assertEquals("model.ocr.backend", decision.primaryAnchorId)
                }
                else -> {
                    assertEquals("model.compress_context", decision.toExpandFold)
                    assertEquals("model.context_length_override", decision.primaryAnchorId)
                }
            }
            // 幂等：二次归一结果不变
            assertEquals(
                requested,
                app.androidrik.rikkahub.ui.pages.setting.search.LegacyRevealRouteMap.resolveEntryTarget(requested),
            )
        }

        // 字体页未迁移的代码显示折叠 legacy 条目仍能展开并命中折叠头锚点（不被部分 PageSpec 截断到页首）
        val codeLegacy = app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchIndex.entries.filter {
            it.route == app.androidrik.rikkahub.Screen.SettingAppearanceTypography &&
                it.advancedSection == app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY
        }
        assertTrue(codeLegacy.isNotEmpty())
        for (legacy in codeLegacy) {
            val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
                Settings(), typographyPageSpec, legacy.target,
            ) as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
            assertEquals(
                app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY,
                decision.toExpandFold,
            )
            assertEquals(
                app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY,
                decision.primaryAnchorId,
            )
            assertNull(decision.fallbackReason)
        }
    }

    @Test
    fun `SPEC 5-4 buildFoldHint never exceeds maxVisible and formats overflow token`() {
        assertEquals("a · b · c +2", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "b", "c", "d", "e")))
        assertEquals("a · b", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "", " ", "b")))
        assertEquals("fb", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(emptyList(), fallback = "fb"))
    }
}
