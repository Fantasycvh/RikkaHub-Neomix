package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.Screen

/**
 * SPEC IA-RoundA §6.6：迁移期旧 `(route, advancedSection)` → canonical `SettingDestination` 纯映射。
 *
 * 非递归无环实现；`SettingPreferencesUI` 与模型页旧折叠 ID（`MODEL_OCR_BACKEND`、
 * `MODEL_CONTEXT_LENGTH_OVERRIDE`）的旧折叠意图在请求源头就解析到 canonical foldId 与真实行锚点。
 * B5 清尾删除旧适配重载时保留本映射的别名表职责。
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
        if (route == Screen.SettingModels) {
            modelFoldAlias(section)?.let { (foldId, anchorId) ->
                return SettingDestination(
                    route = Screen.SettingModels,
                    foldId = foldId,
                    anchorId = anchorId,
                    fallbackAnchorId = pageTopAnchorFor(Screen.SettingModels),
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
        if (target.route == Screen.SettingPreferencesUI) {
            return resolve(Screen.SettingPreferencesUI, target.foldId ?: target.advancedSectionAlias())
        }
        if (target.route == Screen.SettingModels) {
            val aliasKey = when (target.foldId) {
                SettingAdvancedSection.MODEL_OCR_BACKEND, SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE -> target.foldId
                else -> target.anchorId.takeIf {
                    it == SettingAdvancedSection.MODEL_OCR_BACKEND || it == SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE
                }
            }
            if (aliasKey != null) {
                return resolve(Screen.SettingModels, aliasKey)
            }
        }
        return target
    }

    private fun modelFoldAlias(section: String?): Pair<String, String>? = when (section) {
        SettingAdvancedSection.MODEL_OCR_BACKEND -> "model.ocr" to "model.ocr.backend"
        SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE -> "model.compress_context" to "model.context_length_override"
        else -> null
    }

    private fun SettingDestination.advancedSectionAlias(): String? =
        anchorId.takeIf { it != pageTopAnchorFor(route) }
}
