package app.androidrik.rikkahub.data.datastore

import app.androidrik.ai.core.ReasoningOverride
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelPricing
import app.androidrik.ai.provider.ProviderGuardConfig
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.QuotaQuery
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.data.sync.BackupPortability
import app.androidrik.rikkahub.security.AppLockSetting
import app.androidrik.rikkahub.security.createAppLockSetting
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 设置字段守卫测试：防止新增字段漏接持久化、漏默认值或被 copy/备份意外丢失。
 *
 * 覆盖四类高发回归：
 * 1. [Settings] 每个可序列化字段必须在 `SettingsPreferencesCodec.kt` 的写入与读取路径都接线；
 * 2. 核心配置模型的每个可序列化字段必须带默认值，保证旧版空/缺字段 JSON 可向后兼容解码；
 * 3. `ProviderSetting.copyProvider()` 对各子类必须无损保留全部基类与子类字段；
 * 4. 设备本地安全/运行态字段（含 `appLock`）必须由 [BackupPortability] 剥离并在恢复时保留本机值。
 */
class SettingsFieldGuardTest {

    private fun readSource(fileName: String): String {
        val candidates = listOf(
            File("src/main/java/app/androidrik/rikkahub/data/datastore/$fileName"),
            File("app/src/main/java/app/androidrik/rikkahub/data/datastore/$fileName"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("$fileName not found from ${File(".").absolutePath}")
        return file.readText().replace("\r\n", "\n")
    }

    private fun assertAllElementsOptional(name: String, descriptor: SerialDescriptor) {
        val required = (0 until descriptor.elementsCount)
            .filterNot { descriptor.isElementOptional(it) }
            .map { descriptor.getElementName(it) }
        assertTrue(
            "$name has serializable fields without default values (breaks backward compatibility): $required",
            required.isEmpty(),
        )
    }

    @Test
    fun `every serializable Settings field is wired in PreferencesStore write and read paths`() {
        val store = readSource("PreferencesStore.kt")
        val write = store.substringAfter("internal fun writeSettingsToPreferences(").substringBefore("val VERSION =")
        val decode = store.substringAfter("internal fun Flow<Preferences>.decodeSettings()").substringBefore(".map {\n")
        assertTrue(write.contains("encodeSettingsFields(preferences, settings, corrected)"))
        assertTrue(decode.contains(".map { preferences -> decodePreferenceFields(preferences) }"))

        val source = readSource("SettingsPreferencesCodec.kt")

        val writeStart = source.indexOf("internal fun SettingsStore.Companion.encodeSettingsFields(")
        val writeEnd = source.indexOf("internal fun SettingsStore.Companion.decodePreferenceFields(", startIndex = writeStart)
        assertTrue("Cannot locate encodeSettingsFields block", writeStart >= 0 && writeEnd > writeStart)
        val writeBlock = source.substring(writeStart, writeEnd)

        val readStart = source.indexOf("return Settings(\n", startIndex = writeEnd)
        val readEnd = source.indexOf("\n}", startIndex = readStart)
        assertTrue("Cannot locate Settings(...) decode block in decodePreferenceFields", readStart >= 0 && readEnd > readStart)
        val readBlock = source.substring(readStart, readEnd)

        // 刻意固定写常量而非读取 settings.<field> 的安全不变量字段
        val constantWriteFields = setOf(
            "webServerJwtEnabled", // 安全策略恒开：writeSettingsToPreferences 强制写 true
        )

        val allFields = Settings.serializer().descriptor.elementNames.toList()
        val missingWrites = allFields.filter { field ->
            field !in constantWriteFields && !Regex("""\b(?:settings|corrected)\.$field\b""").containsMatchIn(writeBlock)
        }
        val missingReads = allFields.filter { field ->
            val readPattern = Regex("""\b$field\s*=""")
            !readPattern.containsMatchIn(readBlock)
        }

        assertTrue(
            "Settings fields missing in writeSettingsToPreferences: $missingWrites",
            missingWrites.isEmpty(),
        )
        assertTrue(
            "Settings fields missing in settingsFlowRaw Settings(...) decoding: $missingReads",
            missingReads.isEmpty(),
        )
    }

    @Test
    fun `core settings descriptors keep every field optional for empty-json compatibility`() {
        assertAllElementsOptional("Settings", Settings.serializer().descriptor)
        assertAllElementsOptional("DisplaySetting", DisplaySetting.serializer().descriptor)
        assertAllElementsOptional("AppLockSetting", AppLockSetting.serializer().descriptor)
        assertAllElementsOptional("ProviderGuardConfig", ProviderGuardConfig.serializer().descriptor)
        assertAllElementsOptional("ModelPricing", ModelPricing.serializer().descriptor)

        val lenientJson = Json { ignoreUnknownKeys = true }
        val decodedDisplay = lenientJson.decodeFromString(DisplaySetting.serializer(), "{}")
        assertEquals(1.0f, decodedDisplay.uiScale, 0.0001f)

        val decodedAppLock = lenientJson.decodeFromString(AppLockSetting.serializer(), "{}")
        assertFalse(decodedAppLock.enabled)
        assertEquals(60, decodedAppLock.timeoutSeconds)
    }

    @Test
    fun `copyProvider preserves guard, retry, quota, pricing, and subclass fields across all providers`() {
        val guard = ProviderGuardConfig(
            enabled = true,
            maxRpm = 30,
            maxTpm = 100_000,
            allowedWindowStart = "08:00",
            allowedWindowEnd = "22:00",
            lockedUntilEpochMs = 1_900_000_000_000L,
        )
        val retry = RetrySetting(enabled = true, maxAutoContinuations = 5)
        val quota = QuotaQuery(enabled = true, url = "https://example.com/quota", lowBalanceThreshold = 12.5)
        val reasoningOverride = ReasoningOverride(effort = "high", budgetTokens = 8192)
        val pricedModel = Model(
            modelId = "gpt-test",
            displayName = "GPT Test",
            pricing = ModelPricing(inputPerMillion = 2.5, outputPerMillion = 10.0),
        )

        val providers: List<ProviderSetting> = listOf(
            ProviderSetting.OpenAI(
                name = "OAI",
                apiKey = "sk-1",
                baseUrl = "https://api.example.com/v1",
                models = listOf(pricedModel),
                quotaQuery = quota,
                retryOption = retry,
                guardOption = guard,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = 128_000,
            ),
            ProviderSetting.Google(
                name = "Gem",
                apiKey = "gk-1",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                models = listOf(pricedModel),
                quotaQuery = quota,
                retryOption = retry,
                guardOption = guard,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = 256_000,
            ),
            ProviderSetting.Claude(
                name = "Cla",
                apiKey = "ak-1",
                baseUrl = "https://api.anthropic.com/v1",
                models = listOf(pricedModel),
                quotaQuery = quota,
                retryOption = retry,
                guardOption = guard,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = 200_000,
            ),
            ProviderSetting.ChatGPT(
                name = "CGPT",
                models = listOf(pricedModel),
                retryOption = retry,
                guardOption = guard,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = 64_000,
            ),
            ProviderSetting.Grok(
                name = "Grok",
                models = listOf(pricedModel),
                retryOption = retry,
                guardOption = guard,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = 131_072,
            ),
        )

        providers.forEach { original ->
            val copied = original.copyProvider(name = "${original.name}-renamed")
            assertEquals("${original.name}-renamed", copied.name)
            assertEquals(original.guardOption, copied.guardOption)
            assertEquals(original.retryOption, copied.retryOption)
            assertEquals(original.reasoningOverride, copied.reasoningOverride)
            assertEquals(original.contextLengthOverride, copied.contextLengthOverride)
            assertEquals(original.models, copied.models)
            assertEquals(original::class, copied::class)
            when (original) {
                is ProviderSetting.OpenAI -> assertEquals(original.quotaQuery, (copied as ProviderSetting.OpenAI).quotaQuery)
                is ProviderSetting.Google -> assertEquals(original.quotaQuery, (copied as ProviderSetting.Google).quotaQuery)
                is ProviderSetting.Claude -> assertEquals(original.quotaQuery, (copied as ProviderSetting.Claude).quotaQuery)
                else -> Unit
            }
        }
    }

    @Test
    fun `settings json round-trip preserves uiScale, appLock, and backup portability strips appLock`() {
        val localLock = createAppLockSetting(pin = "1357", timeoutSeconds = 300, salt = "fixed-salt")
        val original = Settings(
            displaySetting = DisplaySetting(uiScale = 1.15f),
            appLock = localLock,
        )
        val encoded = JsonInstant.encodeToString(Settings.serializer(), original)
        val decoded = JsonInstant.decodeFromString(Settings.serializer(), encoded)
        assertEquals(1.15f, decoded.displaySetting.uiScale, 0.0001f)
        assertEquals(localLock, decoded.appLock)

        val settingsObj = JsonInstant.encodeToJsonElement(Settings.serializer(), original).jsonObject
        val portable = BackupPortability.portable(settingsObj)
        assertFalse("appLock must be stripped from portable backups", "appLock" in portable)

        val incomingWithoutLock = JsonObject(portable)
        val restored = BackupPortability.preserveDeviceState(incoming = incomingWithoutLock, current = settingsObj)
        assertNotNull("restore must preserve local appLock", restored["appLock"])
        assertEquals(settingsObj["appLock"], restored["appLock"])
    }
}
