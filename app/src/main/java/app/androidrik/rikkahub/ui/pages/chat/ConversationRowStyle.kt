package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.data.model.UiDesignLanguage
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.ink
import app.androidrik.rikkahub.ui.theme.shape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Message02

internal data class ConversationRowStyle(
    val shape: Shape,
    val background: Color,
    val ink: Color,
    val emphasis: Boolean,
)

@Composable
internal fun conversationRowStyle(selected: Boolean): ConversationRowStyle {
    val skin = LocalAppSkin.current.skin
    val panel = skin.drawer.item
    val style = LocalComponentStyle.current
    val colors = MaterialTheme.colorScheme
    val classic = style.chrome == ChromeStyle.CLASSIC
    val expressive = style.chrome == ChromeStyle.EXPRESSIVE && style.designLanguage != UiDesignLanguage.LEGACY
    val minimal = style.chrome == ChromeStyle.MINIMAL
    val fallback = when {
        expressive -> appSkinRoundedShape(11f)
        minimal -> appSkinRoundedShape(8f)
        else -> CircleShape
    }
    val background = when {
        !selected -> Color.Transparent
        panel.background != null -> colors.primary.copy(alpha = 0.16f)
        classic -> colors.secondaryContainer
        expressive -> colors.primaryContainer
        minimal -> colors.surfaceContainerHigh
        else -> colors.surfaceColorAtElevation(8.dp)
    }
    val text = when {
        !selected || panel.background != null -> colors.onSurface
        classic -> colors.onSecondaryContainer
        expressive -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    return ConversationRowStyle(
        panel.shape(fallback, continuous = skin.shapes.continuous),
        background,
        panel.ink(text, colors.surfaceContainerLow),
        emphasis = selected && (classic || expressive || minimal),
    )
}

@Composable
internal fun conversationSectionColor(): Color = when (LocalComponentStyle.current.chrome) {
    ChromeStyle.MINIMAL, ChromeStyle.CLASSIC -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> MaterialTheme.colorScheme.primary
}

@Composable
internal fun ConversationRowIcon(selected: Boolean, pinned: Boolean, tint: Color) {
    val style = LocalComponentStyle.current
    if (style.designLanguage == UiDesignLanguage.LEGACY) return
    if (style.chrome != ChromeStyle.CLASSIC && style.chrome != ChromeStyle.EXPRESSIVE &&
        style.chrome != ChromeStyle.MINIMAL) return
    val colors = MaterialTheme.colorScheme
    if (style.iconBadge == IconBadgeStyle.NONE) {
        Icon(HugeIcons.Message02, null, modifier = Modifier.size(19.dp), tint = tint)
    } else {
        val shape = when {
            style.iconBadge != IconBadgeStyle.EXPRESSIVE_SHAPE -> appSkinRoundedShape(9f)
            selected || pinned -> MaterialShapes.Cookie6Sided.toShape()
            else -> MaterialShapes.Arch.toShape()
        }
        val (background, foreground) = when {
            selected -> colors.primary to colors.onPrimary
            pinned -> colors.tertiaryContainer to colors.onTertiaryContainer
            else -> colors.secondaryContainer to colors.onSecondaryContainer
        }
        Box(Modifier.size(30.dp).background(background, shape), contentAlignment = Alignment.Center) {
            Icon(HugeIcons.Message02, null, modifier = Modifier.size(16.dp), tint = foreground)
        }
    }
    Spacer(Modifier.size(10.dp))
}
