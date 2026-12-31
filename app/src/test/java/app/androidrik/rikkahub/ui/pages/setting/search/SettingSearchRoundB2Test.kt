package app.androidrik.rikkahub.ui.pages.setting.search

import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SPEC IA-RoundA §6.3 / §6.5 / §6.6 / §6.7 / §6.8 / §6.10：B2 搜索底座纯 JVM 测试矩阵。 */
class SettingSearchRoundB2Test {

    private fun itemTarget(route: Screen, fold: String? = null, anchor: String): SettingDestination =
        SettingDestination(route = route, foldId = fold, anchorId = anchor, fallbackAnchorId = "$anchor.parent")

    // ------------------------------------------------------------------
    // 通道 token 生命周期
    // ------------------------------------------------------------------

    @Test
    fun `SPEC 6-6 consecutive requests produce distinct tokens and late complete cannot clear newer request`() {
        val channel = SettingSearchRevealChannel()
        val t = SettingDestination(Screen.SettingModels, foldId = "model.ocr", anchorId = "a", fallbackAnchorId = "b")
        channel.request(t)
        val r1 = channel.pending.value!!
        channel.request(t)
        val r2 = channel.pending.value!!
        assertNotEquals(r1.token, r2.token)

        // A 协程迟到 complete(A) 清不掉 B
        channel.complete(r1.token)
        assertEquals(r2.token, channel.pending.value?.token)

        channel.complete(r2.token)
        assertNull(channel.pending.value)
    }

    @Test
    fun `SPEC 6-6 LegacyRevealRouteMap resolves legacy routes acyclically and idempotently`() {
        val glass = LegacyRevealRouteMap.resolve(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_GLASS)
        assertEquals(Screen.SettingAppearanceInteraction, glass.route)
        assertEquals(SettingAdvancedSection.UI_GLASS, glass.foldId)

        val code = LegacyRevealRouteMap.resolve(Screen.SettingPreferencesUI, SettingAdvancedSection.UI_CODE_DISPLAY)
        assertEquals(Screen.SettingAppearanceTypography, code.route)
        assertEquals(SettingAdvancedSection.UI_CODE_DISPLAY, code.foldId)

        val plain = LegacyRevealRouteMap.resolve(Screen.SettingPreferencesUI, null)
        assertEquals(Screen.SettingAppearance, plain.route)

        // 幂等 & 落点均非 legacyAliasRoutes（对 UI 兼容路由的映射）
        for (t in listOf(glass, code, plain)) {
            assertFalse(t.route in legacyAliasRoutes)
            assertEquals(t, LegacyRevealRouteMap.resolveEntryTarget(t))
        }

        // canonical 目录全部条目 target anchor 非空且落在已纳入 canonical spec 的路由
        for (entry in SettingSearchCatalog.entries) {
            assertTrue(entry.target.anchorId.isNotBlank())
            assertTrue(entry.target.fallbackAnchorId.isNotBlank())
            assertFalse(entry.target.route in legacyAliasRoutes)
            assertTrue(canonicalSettingPageSpecs.any { it.route == entry.target.route })
        }
    }

    // ------------------------------------------------------------------
    // 统一跳转入口（Navigator 直接包装 MutableList，纯 JVM 验证栈变化）
    // ------------------------------------------------------------------

    @Test
    fun `SPEC 6-6 openSettingSearchResult navigates cross-route but does not re-push same route`() {
        val channel = SettingSearchRevealChannel()
        val stack = mutableListOf<NavKey>(Screen.Setting, Screen.SettingAppearance)
        val nav = Navigator(stack)
        val dest = SettingDestination(Screen.SettingAppearance, foldId = "x", anchorId = "x", fallbackAnchorId = "top")
        var cleared = 0

        // 当前已在 SettingAppearance：不重复 push
        openSettingSearchResult(nav, Screen.SettingAppearance, dest, clearInlineQuery = { cleared++ }, channel = channel)
        assertEquals(2, stack.size)
        assertEquals(1, cleared)
        assertEquals(dest, channel.pending.value?.target)

        // 当前在首页 Setting：push 一次目标路由并清内联查询
        stack.clear()
        stack.add(Screen.Setting)
        openSettingSearchResult(nav, Screen.Setting, dest, clearInlineQuery = { cleared++ }, channel = channel)
        assertEquals(listOf(Screen.Setting, Screen.SettingAppearance), stack)
        assertEquals(2, cleared)
        assertNotNull(channel.pending.value)
    }

