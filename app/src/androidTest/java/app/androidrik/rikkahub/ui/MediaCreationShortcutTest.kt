package app.androidrik.rikkahub.ui

import android.content.ComponentName
import android.content.pm.ShortcutManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RouteActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaCreationShortcutTest {
    @Test
    fun launcherResolvesToMediaCreationInThisInstallation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shortcuts = requireNotNull(context.getSystemService(ShortcutManager::class.java)).manifestShortcuts
        val intent = requireNotNull(shortcuts.single { it.id == "image_gen" }.intent)
        val route = ComponentName(context, RouteActivity::class.java)
        assertEquals("app.androidrik.rikkahub.action.MEDIA_CREATION", intent.action)
        assertEquals(route, intent.component)
        val activity = requireNotNull(context.packageManager.resolveActivity(intent, 0)).activityInfo
        assertEquals(route, ComponentName(activity.packageName, activity.name))
    }
}
