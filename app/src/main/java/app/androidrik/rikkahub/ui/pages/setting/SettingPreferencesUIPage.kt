package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import org.koin.androidx.compose.koinViewModel

/**
 * Legacy route compatibility for `Screen.SettingPreferencesUI`：普通进入直接渲染 `SettingAppearance` 中枢。
 * 旧折叠意图（`UI_GLASS` / `UI_CODE_DISPLAY`）在搜索请求源头由 `LegacyRevealRouteMap` 解析成 canonical 目标路由，
 * 不再依赖 `peekRoute` 在兼容页猜测目标。
 */
@Composable
fun SettingPreferencesUIPage(vm: SettingVM = koinViewModel()) {
    SettingAppearancePage(vm = vm)
}
