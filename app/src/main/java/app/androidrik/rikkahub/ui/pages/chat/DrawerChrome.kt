package app.androidrik.rikkahub.ui.pages.chat

// 批次 7 拆出：DrawerActions / DrawerBottomActions / DrawerEntry / DrawerAction / DrawerPanelSwitcher
// 自 ChatDrawer.kt 拆出（同包，private→internal）

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ProactiveCenterBell
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.resolveDisplayUserNickname
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.AppSkinPanelSurface
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUpDown
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory

@Composable
internal fun DrawerUserProfileBar(
    nickname: String,
    avatar: Avatar,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayName = resolveDisplayUserNickname(nickname, stringResource(R.string.user_default_name))
    val chrome = LocalComponentStyle.current.chrome
    val rowShape: Shape = when (chrome) {
        ChromeStyle.HYPER_OS, ChromeStyle.IOS -> SmoothCornerShape(12.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(8f)
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> MaterialTheme.shapes.medium
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(rowShape)
            .clickable(onClick = onClick)
            .testTag("drawer_user_profile_bar")
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UIAvatar(
            name = displayName,
            value = avatar,
            onClick = onClick,
            modifier = Modifier.size(30.dp),
        )
        Text(
            text = displayName,
            style = MaterialTheme.typography.titleSmall,
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = HugeIcons.PencilEdit01,
            contentDescription = stringResource(R.string.user_profile_edit_title),
            modifier = Modifier.size(16.dp),
            tint = LocalContentColor.current.copy(alpha = 0.65f),
        )
    }
}

@Composable
internal fun DrawerAssistantCard(
    assistant: Assistant,
    modelSubtitle: String,
    onOpenDetail: () -> Unit,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultName = stringResource(R.string.assistant_page_default_assistant)
    val displayName = assistant.name.ifBlank { defaultName }
    val subtitle = modelSubtitle.ifBlank { stringResource(R.string.chat_drawer_model_unset) }
    val (panel, defaultShape, defaultColor) = drawerItemSurfaceStyle()

    AppSkinPanelSurface(
        panel = panel,
        onClick = onOpenDetail,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .testTag("drawer_assistant_card"),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UIAvatar(
                name = displayName,
                value = assistant.avatar,
                modifier = Modifier.size(42.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalContentColor.current,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!assistant.enabled) {
                        Text(
                            text = stringResource(R.string.assistant_disabled_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalContentColor.current.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .testTag("drawer_assistant_switch")
                    .clickable(onClick = onOpenSwitcher),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HugeIcons.ArrowUpDown,
                    contentDescription = stringResource(R.string.chat_drawer_switch_assistant),
                    modifier = Modifier.size(18.dp),
                    tint = LocalContentColor.current.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
internal fun DrawerBottomActions(navController: Navigator) {
    val (panel, defaultShape, defaultColor) = drawerItemSurfaceStyle()
    AppSkinPanelSurface(
        panel = panel,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DrawerActionBarSlot(
                icon = HugeIcons.Image02,
                label = stringResource(R.string.chat_drawer_action_media),
                description = stringResource(R.string.media_creation_title),
                onClick = { navController.navigate(Screen.MediaCreationSessions) },
                modifier = Modifier.weight(1f),
            )
            DrawerActionBarSlot(
                icon = HugeIcons.InLove,
                label = stringResource(R.string.favorite_page_title),
                description = stringResource(R.string.favorite_page_title),
                onClick = { navController.navigate(Screen.Favorite) },
                modifier = Modifier.weight(1f),
            )
            DrawerActionBarSlot(
                icon = HugeIcons.ChartColumn,
                label = stringResource(R.string.chat_drawer_action_stats),
                description = stringResource(R.string.chat_drawer_statistics),
                onClick = { navController.navigate(Screen.Stats) },
                modifier = Modifier.weight(1f),
            )
            DrawerActionBarSlot(
                icon = HugeIcons.Settings03,
                label = stringResource(R.string.settings),
                description = stringResource(R.string.settings),
                onClick = { navController.navigate(Screen.Setting) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DrawerActionBarSlot(
    icon: ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chrome = LocalComponentStyle.current.chrome
    val slotShape = when (chrome) {
        ChromeStyle.HYPER_OS -> SmoothCornerShape(12.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(8f)
        else -> appSkinRoundedShape(12f)
    }
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(slotShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = LocalContentColor.current,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalContentColor.current.copy(alpha = 0.85f),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DrawerActions(navController: Navigator, unreadRecords: Int = 0) {
    // 聊天历史与 AI 翻译等宽并排，搜索聊天按钮独立放在最右侧，释放垂直空间给会话列表。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawerCompactEntry(
            icon = HugeIcons.TransactionHistory,
            label = stringResource(R.string.chat_page_history),
            description = null,
            onClick = { navController.navigate(Screen.History) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        DrawerCompactEntry(
            icon = HugeIcons.LanguageCircle,
            label = stringResource(R.string.chat_drawer_translator_short),
            description = stringResource(R.string.chat_page_menu_ai_translator),
            onClick = { navController.navigate(Screen.Translator) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        ProactiveCenterBell(navController, unreadRecords)
        DrawerIconEntry(
            icon = HugeIcons.Search01,
            description = stringResource(R.string.chat_page_search_chats),
            onClick = { navController.navigate(Screen.MessageSearch) },
            modifier = Modifier.fillMaxHeight(),
        )
    }
}

@Composable
private fun DrawerCompactEntry(
    icon: ImageVector,
    label: String,
    description: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (panel, defaultShape, defaultColor) = drawerItemSurfaceStyle()
    AppSkinPanelSurface(
        panel = panel,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 44.dp)
            .then(
                if (description != null) Modifier.semantics { contentDescription = description }
                else Modifier
            ),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = LocalContentColor.current,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalContentColor.current,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DrawerIconEntry(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (panel, defaultShape, defaultColor) = drawerItemSurfaceStyle()
    AppSkinPanelSurface(
        panel = panel,
        onClick = onClick,
        modifier = modifier
            .widthIn(min = 44.dp)
            .heightIn(min = 44.dp),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                modifier = Modifier.size(18.dp),
                tint = if (panel.background != null || panel.contentColorHex != null) {
                    LocalContentColor.current.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun drawerItemSurfaceStyle(): Triple<app.androidrik.rikkahub.data.model.AppSkinPanel, Shape, androidx.compose.ui.graphics.Color> {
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
    return Triple(effectivePanel, defaultShape, defaultColor)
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
    val chrome = LocalComponentStyle.current.chrome
    val (effectivePanel, defaultShape, defaultColor) = drawerItemSurfaceStyle()
    AppSkinPanelSurface(panel = effectivePanel,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
        defaultShape = defaultShape,
        defaultColor = defaultColor,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = (effectivePanel.paddingHorizontalDp ?: 8f).dp, vertical = (effectivePanel.paddingVerticalDp ?: 10f).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((effectivePanel.gapDp ?: 12f).dp),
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
                        tint = if (effectivePanel.background != null || effectivePanel.contentColorHex != null) LocalContentColor.current.copy(alpha = 0.7f)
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
