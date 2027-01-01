package app.androidrik.rikkahub.ui.pages.setting.scheduled

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import org.koin.compose.koinInject

/** Device-local receipts only. No message body, assistant, authorization or schedule is stored here. */
internal class CenterReadState(context: Context) {
    private val prefs = context.getSharedPreferences("proactive_center", Context.MODE_PRIVATE)
    private val key = "read_run_ids"

    private fun read() = prefs.getStringSet(key, emptySet()).orEmpty()

    val changes = callbackFlow<Set<String>> {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed == key) trySend(read())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(read())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Called from the UI thread; do not retire receipts for temporarily unavailable assistants. */
    fun mark(ids: Collection<String>, window: Set<String>) {
        if (ids.isEmpty()) return
        // Periodically compact to the complete 100-run window, including currently hidden owners.
        val seen = read()
        val keep = if (seen.size > 200) seen.intersect(window) else seen
        prefs.edit().putStringSet(key, keep + ids).apply()
    }
}

internal data class CenterState(
    val ledger: CenterLedger,
    val read: Set<String>,
    private val receipts: CenterReadState,
) {
    val unread = ledger.notices.map { it.run.id }.filterNot { it in read }

    fun mark(ids: List<String> = unread) = receipts.mark(ids, ledger.windowIds)
}

@Composable
internal fun rememberCenterState(retry: Int = 0): Result<CenterState>? {
    val repository = koinInject<ScheduledTaskRepository>()
    val assistants = LocalSettings.current.assistants
    val context = LocalContext.current.applicationContext
    val receipts = remember(context) { CenterReadState(context) }
    val flow = remember(repository, assistants, receipts, retry) {
        val ledger = combine(repository.flowAll(), repository.flowFollowUpRuns()) { tasks, runs ->
            centerLedger(tasks, runs, assistants)
        }
        combine(ledger, receipts.changes) { data, read ->
            Result.success(CenterState(data, read, receipts))
        }.flowOn(Dispatchers.IO).catch { emit(Result.failure(it)) }
    }
    return key(flow) {
        val state by flow.collectAsStateWithLifecycle(initialValue = null)
        state
    }
}