    @Test
    fun `SPEC 2-8 openSettingSearchResult converts SettingPreferencesUI source target to canonical route`() {
        val channel = SettingSearchRevealChannel()
        val stack = mutableListOf<NavKey>(Screen.Setting)
        val nav = Navigator(stack)
        val legacyUiTarget = SettingDestination(
            route = Screen.SettingPreferencesUI,
            foldId = SettingAdvancedSection.UI_GLASS,
            anchorId = SettingAdvancedSection.UI_GLASS,
            fallbackAnchorId = "top",
        )
        openSettingSearchResult(nav, Screen.Setting, legacyUiTarget, channel = channel)
        assertEquals(listOf(Screen.Setting, Screen.SettingAppearanceInteraction), stack)
        assertEquals(Screen.SettingAppearanceInteraction, channel.pending.value?.target?.route)
    }

    // ------------------------------------------------------------------
    // PageSpec 校验与纯解析（visibleWhen 主/兜底、Tab/fold 合法性、Settings 不变）
    // ------------------------------------------------------------------

    private fun samplePageSpec(): SettingPageSpec {
        val fold = "chat.reading_details"
        return SettingPageSpec(
            route = Screen.SettingPreferencesGeneral,
            pageTitleRes = R.string.setting_page_preferences_general,
            folds = setOf(fold),
            anchorIds = setOf("parent.switch", "child.threshold", "top.row", "child.in_fold"),
            pageTopAnchorId = "top.row",
            items = listOf(
                SettingItemSpec(
                    id = "chat.paste",
                    title = R.string.setting_display_page_paste_long_text_as_file_title,
                    target = SettingDestination(
                        route = Screen.SettingPreferencesGeneral,
                        anchorId = "parent.switch",
                        fallbackAnchorId = "top.row",
                    ),
                    backingFields = setOf("DisplaySetting.pasteLongTextAsFile"),
                ),
                SettingItemSpec(
                    id = "chat.paste_threshold",
                    title = R.string.setting_display_page_paste_long_text_threshold_title,
                    target = SettingDestination(
                        route = Screen.SettingPreferencesGeneral,
                        anchorId = "child.threshold",
                        fallbackAnchorId = "parent.switch",
                    ),
                    backingFields = setOf("DisplaySetting.pasteLongTextThreshold"),
                    visibleWhen = { it.displaySetting.pasteLongTextAsFile },
                    parentSwitchTitle = R.string.setting_display_page_paste_long_text_as_file_title,
                ),
                SettingItemSpec(
                    id = "chat.in_fold_item",
                    title = R.string.setting_display_page_volume_key_scroll_title,
                    target = SettingDestination(
                        route = Screen.SettingPreferencesGeneral,
                        foldId = fold,
                        anchorId = "child.in_fold",
                        fallbackAnchorId = "top.row",
                    ),
                    backingFields = setOf("DisplaySetting.enableVolumeKeyScroll"),
                ),
            ),
            ownershipKeys = setOf("chat.paste_long_text_as_file", "chat.paste_long_text_threshold", "chat.volume_key_scroll"),
        )
    }

    @Test
    fun `SPEC 6-3 tab enum indices are explicit and independent of ordering`() {
        assertEquals(listOf(0, 1, 2), MediaTab.entries.map { it.index })
        assertEquals(MediaTab.SPEECH.index, 2)
        assertEquals(MediaTab.ASSET_STORAGE.index, 1)
        assertEquals(StorageTab.FILES.index, 0)
        assertEquals(StorageTab.CACHE.index, 1)
        assertEquals(listOf(0, 1), StorageTab.entries.map { it.index })
    }

