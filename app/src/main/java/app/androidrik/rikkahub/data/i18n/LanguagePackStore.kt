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

    @Synchronized
    fun listInstalled(): List<InstalledLanguagePack> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val raw = AtomicFile(indexFile).readFully().toString(Charsets.UTF_8)
            json.decodeFromString<LanguagePackIndex>(raw).packs
        }.onFailure {
            Log.w(TAG, "Failed to read language pack index", it)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun findInstalled(packId: String): InstalledLanguagePack? =
        listInstalled().firstOrNull { it.id == packId }

    @Synchronized
    fun installOrUpdate(preview: LanguagePackPreview): InstalledLanguagePack {
        rootDir.mkdirs()
        val current = listInstalled().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == preview.manifest.id }
        if (existingIdx < 0) {
            require(current.size < MAX_INSTALLED_LANGUAGE_PACKS) {
                "Maximum number of installed language packs reached ($MAX_INSTALLED_LANGUAGE_PACKS)"
            }
        }

        val androidFile = androidPackFile(preview.manifest.id)
        writeAtomicText(androidFile, json.encodeToString(preview.validAndroidStrings))

        val webFile = webPackFile(preview.manifest.id)
        if (preview.webNamespaces.isNotEmpty()) {
            writeAtomicText(webFile, json.encodeToString(preview.webNamespaces))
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
            validCount = preview.validCount,
            totalCount = preview.totalBaselineCount,
            skippedCount = preview.skippedCount,
            outdatedCount = preview.outdatedCount,
            ignoredCount = preview.ignoredCount,
            hasWebUi = preview.webNamespaces.isNotEmpty(),
            webNamespaceCount = preview.webNamespaces.size,
            invalidKeys = preview.invalidDetails.map { "${it.key}: ${it.reason}" }.take(200),
            outdatedKeys = preview.outdatedKeys.take(500),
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
        return true
    }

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
