package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.MenuStyle
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01

@Composable
fun <T> Select(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionToString: @Composable (T) -> String = { it.toString() },
    optionLeading: @Composable ((T) -> Unit)? = null,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    val componentStyle = LocalComponentStyle.current
    val chromeStyle = componentStyle.chrome
    val menuStyle = componentStyle.menu

    val triggerShape = when (chromeStyle) {
        ChromeStyle.IOS -> SmoothCornerShape(10.dp)
        ChromeStyle.HYPER_OS -> SmoothCornerShape(14.dp)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(8f)
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> appSkinButtonShape()
    }
    val triggerColor = when (chromeStyle) {
        ChromeStyle.IOS, ChromeStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> MaterialTheme.colorScheme.surface
    }
    val triggerElevation = when (chromeStyle) {
        ChromeStyle.EXPRESSIVE -> 4.dp
        ChromeStyle.CLASSIC -> 2.dp
        ChromeStyle.IOS, ChromeStyle.HYPER_OS, ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> 0.dp
    }
    val triggerBorder = when (chromeStyle) {
        ChromeStyle.IOS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        ChromeStyle.HYPER_OS, ChromeStyle.EXPRESSIVE -> null
        ChromeStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ChromeStyle.CLASSIC -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }

    val menuShape = when (menuStyle) {
        MenuStyle.EXPRESSIVE -> appSkinRoundedShape(16f)
        MenuStyle.HYPER_OS -> SmoothCornerShape(20.dp)
        MenuStyle.IOS -> SmoothCornerShape(14.dp)
        MenuStyle.CLASSIC, MenuStyle.MINIMAL -> appSkinRoundedShape(8f)
    }
    val menuContainerColor = when (menuStyle) {
        MenuStyle.EXPRESSIVE, MenuStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        MenuStyle.CLASSIC -> MaterialTheme.colorScheme.surfaceContainer
        MenuStyle.IOS -> MaterialTheme.colorScheme.surfaceContainerLow
        MenuStyle.MINIMAL -> MaterialTheme.colorScheme.surface
    }
    val menuTonalElevation = when (menuStyle) {
        MenuStyle.EXPRESSIVE -> 3.dp
        MenuStyle.HYPER_OS, MenuStyle.CLASSIC -> 2.dp
        MenuStyle.IOS -> 1.dp
        MenuStyle.MINIMAL -> 0.dp
    }
    val menuShadowElevation = when (menuStyle) {
        MenuStyle.HYPER_OS -> 10.dp
        MenuStyle.IOS -> 8.dp
        MenuStyle.EXPRESSIVE -> 6.dp
        MenuStyle.CLASSIC -> 3.dp
        MenuStyle.MINIMAL -> 1.dp
    }
    val menuBorder = when (menuStyle) {
        MenuStyle.EXPRESSIVE -> null
        MenuStyle.HYPER_OS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        MenuStyle.IOS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        MenuStyle.CLASSIC -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        MenuStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    ExposedDropdownMenuBox(
        modifier = modifier,
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        Surface(
            color = triggerColor,
            tonalElevation = triggerElevation,
            shape = triggerShape,
            border = triggerBorder,
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(triggerShape)
                    .clickable { expanded = true }
                    .padding(vertical = 8.dp, horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leading()
                Text(
                    text = optionToString(selectedOption),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                trailing()
                Icon(
                    imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                    contentDescription = "expand"
                )
            }
        }
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
            },
            shape = menuShape,
            containerColor = menuContainerColor,
            tonalElevation = menuTonalElevation,
            shadowElevation = menuShadowElevation,
            border = menuBorder,
        ) {
            options.fastForEach { option ->
                DropdownMenuItem(
                    onClick = {
                        onOptionSelected(option)
                        expanded = false
                    },
                    text = {
                        Text(text = optionToString(option), maxLines = 1)
                    },
                    leadingIcon = optionLeading?.let {
                        { it(option) }
                    }
                )
            }
        }
    }
}

/**
 * 文本框 + 预设选项下拉菜单
 *
 * 刻意不使用 ExposedDropdownMenuBox: 它的 ExposedDropdownMenuPositionProvider 在
 * "菜单高度 > 可见窗口高度 - 96dp" 时会 coerceIn(min > max) 直接抛异常 (issue #1549),
 * 小屏设备上点击底部的可编辑输入框会同时弹出输入法, 极易触发。
 * ExpressivePopup 独立定位，保留输入框锚宽与 240dp 的可滚动视口。
 */
@Composable
fun <T> SelectTextField(
    value: String,
    options: List<T>,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit = {},
    readOnly: Boolean = false,
    placeholder: @Composable (() -> Unit)? = null,
    optionToString: @Composable (T) -> String = { it.toString() },
) {
    var expanded by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(modifier = modifier) {
        AppOutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            readOnly = readOnly,
            placeholder = placeholder,
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { anchorWidth = it.size.width },
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = "expand"
                    )
                }
            }
        )

        // 只读时整个输入框都可点击展开, 且不会抢焦点弹出输入法
        if (readOnly) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { expanded = !expanded }
            )
        }

        ExpressivePopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(with(density) { anchorWidth.toDp() })
                .heightIn(max = 240.dp)
        ) {
            options.fastForEach { option ->
                DropdownMenuItem(
                    text = { Text(text = optionToString(option), maxLines = 1) },
                    onClick = {
                        expanded = false
                        onOptionSelected(option)
                    }
                )
            }
        }
    }
}
