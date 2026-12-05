package app.androidrik.ai.provider

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * 单模型费率配置（每百万 Token 价格，用于展示层费用估算）。
 *
 * 遵循「只存用量、展示层估算」口径：费率调整不影响历史流水表。
 */
@Serializable
data class ModelPricing(
    /** 输入 Token 单价（每百万 Token） */
    val inputPerMillion: Double = 0.0,
    /** 输出 Token 单价（每百万 Token） */
    val outputPerMillion: Double = 0.0,
    /** 缓存命中输入 Token 单价（每百万 Token）；null 表示按 [inputPerMillion] 计 */
    val cachedInputPerMillion: Double? = null,
    /** 币种代码（"USD" / "CNY" / "EUR" 等） */
    val currency: String = "USD",
) {
    val isConfigured: Boolean
        get() = inputPerMillion > 0.0 || outputPerMillion > 0.0 || (cachedInputPerMillion ?: 0.0) > 0.0
}

/**
 * 常见主流模型的内置参考刊例价（每百万 Token），仅在用户未自定义 [Model.pricing] 时作兜底估算。
 */
object DefaultModelPricing {
    private data class Rule(val pattern: Regex, val pricing: ModelPricing)

    private val rules = listOf(
        // DeepSeek（CNY）
        Rule(Regex("""deepseek-reasoner""", RegexOption.IGNORE_CASE), ModelPricing(4.0, 16.0, 1.0, "CNY")),
        Rule(Regex("""deepseek-(chat|v3|v4|flash)""", RegexOption.IGNORE_CASE), ModelPricing(2.0, 8.0, 0.5, "CNY")),
        // OpenAI（USD）
        Rule(Regex("""gpt-4o-mini""", RegexOption.IGNORE_CASE), ModelPricing(0.15, 0.60, 0.075, "USD")),
        Rule(Regex("""gpt-4o""", RegexOption.IGNORE_CASE), ModelPricing(2.50, 10.0, 1.25, "USD")),
        Rule(Regex("""gpt-4\.1-nano""", RegexOption.IGNORE_CASE), ModelPricing(0.10, 0.40, 0.025, "USD")),
        Rule(Regex("""gpt-4\.1-mini""", RegexOption.IGNORE_CASE), ModelPricing(0.40, 1.60, 0.10, "USD")),
        Rule(Regex("""gpt-4\.1""", RegexOption.IGNORE_CASE), ModelPricing(2.0, 8.0, 0.50, "USD")),
        Rule(Regex("""gpt-5-mini""", RegexOption.IGNORE_CASE), ModelPricing(0.25, 2.0, 0.025, "USD")),
        Rule(Regex("""gpt-5""", RegexOption.IGNORE_CASE), ModelPricing(1.25, 10.0, 0.125, "USD")),
        Rule(Regex("""o4-mini|o3-mini""", RegexOption.IGNORE_CASE), ModelPricing(1.10, 4.40, 0.275, "USD")),
        Rule(Regex("""\bo3\b|o3-""", RegexOption.IGNORE_CASE), ModelPricing(2.0, 8.0, 0.50, "USD")),
        // Anthropic Claude（USD）
        Rule(Regex("""claude-.*opus""", RegexOption.IGNORE_CASE), ModelPricing(15.0, 75.0, 1.50, "USD")),
        Rule(Regex("""claude-.*haiku""", RegexOption.IGNORE_CASE), ModelPricing(0.80, 4.0, 0.08, "USD")),
        Rule(Regex("""claude-.*sonnet""", RegexOption.IGNORE_CASE), ModelPricing(3.0, 15.0, 0.30, "USD")),
        // Google Gemini（USD）
        Rule(Regex("""gemini-.*flash-lite""", RegexOption.IGNORE_CASE), ModelPricing(0.10, 0.40, 0.025, "USD")),
        Rule(Regex("""gemini-.*flash""", RegexOption.IGNORE_CASE), ModelPricing(0.30, 2.50, 0.075, "USD")),
        Rule(Regex("""gemini-.*pro""", RegexOption.IGNORE_CASE), ModelPricing(1.25, 10.0, 0.3125, "USD")),
    )

    fun match(modelIdOrName: String?): ModelPricing? {
        val text = modelIdOrName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return rules.firstOrNull { it.pattern.containsMatchIn(text) }?.pricing
    }
}

/** 优先使用用户自定义的 [Model.pricing]，未配置时按模型 ID/名称回退到内置参考价。 */
fun resolveEffectivePricing(model: Model?, modelNameFallback: String? = null): ModelPricing? {
    model?.pricing?.takeIf { it.isConfigured }?.let { return it }
    return DefaultModelPricing.match(model?.modelId)
        ?: DefaultModelPricing.match(model?.displayName)
        ?: DefaultModelPricing.match(modelNameFallback)
}

/**
 * 估算 Token 费用：cachedTokens 属于 promptTokens 的子集，拆出未命中部分按输入价计、命中部分按缓存价计。
 */
fun estimateTokenCost(
    promptTokens: Long,
    completionTokens: Long,
    cachedTokens: Long = 0L,
    pricing: ModelPricing,
): Double {
    val safePrompt = promptTokens.coerceAtLeast(0L)
    val safeCompletion = completionTokens.coerceAtLeast(0L)
    val safeCached = cachedTokens.coerceIn(0L, safePrompt)
    val nonCachedPrompt = safePrompt - safeCached
    val inputRate = pricing.inputPerMillion.coerceAtLeast(0.0)
    val cachedRate = (pricing.cachedInputPerMillion ?: inputRate).coerceAtLeast(0.0)
    val outputRate = pricing.outputPerMillion.coerceAtLeast(0.0)
    return (nonCachedPrompt * inputRate + safeCached * cachedRate + safeCompletion * outputRate) / 1_000_000.0
}

fun currencySymbol(currency: String): String = when (currency.trim().uppercase(Locale.ROOT)) {
    "CNY", "RMB" -> "¥"
    "EUR" -> "€"
    "GBP" -> "£"
    "JPY" -> "¥"
    else -> "$"
}

/** 格式化单币种估算金额：小于 0.1 时保留 4 位小数，避免小额请求被四舍五入为 0.00。 */
fun formatCost(amount: Double, currency: String = "USD"): String {
    val safe = amount.coerceAtLeast(0.0)
    val symbol = currencySymbol(currency)
    return if (safe > 0.0 && safe < 0.1) {
        "$symbol${"%.4f".format(Locale.ROOT, safe)}"
    } else {
        "$symbol${"%.2f".format(Locale.ROOT, safe)}"
    }
}

/** 将多币种合计格式化为可读串（如 "$1.25 + ¥3.40"）。 */
fun formatCostMap(costsByCurrency: Map<String, Double>): String =
    costsByCurrency.entries
        .filter { it.value > 0.0 }
        .sortedBy { it.key }
        .joinToString(" + ") { (currency, amount) -> formatCost(amount, currency) }
