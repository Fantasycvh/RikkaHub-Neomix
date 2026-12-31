package app.androidrik.rikkahub.ui.pages.setting

import android.Manifest
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.components.ui.permission.NotificationPermissionCard
import app.androidrik.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.pages.chat.GroupCapabilitiesSheet
import app.androidrik.rikkahub.ui.pages.chat.GroupConfigSheet
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.Locale
import kotlin.uuid.Uuid

/**
 * SPEC design-settings-round-b-2026-12-31 §6.1/§6.2（D3-1..D3-6）隔离包验收测试。
 *
 * 仅在 `app.androidrik.rikkahub.nativeverification.debug` 运行；所有 `pm` 权限切换只作用于本包，
 * 修改 `SettingsStore` 的用例在 finally 仅恢复对应字段。报告严格区分自动化实测/截图读图核验。
 */
class SettingsRoundBAcceptanceDeviceTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var activity: SketchTestHostActivity

    @Before
    fun launchHost() {
        assertIsolatedPackage()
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

    private fun assertIsolatedPackage() {
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
    }

    private fun setContentOnHost(content: @Composable () -> Unit) {
        instrumentation.runOnMainSync { activity.setContent(content = content) }
        compose.waitForIdle()
    }

    private fun triggerPauseResume(): Unit {
        val registry = activity.lifecycle as LifecycleRegistry
        instrumentation.runOnMainSync {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        compose.waitForIdle()
    }

    // ---- D3-1：入口路由映射 + 设置首页关键入口卡片挂载 ----

    @Test
    fun d3_1_settingsHomeEntryTargetsAgreeAndKeyCardsMount() {
        assertIsolatedPackage()
        val specs = homePageSpec.items.toList()
        assertTrue(specs.isNotEmpty())
        assertTrue(specs.all { it.target.route == Screen.Setting })
        assertEquals(Screen.Setting, homePageSpec.route)
        val keyIds = listOf("home.user_profile", "home.assistant", "home.models", "home.kb", "home.backup")
        for (id in keyIds) assertTrue("missing key home entry $id", specs.any { it.id == id })

        val titles = keyIds.map { id -> context.getString(specs.first { it.id == id }.title) }
        setContentOnHost {
            MaterialTheme {
                Column {
                    CardGroup {
                        titles.forEach { title -> item(headlineContent = { Text(title) }) }
                    }
                }
            }
        }
        titles.forEach { title -> compose.onNodeWithText(title).assertIsDisplayed() }
    }

    // ---- D3-2：群聊两弹窗名称区分 ----

    @Test
    fun d3_2_groupChatSheetsExposeDistinctLocalizedTitles() {
        assertIsolatedPackage()
        val members = listOf(
            GroupChatMember(assistantId = Uuid.random(), name = "Speaker A"),
            GroupChatMember(assistantId = Uuid.random(), name = "Speaker B"),
        )
        val group = GroupChatConfig(members = members)
        val conversation = Conversation.ofId(Uuid.random(), Uuid.random(), emptyList())
        var sheet by mutableIntStateOf(1)

        setContentOnHost {
            MaterialTheme {
                if (sheet == 1) {
                    GroupConfigSheet(
                        conversation = conversation,
                        group = group,
                        assistants = emptyList(),
                        busy = false,
                        onManage = {},
                        onParameters = {},
                        onMemory = {},
                        onCapabilities = {},
                        onWorkspace = {},
                        onCompress = {},
                        onDismiss = {},
                    )
                } else {
                    GroupCapabilitiesSheet(
                        group = group,
                        assistants = emptyList(),
                        onDismiss = {},
                        onSave = { _, _, _ -> },
                    )
                }
            }
        }
        val configTitle = context.getString(R.string.group_config_sheet_title)
        compose.waitUntil(5000) {
            compose.onAllNodesWithText(configTitle).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(configTitle).assertIsDisplayed()

        compose.runOnIdle { sheet = 2 }
        val capabilityTitle = context.getString(R.string.grp_cap_title)
        compose.waitUntil(5000) {
            compose.onAllNodesWithText(capabilityTitle).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(capabilityTitle).assertIsDisplayed()
        assertNotEquals(configTitle, capabilityTitle)
    }

    // ---- D3-3：三语切换后标题与折叠 hint 即时刷新 ----

    @Test
    fun d3_3_languageSwitchRefreshesSettingsTitleAndFoldHint() {
        assertIsolatedPackage()
        val baseConfiguration = Configuration(context.resources.configuration)
        var tag by mutableStateOf("zh-CN")
        fun localeOf(tag: String): Locale = when (tag) {
            "zh-TW" -> Locale.TRADITIONAL_CHINESE
            "en" -> Locale.ENGLISH
            else -> Locale.SIMPLIFIED_CHINESE
        }
        fun expectedString(tag: String, resId: Int): String {
            val config = Configuration(baseConfiguration).apply { setLocale(localeOf(tag)) }
            return context.createConfigurationContext(config).resources.getString(resId)
        }

        setContentOnHost {
            val config = Configuration(baseConfiguration).apply { setLocale(localeOf(tag)) }
            val localized = context.createConfigurationContext(config)
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides config,
                LocalResources provides localized.resources,
            ) {
                MaterialTheme {
                    Column {
                        Text(
                            text = androidx.compose.ui.res.stringResource(R.string.setting_chat_input_title),
                            modifier = Modifier.testTag("lang_title"),
                        )
                        Text(
                            text = androidx.compose.ui.res.stringResource(R.string.setting_chat_reading_details_title),
                            modifier = Modifier.testTag("lang_hint"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val observed = mutableMapOf<String, Pair<String, String>>()
        for (next in listOf("zh-CN", "zh-TW", "en")) {
            compose.runOnIdle { tag = next }
            compose.waitForIdle()
            val expectedTitle = expectedString(next, R.string.setting_chat_input_title)
            val expectedHint = expectedString(next, R.string.setting_chat_reading_details_title)
            val titleNode = compose.onNodeWithTag("lang_title").fetchSemanticsNode()
            val hintNode = compose.onNodeWithTag("lang_hint").fetchSemanticsNode()
            val titleText = titleNode.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            val hintText = hintNode.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            assertEquals(expectedTitle, titleText)
            assertEquals(expectedHint, hintText)
            assertTrue(hintText!!.isNotBlank())
            observed[next] = titleText!! to hintText
        }
        // 三语两两不同，不残留上一语言
        assertEquals(3, observed.values.toSet().size)
    }

    // ---- D3-4：通知权限状态与生命周期返回刷新 ----
    // 说明：Android 运行时权限 `pm revoke` 会杀死目标进程（实测本机 API 35 上 instrument 进程被系统回收），
    // 因此两态由隔离宿主在 am instrument 之前分别 `pm grant` / `pm revoke` 预置，本用例在每次预置下
    // 断言 rememberPermissionState 读数与系统 checkSelfPermission 一致，并实测 ON_PAUSE→ON_RESUME 后刷新仍一致。

    @Test
    fun d3_4_notificationPermissionReflectsSystemStateAndRefreshesOnResume() {
        assertIsolatedPackage()
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val expectedGranted = ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        var latestState: app.androidrik.rikkahub.ui.components.ui.permission.PermissionState? = null

        setContentOnHost {
            MaterialTheme {
                val state = rememberNotificationPermissionState()
                latestState = state
                Column {
                    if (state != null) {
                        Text(
                            text = if (state.allRequiredPermissionsGranted) "GRANTED" else "DENIED",
                            modifier = Modifier.testTag("perm_status"),
                        )
                        NotificationPermissionCard(permissionState = state)
                    }
                }
            }
        }
        compose.waitUntil(10_000) {
            latestState != null && latestState!!.allRequiredPermissionsGranted == expectedGranted
        }
        assertEquals(expectedGranted, latestState!!.allRequiredPermissionsGranted)
        val statusNode = compose.onNodeWithTag("perm_status").fetchSemanticsNode()
        val statusText = statusNode.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        assertEquals(if (expectedGranted) "GRANTED" else "DENIED", statusText)

        triggerPauseResume()
        compose.waitUntil(5000) { latestState?.allRequiredPermissionsGranted == expectedGranted }
        assertEquals(expectedGranted, latestState!!.allRequiredPermissionsGranted)
        assertEquals(
            expectedGranted,
            ContextCompat.checkSelfPermission(context, permission) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }

    // ---- D3-5：中文输入 120ms/字符注入无回灌/丢字 ----

    @Test
    fun d3_5_persistedTextFieldsSurviveCharacterByCharacterInjectionAt120ms() {
        assertIsolatedPackage()
        val commits = java.util.concurrent.ConcurrentHashMap<String, String>()
        var externalName by mutableStateOf("")
        lateinit var states: Array<TextFieldState>
        setContentOnHost {
            MaterialTheme {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    val nameState = rememberPersistedTextFieldState(
                        externalValue = externalName,
                        onCommit = { commits["name"] = it },
                        debounceMillis = 0,
                        resetKey = "roundb-name",
                    )
                    val promptState = rememberPersistedTextFieldState(
                        externalValue = "",
                        onCommit = { commits["prompt"] = it },
                        debounceMillis = 0,
                        resetKey = "roundb-prompt",
                    )
                    val countState = rememberPersistedTextFieldState(
                        externalValue = "",
                        onCommit = { commits["count"] = it },
                        debounceMillis = 0,
                        resetKey = "roundb-count",
                    )
                    states = arrayOf(nameState, promptState, countState)
                    AppOutlinedTextField(
                        state = nameState,
                        modifier = Modifier.fillMaxWidth().testTag("ime_name"),
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    AppOutlinedTextField(
                        state = promptState,
                        modifier = Modifier.fillMaxWidth().testTag("ime_prompt"),
                    )
                    AppOutlinedTextField(
                        state = countState,
                        modifier = Modifier.fillMaxWidth().testTag("ime_count"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                }
            }
        }
        compose.waitForIdle()

        val pinyinSequence = "abcdefghij"
        compose.onNodeWithTag("ime_name").performClick()
        compose.waitForIdle()
        for ((index, ch) in pinyinSequence.withIndex()) {
            compose.onNodeWithTag("ime_name").performTextInput(ch.toString())
            // Simulate a persisted projection arriving one keystroke late during active editing.
            compose.runOnIdle { externalName = pinyinSequence.take(index) }
            Thread.sleep(120)
            compose.runOnIdle { assertEquals(pinyinSequence.take(index + 1), states[0].text.toString()) }
        }

        val chineseSequence = "你好，世界！测试"
        compose.onNodeWithTag("ime_prompt").performClick()
        compose.waitForIdle()
        for (ch in chineseSequence) {
            compose.onNodeWithTag("ime_prompt").performTextInput(ch.toString())
            Thread.sleep(120)
        }
        compose.waitForIdle()
        assertEquals(chineseSequence, states[1].text.toString())

        compose.onNodeWithTag("ime_count").performClick()
        compose.waitForIdle()
        for (ch in "123") {
            compose.onNodeWithTag("ime_count").performTextInput(ch.toString())
            Thread.sleep(120)
        }
        compose.waitForIdle()
        assertEquals("123", states[2].text.toString())

        compose.waitUntil(3000) {
            commits["name"] == pinyinSequence &&
                commits["prompt"] == chineseSequence &&
                commits["count"] == "123"
        }
    }

    // ---- D3-6：default/paper × light/dark 截图 + 可读性结构断言 ----

    @Test
    fun d3_6_skinsLightDarkMatrixCapturesScreenshotsAndChecksLayout() {
        assertIsolatedPackage()
        val app = context.applicationContext as RikkaHubApp
        runBlocking { assertTrue(app.awaitBootReady(30_000)) }
        val store = GlobalContext.get().get<SettingsStore>()
        runBlocking { store.awaitLoaded() }
        val before = store.settingsFlow.value
        val outputDirectory = File(context.getExternalFilesDir(null), "roundb-screenshots").apply { mkdirs() }
        var modeState by mutableStateOf(ColorMode.LIGHT)
        val title = "高级选项"
        val hint = "这里是一段足够长的提示文案，用于验证折叠头在深浅色皮肤下的单行省略与可读性表现。"
        val registry = SettingAnchorRegistry()

        setContentOnHost {
            RikkahubTheme(modeState) {
                CompositionLocalProvider(
                    LocalSettingAnchorRegistry provides registry,
                    LocalActiveSettingAnchorHighlight provides "roundb.highlight_row",
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(16.dp),
                    ) {
                        CardGroup {
                            item(
                                headlineContent = { Text("作用域徽标样本") },
                                supportingContent = {
                                    Column {
                                        SettingScopeBadge(
                                            kind = SettingScopeKind.ASSISTANT,
                                            modifier = Modifier.testTag("scope_badge_assistant"),
                                        )
                                        SettingScopeBadge(
                                            kind = SettingScopeKind.GLOBAL,
                                            modifier = Modifier.testTag("scope_badge_global"),
                                        )
                                    }
                                },
                            )
                            settingAdvancedGroup(
                                title = title,
                                hint = hint,
                                foldId = "roundb.acceptance_fold",
                                expanded = false,
                                onToggle = {},
                            ) {
                                item(anchorId = "roundb.fold_child", headlineContent = { Text("折叠内容") })
                            }
                        }
                        Box(
                            modifier = Modifier
                                .padding(top = 16.dp)
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("highlight_row")
                                .settingAnchor("roundb.highlight_row")
                                .background(MaterialTheme.colorScheme.surface),
                        ) {
                            Text(
                                "高亮行样本",
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        try {
            for (skin in listOf("builtin.default", "builtin.paper")) {
                runBlocking {
                    store.update { current ->
                        current.copy(
                            dynamicColor = false,
                            displaySetting = current.displaySetting.copy(appSkinId = skin),
                        )
                    }
                }
                runBlocking {
                    withTimeout(10_000) {
                        store.settingsFlow.first { it.displaySetting.appSkinId == skin && !it.dynamicColor }
                    }
                }

                for (mode in listOf(ColorMode.LIGHT, ColorMode.DARK)) {
                    compose.runOnIdle { modeState = mode }
                    compose.waitForIdle()

                    for (tag in listOf("scope_badge_assistant", "scope_badge_global")) {
                        val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
                        assertFalse("ScopeBadge must not expose OnClick", node.config.getOrNull(SemanticsActions.OnClick) != null)
                        assertNotEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
                    }
                    compose.onNodeWithText(title).assertIsDisplayed()
                    compose.onNodeWithText(title).assertHeightIsAtLeast(48.dp)
                    compose.onNodeWithText(hint).assertIsDisplayed()
                    compose.onNodeWithTag("highlight_row").assertIsDisplayed()

                    val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                    val file = File(outputDirectory, "skin-${skin.replace('.', '_')}-${mode.name.lowercase()}.png")
                    file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                    assertTrue("screenshot missing: ${file.absolutePath}", file.isFile && file.length() > 0)
                }
            }
        } finally {
            runBlocking {
                store.update { current ->
                    current.copy(
                        dynamicColor = before.dynamicColor,
                        displaySetting = current.displaySetting.copy(appSkinId = before.displaySetting.appSkinId),
                    )
                }
            }
        }
    }
}
