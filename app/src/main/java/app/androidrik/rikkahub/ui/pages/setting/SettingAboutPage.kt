package app.androidrik.rikkahub.ui.pages.setting

import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Bookshelf01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Github
import me.rerere.hugeicons.stroke.SmartPhone01
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import app.androidrik.rikkahub.BuildConfig
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.easteregg.EmojiBurstHost
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.openUrl
import app.androidrik.rikkahub.utils.plus
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import androidx.compose.runtime.CompositionLocalProvider
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

@Composable
fun SettingAboutPage(vm: SettingVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val navController = LocalNavController.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val emojiOptions = remember {
        listOf(
            "🎉", "✨", "🌟", "💫", "🎊", "🥳", "🎈", "🎆", "🎇", "🧨",
            "🌈", "🧧", "🎁", "🍬", "🍭", "🍉", "🍓", "🍒", "🍍", "🥭",
            "🐱", "🐶", "🦊", "🐼", "🦁", "🐯", "🐵", "🦄",
            "❤️", "🧡", "💛", "💚", "💙", "💜",
            "🇨🇳", "🌏", "🌍", "🌎",
            "🤗", "🤩", "😆", "😺", "😸", "🤡",
            "💡", "🔥", "💥", "🚀", "⭐", "🌙"
        )
    }
    var logoCenterPx by remember { mutableStateOf(Offset.Zero) }
    val handle = rememberSettingRevealHost(spec = aboutPageSpec, settings = settings, onSelectTab = { }, onExpandFold = { }, pageTopAnchorId = aboutPageSpec.pageTopAnchorId)
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(stringResource(R.string.about_page_title))
                    },
                    navigationIcon = {
                        BackButton()
                    },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            EmojiBurstHost(
                modifier = Modifier.fillMaxSize(),
                emojiOptions = emojiOptions,
                burstCount = 12
            ) { onBurst ->
                LazyColumn(
                    modifier = (Modifier.fillMaxSize()).settingAnchor("SettingAbout.top"),
                    contentPadding = innerPadding + PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AsyncImage(
                                model = R.mipmap.ic_launcher,
                                contentDescription = "Logo",
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .size(150.dp)
                                    .onGloballyPositioned { coordinates ->
                                        val position = coordinates.positionInParent()
                                        val size = coordinates.size
                                        logoCenterPx = Offset(
                                            position.x + size.width / 2f,
                                            position.y + size.height / 2f
                                        )
                                    }
                                    .clickable {
                                        onBurst(logoCenterPx)
                                    }
                            )

                            Text(
                                text = LocalSettings.current.displaySetting.customAppName
                                    .ifBlank { stringResource(R.string.app_name) },
                                style = MaterialTheme.typography.displaySmall,
                            )
                        }
                    }

                    item {
                        CardGroup(
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) {
                            item(
                                modifier = Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = { navController.navigate(Screen.Debug) },
                                ),
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Code, null) },
                                supportingContent = {
                                    Text("${BuildConfig.VERSION_NAME} / ${BuildConfig.VERSION_CODE}")
                                },
                                headlineContent = { Text(stringResource(R.string.about_page_version)) },
                            )
                            item(
                                leadingContent = { AppSkinListItemIcon(HugeIcons.SmartPhone01, null) },
                                supportingContent = {
                                    Text("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} / Android ${android.os.Build.VERSION.RELEASE} / SDK ${android.os.Build.VERSION.SDK_INT}")
                                },
                                headlineContent = { Text(stringResource(R.string.about_page_system)) },
                            )
                        }
                    }

                    item {
                        CardGroup(
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) {
                            item(anchorId = "about.github", 
                                onClick = { context.openUrl("https://github.com/Fantasycvh/RikkaHub-Neomix") },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Github, null) },
                                supportingContent = { Text("https://github.com/Fantasycvh/RikkaHub-Neomix") },
                                headlineContent = { Text(stringResource(R.string.about_page_github)) },
                            )
                            item(anchorId = "about.license", 
                                onClick = { context.openUrl("https://github.com/Fantasycvh/RikkaHub-Neomix/blob/master/LICENSE") },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.File02, null) },
                                supportingContent = { Text("https://github.com/Fantasycvh/RikkaHub-Neomix/blob/master/LICENSE") },
                                headlineContent = { Text(stringResource(R.string.about_page_license)) },
                            )
                        }
                    }

                    item(key = "diagnostics") {
                        val logRecordingActive = settings.logToFileEnabled || settings.recordRequestsEnabled
                        CardGroup(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            title = { Text(stringResource(R.string.setting_about_diagnostics_group_title)) },
                        ) {
                            item(anchorId = "about.request_logs", 
                                onClick = { navController.navigate(Screen.Log) },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Bookshelf01, null) },
                                headlineContent = { Text(stringResource(R.string.setting_page_request_logs)) },
                                supportingContent = { Text(stringResource(R.string.setting_page_request_logs_desc)) },
                                trailingValue = {
                                    CardGroupValueChip(
                                        text = stringResource(
                                            if (logRecordingActive) R.string.setting_preferences_chip_enabled
                                            else R.string.setting_preferences_chip_disabled
                                        ),
                                        emphasized = logRecordingActive,
                                    )
                                },
                            )
                            item(
                                onClick = { navController.navigate(Screen.Debug) },
                                leadingContent = { AppSkinListItemIcon(HugeIcons.Code, null) },
                                headlineContent = { Text(stringResource(R.string.setting_about_debug_tools_title)) },
                                supportingContent = { Text(stringResource(R.string.setting_about_debug_tools_desc)) },
                            )
                        }
                    }

                }
            }
        }
    }
}
