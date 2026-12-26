package app.androidrik.rikkahub.ui.components.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo

internal class CardSlotAttachToken {
    @Volatile
    var attached: Boolean = false
}

internal class CardSlotGuardState(
    @Volatile var visible: Boolean,
    @Volatile var slotToken: Any,
)

internal fun shouldPlaceCardSlot(
    guard: CardSlotGuardState,
    measuredSlotToken: Any,
    attachToken: CardSlotAttachToken?,
): Boolean = guard.visible &&
    guard.slotToken === measuredSlotToken &&
    attachToken?.attached == true

private class CardSlotAttachNode(
    var token: CardSlotAttachToken,
) : Modifier.Node() {
    override fun onAttach() {
        token.attached = true
    }

    override fun onDetach() {
        token.attached = false
    }

    override fun onReset() {
        token.attached = false
    }
}

private data class CardSlotAttachElement(
    val token: CardSlotAttachToken,
) : ModifierNodeElement<CardSlotAttachNode>() {
    override fun create(): CardSlotAttachNode = CardSlotAttachNode(token)

    override fun update(node: CardSlotAttachNode) {
        if (node.token !== token) {
            node.token.attached = false
            node.token = token
        }
        node.token.attached = node.isAttached
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "cardSlotAttachGuard"
    }
}

/**
 * Permanent layout boundary guarding conditionally mounted card subtrees (e.g. WebViews)
 * against stale `Placeable` placement crashes under Lookahead / `SharedTransitionLayout`.
 */
@Composable
internal fun SafeCardSlotLayout(
    visible: Boolean,
    slotToken: Any,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier.fillMaxWidth(),
    onStalePlacementSkipped: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val visibleState: MutableState<Boolean> = remember { mutableStateOf(visible) }.apply {
        value = visible
    }
    val slotTokenState: MutableState<Any> = remember { mutableStateOf(slotToken) }.apply {
        value = slotToken
    }
    val guard = remember { CardSlotGuardState(visible, slotToken) }.apply {
        this.visible = visible
        this.slotToken = slotToken
    }
    val staleCallbackHolder = remember { arrayOf(onStalePlacementSkipped) }.apply {
        this[0] = onStalePlacementSkipped
    }

    val measurePolicy = remember(visibleState, slotTokenState, guard, staleCallbackHolder) {
        MeasurePolicy { measurables, constraints ->
            val isVisible = visibleState.value
            val measuredSlotToken = slotTokenState.value
            if (!isVisible || measurables.isEmpty()) {
                val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
                return@MeasurePolicy layout(width, constraints.minHeight) {}
            }
            val measurable = measurables[0]
            val attachToken = measurable.layoutId as? CardSlotAttachToken
            val placeable = measurable.measure(constraints)
            val width = maxOf(constraints.minWidth, placeable.width)
            val height = maxOf(constraints.minHeight, placeable.height)
            layout(width, height) {
                if (shouldPlaceCardSlot(guard, measuredSlotToken, attachToken)) {
                    placeable.placeRelative(0, 0)
                } else {
                    staleCallbackHolder[0]?.invoke()
                }
            }
        }
    }

    Layout(
        modifier = modifier,
        measurePolicy = measurePolicy,
        content = {
            if (visible) {
                key(slotToken) {
                    val attachToken = remember(slotToken) { CardSlotAttachToken() }
                    Box(
                        modifier = contentModifier
                            .then(CardSlotAttachElement(attachToken))
                            .layoutId(attachToken),
                    ) {
                        content()
                    }
                }
            }
        },
    )
}
