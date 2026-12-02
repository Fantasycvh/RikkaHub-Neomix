package app.androidrik.rikkahub.data.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.util.Log
import android.util.SparseArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "LanguagePackRuntime"

data class ActiveLanguagePackSnapshot(
    val revision: Long = 0L,
    val pack: InstalledLanguagePack? = null,
    val fallbackBuiltin: LanguagePackFallback = LanguagePackFallback.EN,
    internal val overrides: SparseArray<String> = SparseArray(0),
)

/**
 * Process-wide external language pack runtime.
 *
 * Initialized synchronously in [app.androidrik.rikkahub.RikkaHubApp.attachBaseContext] using the
 * raw (unwrapped) base [Context], so it is safe to query before Koin/Room/DataStore boot and never
 * recurses through `RikkaHubApp.getResources()`.
 *
 * [app.androidrik.rikkahub.ui.activity.SafeModeActivity] intentionally bypasses this runtime.
 */
object LanguagePackRuntime {
    private val revisionCounter = AtomicLong(0L)

    @Volatile
    private var rawBaseContext: Context? = null

    @Volatile
    private var store: LanguagePackStore? = null

    @Volatile
    private var cachedBaseline: I18nBaseline? = null

    private val _installedPacks = MutableStateFlow<List<InstalledLanguagePack>>(emptyList())
    val installedPacks: StateFlow<List<InstalledLanguagePack>> = _installedPacks.asStateFlow()

    private val _activeSnapshot = MutableStateFlow(ActiveLanguagePackSnapshot())
    val activeSnapshot: StateFlow<ActiveLanguagePackSnapshot> = _activeSnapshot.asStateFlow()

    private data class WrapperCacheKey(
        val baseIdentity: Int,
        val revision: Long,
        val configuration: Configuration,
        val densityDpi: Int,
    )

    @Volatile
    private var lastWrapperPair: Pair<WrapperCacheKey, LanguagePackResources>? = null

    fun init(unwrappedBaseContext: Context) {
        if (rawBaseContext != null) return
        rawBaseContext = unwrappedBaseContext
        val localStore = LanguagePackStore(unwrappedBaseContext)
        store = localStore
        reloadFromDiskInternal(unwrappedBaseContext, localStore)
    }

    fun getBaseline(context: Context): I18nBaseline {
        cachedBaseline?.let { return it }
        val target = rawBaseContext ?: context.applicationContext ?: context
        val parsed = target.assets.open(LANGUAGE_PACK_BASELINE_ASSET).use { input ->
            LanguagePackCodec.parseBaseline(input)
        }
        cachedBaseline = parsed
        return parsed
    }

    @Synchronized
    fun reloadFromDisk(context: Context) {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        reloadFromDiskInternal(base, localStore)
    }

    @Synchronized
    fun syncFromSettings(
        context: Context,
        activePackId: String?,
        fallbackCode: String,
    ) {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val currentPackId = LanguagePackStore.readActivePackId(base)
        val desiredFallback = LanguagePackFallback.fromCode(fallbackCode)
        val currentFallback = LanguagePackStore.readFallbackBuiltin(base)

        val changed = currentPackId != activePackId || currentFallback != desiredFallback
        if (!changed) return

        LanguagePackStore.writeActivePackId(base, activePackId)
        LanguagePackStore.writeFallbackBuiltin(base, desiredFallback)
        reloadFromDisk(base)
    }

    @Synchronized
    fun setActivePack(context: Context, packId: String?) {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val normalized = packId?.takeIf { it.isNotBlank() }
        LanguagePackStore.writeActivePackId(base, normalized)
        reloadFromDisk(base)
    }

    @Synchronized
    fun setFallbackBuiltin(context: Context, fallback: LanguagePackFallback) {
        val base = rawBaseContext ?: context.applicationContext ?: context
        LanguagePackStore.writeFallbackBuiltin(base, fallback)
        reloadFromDisk(base)
    }

    @Synchronized
    fun installOrUpdate(
        context: Context,
        preview: LanguagePackPreview,
        activate: Boolean,
    ): InstalledLanguagePack {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        val installed = localStore.installOrUpdate(preview, getBaseline(base))
        val currentlyActive = LanguagePackStore.readActivePackId(base)
        if (activate) {
            LanguagePackStore.writeActivePackId(base, installed.id)
        }
        // Reload if newly activated OR updating the currently active pack so revision increments
        // and all UI/search caches invalidate immediately.
        if (activate || currentlyActive == installed.id) {
            reloadFromDiskInternal(base, localStore)
        } else {
            _installedPacks.value = localStore.listInstalled(getBaseline(base))
        }
        return installed
    }

