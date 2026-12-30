package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.ui.Modifier

/**
 * SPEC IA-RoundA §1.2 / §5.2：设置页折叠统一入口（hint 非空必填，杜绝退化成“共 N 项”）。
 *
 * 只用同级并列折叠（不嵌套），页面以 `rememberSaveable` 持有 `activeFold: String?` 做单开手风琴，
 * 映射到现有 `advancedGroup` 无需改动 CardGroup 的单 `hiding` 扫描模型。
 * 注意：`CardGroupScope` 是非 Composable DSL，[headModifier] 默认保持纯 Modifier；
 * 需要把折叠头注册为锚点时由调用方在 Composable 作用域传入 `headModifier = Modifier.settingAnchor(...)`。
 */
fun CardGroupScope.settingAdvancedGroup(
    title: String,
    hint: String,
    foldId: String,
    expanded: Boolean,
    onToggle: (Boolean) -> Unit,
    highlighted: Boolean = false,
    headModifier: Modifier = Modifier,
    content: CardGroupScope.() -> Unit,
) {
    require(hint.isNotBlank()) { "settingAdvancedGroup hint must be non-blank (foldId=$foldId)" }
    require(foldId.isNotBlank()) { "settingAdvancedGroup foldId must be non-blank" }
    advancedGroup(
        title = title,
        hint = hint,
        expanded = expanded,
        onToggle = onToggle,
        highlighted = highlighted,
        headModifier = headModifier,
        content = content,
    )
}
