package app.androidrik.rikkahub.ui.pages.setting.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Search01

/**
 * 设置页里的搜索入口：一个占位式搜索框（点击进搜索页，不在本页做输入）。
 *
 * 放在页面正文第一行（大标题之下、第一组设置之上），而不是塞进顶栏：
 * 顶栏图标和返回键挤在一起，用户扫视时容易当成「返回」的一部分而忽略；
 * 正文里一个整行搜索框的可见性与「这是一个输入框」的暗示都强得多。
 *
 * 外观跟随 [LocalComponentStyle.current.chrome] 在各设计语言下切换形态。
 */
@Composable
fun SettingSearchBar(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chrome = LocalComponentStyle.current.chrome
    val shape: Shape = when (chrome) {
        ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC -> CircleShape
        ChromeStyle.HYPER_OS -> SmoothCornerShape(16.dp)
        ChromeStyle.IOS -> SmoothCornerShape(12.dp)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
    }
    val containerColor = when (chrome) {
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
        ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.HYPER_OS, ChromeStyle.IOS ->
            MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val border = when (chrome) {
        ChromeStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> null
    }
    val minHeight = when (chrome) {
        ChromeStyle.EXPRESSIVE -> 52.dp
        ChromeStyle.CLASSIC -> 48.dp
        ChromeStyle.HYPER_OS -> 46.dp
        ChromeStyle.MINIMAL -> 44.dp
        ChromeStyle.ENGINEERING -> 42.dp
        ChromeStyle.IOS -> 40.dp
    }
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight),
        shape = shape,
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.Search01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.setting_global_search_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
