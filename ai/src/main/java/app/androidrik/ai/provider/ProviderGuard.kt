package app.androidrik.ai.provider

import app.androidrik.ai.core.TokenUsage
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/**
 * 供应商级请求守卫配置（RPM / TPM / 允许时间窗 / 定时锁定）。
 *
 * 所有字段均有保守默认值且默认关闭（`enabled = false`），旧序列化配置零迁移。
 */
@Serializable
data class ProviderGuardConfig(
    val enabled: Boolean = false,
    /** 每分钟最大请求数（滑动 60s 窗口）；<= 0 表示不限制 */
    val maxRpm: Int = 0,
    /** 每分钟最大 token 数（滑动 60s 窗口，按实报 prompt+completion 累计）；<= 0 表示不限制 */
    val maxTpm: Int = 0,
    /** 允许请求的本地开始时间（HH:mm，如 "09:00"）；留空表示不限制 */
    val allowedWindowStart: String = "",
    /** 允许请求的本地结束时间（HH:mm，如 "23:00"，支持跨午夜如 "22:00"-"06:00"）；留空表示不限制 */
    val allowedWindowEnd: String = "",
    /** 定时锁定截止时间戳（epoch ms）；null 或 <= 当前时间表示未锁定 */
    val lockedUntilEpochMs: Long? = null,
    /** 命中 RPM/TPM 时是否自动等待窗口释放（true = 可取消等待；false = 立即报错拦截） */
    val waitOnRateLimit: Boolean = true,
) {
    /** 当前时刻是否处于有效定时锁定状态。 */
    fun isLockedAt(nowMillis: Long): Boolean =
        lockedUntilEpochMs != null && lockedUntilEpochMs > nowMillis

    /** 是否配置了有效的允许时间窗。 */
    fun hasValidTimeWindow(): Boolean =
        parseHourMinute(allowedWindowStart) != null && parseHourMinute(allowedWindowEnd) != null
}

enum class ProviderGuardBlockReason {
    SCHEDULED_LOCK,
    OUTSIDE_TIME_WINDOW,
    RPM_LIMIT,
    TPM_LIMIT,
}

/**
 * 供应商请求被 [ProviderGuard] 拦截时抛出。
 * 属确定性策略拒绝：生成重试策略不应对其做网络重试或同供应商换 Key。
 */
class ProviderGuardBlockedException(
    val providerName: String,
    val reason: ProviderGuardBlockReason,
    message: String,
) : IllegalStateException(message)

private val HOUR_MINUTE_REGEX = Regex("""^(\d{1,2}):(\d{2})$""")

