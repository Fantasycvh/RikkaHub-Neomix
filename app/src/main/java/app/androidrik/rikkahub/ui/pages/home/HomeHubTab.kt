package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.utils.plus
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.TransactionHistory

private data class HubShortcut(
    val key: String,
    val icon: ImageVector,
    val labelRes: Int,
    val destination: Screen,
    val badgeCount: Int = 0,
    val tintRole: Int,
)

/**
 * IM 4 Tab「工作台」轻工作台（第五轮 §3.2）：
 * 顶部轻量今日用量摘要卡 + 双列高频工具磁贴（创作 / 任务 / 翻译 / 历史 / 收藏 / 统计）。
 */
@Composable
internal fun HomeHubTab(
    todayUsage: HomeTodayUsage,
    activeTaskCount: Int,
    taskCenterEnabled: Boolean,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onNavigate: (Screen) -> Unit,
) {
    val shortcuts = remember(taskCenterEnabled, activeTaskCount) {
        buildList {
            add(HubShortcut("media", HugeIcons.Image02, R.string.media_creation_title, Screen.MediaCreationSessions, tintRole = 0))
            if (taskCenterEnabled) {
                add(HubShortcut("tasks", HugeIcons.CheckList, R.string.task_center_title, Screen.TaskCenter, badgeCount = activeTaskCount, tintRole = 2))
            }
            add(HubShortcut("translator", HugeIcons.LanguageCircle, R.string.chat_page_menu_ai_translator, Screen.Translator, tintRole = 1))
            add(HubShortcut("history", HugeIcons.TransactionHistory, R.string.chat_page_history, Screen.History, tintRole = 0))
            add(HubShortcut("favorite", HugeIcons.InLove, R.string.favorite_page_title, Screen.Favorite, tintRole = 2))
            add(HubShortcut("stats", HugeIcons.ChartColumn, R.string.chat_drawer_statistics, Screen.Stats, tintRole = 1))
        }
    }
    val rows = remember(shortcuts) { shortcuts.chunked(2) }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_hub_tab"),
        contentPadding = contentPadding + appSkinPagePadding(extraBottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
    ) {
        item(key = "today_usage") {
            TodayUsageCard(
                usage = todayUsage,
                onClick = { onNavigate(Screen.Stats) },
            )
        }

        item(key = "shortcuts_header") {
            Text(
                text = stringResource(R.string.home_hub_shortcuts_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        items(rows.size, key = { index -> "row_${rows[index].joinToString("_") { it.key }}" }) { index ->
            val pair = rows[index]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { shortcut ->
                    HubShortcutTile(
                        shortcut = shortcut,
                        onClick = { onNavigate(shortcut.destination) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TodayUsageCard(
    usage: HomeTodayUsage,
    onClick: () -> Unit,
) {
    val chrome = LocalComponentStyle.current.chrome
    val cardShape = when (chrome) {
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(20.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(12f)
        else -> MaterialTheme.shapes.large
    }
    val border = when (chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.MINIMAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    Surface(
        onClick = onClick,
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_hub_today_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_hub_today_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Lucide.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                UsageMetricBlock(
                    label = stringResource(R.string.home_hub_today_requests),
                    value = if (usage.loaded) usage.requests.toString() else "—",
                    modifier = Modifier.weight(1f),
                )
                UsageMetricBlock(
                    label = stringResource(R.string.home_hub_today_tokens),
                    value = if (usage.loaded) formatContextLength(usage.totalTokens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) else "—",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun UsageMetricBlock(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HubShortcutTile(
    shortcut: HubShortcut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chrome = LocalComponentStyle.current.chrome
    val tileShape = when (chrome) {
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> SmoothCornerShape(18.dp)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(12f)
        else -> MaterialTheme.shapes.large
    }
    val border = when (chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.MINIMAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val (container: Color, content: Color) = when (shortcut.tintRole) {
        1 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        2 -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        onClick = onClick,
        shape = tileShape,
        color = MaterialTheme.colorScheme.surfaceBright,
        border = border,
        modifier = modifier
            .height(92.dp)
            .testTag("home_hub_tile_${shortcut.key}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(container, if (chrome == ChromeStyle.ENGINEERING) appSkinRoundedShape(6f) else CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = shortcut.icon,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (shortcut.badgeCount > 0) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ) {
                        Text(
                            text = stringResource(R.string.home_hub_active_badge, shortcut.badgeCount),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = stringResource(shortcut.labelRes),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
