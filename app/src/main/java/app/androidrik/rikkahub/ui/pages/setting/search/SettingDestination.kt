package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings

/** SPEC IA-RoundA §6.3：显式声明 Tab 索引，禁止依赖 enum ordinal 隐式顺序。 */
interface SettingTabTarget {
    val index: Int
}

enum class MediaTab(override val index: Int) : SettingTabTarget {
    PROVIDERS(0),
    ASSET_STORAGE(1),
    SPEECH(2),
}

enum class StorageTab(override val index: Int) : SettingTabTarget {
    FILES(0),
    CACHE(1),
}

/** 强类型搜索落点：canonical 路由 + 可选强类型 Tab + 可选折叠 + 主/兜底双锚点。 */
data class SettingDestination(
    val route: Screen,
    val tab: SettingTabTarget? = null,
    val foldId: String? = null,
    val anchorId: String,
    val fallbackAnchorId: String,
)

data class SettingItemSpec(
    val id: String,
    val title: Int,
    val description: Int? = null,
    val keywords: List<String> = emptyList(),
    val target: SettingDestination,
    val backingFields: Set<String> = emptySet(),
    val visibleWhen: (Settings) -> Boolean = { true },
    val parentSwitchTitle: Int? = null,
    /** 与测试台账 `SettingOwnershipLedger.ownershipKey` 对齐的所有权键（可空用于纯导航入口）。 */
    val ownershipKey: String? = null,
)

data class SettingPageSpec(
    val route: Screen,
    val pageTitleRes: Int,
    val supportedTabs: Set<SettingTabTarget> = emptySet(),
    val folds: Set<String> = emptySet(),
    val anchorIds: Set<String> = emptySet(),
    val items: List<SettingItemSpec> = emptyList(),
    val ownershipKeys: Set<String> = emptySet(),
    val pageTopAnchorId: String = pageTopAnchorFor(route),
    /** 除 items.title 外，本页 spec 已承接并应从剩余 legacy 结果中移除的旧条目标题资源（跨页搬家旧标题不同步改名时用）。 */
    val coveredLegacyTitles: Set<Int> = emptySet(),
)

/** 页首恒存在兜底锚点 ID（纯字符串派生，不依赖 kotlin-reflect）。 */
fun pageTopAnchorFor(route: Screen): String = "${route.javaClass.simpleName}.top"

/** 旧代理路由集合：最终 canonical 目录（含 PageSpec.route 与 item.target.route）严禁落入。 */
val legacyAliasRoutes: Set<Screen> = setOf(
    Screen.SettingSpeech,
    Screen.SettingStorage,
    Screen.SettingPreferencesUI,
    Screen.SettingPreferencesNotification,
    Screen.SettingMemoryTrigger,
    Screen.SettingPreferencesTheme,
)

/** 迁移期旧 `route + advancedSection` 构造 → `SettingDestination`（保持原路由不变）。 */
internal fun legacyEntryDestination(route: Screen, advancedSection: String?): SettingDestination {
    val fold = advancedSection?.takeIf { it.isNotBlank() }
    return SettingDestination(
        route = route,
        foldId = fold,
        anchorId = fold ?: pageTopAnchorFor(route),
        fallbackAnchorId = pageTopAnchorFor(route),
    )
}

/**
 * 纯校验目录与 PageSpec 声明一致性；返回空列表代表全部通过。
 * 断言项：canonical 路由、非 legacy 路由、tab ∈ supportedTabs、foldId ∈ folds、
 * 主/兜底锚点已声明、id 全局唯一、非空 backingFields 不跨条目重复、ownershipKey 跨页唯一。
 */
fun validateSettingCatalogSpecs(specs: List<SettingPageSpec>): List<String> {
    val errors = mutableListOf<String>()
    val ids = mutableSetOf<String>()
    val usedBackingFields = mutableMapOf<String, String>()
    val ownershipOwners = mutableMapOf<String, Screen>()

    for (spec in specs) {
        if (spec.route in legacyAliasRoutes) {
            errors.add("PageSpec uses legacyAliasRoute: ${spec.route}")
        }
        if (spec.pageTopAnchorId !in spec.anchorIds && spec.anchorIds.isNotEmpty()) {
            // pageTopAnchorId 允许不显式列在 anchorIds，由 isDeclaredAnchor 特判，这里不报错
        }
        val localIds = mutableSetOf<String>()
        for (item in spec.items) {
            if (!ids.add(item.id)) errors.add("Duplicate item id across catalog: ${item.id}")
            if (!localIds.add(item.id)) errors.add("Duplicate item id in page ${item.id}")
            if (item.target.route != spec.route) {
                errors.add("Item ${item.id} target.route ${item.target.route} != page route ${spec.route}")
            }
            if (item.target.route in legacyAliasRoutes) {
                errors.add("Item ${item.id} targets legacyAliasRoute: ${item.target.route}")
            }
            val tab = item.target.tab
            if (tab != null && tab !in spec.supportedTabs) {
                errors.add("Item ${item.id} tab $tab not in supportedTabs")
            }
            val fold = item.target.foldId
            if (fold != null && fold !in spec.folds) {
                errors.add("Item ${item.id} foldId '$fold' not in folds")
            }
            if (!isDeclaredAnchor(spec, item.target.anchorId)) {
                errors.add("Item ${item.id} anchorId '${item.target.anchorId}' not declared")
            }
            if (!isDeclaredAnchor(spec, item.target.fallbackAnchorId)) {
                errors.add("Item ${item.id} fallbackAnchorId '${item.target.fallbackAnchorId}' not declared")
            }
            for (field in item.backingFields) {
                val prev = usedBackingFields.put(field, item.id)
                if (prev != null) {
                    errors.add("backingField '$field' repeated across items: $prev and ${item.id}")
                }
            }
        }
        for (ownership in spec.ownershipKeys) {
            val prev = ownershipOwners.put(ownership, spec.route)
            if (prev != null && prev != spec.route) {
                errors.add("ownershipKey '$ownership' declared on both $prev and ${spec.route}")
            }
        }
    }
    return errors
}