    @Test
    fun `SPEC 6-10 resolveSettingRevealTarget handles wrong route, parent switch off and invalid fold without mutating Settings`() {
        val spec = samplePageSpec()
        val sOff = Settings(displaySetting = DisplaySetting(pasteLongTextAsFile = false))
        val sOn = Settings(displaySetting = DisplaySetting(pasteLongTextAsFile = true))

        // 错页不消费
        val wrongRoute = resolveSettingRevealTarget(sOff, spec, itemTarget(Screen.SettingModels, anchor = "child.threshold"))
        assertTrue(wrongRoute is SettingRevealDecision.Ignore)

        // 父开关关：落父开关锚点、不自动开父开关、Settings 快照完全相等
        val before = sOff
        val offDecision = resolveSettingRevealTarget(sOff, spec, spec.items[1].target)
        assertTrue(offDecision is SettingRevealDecision.Execute)
        offDecision as SettingRevealDecision.Execute
        assertEquals("parent.switch", offDecision.primaryAnchorId)
        assertEquals(R.string.setting_display_page_paste_long_text_as_file_title, offDecision.parentSwitchTitle)
        assertEquals("parent_disabled", offDecision.fallbackReason)
        assertEquals(before, sOff)
        assertFalse(sOff.displaySetting.pasteLongTextAsFile)

        // 父开关开：落主锚点
        val onDecision = resolveSettingRevealTarget(sOn, spec, spec.items[1].target)
        assertTrue(onDecision is SettingRevealDecision.Execute)
        onDecision as SettingRevealDecision.Execute
        assertEquals("child.threshold", onDecision.primaryAnchorId)
        assertNull(onDecision.fallbackReason)

        // 非法 foldId：不展开非法 fold，落兜底锚点
        val badFoldTarget = spec.items[2].target.copy(foldId = "not.registered.fold", fallbackAnchorId = "top.row")
        val badFold = resolveSettingRevealTarget(sOn, spec, badFoldTarget) as SettingRevealDecision.Execute
        assertNull(badFold.toExpandFold)
        assertEquals("top.row", badFold.primaryAnchorId)
        assertEquals("unsupported_tab_or_fold", badFold.fallbackReason)

        // 合法折叠项：展开声明的 fold 并落主锚点
        val foldDecision = resolveSettingRevealTarget(sOn, spec, spec.items[2].target) as SettingRevealDecision.Execute
        assertEquals("chat.reading_details", foldDecision.toExpandFold)
        assertEquals("child.in_fold", foldDecision.primaryAnchorId)
    }

    @Test
    fun `SPEC 6-10 validateSettingCatalogSpecs catches legacy routes duplicate ids fields tabs folds anchors`() {
        val spec = samplePageSpec()
        assertEquals(emptyList<String>(), validateSettingCatalogSpecs(listOf(spec)))

        // 合法第二页：ownershipKeys 不重复、字段不重复
        val second = SettingPageSpec(
            route = Screen.SettingModels,
            pageTitleRes = R.string.setting_model_page_title,
            items = listOf(
                SettingItemSpec(
                    id = "model.chat",
                    title = R.string.setting_model_page_chat_model,
                    target = SettingDestination(Screen.SettingModels, anchorId = "model.chat", fallbackAnchorId = "top"),
                    backingFields = setOf("Settings.chatModelId"),
                )
            ),
            anchorIds = setOf("model.chat", "top"),
            ownershipKeys = setOf("model.chat_model"),
        )
        assertEquals(emptyList<String>(), validateSettingCatalogSpecs(listOf(spec, second)))

        // legacy 路由
        val legacySpec = spec.copy(route = Screen.SettingStorage)
        assertTrue(validateSettingCatalogSpecs(listOf(legacySpec)).isNotEmpty())

        // backingFields 跨条目重复 + id 重复 + fold 未声明
        val badItems = spec.copy(
            items = listOf(
                spec.items[0],
                spec.items[0].copy(backingFields = setOf("DisplaySetting.pasteLongTextAsFile")),
            )
        )
        val errs = validateSettingCatalogSpecs(listOf(badItems))
        assertTrue(errs.any { it.contains("Duplicate item id") })
        assertTrue(errs.any { it.contains("backingField") })

        val badFold = spec.copy(items = listOf(spec.items[2].copy(target = spec.items[2].target.copy(foldId = "unknown.fold"))))
        assertTrue(validateSettingCatalogSpecs(listOf(badFold)).any { it.contains("not in folds") })

        val badAnchor = spec.copy(items = listOf(spec.items[0].copy(target = spec.items[0].target.copy(anchorId = "missing.anchor"))))
        assertTrue(validateSettingCatalogSpecs(listOf(badAnchor)).any { it.contains("not declared") })

        val badTab = spec.copy(items = listOf(spec.items[0].copy(target = spec.items[0].target.copy(tab = MediaTab.SPEECH))))
        assertTrue(validateSettingCatalogSpecs(listOf(badTab)).any { it.contains("not in supportedTabs") })
    }

