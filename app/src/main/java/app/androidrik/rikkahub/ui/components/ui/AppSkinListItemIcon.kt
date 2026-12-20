package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.ChromeStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.androidrik.rikkahub.data.model.IconBadgeStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle

@Composable
fun AppSkinListItemIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    if (LocalAppSkin.current.skin.shapes.iconTile == null && LocalComponentStyle.current.iconBadge == IconBadgeStyle.NONE) {
        val chrome = LocalComponentStyle.current.chrome
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = if (chrome == ChromeStyle.ENGINEERING) modifier.size(20.dp) else modifier,
            tint = if (chrome == ChromeStyle.IOS) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    } else {
        CardGroupIcon(icon = icon, modifier = modifier, contentDescription = contentDescription)
    }
}