    @Synchronized
    fun deletePack(context: Context, packId: String): Boolean {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        val removed = localStore.delete(packId)
        if (!removed) return false
        val currentlyActive = LanguagePackStore.readActivePackId(base)
        if (currentlyActive == packId) {
            LanguagePackStore.writeActivePackId(base, null)
            reloadFromDiskInternal(base, localStore)
        } else {
            _installedPacks.value = localStore.listInstalled(getBaseline(base))
        }
        return true
    }

    @Synchronized
    fun resetForSafeMode(context: Context) {
        LanguagePackStore.markSafeModeReset(context)
        lastWrapperPair = null
        _activeSnapshot.value = ActiveLanguagePackSnapshot(
            revision = revisionCounter.incrementAndGet(),
            pack = null,
            fallbackBuiltin = LanguagePackStore.readFallbackBuiltin(context),
        )
    }

    fun loadAndroidStrings(context: Context, packId: String): Map<String, String> {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        return localStore.loadValidatedAndroidStrings(packId, getBaseline(base))
    }

    fun listWebPacks(context: Context): List<InstalledLanguagePack> {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        return localStore.listInstalled().filter { it.hasWebUi }
    }

    fun loadWebNamespaces(context: Context, packId: String): Map<String, JsonObject>? {
        val base = rawBaseContext ?: context.applicationContext ?: context
        val localStore = store ?: LanguagePackStore(base).also { store = it }
        return localStore.loadWebNamespaces(packId)
    }

    /**
     * Wraps [baseResources] with the currently active language pack, or returns [baseResources]
     * untouched when no external pack is active.
     */
    fun wrapResources(baseResources: Resources): Resources {
        var rawResources = baseResources
        while (rawResources is LanguagePackResources) rawResources = rawResources.baseResources
        val snapshot = _activeSnapshot.value
        val activePack = snapshot.pack ?: return rawResources
        if (baseResources is LanguagePackResources &&
            baseResources.revision == snapshot.revision &&
            baseResources.configuration == rawResources.configuration &&
            baseResources.displayMetrics.densityDpi == rawResources.displayMetrics.densityDpi
        ) {
            return baseResources
        }
        val key = WrapperCacheKey(
            baseIdentity = System.identityHashCode(rawResources),
            revision = snapshot.revision,
            configuration = Configuration(rawResources.configuration),
            densityDpi = rawResources.displayMetrics.densityDpi,
        )
        lastWrapperPair?.let { (cachedKey, cachedRes) ->
            if (cachedKey == key) return cachedRes
        }

        val fallbackRes = createFallbackResources(snapshot.fallbackBuiltin, rawResources.configuration)
        val wrapped = LanguagePackResources(
            baseResources = rawResources,
            revision = snapshot.revision,
            packId = activePack.id,
            overrides = snapshot.overrides,
            fallbackResources = fallbackRes,
        )
        lastWrapperPair = key to wrapped
        return wrapped
    }

    private fun createFallbackResources(fallback: LanguagePackFallback, configuration: Configuration): Resources? {
        val base = rawBaseContext ?: return null
        return runCatching {
            val locale = when (fallback) {
                LanguagePackFallback.EN -> Locale.US
                LanguagePackFallback.ZH -> Locale.SIMPLIFIED_CHINESE
                LanguagePackFallback.ZH_TW -> Locale.TRADITIONAL_CHINESE
            }
            val config = Configuration(configuration)
            config.setLocale(locale)
            base.createConfigurationContext(config).resources
        }.getOrNull()
    }

    private fun reloadFromDiskInternal(base: Context, localStore: LanguagePackStore) {
        val baseline = getBaseline(base)
        val installed = localStore.listInstalled(baseline)
        _installedPacks.value = installed

        val activeId = LanguagePackStore.readActivePackId(base)
        val fallback = LanguagePackStore.readFallbackBuiltin(base)
        val activePack = activeId?.let { id -> installed.firstOrNull { it.id == id } }

        val overrides = if (activePack != null) {
            val strings = localStore.loadValidatedAndroidStrings(activePack.id, baseline)
            compileIdOverrides(base, strings)
        } else {
            SparseArray(0)
        }

        lastWrapperPair = null
        _activeSnapshot.value = ActiveLanguagePackSnapshot(
            revision = revisionCounter.incrementAndGet(),
            pack = activePack,
            fallbackBuiltin = fallback,
            overrides = overrides,
        )
    }

    @Suppress("DiscouragedApi")
    private fun compileIdOverrides(base: Context, strings: Map<String, String>): SparseArray<String> {
        val out = SparseArray<String>(strings.size)
        val res = base.resources
        val pkg = base.packageName
        var mapped = 0
        for ((key, value) in strings) {
            val id = res.getIdentifier(key, "string", pkg)
            if (id != 0) {
                out.put(id, value)
                mapped += 1
            }
        }
        Log.i(TAG, "Compiled language pack overrides: $mapped / ${strings.size} keys resolved")
        return out
    }
}
