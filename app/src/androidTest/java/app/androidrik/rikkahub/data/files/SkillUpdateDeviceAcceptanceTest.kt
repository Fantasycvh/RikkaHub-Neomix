package app.androidrik.rikkahub.data.files

import android.app.Application
import android.app.NotificationManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import androidx.room.Room
import androidx.work.*
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.hooks.rememberUserSettingsState
import app.androidrik.rikkahub.ui.pages.extensions.skills.SkillsPage
import app.androidrik.rikkahub.ui.pages.extensions.skills.SkillsVM
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.rikkahub.service.SkillUpdateMonitor
import app.androidrik.rikkahub.service.SkillUpdateScheduler
import app.androidrik.rikkahub.service.SkillUpdateCheckWorker
import app.androidrik.rikkahub.service.SKILL_UPDATE_WORK_NAME
import app.androidrik.rikkahub.service.SKILL_UPDATE_CHANNEL_ID
import com.dokar.sonner.rememberToasterState
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.zip.ZipFile
import io.pebbletemplates.pebble.PebbleEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Explicitly isolated package only. HTTP responses are controlled, storage and UI are production code. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SkillUpdateDeviceAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(app, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }
    private val scope = AppScope()
    private var ownsKoin = false
    private lateinit var evidence: File
    private lateinit var profile: Context
    private lateinit var settings: SettingsStore
    private lateinit var manager: SkillManager
    private lateinit var database: AppDatabase
    private lateinit var vm: SkillsVM
    private lateinit var service: SkillUpdateService
    private lateinit var monitor: SkillUpdateMonitor
    private val fixture = GitHubFixture()
    private val fontScale = mutableFloatStateOf(1f)
    private val log = mutableListOf<String>()

    @Before fun setup() = runBlocking<Unit> {
        Assume.assumeTrue("Use the isolated Skill update host", app.packageName == "app.androidrik.rikkahub.nativeverification.debug" && app.javaClass == Application::class.java)
        val requestedToken = InstrumentationRegistry.getArguments().getString("skillRunToken")
        Assume.assumeNotNull(requestedToken)
        val token = requireNotNull(requestedToken)
        require(token.matches(Regex("[a-z0-9]+")))
        evidence = File(app.filesDir, "skill-update-acceptance/$token").apply { mkdirs() }
        profile = object : ContextWrapper(app) {
            override fun getFilesDir() = File(evidence, "profile/files").apply { mkdirs() }
        }
        runCatching { WorkManager.getInstance(app) }.getOrElse {
            WorkManager.initialize(app, Configuration.Builder().build())
            WorkManager.getInstance(app)
        }
        database = Room.inMemoryDatabaseBuilder(profile, AppDatabase::class.java).build()
        val koin = startKoin {
            androidContext(app)
            modules(module {
                single { SettingsStore(profile, scope, File(evidence, "settings.preferences_pb")) }
                single { database }
                single { PebbleEngine.Builder().build() }
                single { monitor }
                viewModel { vm }
            })
        }.koin
        ownsKoin = true
        settings = koin.get()
        withTimeout(10_000) { settings.awaitLoaded() }
        manager = SkillManager(profile, settings)
        service = SkillUpdateService(manager, HttpSkillGitHubClient(fixture::request))
        monitor = SkillUpdateMonitor(profile, settings, manager, scope, service)
        instrumentation.runOnMainSync { vm = SkillsVM(manager, app, service, monitor) }
    }

    @After fun teardown() = runBlocking<Unit> {
        if (::vm.isInitialized) vm.viewModelScope.cancel()
        scope.coroutineContext[Job]!!.cancelAndJoin()
        if (::database.isInitialized) database.close()
        if (ownsKoin) stopKoin()
        if (::evidence.isInitialized && log.isNotEmpty()) File(evidence, "results.txt").appendText(log.joinToString("\n", postfix = "\n"))
    }

    @Test fun updatePipelineAndUi() = runBlocking {
        val url = fixture.url("demo")
        service.install(url).getOrThrow()
        assertEquals("a".repeat(40), manager.findSkill("demo")!!.source!!.commit)
        assertArrayEquals(GitHubFixture.binary, manager.readForUpdate("demo")!!["image.bin"])
        pass("Install receipt and binary attachment on Android filesystem")
        settings.update { current -> current.copy(dynamicColor = false, assistants = current.assistants.mapIndexed { i, a ->
            if (i == 0) a.copy(enabledSkills = a.enabledSkills + "demo") else a
        }) }
        withTimeout(10_000) { settings.settingsFlow.first { it.assistants.first().enabledSkills.contains("demo") } }
        assertTrue(manager.saveSkillFile("demo", "SKILL.md", fixture.md("demo", "local edit").decodeToString()))
        assertTrue(manager.saveSkillFile("demo", "local-only.txt", "keep me"))
        val original = manager.readForUpdate("demo")!!
        fixture.ref = "b".repeat(40)
        val plan = service.check("demo").getOrThrow()
        assertTrue(plan.localChanges.any)
        assertEquals(SkillChanges(1, 1, 1), plan.changes)
        fixture.failPath = "image.bin"
        assertTrue(service.update(plan, true).isFailure)
        assertEquals(skillHashes(original, true), skillHashes(manager.readForUpdate("demo")!!, true))
        fixture.failPath = null
        fixture.corrupt = true
        assertTrue(service.update(plan, true).isFailure)
        assertEquals(skillHashes(original, true), skillHashes(manager.readForUpdate("demo")!!, true))
        fixture.corrupt = false
        pass("Interrupted and corrupted downloads retain all original files and receipt")

        showPage()
        reloadPage()
        waitForLoaded("demo")
        search("demo")
        compose.onNodeWithText("检查").performScrollTo().performClick()
        waitForCheck("demo")
        compose.onNodeWithText("更新", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("备份后覆盖").assertIsDisplayed()
        screenshot("01-local-conflict.png")
        compose.onNodeWithText("取消").performClick()
        assertEquals(skillHashes(original, true), skillHashes(manager.readForUpdate("demo")!!, true))
        pass("Conflict confirmation can cancel without modifying files")
        compose.onNodeWithText("更新", substring = false).performScrollTo().performClick()
        // The branch moves after checking. The confirmed version must remain b, never c.
        fixture.ref = "c".repeat(40)
        compose.onNodeWithText("备份后覆盖").performClick()
        waitForIdle()
        val updated = manager.readForUpdate("demo")!!
        assertArrayEquals(fixture.md("demo", "version b"), updated["SKILL.md"])
        assertFalse("old.txt" in updated)
        assertTrue("new.txt" in updated)
        assertFalse("local-only.txt" in updated)
        assertArrayEquals(GitHubFixture.binary, updated["image.bin"])
        assertEquals("b".repeat(40), manager.findSkill("demo")!!.source!!.commit)
        assertTrue(settings.settingsFlow.value.assistants.first().enabledSkills.contains("demo"))
        pass("Single update pins checked commit, adds/deletes files and preserves assistant binding")
        val backup = vm.backups.value.single()
        ZipFile(backup).use { zip ->
            assertEquals(original.size, zip.size())
            original.forEach { (path, bytes) -> assertArrayEquals(bytes, zip.getInputStream(zip.getEntry("demo/$path")).readBytes()) }
        }
        val exported = File(evidence, "exported-before-update.zip")
        val exportedResult = CompletableDeferred<String>()
        instrumentation.runOnMainSync { vm.exportBackup(backup, Uri.fromFile(exported)) { exportedResult.complete(it) } }
        assertTrue(withTimeout(10_000) { exportedResult.await() }.startsWith("备份已导出"))
        assertArrayEquals(File(backup).readBytes(), exported.readBytes())
        val imported = CompletableDeferred<Boolean>()
        instrumentation.runOnMainSync { vm.importSkillFromFile(app, Uri.fromFile(exported)) { success, _ -> imported.complete(success) } }
        assertTrue(withTimeout(10_000) { imported.await() })
        waitForIdle()
        assertEquals(skillHashes(original, true), skillHashes(manager.readForUpdate("demo")!!, true))
        pass("VM export and ZIP reimport restore exact bytes, local extras and previous receipt")

        // Check/commit race must fail even after an earlier overwrite confirmation.
        val stale = service.check("demo").getOrThrow()
        manager.saveSkillFile("demo", "late.txt", "typed after check")
        assertTrue(service.update(stale, true).isFailure)
        assertEquals("typed after check", manager.resolveSkillFile("demo", "late.txt")!!.readText())
        pass("Editing after check rejects stale overwrite on real storage")

        // Remove only the synthetic skill to prepare the batch scenario.
        manager.findSkill("demo")?.let { manager.deleteSkill(it) }
        fixture.ref = "a".repeat(40)
        service.install(fixture.url("clean")).getOrThrow()
        service.install(fixture.url("dirty")).getOrThrow()
        manager.saveSkillFile("dirty", "local.txt", "local")
        fixture.ref = "b".repeat(40)
        // Recreate VM to simulate returning to the manager after another screen changed its contents.
        reloadPage()
        search("")
        compose.onNodeWithText("检查全部更新").performScrollTo().performClick()
        waitForCheck("clean")
        assertTrue(vm.updates.value["dirty"]!!.localChanges.any)
        compose.onNodeWithText("更新全部", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("将更新 1 个技能，跳过 1 个有本地修改的技能。失败项目可单独重试。").assertIsDisplayed()
        screenshot("02-batch-confirmation.png")
        compose.onNode(hasText("更新") and hasAnyAncestor(isDialog())).performClick()
        waitForIdle()
        assertEquals("b".repeat(40), manager.findSkill("clean")!!.source!!.commit)
        assertEquals("a".repeat(40), manager.findSkill("dirty")!!.source!!.commit)
        assertEquals("local", manager.resolveSkillFile("dirty", "local.txt")!!.readText())
        pass("Batch UI updates clean skill and skips local conflict")

        manager.saveSkill("legacy", fixture.md("legacy", "legacy draft").decodeToString())
        reloadPage()
        search("legacy")
        compose.runOnIdle { fontScale.floatValue = 1.5f }
        compose.onNodeWithText("来源", substring = false).performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performClick().performTextInput(fixture.url("legacy"))
        compose.onNodeWithText("绑定来源", substring = false).assertIsDisplayed()
        screenshot("03-source-input-ime-large-font.png")
        compose.onNodeWithText("绑定来源", substring = false).performClick()
        waitForIdle()
        assertNotNull(manager.findSkill("legacy")!!.source)
        assertArrayEquals(fixture.md("legacy", "legacy draft"), manager.readForUpdate("legacy")!!["SKILL.md"])
        pass("Legacy source binding at 1.5x font with keyboard preserves local draft")
        compose.runOnIdle { fontScale.floatValue = 1f }
        search("clean")
        screenshot("04-management-result.png")
        File(evidence, "cold-start-ready.txt").writeText("b".repeat(40))
    }

    /** Run separately after adb force-stop; verifies a new process rather than a new manager only. */
    @Test fun coldStartReceiptReload() = runBlocking {
        Assume.assumeTrue("Run the pipeline in an earlier process first", File(evidence, "cold-start-ready.txt").isFile)
        val clean = manager.findSkill("clean")!!
        assertEquals("b".repeat(40), clean.source!!.commit)
        assertEquals(fixture.url("clean"), clean.source.url)
        assertArrayEquals(GitHubFixture.binary, manager.readForUpdate("clean")!!["image.bin"])
        assertEquals("a".repeat(40), manager.findSkill("dirty")!!.source!!.commit)
        assertEquals("local", manager.resolveSkillFile("dirty", "local.txt")!!.readText())
        fixture.ref = "b".repeat(40)
        assertFalse(service.check("clean").getOrThrow().changes.any)
        showPage()
        waitForLoaded("clean")
        search("clean")
        assertTrue(vm.backups.value.isNotEmpty())
        screenshot("05-cold-start.png")
        pass("Force-stopped process reloads receipts, files, conflicts and backup list")
    }

    @Test fun publicGitHubRoundTrip() = runBlocking {
        val live = SkillUpdateService(manager)
        val url = "https://github.com/vercel-labs/skills/tree/main/skills/find-skills"
        val name = live.install(url).getOrThrow()
        val source = manager.findSkill(name)!!.source!!
        assertEquals(url, source.url)
        assertTrue(source.commit.matches(Regex("[0-9a-f]{40}")))
        val checked = live.check(name).getOrThrow()
        assertFalse(checked.localChanges.any)
        live.update(checked).getOrThrow()
        assertEquals(checked.remote.commit, manager.findSkill(name)!!.source!!.commit)
        assertFalse(live.check(name).getOrThrow().localChanges.any)
        File(evidence, "live-github.txt").writeText("$url\ninstalled=${source.commit}\nupdated=${checked.remote.commit}\n")
        pass("Public GitHub HTTPS install, check, pinned download and verification on device")
    }

    @Test fun backgroundChecksAndNotifications() = runBlocking {
        service.install(fixture.url("background")).getOrThrow()
        fixture.ref = "b".repeat(40)
        val requests = fixture.requests
        assertFalse(monitor.checkInBackground())
        assertEquals(requests, fixture.requests)
        settings.update { it.copy(skillUpdateChecks = SkillUpdateCheckSettings(true, false, true)) }
        settings.settingsFlow.first { it.skillUpdateChecks.enabled }
        val work = WorkManager.getInstance(app)
        SkillUpdateScheduler.reconcile(app, SkillUpdateCheckSettings(true, true, true))
        val periodic = withTimeout(10_000) { work.getWorkInfosForUniqueWorkFlow(SKILL_UPDATE_WORK_NAME).first { it.isNotEmpty() }.last() }
        assertEquals(NetworkType.UNMETERED, periodic.constraints.requiredNetworkType)
        work.cancelUniqueWork(SKILL_UPDATE_WORK_NAME)
        withTimeout(10_000) { work.getWorkInfosForUniqueWorkFlow(SKILL_UPDATE_WORK_NAME).first { jobs -> jobs.all { it.state.isFinished } } }
        val request = OneTimeWorkRequestBuilder<SkillUpdateCheckWorker>().build()
        work.enqueue(request)
        val finished = withTimeout(30_000) { work.getWorkInfoByIdFlow(request.id).first { it?.state?.isFinished == true } }!!
        assertEquals(WorkInfo.State.SUCCEEDED, finished.state)
        val notifications = app.getSystemService(NotificationManager::class.java)
        fun notice() = notifications.activeNotifications.single { it.notification.channelId == SKILL_UPDATE_CHANNEL_ID }
        compose.waitUntil(10_000) { notifications.activeNotifications.any { it.notification.channelId == SKILL_UPDATE_CHANNEL_ID } }
        val first = notice()
        assertTrue(monitor.state.value.records.getValue("background").available)
        assertEquals("a".repeat(40), manager.findSkill("background")!!.source!!.commit)
        val original = skillHashes(manager.readForUpdate("background")!!, true)
        monitor.checkInBackground()
        assertEquals(first.postTime, notice().postTime)
        val previousFingerprint = monitor.state.value.notifiedFingerprint
        fixture.ref = "c".repeat(40)
        monitor.checkInBackground()
        assertNotEquals(previousFingerprint, monitor.state.value.notifiedFingerprint)
        assertTrue(notice().postTime >= first.postTime)
        assertNotEquals(null, monitor.state.value.notifiedFingerprint)
        fixture.failSnapshot = true
        monitor.checkInBackground()
        assertTrue(monitor.state.value.records.getValue("background").available)
        assertNotNull(monitor.state.value.records.getValue("background").error)
        assertEquals(original, skillHashes(manager.readForUpdate("background")!!, true))
        fixture.failSnapshot = false
        settings.update { it.copy(skillUpdateChecks = it.skillUpdateChecks.copy(enabled = false, notifications = false)) }
        settings.settingsFlow.first { !it.skillUpdateChecks.enabled }
        val beforeDisable = fixture.requests
        assertFalse(monitor.checkInBackground())
        assertEquals(beforeDisable, fixture.requests)
        monitor.start()
        compose.waitUntil(10_000) { notifications.activeNotifications.none { it.notification.channelId == SKILL_UPDATE_CHANNEL_ID } }
        pass("Actual WorkManager worker checks without installing; network constraint, deduplication, failure preservation and disable pass")
        File(evidence, "background-ready.txt").writeText("ready")
    }

    @Test fun backgroundStateAfterColdStart() = runBlocking {
        Assume.assumeTrue("Run background checks in an earlier process first", File(evidence, "background-ready.txt").isFile)
        compose.waitUntil(10_000) { "background" in monitor.state.value.records }
        assertFalse(settings.settingsFlow.value.skillUpdateChecks.enabled)
        assertFalse(settings.settingsFlow.value.skillUpdateChecks.unmeteredOnly)
        assertFalse(settings.settingsFlow.value.skillUpdateChecks.notifications)
        assertTrue(monitor.state.value.records.getValue("background").available)
        assertEquals("a".repeat(40), manager.findSkill("background")!!.source!!.commit)
        pass("Background results and disabled setting persist after a real process restart")
    }

    @Test fun autoCheckSettingsUi() = runBlocking {
        settings.update { it.copy(skillUpdateChecks = SkillUpdateCheckSettings(false, false, false)) }
        settings.settingsFlow.first { !it.skillUpdateChecks.enabled && !it.skillUpdateChecks.unmeteredOnly }
        monitor.start()
        showPage()
        compose.waitUntil(10_000) { !vm.autoCheckSettings.value.enabled && !vm.autoCheckSettings.value.unmeteredOnly }
        compose.onNodeWithText("自动检查：已关闭").performScrollTo().performClick()
        compose.onNodeWithText("开启每日检查").performClick()
        compose.waitUntil(10_000) { vm.autoCheckSettings.value.enabled }
        compose.onNodeWithText("仅限非计费网络").performClick()
        compose.waitUntil(10_000) { vm.autoCheckSettings.value.unmeteredOnly }
        screenshot("08-auto-check-settings.png")
        compose.onNodeWithText("开启每日检查").performClick()
        compose.waitUntil(10_000) { !vm.autoCheckSettings.value.enabled }
        compose.onNodeWithText("完成").performClick()
        pass("Auto-check sheet toggles persist through process scope and disable the scheduled work")
    }

    @Test fun systemDocumentPickerRoundTrip() = runBlocking {
        service.install(fixture.url("saf-demo")).getOrThrow()
        manager.saveSkillFile("saf-demo", "local.txt", "preserve local data")
        val before = skillHashes(manager.readForUpdate("saf-demo")!!, true)
        fixture.ref = "b".repeat(40)
        val backup = service.update(service.check("saf-demo").getOrThrow(), true).getOrThrow().backupPath!!
        showPage()
        reloadPage()
        search("saf-demo")
        compose.onNodeWithText("导出更新前备份（${vm.backups.value.size}）").performScrollTo().performClick()
        compose.onNodeWithText(File(backup).name).performScrollTo().performClick()
        val fileName = "neomix-skill-saf-${InstrumentationRegistry.getArguments().getString("skillRunToken")}.zip"
        openNativeDownloads()
        val editable = awaitNative { it.isEditable }
        editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, fileName)
        })
        screenshotNative("06-system-save-picker.png")
        clickNative(awaitNative { it.text?.toString()?.lowercase() in setOf("保存", "save") && it.isEnabled })
        val exported = withTimeout(10_000) {
            var bytes = byteArrayOf()
            while (bytes.size < 4 || bytes[0] != 80.toByte() || bytes[1] != 75.toByte()) {
                delay(200)
                bytes = shellBytes("cat /sdcard/Download/$fileName")
            }
            bytes
        }
        assertArrayEquals(File(backup).readBytes(), exported)
        manager.saveSkillFile("saf-demo", "local.txt", "changed after export")
        compose.onNodeWithContentDescription(app.getString(R.string.skills_page_add_title)).performClick()
        compose.onNodeWithText(app.getString(R.string.skills_page_import_from_file)).performClick()
        openNativeDownloads()
        clickNative(awaitNative { it.text?.toString() == fileName })
        compose.waitUntil(15_000) { !vm.busy.value && skillHashes(manager.readForUpdate("saf-demo")!!, true) == before }
        assertEquals(before, skillHashes(manager.readForUpdate("saf-demo")!!, true))
        shellBytes("rm -f /sdcard/Download/$fileName")
        screenshot("07-system-picker-restored.png")
        pass("Real Android CreateDocument and OpenDocument pickers grant content URIs and restore exact skill bytes")
    }

    /** A normal, separately signed release process: no fixture client, fake Application or test DI. */
    @Test fun releasePackageSmoke() {
        val releasePackage = "app.androidrik.rikkahub.nativeverification"
        fun open() { shellBytes("am start -W -n $releasePackage/app.androidrik.rikkahub.RouteActivity -a app.androidrik.rikkahub.action.SKILL_UPDATES") }
        open()
        awaitNative(45_000) { it.packageName?.toString() == releasePackage && it.text?.toString() == "自动检查：已关闭" }
        clickNative(awaitNative { it.contentDescription?.toString() == app.getString(R.string.skills_page_add_title) })
        clickNative(awaitNative { it.text?.toString() == app.getString(R.string.skills_page_import_from_github) })
        val field = awaitNative { it.isEditable }
        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                "https://github.com/vercel-labs/skills/tree/main/skills/find-skills")
        })
        clickNative(awaitNative { it.text?.toString() == app.getString(R.string.skills_page_import_confirm) && it.isEnabled && nativeClickTarget(it) != null })
        awaitNative(45_000) { it.text?.toString() == "find-skills" }
        clickNative(awaitNative { it.text?.toString() == "自动检查：已关闭" })
        clickNative(awaitNative { it.text?.toString() == "仅限非计费网络" })
        clickNative(awaitNative { it.text?.toString() == "开启每日检查" })
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        // Exercise the real persisted periodic job without depending on OEM dispatch latency.
        val jobPattern = Regex("JOB #[^/]+/([0-9]+):.*" + Regex.escape(releasePackage) + "/")
        var jobLines = emptyList<String>()
        val jobDeadline = SystemClock.uptimeMillis() + 5_000
        while (jobLines.isEmpty() && SystemClock.uptimeMillis() < jobDeadline) {
            jobLines = shellBytes("dumpsys jobscheduler").decodeToString().lineSequence()
                .filter { jobPattern.containsMatchIn(it) }.toList()
            if (jobLines.isEmpty()) SystemClock.sleep(200)
        }
        File(evidence, "release-jobs.txt").writeText(jobLines.joinToString("\n"))
        jobLines.mapNotNull { jobPattern.find(it)?.groupValues?.get(1) }.distinct().forEach {
            shellBytes("cmd jobscheduler run -f $releasePackage $it")
        }
        awaitNative(45_000) { it.text?.toString()?.let { text -> text.startsWith("已记录") && text.contains("0 个检查失败") } == true }
        SystemClock.sleep(400)
        screenshotNative("09-release-background-result.png")
        shellBytes("am force-stop $releasePackage")
        open()
        awaitNative(45_000) { it.text?.toString() == "自动检查：已开启" }
        awaitNative { it.text?.toString()?.startsWith("已记录") == true }
        screenshotNative("10-release-cold-start.png")
        clickNative(awaitNative { it.text?.toString() == "自动检查：已开启" })
        clickNative(awaitNative { it.text?.toString() == "开启每日检查" })
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        awaitNative { it.text?.toString() == "自动检查：已关闭" }
        pass("Normal R8 release: notification route, public GitHub import, actual periodic worker, persisted cache/settings and cold start pass")
    }

    private fun showPage() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 760.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale.floatValue)) {
                    RikkahubTheme(ColorMode.LIGHT) {
                        val current by rememberUserSettingsState()
                        CompositionLocalProvider(LocalSettings provides current,
                            LocalNavController provides Navigator(remember { mutableStateListOf<NavKey>(Screen.Skills) }),
                            LocalToaster provides rememberToasterState()) {
                            Surface(Modifier.fillMaxSize()) { SkillsPage() }
                        }
                    }
                }
            }
        }
    }

    private fun reloadPage() {
        // Existing VM exposes current skills by save callback, without installing a replacement or changing DI.
        val name = manager.listSkills().first { !it.builtin }.name
        instrumentation.runOnMainSync { vm.saveSkill(name, manager.readSkillContent(name)!!) {} }
        waitForIdle()
    }

    private fun search(text: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun waitForLoaded(name: String) = compose.waitUntil(15_000) { vm.skills.value.any { it.name == name } }
    private fun waitForIdle() {
        compose.waitUntil(20_000) { !vm.busy.value }
        compose.waitForIdle()
    }
    private fun waitForCheck(name: String) {
        compose.waitUntil(20_000) { !vm.busy.value && (name in vm.updates.value || name in vm.updateErrors.value) }
        assertNull(vm.updateErrors.value[name])
        compose.waitForIdle()
    }
    private fun screenshot(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(400)
        screenshotNative(name)
    }
    private fun screenshotNative(name: String) {
        File(evidence, name).outputStream().use {
            check(instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
    private fun shellBytes(command: String): ByteArray = instrumentation.uiAutomation.executeShellCommand(command).use {
        java.io.FileInputStream(it.fileDescriptor).readBytes()
    }
    private fun openNativeDownloads() {
        awaitNative { it.packageName?.toString()?.contains("documentsui") == true }
        clickNative(awaitNative { it.contentDescription?.toString() in setOf("显示根目录", "Show roots", "Open navigation drawer", "打开导航抽屉") })
        clickNative(awaitNative { it.text?.toString() in setOf("下载", "Downloads", "Download") && nativeClickTarget(it) != null })
    }
    private fun awaitNative(timeoutMs: Long = 15_000, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && predicate(node)) return node
            for (index in 0 until node.childCount) visit(node.getChild(index))?.let { return it }
            return null
        }
        val until = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < until) {
            visit(instrumentation.uiAutomation.rootInActiveWindow)?.let { return it }
            SystemClock.sleep(100)
        }
        error("System document picker control did not appear")
    }
    private fun nativeClickTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return target
    }
    private fun clickNative(node: AccessibilityNodeInfo) {
        check(nativeClickTarget(node)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }
    private fun pass(message: String) { log += "PASS: $message" }

    private class GitHubFixture {
        @Volatile var ref = "a".repeat(40)
        @Volatile var failPath: String? = null
        @Volatile var corrupt = false
        @Volatile var failSnapshot = false
        @Volatile var requests = 0
        companion object { val binary = byteArrayOf(0, -1, -128, 10, 13, 1) }
        fun md(name: String, body: String) = "---\nname: $name\ndescription: Skill update device acceptance\n---\n$body\n".toByteArray()
        fun url(name: String) = "https://github.com/acceptance/skills/tree/main/skills/$name"
        private fun files(name: String, commit: String): Map<String, ByteArray> = if (commit.startsWith('a')) {
            mapOf("SKILL.md" to md(name, "version a"), "image.bin" to binary, "old.txt" to "old".toByteArray())
        } else {
            mapOf("SKILL.md" to md(name, if (commit.startsWith('b')) "version b" else "version c"),
                "image.bin" to binary, "new.txt" to "new".toByteArray())
        }
        fun request(url: String): ByteArray {
            requests++
            val uri = URI(url)
            if (failSnapshot) throw IOException("Injected offline check")
            if ("/commits/" in uri.path) return """{"sha":"$ref"}""".toByteArray()
            if ("/git/blobs/" in uri.path) throw IOException("Injected fallback connection interrupted")
            if (uri.host == "api.github.com") {
                val name = uri.path.substringAfter("/contents/skills/")
                val commit = URLDecoder.decode(uri.rawQuery.substringAfter("ref="), "UTF-8")
                return buildJsonArray {
                    files(name, commit).forEach { (path, bytes) -> add(buildJsonObject {
                        put("type", "file"); put("path", "skills/$name/$path"); put("sha", skillBlobHash(bytes)); put("size", bytes.size)
                    }) }
                }.toString().toByteArray()
            }
            check(uri.host == "raw.githubusercontent.com")
            val segments = uri.path.split('/')
            val commit = segments[3]
            val name = segments[5]
            val path = segments.drop(6).joinToString("/")
            if (path == failPath) throw IOException("Injected connection interrupted")
            if (corrupt && path == "image.bin") return byteArrayOf(99)
            return files(name, commit).getValue(path)
        }
    }
}
