package app.androidrik.rikkahub.ui.pages.setting.search

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.data.datastore.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

data class SettingRevealHostHandle(
    val registry: SettingAnchorRegistry,
    val highlightedAnchor: State<String?>,
    val lastResolutionError: State<String?>,
)

/**
 * SPEC IA-RoundA §6.7 页面执行器与六步管线。
 *
 * 顺序红线：纯解析（无副作用） → 真实 `onSelectTab`（必要时等 currentTab 更新） → `onExpandFold`
 * → 等锚点注册 + 2 帧布局 → `bringIntoView`（重抛 CancellationException）+ 启动 1200ms 高亮 → 按 token `complete`。
 * 高亮计时挂在独立 `highlightTimerToken` 协程上：`complete` 清空 `pending` 只取消定位协程，不打断本次 1200ms 高亮；
 * 同项再次点击产生新 token 会重启计时。
 * 失败降级：主锚点超时先看兜底锚点 → 再试 `pageTopAnchorId` → 仍无则立即 `complete(token)` 清脏请求并记录
 * `lastResolutionError`（不弹技术 Toast、绝不修改任何 Switch）。
 */
@Composable
fun rememberSettingRevealHost(
    spec: SettingPageSpec,
    settings: Settings,
    onSelectTab: (SettingTabTarget) -> Unit,
    onExpandFold: (String) -> Unit,
    pageTopAnchorId: String = spec.pageTopAnchorId,
    registry: SettingAnchorRegistry = remember { SettingAnchorRegistry() },
    currentTab: () -> Int? = { null },
    channel: SettingSearchRevealChannel = SettingSearchReveal,
    prepareAnchor: suspend (String) -> Unit = {},
): SettingRevealHostHandle {
    val pending by channel.pending.collectAsStateWithLifecycle()
    val latestSpec by rememberUpdatedState(spec)
    val latestSettings by rememberUpdatedState(settings)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)
    val latestOnExpandFold by rememberUpdatedState(onExpandFold)
    val latestCurrentTab by rememberUpdatedState(currentTab)
    val latestPrepareAnchor by rememberUpdatedState(prepareAnchor)

    var highlightedAnchor by remember { mutableStateOf<String?>(null) }
    var highlightTimerToken by remember { mutableStateOf<Long?>(null) }
    var lastResolutionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pending?.token, spec.route) {
        val request = pending ?: return@LaunchedEffect
        val decision = resolveSettingRevealTarget(
            settings = latestSettings,
            spec = latestSpec,
            target = request.target,
            pageTopAnchorId = pageTopAnchorId,
        )
        if (decision !is SettingRevealDecision.Execute) return@LaunchedEffect

        lastResolutionError = decision.fallbackReason?.takeIf { it != "parent_disabled" && it != "condition_not_visible" }

        // 2. 先切 Tab（真实 setter；若提供 currentTab 供应器则确认状态已切换）
        val tab = decision.toSelectTab
        if (tab != null) {
            latestOnSelectTab(tab)
            if (latestCurrentTab() != null) {
                val switched = withTimeoutOrNull(TAB_SWITCH_TIMEOUT_MS) {
                    snapshotFlow { latestCurrentTab() }.first { it == tab.index }
                }
                if (switched == null) {
                    lastResolutionError = "tab_switch_timeout"
                }
            }
        }

        // 3. 再展开折叠（同级手风琴 setter）
        decision.toExpandFold?.let { fold -> latestOnExpandFold(fold) }

        // 4. 等锚点注册；主锚点超时先看兜底锚点再退页首
        // Lazy pages need to compose an off-screen target before it can register a requester.
        if (registry.get(decision.primaryAnchorId) == null) latestPrepareAnchor(decision.primaryAnchorId)
        var landedAnchor = decision.primaryAnchorId
        val primary = withTimeoutOrNull(ANCHOR_WAIT_TIMEOUT_MS) {
            snapshotFlow { registry.get(decision.primaryAnchorId) }.first { it != null }
        }
        val fallback = if (primary == null && decision.fallbackAnchorId != decision.primaryAnchorId) {
            registry.get(decision.fallbackAnchorId) ?: withTimeoutOrNull(FALLBACK_WAIT_TIMEOUT_MS) {
                snapshotFlow { registry.get(decision.fallbackAnchorId) }.first { it != null }
            }
        } else {
            null
        }
        if (primary == null && fallback != null) {
            landedAnchor = decision.fallbackAnchorId
        }
        val topRequester = if (primary == null && fallback == null) {
            registry.get(pageTopAnchorId) ?: withTimeoutOrNull(FALLBACK_WAIT_TIMEOUT_MS) {
                snapshotFlow { registry.get(pageTopAnchorId) }.first { it != null }
            }
        } else {
            null
        }
        val requester: BringIntoViewRequester? = primary ?: fallback ?: topRequester

        // 5. 滚动与高亮，完成后按 token complete（落 pageTop 也算降级完成）
        if (requester != null) {
            val isPageTopFallback = primary == null && fallback == null && decision.primaryAnchorId != pageTopAnchorId
            if (isPageTopFallback) {
                lastResolutionError = "primary_and_fallback_anchor_timeout"
                landedAnchor = pageTopAnchorId
            }
            // 等 2 帧完成首轮布局
            repeat(2) { withFrameNanos { } }
            try {
                requester.bringIntoView()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lastResolutionError = "bring_into_view_failed"
            }
            highlightedAnchor = landedAnchor
            highlightTimerToken = request.token
            channel.complete(request.token)
        } else {
            lastResolutionError = "anchor_not_registered"
            highlightedAnchor = null
            highlightTimerToken = null
            channel.complete(request.token)
        }
    }

    // 高亮计时独立于 pending：避免 complete(token) 清空 pending 触发 LaunchedEffect(pending?.token) 自我取消
    LaunchedEffect(highlightTimerToken) {
        val timerToken = highlightTimerToken ?: return@LaunchedEffect
        delay(REVEAL_HIGHLIGHT_DURATION_MS)
        if (highlightTimerToken == timerToken) highlightedAnchor = null
    }

    val highlightedState = remember { androidx.compose.runtime.derivedStateOf { highlightedAnchor } }
    val errorState = remember { androidx.compose.runtime.derivedStateOf { lastResolutionError } }
    return remember(registry, highlightedState, errorState) {
        SettingRevealHostHandle(
            registry = registry,
            highlightedAnchor = highlightedState,
            lastResolutionError = errorState,
        )
    }
}

private const val TAB_SWITCH_TIMEOUT_MS = 1500L
private const val ANCHOR_WAIT_TIMEOUT_MS = 1500L
private const val FALLBACK_WAIT_TIMEOUT_MS = 500L
