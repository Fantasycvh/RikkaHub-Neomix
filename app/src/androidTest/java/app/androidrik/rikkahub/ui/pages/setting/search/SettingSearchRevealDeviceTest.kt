package app.androidrik.rikkahub.ui.pages.setting.search

import android.os.ParcelFileDescriptor

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.context.LocalASRState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalTTSState
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.rememberCustomAsrState
import app.androidrik.rikkahub.ui.hooks.rememberCustomTtsState
import app.androidrik.rikkahub.ui.pages.setting.SettingMediaPage
import app.androidrik.rikkahub.ui.pages.setting.mediaPageSpec
import app.androidrik.rikkahub.ui.pages.setting.storageHubPageSpec
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

/**
 * SPEC IA-RoundA §6.7 / §6.9 / §6.10 真机 Compose 验收（仅在隔离包 nativeverification.debug 运行）。
 * - 自包含执行器用例全部使用独立 `SettingSearchRevealChannel` 与内存 Settings，不写持久化存储。
 * - 生产 `SettingMediaPage` 用例快照 `SettingsStore.settingsFlow.value` 并在 finally 原样恢复。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
class SettingSearchRevealDeviceTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var activity: SketchTestHostActivity

    @Before
    fun launchHost() {
        assertIsolatedPackage()
        // 与 CodeBlockPreviewDeviceTest 一致：shell am start -W 绕过 ROM 对测试进程后台拉 Activity 的拦截
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(
                "am start -W -n ${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity",
            ),
        ).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>()
                .lastOrNull() ?: error("No RESUMED SketchTestHostActivity after shell am start -W")
        }
    }

    @After
    fun closeHost() {
        if (::activity.isInitialized) {
            instrumentation.runOnMainSync { activity.finish() }
        }
        compose.waitForIdle()
    }

    private fun setContentOnHost(content: @Composable () -> Unit) {
        instrumentation.runOnMainSync {
            activity.setContent(content = content)
        }
        compose.waitForIdle()
    }

    private fun assertIsolatedPackage() {
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
    }

    private fun twoRowSpec(fold: String? = null): SettingPageSpec = SettingPageSpec(
        route = Screen.SettingPreferencesGeneral,
        pageTitleRes = R.string.setting_chat_input_title,
        folds = if (fold != null) setOf(fold) else emptySet(),
        anchorIds = setOf("SettingPreferencesGeneral.top", "dev.parent_switch", "dev.child_row", "dev.row_a", "dev.row_b"),
        pageTopAnchorId = "SettingPreferencesGeneral.top",
        items = listOf(
            SettingItemSpec(
                id = "dev.parent",
                title = R.string.setting_display_page_paste_long_text_as_file_title,
                target = SettingDestination(
                    route = Screen.SettingPreferencesGeneral,
                    anchorId = "dev.parent_switch",
                    fallbackAnchorId = "SettingPreferencesGeneral.top",
                ),
            ),
            SettingItemSpec(
                id = "dev.child",
                title = R.string.setting_display_page_paste_long_text_threshold_title,
                target = SettingDestination(
                    route = Screen.SettingPreferencesGeneral,
                    foldId = fold,
                    anchorId = "dev.child_row",
                    fallbackAnchorId = "dev.parent_switch",
                ),
                visibleWhen = { it.displaySetting.pasteLongTextAsFile },
                parentSwitchTitle = R.string.setting_display_page_paste_long_text_as_file_title,
            ),
        ),
    )

    @Test
    fun revealExpandsCollapsedFoldLandsAfterHighlightAndNeverMutatesSettings() {
        assertIsolatedPackage()
        val spec = twoRowSpec(fold = "dev.fold")
        val childTarget = spec.items[1].target
        val settingsState = mutableStateOf(Settings(displaySetting = DisplaySetting(pasteLongTextAsFile = true)))
        val activeFold = mutableStateOf<String?>(null)
        val channel = SettingSearchRevealChannel()
        lateinit var handle: SettingRevealHostHandle

        setContentOnHost {
            MaterialTheme {
                handle = rememberSettingRevealHost(
                    spec = spec,
                    settings = settingsState.value,
                    onSelectTab = {},
                    onExpandFold = { f -> activeFold.value = f },
                    channel = channel,
                )
                CompositionLocalProvider(
                    LocalSettingAnchorRegistry provides handle.registry,
                    LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .settingAnchor("SettingPreferencesGeneral.top"),
                    ) {
                        Text("TOP_ANCHOR")
                        Spacer(Modifier.height(700.dp))
                        CardGroup {
                            item(
                                anchorId = "dev.parent_switch",
                                headlineContent = { Text("PARENT_ROW") },
                                trailingContent = {
                                    Switch(
                                        checked = settingsState.value.displaySetting.pasteLongTextAsFile,
                                        onCheckedChange = { v ->
                                            settingsState.value = settingsState.value.copy(
                                                displaySetting = settingsState.value.displaySetting.copy(pasteLongTextAsFile = v),
                                            )
                                        },
                                        modifier = Modifier.testTag("parent_switch"),
                                    )
                                },
                            )
                            settingAdvancedGroup(
                                title = "DEV_FOLD",
                                hint = "hint",
                                foldId = "dev.fold",
                                expanded = activeFold.value == "dev.fold",
                                onToggle = { open -> activeFold.value = if (open) "dev.fold" else null },
                            ) {
                                item(anchorId = "dev.child_row", headlineContent = { Text("CHILD_ROW") })
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        // 起步全折叠：子行未组合
        assertEquals(0, compose.onAllNodesWithText("CHILD_ROW").fetchSemanticsNodes().size)
        val beforeOn = settingsState.value
        channel.request(childTarget)
        compose.waitUntil(5000) { handle.highlightedAnchor.value == "dev.child_row" }

        assertEquals("child_row fold must be expanded", "dev.fold", activeFold.value)
        assertNull("pending token must be completed once highlight starts", channel.pending.value)
        assertNull(handle.lastResolutionError.value)
        assertEquals("reveal must not mutate Settings", beforeOn, settingsState.value)
        compose.onNodeWithText("CHILD_ROW").assertIsDisplayed()
        compose.onNodeWithTag("parent_switch")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.On))

        // 高亮 1200ms 期间不被 complete(token) 打断：700ms 时仍在高亮
        Thread.sleep(700)
        assertEquals("dev.child_row", handle.highlightedAnchor.value)
        compose.waitUntil(3000) { handle.highlightedAnchor.value == null }

        // 父开关关闭：落兜底锚点（父行），绝不自动打开 Switch
        compose.runOnIdle {
            activeFold.value = null
            settingsState.value = Settings(displaySetting = DisplaySetting(pasteLongTextAsFile = false))
        }
        val beforeOff = settingsState.value
        channel.request(childTarget)
        compose.waitUntil(5000) { handle.highlightedAnchor.value == "dev.parent_switch" }

        assertNull(channel.pending.value)
        assertNull(handle.lastResolutionError.value)
        assertEquals(beforeOff, settingsState.value)
        assertFalse(settingsState.value.displaySetting.pasteLongTextAsFile)
        compose.onNodeWithTag("parent_switch")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.Off))
        compose.onNodeWithText("PARENT_ROW").assertIsDisplayed()
    }

    @Test
    fun formAndStandaloneAnchorsPaintOnlyWhileSelected() {
        val active = mutableStateOf<String?>(null)
        val registry = SettingAnchorRegistry()
        setContentOnHost {
            RikkahubTheme(ColorMode.LIGHT) {
                CompositionLocalProvider(
                    LocalSettingAnchorRegistry provides registry,
                    LocalActiveSettingAnchorHighlight provides active.value,
                ) {
                    Column {
                        CardGroup {
                            formItem(anchorId = "form") {
                                Spacer(Modifier.testTag("form").fillMaxWidth().height(64.dp))
                            }
                        }
                        Spacer(
                            Modifier.testTag("standalone").fillMaxWidth().height(64.dp)
                                .settingAnchor("standalone").background(Color.White),
                        )
                    }
                }
            }
        }
        fun sample(tag: String): Color {
            val pixels = compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap()
            val x = if (tag == "form") pixels.width / 2 else 1
            return pixels[x, pixels.height / 2]
        }
        val initial = listOf(sample("form"), sample("standalone"))
        compose.runOnIdle { active.value = "form" }
        assertNotEquals(initial[0], sample("form"))
        assertEquals(initial[1], sample("standalone"))
        compose.runOnIdle { active.value = "standalone" }
        assertEquals(initial[0], sample("form"))
        assertNotEquals(initial[1], sample("standalone"))
        compose.runOnIdle { active.value = null }
        assertEquals(initial[1], sample("standalone"))
    }

    @Test
    fun offscreenAnchorIsComposedBeforeWaitingForRegistration() {
        val spec = twoRowSpec()
        val channel = SettingSearchRevealChannel()
        val registry = SettingAnchorRegistry()
        val child = spec.items[1].target
        setContentOnHost {
            val state = rememberLazyListState()
            val handle = rememberSettingRevealHost(
                spec = spec,
                settings = Settings(displaySetting = DisplaySetting(pasteLongTextAsFile = true)),
                onSelectTab = {}, onExpandFold = {}, registry = registry, channel = channel,
                prepareAnchor = { if (it == child.anchorId) state.scrollToItem(20) },
            )
            CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry) {
                LazyColumn(Modifier.height(200.dp), state = state) {
                    items(20) { Spacer(Modifier.height(100.dp)) }
                    item { Text("OFFSCREEN_CHILD", modifier = Modifier.settingAnchor(child.anchorId)) }
                }
            }
        }
        compose.runOnIdle {
            assertNull(registry.get(child.anchorId))
            channel.request(child)
        }
        compose.waitUntil(5_000) { channel.pending.value == null }
        compose.onNodeWithText("OFFSCREEN_CHILD").assertIsDisplayed()
    }

    @Test
    fun rapidAToBRequestCancelsAAndLandsOnlyOnB() {
        assertIsolatedPackage()
        val spec = twoRowSpec(fold = null)
        val channel = SettingSearchRevealChannel()
        val targetA = spec.items[1].target.copy(foldId = null, anchorId = "dev.missing_a", fallbackAnchorId = "dev.missing_a_fb")
        val targetB = SettingDestination(
            route = Screen.SettingPreferencesGeneral,
            anchorId = "dev.row_b",
            fallbackAnchorId = "SettingPreferencesGeneral.top",
        )
        lateinit var handle: SettingRevealHostHandle

        setContentOnHost {
            MaterialTheme {
                handle = rememberSettingRevealHost(
                    spec = spec,
                    settings = Settings(),
                    onSelectTab = {},
                    onExpandFold = {},
                    channel = channel,
                )
                CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .settingAnchor("SettingPreferencesGeneral.top"),
                    ) {
                        Spacer(Modifier.height(300.dp))
                        Box(Modifier.fillMaxWidth().height(56.dp).settingAnchor("dev.row_a")) { Text("ROW_A") }
                        Spacer(Modifier.height(1200.dp))
                        Box(Modifier.fillMaxWidth().height(56.dp).settingAnchor("dev.row_b")) { Text("ROW_B") }
                    }
                }
            }
        }
        compose.waitForIdle()

        channel.request(targetA)
        val tokenA = channel.pending.value!!.token
        SystemClock.sleep(50)
        channel.request(targetB)
        val tokenB = channel.pending.value!!.token
        assertNotEquals(tokenA, tokenB)

        // 迟到的 A complete 清不掉 B
        channel.complete(tokenA)
        assertEquals(tokenB, channel.pending.value?.token)

        compose.waitUntil(5000) { handle.highlightedAnchor.value == "dev.row_b" && channel.pending.value == null }
        assertEquals("dev.row_b", handle.highlightedAnchor.value)
        compose.onNodeWithText("ROW_B").assertIsDisplayed()
        compose.waitUntil(3000) { handle.highlightedAnchor.value == null }
        assertNull(channel.pending.value)
        assertNull(handle.highlightedAnchor.value)
    }

    @Test
    fun mediaPageSpecS3SevenItemsLandOnTab1AndTtsAsrItemsLandOnTab2InnerTabs() {
        assertIsolatedPackage()
        assertEquals(1, MediaTab.ASSET_STORAGE.index)
        assertEquals(2, MediaTab.SPEECH.index)

        val s3Items = mediaPageSpec.items.filter { it.id.startsWith("media.s3.") }
        assertEquals(7, s3Items.size)
        assertTrue(s3Items.all { it.target.tab == MediaTab.ASSET_STORAGE })

        val selectedTab = mutableIntStateOf(0)
        val speechInnerTab = mutableIntStateOf(0)
        val channel = SettingSearchRevealChannel()
        val initialSettings = Settings()
        val settingsState = mutableStateOf(initialSettings)
        lateinit var handle: SettingRevealHostHandle

        setContentOnHost {
            MaterialTheme {
                handle = rememberSettingRevealHost(
                    spec = mediaPageSpec,
                    settings = settingsState.value,
                    onSelectTab = { tab -> selectedTab.intValue = tab.index },
                    onExpandFold = { fold ->
                        if (fold == "media.speech_inner_asr") speechInnerTab.intValue = 1
                        if (fold == "media.speech_inner_tts") speechInnerTab.intValue = 0
                    },
                    currentTab = { selectedTab.intValue },
                    channel = channel,
                )
                CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .settingAnchor("SettingMedia.top"),
                    ) {
                        when (selectedTab.intValue) {
                            1 -> {
                                Text("S3_TAB_BODY")
                                for (id in listOf(
                                    "media.s3.endpoint", "media.s3.access_key_id", "media.s3.secret_access_key",
                                    "media.s3.bucket", "media.s3.path_style", "media.s3.region", "media.s3.test_connection",
                                )) {
                                    Box(Modifier.fillMaxWidth().height(72.dp).settingAnchor(id)) { Text(id) }
                                }
                            }
                            2 -> {
                                Text("SPEECH_TAB_BODY")
                                if (speechInnerTab.intValue == 0) {
                                    Box(Modifier.fillMaxWidth().height(48.dp).settingAnchor("media.speech_tts_tab")) { Text("tts tab") }
                                    for (id in listOf(
                                        "media.tts_only_quoted", "media.tts_outside_brackets",
                                        "media.tts_auto_play", "media.tts_playback_speed", "media.tts_add_provider",
                                    )) {
                                        Box(Modifier.fillMaxWidth().height(96.dp).settingAnchor(id)) { Text(id) }
                                    }
                                } else {
                                    Box(Modifier.fillMaxWidth().height(96.dp).settingAnchor("media.asr_add_provider")) { Text("asr add") }
                                }
                            }
                            else -> Text("PROVIDERS_TAB_BODY")
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        for (item in s3Items) {
            compose.runOnIdle { selectedTab.intValue = 0 }
            channel.request(item.target)
            compose.waitUntil(5000) {
                handle.highlightedAnchor.value == item.target.anchorId && channel.pending.value == null
            }
            assertEquals("S3 ${item.id} must land on ASSET_STORAGE tab 1", 1, selectedTab.intValue)
            assertNull(handle.lastResolutionError.value)
            assertEquals(initialSettings, settingsState.value)
        }

        // TTS：从 Tab 0 且内部停在不正确的 ASR 子页 → 切 Tab 2 + 切内部 TTS 子页并命中锚点
        compose.runOnIdle {
            selectedTab.intValue = 0
            speechInnerTab.intValue = 1
        }
        val ttsItem = mediaPageSpec.items.first { it.id == "media.tts_only_quoted" }
        channel.request(ttsItem.target)
        compose.waitUntil(5000) {
            handle.highlightedAnchor.value == "media.tts_only_quoted" && channel.pending.value == null
        }
        assertEquals(MediaTab.SPEECH.index, selectedTab.intValue)
        assertEquals(0, speechInnerTab.intValue)
        assertNull(handle.lastResolutionError.value)
        compose.onNodeWithText("SPEECH_TAB_BODY").assertIsDisplayed()

        // ASR：内部从 TTS 切到 ASR 子页
        compose.runOnIdle { speechInnerTab.intValue = 0 }
        val asrItem = mediaPageSpec.items.first { it.id == "media.asr_add_provider" }
        channel.request(asrItem.target)
        compose.waitUntil(5000) {
            handle.highlightedAnchor.value == "media.asr_add_provider" && channel.pending.value == null
        }
        assertEquals(MediaTab.SPEECH.index, selectedTab.intValue)
        assertEquals(1, speechInnerTab.intValue)
        assertNull(handle.lastResolutionError.value)
        assertEquals(initialSettings, settingsState.value)
    }

    @Test
    fun compatRouteKeysHandledByCanonicalHostsAndSameRouteInlineDoesNotRepush() {
        assertIsolatedPackage()
        // 1) 纯 Navigator：同路由（首页内联命中首页）不重复压栈且清内联查询；跨路由才 push
        val channel = SettingSearchRevealChannel()
        val stack = mutableListOf<NavKey>(Screen.Setting)
        val nav = Navigator(stack)
        val homeTarget = SettingDestination(
            route = Screen.Setting,
            foldId = SettingAdvancedSection.USER_PROFILE,
            anchorId = "home.user_profile",
            fallbackAnchorId = "Setting.top",
        )
        var cleared = 0
        openSettingSearchResult(nav, Screen.Setting, homeTarget, clearInlineQuery = { cleared++ }, channel = channel)
        assertEquals(listOf(Screen.Setting), stack)
        assertEquals(1, cleared)
        assertEquals(homeTarget, channel.pending.value?.target)

        // 旧 UI 代理路由 source target 经统一入口归一为 canonical 路由
        val legacyUi = SettingDestination(
            route = Screen.SettingPreferencesUI,
            foldId = SettingAdvancedSection.UI_GLASS,
            anchorId = SettingAdvancedSection.UI_GLASS,
            fallbackAnchorId = "top",
        )
        openSettingSearchResult(nav, Screen.Setting, legacyUi, channel = channel)
        assertEquals(Screen.Setting, stack.first())
        assertEquals(Screen.SettingAppearanceInteraction, stack.last())
        assertFalse(stack.last() in legacyAliasRoutes)
        channel.clear()

        // 2) 兼容 key 渲染下宿主仍处理 canonical target.route（SPEC §6.7）：模拟 SettingStorageHubPage 由旧 Screen.SettingStorage 打开
        val storageTab = mutableIntStateOf(0)
        val storageChannel = SettingSearchRevealChannel()
        lateinit var storageHandle: SettingRevealHostHandle
        setContentOnHost {
            MaterialTheme {
                storageHandle = rememberSettingRevealHost(
                    spec = storageHubPageSpec,
                    settings = Settings(),
                    onSelectTab = { tab -> storageTab.intValue = tab.index },
                    onExpandFold = {},
                    channel = storageChannel,
                )
                CompositionLocalProvider(LocalSettingAnchorRegistry provides storageHandle.registry) {
                    Column(Modifier.fillMaxSize().settingAnchor("SettingFiles.top")) {
                        if (storageTab.intValue == 1) {
                            Box(Modifier.fillMaxWidth().height(48.dp).settingAnchor("storage.cache_content")) { Text("cache") }
                            Box(Modifier.fillMaxWidth().height(96.dp).settingAnchor("storage.clean_cache")) { Text("clean") }
                        } else {
                            Box(Modifier.fillMaxWidth().height(48.dp).settingAnchor("storage.files_content")) { Text("files") }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(1, StorageTab.CACHE.index)
        val cleanItem = storageHubPageSpec.items.first { it.id == "storage.clean_cache" }
        storageChannel.request(cleanItem.target)
        compose.waitUntil(5000) {
            storageHandle.highlightedAnchor.value == "storage.clean_cache" && storageChannel.pending.value == null
        }
        assertEquals(StorageTab.CACHE.index, storageTab.intValue)
        assertNull(storageHandle.lastResolutionError.value)
    }

    @Test
    fun settingScopeBadgeHasNoButtonSemanticsAndRowsHave48dpTouchTarget() {
        assertIsolatedPackage()
        val kinds = listOf(
            SettingScopeKind.INHERITED,
            SettingScopeKind.SESSION_OVERRIDE,
            SettingScopeKind.SESSION_LOCAL,
            SettingScopeKind.MODEL_BUILTIN_GLOBAL,
        )
        setContentOnHost {
            MaterialTheme {
                Column {
                    kinds.forEachIndexed { i, k ->
                        SettingScopeBadge(kind = k, modifier = Modifier.testTag("badge_$i"))
                    }
                    CardGroup {
                        item(headlineContent = { Text("TOUCH_ROW") })
                    }
                }
            }
        }
        compose.waitForIdle()
        for (i in kinds.indices) {
            val node = compose.onNodeWithTag("badge_$i").fetchSemanticsNode()
            assertFalse("ScopeBadge must not expose OnClick", node.config.getOrNull(SemanticsActions.OnClick) != null)
            assertNotEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
        }
        compose.onNodeWithText("TOUCH_ROW").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun productionSettingMediaPageS3AndTtsResultsLandAndKeepSettingsUnchanged() {
        assertIsolatedPackage()
        val app = context.applicationContext as RikkaHubApp
        runBlocking { assertTrue(app.awaitBootReady(30_000)) }
        val store = GlobalContext.get().get<SettingsStore>()
        runBlocking { store.awaitLoaded() }
        val before = store.settingsFlow.value

        val stack = androidx.compose.runtime.mutableStateListOf<NavKey>(Screen.Setting)
        val nav = Navigator(stack)
        SettingSearchReveal.clear()

        try {
            setContentOnHost {
                RikkahubTheme(ColorMode.LIGHT) {
                    val settings by store.settingsFlow.collectAsState(initial = before)
                    val tts = rememberCustomTtsState()
                    val asr = rememberCustomAsrState()
                    val toast = rememberToasterState()
                    SharedTransitionLayout {
                        CompositionLocalProvider(
                            LocalNavController provides nav,
                            LocalSettings provides settings,
                            LocalToaster provides toast,
                            LocalTTSState provides tts,
                            LocalASRState provides asr,
                        ) {
                            SettingMediaPage(initialTab = 0)
                        }
                    }
                }
            }
            compose.waitForIdle()

            // S3 条目：从首页跨路由点击 → push 唯一 canonical Screen.SettingMedia，真实媒体页切到 Tab 1 并高亮行
            val s3Entry = SettingSearchCatalog.entries.single { it.id == "media.s3.bucket" }
            assertEquals(Screen.SettingMedia, s3Entry.target.route)
            openSettingSearchResult(nav, Screen.Setting, s3Entry)
            assertEquals(Screen.SettingMedia, stack.last())
            assertEquals(2, stack.size)

            compose.waitUntil(10_000) { SettingSearchReveal.pending.value == null }
            compose.onNodeWithText(context.getString(R.string.backup_page_s3_bucket)).performScrollTo().assertIsDisplayed()
            val assetTabLabel = context.getString(R.string.setting_media_page_asset_storage)
            compose.onNode(
                androidx.compose.ui.test.hasText(assetTabLabel) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
            ).assertIsDisplayed()

            // TTS 条目：落 Speech Tab（index 2）并展开内部 TTS 页
            val ttsEntry = SettingSearchCatalog.entries.single { it.id == "media.tts_only_quoted" }
            openSettingSearchResult(nav, Screen.Setting, ttsEntry)
            compose.waitUntil(10_000) { SettingSearchReveal.pending.value == null }
            compose.onNodeWithText(context.getString(R.string.setting_display_page_tts_only_read_quoted_title)).performScrollTo().assertIsDisplayed()
            val speechTabLabel = context.getString(R.string.speech_page_title)
            compose.onNode(
                androidx.compose.ui.test.hasText(speechTabLabel) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected),
            ).assertIsDisplayed()

            assertEquals("production SettingsStore must not be mutated by reveal", before, store.settingsFlow.value)
        } finally {
            SettingSearchReveal.clear()
            runBlocking { store.update { before } }
        }
    }
}
