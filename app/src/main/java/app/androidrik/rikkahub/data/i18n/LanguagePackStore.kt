package app.androidrik.rikkahub.data.i18n

import android.content.Context
import android.util.Log
import androidx.core.util.AtomicFile
import app.androidrik.rikkahub.data.files.FileFolders
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

private const val TAG = "LanguagePackStore"
private const val PREFS_NAME = "language_pack_prefs"
private const val PREF_ACTIVE_PACK_ID = "active_pack_id"
private const val PREF_FALLBACK_BUILTIN = "fallback_builtin"
private const val PREF_SAFE_MODE_RESET = "safe_mode_reset"

/**
 * Persistent storage for installed external language packs under `files/language-packs/`.
 *
 * Uses a flat file layout (`index.json`, `pack_<id>.json`, `pack_<id>.web.json`) so full and
 * incremental backup/restore work automatically via [app.androidrik.rikkahub.data.sync.BackupFolderRegistry].
 */
class LanguagePackStore(
    private val rootDir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, FileFolders.LANGUAGE_PACKS))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val indexFile: File get() = File(rootDir, "index.json")

    private fun androidPackFile(packId: String): File {
        require(LANGUAGE_PACK_ID_REGEX.matches(packId)) { "Invalid pack id: $packId" }
        return File(rootDir, "pack_$packId.json")
    }

    private fun webPackFile(packId: String): File {
        require(LANGUAGE_PACK_ID_REGEX.matches(packId)) { "Invalid pack id: $packId" }
        return File(rootDir, "pack_$packId.web.json")
    }

    private fun sourceHashesFile(packId: String): File {
        require(LANGUAGE_PACK_ID_REGEX.matches(packId)) { "Invalid pack id: $packId" }
        return File(rootDir, "source_hashes_$packId.json")
    }

    @Synchronized
    fun listInstalled(baseline: I18nBaseline? = null): List<InstalledLanguagePack> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val raw = AtomicFile(indexFile).readFully().toString(Charsets.UTF_8)
            json.decodeFromString<LanguagePackIndex>(raw).packs.map { record ->
                if (baseline == null) record else summarize(record, validateInstalled(record, baseline))
            }
        }.onFailure {
            Log.w(TAG, "Failed to read language pack index", it)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun findInstalled(packId: String): InstalledLanguagePack? =
        listInstalled().firstOrNull { it.id == packId }

    @Synchronized
    fun installOrUpdate(preview: LanguagePackPreview, baseline: I18nBaseline): InstalledLanguagePack {
        rootDir.mkdirs()
        val current = listInstalled().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == preview.manifest.id }
        val existing = current.getOrNull(existingIdx)
        require(!preview.manifest.isPatch || existing != null) {
            "Install the original language pack before importing its patch"
        }
        if (existingIdx < 0) {
            require(current.size < MAX_INSTALLED_LANGUAGE_PACKS) {
                "Maximum number of installed language packs reached ($MAX_INSTALLED_LANGUAGE_PACKS)"
            }
        }

        val oldStrings = if (preview.manifest.isPatch) loadAndroidStrings(preview.manifest.id).orEmpty() else emptyMap()
        val hashes = if (preview.manifest.isPatch && existing != null) {
            sourceHashesFor(existing, baseline, oldStrings.keys) + preview.sourceHashes
        } else preview.sourceHashes
        val merged = LanguagePackCodec.buildValidatedPreview(
            manifest = preview.manifest.copy(sourceHashes = hashes),
            rawAndroidStrings = oldStrings + preview.validAndroidStrings,
            webNamespaces = if (preview.manifest.isPatch) {
                mergeWebNamespaces(loadWebNamespaces(preview.manifest.id).orEmpty(), preview.webNamespaces)
            } else preview.webNamespaces,
            baseline = baseline,
            existingInstalled = existing,
        )
        val androidFile = androidPackFile(preview.manifest.id)
        writeAtomicText(androidFile, json.encodeToString(merged.validAndroidStrings))
        writeAtomicText(sourceHashesFile(preview.manifest.id), json.encodeToString(merged.sourceHashes))

        val webFile = webPackFile(preview.manifest.id)
        if (merged.webNamespaces.isNotEmpty()) {
            writeAtomicText(webFile, json.encodeToString(merged.webNamespaces))
        } else if (webFile.exists()) {
            webFile.delete()
        }

        val record = InstalledLanguagePack(
            id = preview.manifest.id,
            locale = preview.manifest.locale.trim(),
            nativeName = preview.manifest.nativeName.trim(),
            englishName = preview.manifest.englishName.trim(),
            direction = preview.manifest.direction.trim().ifEmpty { "ltr" },
            versionCode = preview.manifest.versionCode,
            versionName = preview.manifest.versionName.trim().ifEmpty { preview.manifest.versionCode.toString() },
            author = preview.manifest.author.trim(),
            description = preview.manifest.description.trim(),
            fallbackBuiltin = LanguagePackFallback.fromCode(preview.manifest.fallbackBuiltin).code,
            baselineHash = preview.manifest.baselineHash,
            validCount = merged.validCount,
            totalCount = preview.totalBaselineCount,
            skippedCount = preview.skippedCount + merged.skippedCount,
            outdatedCount = merged.outdatedCount,
            ignoredCount = preview.ignoredCount,
            hasWebUi = merged.webNamespaces.isNotEmpty(),
            webNamespaceCount = merged.webNamespaces.size,
            invalidKeys = (preview.invalidDetails + merged.invalidDetails).map { "${it.key}: ${it.reason}" }.distinct().take(200),
            outdatedKeys = merged.outdatedKeys,
            installedAtMillis = System.currentTimeMillis(),
        )

        if (existingIdx >= 0) {
            current[existingIdx] = record
        } else {
            current.add(record)
        }

        writeAtomicText(indexFile, json.encodeToString(LanguagePackIndex(packs = current)))
        return record
    }

    @Synchronized
    fun delete(packId: String): Boolean {
        val current = listInstalled().toMutableList()
        val removed = current.removeAll { it.id == packId }
        if (!removed) return false
        writeAtomicText(indexFile, json.encodeToString(LanguagePackIndex(packs = current)))
        runCatching { androidPackFile(packId).delete() }
        runCatching { webPackFile(packId).delete() }
        runCatching { sourceHashesFile(packId).delete() }
        return true
    }

    /** Revalidate against this APK's baseline without destroying the stored translations. */
    fun loadValidatedAndroidStrings(packId: String, baseline: I18nBaseline): Map<String, String> {
        val record = findInstalled(packId) ?: return emptyMap()
        return validateInstalled(record, baseline).validAndroidStrings
    }

    private fun validateInstalled(record: InstalledLanguagePack, baseline: I18nBaseline): LanguagePackPreview {
        val strings = loadAndroidStrings(record.id).orEmpty()
        return LanguagePackCodec.buildValidatedPreview(
            manifest = LanguagePackManifest(
                id = record.id,
                locale = record.locale,
                nativeName = record.nativeName,
                baselineHash = record.baselineHash,
                sourceHashes = sourceHashesFor(record, baseline, strings.keys),
            ),
            rawAndroidStrings = strings,
            webNamespaces = emptyMap(),
            baseline = baseline,
            existingInstalled = record,
        )
    }

    private fun sourceHashesFor(
        record: InstalledLanguagePack,
        baseline: I18nBaseline,
        keys: Set<String>,
    ): Map<String, String> {
        val stored = runCatching {
            json.decodeFromString<Map<String, String>>(AtomicFile(sourceHashesFile(record.id)).readFully().toString(Charsets.UTF_8))
        }.getOrDefault(emptyMap())
        return keys.associateWith { key ->
            stored[key] ?: if (record.baselineHash.isNotBlank() && record.baselineHash == baseline.baselineHash &&
                key !in record.outdatedKeys
            ) baseline.allAndroidEntries[key]?.hash.orEmpty() else ""
        }
    }

    private fun summarize(record: InstalledLanguagePack, preview: LanguagePackPreview): InstalledLanguagePack = record.copy(
        validCount = preview.validCount,
        totalCount = preview.totalBaselineCount,
        skippedCount = record.skippedCount + preview.skippedCount,
        ignoredCount = record.ignoredCount + preview.ignoredCount,
        outdatedCount = preview.outdatedCount,
        outdatedKeys = preview.outdatedKeys,
        invalidKeys = (record.invalidKeys + preview.invalidDetails.map { "${it.key}: ${it.reason}" }).distinct().take(200),
    )

    private fun mergeWebNamespaces(
        existing: Map<String, JsonObject>,
        patch: Map<String, JsonObject>,
    ): Map<String, JsonObject> = existing.toMutableMap().apply {
        for ((ns, content) in patch) put(ns, mergeWebObject(existing[ns] ?: JsonObject(emptyMap()), content))
    }

    private fun mergeWebObject(existing: JsonObject, patch: JsonObject): JsonObject = JsonObject(
        existing.toMutableMap().apply {
            for ((key, value) in patch) {
                val old = existing[key]
                put(key, if (old is JsonObject && value is JsonObject) mergeWebObject(old, value) else value)
            }
        },
    )

    fun loadAndroidStrings(packId: String): Map<String, String>? {
        val file = runCatching { androidPackFile(packId) }.getOrNull() ?: return null
        if (!file.isFile) return null
        return runCatching {
            val raw = AtomicFile(file).readFully().toString(Charsets.UTF_8)
            json.decodeFromString<Map<String, String>>(raw)
        }.onFailure {
            Log.w(TAG, "Failed to read android strings for pack=$packId", it)
        }.getOrNull()
    }

    fun loadWebNamespaces(packId: String): Map<String, JsonObject>? {
        val file = runCatching { webPackFile(packId) }.getOrNull() ?: return null
        if (!file.isFile) return null
        return runCatching {
            val raw = AtomicFile(file).readFully().toString(Charsets.UTF_8)
            json.decodeFromString<Map<String, JsonObject>>(raw)
        }.onFailure {
            Log.w(TAG, "Failed to read web namespaces for pack=$packId", it)
        }.getOrNull()
    }

    private fun writeAtomicText(target: File, content: String) {
        val atomic = AtomicFile(target)
        val out = atomic.startWrite()
        try {
            out.write(content.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Throwable) {
            atomic.failWrite(out)
            throw e
        }
    }

    companion object {
        fun readActivePackId(context: Context): String? =
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(PREF_ACTIVE_PACK_ID, null)
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()

        fun writeActivePackId(context: Context, packId: String?) {
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .apply {
                        if (packId.isNullOrBlank()) remove(PREF_ACTIVE_PACK_ID)
                        else putString(PREF_ACTIVE_PACK_ID, packId)
                    }
                    .commit()
            }
        }

        fun readFallbackBuiltin(context: Context): LanguagePackFallback =
            runCatching {
                LanguagePackFallback.fromCode(
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(PREF_FALLBACK_BUILTIN, LanguagePackFallback.EN.code),
                )
            }.getOrDefault(LanguagePackFallback.EN)

        fun writeFallbackBuiltin(context: Context, fallback: LanguagePackFallback) {
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(PREF_FALLBACK_BUILTIN, fallback.code)
                    .commit()
            }
        }

        fun consumeSafeModeReset(context: Context): Boolean =
            runCatching {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val flagged = prefs.getBoolean(PREF_SAFE_MODE_RESET, false)
                if (flagged) {
                    prefs.edit().remove(PREF_SAFE_MODE_RESET).commit()
                }
                flagged
            }.getOrDefault(false)

        fun markSafeModeReset(context: Context) {
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(PREF_ACTIVE_PACK_ID)
                    .putBoolean(PREF_SAFE_MODE_RESET, true)
                    .commit()
            }
        }
    }
}
