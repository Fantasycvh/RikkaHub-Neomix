package app.androidrik.rikkahub.data.i18n

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object LanguagePackCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val ALLOWED_ANDROID_PATHS = mapOf(
        "android/app.json" to "app",
        "android/search.json" to "search",
        "android/oauth.json" to "oauth",
    )

    private val ALLOWED_WEB_NAMESPACES = setOf("common", "input", "markdown", "message", "page")

    private val ALLOWED_WEB_PATHS = ALLOWED_WEB_NAMESPACES.associateBy { "web/$it.json" }

    fun parseBaseline(input: InputStream): I18nBaseline {
        val text = readBoundedBytes(input, MAX_LANGUAGE_PACK_JSON_BYTES * 2, "baseline").toString(Charsets.UTF_8)
        return json.decodeFromString<I18nBaseline>(text)
    }

    /** Bound the very first SAF read, before buffering a ZIP or an XML document in memory. */
    fun readImportDocument(input: InputStream): ByteArray {
        val prefix = ByteArrayOutputStream(2)
        repeat(2) {
            val byte = input.read()
            if (byte >= 0) prefix.write(byte)
        }
        val head = prefix.toByteArray()
        val zip = head.size == 2 && head[0] == 0x50.toByte() && head[1] == 0x4b.toByte()
        return readBoundedBytes(
            java.io.SequenceInputStream(ByteArrayInputStream(head), input),
            if (zip) MAX_LANGUAGE_PACK_ZIP_BYTES else MAX_LANGUAGE_PACK_JSON_BYTES,
            if (zip) "Language pack ZIP" else "strings.xml",
        )
    }

    fun parseZipPackage(
        input: InputStream,
        baseline: I18nBaseline,
        existingLookup: (String) -> InstalledLanguagePack? = { null },
    ): Result<LanguagePackPreview> = runCatching {
        val rawZip = readBoundedBytes(input, MAX_LANGUAGE_PACK_ZIP_BYTES, "Language pack ZIP")
        val seenPaths = mutableSetOf<String>()
        var totalUncompressed = 0L
        var entryCount = 0

        var manifestBytes: ByteArray? = null
        val androidFiles = linkedMapOf<String, ByteArray>()
        val webFiles = linkedMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(rawZip)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount += 1
                require(entryCount <= MAX_LANGUAGE_PACK_ZIP_ENTRIES) {
                    "Too many entries in ZIP (max $MAX_LANGUAGE_PACK_ZIP_ENTRIES)"
                }
                val name = entry.name
                require(!name.startsWith("/") && !name.contains("\\") && !name.split('/').contains("..")) {
                    "Illegal ZIP entry path: $name"
                }
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                require(seenPaths.add(name)) { "Duplicate ZIP entry: $name" }

                val maxForEntry = when {
                    name == "manifest.json" -> MAX_LANGUAGE_PACK_MANIFEST_BYTES
                    name in ALLOWED_ANDROID_PATHS || name in ALLOWED_WEB_PATHS -> MAX_LANGUAGE_PACK_JSON_BYTES
                    else -> throw IllegalArgumentException("Unsupported file in language pack: $name")
                }

                val bytes = readBoundedBytes(zis, maxForEntry, name)
                totalUncompressed += bytes.size
                require(totalUncompressed <= MAX_LANGUAGE_PACK_UNCOMPRESSED_BYTES) {
                    "Uncompressed language pack exceeds ${MAX_LANGUAGE_PACK_UNCOMPRESSED_BYTES / (1024 * 1024)} MiB limit"
                }

                when {
                    name == "manifest.json" -> manifestBytes = bytes
                    name in ALLOWED_ANDROID_PATHS -> androidFiles[ALLOWED_ANDROID_PATHS.getValue(name)] = bytes
                    name in ALLOWED_WEB_PATHS -> webFiles[ALLOWED_WEB_PATHS.getValue(name)] = bytes
                }
                zis.closeEntry()
            }
        }

        val manifestRaw = requireNotNull(manifestBytes) { "Missing manifest.json in language pack" }
        val decodedManifest = json.decodeFromString<LanguagePackManifest>(manifestRaw.toString(Charsets.UTF_8))
        val manifest = decodedManifest.copy(locale = canonicalLanguagePackLocale(decodedManifest.locale))
        validateManifest(manifest)

        require(androidFiles.isNotEmpty() || webFiles.isNotEmpty() || manifest.isPatch) {
            "Language pack contains no android/*.json or web/*.json translation files"
        }

        val rawAndroidStrings = linkedMapOf<String, String>()
        for ((moduleName, bytes) in androidFiles) {
            val parsedObj = json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            for ((key, value) in parsedObj) {
                require(value is JsonPrimitive && value.isString) {
                    "Expected string value for '$moduleName/$key'"
                }
                rawAndroidStrings[key] = value.content
            }
        }

        val parsedWeb = linkedMapOf<String, JsonObject>()
        for ((ns, bytes) in webFiles) {
            parsedWeb[ns] = json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        }

        buildValidatedPreview(
            manifest = manifest,
            rawAndroidStrings = rawAndroidStrings,
            webNamespaces = parsedWeb,
            baseline = baseline,
            existingInstalled = existingLookup(manifest.id),
        )
    }

    fun parseStandaloneAndroidXml(
        input: InputStream,
        locale: String,
        nativeName: String,
        author: String,
        baseline: I18nBaseline,
        existingLookup: (String) -> InstalledLanguagePack? = { null },
    ): Result<LanguagePackPreview> = runCatching {
        val rawBytes = readBoundedBytes(input, MAX_LANGUAGE_PACK_JSON_BYTES, "strings.xml")
        val normalizedLocale = canonicalLanguagePackLocale(locale)
        val cleanNativeName = nativeName.trim()
        require(cleanNativeName.isNotEmpty()) { "Display name cannot be empty" }

        val derivedId = normalizedLocale.lowercase().replace(Regex("[^a-z0-9._-]"), "-") + "-xml"
        val existing = existingLookup(derivedId)
        val manifest = LanguagePackManifest(
            formatVersion = LANGUAGE_PACK_FORMAT_VERSION,
            product = LANGUAGE_PACK_PRODUCT,
            id = derivedId,
            locale = normalizedLocale,
            nativeName = cleanNativeName,
            englishName = normalizedLocale,
            versionCode = (existing?.versionCode ?: 0) + 1,
            versionName = "xml-${(existing?.versionCode ?: 0) + 1}",
            author = author.trim().ifEmpty { "Local XML" },
            description = "Imported from Android strings.xml",
            fallbackBuiltin = LanguagePackFallback.EN.code,
            baselineHash = baseline.baselineHash,
        )
        validateManifest(manifest)

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(rawBytes))
        val nodes = doc.getElementsByTagName("string")
        val rawStrings = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            if (el.getAttribute("translatable").equals("false", ignoreCase = true)) continue
            val key = el.getAttribute("name").trim()
            if (key.isEmpty()) continue
            rawStrings[key] = unescapeAndroidXmlString(el.textContent ?: "")
        }

        require(rawStrings.isNotEmpty()) { "No <string> entries found in XML file" }

        buildValidatedPreview(
            manifest = manifest,
            rawAndroidStrings = rawStrings,
            webNamespaces = emptyMap(),
            baseline = baseline,
            existingInstalled = existing,
        )
    }

    fun writeEnglishTemplateZip(baseline: I18nBaseline, output: OutputStream) {
        val sourceHashes = linkedMapOf<String, String>()
        for ((module, entries) in baseline.android) {
            for ((key, entry) in entries) {
                sourceHashes["$module/$key"] = entry.hash
            }
        }
        val templateManifest = LanguagePackManifest(
            formatVersion = LANGUAGE_PACK_FORMAT_VERSION,
            product = LANGUAGE_PACK_PRODUCT,
            id = "your-locale-community",
            locale = "xx-XX",
            nativeName = "Your Language",
            englishName = "Your Language",
            direction = "ltr",
            versionCode = 1,
            versionName = "1.0.0",
            author = "Your Name",
            description = "Template exported from RikkaHub Neomix ${baseline.appVersionName}",
            fallbackBuiltin = LanguagePackFallback.EN.code,
            baselineHash = baseline.baselineHash,
            minAppVersionName = baseline.appVersionName,
            sourceHashes = sourceHashes,
        )

        ZipOutputStream(output).use { zos ->
            putZipTextEntry(zos, "manifest.json", json.encodeToString(templateManifest))
            for ((module, entries) in baseline.android) {
                val obj = buildJsonObject {
                    for ((key, entry) in entries) {
                        put(key, JsonPrimitive(entry.text))
                    }
                }
                putZipTextEntry(zos, "android/$module.json", json.encodeToString(obj))
            }
            for ((ns, obj) in baseline.web) {
                if (ns in ALLOWED_WEB_NAMESPACES) {
                    putZipTextEntry(zos, "web/$ns.json", json.encodeToString(obj))
                }
            }
        }
    }

    fun writeMissingPatchZip(
        baseline: I18nBaseline,
        installed: InstalledLanguagePack,
        existingStrings: Map<String, String>,
        output: OutputStream,
    ) {
        val outdatedSet = installed.outdatedKeys.toSet()
        val sourceHashes = linkedMapOf<String, String>()
        val perModuleMissing = linkedMapOf<String, MutableMap<String, String>>()

        for ((module, entries) in baseline.android) {
            val moduleMap = linkedMapOf<String, String>()
            for ((key, entry) in entries) {
                if (key !in existingStrings || key in outdatedSet) {
                    moduleMap[key] = entry.text
                    sourceHashes["$module/$key"] = entry.hash
                }
            }
            if (moduleMap.isNotEmpty()) {
                perModuleMissing[module] = moduleMap
            }
        }

        val patchManifest = LanguagePackManifest(
            formatVersion = LANGUAGE_PACK_PATCH_FORMAT_VERSION,
            isPatch = true,
            product = LANGUAGE_PACK_PRODUCT,
            id = installed.id,
            locale = installed.locale,
            nativeName = installed.nativeName,
            englishName = installed.englishName,
            direction = installed.direction,
            versionCode = installed.versionCode + 1,
            versionName = "${installed.versionName}-patch",
            author = installed.author,
            description = "Missing & outdated entries patch from ${baseline.appVersionName}",
            fallbackBuiltin = installed.fallbackBuiltin,
            baselineHash = baseline.baselineHash,
            minAppVersionName = baseline.appVersionName,
            sourceHashes = sourceHashes,
        )

        ZipOutputStream(output).use { zos ->
            putZipTextEntry(zos, "manifest.json", json.encodeToString(patchManifest))
            for ((module, entries) in perModuleMissing) {
                val obj = buildJsonObject {
                    for ((key, text) in entries) {
                        put(key, JsonPrimitive(text))
                    }
                }
                putZipTextEntry(zos, "android/$module.json", json.encodeToString(obj))
            }
        }
    }

    internal fun buildValidatedPreview(
        manifest: LanguagePackManifest,
        rawAndroidStrings: Map<String, String>,
        webNamespaces: Map<String, JsonObject>,
        baseline: I18nBaseline,
        existingInstalled: InstalledLanguagePack?,
    ): LanguagePackPreview {
        val keyToModuleAndEntry = buildMap<String, Pair<String, BaselineEntry>> {
            for ((module, entries) in baseline.android) {
                for ((key, entry) in entries) {
                    put(key, module to entry)
                }
            }
        }

        val validStrings = linkedMapOf<String, String>()
        val invalidDetails = mutableListOf<InvalidKeyDetail>()
        val outdatedKeys = mutableListOf<String>()
        val sourceHashes = linkedMapOf<String, String>()
        var ignoredCount = 0

        for ((key, value) in rawAndroidStrings) {
            val pair = keyToModuleAndEntry[key]
            if (pair == null) {
                ignoredCount += 1
                continue
            }
            val (module, baseEntry) = pair
            if (value.isEmpty()) {
                ignoredCount += 1
                continue
            }
            when (val res = PlaceholderValidator.validate(baseEntry.text, value)) {
                is PlaceholderValidator.ValidationResult.Valid -> {
                    validStrings[key] = value
                    val recordedHash = manifest.sourceHashes["$module/$key"] ?: manifest.sourceHashes[key]
                        ?: if (manifest.baselineHash.isBlank() || manifest.baselineHash == baseline.baselineHash) {
                            baseEntry.hash
                        } else ""
                    sourceHashes[key] = recordedHash
                    if (!recordedHash.equals(baseEntry.hash, ignoreCase = true)) {
                        outdatedKeys += key
                    }
                }
                is PlaceholderValidator.ValidationResult.Invalid -> {
                    invalidDetails += InvalidKeyDetail(key = key, reason = res.reason)
                }
            }
        }

        return LanguagePackPreview(
            manifest = manifest,
            validAndroidStrings = validStrings,
            webNamespaces = webNamespaces,
            totalBaselineCount = baseline.totalAndroidCount,
            invalidDetails = invalidDetails,
            outdatedKeys = outdatedKeys,
            ignoredCount = ignoredCount,
            existingInstalled = existingInstalled,
            sourceHashes = sourceHashes,
        )
    }

    private fun validateManifest(manifest: LanguagePackManifest) {
        val expectedVersion = if (manifest.isPatch) LANGUAGE_PACK_PATCH_FORMAT_VERSION else LANGUAGE_PACK_FORMAT_VERSION
        require(manifest.formatVersion == expectedVersion) {
            "Unsupported language pack formatVersion=${manifest.formatVersion} (expected $expectedVersion)"
        }
        require(manifest.product == LANGUAGE_PACK_PRODUCT) {
            "Incompatible product='${manifest.product}' (expected '$LANGUAGE_PACK_PRODUCT')"
        }
        require(!manifest.id.startsWith("builtin:") && LANGUAGE_PACK_ID_REGEX.matches(manifest.id)) {
            "Invalid language pack id='${manifest.id}'"
        }
        canonicalLanguagePackLocale(manifest.locale)
        require(manifest.nativeName.trim().isNotEmpty()) {
            "Language pack nativeName cannot be blank"
        }
        require(manifest.versionCode >= 1) {
            "versionCode must be >= 1"
        }
    }

    private fun putZipTextEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Long, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), maxBytes - total + 1).toInt())
            if (read <= 0) break
            total += read
            require(total <= maxBytes) { "$label exceeds size limit ($maxBytes bytes)" }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    internal fun unescapeAndroidXmlString(raw: String): String {
        val trimmed = raw.trim()
        val unwrapped = if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            raw
        }
        val out = StringBuilder(unwrapped.length)
        var i = 0
        while (i < unwrapped.length) {
            val ch = unwrapped[i]
            if (ch == '\\' && i + 1 < unwrapped.length) {
                when (val next = unwrapped[i + 1]) {
                    'n' -> { out.append('\n'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    '\'', '"', '\\', '@', '?' -> { out.append(next); i += 2 }
                    'u' -> {
                        if (i + 5 < unwrapped.length) {
                            val code = unwrapped.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                out.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        out.append(ch)
                        i++
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }
}
