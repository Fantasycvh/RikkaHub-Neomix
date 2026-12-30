package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.GlobalProxySetting
import app.androidrik.rikkahub.data.datastore.ProxyType
import app.androidrik.rikkahub.BuildConfig
import app.androidrik.rikkahub.data.network.isValidUserAgent
import app.androidrik.rikkahub.di.FORCE_HTTP1_PREFERENCE
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSwitch
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.rememberLocalNetworkPermissionState
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.web.WebServerManager
import org.koin.compose.koinInject
import app.androidrik.rikkahub.ui.hooks.HiddenTextTransformation
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import androidx.compose.runtime.CompositionLocalProvider
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

/**
 * 设置 → 偏好 → 网络：共享客户端的默认 User-Agent 和全局代理。
 */
@Composable
fun SettingPreferencesNetworkPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var proxy by remember(settings) { mutableStateOf(settings.globalProxy) }
    var forceHttp1 by rememberSharedPreferenceBoolean(FORCE_HTTP1_PREFERENCE, false)
    val navController = LocalNavController.current
    val webServerManager: WebServerManager = koinInject()
    val webServerState by webServerManager.state.collectAsStateWithLifecycle()
    val localNetworkPermission = rememberLocalNetworkPermissionState()
    localNetworkPermission?.let { PermissionManager(it) }

    // 非文本控件：本地镜像先反馈，落盘走字段级 transform（不读 settings 快照）。
    fun update(transform: (GlobalProxySetting) -> GlobalProxySetting) {
        proxy = transform(proxy)
        vm.updateSettings { it.copy(globalProxy = transform(it.globalProxy)) }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val handle = rememberSettingRevealHost(spec = networkPageSpec, settings = settings, onSelectTab = { }, onExpandFold = { }, pageTopAnchorId = networkPageSpec.pageTopAnchorId)
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.setting_page_preferences_network)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding + PaddingValues(16.dp))
                    .settingAnchor("SettingPreferencesNetwork.top"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Card(modifier = Modifier.settingAnchor("network.user_agent"), colors = CustomColors.cardColorsOnSurfaceContainer) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.setting_network_user_agent_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val userAgentState = rememberPersistedTextFieldState(
                            externalValue = settings.globalUserAgent,
                            resetKey = settings.init,
                            onCommit = { text ->
                                if (isValidUserAgent(text)) {
                                    vm.updateSettings { it.copy(globalUserAgent = text.trim()) }
                                }
                            },
                        )
                        val valid = isValidUserAgent(userAgentState.text)
                        OutlinedTextField(
                            state = userAgentState,
                            label = { Text("User-Agent") },
                            placeholder = { Text("RikkaHub-Android/${BuildConfig.VERSION_NAME}") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            isError = !valid,
                            supportingText = {
                                Text(stringResource(
                                    if (valid) R.string.setting_network_user_agent_desc
                                    else R.string.setting_network_user_agent_invalid,
                                ))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        // 强制 HTTP/1.1：部分代理对 HTTP/2 大请求兼容性不好，长对话会报 stream was reset。
                        // 协议在 OkHttpClient 构建时决定，切换后需重启应用生效。
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.setting_page_preferences_network_force_http1),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.setting_page_preferences_network_force_http1_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppSwitch(
                                checked = forceHttp1,
                                onCheckedChange = { forceHttp1 = it },
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.setting_network_proxy_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Card(modifier = Modifier.settingAnchor("network.proxy"), colors = CustomColors.cardColorsOnSurfaceContainer) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_network_proxy_title),
                                style = MaterialTheme.typography.titleSmall,
                            )

                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val types = ProxyType.entries
                                types.forEachIndexed { index, type ->
                                    SegmentedButton(
                                        shape = SegmentedButtonDefaults.itemShape(index, types.size),
                                        label = { Text(proxyTypeLabel(type)) },
                                        selected = proxy.type == type,
                                        onClick = { update { it.copy(type = type) } },
                                    )
                                }
                            }

                            if (proxy.type != ProxyType.NONE) {
                                // 本地权威编辑态 + 去抖单向写出（AGENTS「TextField Host Rules」第 4 条；
                                // 范本 1808d418f）。旧写法 `value = proxy.host` 绑 settingsFlow 的本地
                                // 镜像，每次落盘回声都可能把旧值回灌活跃编辑框 ⇒ 逐字符抖动/丢字。
                                // resetKey = settings.init：首帧占位 Settings（init = true）加载完成后
                                // 只重建一次本地态，不把占位值钉死、也不在加载完成时把占位值写回去。
                                val hostState = rememberPersistedTextFieldState(
                                    externalValue = proxy.host,
                                    resetKey = settings.init,
                                    onCommit = { text ->
                                        proxy = proxy.copy(host = text)
                                        vm.updateSettings { it.copy(globalProxy = it.globalProxy.copy(host = text)) }
                                    },
                                )
                                OutlinedTextField(
                                    state = hostState,
                                    label = { Text(stringResource(R.string.setting_provider_page_proxy_host)) },
                                    modifier = Modifier.fillMaxWidth().settingAnchor("network.proxy_host"),
                                )
                                // 端口：本地权威 + 250ms 去抖写 + 离页补写（同 host/username/password）。
                                // 解析只发生在 onCommit，不把 Int 投影回填活跃编辑框；落盘走字段级
                                // transform（旧写法逐键 `settings.copy(globalProxy = ...)` 整份快照写）。
                                val portState = rememberPersistedTextFieldState(
                                    externalValue = proxy.port.takeIf { it > 0 }?.toString() ?: "",
                                    resetKey = settings.init,
                                    onCommit = { text ->
                                        val port = text.trim().toIntOrNull() ?: 0
                                        proxy = proxy.copy(port = port)
                                        vm.updateSettings { it.copy(globalProxy = it.globalProxy.copy(port = port)) }
                                    },
                                )
                                OutlinedTextField(
                                    state = portState,
                                    label = { Text(stringResource(R.string.setting_provider_page_proxy_port)) },
                                    modifier = Modifier.fillMaxWidth().settingAnchor("network.proxy_port"),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                )
                                val usernameState = rememberPersistedTextFieldState(
                                    externalValue = proxy.username,
                                    resetKey = settings.init,
                                    onCommit = { text ->
                                        proxy = proxy.copy(username = text)
                                        vm.updateSettings { it.copy(globalProxy = it.globalProxy.copy(username = text)) }
                                    },
                                )
                                OutlinedTextField(
                                    state = usernameState,
                                    label = { Text(stringResource(R.string.setting_provider_page_proxy_username)) },
                                    modifier = Modifier.fillMaxWidth().settingAnchor("network.proxy_username"),
                                )
                                val passwordState = rememberPersistedTextFieldState(
                                    externalValue = proxy.password,
                                    resetKey = settings.init,
                                    onCommit = { text ->
                                        proxy = proxy.copy(password = text)
                                        vm.updateSettings { it.copy(globalProxy = it.globalProxy.copy(password = text)) }
                                    },
                                )
                                OutlinedTextField(
                                    state = passwordState,
                                    label = { Text(stringResource(R.string.setting_provider_page_proxy_password)) },
                                    modifier = Modifier.fillMaxWidth().settingAnchor("network.proxy_password"),
                                    // 状态版 OutlinedTextField 没有 visualTransformation，用等长
                                    // OutputTransformation 掩码（长度不变，光标/选区映射保持原样）。
                                    outputTransformation = HiddenTextTransformation,
                                )
                            }
                        }
                    }
                CardGroup {
                    item(
                        onClick = { navController.navigate(Screen.SettingWeb) },
                        headlineContent = { Text(stringResource(R.string.setting_network_web_remote_title)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_web_server_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (webServerState.isRunning) {
                                    stringResource(R.string.setting_page_summary_web_running, webServerState.port)
                                } else {
                                    stringResource(R.string.setting_page_summary_web_stopped)
                                },
                                emphasized = webServerState.isRunning,
                            )
                        },
                    )
                    localNetworkPermission?.let { lanPermission ->
                        val granted = lanPermission.allRequiredPermissionsGranted
                        item(
                            onClick = { if (!granted) lanPermission.requestPermissions() },
                            headlineContent = { Text(stringResource(R.string.permission_local_network)) },
                            supportingContent = { Text(stringResource(R.string.setting_network_lan_permission_desc)) },
                            trailingValue = {
                                CardGroupValueChip(
                                    text = stringResource(
                                        if (granted) R.string.setting_preferences_chip_enabled else R.string.setting_preferences_chip_disabled
                                    ),
                                    emphasized = granted,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun proxyTypeLabel(type: ProxyType): String = when (type) {
    ProxyType.NONE -> stringResource(R.string.setting_provider_page_proxy_none)
    ProxyType.HTTP -> stringResource(R.string.setting_provider_page_proxy_http)
    ProxyType.SOCKS5 -> stringResource(R.string.setting_provider_page_proxy_socks5)
}
