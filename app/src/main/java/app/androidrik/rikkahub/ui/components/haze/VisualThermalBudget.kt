package app.androidrik.rikkahub.ui.components.haze

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runtime thermal / power-save budget tier for liquid glass and blur leaves.
 *
 * - [NORMAL]: full glass optics (crystal dispersion/refraction when idle).
 * - [ELEVATED]: power-save mode or `THERMAL_STATUS_MODERATE` — step glass down to lighter blur.
 * - [CRITICAL]: `THERMAL_STATUS_SEVERE` or higher — disable live blur/glass and draw solid fills.
 */
enum class DeviceThermalTier {
    NORMAL,
    ELEVATED,
    CRITICAL,
}

internal fun resolveDeviceThermalTier(
    thermalStatus: Int,
    powerSaveMode: Boolean,
): DeviceThermalTier = when {
    thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> DeviceThermalTier.CRITICAL
    powerSaveMode || thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE -> DeviceThermalTier.ELEVATED
    else -> DeviceThermalTier.NORMAL
}

internal fun shouldDowngradeGlassToBlur(tier: DeviceThermalTier): Boolean =
    tier != DeviceThermalTier.NORMAL

internal fun shouldDisableLiveBlur(tier: DeviceThermalTier): Boolean =
    tier == DeviceThermalTier.CRITICAL

/**
 * Zero-recomposition CompositionLocal channels: passing the [State] container instead of its
 * unwrapped value ensures providers never recompose their subtrees on thermal or scroll transitions;
 * only effect leaves that read `.value` invalidate.
 */
val LocalGlassThermalTier = staticCompositionLocalOf<State<DeviceThermalTier>> {
    mutableStateOf(DeviceThermalTier.NORMAL)
}

val LocalGlassScrollActive = staticCompositionLocalOf<State<Boolean>> {
    mutableStateOf(false)
}

/**
 * Process-level event-driven monitor for thermal status and power-save mode.
 * Zero polling when idle; all [PowerManager] Binder reads execute on [Dispatchers.IO].
 */
internal object DeviceThermalBudgetMonitor {
    private val _tier = MutableStateFlow(DeviceThermalTier.NORMAL)
    val tier: StateFlow<DeviceThermalTier> = _tier.asStateFlow()

    private val started = AtomicBoolean(false)

    fun ensureStarted(context: Context, scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return

        val refreshAsync: () -> Unit = {
            scope.launch(Dispatchers.IO) {
                val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching { powerManager.currentThermalStatus }.getOrDefault(0)
                } else {
                    0
                }
                val powerSaveMode = runCatching { powerManager.isPowerSaveMode }.getOrDefault(false)
                val next = resolveDeviceThermalTier(
                    thermalStatus = thermalStatus,
                    powerSaveMode = powerSaveMode,
                )
                if (_tier.value != next) {
                    _tier.value = next
                }
            }
        }

        runCatching {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    refreshAsync()
                }
            }
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                powerManager.addThermalStatusListener { refreshAsync() }
            }
        }

        refreshAsync()
    }
}
