package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen

/**
 * SPEC IA-RoundA §6.4 / §6.9：全局设置搜索目录（页面与 section spec 汇总驱动）。
 *
 * B2 落地增量公式：`已迁移页面的 canonical spec 条目 + 剩余未迁移页 legacy 条目（按路由过滤去重）`。
 * 随 B3 各切片迁移，页面把 `SettingPageSpec` 加入 [canonicalSettingPageSpecs]，该页旧手抄条目自动退出结果，
 * 绝不出现中间提交结果翻倍；B5 旧剩余列表清空后删除手抄列表与临时适配器。
 */
val canonicalSettingPageSpecs: List<SettingPageSpec> = emptyList()

internal fun SettingItemSpec.toSearchEntry(pageTitle: Int): SettingSearchEntry = SettingSearchEntry(
    id = id,
    title = title,
    description = description,
    pageTitle = pageTitle,
    section = null,
    target = target,
    keywords = keywords,
)

/** 纯函数：给定 canonical specs 与剩余 legacy 条目，按已迁移路由去重聚合目录（返回稳定顺序）。 */
fun buildSettingSearchCatalogEntries(
    canonicalSpecs: List<SettingPageSpec>,
    legacyEntries: List<SettingSearchEntry>,
    taskCenterEnabled: Boolean = true,
): List<SettingSearchEntry> {
    val migratedRoutes: Set<Screen> = canonicalSpecs.map { it.route }.toSet()
    val fromSpecs = canonicalSpecs.flatMap { spec ->
        spec.items.map { item -> item.toSearchEntry(pageTitle = spec.pageTitleRes) }
    }
    val remainingLegacy = legacyEntries.filter { legacy -> legacy.target.route !in migratedRoutes }
    return (fromSpecs + remainingLegacy).filter { it.route != Screen.TaskCenter || taskCenterEnabled }
}

object SettingSearchCatalog {
    /** 已迁移并纳入目录的 canonical 路由集合（B2 为空集，B3–B5 逐片增长直至全覆盖）。 */
    val migratedRoutes: Set<Screen> get() = canonicalSettingPageSpecs.map { it.route }.toSet()

    /**
     * 默认全局搜索条目（不含 taskCenterEnabled 过滤，由 UI 按开关过滤或调用 [entriesFor]）。
     * 使用惰性缓存保证同进程内列表实例稳定，配合 `SettingSearchPreparer` 缓存键命中。
     */
    val entries: List<SettingSearchEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        buildSettingSearchCatalogEntries(canonicalSettingPageSpecs, SettingSearchIndex.entries)
    }

    fun entriesFor(taskCenterEnabled: Boolean): List<SettingSearchEntry> =
        if (taskCenterEnabled) entries else entries.filter { it.route != Screen.TaskCenter }
}
