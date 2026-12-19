package app.androidrik.rikkahub.ui.pages.chat

// 批次 7 拆出：DrawerActions / DrawerBottomActions / DrawerEntry / DrawerAction / DrawerPanelSwitcher
// 自 ChatDrawer.kt 拆出（同包，private→internal）

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.Tooltip
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.AppSkinPanelSurface
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory

@Composable
internal fun DrawerBottomActions(navController: Navigator) {
    Row(
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        DrawerAction(
            icon = {
                Icon(HugeIcons.LookTop, stringResource(R.string.assistant_page_title))
            },
            label = { Text(stringResource(R.string.assistant_page_title)) },
            onClick = { navController.navigate(Screen.Assistant) },
        )
        DrawerAction(
            icon = {
                Icon(HugeIcons.InLove, stringResource(R.string.favorite_page_title))
            },
            label = { Text(stringResource(R.string.favorite_page_title)) },
            onClick = { navController.navigate(Screen.Favorite) },
        )
        DrawerAction(
            icon = { Icon(HugeIcons.ChartColumn, stringResource(R.string.chat_drawer_statistics)) },
            label = { Text(stringResource(R.string.chat_drawer_statistics)) },
            onClick = { navController.navigate(Screen.Stats) },
        )
        Spacer(Modifier.weight(1f))
        DrawerAction(
            icon = { Icon(HugeIcons.Settings03, stringResource(R.string.settings)) },
            label = { Text(stringResource(R.string.settings)) },
            onClick = { navController.navigate(Screen.Setting) },
        )
    }
}

@Composable
internal fun DrawerActions(navController: Navigator) {
    Column {
        // 聊天历史入口，行尾是搜索入口（吸收上游 660571449：搜索不再单独占一行）
        DrawerEntry(
            icon = HugeIcons.TransactionHistory,
            text = stringResource(R.string.chat_page_history),
            onClick = { navController.navigate(Screen.History) },
            trailingIcon = HugeIcons.Search01,
            trailingDescription = stringResource(R.string.chat_page_search_chats),
            onTrailingClick = { navController.navigate(Screen.MessageSearch) },
        )

        // 媒体创作与翻译并列，翻译位于右侧。
        Row(modifier = Modifier.fillMaxWidth()) {
            DrawerEntry(
                icon = HugeIcons.Image02,
                text = stringResource(R.string.media_creation_title),
                onClick = { navController.navigate(Screen.MediaCreationSessions) },
                modifier = Modifier.weight(1f),
            )
            DrawerEntry(
                icon = HugeIcons.LanguageCircle,
                text = stringResource(R.string.chat_page_menu_ai_translator),
                onClick = { navController.navigate(Screen.Translator) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun DrawerEntry(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    trailingDescription: String? = null,
    onTrailingClick: () -> Unit = {},
) {
    val panel = LocalAppSkin.current.skin.drawer.item
    val chrome = LocalComponentStyle.current.chrome
    val usesSkinOverride = panel.background != null || panel.borderWidthDp != null
    val effectivePanel = if (!usesSkinOverride && (chrome == ChromeStyle.ENGINEERING || chrome == ChromeStyle.MINIMAL)) {
        panel.copy(borderWidthDp = if (chrome == ChromeStyle.ENGINEERING) 1f else 0.5f)
    } else {
        panel
    }
    val defaultShape: Shape = when (chrome) {
        ChromeStyle.HYPER_OS -> SmoothCornerShape(14.dp)
        ChromeStyle.IOS -> SmoothCornerShape(12.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(8f)
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> MaterialTheme.shapes.medium
    }
    val defaultColor = when (chrome) {
        ChromeStyle.ENGINEERING, ChromeStyle.MINIMAL -> MaterialTheme.colorScheme.surface
        ChromeStyle.IOS -> MaterialTheme.colorScheme.surfaceBright
        ChromeStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    AppSkinPanelSurface(panel = effectivePanel,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = (panel.paddingHorizontalDp ?: 8f).dp, vertical = (panel.paddingVerticalDp ?: 10f).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((panel.gapDp ?: 12f).dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = LocalContentColor.current,
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailingIcon != null) {
                // 不用 IconButton：它的 48dp 最小尺寸会把这一行撑得比其他行高；
                // 但仍需 44dp 热区（设计稿 §5.2 C2），否则易误点整行进「历史记录」
                Box(
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTrailingClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = trailingDescription,
                        modifier = Modifier.size(18.dp),
                        tint = if (panel.background != null || panel.contentColorHex != null) LocalContentColor.current.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (chrome == ChromeStyle.IOS) {
                Icon(
                    imageVector = Lucide.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
        }
    }
}

@Composable
internal fun DrawerAction(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val chrome = LocalComponentStyle.current.chrome
    val shape: Shape = when (chrome) {
        ChromeStyle.HYPER_OS -> SmoothCornerShape(14.dp)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
        ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.IOS -> CircleShape
    }
    val containerColor = when (chrome) {
        ChromeStyle.EXPRESSIVE -> MaterialTheme.colorScheme.primaryContainer
        ChromeStyle.CLASSIC -> MaterialTheme.colorScheme.secondaryContainer
        ChromeStyle.HYPER_OS, ChromeStyle.IOS -> MaterialTheme.colorScheme.surfaceContainerHigh
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when (chrome) {
        ChromeStyle.CLASSIC -> MaterialTheme.colorScheme.onSecondaryContainer
        ChromeStyle.IOS -> MaterialTheme.colorScheme.primary
        ChromeStyle.EXPRESSIVE, ChromeStyle.HYPER_OS, ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING ->
            MaterialTheme.colorScheme.onSurface
    }
    val border = when (chrome) {
        ChromeStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> null
    }
    Surface(
        onClick = onClick,
        modifier = modifier.minimumInteractiveComponentSize(),
        color = containerColor,
        shape = shape,
        border = border,
        contentColor = contentColor,
    ) {
        Tooltip(
            tooltip = {
                label()
            }
        ) {
            Box(
                modifier = Modifier
                    .padding(10.dp)
                    .size(20.dp),
            ) {
                icon()
            }
        }
    }
}

@Composable
internal fun DrawerPanelSwitcher(
    selected: DrawerPanel,
    hasFiles: Boolean,
    onSwitch: (DrawerPanel) -> Unit,
) {
    val panels = if (hasFiles) DrawerPanel.entries else listOf(DrawerPanel.CHATS, DrawerPanel.GROUPS)
    SegmentedPill(
        options = panels,
        selectedOption = selected,
        onOptionSelected = onSwitch,
        optionToString = { panel ->
            stringResource(
                when (panel) {
                    DrawerPanel.CHATS -> R.string.chat_drawer_panel_chats
                    DrawerPanel.GROUPS -> R.string.chat_drawer_panel_groups
                    DrawerPanel.FILES -> R.string.chat_drawer_panel_files
                }
            )
        },
        optionModifier = { panel ->
            Modifier.testTag("drawer_tab_${panel.name.lowercase()}")
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

internal enum class DrawerPanel { CHATS, GROUPS, FILES }