    // ------------------------------------------------------------------
    // 目录增量公式与缓存计数器
    // ------------------------------------------------------------------

    @Test
    fun `hidden theme memory and input controls reveal their real parent without changing settings`() {
        val hidden = Settings(
            dynamicColor = true, memoryConsolidationModelId = null,
            displaySetting = DisplaySetting(chatInputFloatingPill = false),
        )
        val visible = hidden.copy(
            dynamicColor = false, memoryConsolidationModelId = kotlin.uuid.Uuid.random(),
            displaySetting = hidden.displaySetting.copy(chatInputFloatingPill = true),
        )
        for ((child, parent) in listOf(
            "theme.preset_list" to "theme.dynamic_color",
            "theme.import_theme" to "theme.dynamic_color",
            "theme.add_theme" to "theme.dynamic_color",
            "memory.consolidation_reasoning" to "memory.consolidation_model",
            "interaction.chat_input_icon_fade" to "interaction.chat_input_pill",
        )) {
            val entry = SettingSearchCatalog.entries.single { it.id == child }
            val spec = canonicalSettingPageSpecs.single { it.route == entry.target.route }
            val fallback = resolveSettingRevealTarget(hidden, spec, entry.target) as SettingRevealDecision.Execute
            assertEquals(parent, fallback.primaryAnchorId)
            assertEquals(spec.items.single { it.id == parent }.title, SettingSearchCatalog.hiddenParentTitle(child, hidden))
            assertNull(SettingSearchCatalog.hiddenParentTitle(child, visible))
            assertEquals(spec.items.single { it.id == parent }.target.foldId, fallback.toExpandFold)
            val direct = resolveSettingRevealTarget(visible, spec, entry.target) as SettingRevealDecision.Execute
            assertEquals(child, direct.primaryAnchorId)
            assertNull(direct.fallbackReason)
        }
    }

