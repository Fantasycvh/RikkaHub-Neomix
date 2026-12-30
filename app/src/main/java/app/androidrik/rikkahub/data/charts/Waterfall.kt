package app.androidrik.rikkahub.data.charts

import java.math.BigDecimal
import kotlin.math.abs

enum class WaterfallRole(val wireName: String) {
    Delta("delta"), Subtotal("subtotal"), Total("total");

    companion object {
        fun parse(name: String) = entries.firstOrNull { it.wireName == name }
    }
}

internal data class WaterfallStep(
    val role: WaterfallRole,
    val value: Double,
    val before: Double,
    val after: Double,
) {
    val base get() = if (role == WaterfallRole.Delta) before else 0.0
}

/** Decimal accumulation keeps checkpoints such as 0.1 + 0.2 = 0.3 exact. */
internal fun ChartModel.waterfallSteps(): List<WaterfallStep>? {
    val values = series.singleOrNull()?.values ?: return null
    if (roles.isNotEmpty() && roles.size != values.size || abs(opening) !in 0.0..ChartModel.MAX_ABS_VALUE) return null
    var balance = BigDecimal.valueOf(opening)
    val limit = BigDecimal.valueOf(ChartModel.MAX_ABS_VALUE)
    return values.mapIndexed { index, value ->
        val role = roles.getOrNull(index) ?: WaterfallRole.Delta
        val before = balance.toDouble()
        if (abs(value) !in 0.0..ChartModel.MAX_ABS_VALUE) return null
        if (role == WaterfallRole.Delta) {
            balance += BigDecimal.valueOf(value)
            if (balance.abs() > limit) return null
        } else if (value != before) return null
        WaterfallStep(role, value, before, balance.toDouble())
    }
}
