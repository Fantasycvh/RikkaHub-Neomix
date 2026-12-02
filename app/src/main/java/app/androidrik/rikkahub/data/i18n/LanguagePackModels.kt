package app.androidrik.rikkahub.data.i18n

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.Locale

const val LANGUAGE_PACK_FORMAT_VERSION = 1
// Older clients must reject patches rather than install them as complete replacements.
const val LANGUAGE_PACK_PATCH_FORMAT_VERSION = 2
const val LANGUAGE_PACK_PRODUCT = "rikkahub-neomix"
const val LANGUAGE_PACK_BASELINE_ASSET = "i18n/baseline-en.json"

const val MAX_LANGUAGE_PACK_ZIP_BYTES = 8L * 1024L * 1024L
const val MAX_LANGUAGE_PACK_UNCOMPRESSED_BYTES = 16L * 1024L * 1024L
const val MAX_LANGUAGE_PACK_JSON_BYTES = 4L * 1024L * 1024L
const val MAX_LANGUAGE_PACK_MANIFEST_BYTES = 1024L * 1024L
const val MAX_LANGUAGE_PACK_ZIP_ENTRIES = 32
const val MAX_INSTALLED_LANGUAGE_PACKS = 32

val LANGUAGE_PACK_ID_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,63}$")
private val LANGUAGE_TAG_REGEX = Regex(
    "^[A-Za-z]{2,8}(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?" +
        "(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*" +
        "(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[xX](?:-[A-Za-z0-9]{1,8})+)?$",
)

internal fun canonicalLanguagePackLocale(value: String): String {
    val tag = value.trim()
    require(LANGUAGE_TAG_REGEX.matches(tag)) { "Invalid BCP-47 locale='$value'" }
    return Locale.Builder().setLanguageTag(tag).build().toLanguageTag()
}

enum class LanguagePackFallback(val code: String) {
    EN("en"),
    ZH("zh"),
    ZH_TW("zh-rTW");

    companion object {
        fun fromCode(code: String?): LanguagePackFallback = when (code?.trim()?.lowercase()) {
            "zh", "zh-cn", "zh_cn" -> ZH
            "zh-rtw", "zh-tw", "zh_tw", "zh-hant" -> ZH_TW
            else -> EN
        }
    }
}

@Serializable
data class BaselineEntry(
    val text: String,
    val hash: String,
)

@Serializable
data class I18nBaseline(
    val formatVersion: Int = LANGUAGE_PACK_FORMAT_VERSION,
    val product: String = LANGUAGE_PACK_PRODUCT,
    val appVersionName: String = "",
    val baselineHash: String = "",
    val android: Map<String, Map<String, BaselineEntry>> = emptyMap(),
    val web: Map<String, JsonObject> = emptyMap(),
) {
    val allAndroidEntries: Map<String, BaselineEntry> by lazy {
        buildMap {
            for ((_, entries) in android) {
                putAll(entries)
            }
        }
    }

    val totalAndroidCount: Int get() = allAndroidEntries.size
}

@Serializable
data class LanguagePackManifest(
    val formatVersion: Int = LANGUAGE_PACK_FORMAT_VERSION,
    val product: String = LANGUAGE_PACK_PRODUCT,
    val id: String = "",
    val locale: String = "",
    val nativeName: String = "",
    val englishName: String = "",
    val direction: String = "ltr",
    val versionCode: Int = 1,
    val versionName: String = "1.0.0",
    val author: String = "",
    val description: String = "",
    val fallbackBuiltin: String = LanguagePackFallback.EN.code,
    val baselineHash: String = "",
    val minAppVersionName: String = "",
    val sourceHashes: Map<String, String> = emptyMap(),
    val isPatch: Boolean = false,
)

@Serializable
data class InstalledLanguagePack(
    val id: String,
    val locale: String,
    val nativeName: String,
    val englishName: String = "",
    val direction: String = "ltr",
    val versionCode: Int = 1,
    val versionName: String = "1.0.0",
    val author: String = "",
    val description: String = "",
    val fallbackBuiltin: String = LanguagePackFallback.EN.code,
    val baselineHash: String = "",
    val validCount: Int = 0,
    val totalCount: Int = 0,
    val skippedCount: Int = 0,
    val outdatedCount: Int = 0,
    val ignoredCount: Int = 0,
    val hasWebUi: Boolean = false,
    val webNamespaceCount: Int = 0,
    val invalidKeys: List<String> = emptyList(),
    val outdatedKeys: List<String> = emptyList(),
    val installedAtMillis: Long = 0L,
) {
    val coveragePercent: Int
        get() = if (totalCount <= 0) 0 else ((validCount * 100L) / totalCount).toInt().coerceIn(0, 100)
}

@Serializable
data class LanguagePackIndex(
    val formatVersion: Int = LANGUAGE_PACK_FORMAT_VERSION,
    val packs: List<InstalledLanguagePack> = emptyList(),
)

data class InvalidKeyDetail(
    val key: String,
    val reason: String,
)

data class LanguagePackPreview(
    val manifest: LanguagePackManifest,
    val validAndroidStrings: Map<String, String>,
    val webNamespaces: Map<String, JsonObject>,
    val totalBaselineCount: Int,
    val invalidDetails: List<InvalidKeyDetail>,
    val outdatedKeys: List<String>,
    val ignoredCount: Int,
    val existingInstalled: InstalledLanguagePack? = null,
    /** Normalized resource-name -> source hash, including empty hashes for unknown legacy sources. */
    val sourceHashes: Map<String, String> = emptyMap(),
) {
    val validCount: Int get() = validAndroidStrings.size
    val skippedCount: Int get() = invalidDetails.size
    val outdatedCount: Int get() = outdatedKeys.size
    val coveragePercent: Int
        get() = if (totalBaselineCount <= 0) 0 else ((validCount * 100L) / totalBaselineCount).toInt().coerceIn(0, 100)
    val isDowngrade: Boolean
        get() = existingInstalled != null && manifest.versionCode < existingInstalled.versionCode
}
