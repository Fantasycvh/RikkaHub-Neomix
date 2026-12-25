package app.androidrik.rikkahub.ui.pages.extensions.workspace

import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.MAX_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.MIN_TERMINAL_FONT_SIZE_SP
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.resolveTerminalEffectiveFontSizeSp
import app.androidrik.rikkahub.data.datastore.stepTerminalFontSizeSp
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.theme.CustomColors
import android.graphics.Typeface
import android.view.MotionEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import com.composables.icons.lucide.AArrowDown
import com.composables.icons.lucide.AArrowUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlin.math.abs
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.resolveColors
import app.androidrik.rikkahub.ui.hooks.rememberCurrentColorMode
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
fun WorkspaceTerminalPage(id: String) {
    val vm: WorkspaceDetailVM = koinViewModel(parameters = { parametersOf(id) })
    val state by vm.state.collectAsStateWithLifecycle()
    val sessionManager: WorkspaceTerminalSessionManager = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val appScope: AppScope = koinInject()
    val displaySetting = LocalSettings.current.displaySetting
    val terminalSkin = LocalAppSkin.current.skin.embedded.terminal
    val skinTypographyRatio = LocalAppSkin.current.skin.typography.sizeRatio
    val persistedOverride = displaySetting.terminalFontSizeSp
    val persistedEffectiveSp = resolveTerminalEffectiveFontSizeSp(
        overrideSp = persistedOverride,
        skinFontSizeSp = terminalSkin.fontSizeSp,
        skinTypographyRatio = skinTypographyRatio,
    )
    var localTerminalFontSp by remember(terminalSkin.fontSizeSp, skinTypographyRatio) {
        mutableStateOf(persistedEffectiveSp)
    }
    var pendingTargetSp by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(persistedOverride, persistedEffectiveSp) {
        val pending = pendingTargetSp
        if (pending == null) {
            localTerminalFontSp = persistedEffectiveSp
        } else if (abs(persistedEffectiveSp - pending) < 0.01f) {
            localTerminalFontSp = persistedEffectiveSp
            pendingTargetSp = null
        }
    }
    fun stepTerminalFontSize(deltaSp: Int) {
        val next = stepTerminalFontSizeSp(localTerminalFontSp, deltaSp)
        if (abs(next - localTerminalFontSp) < 0.01f) return
        localTerminalFontSp = next
        pendingTargetSp = next
        appScope.launch {
            settingsStore.update { current ->
                current.copy(displaySetting = current.displaySetting.copy(terminalFontSizeSp = next))
            }
        }
    }
    val workspace = state.workspace
    val root = workspace?.root
    val terminalStateFlow = remember(root, sessionManager) {
        root?.let(sessionManager::observeWorkspace) ?: flowOf(WorkspaceTerminalTabsState())
    }
    val terminalState by terminalStateFlow.collectAsStateWithLifecycle(
        initialValue = WorkspaceTerminalTabsState(),
    )

    LaunchedEffect(workspace?.id, workspace?.shellCompatibilityMode) {
        workspace?.let(sessionManager::ensureSession)
    }

    RikkahubTheme(colorMode = if (LocalAppSkin.current.skin.embedded.terminal.followAppColors)
        rememberCurrentColorMode() else ColorMode.DARK) {
        GlassTopBarScaffold(displaySetting = displaySetting,
            topBar = {
                TopAppBar(
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                    title = {
                        Text(
                            text = state.workspace?.name?.let { stringResource(R.string.workspace_terminal_title_with_name, it) } ?: stringResource(R.string.workspace_terminal_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { BackButton() },
                    actions = {
                        val decreaseDescription = stringResource(R.string.workspace_terminal_font_size_decrease)
                        val increaseDescription = stringResource(R.string.workspace_terminal_font_size_increase)
                        val newTabDescription = stringResource(R.string.workspace_terminal_new_tab)
                        IconButton(
                            onClick = { stepTerminalFontSize(-1) },
                            enabled = localTerminalFontSp > MIN_TERMINAL_FONT_SIZE_SP + 0.01f,
                            modifier = Modifier.semantics {
                                contentDescription = decreaseDescription
                            },
                        ) {
                            Icon(Lucide.AArrowDown, contentDescription = null)
                        }
                        IconButton(
                            onClick = { stepTerminalFontSize(1) },
                            enabled = localTerminalFontSp < MAX_TERMINAL_FONT_SIZE_SP - 0.01f,
                            modifier = Modifier.semantics {
                                contentDescription = increaseDescription
                            },
                        ) {
                            Icon(Lucide.AArrowUp, contentDescription = null)
                        }
                        IconButton(
                            onClick = { workspace?.let(sessionManager::createTab) },
                            enabled = root != null && !terminalState.isCreating,
                            modifier = Modifier.semantics {
                                contentDescription = newTabDescription
                            },
                        ) {
                            Icon(Lucide.Plus, contentDescription = null)
                        }
                    },
                )
            },
        ) { innerPadding ->
            WorkspaceTerminalContent(
                root = root,
                state = terminalState,
                contentPadding = innerPadding,
                terminalFontSizeSp = localTerminalFontSp,
                onStepFontSize = ::stepTerminalFontSize,
                onSelectTab = { tabId ->
                    root?.let { sessionManager.selectTab(it, tabId) }
                },
                onCloseTab = { tabId ->
                    root?.let { sessionManager.closeTab(it, tabId) }
                },
            )
        }
    }
}

@Composable
private fun WorkspaceTerminalContent(
    root: String?,
    state: WorkspaceTerminalTabsState,
    contentPadding: PaddingValues,
    terminalFontSizeSp: Float,
    onStepFontSize: (Int) -> Unit,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
) {
    if (root == null || state.tabs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    state.errorMessage != null -> state.errorMessage
                    root == null || state.isCreating || state.readiness == WorkspaceTerminalReadiness.Loading -> {
                        stringResource(R.string.workspace_terminal_loading)
                    }
                    state.readiness == WorkspaceTerminalReadiness.NotInstalled -> {
                        stringResource(R.string.workspace_terminal_not_installed)
                    }
                    else -> stringResource(R.string.workspace_terminal_no_tabs)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            )
        }
        return
    }
    val selectedIndex = state.tabs.indexOfFirst { it.id == state.selectedTabId }
        .takeIf { it >= 0 }
        ?: 0
    val selectedTab = state.tabs[selectedIndex]

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            // 按 IME 动画终态尺寸一次性调整——避免每帧 SIGWINCH 导致终端重排与键盘手势抖动（上游 1d86b3c1 / #1861）
            .windowInsetsPadding(WindowInsets.imeAnimationTarget),
        color = Color(LocalAppSkin.current.skin.embedded.terminal.resolveColors(MaterialTheme.colorScheme).background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(stringResource(R.string.workspace_terminal_lock_notice),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            @OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
            SecondaryScrollableTabRow(
                selectedTabIndex = selectedIndex,
                edgePadding = 0.dp,
                // 加宽 tab，切换（点击标题区）与关闭（尾部 ×）分区明确（上游 104040df）
                minTabWidth = 96.dp,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                state.tabs.forEach { tab ->
                    val tabDescription = if (tab.title != null) {
                        stringResource(R.string.workspace_terminal_tab, tab.number) + " · " + tab.title
                    } else {
                        stringResource(R.string.workspace_terminal_tab, tab.number)
                    }
                    Tab(
                        selected = selectedTab.id == tab.id,
                        onClick = { onSelectTab(tab.id) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics {
                                contentDescription = tabDescription
                            },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            val isSelectedTab = selectedTab.id == tab.id
                            Text(
                                text = tab.title ?: tab.number.toString(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                                // 选中 tab 的 PTY 标题走 marquee，未选中省略截断
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (isSelectedTab && tab.title != null) {
                                            Modifier.basicMarquee()
                                        } else {
                                            Modifier
                                        }
                                    ),
                            )
                            val closeDescription = stringResource(
                                R.string.workspace_terminal_close_tab,
                                tab.number,
                            )
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .semantics {
                                        contentDescription = closeDescription
                                    },
                            ) {
                                Icon(Lucide.X, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            WorkspaceTerminalTabContent(
                tab = selectedTab,
                terminalFontSizeSp = terminalFontSizeSp,
                onStepFontSize = onStepFontSize,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun WorkspaceTerminalTabContent(
    tab: WorkspaceTerminalTab,
    modifier: Modifier = Modifier,
    terminalFontSizeSp: Float? = null,
    onStepFontSize: ((Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val terminalSkin = LocalAppSkin.current.skin.embedded.terminal
    val skinTypographyRatio = LocalAppSkin.current.skin.typography.sizeRatio
    val displaySetting = LocalSettings.current.displaySetting
    val resolvedSp = terminalFontSizeSp ?: resolveTerminalEffectiveFontSizeSp(
        overrideSp = displaySetting.terminalFontSizeSp,
        skinFontSizeSp = terminalSkin.fontSizeSp,
        skinTypographyRatio = skinTypographyRatio,
    )
    val terminalTextSizePx = with(LocalDensity.current) { resolvedSp.sp.roundToPx() }
    val terminalColors = terminalSkin.resolveColors(MaterialTheme.colorScheme)
    val latestColors by rememberUpdatedState(terminalColors)
    val latestTab by rememberUpdatedState(tab)
    val latestOnStepFontSize by rememberUpdatedState(onStepFontSize)
    val terminalTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }
    var controlDown by remember(tab.id) { mutableStateOf(false) }
    var altDown by remember(tab.id) { mutableStateOf(false) }
    val viewClient = remember(tab.id) {
        WorkspaceTerminalViewClient(context)
    }
    viewClient.controlDown = controlDown
    viewClient.altDown = altDown
    viewClient.onStepFontSize = { delta -> latestOnStepFontSize?.invoke(delta) }

    DisposableEffect(tab.id, viewClient) {
        onDispose {
            if (tab.client.terminalView === viewClient.terminalView) {
                tab.client.terminalView = null
            }
            viewClient.terminalView = null
        }
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    TerminalView(viewContext, null).apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setTextSize(terminalTextSizePx)
                        viewClient.appliedTextSizePx = terminalTextSizePx
                        setTypeface(terminalTypeface)
                        setTerminalViewClient(viewClient)
                        attachSession(tab.session)
                        tab.client.updateSkinColors(tab.session, terminalColors)
                        // Emulator creation can wait until the first non-zero view size, with no shell output yet.
                        addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                            latestTab.client.updateSkinColors(latestTab.session, latestColors)
                            view.invalidate()
                        }
                        tab.client.terminalView = this
                        viewClient.terminalView = this
                        setOnTouchListener { _, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                viewClient.focusAndShowKeyboard()
                            }
                            false
                        }
                        post {
                            viewClient.focusAndShowKeyboard()
                        }
                    }
                },
                update = { terminalView ->
                    terminalView.isFocusable = true
                    terminalView.isFocusableInTouchMode = true
                    if (viewClient.appliedTextSizePx != terminalTextSizePx) {
                        terminalView.setTextSize(terminalTextSizePx)
                        viewClient.appliedTextSizePx = terminalTextSizePx
                    }
                    terminalView.setTypeface(terminalTypeface)
                    terminalView.setTerminalViewClient(viewClient)
                    tab.client.terminalView = terminalView
                    viewClient.terminalView = terminalView
                    terminalView.setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            viewClient.focusAndShowKeyboard()
                        }
                        false
                    }
                    terminalView.attachSession(tab.session)
                    tab.client.updateSkinColors(tab.session, terminalColors)
                    terminalView.onScreenUpdated()
                },
            )
            if (tab.finished) {
                Text(
                    text = stringResource(R.string.workspace_terminal_exited),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                )
            }
        }
        TerminalExtraKeysBar(
            controlDown = controlDown,
            altDown = altDown,
            onControlToggle = { controlDown = !controlDown },
            onAltToggle = { altDown = !altDown },
            onSendText = { tab.session.writeText(it) },
        )
    }
}

@Composable
private fun TerminalExtraKeysBar(
    controlDown: Boolean,
    altDown: Boolean,
    onControlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSendText: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TerminalExtraKey("ESC") { onSendText("\u001B") }
        TerminalExtraKey("TAB") { onSendText("\t") }
        TerminalExtraKey("CTRL", selected = controlDown, onClick = onControlToggle)
        TerminalExtraKey("ALT", selected = altDown, onClick = onAltToggle)
        TerminalExtraKey("-") { onSendText("-") }
        TerminalExtraKey("/") { onSendText("/") }
        TerminalExtraKey("|") { onSendText("|") }
        TerminalExtraKey("←") { onSendText("\u001B[D") }
        TerminalExtraKey("↓") { onSendText("\u001B[B") }
        TerminalExtraKey("↑") { onSendText("\u001B[A") }
        TerminalExtraKey("→") { onSendText("\u001B[C") }
        TerminalExtraKey("HOME") { onSendText("\u001B[H") }
        TerminalExtraKey("END") { onSendText("\u001B[F") }
    }
}

@Composable
private fun TerminalExtraKey(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = Modifier
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                },
                shape = appSkinRoundedShape(6f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
        },
    )
}

private fun TerminalSession.writeText(text: String) {
    val bytes = text.toByteArray()
    write(bytes, 0, bytes.size)
}
