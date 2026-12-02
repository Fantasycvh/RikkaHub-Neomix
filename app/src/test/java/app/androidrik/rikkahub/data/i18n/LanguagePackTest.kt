package app.androidrik.rikkahub.data.i18n

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LanguagePackTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleBaseline(): I18nBaseline = I18nBaseline(
        formatVersion = 1,
        product = LANGUAGE_PACK_PRODUCT,
        appVersionName = "1.0.28",
        baselineHash = "sha256:abc123",
        android = mapOf(
            "app" to mapOf(
                "hello" to BaselineEntry("Hello", "11111111"),
                "count_items" to BaselineEntry("User %1\$s has %2\$d items (100%%)", "22222222"),
                "plain_pct" to BaselineEntry("Progress 50%", "33333333"),
            ),
            "search" to mapOf(
                "search_title" to BaselineEntry("Search %s", "44444444"),
            ),
        ),
        web = mapOf(
            "common" to buildJsonObject {
                put("welcome", JsonPrimitive("Welcome"))
            },
        ),
    )

    @Test
    fun `placeholder validator allows legal reordering and percent escapes`() {
        assertTrue(
            PlaceholderValidator.validate(
                source = "User %1\$s has %2\$d items (100%%)",
                translation = "Всего %2\$d шт. у %1\$s (100%%)",
            ) is PlaceholderValidator.ValidationResult.Valid,
        )
        assertTrue(
            PlaceholderValidator.validate(
                source = "%d models",
                translation = "%1\$d моделей",
            ) is PlaceholderValidator.ValidationResult.Valid,
        )
        assertTrue(
            PlaceholderValidator.validate(
                source = "Progress 50%",
                translation = "Прогресс 50%",
            ) is PlaceholderValidator.ValidationResult.Valid,
        )
        assertTrue(
            PlaceholderValidator.validate(
                source = "10% off",
                translation = "10% off",
            ) is PlaceholderValidator.ValidationResult.Valid,
        )
        assertTrue(
            PlaceholderValidator.validate(
                source = "10% off",
                translation = "Скидка 10%",
            ) is PlaceholderValidator.ValidationResult.Valid,
        )
    }

    @Test
    fun `placeholder validator rejects type mismatch, out of bounds, dangling percent, and extra args`() {
        assertTrue(
            PlaceholderValidator.validate("Count: %1\$d", "Count: %1\$s")
                is PlaceholderValidator.ValidationResult.Invalid,
        )
        assertTrue(
            PlaceholderValidator.validate("Name: %1\$s", "Name: %2\$s")
                is PlaceholderValidator.ValidationResult.Invalid,
        )
        assertTrue(
            PlaceholderValidator.validate("Count: %1\$d", "Count: %1\$d 100% ready")
                is PlaceholderValidator.ValidationResult.Invalid,
        )
        assertTrue(
            PlaceholderValidator.validate("Count: %1\$d", "Count: %1\$.2d")
                is PlaceholderValidator.ValidationResult.Invalid,
        )
        assertTrue(
            PlaceholderValidator.validate("Hello world", "Hello %s")
                is PlaceholderValidator.ValidationResult.Invalid,
        )
    }

    @Test
    fun `template export and zip import round-trip cleanly`() {
        val baseline = sampleBaseline()
        val buf = ByteArrayOutputStream()
        LanguagePackCodec.writeEnglishTemplateZip(baseline, buf)

        val preview = LanguagePackCodec.parseZipPackage(
            input = ByteArrayInputStream(buf.toByteArray()),
            baseline = baseline,
        ).getOrThrow()

        assertEquals(4, preview.validCount)
        assertEquals(4, preview.totalBaselineCount)
        assertEquals(100, preview.coveragePercent)
        assertEquals(0, preview.skippedCount)
        assertEquals(0, preview.outdatedCount)
        assertEquals(1, preview.webNamespaces.size)
    }

    @Test
    fun `template export and zip import handle realistic 5000-key sourceHashes manifest`() {
        val entries = (1..5000).associate { i ->
            "setting_page_sample_feature_key_$i" to BaselineEntry("Sample text $i", "%08x".format(i))
        }
        val largeBaseline = I18nBaseline(
            formatVersion = 1,
            product = LANGUAGE_PACK_PRODUCT,
            appVersionName = "1.0.28",
            baselineHash = "sha256:large",
            android = mapOf("app" to entries),
        )
        val buf = ByteArrayOutputStream()
        LanguagePackCodec.writeEnglishTemplateZip(largeBaseline, buf)

        val preview = LanguagePackCodec.parseZipPackage(
            input = ByteArrayInputStream(buf.toByteArray()),
            baseline = largeBaseline,
        ).getOrThrow()

        assertEquals(5000, preview.validCount)
        assertEquals(100, preview.coveragePercent)
    }

    @Test
    fun `zip import handles partial translation, bad placeholders, outdated hashes, and ignored keys`() {
        val baseline = sampleBaseline()
        val zipBytes = buildZip(
            "manifest.json" to """
                {
                  "formatVersion": 1,
                  "product": "rikkahub-neomix",
                  "id": "ru-ru-test",
                  "locale": "ru-RU",
                  "nativeName": "Русский",
                  "versionCode": 2,
                  "versionName": "1.1.0",
                  "author": "Tester",
                  "sourceHashes": {
                    "app/hello": "deadbeef"
                  }
                }
            """.trimIndent(),
            "android/app.json" to """
                {
                  "hello": "Привет",
                  "count_items": "Ошибка типа %1${'$'}d и %2${'$'}s",
                  "legacy_removed_key": "Старый ключ"
                }
            """.trimIndent(),
            "web/common.json" to """{"welcome": "Добро пожаловать"}""",
        )

        val preview = LanguagePackCodec.parseZipPackage(
            input = ByteArrayInputStream(zipBytes),
            baseline = baseline,
        ).getOrThrow()

        assertEquals(1, preview.validCount)
        assertEquals("Привет", preview.validAndroidStrings["hello"])
        assertNull(preview.validAndroidStrings["count_items"])
        assertEquals(1, preview.skippedCount)
        assertEquals("count_items", preview.invalidDetails.single().key)
        assertEquals(listOf("hello"), preview.outdatedKeys)
        assertEquals(1, preview.ignoredCount)
        assertEquals(1, preview.webNamespaces.size)
    }

    @Test
    fun `zip import rejects path traversal, unsupported files, and bad manifest`() {
        val baseline = sampleBaseline()

        val traversal = buildZip(
            "manifest.json" to """{"formatVersion":1,"product":"rikkahub-neomix","id":"bad","locale":"ja","nativeName":"日本語"}""",
            "../evil.json" to "{}",
        )
        assertTrue(LanguagePackCodec.parseZipPackage(ByteArrayInputStream(traversal), baseline).isFailure)

        val scriptFile = buildZip(
            "manifest.json" to """{"formatVersion":1,"product":"rikkahub-neomix","id":"bad","locale":"ja","nativeName":"日本語"}""",
            "android/app.json" to """{"hello":"こんにちは"}""",
            "evil.js" to "alert(1)",
        )
        assertTrue(LanguagePackCodec.parseZipPackage(ByteArrayInputStream(scriptFile), baseline).isFailure)

        val wrongVersion = buildZip(
            "manifest.json" to """{"formatVersion":99,"product":"rikkahub-neomix","id":"bad","locale":"ja","nativeName":"日本語"}""",
            "android/app.json" to """{"hello":"こんにちは"}""",
        )
        assertTrue(LanguagePackCodec.parseZipPackage(ByteArrayInputStream(wrongVersion), baseline).isFailure)

        val reservedId = buildZip(
            "manifest.json" to """{"formatVersion":1,"product":"rikkahub-neomix","id":"builtin:ja","locale":"ja","nativeName":"日本語"}""",
            "android/app.json" to """{"hello":"こんにちは"}""",
        )
        assertTrue(LanguagePackCodec.parseZipPackage(ByteArrayInputStream(reservedId), baseline).isFailure)
    }

    @Test
    fun `standalone android strings xml imports and unescapes properly`() {
        val baseline = sampleBaseline()
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="hello">Привет\nмир \'ok\'</string>
                <string name="count_items">Всего %2${'$'}d у %1${'$'}s (100%%)</string>
                <string name="search_title">Поиск %d</string>
            </resources>
        """.trimIndent()

        val preview = LanguagePackCodec.parseStandaloneAndroidXml(
            input = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            locale = "ru-RU",
            nativeName = "Русский",
            author = "Community",
            baseline = baseline,
        ).getOrThrow()

        assertEquals("ru-ru-xml", preview.manifest.id)
        assertEquals("Привет\nмир 'ok'", preview.validAndroidStrings["hello"])
        assertEquals("Всего %2\$d у %1\$s (100%%)", preview.validAndroidStrings["count_items"])
        assertEquals(1, preview.skippedCount)
        assertEquals("search_title", preview.invalidDetails.single().key)
    }

    @Test
    fun `store persists install, update, web namespaces, and delete atomically`() {
        val baseline = sampleBaseline()
        val dir = tempFolder.newFolder("language-packs")
        val store = LanguagePackStore(dir)

        val zipBytes = buildZip(
            "manifest.json" to """
                {
                  "formatVersion": 1,
                  "product": "rikkahub-neomix",
                  "id": "ru-ru-community",
                  "locale": "ru-RU",
                  "nativeName": "Русский",
                  "versionCode": 1,
                  "versionName": "1.0.0"
                }
            """.trimIndent(),
            "android/app.json" to """{"hello": "Привет"}""",
            "web/common.json" to """{"welcome": "Добро пожаловать"}""",
        )
        val preview = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zipBytes), baseline).getOrThrow()
        val installed = store.installOrUpdate(preview, baseline)
        assertEquals("ru-ru-community", installed.id)
        assertTrue(installed.hasWebUi)
        assertEquals(1, store.listInstalled().size)
        assertEquals("Привет", store.loadAndroidStrings("ru-ru-community")?.get("hello"))
        assertNotNull(store.loadWebNamespaces("ru-ru-community")?.get("common"))

        // Export missing patch zip should include untranslated keys
        val patchOut = ByteArrayOutputStream()
        LanguagePackCodec.writeMissingPatchZip(
            baseline = baseline,
            installed = installed,
            existingStrings = store.loadAndroidStrings("ru-ru-community").orEmpty(),
            output = patchOut,
        )
        val patchPreview = LanguagePackCodec.parseZipPackage(
            input = ByteArrayInputStream(patchOut.toByteArray()),
            baseline = baseline,
        ).getOrThrow()
        assertEquals(3, patchPreview.validCount)
        assertFalse("hello" in patchPreview.validAndroidStrings)

        // Delete removes pack and files
        assertTrue(store.delete("ru-ru-community"))
        assertTrue(store.listInstalled().isEmpty())
        assertNull(store.loadAndroidStrings("ru-ru-community"))
        assertNull(store.loadWebNamespaces("ru-ru-community"))
    }

    @Test
    fun `SAF reads stop at the size limit before buffering an oversized document`() {
        for (zip in listOf(false, true)) {
            val limit = if (zip) MAX_LANGUAGE_PACK_ZIP_BYTES else MAX_LANGUAGE_PACK_JSON_BYTES
            var consumed = 0L
            val input = object : InputStream() {
                override fun read(): Int {
                    val pos = consumed++
                    return if (zip && pos == 0L) 'P'.code else if (zip && pos == 1L) 'K'.code else 0
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    b.fill(0, off, off + len)
                    consumed += len
                    return len
                }
            }
            assertThrows(IllegalArgumentException::class.java) { LanguagePackCodec.readImportDocument(input) }
            assertEquals(limit + 1, consumed)
        }
        val small = "<resources/>".toByteArray()
        assertTrue(small.contentEquals(LanguagePackCodec.readImportDocument(ByteArrayInputStream(small))))
    }

    @Test
    fun `exported patches preserve existing translations and web namespaces on reimport`() {
        val baseline = sampleBaseline()
        val store = LanguagePackStore(tempFolder.newFolder())
        val web = mapOf("common" to buildJsonObject { put("welcome", JsonPrimitive("Привет")) })
        val installed = store.installOrUpdate(preview(mapOf("hello" to "Здравствуйте"), web = web), baseline)
        val out = ByteArrayOutputStream()
        LanguagePackCodec.writeMissingPatchZip(baseline, installed, store.loadValidatedAndroidStrings(installed.id, baseline), out)
        val patch = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(out.toByteArray()), baseline).getOrThrow()
        assertTrue(patch.manifest.isPatch)
        assertEquals(LANGUAGE_PACK_PATCH_FORMAT_VERSION, patch.manifest.formatVersion)
        assertFalse("hello" in patch.validAndroidStrings)
        val updated = store.installOrUpdate(patch, baseline)
        assertEquals("Здравствуйте", store.loadAndroidStrings(installed.id)?.get("hello"))
        assertEquals(4, updated.validCount)
        assertEquals(web, store.loadWebNamespaces(installed.id))
        assertTrue(updated.hasWebUi)
    }

    @Test
    fun `patches merge nested web keys and complete packages still replace their contents`() {
        val baseline = sampleBaseline()
        val store = LanguagePackStore(tempFolder.newFolder())
        val first = Json.parseToJsonElement("""{"nested":{"keep":"old","change":"v1"}}""") as JsonObject
        val patch = Json.parseToJsonElement("""{"nested":{"change":"v2"}}""") as JsonObject
        store.installOrUpdate(preview(mapOf("hello" to "Hello RU"), web = mapOf("common" to first)), baseline)
        store.installOrUpdate(preview(emptyMap(), patch = true, web = mapOf("common" to patch)), baseline)
        assertEquals(
            Json.parseToJsonElement("""{"nested":{"keep":"old","change":"v2"}}"""),
            store.loadWebNamespaces("test-ru")?.get("common"),
        )
        store.installOrUpdate(preview(mapOf("plain_pct" to "50% RU")), baseline)
        assertFalse("hello" in store.loadAndroidStrings("test-ru").orEmpty())
        assertNull(store.loadWebNamespaces("test-ru"))
        assertThrows(IllegalArgumentException::class.java) {
            LanguagePackStore(tempFolder.newFolder()).installOrUpdate(preview(emptyMap(), patch = true), baseline)
        }
    }

    @Test
    fun `upgrades refresh coverage outdated hashes and placeholder validity after reopening store`() {
        val baseline = sampleBaseline()
        val dir = tempFolder.newFolder()
        LanguagePackStore(dir).installOrUpdate(preview(mapOf(
            "hello" to "Привет",
            "plain_pct" to "50% RU",
            "count_items" to "%1\$s %2\$d",
        )), baseline)
        val upgraded = baseline.copy(
            baselineHash = "sha256:upgraded",
            android = baseline.android + ("app" to (baseline.android.getValue("app") + mapOf(
                "hello" to BaselineEntry("Hello again", "new-hello"),
                "count_items" to BaselineEntry("Names %1\$s %2\$s", "new-count"),
                "new_key" to BaselineEntry("New key", "new-key"),
            ))),
        )
        val reopened = LanguagePackStore(dir)
        val record = reopened.listInstalled(upgraded).single()
        assertEquals(5, record.totalCount)
        assertEquals(2, record.validCount)
        assertEquals(1, record.skippedCount)
        assertEquals(listOf("hello"), record.outdatedKeys)
        val strings = reopened.loadValidatedAndroidStrings(record.id, upgraded)
        assertFalse("count_items" in strings)
        val out = ByteArrayOutputStream()
        LanguagePackCodec.writeMissingPatchZip(upgraded, record, strings, out)
        val patch = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(out.toByteArray()), upgraded).getOrThrow()
        assertEquals(setOf("hello", "count_items", "new_key", "search_title"), patch.validAndroidStrings.keys)
    }

    @Test
    fun `legacy packs without hashes conservatively flag unknown sources`() {
        val dir = tempFolder.newFolder()
        val record = InstalledLanguagePack(id = "test-ru", locale = "ru-RU", nativeName = "Test", baselineHash = "old")
        java.io.File(dir, "index.json").writeText(Json.encodeToString(LanguagePackIndex(packs = listOf(record))))
        java.io.File(dir, "pack_test-ru.json").writeText("""{"hello":"Привет"}""")
        val installed = LanguagePackStore(dir).listInstalled(sampleBaseline()).single()
        assertEquals(listOf("hello"), installed.outdatedKeys)
    }

    @Test
    fun `all outdated keys are retained beyond the old 500 key display limit`() {
        val baseline = I18nBaseline(baselineHash = "new", android = mapOf("app" to (1..600).associate {
            "key_$it" to BaselineEntry("Value $it", "new-$it")
        }))
        val manifest = LanguagePackManifest(id = "many-keys", locale = "ru-RU", nativeName = "Test", baselineHash = "old")
        val candidate = LanguagePackCodec.buildValidatedPreview(manifest, (1..600).associate { "key_$it" to "RU $it" }, emptyMap(), baseline, null)
        val store = LanguagePackStore(tempFolder.newFolder())
        assertEquals(600, store.installOrUpdate(candidate, baseline).outdatedKeys.size)
        val record = store.listInstalled(baseline).single()
        val out = ByteArrayOutputStream()
        LanguagePackCodec.writeMissingPatchZip(baseline, record, store.loadValidatedAndroidStrings(record.id, baseline), out)
        assertEquals(600, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(out.toByteArray()), baseline).getOrThrow().validCount)
    }

    @Test
    fun `ZIP and XML imports reject malformed locale tags and canonicalize valid tags`() {
        for (locale in listOf("en-12", "en-US-US", "en--US", "ja_JP")) {
            val bytes = buildZip(
                "manifest.json" to """{"id":"bad-locale","locale":"$locale","nativeName":"Test"}""",
                "android/app.json" to """{"hello":"Test"}""",
            )
            assertTrue(locale, LanguagePackCodec.parseZipPackage(ByteArrayInputStream(bytes), sampleBaseline()).isFailure)
            assertTrue(locale, LanguagePackCodec.parseStandaloneAndroidXml(
                ByteArrayInputStream("<resources><string name=\"hello\">Test</string></resources>".toByteArray()),
                locale, "Test", "", sampleBaseline(),
            ).isFailure)
        }
        assertEquals("ru-RU", canonicalLanguagePackLocale("RU-ru"))
        assertEquals("zh-Hant-TW", canonicalLanguagePackLocale("zh-hant-tw"))
        assertEquals("es-419", canonicalLanguagePackLocale("es-419"))
        assertEquals("en-US-u-ca-gregory", canonicalLanguagePackLocale("en-US-u-ca-gregory"))
    }

    private fun preview(
        strings: Map<String, String>,
        patch: Boolean = false,
        web: Map<String, JsonObject> = emptyMap(),
    ): LanguagePackPreview {
        val manifest = LanguagePackManifest(
            id = "test-ru", locale = "ru-RU", nativeName = "Test RU",
            formatVersion = if (patch) LANGUAGE_PACK_PATCH_FORMAT_VERSION else LANGUAGE_PACK_FORMAT_VERSION,
            isPatch = patch,
        )
        val entries = listOf(
            "manifest.json" to Json.encodeToString(manifest),
            "android/app.json" to Json.encodeToString(strings),
        ) + web.map { (ns, content) -> "web/$ns.json" to Json.encodeToString(content) }
        return LanguagePackCodec.parseZipPackage(ByteArrayInputStream(buildZip(*entries.toTypedArray())), sampleBaseline()).getOrThrow()
    }

    private fun buildZip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
