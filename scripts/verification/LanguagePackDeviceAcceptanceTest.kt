// Compiled only by build_language_pack_host.py into the dedicated acceptance application.
package app.androidrik.rikkahub.data.i18n

import app.androidrik.common.i18n.LocalizedService
import app.androidrik.common.i18n.withLocalizedResources
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentValues
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Bundle
import android.os.IBinder
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.view.WindowManager
import android.hardware.display.DisplayManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.oauth.R as OAuthR
import app.androidrik.oauth.OAuthCallbackForegroundService
import app.androidrik.search.R as SearchR
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.hooks.rememberUserSettingsState
import app.androidrik.rikkahub.ui.pages.setting.SettingPreferencesLanguagePage
import app.androidrik.rikkahub.ui.pages.setting.search.SettingGlobalSearchPage
import app.androidrik.rikkahub.ui.activity.ProcessTextTranslatorActivity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.event.AppEvent
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ChatFloatingTracker
import app.androidrik.rikkahub.service.ScheduledTaskRescheduleReceiver
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import com.dokar.sonner.Toaster
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.uuid.Uuid

class LanguagePackAcceptanceActivity : ComponentActivity() {
    companion object {
        @Volatile var visibleResources: Resources? = null
        @Volatile var lastCreatedDocumentUri: android.net.Uri? = null
        var pageMode by mutableStateOf("language")
    }
    override fun getResources(): Resources = LanguagePackRuntime.wrapResources(super.getResources())
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withLocalizedResources())
    }
    private var lastCreateDocumentRequestCode: Int = -1
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        // Keep the real SAF picker, but start in the directory containing this run's fixtures.
        if (intent.action == Intent.ACTION_OPEN_DOCUMENT || intent.action == Intent.ACTION_CREATE_DOCUMENT) {
            if (intent.action == Intent.ACTION_CREATE_DOCUMENT) {
                lastCreateDocumentRequestCode = requestCode
                lastCreatedDocumentUri = null
            }
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildRootUri("com.android.providers.downloads.documents", "downloads"))
        }
        super.startActivityForResult(intent, requestCode, options)
    }
    @Deprecated("Observer only")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == lastCreateDocumentRequestCode && resultCode == RESULT_OK) {
            lastCreatedDocumentUri = data?.data
        }
        super.onActivityResult(requestCode, resultCode, data)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent {
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { ready = (application as RikkaHubApp).awaitBootReady(40_000) }
            if (ready) {
                val settings by rememberUserSettingsState()
                val toaster = rememberToasterState()
                val nav = remember { Navigator(mutableListOf<NavKey>(Screen.SettingPreferencesLanguage)) }
                CompositionLocalProvider(LocalSettings provides settings, LocalToaster provides toaster, LocalNavController provides nav) {
                    RikkahubTheme {
                        visibleResources = LocalResources.current
                        Box(Modifier.fillMaxSize()) {
                            if (pageMode == "search") SettingGlobalSearchPage() else SettingPreferencesLanguagePage()
                            Toaster(state = toaster)
                        }
                    }
                }
            }
        }
    }
}

/** OS-created Service context; compares its own resource path with Application lookup. */
class LanguagePackAcceptanceService : LocalizedService() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        File(filesDir, "language-pack-acceptance/service.json").writeText(JSONObject()
            .put("own", getString(OAuthR.string.oauth_notification_title))
            .put("application", application.getString(OAuthR.string.oauth_notification_title)).toString())
        stopSelf()
        return START_NOT_STICKY
    }
}