private fun isDeclaredAnchor(spec: SettingPageSpec, anchorId: String): Boolean =
    anchorId == spec.pageTopAnchorId || anchorId in spec.anchorIds

sealed interface SettingRevealDecision {
    /** 目标页路由与本宿主不符：忽略且不消费 token。 */
    data object Ignore : SettingRevealDecision

    data class Execute(
        /** 需要应用的 Tab / 折叠 / 主锚点（主锚点失败时仍按 fallbackAnchorId 降级）。 */
        val toSelectTab: SettingTabTarget?,
        val toExpandFold: String?,
        val primaryAnchorId: String,
        val fallbackAnchorId: String,
        val destination: SettingDestination,
        val parentSwitchTitle: Int? = null,
        /** null = 直接主锚点命中；非 null 表示本次走了兜底/降级（含 parent_disabled）。 */
        val fallbackReason: String? = null,
    ) : SettingRevealDecision
}

/**
 * SPEC IA-RoundA §6.7 步骤 1（纯校验与目标解析，无副作用、绝不修改 Settings）：
 * - route != spec.route → Ignore；
 * - tab/fold 声明不合法 → 落兜底锚点（不调用未声明 fold/Tab）；
 * - 否则按 `visibleWhen(settings)` 选主锚点或兜底锚点；父开关关时不自动开开关，并保留 `parentSwitchTitle`。
 */
fun resolveSettingRevealTarget(
    settings: Settings,
    spec: SettingPageSpec,
    target: SettingDestination,
    pageTopAnchorId: String = spec.pageTopAnchorId,
): SettingRevealDecision {
    if (target.route != spec.route) return SettingRevealDecision.Ignore

    val tabOk = target.tab == null || target.tab in spec.supportedTabs
    val foldOk = target.foldId == null || target.foldId in spec.folds
    val fallbackAnchor = target.fallbackAnchorId.takeIf { isDeclaredAnchor(spec, it) } ?: pageTopAnchorId
    val item = spec.items.firstOrNull { it.target.anchorId == target.anchorId }

    if (!tabOk || !foldOk) {
        return SettingRevealDecision.Execute(
            toSelectTab = null,
            toExpandFold = null,
            primaryAnchorId = fallbackAnchor,
            fallbackAnchorId = pageTopAnchorId,
            destination = target.copy(tab = null, foldId = null, anchorId = fallbackAnchor),
            fallbackReason = "unsupported_tab_or_fold",
        )
    }

    if (item == null) {
        val directAnchor = target.anchorId.takeIf { isDeclaredAnchor(spec, it) } ?: fallbackAnchor
        val directFallbackReason = if (directAnchor == target.anchorId) null else "undeclared_anchor"
        return SettingRevealDecision.Execute(
            toSelectTab = target.tab,
            toExpandFold = target.foldId,
            primaryAnchorId = directAnchor,
            fallbackAnchorId = fallbackAnchor,
            destination = target.copy(anchorId = directAnchor),
            fallbackReason = directFallbackReason,
        )
    }

    val visible = item.visibleWhen(settings)
    if (visible) {
        return SettingRevealDecision.Execute(
            toSelectTab = target.tab,
            toExpandFold = target.foldId,
            primaryAnchorId = target.anchorId,
            fallbackAnchorId = fallbackAnchor,
            destination = target,
            parentSwitchTitle = null,
            fallbackReason = null,
        )
    }

    val parentItem = spec.items.firstOrNull { it.target.anchorId == fallbackAnchor }
    val parentFold = parentItem?.target?.foldId?.takeIf { it in spec.folds }
    return SettingRevealDecision.Execute(
        toSelectTab = target.tab,
        toExpandFold = parentFold,
        primaryAnchorId = fallbackAnchor,
        fallbackAnchorId = pageTopAnchorId,
        destination = target.copy(foldId = parentFold, anchorId = fallbackAnchor),
        parentSwitchTitle = item.parentSwitchTitle,
        fallbackReason = if (item.parentSwitchTitle != null) "parent_disabled" else "condition_not_visible",
    )
}