/** 解析 `HH:mm` 为当日分钟数（0..1439）；非法返回 null。 */
fun parseHourMinute(text: String): Int? {
    val trimmed = text.trim()
    val match = HOUR_MINUTE_REGEX.matchEntire(trimmed) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/**
 * 判断当日分钟数 [minuteOfDay] 是否落在 `[startMinute, endMinute)` 允许窗口内。
 * - `start == end` 视为全天允许；
 * - `start < end` 为常规日间窗口；
 * - `start > end` 为跨午夜窗口（如 22:00–06:00）。
 */
fun isWithinTimeWindow(minuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean = when {
    startMinute == endMinute -> true
    startMinute < endMinute -> minuteOfDay in startMinute until endMinute
    else -> minuteOfDay >= startMinute || minuteOfDay < endMinute
}

/** 将剩余锁定毫秒数格式化为紧凑中文时长（如 "2 小时 15 分钟"、"45 秒"）。 */
fun formatRemainingLockDuration(remainingMs: Long): String {
    val totalSeconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
    if (totalSeconds < 60L) return "${totalSeconds} 秒"
    val totalMinutes = (totalSeconds + 59L) / 60L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours == 0L -> "${minutes} 分钟"
        minutes == 0L -> "${hours} 小时"
        else -> "${hours} 小时 ${minutes} 分钟"
    }
}

/**
 * 进程内供应商请求守卫：执行定时锁定、时间窗门控以及 60s 滑动窗口 RPM/TPM 限流。
 *
 * 线程安全：按 providerId 独立加锁，等待窗口释放期间不持有锁且响应协程取消。
 */
class ProviderGuard(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val localMinuteOfDay: (Long) -> Int = { ms ->
        val zdt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        zdt.hour * 60 + zdt.minute
    },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private class ProviderWindow {
        val lock = Any()
        val requestTimestamps = ArrayDeque<Long>()
        val tokenEvents = ArrayDeque<Pair<Long, Int>>()
    }

    private val windows = ConcurrentHashMap<Uuid, ProviderWindow>()

    /**
     * 请求发出前的统一门控检查；若通过则登记本次请求时间戳。
     * 定时锁定或时间窗外立即抛 [ProviderGuardBlockedException]；
     * 命中 RPM/TPM 时按 [ProviderGuardConfig.waitOnRateLimit] 等待或抛错。
     */
    suspend fun beforeRequest(provider: ProviderSetting) {
        val config = provider.guardOption ?: return
        if (!config.enabled) return
        val window = windows.computeIfAbsent(provider.id) { ProviderWindow() }

        while (true) {
            val now = nowMillis()
            // 1. 定时锁定检查
            val lockedUntil = config.lockedUntilEpochMs
            if (lockedUntil != null && now < lockedUntil) {
                val remaining = formatRemainingLockDuration(lockedUntil - now)
                throw ProviderGuardBlockedException(
                    providerName = provider.name,
                    reason = ProviderGuardBlockReason.SCHEDULED_LOCK,
                    message = "供应商「${provider.name}」处于定时锁定状态，剩余约 $remaining",
                )
            }

            // 2. 允许时间窗检查
            val startMin = parseHourMinute(config.allowedWindowStart)
            val endMin = parseHourMinute(config.allowedWindowEnd)
            if (startMin != null && endMin != null) {
                val currentMin = localMinuteOfDay(now)
                if (!isWithinTimeWindow(currentMin, startMin, endMin)) {
                    throw ProviderGuardBlockedException(
                        providerName = provider.name,
                        reason = ProviderGuardBlockReason.OUTSIDE_TIME_WINDOW,
                        message = "供应商「${provider.name}」仅允许在 ${config.allowedWindowStart.trim()}–${config.allowedWindowEnd.trim()} 使用",
                    )
                }
            }

            // 3. 滑动 60 秒 RPM / TPM 检查
            var waitMs = 0L
            var blockReason: ProviderGuardBlockReason? = null
            var admitted = false

            synchronized(window.lock) {
                pruneExpiredLocked(window, now)
                val rpmWait = if (config.maxRpm > 0 && window.requestTimestamps.size >= config.maxRpm) {
                    (window.requestTimestamps.first() + WINDOW_MILLIS - now).coerceAtLeast(1L)
                } else {
                    0L
                }
                val tpmWait = if (config.maxTpm > 0) {
                    computeTpmWaitLocked(window, config.maxTpm, now)
                } else {
                    0L
                }
                if (rpmWait <= 0L && tpmWait <= 0L) {
                    window.requestTimestamps.addLast(now)
                    admitted = true
                } else if (rpmWait >= tpmWait) {
                    waitMs = rpmWait
                    blockReason = ProviderGuardBlockReason.RPM_LIMIT
                } else {
                    waitMs = tpmWait
                    blockReason = ProviderGuardBlockReason.TPM_LIMIT
                }
            }

            if (admitted) return

            if (!config.waitOnRateLimit) {
                val reason = blockReason ?: ProviderGuardBlockReason.RPM_LIMIT
                val detail = when (reason) {
                    ProviderGuardBlockReason.RPM_LIMIT -> "已达 RPM 上限 (${config.maxRpm}/分)"
                    ProviderGuardBlockReason.TPM_LIMIT -> "已达 TPM 上限 (${config.maxTpm}/分)"
                    else -> "触发速率限制"
                }
                throw ProviderGuardBlockedException(
                    providerName = provider.name,
                    reason = reason,
                    message = "供应商「${provider.name}」$detail，请约 ${formatRemainingLockDuration(waitMs)} 后重试",
                )
            }
            sleep(waitMs)
        }
    }

    /** 回填本次请求的实际 token 消耗，用于滑动窗口 TPM 统计。 */
    fun recordUsage(providerId: Uuid, usage: TokenUsage?) {
        val tokens = ((usage?.promptTokens ?: 0) + (usage?.completionTokens ?: 0)).coerceAtLeast(0)
        if (tokens <= 0) return
        val window = windows.computeIfAbsent(providerId) { ProviderWindow() }
        val now = nowMillis()
        synchronized(window.lock) {
            pruneExpiredLocked(window, now)
            window.tokenEvents.addLast(now to tokens)
        }
    }

    /** 清空某个供应商的滑动窗口计数（测试或手动重置用）。 */
    fun clear(providerId: Uuid) {
        windows.remove(providerId)
    }

    private fun pruneExpiredLocked(window: ProviderWindow, now: Long) {
        val cutoff = now - WINDOW_MILLIS
        while (window.requestTimestamps.isNotEmpty() && window.requestTimestamps.first() <= cutoff) {
            window.requestTimestamps.removeFirst()
        }
        while (window.tokenEvents.isNotEmpty() && window.tokenEvents.first().first <= cutoff) {
            window.tokenEvents.removeFirst()
        }
    }

    private fun computeTpmWaitLocked(window: ProviderWindow, maxTpm: Int, now: Long): Long {
        var total = 0L
        for (event in window.tokenEvents) {
            total += event.second
        }
        if (total < maxTpm) return 0L
        var remaining = total
        for ((ts, tokens) in window.tokenEvents) {
            remaining -= tokens
            if (remaining < maxTpm) {
                return (ts + WINDOW_MILLIS - now).coerceAtLeast(1L)
            }
        }
        val oldest = window.tokenEvents.firstOrNull()?.first ?: return 0L
        return (oldest + WINDOW_MILLIS - now).coerceAtLeast(1L)
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
    }
}