@RunWith(AndroidJUnit4::class)
class LanguagePackDeviceAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<LanguagePackAcceptanceActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as RikkaHubApp
    private val output get() = File(context.filesDir, "language-pack-acceptance").apply { mkdirs() }
    private val results = JSONArray()
    private val fixtureUris = mutableListOf<android.net.Uri>()
    private val id = "lpqa-device-ru"
    private lateinit var baseline: I18nBaseline

    private fun record(name: String, pass: Boolean, detail: String) {
        results.put(JSONObject().put("case", name).put("pass", pass).put("detail", detail))
        File(output, "results.json").writeText(results.toString(2))
        android.util.Log.i("LPQA", "$name: $pass $detail")
    }
    private fun screenshot(name: String) {
        instrumentation.uiAutomation.takeScreenshot()?.let { bmp ->
            File(output, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
    }
    private fun strings(version: Int) = linkedMapOf(
        "setting_page_preferences_language" to "LPQA-V$version Language",
        "language_pack_builtin_system_title" to "LPQA-V$version Builtin",
        "notification_live_update_title" to "LPQA-V$version Generating",
        "oauth_notification_title" to "LPQA-V$version OAuth",
        "click_to_get_api_key" to "LPQA-V$version Search",
        "translator_page_title" to "LPQA-V$version Translator",
        "floating_chat_status_awaiting_approval" to "LPQA-V$version Awaiting",
        "floating_chat_maximize" to "LPQA-V$version Maximize",
        "language_pack_preview_author" to "Broken %1\$d",
        "language_pack_preview_version" to "Broken %1\$d %2\$s",
        "lpqa_unknown_key" to "Ignored",
    )
    private fun zip(version: Int): ByteArray {
        val entries = strings(version)
        val appStrings = JSONObject()
        val searchStrings = JSONObject()
        val oauthStrings = JSONObject()
        entries.forEach { (k, v) ->
            when {
                baseline.android["oauth"]?.containsKey(k) == true -> oauthStrings.put(k, v)
                baseline.android["search"]?.containsKey(k) == true -> searchStrings.put(k, v)
                else -> appStrings.put(k, v)
            }
        }
        val manifest = JSONObject().put("formatVersion", 1).put("product", LANGUAGE_PACK_PRODUCT)
            .put("id", id).put("locale", "ru-RU").put("nativeName", "LPQA Russian")
            .put("author", "Device acceptance fixture").put("versionCode", version).put("versionName", "$version.0")
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            mapOf("manifest.json" to manifest, "android/app.json" to appStrings,
                "android/search.json" to searchStrings, "android/oauth.json" to oauthStrings).forEach { (path, data) ->
                z.putNextEntry(ZipEntry(path)); z.write(data.toString().toByteArray()); z.closeEntry()
            }
        }
        return out.toByteArray()
    }
    private fun publish(version: Int) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "LPQA-v$version.zip")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        fixtureUris += uri
        context.contentResolver.openOutputStream(uri)!!.use { it.write(zip(version)) }
    }
    private fun clickAccessibility(text: String, scope: AccessibilityNodeInfo? = null): Boolean {
        runCatching { instrumentation.uiAutomation.waitForIdle(400, 2500) }
        if (scope != null && !scope.refresh()) return false
        val root = scope ?: instrumentation.uiAutomation.rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(text)
        for (node in matches) {
            if (node.text?.toString() != text && node.contentDescription?.toString() != text) continue
            val bounds = android.graphics.Rect()
            node.getBoundsInScreen(bounds)
            if (node.isVisibleToUser && !bounds.isEmpty) {
                // DocumentsUI ListView rows need a real touch; clicking a clickable ancestor can
                // target the whole list instead of its row even though ACTION_CLICK returns true.
                instrumentation.uiAutomation.executeShellCommand("input tap ${bounds.centerX()} ${bounds.centerY()}").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes() }
                }
                return true
            }
        }
        return false
    }
    private fun chooseDocument(version: Int): Boolean {
        val deadline = System.currentTimeMillis() + 45_000
        var selectedDownloads = false
        while (System.currentTimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val rootsList = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/roots_list")
                ?.firstOrNull { it.isVisibleToUser }
            if (rootsList != null) {
                if (clickAccessibility("下载", rootsList) || clickAccessibility("Downloads", rootsList)) {
                    selectedDownloads = true
                }
                Thread.sleep(500)
                continue
            }
            if (clickAccessibility("LPQA-v$version.zip")) return true
            if (!selectedDownloads) {
                val toolbar = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/toolbar")?.firstOrNull()
                selectedDownloads = listOf("下载", "Downloads").any { label ->
                    toolbar?.findAccessibilityNodeInfosByText(label)?.any { it.text?.toString() == label } == true
                }
            }
            if (selectedDownloads) {
                // This device's Recent root is empty. The actual ZIPs are farther down Downloads.
                val list = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/dir_list")?.firstOrNull()
                list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                runCatching { instrumentation.uiAutomation.waitForIdle(600, 3500) }
            } else {
                for (label in listOf("Show roots", "显示根目录", "显示位置", "显示根")) {
                    if (clickAccessibility(label)) break
                }
            }
            Thread.sleep(500)
        }
        screenshot("picker-unresolved-v$version")
        return false
    }
    private fun importFromUi(version: Int): Boolean {
        val label = compose.activity.resources.getString(R.string.language_pack_import_btn)
        compose.onNodeWithText(label).performScrollTo().performClick()
        if (!chooseDocument(version)) return false
        val found = runCatching {
            compose.waitUntil(15_000) {
                runCatching { compose.onAllNodesWithText(compose.activity.resources.getString(R.string.language_pack_import_and_enable)).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
        }.isSuccess
        if (!found) {
            screenshot("import-not-returned-v$version")
            return false
        }
        screenshot("import-preview-v$version")
        compose.onNodeWithText(compose.activity.resources.getString(R.string.language_pack_import_and_enable)).performClick()
        compose.waitUntil(15_000) { LanguagePackRuntime.activeSnapshot.value.pack?.versionCode == version }
        compose.waitForIdle()
        screenshot("enabled-v$version")
        return true
    }
    private fun settle() { Thread.sleep(600); compose.waitForIdle() }
    private fun returnToApp() {
        repeat(5) {
            val rootPackage = instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()
            if (rootPackage == context.packageName) return
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(600)
        }
    }

    @Test fun seedColdStart() {
        check(context.packageName == "app.androidrik.rikkahub.languageverification.debug")
        check(runBlocking { app.awaitBootReady(40_000) })
        baseline = LanguagePackRuntime.getBaseline(context)
        val store = GlobalContext.get().get<SettingsStore>()
        LanguagePackRuntime.installOrUpdate(context, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(2)), baseline).getOrThrow(), true)
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = id, languagePackFallbackBuiltin = "zh-rTW") } }
        compose.waitUntil(8_000) {
            LanguagePackRuntime.activeSnapshot.value.pack?.id == id &&
                LanguagePackRuntime.activeSnapshot.value.fallbackBuiltin == LanguagePackFallback.ZH_TW
        }
        File(output, "cold-seed.json").writeText(JSONObject().put("active", LanguagePackRuntime.activeSnapshot.value.pack?.id)
            .put("settingsActive", store.settingsFlow.value.activeLanguagePackId).toString())
    }

    @Test fun verifyColdStart() {
        check(context.packageName == "app.androidrik.rikkahub.languageverification.debug")
        check(runBlocking { app.awaitBootReady(40_000) })
        compose.waitUntil(20_000) { LanguagePackAcceptanceActivity.visibleResources != null }
        Thread.sleep(1600)
        val store = GlobalContext.get().get<SettingsStore>()
        val snapshot = LanguagePackRuntime.activeSnapshot.value
        val title = app.getString(R.string.setting_page_preferences_language)
        val data = JSONObject().put("runtimeActive", snapshot.pack?.id ?: JSONObject.NULL)
            .put("settingsActive", store.settingsFlow.value.activeLanguagePackId ?: JSONObject.NULL)
            .put("runtimeFallback", snapshot.fallbackBuiltin.code)
            .put("settingsFallback", store.settingsFlow.value.languagePackFallbackBuiltin)
            .put("title", title).put("expectedTitle", "LPQA-V2 Language")
            .put("pass", title == "LPQA-V2 Language" && snapshot.fallbackBuiltin == LanguagePackFallback.ZH_TW)
        File(output, "cold-start.json").writeText(data.toString(2))
        screenshot("cold-start")
        runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
        LanguagePackRuntime.setActivePack(context, null)
        check(data.getBoolean("pass")) { "Persisted language selection lost across process restart: $data" }
    }

    @Test fun realDeviceMatrix() {
        check(context.packageName == "app.androidrik.rikkahub.languageverification.debug") { "Dedicated package required" }
        check(runBlocking { app.awaitBootReady(40_000) }) { "App boot failed" }
        val store = GlobalContext.get().get<SettingsStore>()
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = null, languagePackFallbackBuiltin = "en") } }
        LanguagePackRuntime.setFallbackBuiltin(context, LanguagePackFallback.EN)
        LanguagePackRuntime.setActivePack(context, null)
        baseline = LanguagePackRuntime.getBaseline(context)
        compose.waitUntil(20_000) { LanguagePackAcceptanceActivity.visibleResources != null }
        val raw = context.createConfigurationContext(Configuration(context.resources.configuration)).resources
        val titleId = raw.getIdentifier("setting_page_preferences_language", "string", context.packageName)
        check(titleId != 0) { "Page title key missing" }
        val originalTitle = raw.getString(titleId)
        val originalLocale = Locale.getDefault()
        try {
            publish(1); publish(2)
            screenshot("initial")
            val parsed = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(1)), baseline).getOrThrow()
            record("partial-and-invalid-placeholders", parsed.skippedCount == 2 && parsed.ignoredCount == 1,
                "valid=${parsed.validCount}, skipped=${parsed.skippedCount}, ignored=${parsed.ignoredCount}")
            val imported = importFromUi(1)
            record("SAF-import-preview-enable", imported, "System DocumentsUI + actual management page")
            if (!imported) {
                returnToApp()
                LanguagePackRuntime.installOrUpdate(context, parsed, true)
                runBlocking { store.update { it.copy(activeLanguagePackId = id) } }
                settle()
            }
            val expected = "LPQA-V1 Language"
            record("application-getString", app.getString(titleId) == expected, app.getString(titleId))
            val heldResources = app.resources
            record("activity-getString", compose.activity.getString(titleId) == expected, compose.activity.getString(titleId))
            record("compose-standard-stringResource", compose.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty(),
                "title rendered by actual SettingPreferencesLanguagePage")
            record("search-module-getString", app.getString(SearchR.string.click_to_get_api_key) == "LPQA-V1 Search",
                app.getString(SearchR.string.click_to_get_api_key))
            record("missing-key-fallback", app.getString(R.string.cancel) == "Cancel", app.getString(R.string.cancel))
            val derived = app.createConfigurationContext(Configuration(app.resources.configuration)).getString(titleId)
            record("derived-configuration-context", derived == expected, derived)
            val heldContext = app.createConfigurationContext(Configuration(app.resources.configuration))
            record("nested-configuration-context", heldContext.createConfigurationContext(Configuration(heldContext.resources.configuration)).getString(titleId) == expected,
                heldContext.getString(titleId))
            record("activity-derived-context", compose.activity.createConfigurationContext(Configuration(compose.activity.resources.configuration)).getString(titleId) == expected,
                "Activity attaches the shared Context wrapper")
            val display = context.getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val displayContext = app.createDisplayContext(display)
            record("display-context", displayContext.getString(titleId) == expected, displayContext.getString(titleId))
            val windowContext = displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            record("window-context", windowContext.getString(titleId) == expected, windowContext.getString(titleId))
            record("attribution-context", app.createAttributionContext(null).getString(titleId) == expected,
                "Attribution context retains provider")
            val serviceFile = File(output, "service.json")
            serviceFile.delete()
            context.startService(Intent(context, LanguagePackAcceptanceService::class.java))
            compose.waitUntil(8_000) { serviceFile.exists() }
            val service = JSONObject(serviceFile.readText())
            record("service-own-getString", service.getString("own") == "LPQA-V1 OAuth", service.toString())
            // Exercise the actual OAuth class with the same base attachment used by Android.
            val oauth = OAuthCallbackForegroundService()
            LocalizedService::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }.invoke(oauth, context)
            val oauthNotification = oauth.javaClass.getDeclaredMethod("buildNotification").apply { isAccessible = true }.invoke(oauth) as Notification
            record("oauth-notification-builder", oauthNotification.extras.getString(Notification.EXTRA_TITLE) == "LPQA-V1 OAuth",
                oauthNotification.extras.getString(Notification.EXTRA_TITLE).orEmpty())
            record("global-locale-unchanged", Locale.getDefault() == originalLocale, Locale.getDefault().toLanguageTag())
            val broadcastDone = CountDownLatch(1)
            context.sendOrderedBroadcast(
                Intent("app.androidrik.rikkahub.languageverification.CONTEXT_PROBE")
                    .setClass(context, ScheduledTaskRescheduleReceiver::class.java),
                null,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) { broadcastDone.countDown() }
                }, android.os.Handler(android.os.Looper.getMainLooper()), 0, null, null,
            )
            record("application-broadcast-dispatch", broadcastDone.await(8, TimeUnit.SECONDS),
                "Actual receiver dispatch; Application base=${app.baseContext.javaClass.name}")
            val updated = importFromUi(2)
            record("SAF-same-id-update", updated, "actual import confirmation and enable")
            if (!updated) {
                returnToApp()
                LanguagePackRuntime.installOrUpdate(context, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(2)), baseline).getOrThrow(), true)
                settle()
            }
            record("same-id-compose-refresh", compose.onAllNodesWithText("LPQA-V2 Language").fetchSemanticsNodes().isNotEmpty(), "revision=${LanguagePackRuntime.activeSnapshot.value.revision}")
            record("held-context-same-id-update", heldContext.getString(titleId) == "LPQA-V2 Language", heldContext.getString(titleId))
            // Actual settings search page: unchanged query must re-resolve after a pack update.
            compose.runOnIdle { LanguagePackAcceptanceActivity.pageMode = "search" }
            compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("LPQA")
            settle()
            record("settings-search-translated-title", compose.onAllNodesWithText("LPQA-V2 Language").fetchSemanticsNodes().isNotEmpty(), "query=LPQA")
            LanguagePackRuntime.installOrUpdate(context, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(3)), baseline).getOrThrow(), true)
            settle()
            record("settings-search-same-query-update", compose.onAllNodesWithText("LPQA-V3 Language").fetchSemanticsNodes().isNotEmpty(), "query remains LPQA; expected V3")
            screenshot("settings-search-v3")
            LanguagePackRuntime.installOrUpdate(context, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(2)), baseline).getOrThrow(), true)
            compose.runOnIdle { LanguagePackAcceptanceActivity.pageMode = "language" }
            settle()
            compose.onNodeWithText("LPQA-V2 Builtin").performScrollTo().performClick()
            compose.waitUntil(8_000) { LanguagePackRuntime.activeSnapshot.value.pack == null }
            settle(); screenshot("disabled")
            record("disable-pack-ui", compose.onAllNodesWithText(originalTitle).fetchSemanticsNodes().isNotEmpty(),
                "visible=${LanguagePackAcceptanceActivity.visibleResources?.getString(titleId)}, raw=$originalTitle")
            record("held-context-disable", heldContext.getString(titleId) == originalTitle, heldContext.getString(titleId))
            val unwrapped = LanguagePackRuntime.wrapResources(heldResources)
            record("old-resources-unwrap-after-disable", unwrapped !is LanguagePackResources && unwrapped.getString(titleId) == originalTitle,
                unwrapped.getString(titleId))
            // Recreate with an active pack to exercise cold-start-shaped outer LocalResources.
            LanguagePackRuntime.setActivePack(context, id)
            runBlocking { store.update { it.copy(activeLanguagePackId = id) } }
            compose.activityRule.scenario.recreate()
            settle()
            compose.onNodeWithText("LPQA-V2 Builtin").performScrollTo().performClick()
            compose.waitUntil(8_000) { LanguagePackRuntime.activeSnapshot.value.pack == null }
            settle(); screenshot("cold-shaped-disable")
            record("disable-after-active-activity-recreate", compose.onAllNodesWithText(originalTitle).fetchSemanticsNodes().isNotEmpty(),
                "visible=${LanguagePackAcceptanceActivity.visibleResources?.getString(titleId)}, raw=$originalTitle")
            LanguagePackRuntime.setActivePack(context, id)
            runBlocking { store.update { it.copy(activeLanguagePackId = id) } }
            settle()
            LanguagePackRuntime.deletePack(context, id)
            runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
            settle(); screenshot("delete-active")
            record("delete-active-ui", compose.onAllNodesWithText(originalTitle).fetchSemanticsNodes().isNotEmpty(),
                "visible=${LanguagePackAcceptanceActivity.visibleResources?.getString(titleId)}")
            // Launch the real independent ACTION_PROCESS_TEXT Activity with no provider credentials.
            LanguagePackRuntime.installOrUpdate(context, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zip(2)), baseline).getOrThrow(), true)
            runBlocking { store.update { it.copy(activeLanguagePackId = id) } }
            val translator = androidx.test.core.app.ActivityScenario.launch<ProcessTextTranslatorActivity>(
                Intent(context, ProcessTextTranslatorActivity::class.java).setAction(Intent.ACTION_PROCESS_TEXT)
                    .putExtra(Intent.EXTRA_PROCESS_TEXT, "LPQA synthetic selected text"))
            try {
                compose.waitUntil(12_000) { runCatching { compose.onAllNodesWithText("LPQA-V2 Translator").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
                record("process-text-activity", true, "Real ACTION_PROCESS_TEXT window; model request not configured")
                screenshot("process-text-translator")
            } finally { translator.close() }
            // Real app notification manager and FloatingX path, driven by a synthetic pending-tool conversation.
            val conversationId = Uuid.random()
            val assistantId = store.settingsFlow.value.assistants.first().id
            val conversation = Conversation(id = conversationId, assistantId = assistantId, title = "LPQA synthetic conversation",
                messageNodes = listOf(MessageNode(messages = listOf(UIMessage(role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Tool("lpqa-pending", "lpqa_probe", "{}", approvalState = ToolApprovalState.Pending)))))))
            runBlocking {
                GlobalContext.get().get<ConversationRepository>().insertConversation(conversation)
                store.update { it.copy(displaySetting = it.displaySetting.copy(enableNotificationOnMessageGeneration = true,
                    enableLiveUpdateNotification = true, enableFloatingChatWindow = true)) }
                withContext(Dispatchers.Main) { check(GlobalContext.get().get<ChatService>().ensureConversationLoaded(conversationId)) }
            }
            Thread.sleep(1800)
            val activationSurvived = LanguagePackRuntime.activeSnapshot.value.pack?.id == id
            record("activation-survives-other-setting-write", activationSurvived,
                "runtime=${LanguagePackRuntime.activeSnapshot.value.pack?.id}, settings=${store.settingsFlow.value.activeLanguagePackId}")
            // No runtime reactivation: notification and floating coverage must use the persisted selection.
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            Thread.sleep(1700)
            runBlocking { GlobalContext.get().get<AppEventBus>().emit(AppEvent.ChatGenerationUpdate(conversationId, UIMessage(role = MessageRole.ASSISTANT, parts = emptyList()), "LPQA notification")) }
            val notifications = context.getSystemService(NotificationManager::class.java)
            val noticeFound = runCatching {
                compose.waitUntil(8_000) { notifications.activeNotifications.any { it.notification.extras.getString(Notification.EXTRA_SUB_TEXT) == "LPQA-V2 Generating" } }
            }.isSuccess
            val noticeDetails = notifications.activeNotifications.map { n -> "${n.notification.extras.getString(Notification.EXTRA_TITLE)}|${n.notification.extras.getString(Notification.EXTRA_SUB_TEXT)}" }
            record("real-chat-live-notification", noticeFound, "runtime=${LanguagePackRuntime.activeSnapshot.value.pack?.id}; notices=$noticeDetails; synthetic waiting update")
            val tracker = GlobalContext.get().get<ChatFloatingTracker>()
            val floatingFound = runCatching { compose.waitUntil(8_000) { tracker.window.value != null } }.isSuccess
            record("real-floating-tracker", floatingFound, "Synthetic pending tool; no tool execution or model requests")
            if (floatingFound) {
                compose.runOnUiThread { tracker.expand() }
                val translatedFloat = runCatching {
                    compose.waitUntil(12_000) { runCatching { compose.onAllNodesWithText("LPQA-V2 Maximize").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
                }.isSuccess
                screenshot("floating-panel")
                record("real-floating-panel-translation", translatedFloat, "Actual FloatingX panel; runtime=${LanguagePackRuntime.activeSnapshot.value.pack?.id}; appText=${app.getString(R.string.floating_chat_maximize)}")
            }
            tracker.dismiss()
            notifications.cancelAll()
            File(output, "completed").writeText("matrix completed")
        } catch (e: Throwable) {
            screenshot("unexpected-failure")
            record("harness-error", false, e.stackTraceToString())
            throw e
        } finally {
            fixtureUris.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
            runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
            LanguagePackRuntime.setActivePack(context, null)
        }
        check((0 until results.length()).all { results.getJSONObject(it).getBoolean("pass") }) { "Device matrix contains failures; see results.json" }
    }
}
