package app.androidrik.rikkahub.ui.pages.setting.search

/**
 * SPEC IA-RoundA §5.4：纯函数折叠 hint 摘要构建器（不调用 stringResource、不依赖 Context）。
 * 过滤空 token，最多展示 [maxVisible] 项，超出补 `+k`；结果恒非空（空输入回退 [fallback]）。
 */
fun buildFoldHint(
    tokens: List<String>,
    maxVisible: Int = 3,
    separator: String = " · ",
    fallback: String = "…",
): String {
    val clean = tokens.map { it.trim() }.filter { it.isNotEmpty() }
    if (clean.isEmpty()) return fallback
    val limit = maxVisible.coerceAtLeast(1)
    val visible = clean.take(limit)
    val overflow = (clean.size - visible.size).coerceAtLeast(0)
    val base = visible.joinToString(separator)
    return if (overflow > 0) "$base +$overflow" else base
}
