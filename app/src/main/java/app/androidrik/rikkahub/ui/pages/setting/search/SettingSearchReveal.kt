package app.androidrik.rikkahub.ui.pages.setting.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.androidrik.rikkahub.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * 旧 `advancedGroup` 折叠段标识常量。
 * 在 B2–B4 作为 `SettingDestination.foldId` 的合法值继续使用，新页面手风琴折叠沿用同一 foldId 语义。
 */
object SettingAdvancedSection {
    const val USER_PROFILE = "user_profile"
    const val UI_GLASS = "ui_glass"
    const val UI_CODE_DISPLAY = "ui_code_display"
    const val MODEL_CONTEXT_LENGTH_OVERRIDE = "model_context_length_override"
    const val MODEL_OCR_BACKEND = "model_ocr_backend"
}

data class SettingRevealRequest(val token: Long, val target: SettingDestination)

/**
 * SPEC IA-RoundA §6.6：进程内 token 化 `StateFlow` 定位请求通道（唯一总线，无双总线并存）。
 *
 * - `request` 每次分配单调递增 token 覆盖旧请求；连点同一项也会产生新 token，照样重新定位高亮。
 * - 目标页在滚动与高亮启动后才调用 `complete(token)`，且只清除匹配 token（旧协程迟到完成不清新请求）。
 * - 通道不持久化：进程被杀恢复后默认开页，不崩溃、不误展开。
 */
open class SettingSearchRevealChannel {
    private val counter = AtomicLong(0)
    private val _pending = MutableStateFlow<SettingRevealRequest?>(null)
    val pending: StateFlow<SettingRevealRequest?> = _pending

    fun request(target: SettingDestination) {
        _pending.value = SettingRevealRequest(counter.incrementAndGet(), target)
    }

    fun complete(token: Long) {
        _pending.update { current -> if (current?.token == token) null else current }
    }

    fun clear() {
        _pending.value = null
    }

    /** 迁移期旧签名重载（B5 清尾删除）；经 `LegacyRevealRouteMap` 转 canonical 目标，请求源头不落旧代理路由。 */
    fun request(route: Screen, advancedSection: String?) {
        if (advancedSection.isNullOrBlank()) {
            clear()
        } else {
            request(LegacyRevealRouteMap.resolve(route, advancedSection))
        }
    }
}

object SettingSearchReveal : SettingSearchRevealChannel()

internal const val REVEAL_HIGHLIGHT_DURATION_MS = 1200L

/** 搜索命中展开后的短时高亮标记（兼容旧布尔触发调用方）。 */
@Composable
fun rememberAdvancedRevealHighlight(revealed: Boolean): Boolean {
    var active by remember(revealed) { mutableStateOf(revealed) }
    LaunchedEffect(revealed) {
        if (revealed) {
            active = true
            delay(REVEAL_HIGHLIGHT_DURATION_MS)
            active = false
        }
    }
    return active
}

/**
 * token 驱动的高亮：高亮状态由页面本地 `token` 持有且 `complete` 不清本地 token，
 * 因此过期清 pending 不会打断本次 1200ms 计时，而同项再次点击的新 token 会重启计时。
 */
@Composable
fun rememberRevealTokenHighlight(token: Long?): Boolean {
    var active by remember { mutableStateOf(token != null) }
    LaunchedEffect(token) {
        if (token != null) {
            active = true
            delay(REVEAL_HIGHLIGHT_DURATION_MS)
            active = false
        }
    }
    return active
}
