package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.context.Navigator

/**
 * SPEC IA-RoundA §6.6 / §6.5：两处搜索 UI（首页内联 + 独立搜索页）共用的统一打开入口与面包屑格式。
 *
 * 步骤：先把旧代理路由经 `LegacyRevealRouteMap` 归一为 canonical `SettingDestination` 并写入 reveal 总线，
 * 再判断路由是否与当前页相同——不同才 `navigate`，相同不重复压栈；最后执行 `clearInlineQuery` 收起内联结果列表。
 */
fun openSettingSearchResult(
    navController: Navigator,
    currentRoute: Screen?,
    entry: SettingSearchEntry,
    clearInlineQuery: () -> Unit = {},
) {
    openSettingSearchResult(navController, currentRoute, entry.target, clearInlineQuery)
}

fun openSettingSearchResult(
    navController: Navigator,
    currentRoute: Screen?,
    target: SettingDestination,
    clearInlineQuery: () -> Unit = {},
    channel: SettingSearchRevealChannel = SettingSearchReveal,
) {
    val resolved = LegacyRevealRouteMap.resolveEntryTarget(target)
    channel.request(resolved)
    if (resolved.route != currentRoute) {
        navController.navigate(resolved.route)
    }
    clearInlineQuery()
}

/** 面包屑：页面名等于条目标题时省略页面段；分组为空不加分隔符（与两页原有格式完全一致）。 */
fun formatSettingSearchBreadcrumb(pageTitle: String, title: String, section: String?): String = buildString {
    if (pageTitle != title) append(pageTitle)
    if (section != null) {
        if (isNotEmpty()) append(" › ")
        append(section)
    }
}