    @Test
    fun `SPEC 6-9 catalog is pure aggregation of canonical specs and honors taskCenterEnabled`() {
        val memorySpec = SettingPageSpec(
            route = Screen.SettingMemory,
            pageTitleRes = R.string.setting_memory_page_title,
            items = listOf(
                SettingItemSpec(
                    id = "memory.moved", title = 101,
                    target = SettingDestination(Screen.SettingMemory, anchorId = "a", fallbackAnchorId = "top"),
                    keywords = listOf("k1", "k1-extra"),
                ),
                SettingItemSpec(
                    id = "memory.second", title = 102,
                    target = SettingDestination(Screen.SettingMemory, anchorId = "b", fallbackAnchorId = "top"),
                ),
            ),
            anchorIds = setOf("a", "b", "top"),
            pageTopAnchorId = "top",
        )
        val taskSpec = SettingPageSpec(
            route = Screen.TaskCenter,
            pageTitleRes = 902,
            items = listOf(
                SettingItemSpec(
                    id = "task.open", title = 104,
                    target = SettingDestination(Screen.TaskCenter, anchorId = "task.top", fallbackAnchorId = "task.top"),
                ),
            ),
            anchorIds = setOf("task.top"),
        )

        val merged = buildSettingSearchCatalogEntries(listOf(memorySpec, taskSpec), taskCenterEnabled = true)
        assertEquals(listOf("memory.moved", "memory.second", "task.open"), merged.map { it.id })
        assertEquals(listOf("k1", "k1-extra"), merged.first().keywords)
        assertEquals(R.string.setting_memory_page_title, merged.first().pageTitle)
        assertEquals(memorySpec.items.first().target, merged.first().target)

        val withoutTaskCenter = buildSettingSearchCatalogEntries(listOf(memorySpec, taskSpec), taskCenterEnabled = false)
        assertTrue(withoutTaskCenter.none { it.target.route == Screen.TaskCenter })
        assertEquals(listOf("memory.moved", "memory.second"), withoutTaskCenter.map { it.id })

        assertEquals(
            buildSettingSearchCatalogEntries(canonicalSettingPageSpecs, taskCenterEnabled = true),
            SettingSearchCatalog.entries,
        )
        assertEquals(SettingSearchCatalog.entries, SettingSearchCatalog.entriesFor(true))
        val disabled = SettingSearchCatalog.entriesFor(false)
        assertEquals(buildSettingSearchCatalogEntries(canonicalSettingPageSpecs, false), disabled)
        assertEquals(SettingSearchCatalog.entries.filter { it.target.route != Screen.TaskCenter }.map { it.id },
            disabled.map { it.id })
        val scheduled = disabled.single { it.id == "home.task_or_schedule" }
        val center = SettingSearchCatalog.entriesFor(true).single { it.id == scheduled.id }
        assertEquals(R.string.setting_page_scheduled_tasks, scheduled.title)
        assertEquals(R.string.setting_page_scheduled_tasks_desc, scheduled.description)
        assertEquals(R.string.task_center_title, center.title)
        assertEquals(center.target, scheduled.target)
        assertTrue("cron" in scheduled.keywords)
        assertFalse("task center" in scheduled.keywords)
        assertTrue("task center" in center.keywords)
        assertEquals(canonicalSettingPageSpecs.map { it.route }.toSet(), SettingSearchCatalog.migratedRoutes)
        val catalogIds = SettingSearchCatalog.entries.map { it.id }
        assertEquals(catalogIds.size, catalogIds.toSet().size)
    }

    @Test
    fun `SPEC 6-8 SettingSearchPreparer resolves strings once per cache key across 50 searches`() {
        val entries = SettingSearchCatalog.entries
        val preparer = SettingSearchPreparer()
        var titleCalls = 0
        var descCalls = 0
        val titleMap = entries.associate { it.title to "标题${it.title}" }
        val descMap = entries.mapNotNull { e -> e.description?.let { d -> d to "描述$d" } }.toMap()

        val titleOf: (Int) -> String = { id -> titleCalls++; titleMap[id] ?: "t$id" }
        val descOf: (Int) -> String = { id -> descCalls++; descMap[id] ?: "d$id" }

        repeat(50) { i ->
            preparer.searchPrepared("k", "lang-zh-v1", entries, titleOf, descOf)
            // 再用空 query / 无匹配 query 确认仍走缓存不走重新解析
            preparer.prepare("lang-zh-v1", entries, titleOf, descOf)
        }
        assertEquals(entries.size, titleCalls)
        assertEquals(entries.count { it.description != null }, descCalls)

        // 切语言：cacheKey 变化后只重新解析一次，随后 50 次击键仍不再解析
        val titleCallsBeforeSwitch = titleCalls
        val descCallsBeforeSwitch = descCalls
        repeat(50) {
            preparer.searchPrepared("theme", "lang-en-v2", entries, titleOf, descOf)
        }
        assertEquals(titleCallsBeforeSwitch + entries.size, titleCalls)
        assertEquals(descCallsBeforeSwitch + entries.count { it.description != null }, descCalls)
    }

    @Test
    fun `SPEC 5-1 SettingScopeKind maps ConfigValueSource accurately`() {
        assertEquals(
            SettingScopeKindForTest.INHERITED_LABEL,
            app.androidrik.rikkahub.ui.components.ui.SettingScopeKind.fromConfigSource(
                app.androidrik.rikkahub.data.model.ConfigValueSource.INHERITED,
            ).labelRes,
        )
        assertEquals(
            R.string.session_control_source_override,
            app.androidrik.rikkahub.ui.components.ui.SettingScopeKind.fromConfigSource(
                app.androidrik.rikkahub.data.model.ConfigValueSource.OVERRIDE,
            ).labelRes,
        )
    }

    private object SettingScopeKindForTest {
        const val INHERITED_LABEL = R.string.session_control_source_inherited
    }
}
