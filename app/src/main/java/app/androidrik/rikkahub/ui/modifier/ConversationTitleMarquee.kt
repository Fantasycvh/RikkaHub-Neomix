package app.androidrik.rikkahub.ui.modifier

import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.androidrik.rikkahub.ui.components.motion.rememberDecorativeAnimationGate
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced

/** 仅在标题可见且允许动效时滚动；其余情况沿用 Text 的单行省略。 */
@Composable
internal fun Modifier.conversationTitleMarquee(enabled: Boolean = true): Modifier {
    if (!enabled || LocalMotionTokens.current.isReduced) return this

    val gate = rememberDecorativeAnimationGate()
    val tracked = then(gate.modifier)
    return if (gate.active) tracked.basicMarquee() else tracked
}
