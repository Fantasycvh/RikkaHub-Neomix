package app.androidrik.rikkahub.data.datastore

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.AppScope
import java.io.File
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** design-longfile-architecture-2026-12-13 P5 · data/datastore/PreferencesStore.kt */
@RunWith(AndroidJUnit4::class)
class SettingsTransactionInstrumentedTest {
    @Test
    fun concurrentFieldsSurviveAndFailedEncodingIsNotPublished() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "settings-transaction-${Uuid.random()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        val scope = AppScope()
        try {
            val store = SettingsStore(isolated, scope, File(directory, "settings.preferences_pb"))
            withTimeout(15_000) { store.settingsFlow.first { !it.init } }
            coroutineScope {
                launch(Dispatchers.Default) { store.update { it.copy(titlePrompt = "new title") } }
                launch(Dispatchers.Default) { store.update { it.copy(suggestionPrompt = "new suggestion") } }
            }
            val failure = runCatching {
                store.update { settings ->
                    settings.copy(
                        titlePrompt = "must not escape",
                        assistants = settings.assistants.map { it.copy(temperature = Float.NaN) },
                    )
                }
            }.exceptionOrNull()
            assertTrue("Expected rejected non-finite JSON, got $failure", failure is SerializationException)
            for (snapshot in listOf(store.settingsFlow.value, store.settingsFlowRaw.first())) {
                assertEquals("new title", snapshot.titlePrompt)
                assertEquals("new suggestion", snapshot.suggestionPrompt)
            }
        } finally {
            scope.cancel()
            directory.deleteRecursively()
        }
        Unit
    }
}
