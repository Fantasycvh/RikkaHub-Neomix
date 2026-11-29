package app.androidrik.rikkahub.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.files.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

const val SKILL_UPDATE_CHANNEL_ID = "skill_updates"
const val SKILL_UPDATE_ACTION = "app.androidrik.rikkahub.action.SKILL_UPDATES"
const val SKILL_UPDATE_WORK_NAME = "skill-update-check"
private val noticeId = NotificationIds.stableId("skills", "updates")

fun skillUpdatesIntent(context: Context): Intent = Intent(context, RouteActivity::class.java)
    .setAction(SKILL_UPDATE_ACTION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** Only checks metadata. Neither the worker nor a notification can install or overwrite a skill. */
class SkillUpdateMonitor(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val manager: SkillManager,
    private val scope: AppScope,
    private val updater: SkillUpdateService = SkillUpdateService(manager),
) {
    private val mutex = Mutex()
    private val backgroundMutex = Mutex()
    private val started = AtomicBoolean(false)
    private val cache = SkillUpdateCheckCache(context.filesDir.resolve("skill-update-checks.json"))
    private var loaded = false
    private val mutableState = MutableStateFlow(SkillUpdateCheckState())
    val state = mutableState.asStateFlow()
    val configuration = settingsStore.settingsFlow.map { it.skillUpdateChecks }
        .stateIn(scope, SharingStarted.Eagerly, SkillUpdateCheckSettings())

    init { scope.launch(Dispatchers.IO) { mutex.withLock { load() } } }

    /** Called after boot Ready; restored settings also reconcile the persisted periodic work. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            settingsStore.awaitLoaded()
            settingsStore.settingsFlow.map { it.skillUpdateChecks }.distinctUntilChanged().collect { config ->
                try {
                    SkillUpdateScheduler.reconcile(context, config)
                    if (!config.enabled || !config.notifications) {
                        mutex.withLock {
                            load()
                            NotificationManagerCompat.from(context).cancel(noticeId)
                            save(mutableState.value.copy(notifiedFingerprint = null))
                        }
                    } else {
                        mutex.withLock { load(); reconcileNotice(notify = false) }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w("SkillUpdateMonitor", "reconcile failed", e) }
            }
        }
    }

    fun configure(transform: (SkillUpdateCheckSettings) -> SkillUpdateCheckSettings) {
        scope.launch { settingsStore.update { it.copy(skillUpdateChecks = transform(it.skillUpdateChecks)) } }
    }

    suspend fun record(name: String, result: kotlin.Result<SkillUpdatePlan>) = mutex.withLock {
        load()
        val skill = withContext(Dispatchers.IO) { manager.findSkill(name) }
        val source = skill?.source ?: return@withLock
        val now = System.currentTimeMillis()
        val record = result.fold(
            onSuccess = { if (it.source.checkIdentity() != source.checkIdentity()) return@withLock else checkedSkillRecord(it, now) },
            onFailure = { failedSkillRecord(source, mutableState.value.records[name], now, it.message ?: "检查失败") },
        )
        save(mutableState.value.copy(records = mutableState.value.records + (name to record)))
        reconcileNotice(notify = false)
    }

    suspend fun invalidate(name: String) = mutex.withLock {
        load()
        save(mutableState.value.copy(records = mutableState.value.records - name))
        reconcileNotice(notify = false)
    }

    suspend fun refresh() = mutex.withLock {
        load()
        val skills = withContext(Dispatchers.IO) { manager.listSkills() }
        val valid = mutableState.value.validRecords(skills)
        if (valid != mutableState.value.records) save(mutableState.value.copy(records = valid))
        reconcileNotice(notify = false)
    }

    /** Serialize background runs, and honor a switch-off occurring during network requests. */
    suspend fun checkInBackground(): Boolean = backgroundMutex.withLock {
        settingsStore.awaitLoaded()
        if (!backgroundAllowed()) return false
        val names = withContext(Dispatchers.IO) { manager.listSkills().filter { it.source != null }.map { it.name } }
        val completed = withTimeoutOrNull(8 * 60_000L) {
            for (name in names) {
                currentCoroutineContext().ensureActive()
                if (!backgroundAllowed()) return@withTimeoutOrNull false
                record(name, updater.check(name))
            }
            true
        } ?: false
        mutex.withLock {
            load()
            if (!settingsStore.settingsFlow.value.skillUpdateChecks.enabled) return false
            val skills = withContext(Dispatchers.IO) { manager.listSkills() }
            save(mutableState.value.copy(records = mutableState.value.validRecords(skills), lastBackgroundCheckAt = if (completed) System.currentTimeMillis() else mutableState.value.lastBackgroundCheckAt))
            reconcileNotice(notify = true)
        }
        return true
    }

    private fun backgroundAllowed(): Boolean {
        val config = settingsStore.settingsFlow.value.skillUpdateChecks
        return config.enabled && (!config.unmeteredOnly ||
            !context.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered)
    }

    private suspend fun load() {
        if (!loaded) { mutableState.value = withContext(Dispatchers.IO) { cache.read() }; loaded = true }
    }
    private suspend fun save(state: SkillUpdateCheckState) {
        withContext(Dispatchers.IO) {
            runCatching { cache.write(state) }.onFailure { Log.w("SkillUpdateMonitor", "cache write failed", it) }
        }
        mutableState.value = state
    }

    private suspend fun reconcileNotice(notify: Boolean) {
        val state = mutableState.value
        val skills = withContext(Dispatchers.IO) { manager.listSkills() }
        val records = state.validRecords(skills)
        val fingerprint = skillUpdateNoticeFingerprint(records)
        val notifications = NotificationManagerCompat.from(context)
        if (fingerprint == null) {
            notifications.cancel(noticeId)
            if (state.notifiedFingerprint != null) save(state.copy(notifiedFingerprint = null))
            return
        }
        val config = settingsStore.settingsFlow.value.skillUpdateChecks
        if (!config.enabled || !config.notifications || fingerprint == state.notifiedFingerprint) return
        val updatingExisting = !notify && state.notifiedFingerprint != null &&
            context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.any { it.id == noticeId }
        if (!notify && !updatingExisting) return
        if (records.values.none { it.available && it.error == null }) return
        notifications.createNotificationChannel(NotificationChannelCompat.Builder(SKILL_UPDATE_CHANNEL_ID,
            NotificationManagerCompat.IMPORTANCE_DEFAULT).setName("技能更新提醒").build())
        if (!notificationRouteAvailable(context, SKILL_UPDATE_CHANNEL_ID)) return
        val names = records.filterValues { it.available }.keys.sorted()
        val pending = PendingIntent.getActivity(context, noticeId, skillUpdatesIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            notifications.notify(noticeId, NotificationCompat.Builder(context, SKILL_UPDATE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_rikkahub).setContentTitle("${names.size} 个技能有可用更新")
                .setContentText(names.joinToString("、").take(200)).setContentIntent(pending)
                .setAutoCancel(true).setOnlyAlertOnce(updatingExisting).build())
            save(state.copy(notifiedFingerprint = fingerprint))
        } catch (e: SecurityException) { Log.w("SkillUpdateMonitor", "notification denied", e) }
    }
}

object SkillUpdateScheduler {
    fun reconcile(context: Context, settings: SkillUpdateCheckSettings) {
        val work = WorkManager.getInstance(context)
        if (!settings.enabled) { work.cancelUniqueWork(SKILL_UPDATE_WORK_NAME); return }
        val request = PeriodicWorkRequestBuilder<SkillUpdateCheckWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(
                if (settings.unmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            ).setRequiresBatteryNotLow(true).build()).build()
        work.enqueueUniquePeriodicWork(SKILL_UPDATE_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

class SkillUpdateCheckWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    override suspend fun doWork(): Result {
        if ((applicationContext as? RikkaHubApp)?.awaitBootReady() == false) return Result.retry()
        return try {
            get<SkillUpdateMonitor>().checkInBackground()
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Log.w("SkillUpdateWorker", "check failed", e); Result.failure() }
    }
}
