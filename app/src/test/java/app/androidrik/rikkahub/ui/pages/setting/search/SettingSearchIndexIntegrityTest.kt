package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipLedger
import app.androidrik.rikkahub.ui.pages.setting.SettingOwnershipScope
import app.androidrik.rikkahub.ui.pages.setting.homePageSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SPEC IA-RoundA §6.3 / §6.4 / §6.5 / §6.10：最终 canonical 全局搜索目录完整性门禁。
 * 旧手抄 `SettingSearchIndex` 已删除，索引与页面 `SettingPageSpec` 同源。
 */
class SettingSearchIndexIntegrityTest {

    private fun readRepoFile(relativePath: String): String {
        val f = listOf(File(relativePath), File(relativePath.removePrefix("app/"))).firstOrNull { it.isFile }
            ?: error("Missing file $relativePath")
        return f.readText().replace("\r\n", "\n")
    }

    @Test
    fun `canonical specs pass validator and catalog has 20 unique canonical routes`() {
        assertEquals(emptyList<String>(), validateSettingCatalogSpecs(canonicalSettingPageSpecs))
        assertEquals(20, canonicalSettingPageSpecs.size)
        assertEquals(20, canonicalSettingPageSpecs.map { it.route }.toSet().size)
        val entries = SettingSearchCatalog.entries
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        assertTrue(entries.isNotEmpty())
    }

    @Test
    fun `no legacyAliasRoutes in catalog and every target route is registered in AppNavHost`() {
        val entries = SettingSearchCatalog.entries
        assertFalse(entries.any { it.target.route in legacyAliasRoutes })
        assertFalse(canonicalSettingPageSpecs.any { it.route in legacyAliasRoutes })

        val navSrc = readRepoFile("app/src/main/java/app/androidrik/rikkahub/AppNavHost.kt")
        for (entry in entries) {
            val name = entry.target.route.javaClass.simpleName
            assertTrue("Route Screen.$name not registered as entry in AppNavHost", navSrc.contains("entry<Screen.$name>"))
        }
    }

    @Test
    fun `preferences route does not duplicate child page titles`() {
        val childTitles = setOf(
            R.string.setting_page_preferences_theme,
            R.string.setting_page_preferences_notification,
            R.string.setting_page_preferences_general,
            R.string.setting_page_preferences_ui,
            R.string.setting_page_preferences_network,
        )
        val duplicates = SettingSearchCatalog.entries.filter {
            it.target.route == Screen.SettingPreferences && it.title in childTitles
        }
        assertTrue("Redundant preference proxy entries found: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun `session-only and assistant-scoped items are excluded from global search`() {
        val entries = SettingSearchCatalog.entries
        assertFalse(entries.any { it.title == R.string.permission_mode_title })

        val ledgerByKey = SettingOwnershipLedger.entries.associateBy { it.ownershipKey }
        val sessionKeys = SettingOwnershipLedger.entries
            .filter { it.scope == SettingOwnershipScope.SESSION_ONLY }
            .map { it.ownershipKey }
            .toSet()
        for (spec in canonicalSettingPageSpecs) {
            assertFalse(spec.ownershipKeys.any { it in sessionKeys })
            for (item in spec.items) {
                assertFalse(item.backingFields.any { f -> f.startsWith("Conversation.") || f.startsWith("Assistant.") })
                item.ownershipKey?.let { k ->
                    val ledger = ledgerByKey[k]
                    assertTrue("Unknown ownershipKey $k", ledger != null)
                    ledger!!
                    assertEquals(SettingOwnershipScope.GLOBAL, ledger.scope)
                    assertTrue("ownershipKey $k must be searchableInGlobal", ledger.searchableInGlobal)
                }
            }
        }
    }

    @Test
    fun `user profile entry targets setting root and opens user profile fold without mutating Settings`() {
        val entry = SettingSearchCatalog.entries.single { it.title == R.string.setting_page_user_profile }
        assertEquals(Screen.Setting, entry.target.route)
        assertEquals(SettingAdvancedSection.USER_PROFILE, entry.target.foldId)
        assertEquals("home.user_profile", entry.target.anchorId)
        assertTrue(SettingAdvancedSection.USER_PROFILE in homePageSpec.folds)
        val s = Settings()
        val before = s
        val d = resolveSettingRevealTarget(s, homePageSpec, entry.target) as SettingRevealDecision.Execute
        assertEquals(SettingAdvancedSection.USER_PROFILE, d.toExpandFold)
        assertEquals("home.user_profile", d.primaryAnchorId)
        assertEquals(before, s)
    }

    @Test
    fun `all item target routes are not legacy aliases and visibility resolution is pure`() {
        val states = listOf(Settings())
        for (spec in canonicalSettingPageSpecs) {
            for (item in spec.items) {
                assertFalse(item.target.route in legacyAliasRoutes)
                assertEquals(spec.route, item.target.route)
                for (s in states) {
                    val before = s
                    val d = resolveSettingRevealTarget(s, spec, item.target)
                    assertTrue(d is SettingRevealDecision.Execute)
                    assertEquals(before, s)
                }
            }
        }
    }
}
