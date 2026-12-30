package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.theme.CustomColors
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Package
import androidx.compose.runtime.CompositionLocalProvider
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

/**
 * 「存储与缓存」双 Tab 页（设计稿 §5.3 C3-3）。
 *
 * 把原设置首页并列的「聊天记录存储」与「缓存管理」两行合一：底部 [BottomAppBar] 双页签
 * 分别内嵌 [SettingFilesPage]（`embedded = true`）与 [SettingStoragePage]（`embedded = true`），
 * 两者沿用各自的内容级工具条，零功能损失。
 *
 * 路由兼容：`Screen.SettingFiles` / `Screen.SettingStorage` 均保留，由 `AppNavHost`
 * 分别映射到 `initialTab = 0 / 1`，旧备份与既有深链不破。
 */
@Composable
fun SettingStorageHubPage(initialTab: Int = 0) {
    // 0 = 聊天文件，1 = 缓存管理
    val selectedTab = rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }
    val tabStateHolder = rememberSaveableStateHolder()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val handle = rememberSettingRevealHost(spec = storageHubPageSpec, settings = LocalSettings.current, onSelectTab = { tab -> selectedTab.intValue = tab.index }, onExpandFold = { }, pageTopAnchorId = storageHubPageSpec.pageTopAnchorId, currentTab = { selectedTab.intValue })
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.setting_page_storage_hub)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            // 页签放底部：与「设置 → 媒体与语音」一致，长列表里切换不必回到顶部
            bottomBar = {
                BottomAppBar(
                    containerColor = CustomColors.cardColorsOnSurfaceContainer.containerColor,
                ) {
                    NavigationBarItem(
                        selected = selectedTab.intValue == 0,
                        onClick = { selectedTab.intValue = 0 },
                        icon = { Icon(HugeIcons.Folder01, contentDescription = null) },
                        label = {
                            Text(
                                stringResource(R.string.setting_storage_hub_tab_files),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = selectedTab.intValue == 1,
                        onClick = { selectedTab.intValue = 1 },
                        icon = { Icon(HugeIcons.Package, contentDescription = null) },
                        label = {
                            Text(
                                stringResource(R.string.setting_storage_hub_tab_cache),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .settingAnchor("SettingFiles.top"),
            ) {
                tabStateHolder.SaveableStateProvider(selectedTab.intValue) {
                    when (selectedTab.intValue) {
                        0 -> SettingFilesPage(embedded = true)
                        else -> SettingStoragePage(embedded = true)
                    }
                }
            }
        }
    }
}
