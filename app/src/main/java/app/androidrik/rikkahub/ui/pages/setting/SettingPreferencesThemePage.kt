package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import org.koin.androidx.compose.koinViewModel

/** 已合并至 [SettingThemePage]（保留入口函数名以维持兼容）。 */
@Composable
fun SettingPreferencesThemePage(vm: SettingVM = koinViewModel()) {
    SettingThemePage(vm = vm)
}
