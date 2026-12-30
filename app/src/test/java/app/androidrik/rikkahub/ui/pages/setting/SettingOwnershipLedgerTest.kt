package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SPEC IA-RoundA §7.1：台账内部一致性与字段真实性机械门禁。
 *
 * B0 阶段只断言台账自身不变量（唯一性、字段存在、路由类型、父兜底链闭合、LocalTool 全覆盖、
 * SESSION_ONLY 不进全局搜索）；spec == 台账的切片等式断言在 B3–B5 各 section 注册 ownershipKeys 后开启。
 */
class SettingOwnershipLedgerTest {

    private val entries = SettingOwnershipLedger.entries

    @Test
    fun `ownership keys and anchors are unique and non blank`() {
        assertTrue("ledger must be non-empty", entries.size >= 150)
        val dupKeys = entries.groupingBy { it.ownershipKey }.eachCount().filterValues { it > 1 }
        assertTrue("Duplicate ownershipKey: $dupKeys", dupKeys.isEmpty())
        assertTrue(entries.all { it.ownershipKey.isNotBlank() && it.anchorId.isNotBlank() && it.fallbackAnchorId.isNotBlank() })
        // 同一宿主路由下主锚点不得跨行重复
        val routeAnchorDup = entries.groupingBy { it.canonicalRoute to it.anchorId }.eachCount().filterValues { it > 1 }
        assertTrue("Duplicate (canonicalRoute, anchorId): $routeAnchorDup", routeAnchorDup.isEmpty())
    }

    @Test
    fun `every backing field path resolves via reflection and non pref rows declare fields`() {
        for (entry in entries) {
            if (!entry.readOnly && entry.sharedPreferenceKey == null) {
                assertTrue("Entry ${entry.ownershipKey} must declare backingFields or sharedPreferenceKey", entry.backingFields.isNotEmpty())
            }
            for (path in entry.backingFields) {
                val field = resolveOwnershipFieldPath(path)
                assertNotNull("Missing field $path for ${entry.ownershipKey}", field)
            }
            if (entry.sharedPreferenceKey != null) {
                assertTrue(entry.sharedPreferenceKey!!.isNotBlank())
            }
        }

        for (ex in SettingOwnershipLedger.exclusions) {
            assertTrue("Exclusion reason must be explicit for ${ex.fieldPath}", ex.reason.isNotBlank())
            resolveOwnershipFieldPath(ex.fieldPath)
        }
        val excludedPaths = SettingOwnershipLedger.exclusions.map { it.fieldPath }.toSet()
        assertEquals(SettingOwnershipLedger.exclusions.size, excludedPaths.size)
        val usedFields = entries.flatMap { it.backingFields }.toSet()
        assertTrue("Excluded field must not appear as owned backingField: ${usedFields.intersect(excludedPaths)}", usedFields.intersect(excludedPaths).isEmpty())
    }

    @Test
    fun `canonical routes exist as Screen subclasses except planned SettingMemory and session containers`() {
        val screenPackage = "app.androidrik.rikkahub.Screen\$"
        for (entry in entries) {
            if (entry.scope == SettingOwnershipScope.SESSION_ONLY) {
                assertFalse("SESSION_ONLY must never target a global search route: ${entry.ownershipKey}", entry.searchableInGlobal)
                continue
            }
            if (entry.canonicalRoute == "SettingMemory") {
                // SPEC §2.5 唯一新增全局路由；B3-3C 落地 Screen.SettingMemory 后此分支自然走 Class.forName 成功。
            }
            val cls = runCatching { Class.forName(screenPackage + entry.canonicalRoute) }.getOrNull()
            if (cls != null) {
                assertTrue("${entry.canonicalRoute} is not a Screen", Screen::class.java.isAssignableFrom(cls))
            } else {
                assertEquals("Unexpected non-Screen canonicalRoute ${entry.canonicalRoute}", "SettingMemory", entry.canonicalRoute)
            }
        }
    }

