package app.androidrik.rikkahub.data.i18n

import android.content.res.Resources
import android.util.Log
import android.util.SparseArray
import java.util.IllegalFormatException
import java.util.Locale

private const val TAG = "LanguagePackResources"
private const val APP_PACKAGE_PREFIX = 0x7f

/**
 * Immutable [Resources] wrapper that overrides Android `<string>` lookups with an active external
 * language pack.
 *
 * Each pack switch or same-ID update constructs a brand-new instance with a new [revision], so
 * Compose `LocalResources` and `remember(..., resources)` caches (e.g. `SettingGlobalSearchPage`)
 * automatically invalidate and recompute without leaving stale strings behind.
 *
 * Does NOT mutate global [Locale.getDefault] so model prompt/compression language stays decoupled
 * from UI language.
 */
@Suppress("DEPRECATION")
internal class LanguagePackResources(
    internal val baseResources: Resources,
    val revision: Long,
    val packId: String,
    private val overrides: SparseArray<String>,
    private val fallbackResources: Resources?,
) : Resources(baseResources.assets, baseResources.displayMetrics, baseResources.configuration) {

    private fun isAppResource(id: Int): Boolean = (id ushr 24) == APP_PACKAGE_PREFIX

    override fun getText(id: Int): CharSequence {
        overrides.get(id)?.let { return it }
        val fb = fallbackResources
        if (fb != null && isAppResource(id)) {
            runCatching { return fb.getText(id) }
        }
        return baseResources.getText(id)
    }

    override fun getText(id: Int, def: CharSequence?): CharSequence? {
        overrides.get(id)?.let { return it }
        val fb = fallbackResources
        if (fb != null && isAppResource(id)) {
            runCatching { return fb.getText(id, def) }
        }
        return baseResources.getText(id, def)
    }

    override fun getString(id: Int): String {
        overrides.get(id)?.let { return it }
        val fb = fallbackResources
        if (fb != null && isAppResource(id)) {
            runCatching { return fb.getString(id) }
        }
        return baseResources.getString(id)
    }

    override fun getString(id: Int, vararg formatArgs: Any?): String {
        val template = overrides.get(id)
        if (template != null) {
            try {
                return String.format(Locale.ROOT, template, *formatArgs)
            } catch (e: IllegalFormatException) {
                Log.w(TAG, "Format failed for resId=0x${id.toString(16)} in pack=$packId; falling back", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unexpected format error for resId=0x${id.toString(16)} in pack=$packId; falling back", e)
            }
        }
        val fb = fallbackResources
        if (fb != null && isAppResource(id)) {
            runCatching { return fb.getString(id, *formatArgs) }
        }
        return baseResources.getString(id, *formatArgs)
    }
}
