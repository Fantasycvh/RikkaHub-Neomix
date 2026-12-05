package app.androidrik.rikkahub.security

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom

const val MIN_APP_LOCK_PIN_LENGTH = 4
const val MAX_APP_LOCK_PIN_LENGTH = 12

/** 自动重新锁定宽限时长（秒）：立即 / 1 分钟 / 5 分钟 / 15 分钟 */
val APP_LOCK_TIMEOUT_OPTIONS: List<Int> = listOf(0, 60, 300, 900)

private const val PIN_HASH_ITERATIONS = 10_000
private const val PIN_SALT_BYTES = 16

/**
 * 应用锁配置（设备本地安全态，不随跨设备备份迁移，见 [app.androidrik.rikkahub.data.sync.BackupPortability]）。
 */
@Serializable
data class AppLockSetting(
    val enabled: Boolean = false,
    val pinHash: String = "",
    val pinSalt: String = "",
    /** 退到后台多久后重新锁定（秒）；0 = 立即锁定。 */
    val timeoutSeconds: Int = 60,
    /** 设备已设系统锁屏（指纹/人脸/图案/密码）时，允许通过系统验证解锁。 */
    val allowDeviceCredential: Boolean = true,
) {
    val isConfigured: Boolean
        get() = pinHash.isNotBlank() && pinSalt.isNotBlank()

    val isActive: Boolean
        get() = enabled && isConfigured
}

fun isValidAppLockPin(pin: String): Boolean =
    pin.length in MIN_APP_LOCK_PIN_LENGTH..MAX_APP_LOCK_PIN_LENGTH && pin.all { it.isDigit() }

fun generateAppLockSalt(random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(PIN_SALT_BYTES)
    random.nextBytes(bytes)
    return bytes.toHexString()
}

fun hashAppLockPin(pin: String, salt: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val saltBytes = salt.toByteArray(Charsets.UTF_8)
    var current = digest.digest("$salt:$pin".toByteArray(Charsets.UTF_8))
    repeat(PIN_HASH_ITERATIONS - 1) {
        digest.reset()
        digest.update(current)
        digest.update(saltBytes)
        current = digest.digest()
    }
    return current.toHexString()
}

fun verifyAppLockPin(pin: String, setting: AppLockSetting): Boolean {
    if (!setting.isConfigured || pin.isEmpty()) return false
    val candidate = hashAppLockPin(pin, setting.pinSalt)
    return MessageDigest.isEqual(
        candidate.toByteArray(Charsets.UTF_8),
        setting.pinHash.toByteArray(Charsets.UTF_8),
    )
}

fun createAppLockSetting(
    pin: String,
    timeoutSeconds: Int = 60,
    allowDeviceCredential: Boolean = true,
    salt: String = generateAppLockSalt(),
): AppLockSetting {
    require(isValidAppLockPin(pin)) {
        "PIN must be $MIN_APP_LOCK_PIN_LENGTH..$MAX_APP_LOCK_PIN_LENGTH digits"
    }
    return AppLockSetting(
        enabled = true,
        pinHash = hashAppLockPin(pin, salt),
        pinSalt = salt,
        timeoutSeconds = timeoutSeconds.coerceAtLeast(0),
        allowDeviceCredential = allowDeviceCredential,
    )
}

/**
 * 判断从后台回到前台（或冷启动）时是否需要锁定。
 *
 * - 未启用或未配置 PIN：永不锁
 * - [lastBackgroundAtMs] 为 null：视为冷启动/尚未解锁，必须锁
 * - 系统时间回拨（`nowMs < lastBackgroundAtMs`）：保守策略，立即锁
 * - 否则比较退后台耗时与 `timeoutSeconds * 1000L`
 */
fun shouldLockOnResume(
    setting: AppLockSetting,
    lastBackgroundAtMs: Long?,
    nowMs: Long,
): Boolean {
    if (!setting.isActive) return false
    if (lastBackgroundAtMs == null) return true
    val elapsedMs = nowMs - lastBackgroundAtMs
    if (elapsedMs < 0L) return true
    return elapsedMs >= setting.timeoutSeconds.coerceAtLeast(0) * 1000L
}

/**
 * 应用锁前台/后台会话状态机（纯 JVM 状态机，供 Compose Gate 与单元测试共用）。
 */
class AppLockSessionState(
    initialLocked: Boolean = false,
    initialUnlockedOnce: Boolean = false,
    initialLastBackgroundAtMs: Long? = null,
) {
    var isLocked: Boolean = initialLocked
        private set
    var hasUnlockedOnce: Boolean = initialUnlockedOnce
        private set
    var lastBackgroundAtMs: Long? = initialLastBackgroundAtMs
        private set

    fun syncSetting(setting: AppLockSetting) {
        if (!setting.isActive) {
            isLocked = false
            lastBackgroundAtMs = null
            return
        }
        if (!hasUnlockedOnce) {
            isLocked = true
        }
    }

    fun onBackground(setting: AppLockSetting, nowMs: Long) {
        if (!setting.isActive) return
        if (!isLocked) {
            lastBackgroundAtMs = nowMs
        }
    }

    fun onForeground(setting: AppLockSetting, nowMs: Long) {
        if (!setting.isActive) {
            isLocked = false
            lastBackgroundAtMs = null
            return
        }
        if (!hasUnlockedOnce || shouldLockOnResume(setting, lastBackgroundAtMs, nowMs)) {
            isLocked = true
        }
    }

    fun unlock() {
        isLocked = false
        hasUnlockedOnce = true
        lastBackgroundAtMs = null
    }

    fun lockNow(setting: AppLockSetting) {
        if (setting.isActive) {
            isLocked = true
        }
    }
}

private fun ByteArray.toHexString(): String = buildString(size * 2) {
    for (byte in this@toHexString) {
        val v = byte.toInt() and 0xFF
        append(HEX_CHARS[v ushr 4])
        append(HEX_CHARS[v and 0x0F])
    }
}

private const val HEX_CHARS = "0123456789abcdef"
