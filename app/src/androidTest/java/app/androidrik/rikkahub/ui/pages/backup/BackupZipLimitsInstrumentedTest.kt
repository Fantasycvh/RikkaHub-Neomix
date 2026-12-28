package app.androidrik.rikkahub.ui.pages.backup

import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.sync.BackupZipLimits
import app.androidrik.rikkahub.data.sync.BackupZipLimitsStore
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupZipLimitsInstrumentedTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(target, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test fun validateSaveReopenAndReset() {
        assumeTrue(target.packageName == "app.androidrik.rikkahub.backupverification.debug")
        val original = BackupZipLimitsStore.read(target)
        try {
            BackupZipLimitsStore.save(target, BackupZipLimits.DEFAULT)
            lateinit var editor: BackupZipLimitsVM
            compose.setContent {
                MaterialTheme {
                    val vm = rememberBackupZipLimitsEditor()
                    editor = vm
                    TextButton(onClick = vm::open) { Text("Open limits") }
                }
            }
            compose.waitForIdle()
            compose.waitUntil(5000) { editor.current != null }
            val open = compose.onNodeWithText("Open limits")
            val save = compose.onNodeWithText(target.getString(R.string.common_save))
            open.performClick()
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement("9000")
            save.assertIsNotEnabled()
            fields[1].performTextReplacement("16000")
            save.performScrollTo().performClick()
            compose.waitUntil(5000) { !editor.editing }
            assertEquals(BackupZipLimits.fromMiB("9000", "16000"), BackupZipLimitsStore.read(target))
            open.performClick()
            compose.onNodeWithText("9000").assertExists()
            compose.onNodeWithText(target.getString(R.string.backup_zip_reset)).performScrollTo().performClick()
            save.performScrollTo().performClick()
            compose.waitUntil(5000) { !editor.editing }
            assertEquals(BackupZipLimits.DEFAULT, BackupZipLimitsStore.read(target))
        } finally {
            BackupZipLimitsStore.save(target, original)
        }
    }
}
