package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.ui.isOutputLimitTruncation

/**
 * 自动续写上限：单次生成内最多自动接着写几次（手动「继续生成」不受此限）。
 *
 * 每次续写都要重发整个上下文，「中转持续断流」若不设上限就是无上限重发（烧费）。
 */
const val CONTINUE_LIMIT = 3

/**
 * 撞输出上限且输入上下文占比达到该阈值（80%）时，判定为「被上下文挤占导致的截断」，
 * 触发一次自动压缩历史后重试/续写。
 */
const val TRUNCATION_CONTEXT_SQUEEZE_PERCENT = 80

/**
 * 判断本次长度截断是否由上下文窗口被输入挤占引起，需要先压缩较早历史再重试（单次生成内最多 1 次）。
 *
 * 与 [autoContinueHintFor] 的分工：
 * - 普通撞输出上限（输入占比 < 80%）：受输出配额限制而非上下文挤占，仍按用户设置
 *   `autoContinueOnLengthTruncation` 决定是否直接续写；
 * - 上下文挤占截断（输入占比 ≥ 80% 且 `isOutputLimitTruncation`）：直接续写大概率继续撞窗或再次截断，
 *   应先压缩较早历史腾出窗口，再重试/续写 1 次。
 */
fun shouldCompressAndRetryOnTruncation(
    finishIncomplete: Boolean,
    finishReason: String?,
    usedServerTool: Boolean,
    inputTokens: Int,
    windowTokens: Int,
    alreadyCompressedOnTruncation: Boolean,
    thresholdPercent: Int = TRUNCATION_CONTEXT_SQUEEZE_PERCENT,
): Boolean {
    if (alreadyCompressedOnTruncation) return false
    if (finishIncomplete) return false
    if (usedServerTool) return false
    if (!isOutputLimitTruncation(finishReason)) return false
    if (windowTokens <= 0 || inputTokens <= 0) return false
    val clampedThreshold = thresholdPercent.coerceIn(1, 100)
    return inputTokens.toLong() * 100L >= windowTokens.toLong() * clampedThreshold.toLong()
}

/**
 * 续写决策（纯函数，便于单测固定策略）：
 * 给出「这次输出不完整时，是否自动续写、用哪条提示」，null = 不续写。
 *
 * 策略（成本权衡，见 `docs/research/peer-apps-benchmark.md` §四.7 D）：
 * - **裸断流**（[finishIncomplete]）：网关/中转提前切连接，默认自动续写，可单独关闭。
 * - **撞输出上限**（[isOutputLimitTruncation]）：模型确实写满了配额。续写多半是用户想要的
 *   长文，但也可能只是想写一段就停 ⇒ **默认只提示 + 手动继续**，仅在用户显式开启
 *   `autoContinueOnLengthTruncation` 时才自动（连烧多轮的费用应由用户同意）。
 * - **两类都超上限** ⇒ 不再自动（转由 UI 的手动「继续生成」兜底）。
 *
 * 优先级：裸断流 > 撞上限。两者理论上可能同时成立（网关在模型撞上限后没发终止标记就断流），
 * 此时按裸断流续写是正确的——内容确实被切断了。
 */
fun autoContinueHintFor(
    finishIncomplete: Boolean,
    finishReason: String?,
    autoContinueOnLengthTruncation: Boolean,
    alreadyContinued: Int,
    autoContinueOnIncomplete: Boolean = true,
    maxAutoContinuations: Int = CONTINUE_LIMIT,
): String? {
    if (alreadyContinued >= maxAutoContinuations.coerceIn(0, 20)) return null
    return when {
        finishIncomplete -> if (autoContinueOnIncomplete) CONTINUE_INCOMPLETE_HINT else null
        isOutputLimitTruncation(finishReason) && autoContinueOnLengthTruncation -> CONTINUE_TRUNCATED_HINT
        else -> null
    }
}
