package app.androidrik.rikkahub.data.ai.regex

/**
 * 判定 [script] 在 [ctx] 下是否应该执行。
 *
 * 规则：
 * - `placement` 为空永不命中；`SLASH_COMMAND` 在本仓作为 inert 保留，不执行（D4）。
 * - `WORLD_INFO` 按 D2 放宽：在 `isPrompt && !isMarkdown` 时允许默认脚本与 `promptOnly` 执行。
 * - 其它场景对齐 ST：`markdownOnly && promptOnly` 为 `isMarkdown || isPrompt`。
 * - `depth` 为 null 时跳过 `minDepth/maxDepth` 检查；非 null 时校验窗口边界。
 */
fun shouldRunScript(script: TavernRegexScript, ctx: RegexRunContext): Boolean {
    if (!script.enabled) return false
    if (script.findRegex.isEmpty()) return false
    if (ctx.placement == RegexPlacement.SLASH_COMMAND) return false
    if (ctx.placement !in script.placement) return false
    if (ctx.isEdit && !script.runOnEdit) return false

    val destinationOk = when {
        ctx.placement == RegexPlacement.WORLD_INFO && ctx.isPrompt && !ctx.isMarkdown ->
            !script.markdownOnly || script.promptOnly
        script.markdownOnly && script.promptOnly -> ctx.isMarkdown || ctx.isPrompt
        script.markdownOnly -> ctx.isMarkdown
        script.promptOnly -> ctx.isPrompt
        else -> !ctx.isMarkdown && !ctx.isPrompt
    }
    if (!destinationOk) return false

    val depth = ctx.depth
    if (depth != null) {
        if (script.minDepth != null && script.minDepth >= -1 && depth < script.minDepth) return false
        if (script.maxDepth != null && script.maxDepth >= 0 && depth > script.maxDepth) return false
    }
    return true
}

/**
 * 对 [input] 执行单条正则脚本；任何编译或运行时异常均隔离为「该条不生效、返回原串」。
 */
fun runScript(
    input: String,
    script: TavernRegexScript,
    ctx: RegexRunContext,
): String {
    if (!shouldRunScript(script, ctx)) return input
    return runCatching {
        val compileResult = compileTavernRegexWithMacros(
            rawPattern = script.findRegex,
            substituteRegex = script.substituteRegex,
            defaultReplaceAll = script.replaceAll,
            macroResolver = ctx.macroResolver,
        )
        val compiled = (compileResult as? RegexCompileResult.Success)?.compiled ?: return@runCatching input
        if (compiled.regex.pattern.isEmpty()) return@runCatching input
        // Delegate legacy replacement parsing to the same engine used before the ST migration.
        // In particular, $10 is group 1 + literal 0 when the pattern has fewer than ten groups.
        if (script.legacyJavaReplacement) {
            return@runCatching if (compiled.replaceAll) {
                compiled.regex.replace(input, script.replaceString)
            } else {
                compiled.regex.replaceFirst(input, script.replaceString)
            }
        }
        if (compiled.replaceAll) {
            compiled.regex.replace(input) { match ->
                expandTavernReplacement(
                    match = match,
                    replaceTemplate = script.replaceString,
                    trimStrings = script.trimStrings,
                    macroResolver = ctx.macroResolver,
                )
            }
        } else {
            val firstMatch = compiled.regex.find(input) ?: return@runCatching input
            val replacement = expandTavernReplacement(
                match = firstMatch,
                replaceTemplate = script.replaceString,
                trimStrings = script.trimStrings,
                macroResolver = ctx.macroResolver,
            )
            input.replaceRange(firstMatch.range, replacement)
        }
    }.getOrDefault(input)
}

/**
 * 按列表顺序依次对 [input] 执行多条正则脚本；单条失败不影响后续脚本。
 */
fun runScripts(
    input: String,
    scripts: List<TavernRegexScript>,
    ctx: RegexRunContext,
): String {
    if (scripts.isEmpty()) return input
    return scripts.fold(input) { acc, script ->
        runScript(acc, script, ctx)
    }
}
