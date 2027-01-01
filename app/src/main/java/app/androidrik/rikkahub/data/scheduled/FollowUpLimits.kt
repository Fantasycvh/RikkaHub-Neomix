package app.androidrik.rikkahub.data.scheduled

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** User-wide limits on automatic memory follow-ups only, not ordinary scheduled tasks. */
@Serializable
data class FollowUpLimits(
    val paused: Boolean = false,
    val cooldownMinutes: Int = 30,
    val dailyMax: Int = 5,
) {
    fun normalized() = copy(
        cooldownMinutes = cooldownMinutes.coerceIn(0, 1_440),
        dailyMax = dailyMax.coerceIn(1, 50),
    )
}

data class FollowUpUsage(val today: Int, val lastStartedAt: Long?)

/** The caller never advances the grant when blocked. Expired grants must still reach skipReason. */
internal suspend fun FollowUpLimits.deferUntil(
    now: Long,
    expiresAt: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    usage: suspend (dayStart: Long, since: Long) -> FollowUpUsage,
): Long? {
    if (now >= expiresAt) return null
    if (paused) return expiresAt
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val cooldown = cooldownMinutes * 60_000L
    val spent = usage(dayStart, minOf(dayStart, now - cooldown))
    val dailyReset = if (spent.today >= dailyMax) {
        date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    } else now
    val next = maxOf(dailyReset, spent.lastStartedAt?.let { it + cooldown } ?: now)
    return next.takeIf { it > now }?.coerceAtMost(expiresAt)
}
