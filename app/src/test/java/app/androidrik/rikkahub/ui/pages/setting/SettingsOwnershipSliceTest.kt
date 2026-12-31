package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.MemoryTriggerConfig
import app.androidrik.rikkahub.data.ai.MemoryTriggerMode
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.pages.setting.search.LegacySearchKeywordsBaseline
import app.androidrik.rikkahub.ui.pages.setting.search.LegacySearchMigrationMap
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

    @Test
    fun `moved controls only commit their own fields even when a previous edit is still pending`() {
        val pages = listOf(
            "extensions/ExtensionsPage.kt",
            "setting/ToolAutomationFoldSections.kt",
            "setting/SettingMemoryPage.kt",
            "setting/SettingModelPage.kt",
            "setting/ModelTaskFoldSections.kt",
            "setting/ModelCompressFoldSection.kt",
        )
        val staleWrite = Regex("""vm\.updateSettings\s*\(\s*settings\.copy\s*\(""")
        for (page in pages) {
            val source = readMain("app/androidrik/rikkahub/ui/pages/$page")
            assertFalse("Stale whole-settings write in $page", staleWrite.containsMatchIn(source))
        }
    }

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
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "Extensions" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/extensions/ExtensionsPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ToolAutomationFoldSections.kt",
                ),
                0,
            ),
            settingModelPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingModels" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelTaskFoldSections.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelOcrFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelCompressFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelRetryFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/SettingModelPageSpec.kt",
                ),
                0,
            ),
            appSystemPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingPreferences" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/SystemNotificationKeepaliveSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/components/AppLockSettingGroup.kt",
                ),
                0,
            ),
            typographyPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingAppearanceTypography" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ModelCardScaleFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/SettingTypographyPageSpec.kt",
                ),
                0,
            ),
            chatInputPageSpec to Triple(
                SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingPreferencesGeneral" }.map { it.ownershipKey }.toSet(),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/GeneralPageSections.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/ChatInputPageSpec.kt",
                ),
                0,
            ),
            appearanceMessagePageSpec to Triple(
                setOf("appearance.generation_size_animation", "appearance.app_icon_loading_indicator", "appearance.generation_haptic_effect"),
                listOf(
                    "app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceMessagePage.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/AppearanceGenerationMotionFoldSection.kt",
                    "app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceMessagePageSpec.kt",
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
    fun `SPEC 6-5 every mapped legacy baseline entry keeps all keywords in canonical target`() {
        val baselineByKey = LegacySearchKeywordsBaseline.entries.associateBy { it.stableKey }
        val itemsById = canonicalSettingPageSpecs.flatMap { it.items }.associateBy { it.id }
        assertEquals(baselineByKey.size, LegacySearchMigrationMap.mapping.size + LegacySearchMigrationMap.retiredWithReasons.size)
        for ((sk, targetId) in LegacySearchMigrationMap.mapping) {
            val legacy = baselineByKey.getValue(sk)
            val item = itemsById[targetId]
            assertNotNull("Mapped target item missing: $targetId for $sk", item)
            item!!
            for (kw in legacy.keywords) {
                assertTrue("Keyword '$kw' of $sk missing from target $targetId", kw in item.keywords)
            }
            assertEquals(1, SettingSearchCatalog.entries.count { it.id == targetId })
        }
    }

    @Test
    fun `SPEC 6-5 model slice legacy entries map to canonical model items and ghosts are absent`() {
        val modelItemIds = settingModelPageSpec.items.map { it.id }.toSet()
        val modelTargets = LegacySearchMigrationMap.mapping.filterValues { it in modelItemIds }
        assertTrue(modelTargets.isNotEmpty())
        val itemsById = settingModelPageSpec.items.associateBy { it.id }
        val baselineByKey = LegacySearchKeywordsBaseline.entries.associateBy { it.stableKey }
        for ((sk, targetId) in modelTargets) {
            val legacy = baselineByKey.getValue(sk)
            val item = itemsById.getValue(targetId)
            for (kw in legacy.keywords) {
                assertTrue("Keyword '$kw' of $sk missing from $targetId", kw in item.keywords)
            }
            val hits = SettingSearchCatalog.entries.filter { it.id == targetId }
            assertEquals(1, hits.size)
            assertTrue(hits.single().target.route == app.androidrik.rikkahub.Screen.SettingModels)
        }
        // 幽灵「撞输出上限时自动续写」与旧分组标题「生成行为」不作为旧标题残留，关键词由真实行承接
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
    fun `SPEC 2-4 and 6-6 legacy model fold aliases and UI_CODE_DISPLAY resolve to real folds and anchors`() {
        val channel = app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchRevealChannel()
        val stack = mutableListOf<androidx.navigation3.runtime.NavKey>(app.androidrik.rikkahub.Screen.Setting)
        val nav = app.androidrik.rikkahub.ui.context.Navigator(stack)

        val legacySections = listOf(
            app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_OCR_BACKEND,
            app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE,
        )
        for (section in legacySections) {
            val legacyTarget = app.androidrik.rikkahub.ui.pages.setting.search.LegacyRevealRouteMap.resolve(
                app.androidrik.rikkahub.Screen.SettingModels, section,
            )
            app.androidrik.rikkahub.ui.pages.setting.search.openSettingSearchResult(
                navController = nav,
                currentRoute = app.androidrik.rikkahub.Screen.Setting,
                target = legacyTarget,
                channel = channel,
            )
            val requested = channel.pending.value!!.target
            assertEquals(app.androidrik.rikkahub.Screen.SettingModels, requested.route)
            assertEquals(app.androidrik.rikkahub.Screen.SettingModels, stack.last())
            val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
                Settings(), settingModelPageSpec, requested,
            ) as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
            assertNull(decision.fallbackReason)
            when (section) {
                app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.MODEL_OCR_BACKEND -> {
                    assertEquals("model.ocr", decision.toExpandFold)
                    assertEquals("model.ocr.backend", decision.primaryAnchorId)
                }
                else -> {
                    assertEquals("model.compress_context", decision.toExpandFold)
                    assertEquals("model.context_length_override", decision.primaryAnchorId)
                }
            }
            assertEquals(
                requested,
                app.androidrik.rikkahub.ui.pages.setting.search.LegacyRevealRouteMap.resolveEntryTarget(requested),
            )
        }

        // 字体页代码显示折叠 legacy 别名仍能展开并命中折叠头锚点
        val codeTarget = app.androidrik.rikkahub.ui.pages.setting.search.LegacyRevealRouteMap.resolve(
            app.androidrik.rikkahub.Screen.SettingPreferencesUI,
            app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY,
        )
        assertEquals(app.androidrik.rikkahub.Screen.SettingAppearanceTypography, codeTarget.route)
        val codeDecision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
            Settings(), typographyPageSpec, codeTarget,
        ) as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
        assertEquals(
            app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY,
            codeDecision.toExpandFold,
        )
        assertEquals(
            app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection.UI_CODE_DISPLAY,
            codeDecision.primaryAnchorId,
        )
        assertNull(codeDecision.fallbackReason)
    }

    @Test
    fun `SPEC 2-6 and 6-5 tool automation slice moves legacy titles to Extensions without losing keywords`() {
        val spec = app.androidrik.rikkahub.ui.pages.extensions.extensionsPageSpec
        val movedLegacyTitles = setOf(
            R.string.setting_mcp_page_dynamic_schema_title,
            R.string.setting_tool_context_budget_title,
            R.string.setting_phone_use_speed_title,
            R.string.setting_page_guardrails_loop_guard,
            R.string.setting_page_guardrails_rule_reminder,
            R.string.setting_page_guardrails_rule_reminder_level,
            R.string.setting_page_guardrails_turn_budget_chars,
            R.string.setting_page_guardrails_turn_budget_steps,
            R.string.setting_page_guardrails_phone_use_steps,
            R.string.setting_page_guardrails_subagent_concurrency,
            R.string.setting_page_guardrails_task_duration,
        )
        for (legacy in LegacySearchKeywordsBaseline.entries.filter { it.title in movedLegacyTitles }) {
            val entries = SettingSearchCatalog.entries.filter { it.title == legacy.title }
            assertTrue("Moved legacy title missing in catalog: ${legacy.stableKey}", entries.isNotEmpty())
            assertTrue(
                "Moved legacy title still points to old route: ${legacy.stableKey}",
                entries.all { it.target.route == app.androidrik.rikkahub.Screen.Extensions },
            )
            for (kw in legacy.keywords) {
                assertTrue(
                    "Keyword '$kw' of ${legacy.stableKey} missing from extensionsPageSpec",
                    spec.items.any { it.keywords.contains(kw) },
                )
            }
        }

        // MCP 页只留非 Switch 摘要跳转行，原 2 个全局加载 Switch 不在 MCP 页挂载
        val mcpSrc = readMain("app/androidrik/rikkahub/ui/pages/setting/SettingMcpPage.kt")
        assertTrue(mcpSrc.contains("item(key = \"tool_loading_policy_link\")"))
        assertFalse(mcpSrc.contains("mcp-dynamic-toggle"))
        assertFalse(mcpSrc.contains("native-deferred-tools-toggle"))
        assertFalse(mcpSrc.contains("checked = settings.mcpDynamicSchemaLoading"))
        assertFalse(mcpSrc.contains("checked = settings.nativeDeferredToolLoading"))
    }

    @Test
    fun `SPEC 6-3 tool spec visibleWhen matches conditions and reveal never mutates Settings`() {
        val spec = app.androidrik.rikkahub.ui.pages.extensions.extensionsPageSpec
        val byId = spec.items.associateBy { it.id }
        for (deferred in listOf(false, true)) {
            val s = Settings(nativeDeferredToolLoading = deferred)
            assertEquals(deferred, byId.getValue("tools.deferred_scopes").visibleWhen(s))
        }
        for (loop in listOf(false, true)) {
            val s = Settings(loopGuardEnabled = loop)
            assertEquals(loop, byId.getValue("tools.loop_guard_repeat_limit").visibleWhen(s))
            assertEquals(loop, byId.getValue("tools.loop_guard_failure_limit").visibleWhen(s))
            assertTrue(byId.getValue("tools.loop_guard_sensitivity").visibleWhen(s))
        }
        val states = listOf(
            Settings(),
            Settings(nativeDeferredToolLoading = true, loopGuardEnabled = true),
        )
        for (s in states) {
            for (item in spec.items) {
                val before = s
                val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(s, spec, item.target)
                    as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
                assertEquals(before, s)
                if (item.visibleWhen(s)) {
                    assertEquals(item.target.anchorId, decision.primaryAnchorId)
                    assertEquals(item.target.foldId, decision.toExpandFold)
                } else {
                    assertEquals(item.target.fallbackAnchorId, decision.primaryAnchorId)
                }
            }
        }
    }

    @Test
    fun `SPEC 2-3 app system slice retires legacy notification alias results and preserves keywords and reveal`() {
        // 旧 SettingPreferencesNotification 代理路由不再出现在目录结果 target 中（原通知页 3 条目 + 组标题均被承接）
        assertFalse(SettingSearchCatalog.entries.any { it.target.route == app.androidrik.rikkahub.Screen.SettingPreferencesNotification })
        // 应用锁从常规页迁入应用与系统：旧 app_lock_title 不残留在 SettingPreferencesGeneral
        assertTrue(SettingSearchCatalog.entries.none { it.title == R.string.app_lock_title })

        val legacyAppLock = LegacySearchKeywordsBaseline.entries.first { it.title == R.string.app_lock_title }
        for (kw in legacyAppLock.keywords) {
            assertTrue(appSystemPageSpec.items.any { kw in it.keywords })
        }
        val legacyNotifGroup = LegacySearchKeywordsBaseline.entries.first { it.title == R.string.setting_page_preferences_notification }
        for (kw in legacyNotifGroup.keywords) {
            assertTrue(appSystemPageSpec.items.any { kw in it.keywords })
        }

        val activeLock = app.androidrik.rikkahub.security.AppLockSetting(enabled = true, pinHash = "hash", pinSalt = "salt")
        val sOn = Settings(
            appLock = activeLock,
            displaySetting = Settings().displaySetting.copy(enableNotificationOnMessageGeneration = true),
        )
        val sOff = Settings()
        val byId = appSystemPageSpec.items.associateBy { it.id }
        assertFalse(byId.getValue("system.app_lock_timeout").visibleWhen(sOff))
        assertTrue(byId.getValue("system.app_lock_timeout").visibleWhen(sOn))
        assertFalse(byId.getValue("system.live_update_notification").visibleWhen(sOff))
        assertTrue(byId.getValue("system.live_update_notification").visibleWhen(sOn))

        for (s in listOf(sOff, sOn)) {
            for (item in appSystemPageSpec.items) {
                val before = s
                val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(s, appSystemPageSpec, item.target)
                    as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
                assertEquals(before, s)
                if (item.visibleWhen(s)) {
                    assertEquals(item.target.anchorId, decision.primaryAnchorId)
                } else {
                    assertEquals(item.target.fallbackAnchorId, decision.primaryAnchorId)
                }
            }
        }
    }

    @Test
    fun `SPEC 2-2 chat input and generation motion slices preserve keywords visibility and pure reveal`() {
        // 1) chatInputPageSpec ownershipKeys 覆盖台账 15 键；items 仅含 searchableInGlobal=true 的 14 键
        val generalLedger = SettingOwnershipLedger.entries.filter { it.canonicalRoute == "SettingPreferencesGeneral" }
        assertEquals(15, generalLedger.size)
        assertEquals(generalLedger.map { it.ownershipKey }.toSet(), chatInputPageSpec.ownershipKeys)
        val searchableLedgerKeys = generalLedger.filter { it.searchableInGlobal }.map { it.ownershipKey }.toSet()
        assertEquals(searchableLedgerKeys, chatInputPageSpec.items.mapNotNull { it.ownershipKey }.toSet())
        assertFalse(searchableLedgerKeys.contains("chat.im_mode_link"))
        assertTrue("chat.im_mode_link" in chatInputPageSpec.anchorIds)
        // im_mode_link 锚点若被直接定位仍可展开 chat.input_mode_shell 并落链接行（不修改 Settings）
        val linkDecision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(
            Settings(),
            chatInputPageSpec,
            app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination(
                route = app.androidrik.rikkahub.Screen.SettingPreferencesGeneral,
                foldId = "chat.input_mode_shell",
                anchorId = "chat.im_mode_link",
                fallbackAnchorId = "SettingPreferencesGeneral.top",
            ),
        ) as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
        assertEquals("chat.im_mode_link", linkDecision.primaryAnchorId)
        assertEquals("chat.input_mode_shell", linkDecision.toExpandFold)

        // 2) 从 SettingAppearanceInteraction 迁入的圆环交互/双击旧标题，目录接替为聊天与输入折叠且不丢关键词
        for (legacyTitle in listOf(
            R.string.setting_display_page_chat_input_interaction_mode_title,
            R.string.setting_display_page_hub_ring_double_tap_title,
        )) {
            val legacy = LegacySearchKeywordsBaseline.entries.first { it.title == legacyTitle }
            for (kw in legacy.keywords) {
                assertTrue("Missing keyword $kw from $legacyTitle", chatInputPageSpec.items.any { kw in it.keywords })
            }
            val hits = SettingSearchCatalog.entries.filter { it.title == legacyTitle }
            assertEquals(1, hits.size)
            assertEquals(app.androidrik.rikkahub.Screen.SettingPreferencesGeneral, hits.single().target.route)
            assertEquals("chat.input_mode_shell", hits.single().target.foldId)
        }

        // 3) 生成动效 3 项中已有 legacy 条目的两项由消息外观页接替；常规页不再残留它们的路由
        for (legacyTitle in listOf(
            R.string.setting_display_page_use_app_icon_style_loading_indicator_title,
            R.string.setting_display_page_enable_message_generation_haptic_effect_title,
        )) {
            val legacy = LegacySearchKeywordsBaseline.entries.first { it.title == legacyTitle }
            for (kw in legacy.keywords) {
                assertTrue("Missing keyword $kw", appearanceMessagePageSpec.items.any { kw in it.keywords })
            }
            val hits = SettingSearchCatalog.entries.filter { it.title == legacyTitle }
            assertEquals(1, hits.size)
            assertEquals(app.androidrik.rikkahub.Screen.SettingAppearanceMessage, hits.single().target.route)
            assertEquals("appearance.generation_motion", hits.single().target.foldId)
        }
        // 常规页路由的目录结果严格等于 chatInputPageSpec 的 canonical items（无 legacy 残留或翻倍）
        val generalCatalogIds = SettingSearchCatalog.entries
            .filter { it.target.route == app.androidrik.rikkahub.Screen.SettingPreferencesGeneral }
            .map { it.id }
            .toSet()
        assertEquals(chatInputPageSpec.items.map { it.id }.toSet(), generalCatalogIds)

        // 4) 旧「常规」页面标题退役，「聊天与输入」页级条目承接 通用/general，保活/护栏关键词仍可在全局目录搜到
        assertTrue(SettingSearchCatalog.entries.none { it.title == R.string.setting_page_preferences_general })
        val overviewHits = SettingSearchCatalog.entries.filter { it.title == R.string.setting_chat_input_title }
        assertEquals(1, overviewHits.size)
        assertEquals(app.androidrik.rikkahub.Screen.SettingPreferencesGeneral, overviewHits.single().target.route)
        val allCanonicalKeywords = canonicalSettingPageSpecs.flatMap { spec -> spec.items.flatMap { it.keywords } }.toSet()
        assertTrue("通用" in allCanonicalKeywords)
        assertTrue("general" in allCanonicalKeywords)
        assertTrue("保活" in allCanonicalKeywords)
        assertTrue("护栏" in allCanonicalKeywords)

        // 5) visibleWhen 与实际条件分支一致 + 两种 Settings 夹具下 reveal 纯函数（不改 Settings、落点正确）
        val byId = chatInputPageSpec.items.associateBy { it.id }
        for (flag in listOf(false, true)) {
            val s1 = Settings(displaySetting = Settings().displaySetting.copy(showMessageJumper = flag))
            assertEquals(flag, byId.getValue("chat.message_jumper_on_left").visibleWhen(s1))
            val s2 = Settings(displaySetting = Settings().displaySetting.copy(pasteLongTextAsFile = flag))
            assertEquals(flag, byId.getValue("chat.paste_long_text_threshold").visibleWhen(s2))
            val s3 = Settings(displaySetting = Settings().displaySetting.copy(enableVolumeKeyScroll = flag))
            assertEquals(flag, byId.getValue("chat.volume_key_scroll_ratio").visibleWhen(s3))
            val s4 = Settings(
                displaySetting = Settings().displaySetting.copy(
                    chatInputInteractionMode = if (flag) app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode.HUB_RING
                    else app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode.STANDARD,
                )
            )
            assertEquals(flag, byId.getValue("chat.hub_ring_double_tap").visibleWhen(s4))
        }

        val states = listOf(
            Settings(),
            Settings(
                displaySetting = Settings().displaySetting.copy(
                    showMessageJumper = true,
                    pasteLongTextAsFile = true,
                    enableVolumeKeyScroll = true,
                    chatInputInteractionMode = app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode.HUB_RING,
                ),
            ),
        )
        for (spec in listOf(chatInputPageSpec, appearanceMessagePageSpec)) {
            for (s in states) {
                for (item in spec.items) {
                    val before = s
                    val decision = app.androidrik.rikkahub.ui.pages.setting.search.resolveSettingRevealTarget(s, spec, item.target)
                        as app.androidrik.rikkahub.ui.pages.setting.search.SettingRevealDecision.Execute
                    assertEquals(before, s)
                    if (item.visibleWhen(s)) {
                        assertEquals(item.target.anchorId, decision.primaryAnchorId)
                        assertEquals(item.target.foldId, decision.toExpandFold)
                        assertNull(decision.fallbackReason)
                    } else {
                        assertEquals(item.target.fallbackAnchorId, decision.primaryAnchorId)
                        assertNotNull(decision.fallbackReason)
                    }
                }
            }
        }
    }

    @Test
    fun `SPEC 5-4 buildFoldHint never exceeds maxVisible and formats overflow token`() {
        assertEquals("a · b · c +2", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "b", "c", "d", "e")))
        assertEquals("a · b", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(listOf("a", "", " ", "b")))
        assertEquals("fb", app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint(emptyList(), fallback = "fb"))
    }
}
