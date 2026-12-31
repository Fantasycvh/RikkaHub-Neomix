package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.pages.extensions.extensionsPageSpec
import app.androidrik.rikkahub.ui.pages.setting.aboutPageSpec
import app.androidrik.rikkahub.ui.pages.setting.appIdentityPageSpec
import app.androidrik.rikkahub.ui.pages.setting.appSystemPageSpec
import app.androidrik.rikkahub.ui.pages.setting.appearanceHubPageSpec
import app.androidrik.rikkahub.ui.pages.setting.appearanceMessagePageSpec
import app.androidrik.rikkahub.ui.pages.setting.chatInputPageSpec
import app.androidrik.rikkahub.ui.pages.setting.homePageSpec
import app.androidrik.rikkahub.ui.pages.setting.interactionPageSpec
import app.androidrik.rikkahub.ui.pages.setting.knowledgeBasePageSpec
import app.androidrik.rikkahub.ui.pages.setting.mediaPageSpec
import app.androidrik.rikkahub.ui.pages.setting.networkPageSpec
import app.androidrik.rikkahub.ui.pages.setting.providerPageSpec
import app.androidrik.rikkahub.ui.pages.setting.searchPageSpec
import app.androidrik.rikkahub.ui.pages.setting.settingMemoryPageSpec
import app.androidrik.rikkahub.ui.pages.setting.settingModelPageSpec
import app.androidrik.rikkahub.ui.pages.setting.storageHubPageSpec
import app.androidrik.rikkahub.ui.pages.setting.themePageSpec
import app.androidrik.rikkahub.ui.pages.setting.typographyPageSpec
import app.androidrik.rikkahub.ui.pages.setting.webPageSpec

/**
 * SPEC IA-RoundA §6.4 / §6.5 / §6.9：全局设置搜索唯一目录（纯 PageSpec 同源聚合，替代旧手抄索引）。
 *
 * 目录完全由 [canonicalSettingPageSpecs] 汇总；旧 198 条手抄条目的 keywords 已并入对应
 * `SettingItemSpec.keywords`（逐条映射、合并白名单与 5 条显式退役理由见测试集 `LegacySearchMigrationMap`）。
 */
val canonicalSettingPageSpecs: List<SettingPageSpec> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    listOf(
        app.androidrik.rikkahub.ui.pages.setting.settingMemoryPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.settingModelPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.typographyPageSpec,
        app.androidrik.rikkahub.ui.pages.extensions.extensionsPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.appSystemPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.chatInputPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.appearanceMessagePageSpec,
        app.androidrik.rikkahub.ui.pages.setting.homePageSpec,
        app.androidrik.rikkahub.ui.pages.setting.interactionPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.themePageSpec,
        app.androidrik.rikkahub.ui.pages.setting.mediaPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.storageHubPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.networkPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.providerPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.searchPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.webPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.knowledgeBasePageSpec,
        app.androidrik.rikkahub.ui.pages.setting.aboutPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.appIdentityPageSpec,
        app.androidrik.rikkahub.ui.pages.setting.appearanceHubPageSpec,
    )
}

internal fun SettingItemSpec.toSearchEntry(pageTitle: Int): SettingSearchEntry = SettingSearchEntry(
    id = id,
    title = title,
    description = description,
    pageTitle = pageTitle,
    section = null,
    target = target,
    keywords = keywords,
)

/** 纯函数：由 canonical PageSpec 列表聚合搜索条目，并按 [taskCenterEnabled] 过滤任务中心条目。 */
fun buildSettingSearchCatalogEntries(
    canonicalSpecs: List<SettingPageSpec>,
    taskCenterEnabled: Boolean = true,
): List<SettingSearchEntry> = canonicalSpecs
    .flatMap { spec -> spec.items.map { item -> item.toSearchEntry(pageTitle = spec.pageTitleRes) } }
    .mapNotNull { entry ->
        when {
            taskCenterEnabled -> entry
            entry.target.route == Screen.TaskCenter -> null
            // The shared home row changes both its label and action when Task Center is off.
            entry.id == "home.task_or_schedule" -> entry.copy(
                title = R.string.setting_page_scheduled_tasks,
                description = R.string.setting_page_scheduled_tasks_desc,
                keywords = SettingSearchKeywordData.KW_HOME_SCHEDULE,
            )
            else -> entry
        }
    }

object SettingSearchCatalog {
    /** 已纳入目录的 canonical 路由集合。 */
    val migratedRoutes: Set<Screen> get() = canonicalSettingPageSpecs.map { it.route }.toSet()

    /**
     * 默认全局搜索条目（不含 taskCenterEnabled 过滤，由 UI 按开关过滤或调用 [entriesFor]）。
     * 使用惰性缓存保证同进程内列表实例稳定，配合 `SettingSearchPreparer` 缓存键命中。
     */
    val entries: List<SettingSearchEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        buildSettingSearchCatalogEntries(canonicalSettingPageSpecs)
    }

    private val itemsById by lazy { canonicalSettingPageSpecs.flatMap { it.items }.associateBy { it.id } }

    internal fun hiddenParentTitle(id: String, settings: Settings): Int? {
        val item = itemsById[id] ?: return null
        return item.parentSwitchTitle?.takeUnless { item.visibleWhen(settings) }
    }

    private val scheduledEntries by lazy {
        buildSettingSearchCatalogEntries(canonicalSettingPageSpecs, taskCenterEnabled = false)
    }

    fun entriesFor(taskCenterEnabled: Boolean): List<SettingSearchEntry> =
        if (taskCenterEnabled) entries else scheduledEntries
}
