package app.androidrik.rikkahub.security

import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.ui.components.security.AppLockGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Real Material Dialog windows and Activity backgrounding in a dedicated application ID. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ReviewGuardDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before fun ready(): Unit = runBlocking {
        check(context.packageName == "app.androidrik.rikkahub.guardverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(45_000))
    }

    @Test fun sheetCannotSurviveRelockAndSavedPageReturnsAfterPin() = verifyModal(sheet = true)
    @Test fun alertCannotSurviveRelockAndSavedPageReturnsAfterPin() = verifyModal(sheet = false)

    @Test fun yRealActivityEnforcesPersistedLock(): Unit = runBlocking {
        val store = GlobalContext.get().get<SettingsStore>()
        store.awaitLoaded()
        val setting = createAppLockSetting("1234", timeoutSeconds = 0, allowDeviceCredential = false)
        store.update { it.copy(appLock = setting) }
        ActivityScenario.launch<RouteActivity>(Intent(context, RouteActivity::class.java)).use { scenario ->
            compose.waitUntil(15_000) { compose.onAllNodesWithText("应用已锁定").fetchSemanticsNodes().size == 1 }
            unlock()
            compose.onAllNodesWithText("应用已锁定").assertCountEquals(0)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("应用已锁定").assertIsDisplayed()
        }
    }

    /** Also run this method alone after force-stop to check a genuine process restart. */
    @Test fun zPersistedLockSurvivesProcessRestart(): Unit = runBlocking {
        val setting = GlobalContext.get().get<SettingsStore>().awaitLoaded().appLock
        assertTrue(setting.isActive)
        assertTrue(verifyAppLockPin("1234", setting))
        ActivityScenario.launch<RouteActivity>(Intent(context, RouteActivity::class.java)).use {
            compose.waitUntil(15_000) { compose.onAllNodesWithText("应用已锁定").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithText("应用已锁定").assertIsDisplayed()
            unlock()
            compose.onAllNodesWithText("应用已锁定").assertCountEquals(0)
        }
    }

    private fun unlock(pin: String = "1234") {
        pin.forEach { compose.onNodeWithText(it.toString()).performClick() }
        // A valid PIN unlocks immediately on the final digit; invalid input needs Submit.
        if (compose.onAllNodesWithText("解锁").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("解锁").performClick()
        }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun verifyModal(sheet: Boolean) {
        val setting = createAppLockSetting("1234", timeoutSeconds = 0, allowDeviceCredential = false)
        val actions = AtomicInteger()
        ActivityScenario.launch<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        AppLockGate(setting) {
                            var page by rememberSaveable { mutableIntStateOf(0) }
                            var show by remember { mutableStateOf(false) }
                            Column {
                                Button(onClick = { page++ }) { Text("Page $page") }
                                Button(onClick = { show = true }) { Text("Open modal") }
                            }
                            if (show) {
                                if (sheet) ModalBottomSheet(onDismissRequest = { show = false }) {
                                    Button(onClick = { actions.incrementAndGet() }) { Text("SECRET ACTION") }
                                } else AlertDialog(onDismissRequest = { show = false },
                                    text = { Text("Private dialog") },
                                    confirmButton = { Button(onClick = { actions.incrementAndGet() }) { Text("SECRET ACTION") } })
                            }
                        }
                    }
                }
            }
            compose.onNodeWithText("应用已锁定").assertIsDisplayed()
            compose.onAllNodesWithText("Open modal").assertCountEquals(0)
            unlock("9999")
            compose.onNodeWithText("应用已锁定").assertIsDisplayed()
            unlock()
            compose.onNodeWithText("Page 0").performClick()
            compose.onNodeWithText("Open modal").performClick()
            compose.onNodeWithText("SECRET ACTION").assertIsDisplayed().performClick()
            assertEquals(1, actions.get())

            // HOME genuinely backgrounds the host while the separate Dialog window is open.
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME"))
                .use { it.readBytes() }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            compose.onNodeWithText("应用已锁定").assertIsDisplayed()
            compose.onAllNodesWithText("SECRET ACTION").assertCountEquals(0)
            compose.onAllNodesWithText("Open modal").assertCountEquals(0)
            assertEquals(1, actions.get())
            val output = File(context.filesDir, "guard-acceptance").apply { mkdirs() }
            File(output, if (sheet) "sheet-relocked.png" else "alert-relocked.png").outputStream().use {
                compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            unlock()
            compose.onNodeWithText("Page 1").assertIsDisplayed()
            compose.onAllNodesWithText("SECRET ACTION").assertCountEquals(0)
            compose.onNodeWithText("Open modal").performClick()
            compose.onNodeWithText("SECRET ACTION").assertIsDisplayed().performClick()
            assertEquals(2, actions.get())
        }
    }
}
