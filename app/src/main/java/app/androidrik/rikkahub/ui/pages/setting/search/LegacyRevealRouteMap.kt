package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen

/**
 * SPEC IA-RoundA §6.6：迁移期旧 `(route, advancedSection)` → canonical `SettingDestination` 纯映射。
 *
 * 非递归无环实现；`SettingPreferencesUI` 的旧折叠意图在请求源头就解析到真实宿主路由，
 * 兼容路由普通进入不再靠 `peekRoute` 猜目标页。B5 清尾删除旧适配重载时保留本映射的别名表职责。
 */
object LegacyRevealRouteMap {

    fun resolve(route: Screen, advancedSection: String?): SettingDestination {
        val section = advancedSection?.takeIf { it.isNotBlank() }
        if (route == Screen.SettingPreferencesUI) {
            return when (section) {
                SettingAdvancedSection.UI_GLASS -> SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = SettingAdvancedSection.UI_GLASS,
                    anchorId = SettingAdvancedSection.UI_GLASS,
                    fallbackAnchorId = pageTopAnchorFor(Screen.SettingAppearanceInteraction),
                )
                SettingAdvancedSection.UI_CODE_DISPLAY -> SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = SettingAdvancedSection.UI_CODE_DISPLAY,
                    anchorId = SettingAdvancedSection.UI_CODE_DISPLAY,
                    fallbackAnchorId = pageTopAnchorFor(Screen.SettingAppearanceTypography),
                )
                else -> SettingDestination(
                    route = Screen.SettingAppearance,
                    foldId = null,
                    anchorId = pageTopAnchorFor(Screen.SettingAppearance),
                    fallbackAnchorId = pageTopAnchorFor(Screen.SettingAppearance),
                )
            }
        }
        return if (section != null) {
            SettingDestination(
                route = route,
                foldId = section,
                anchorId = section,
                fallbackAnchorId = pageTopAnchorFor(route),
            )
        } else {
            SettingDestination(
                route = route,
                anchorId = pageTopAnchorFor(route),
                fallbackAnchorId = pageTopAnchorFor(route),
            )
        }
    }

    /** 对已经是 `target` 的迁移期请求做源头别名归一（幂等）。 */
    fun resolveEntryTarget(target: SettingDestination): SettingDestination {
        return if (target.route == Screen.SettingPreferencesUI) {
            resolve(Screen.SettingPreferencesUI, target.foldId ?: target.advancedSectionAlias())
        } else {
            target
        }
    }

    private fun SettingDestination.advancedSectionAlias(): String? =
        anchorId.takeIf { it != pageTopAnchorFor(route) }
}