    @Test
    fun `fallback anchors resolve to a row anchor on the same page or page top anchor`() {
        val byKey = entries.associateBy { it.ownershipKey }
        for (entry in entries) {
            if (entry.parentOwnershipKey != null) {
                val parent = byKey[entry.parentOwnershipKey]
                assertNotNull("Unknown parent ${entry.parentOwnershipKey} of ${entry.ownershipKey}", parent)
                assertEquals(entry.parentOwnershipKey, parent!!.ownershipKey)
                assertEquals(parent.anchorId, entry.fallbackAnchorId)
                assertEquals("Parent and child must share canonical host page", entry.canonicalRoute, parent.canonicalRoute)
            }
            // fallback 要么指向同页另一条台账行的 anchorId，要么是页首兜底锚点 "<route>.top"
            val matchesSibling = entries.any { it.canonicalRoute == entry.canonicalRoute && it.anchorId == entry.fallbackAnchorId }
            assertTrue(
                "Fallback anchor '${entry.fallbackAnchorId}' of ${entry.ownershipKey} is neither sibling anchor nor page-top",
                matchesSibling || entry.fallbackAnchorId == "${entry.canonicalRoute}.top",
            )
        }
    }

    @Test
    fun `global search scope rules and legacy alias route exclusions hold on ledger`() {
        val legacyAliasRoutes = setOf(
            "SettingSpeech", "SettingStorage", "SettingPreferencesUI", "SettingPreferencesNotification",
            "SettingMemoryTrigger", "SettingPreferencesTheme",
        )
        for (entry in entries) {
            assertFalse("Ledger must not target legacy alias route ${entry.canonicalRoute}", entry.canonicalRoute in legacyAliasRoutes)
            if (entry.scope == SettingOwnershipScope.SESSION_ONLY) {
                assertFalse(entry.searchableInGlobal)
            }
            // 助手子页（带 assistantId 参数）内部行即使底层写全局 DisplaySetting 也不进全局无参搜索
            if (entry.canonicalRoute.startsWith("Assistant") && entry.canonicalRoute != "Assistant") {
                assertFalse("Assistant subtree row ${entry.ownershipKey} must not be globally searchable", entry.searchableInGlobal)
            }
        }
        assertFalse("permission mode is session-only and never globally searchable", entries.single { it.ownershipKey == "session.permission_mode" }.searchableInGlobal)
    }

    @Test
    fun `all eleven LocalToolOption subclasses are covered exactly once`() {
        val expected = setOf(
            LocalToolOption.JavascriptEngine,
            LocalToolOption.TimeInfo,
            LocalToolOption.Clipboard,
            LocalToolOption.Tts,
            LocalToolOption.AskUser,
            LocalToolOption.ScreenTime,
            LocalToolOption.Calendar,
            LocalToolOption.ChartDisplay,
            LocalToolOption.TodoPlan,
            LocalToolOption.Goal,
            LocalToolOption.PhoneUse,
        )
        val tools = entries.mapNotNull { it.localTool }
        assertEquals(11, tools.size)
        assertEquals(expected, tools.toSet())

        // 不依赖 kotlin-reflect：用生成的 sealed 多态序列化器验证 11 个运行时类型互异且可无损往返
        val json = kotlinx.serialization.json.Json
        val listSerializer = kotlinx.serialization.builtins.ListSerializer(LocalToolOption.serializer())
        val encoded = json.encodeToString(listSerializer, tools)
        val decoded = json.decodeFromString(listSerializer, encoded)
        assertEquals(expected.toList().toSet(), decoded.toSet())
        assertEquals(11, decoded.toSet().size)
    }

    @Test
    fun `three legacy ghost titles are either mapped to real switch or explicitly retired`() {
        // SPEC §6.1 / §6.5：审计确认的 3 个幽灵标题。实施事实核实：auto_continue 能力真实存在于
        // GenerationBehaviorSettings 的 autoContinueOnLengthTruncation Switch（旧标题仅是 stale label），
        // 因此台账要求保留可承接“自动续写/撞输出上限”关键词的真实重试行，而非删除能力。
        val autoContinueRow = entries.single { it.ownershipKey == "model.retry.auto_continue_length" }
        assertEquals("Settings.retrySetting.autoContinueOnLengthTruncation", autoContinueRow.backingFields.single())
        assertEquals("SettingModels", autoContinueRow.canonicalRoute)
        assertEquals("model.retry_request_compat", autoContinueRow.foldId)
    }
}
