package app.androidrik.rikkahub.data.datastore

import app.androidrik.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderCategoryTest {
    @Test
    fun `every built-in provider has a category`() {
        val missing = DEFAULT_PROVIDERS
            .filter { it.category == ProviderCategory.CUSTOM }
            .map { it.name }

        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `user added provider is custom even when named like a built-in one`() {
        assertEquals(ProviderCategory.CUSTOM, ProviderSetting.OpenAI(name = "OpenAI").category)
    }
}
