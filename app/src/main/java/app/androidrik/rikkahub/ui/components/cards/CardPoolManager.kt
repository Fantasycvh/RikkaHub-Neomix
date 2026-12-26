package app.androidrik.rikkahub.ui.components.cards

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import kotlin.math.abs

internal const val DEFAULT_KEEP_ALIVE_VIEWPORT_MULTIPLIER = 1.5f
internal const val DEFAULT_KEEP_ALIVE_NODE_DISTANCE = 6
internal const val MAX_CACHED_CARD_HEIGHTS = 256

internal data class CardKey(
    val messagePart: String,
    val pieceIndex: Int,
    val contentHash: String,
) {
    /** Stable slot identity decoupled from edited HTML content hashes. */
    fun slotKey(): CardKey = copy(contentHash = "")

    /** Message id parsed from `$messageId:$partIndex:...` when present. */
    val messageId: String?
        get() = messagePart.substringBefore(':', "").takeIf { it.isNotEmpty() && !messagePart.startsWith("standalone:") }

    companion object {
        fun of(messagePart: String, pieceIndex: Int, html: String): CardKey {
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(html.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return CardKey(messagePart = messagePart, pieceIndex = pieceIndex, contentHash = hash)
        }
    }
}

internal class CardLoadScheduler {
    private val mutex = Mutex()

    suspend fun awaitMount() {
        mutex.withLock { withFrameNanos { } }
    }
}

internal data class VerticalBounds(val top: Float, val bottom: Float) {
    val height: Float get() = bottom - top
    val center: Float get() = (top + bottom) / 2f

    fun overlapWith(other: VerticalBounds): Float =
        (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0f)

    fun gapTo(other: VerticalBounds): Float = when {
        bottom < other.top -> other.top - bottom
        top > other.bottom -> top - other.bottom
        else -> 0f
    }
}

internal enum class ScrollEdge { NONE, TOP, BOTTOM }

private data class KeepAliveCandidate(
    val key: CardKey,
    val inComposition: Boolean,
    val pixelGap: Float,
    val nodeDistance: Int,
    val recency: Int,
)

/**
 * Coordinates the bounded active-card WebView pool across `LazyColumn` scroll settles,
 * viewport-center priority with hysteresis, manual pins, offscreen keep-alive, IME narrowing,
 * and a 256-entry LRU height cache.
 */
internal class CardPoolManager {
    private val order = LinkedHashSet<CardKey>()
    private val candidates = LinkedHashMap<CardKey, Int>()
    private val detached = LinkedHashSet<CardKey>()
    private val bounds = mutableMapOf<CardKey, VerticalBounds>()
    private val manualPins = LinkedHashSet<CardKey>()
    private val active = mutableStateMapOf<CardKey, Any>()
    private val mounted = mutableMapOf<CardKey, () -> Unit>()
    private val heights = LinkedHashMap<CardKey, Int>(32, 0.75f, true)

    private val _boundsVersion = MutableStateFlow(0)
    val boundsVersionFlow: StateFlow<Int> get() = _boundsVersion
    val boundsVersion: Int get() = _boundsVersion.value

    private val _reconcileVersion = MutableStateFlow(0L)
    val reconcileVersionFlow: StateFlow<Long> get() = _reconcileVersion

    internal var reconcileCalls: Int = 0
        private set
    internal var lastVisibleCandidates: Int = 0
        private set
    internal var lastDesiredCount: Int = 0
        private set
    internal var lastViewport: VerticalBounds? = null
        private set
    internal var lastVisibleMsgCount: Int = 0
        private set

    internal fun debugSummary(): String =
        "candidates=${candidates.size} bounds=${bounds.size} active=${active.size} detached=${detached.size} " +
            "reconciles=$reconcileCalls visibleMsg=$lastVisibleMsgCount visibleCand=$lastVisibleCandidates " +
            "desired=$lastDesiredCount rv=${_reconcileVersion.value} bv=${_boundsVersion.value} vp=$lastViewport"

    private val _hasDetachedCards = MutableStateFlow(false)
    val hasDetachedCardsFlow: StateFlow<Boolean> get() = _hasDetachedCards

    val hasDetachedCards: Boolean get() = detached.isNotEmpty()

    private fun syncHasDetached() {
        _hasDetachedCards.value = detached.isNotEmpty()
    }

    fun isActive(key: CardKey): Boolean = activationOf(key) != null

    /** Only the first, measured chart on an idle list may skip the scroll-settle debounce. */
    fun canStartInitialChart(key: CardKey?, viewport: VerticalBounds?): Boolean =
        key != null && viewport != null && active.isEmpty() && candidates.size == 1 &&
            key in candidates && (bounds[key]?.overlapWith(viewport) ?: 0f) > 0f

    fun isDetached(key: CardKey): Boolean = key in detached

    fun activationOf(key: CardKey): Any? = active[key]

    fun activeKeysSnapshot(): Set<CardKey> = order.toSet()

    fun registerCandidate(key: CardKey, depth: Int): Boolean {
        val reattached = detached.remove(key)
        if (reattached) syncHasDetached()
        val depthChanged = candidates.put(key, depth) != depth
        return reattached || depthChanged
    }

    fun detachCandidate(key: CardKey) {
        candidates.remove(key)
        clearBounds(key)
        manualPins.remove(key)
        if (isActive(key)) {
            detached.add(key)
            syncHasDetached()
        }
    }

    fun unregisterCandidate(key: CardKey) {
        candidates.remove(key)
        detached.remove(key)
        syncHasDetached()
        clearBounds(key)
        manualPins.remove(key)
        release(key)
    }

    fun disposeAll() {
        val keys = (order.toList() + mounted.keys.toList()).distinct()
        candidates.clear()
        detached.clear()
        syncHasDetached()
        bounds.clear()
        manualPins.clear()
        keys.forEach(::release)
    }

    fun scheduleReconcile() {
        _reconcileVersion.value += 1L
    }

    fun updateBounds(key: CardKey, top: Float, bottom: Float) {
        val previous = bounds[key]
        if (previous != null && abs(previous.top - top) <= 2f && abs(previous.bottom - bottom) <= 2f) return
        bounds[key] = VerticalBounds(top, bottom)
        _boundsVersion.value += 1
    }

    fun clearBounds(key: CardKey) {
        if (bounds.remove(key) != null) _boundsVersion.value += 1
    }

    private fun isFullyVisible(card: VerticalBounds?, viewport: VerticalBounds): Boolean {
        if (card == null || card.height <= 0f) return false
        return card.overlapWith(viewport) >= minOf(card.height * 0.90f, viewport.height * 0.60f)
    }

    private fun isKeyValidForConversation(
        key: CardKey,
        activeMessageIds: Set<String>?,
    ): Boolean {
        if (activeMessageIds == null) return true
        val messageId = key.messageId ?: return true
        return messageId in activeMessageIds
    }

    private fun nodeDistanceOf(
        key: CardKey,
        messageIndexById: Map<String, Int>?,
        minVisibleIndex: Int?,
        maxVisibleIndex: Int?,
    ): Int? {
        if (messageIndexById == null || minVisibleIndex == null || maxVisibleIndex == null) return null
        val cardIndex = key.messageId?.let(messageIndexById::get) ?: return null
        return when {
            cardIndex < minVisibleIndex -> minVisibleIndex - cardIndex
            cardIndex > maxVisibleIndex -> cardIndex - maxVisibleIndex
            else -> 0
        }
    }

    /**
     * Updates active pool allocations using ChatRenderIndex String row keys mapped through
     * [keyToMessageId] and [orderedMessageIds].
     */
    fun updateViewport(
        visibleRowKeys: Set<String>,
        keyToMessageId: Map<String, String>,
        orderedMessageIds: List<String>,
        limit: Int,
        viewport: VerticalBounds? = null,
        edge: ScrollEdge = ScrollEdge.NONE,
        keepAliveMarginPx: Float? = null,
        keepAliveNodeDistance: Int = DEFAULT_KEEP_ALIVE_NODE_DISTANCE,
        preserveActiveDuringIme: Boolean = false,
    ) {
        val visibleMessageIds = visibleRowKeys.mapNotNullTo(HashSet()) { keyToMessageId[it] }
        val messageIndexById = orderedMessageIds.withIndex().associate { (idx, id) -> id to idx }
        val activeMessageIds = orderedMessageIds.toHashSet()
        reconcileVisible(
            visibleMessageIds = visibleMessageIds,
            limit = limit,
            viewport = viewport,
            edge = edge,
            keepAliveMarginPx = keepAliveMarginPx,
            messageIndexById = messageIndexById,
            activeMessageIds = activeMessageIds,
            keepAliveNodeDistance = keepAliveNodeDistance,
            preserveActiveDuringIme = preserveActiveDuringIme,
        )
    }

    fun reconcileVisible(
        visibleMessageIds: Set<String>,
        limit: Int,
        viewport: VerticalBounds? = null,
        edge: ScrollEdge = ScrollEdge.NONE,
        keepAliveMarginPx: Float? = null,
        messageIndexById: Map<String, Int>? = null,
        activeMessageIds: Set<String>? = null,
        keepAliveNodeDistance: Int = DEFAULT_KEEP_ALIVE_NODE_DISTANCE,
        preserveActiveDuringIme: Boolean = false,
    ) {
        reconcileCalls++
        lastViewport = viewport
        lastVisibleMsgCount = visibleMessageIds.size
        val cap = limit.coerceIn(1, 4)
        val ordered = candidates.entries.toList().asReversed()
        val visible = if (viewport == null || bounds.isEmpty()) {
            ordered.filter { (key, _) -> visibleMessageIds.isEmpty() || key.messageId in visibleMessageIds }
                .sortedBy { it.value }
        } else {
            manualPins.removeAll { key -> bounds[key]?.overlapWith(viewport) == 0f }
            val hysteresis = viewport.height * 0.08f
            ordered.filter { (key, _) ->
                bounds[key]?.let { it.overlapWith(viewport) > 0f }
                    ?: (visibleMessageIds.isEmpty() || key.messageId in visibleMessageIds)
            }.sortedWith(
                compareByDescending<Map.Entry<CardKey, Int>> { it.key in manualPins }
                    .thenByDescending { (key, _) -> isFullyVisible(bounds[key], viewport) }
                    .thenBy { (key, _) ->
                        val card = bounds[key]
                        when (edge) {
                            ScrollEdge.BOTTOM -> -(card?.bottom ?: Float.NEGATIVE_INFINITY)
                            ScrollEdge.TOP -> card?.top ?: Float.POSITIVE_INFINITY
                            ScrollEdge.NONE -> {
                                val distance = card?.let { abs(it.center - viewport.center) }
                                    ?: Float.POSITIVE_INFINITY
                                if (isActive(key) && distance.isFinite()) distance - hysteresis else distance
                            }
                        }
                    }
                    .thenByDescending { (key, _) -> bounds[key]?.overlapWith(viewport) ?: 0f }
                    .thenBy { it.value },
            )
        }
        lastVisibleCandidates = visible.size
        val desired = visible
            .take(cap)
            .mapTo(LinkedHashSet()) { it.key }
        lastDesiredCount = desired.size

        val remainingSlots = cap - desired.size
        if (remainingSlots > 0 && order.isNotEmpty()) {
            val effectiveMargin = (
                keepAliveMarginPx ?: ((viewport?.height ?: 0f) * DEFAULT_KEEP_ALIVE_VIEWPORT_MULTIPLIER)
                ).coerceAtLeast(0f)
            val keepAliveBounds = viewport?.let {
                VerticalBounds(it.top - effectiveMargin, it.bottom + effectiveMargin)
            }
            val visibleIndices = if (messageIndexById != null) {
                visibleMessageIds.mapNotNull(messageIndexById::get)
            } else {
                emptyList()
            }
            val minVisibleIndex = visibleIndices.minOrNull()
            val maxVisibleIndex = visibleIndices.maxOrNull()
            val recency = order.withIndex().associate { (idx, key) -> key to idx }

            order
                .asSequence()
                .filter { key -> key !in desired }
                .mapNotNull { key ->
                    if (!isKeyValidForConversation(key, activeMessageIds)) return@mapNotNull null

                    val inComposition = key in candidates
                    val isDetachedCard = key in detached
                    if (!inComposition && !isDetachedCard) return@mapNotNull null

                    val cardBounds = bounds[key]
                    val nodeDistance = nodeDistanceOf(key, messageIndexById, minVisibleIndex, maxVisibleIndex)

                    val eligible = when {
                        preserveActiveDuringIme -> true
                        inComposition && keepAliveBounds != null && cardBounds != null ->
                            cardBounds.overlapWith(keepAliveBounds) > 0f
                        nodeDistance != null -> nodeDistance <= keepAliveNodeDistance
                        inComposition && visibleMessageIds.isEmpty() -> true
                        isDetachedCard && messageIndexById != null && visibleIndices.isEmpty() -> true
                        isDetachedCard && visibleMessageIds.isNotEmpty() && key.messageId in visibleMessageIds -> true
                        else -> false
                    }
                    if (!eligible) return@mapNotNull null

                    val pixelGap = if (inComposition && viewport != null && cardBounds != null) {
                        cardBounds.gapTo(viewport)
                    } else {
                        Float.POSITIVE_INFINITY
                    }
                    KeepAliveCandidate(
                        key = key,
                        inComposition = inComposition,
                        pixelGap = pixelGap,
                        nodeDistance = nodeDistance ?: Int.MAX_VALUE,
                        recency = recency[key] ?: -1,
                    )
                }
                .sortedWith(
                    compareByDescending<KeepAliveCandidate> { it.inComposition }
                        .thenBy { it.pixelGap }
                        .thenBy { it.nodeDistance }
                        .thenByDescending { it.recency },
                )
                .take(remainingSlots)
                .forEach { desired.add(it.key) }
        }

        order.filter { it !in desired }
            .sortedBy { it.messageId in visibleMessageIds }
            .forEach(::release)
        desired.filterNot(::isActive).forEach(::activate)
    }

    fun pinCard(key: CardKey, limit: Int, depth: Int = 0) {
        activateManual(key = key, limit = limit, depth = depth)
    }

    fun activateManual(key: CardKey, limit: Int, depth: Int) {
        registerCandidate(key, depth)
        val cap = limit.coerceIn(1, 4)
        manualPins.remove(key)
        manualPins.add(key)
        while (manualPins.size > cap) manualPins.remove(manualPins.first())
        if (isActive(key)) touch(key) else activate(key)
        while (order.size > cap) {
            val victim = order.firstOrNull { it != key && it in detached } ?: order.first()
            release(victim)
        }
    }

    private fun activate(key: CardKey) {
        order.add(key)
        active[key] = Any()
    }

    fun touch(key: CardKey) {
        if (order.remove(key)) order.add(key)
    }

    fun mount(key: CardKey, activation: Any, dispose: () -> Unit): Boolean {
        if (activationOf(key) !== activation) return false
        mounted.put(key, dispose)?.invoke()
        return true
    }

    fun unmount(key: CardKey, dispose: () -> Unit) {
        if (mounted[key] === dispose) mounted.remove(key)
        dispose()
    }

    private fun release(key: CardKey) {
        order.remove(key)
        detached.remove(key)
        syncHasDetached()
        active.remove(key)
        mounted.remove(key)?.invoke()
    }

    fun height(key: CardKey): Int? = heights[key]

    fun saveHeight(key: CardKey, height: Int) {
        heights[key] = height
        while (heights.size > MAX_CACHED_CARD_HEIGHTS) {
            heights.remove(heights.keys.first())
        }
    }
}

internal fun isRetainedCardReusable(
    storedWebKey: CardWebViewKey,
    storedActivation: Any,
    storedReloadEpoch: Int,
    webKey: CardWebViewKey,
    activation: Any?,
    reloadEpoch: Int,
    isDestroyed: Boolean,
): Boolean = activation != null &&
    !isDestroyed &&
    storedWebKey == webKey &&
    storedActivation === activation &&
    storedReloadEpoch == reloadEpoch

internal val LocalHtmlCardPool = staticCompositionLocalOf<CardPoolManager?> { null }
