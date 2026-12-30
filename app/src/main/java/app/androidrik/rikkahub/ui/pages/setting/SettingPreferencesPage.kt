package app.androidrik.rikkahub.ui.pages.setting

import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.i18n.LanguagePackRuntime
import app.androidrik.rikkahub.service.KeepAliveService
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionNotification
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.pages.setting.components.AppLockSettingGroup
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.SmartPhone01
import org.koin.androidx.compose.koinViewModel

/**
 * SPEC IA-RoundA §2.3：「应用与系统」实体设置页（宿主路由 `Screen.SettingPreferences` 不变）。
 * 未折叠「隐私与安全」放应用锁组与 `exportRedactEnabled`；同级折叠「通知与后台保活」收纳原通知页与后台保活；
 * 未折叠「语言与应用标识」放两条摘要链接行。旧 `SettingPreferencesNotification` 直接传参渲染本页，无二次跳转。
 */
@Composable
fun SettingPreferencesPage(
    vm: SettingVM = koinViewModel(),
    initialFoldId: String? = null,
    initialAnchorId: String? = null,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current
    var activeFold by rememberSaveable { mutableStateOf(initialFoldId) }

    val langSnapshot by LanguagePackRuntime.activeSnapshot.collectAsState()
    val languageChipLabel = langSnapshot.pack?.nativeName
        ?: stringResource(R.string.language_pack_builtin_label)

    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)

    val permissionState = rememberPermissionState(
        permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setOf(PermissionNotification)
        } else {
            emptySet()
        },
    )
    PermissionManager(permissionState = permissionState)

    var canDrawOverlays by remember { mutableStateOf(AndroidSettings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        canDrawOverlays = AndroidSettings.canDrawOverlays(context)
        onPauseOrDispose {}
    }
    fun requestOverlayPermission() {
        context.startActivity(
            Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
        )
    }

    // 后台保活本地态与 ON_RESUME 权限刷新（原 KeepAliveSettingGroup 状态原样上提）
    var keepAliveEnabled by rememberSharedPreferenceBoolean(KeepAliveService.PREF_KEY, false)
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val keepAliveNotificationGranted = remember(resumeTick) { KeepAliveService.hasNotificationPermission(context) }
    val keepAliveBatteryIgnored = remember(resumeTick) { KeepAliveService.isIgnoringBatteryOptimizations(context) }

    val handle = rememberSettingRevealHost(
        spec = appSystemPageSpec,
        settings = settings,
        onSelectTab = { },
        onExpandFold = { fold -> activeFold = fold },
        pageTopAnchorId = appSystemPageSpec.pageTopAnchorId,
    )

    // 兼容路由直达指定折叠行：纯本地滚动定位，不做 navigate 二次跳转
    LaunchedEffect(Unit) {
        val anchor = initialAnchorId ?: return@LaunchedEffect
        val requester = withTimeoutOrNull(1200L) {
            snapshotFlow { handle.registry.get(anchor) }.first { it != null }
        } ?: return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { requester.bringIntoView() }
    }

    val privacyTitle = stringResource(R.string.setting_system_privacy_security_title)
    val notifFoldTitle = stringResource(R.string.setting_system_notification_keepalive_title)
    val notifFoldHint = buildFoldHint(
        listOf(
            if (settings.displaySetting.enableNotificationOnMessageGeneration) enabledChip else disabledChip,
            if (keepAliveEnabled) enabledChip else disabledChip,
        )
    )
    val langIdentityTitle = stringResource(R.string.setting_system_language_identity_title)

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_system_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        CompositionLocalProvider(
            LocalSettingAnchorRegistry provides handle.registry,
            LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding + appSkinPagePadding()),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                Column(
                    modifier = Modifier.settingAnchor("SettingPreferences.top"),
                    verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
                ) {
                    Text(
                        text = privacyTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    AppLockSettingGroup(
                        appLock = settings.appLock,
                        onUpdate = { transform -> vm.updateSettings { it.copy(appLock = transform(it.appLock)) } },
                    )
                    CardGroup(modifier = Modifier.padding(horizontal = 8.dp)) {
                        item(
                            anchorId = "system.export_redact",
                            headlineContent = { Text(stringResource(R.string.setting_export_redact_title)) },
                            supportingContent = { Text(stringResource(R.string.setting_export_redact_desc)) },
                            trailingContent = {
                                Switch(
                                    checked = settings.exportRedactEnabled,
                                    onCheckedChange = { enabled ->
                                        vm.updateSettings { current -> current.copy(exportRedactEnabled = enabled) }
                                    },
                                )
                            },
                        )
                    }
                }

                CardGroup(modifier = Modifier.padding(horizontal = 8.dp)) {
                    settingAdvancedGroup(
                        title = notifFoldTitle,
                        hint = notifFoldHint,
                        foldId = "system.notification_keepalive",
                        expanded = activeFold == "system.notification_keepalive",
                        onToggle = { open -> activeFold = if (open) "system.notification_keepalive" else null },
                        highlighted = handle.highlightedAnchor.value == "system.notification_keepalive",
                    ) {
                        notificationKeepaliveFoldItems(
                            displaySetting = settings.displaySetting,
                            onUpdateDisplaySetting = { transform ->
                                vm.updateSettings { current -> current.copy(displaySetting = transform(current.displaySetting)) }
                            },
                            notificationPermissionGranted = permissionState.allPermissionsGranted,
                            onRequestNotificationPermission = { permissionState.requestPermissions() },
                            canDrawOverlays = canDrawOverlays,
                            onRequestOverlayPermission = { requestOverlayPermission() },
                            keepAliveEnabled = keepAliveEnabled,
                            keepAliveNotificationGranted = keepAliveNotificationGranted,
                            keepAliveBatteryIgnored = keepAliveBatteryIgnored,
                            onToggleKeepAlive = { checked ->
                                keepAliveEnabled = checked
                                KeepAliveService.setEnabled(context, checked)
                                when {
                                    checked && keepAliveNotificationGranted -> KeepAliveService.start(context)
                                    !checked -> KeepAliveService.stop(context)
                                }
                            },
                            onRequestBatteryOptimization = {
                                runCatching {
                                    context.startActivity(KeepAliveService.batteryOptimizationIntent(context))
                                }
                            },
                        )
                    }
                }

                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(langIdentityTitle) },
                ) {
                    item(anchorId = "system.language_link", 
                        onClick = { navController.navigate(Screen.SettingPreferencesLanguage) },
                        leadingContent = { AppSkinListItemIcon(Lucide.Languages, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_language)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_language_desc)) },
                        trailingValue = {
                            CardGroupValueChip(languageChipLabel, emphasized = langSnapshot.pack != null)
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesAppIdentity) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.SmartPhone01, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_app_identity)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_app_identity_desc)) },
                    )
                }
            }
        }
    }
}
