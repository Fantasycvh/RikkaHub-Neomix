package app.androidrik.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPricingAndBalanceAlertTest {

    @Test
    fun `estimateTokenCost accounts for input, cached input discount, and output tokens`() {
        val pricing = ModelPricing(
            inputPerMillion = 3.0,
            outputPerMillion = 15.0,
            cachedInputPerMillion = 0.30,
            currency = "USD",
        )
        // 1M prompt of which 600k cached -> 400k * $3/M ($1.20) + 600k * $0.30/M ($0.18) + 200k * $15/M ($3.00) = $4.38
        val cost = estimateTokenCost(
            promptTokens = 1_000_000L,
            completionTokens = 200_000L,
            cachedTokens = 600_000L,
            pricing = pricing,
        )
        assertEquals(4.38, cost, 1e-6)
    }

    @Test
    fun `estimateTokenCost clamps oversized cached tokens and falls back to input rate when cached rate is null`() {
        val pricing = ModelPricing(inputPerMillion = 2.0, outputPerMillion = 8.0, cachedInputPerMillion = null)
        val cost = estimateTokenCost(
            promptTokens = 500_000L,
            completionTokens = 250_000L,
            cachedTokens = 900_000L, // exceeds promptTokens -> clamped to 500k
            pricing = pricing,
        )
        // 500k * $2/M ($1.00) + 250k * $8/M ($2.00) = $3.00
        assertEquals(3.0, cost, 1e-6)
    }

    @Test
    fun `resolveEffectivePricing prefers custom model pricing and falls back to built-in rates`() {
        val builtIn = resolveEffectivePricing(Model(modelId = "claude-sonnet-4-5"))
        assertNotNull(builtIn)
        assertEquals("USD", builtIn!!.currency)
        assertEquals(3.0, builtIn.inputPerMillion, 1e-6)

        val custom = ModelPricing(inputPerMillion = 1.5, outputPerMillion = 6.0, currency = "CNY")
        val resolvedCustom = resolveEffectivePricing(Model(modelId = "claude-sonnet-4-5", pricing = custom))
        assertEquals(custom, resolvedCustom)

        val ds = resolveEffectivePricing(model = null, modelNameFallback = "deepseek-chat")
        assertNotNull(ds)
        assertEquals("CNY", ds!!.currency)

        assertNull(resolveEffectivePricing(Model(modelId = "my-custom-local-llama")))
    }

    @Test
    fun `formatCost and formatCostMap render small and multi-currency values cleanly`() {
        assertEquals("$0.0042", formatCost(0.0042, "USD"))
        assertEquals("¥12.35", formatCost(12.346, "CNY"))
        assertEquals(
            "¥3.50 + $1.25",
            formatCostMap(mapOf("USD" to 1.25, "CNY" to 3.5, "EUR" to 0.0)),
        )
    }

    @Test
    fun `parseQuotaBalanceNumber and isBalanceBelowThreshold handle currency prefixes and edge cases`() {
        assertEquals(12.5, parseQuotaBalanceNumber("$12.50")!!, 1e-6)
        assertEquals(0.8, parseQuotaBalanceNumber("¥0.80")!!, 1e-6)
        assertEquals(1234.56, parseQuotaBalanceNumber("1,234.56 USD")!!, 1e-6)
        assertEquals(-2.0, parseQuotaBalanceNumber("-2.00")!!, 1e-6)
        assertNull(parseQuotaBalanceNumber("N/A"))

        assertTrue(isBalanceBelowThreshold(ProviderQuota.Balance("$4.99"), threshold = 5.0))
        assertTrue(isBalanceBelowThreshold(ProviderQuota.Balance("5.00"), threshold = 5.0))
        assertFalse(isBalanceBelowThreshold(ProviderQuota.Balance("$5.01"), threshold = 5.0))
        assertFalse(isBalanceBelowThreshold(ProviderQuota.Balance("$1.00"), threshold = null))
        assertFalse(
            isBalanceBelowThreshold(
                ProviderQuota.UsageLimits(windows = emptyList(), limitReached = true),
                threshold = 10.0,
            ),
        )
    }
}
