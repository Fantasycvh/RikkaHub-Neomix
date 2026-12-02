// Compiled only by build_language_pack_host.py into the dedicated acceptance application.
package app.androidrik.rikkahub.data.i18n

import android.app.Notification
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.oauth.OAuthLoopbackCallbackServer
import app.androidrik.oauth.R as OAuthR
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.data.sync.BackupArchiveEngine
import app.androidrik.rikkahub.data.sync.BackupFileGroup
import app.androidrik.rikkahub.data.sync.BackupItem
import app.androidrik.rikkahub.data.sync.BackupScope
import app.androidrik.rikkahub.web.WebServerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

private const val ACCEPTANCE_PKG = "app.androidrik.rikkahub.languageverification.debug"

private fun runShell(cmd: String): String {
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    ui.executeShellCommand(cmd).use { pfd ->
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            return input.readBytes().decodeToString().trim()
        }
    }
}

private fun saveScreenshot(outputDir: File, name: String) {
    InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bmp ->
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }
}

private fun clickAccessibilityNode(text: String, scope: AccessibilityNodeInfo? = null, contains: Boolean = false): Boolean {
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    runCatching { ui.waitForIdle(400, 2500) }
    if (scope != null && !scope.refresh()) return false
    val root = scope ?: ui.rootInActiveWindow ?: return false
    val matches = root.findAccessibilityNodeInfosByText(text)
    for (node in matches) {
        val nodeText = node.text?.toString().orEmpty()
        val nodeDesc = node.contentDescription?.toString().orEmpty()
        val ok = if (contains) {
            nodeText.contains(text, ignoreCase = true) || nodeDesc.contains(text, ignoreCase = true)
        } else {
            nodeText == text || nodeDesc == text
        }
        if (!ok) continue
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        if (node.isVisibleToUser && !bounds.isEmpty) {
            runShell("input tap ${bounds.centerX()} ${bounds.centerY()}")
            return true
        }
    }
    return false
}

private fun chooseDownloadsDocument(displayName: String, outputDir: File): Boolean {
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    val deadline = System.currentTimeMillis() + 45_000
    var selectedDownloads = false
    while (System.currentTimeMillis() < deadline) {
        val root = ui.rootInActiveWindow
        val rootsList = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/roots_list")
            ?.firstOrNull { it.isVisibleToUser }
        if (rootsList != null) {
            if (clickAccessibilityNode("下载", rootsList) || clickAccessibilityNode("Downloads", rootsList)) {
                selectedDownloads = true
            }
            Thread.sleep(500)
            continue
        }
        if (clickAccessibilityNode(displayName)) return true
        if (!selectedDownloads) {
            val toolbar = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/toolbar")?.firstOrNull()
            selectedDownloads = listOf("下载", "Downloads").any { label ->
                toolbar?.findAccessibilityNodeInfosByText(label)?.any { it.text?.toString() == label } == true
            }
        }
        if (selectedDownloads) {
            val list = root?.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/dir_list")?.firstOrNull()
            list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            runCatching { ui.waitForIdle(600, 3500) }
        } else {
            for (label in listOf("Show roots", "显示根目录", "显示位置", "显示根")) {
                if (clickAccessibilityNode(label)) break
            }
        }
        Thread.sleep(500)
    }
    saveScreenshot(outputDir, "picker-failed-$displayName")
    return false
}

private fun confirmSafSaveDocument(outputDir: File, tag: String): Boolean {
    val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    val deadline = System.currentTimeMillis() + 30_000
    while (System.currentTimeMillis() < deadline) {
        val root = ui.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == ACCEPTANCE_PKG) {
            Thread.sleep(300)
            continue
        }
        val saveBtn = root.findAccessibilityNodeInfosByViewId("android:id/button1")?.firstOrNull { it.isVisibleToUser }
        if (saveBtn != null) {
            val bounds = android.graphics.Rect()
            saveBtn.getBoundsInScreen(bounds)
            if (!bounds.isEmpty) {
                saveScreenshot(outputDir, "saf-save-$tag")
                runShell("input tap ${bounds.centerX()} ${bounds.centerY()}")
                return true
            }
        }
        for (label in listOf("保存", "SAVE", "Save")) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            val target = nodes.firstOrNull {
                val t = it.text?.toString().orEmpty()
                val d = it.contentDescription?.toString().orEmpty()
                (t == label || d == label) && it.isVisibleToUser
            }
            if (target != null) {
                val bounds = android.graphics.Rect()
                target.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) {
                    saveScreenshot(outputDir, "saf-save-$tag")
                    runShell("input tap ${bounds.centerX()} ${bounds.centerY()}")
                    return true
                }
            }
        }
        Thread.sleep(500)
    }
    saveScreenshot(outputDir, "saf-save-timeout-$tag")
    return false
}

private fun buildSyntheticZip(
    packId: String,
    locale: String,
    nativeName: String,
    version: Int,
    androidEntries: Map<String, String>,
    webNamespaces: Map<String, JSONObject> = emptyMap(),
    baseline: I18nBaseline,
): ByteArray {
    val appStrings = JSONObject()
    val searchStrings = JSONObject()
    val oauthStrings = JSONObject()
    androidEntries.forEach { (k, v) ->
        when {
            baseline.android["oauth"]?.containsKey(k) == true -> oauthStrings.put(k, v)
            baseline.android["search"]?.containsKey(k) == true -> searchStrings.put(k, v)
            else -> appStrings.put(k, v)
        }
    }
    val manifest = JSONObject()
        .put("formatVersion", 1)
        .put("product", LANGUAGE_PACK_PRODUCT)
        .put("id", packId)
        .put("locale", locale)
        .put("nativeName", nativeName)
        .put("author", "Extended acceptance fixture")
        .put("versionCode", version)
        .put("versionName", "$version.0")
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { z ->
        fun putJson(path: String, obj: JSONObject) {
            z.putNextEntry(ZipEntry(path))
            z.write(obj.toString().toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        putJson("manifest.json", manifest)
        putJson("android/app.json", appStrings)
        if (searchStrings.length() > 0) putJson("android/search.json", searchStrings)
        if (oauthStrings.length() > 0) putJson("android/oauth.json", oauthStrings)
        webNamespaces.forEach { (ns, obj) -> putJson("web/$ns.json", obj) }
    }
    return out.toByteArray()
}

@RunWith(AndroidJUnit4::class)
class LanguagePackExtendedAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<LanguagePackAcceptanceActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val app get() = context.applicationContext as RikkaHubApp
    private val output get() = File(context.filesDir, "language-pack-acceptance").apply { mkdirs() }

    private fun writeSuiteResults(fileName: String, results: JSONArray) {
        File(output, fileName).writeText(results.toString(2))
    }

    @Test
    fun reviewFixesRegression() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val dir = File(context.cacheDir, "language-pack-review-${System.nanoTime()}").apply { mkdirs() }
        val baseline = I18nBaseline(baselineHash = "review-v1", android = mapOf("app" to mapOf(
            "hello" to BaselineEntry("Hello", "hello-v1"),
            "count" to BaselineEntry("Count %d", "count-v1"),
        )))
        val results = JSONArray()
        fun rec(name: String, pass: Boolean) {
            results.put(JSONObject().put("case", name).put("pass", pass))
            writeSuiteResults("review-fixes.json", results)
            check(pass) { "Failed review regression: $name" }
        }
        try {
            val store = LanguagePackStore(dir)
            val bytes = buildSyntheticZip("review-ru", "ru-RU", "Review", 1,
                mapOf("hello" to "Привет"), mapOf("common" to JSONObject().put("welcome", "Привет Web")), baseline)
            val installed = store.installOrUpdate(LanguagePackCodec.parseZipPackage(ByteArrayInputStream(bytes), baseline).getOrThrow(), baseline)
            val out = ByteArrayOutputStream()
            LanguagePackCodec.writeMissingPatchZip(baseline, installed, store.loadValidatedAndroidStrings(installed.id, baseline), out)
            val patch = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(out.toByteArray()), baseline).getOrThrow()
            store.installOrUpdate(patch, baseline)
            rec("patch-reimport-preserves-android-and-web", patch.manifest.isPatch &&
                store.loadAndroidStrings(installed.id)?.get("hello") == "Привет" &&
                store.loadAndroidStrings(installed.id)?.containsKey("count") == true &&
                store.loadWebNamespaces(installed.id)?.containsKey("common") == true)

            val upgraded = baseline.copy(baselineHash = "review-v2", android = mapOf("app" to mapOf(
                "hello" to BaselineEntry("Hello again", "hello-v2"),
                "count" to BaselineEntry("Count %s", "count-v2"),
                "new_key" to BaselineEntry("New", "new-v2"),
            )))
            val reopened = LanguagePackStore(dir)
            val refreshed = reopened.listInstalled(upgraded).single()
            val upgradedOut = ByteArrayOutputStream()
            LanguagePackCodec.writeMissingPatchZip(upgraded, refreshed,
                reopened.loadValidatedAndroidStrings(installed.id, upgraded), upgradedOut)
            val upgradedPatch = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(upgradedOut.toByteArray()), upgraded).getOrThrow()
            rec("baseline-upgrade-revalidates-after-reopen", refreshed.totalCount == 3 && refreshed.validCount == 1 &&
                refreshed.outdatedKeys == listOf("hello") && refreshed.skippedCount == 1 &&
                upgradedPatch.validAndroidStrings.keys == setOf("hello", "count", "new_key"))

            val malformed = buildSyntheticZip("review-bad", "en-12", "Bad locale", 1, mapOf("hello" to "Test"), baseline = baseline)
            rec("reject-invalid-locale", LanguagePackCodec.parseZipPackage(ByteArrayInputStream(malformed), baseline).isFailure)
            var consumed = 0L
            val oversized = object : java.io.InputStream() {
                override fun read(): Int { consumed++; return 0 }
                override fun read(b: ByteArray, off: Int, len: Int): Int { b.fill(0, off, off + len); consumed += len; return len }
            }
            val bounded = runCatching { LanguagePackCodec.readImportDocument(oversized) }
            rec("bound-initial-document-read", bounded.isFailure && consumed == MAX_LANGUAGE_PACK_JSON_BYTES + 1)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun findLatestDownloadByPrefix(prefix: String, afterEpochSec: Long): Pair<Uri, String>? {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?"
        val args = arrayOf("$prefix%", (afterEpochSec - 5).toString())
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val name = cursor.getString(1)
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString()) to name
            }
        }
        return null
    }

    @Test
    fun xmlAndExportUiFlow() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val store = GlobalContext.get().get<SettingsStore>()
        val baseline = LanguagePackRuntime.getBaseline(context)
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = null, languagePackFallbackBuiltin = "en") } }
        LanguagePackRuntime.setFallbackBuiltin(context, LanguagePackFallback.EN)
        LanguagePackRuntime.setActivePack(context, null)
        LanguagePackRuntime.installedPacks.value.forEach { LanguagePackRuntime.deletePack(context, it.id) }
        compose.runOnIdle { LanguagePackAcceptanceActivity.pageMode = "language" }
        compose.waitUntil(20_000) { LanguagePackAcceptanceActivity.visibleResources != null }

        val results = JSONArray()
        fun rec(name: String, pass: Boolean, detail: String) {
            results.put(JSONObject().put("case", name).put("pass", pass).put("detail", detail))
            writeSuiteResults("extended-xml-export.json", results)
            android.util.Log.i("LPQA-EXT", "$name: $pass $detail")
        }

        val createdUris = mutableListOf<Uri>()
        try {
            val xmlName = "LPQA-standalone.xml"
            val xmlContent = """
                <?xml version="1.0" encoding="utf-8"?>
                <resources>
                    <string name="setting_page_preferences_language">LPQA-XML Language</string>
                    <string name="language_pack_builtin_system_title">LPQA-XML Builtin</string>
                    <string name="language_pack_preview_author">Broken %1${'$'}d</string>
                </resources>
            """.trimIndent()
            val xmlValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, xmlName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/xml")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val xmlUri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, xmlValues))
            createdUris += xmlUri
            context.contentResolver.openOutputStream(xmlUri)!!.use { it.write(xmlContent.toByteArray(Charsets.UTF_8)) }

            val originalTitle = compose.activity.resources.getString(R.string.setting_page_preferences_language)
            val importBtnLabel = compose.activity.resources.getString(R.string.language_pack_import_btn)
            compose.onNodeWithText(importBtnLabel).performScrollTo().performClick()
            val pickedXml = chooseDownloadsDocument(xmlName, output)
            rec("saf-pick-standalone-xml", pickedXml, xmlName)
            check(pickedXml)

            val metaTitle = compose.activity.resources.getString(R.string.language_pack_xml_meta_title)
            compose.waitUntil(15_000) {
                runCatching { compose.onAllNodesWithText(metaTitle).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            val fields = compose.onAllNodes(hasSetTextAction())
            fields[0].performTextInput("ja-JP")
            fields[1].performTextInput("LPQA 日本語")
            fields[2].performTextInput("LPQA XML Tester")
            compose.waitForIdle()
            saveScreenshot(output, "xml-metadata-sheet")

            val continueLabel = compose.activity.resources.getString(R.string.language_pack_xml_continue)
            compose.onNodeWithText(continueLabel).performClick()
            val enableLabel = compose.activity.resources.getString(R.string.language_pack_import_and_enable)
            compose.waitUntil(15_000) {
                runCatching { compose.onAllNodesWithText(enableLabel).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            saveScreenshot(output, "xml-import-preview")
            compose.onNodeWithText(enableLabel).performClick()
            compose.waitUntil(15_000) { LanguagePackRuntime.activeSnapshot.value.pack?.id == "ja-jp-xml" }
            compose.waitForIdle()
            saveScreenshot(output, "xml-enabled")

            val xmlTranslated = compose.onAllNodesWithText("LPQA-XML Language").fetchSemanticsNodes().isNotEmpty()
            val activePack = LanguagePackRuntime.activeSnapshot.value.pack
            rec("xml-metadata-sheet-import-and-enable", xmlTranslated && activePack?.id == "ja-jp-xml" && activePack.skippedCount == 1,
                "active=${activePack?.id}, skipped=${activePack?.skippedCount}, title=${compose.activity.getString(R.string.setting_page_preferences_language)}")

            // Open Detail BottomSheet and export missing patch ZIP via real SAF CreateDocument
            val detailCd = compose.activity.resources.getString(R.string.language_pack_detail_title)
            compose.onNodeWithContentDescription(detailCd).performClick()
            val exportMissingLabel = compose.activity.resources.getString(R.string.language_pack_detail_export_missing)
            compose.waitUntil(10_000) {
                runCatching { compose.onAllNodesWithText(exportMissingLabel).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            saveScreenshot(output, "detail-sheet")

            LanguagePackAcceptanceActivity.lastCreatedDocumentUri = null
            compose.onNodeWithText(exportMissingLabel).performClick()
            val savedPatch = confirmSafSaveDocument(output, "patch")
            val patchUri = if (savedPatch) {
                runCatching {
                    compose.waitUntil(15_000) { LanguagePackAcceptanceActivity.lastCreatedDocumentUri != null }
                }
                Thread.sleep(1500)
                LanguagePackAcceptanceActivity.lastCreatedDocumentUri
            } else null
            compose.waitForIdle()
            var patchValid = false
            var patchDetail = "saved=$savedPatch, uri=$patchUri"
            if (patchUri != null) {
                val bytes = context.contentResolver.openInputStream(patchUri)?.use { it.readBytes() } ?: ByteArray(0)
                val parsed = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(bytes), baseline).getOrNull()
                val totalBaselineKeys = baseline.android.values.sumOf { it.size }
                patchValid = parsed != null &&
                    parsed.validCount == totalBaselineKeys - 2 &&
                    "setting_page_preferences_language" !in parsed.validAndroidStrings
                patchDetail = "uri=$patchUri, bytes=${bytes.size}, validCount=${parsed?.validCount}, expected=${totalBaselineKeys - 2}"
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, patchUri) }
            }
            rec("detail-sheet-export-missing-patch-zip", patchValid, patchDetail)

            // Re-open Detail BottomSheet and delete active pack via real UI confirmation dialog
            compose.onNodeWithContentDescription(detailCd).performClick()
            val deleteLabel = compose.activity.resources.getString(R.string.language_pack_detail_delete)
            compose.waitUntil(10_000) {
                runCatching { compose.onAllNodesWithText(deleteLabel).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            compose.onNodeWithText(deleteLabel).performClick()
            val confirmDeleteTitle = compose.activity.resources.getString(R.string.language_pack_delete_confirm_title)
            compose.waitUntil(10_000) {
                runCatching { compose.onAllNodesWithText(confirmDeleteTitle).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            saveScreenshot(output, "detail-delete-confirm")
            val deleteBtnText = compose.activity.resources.getString(R.string.delete)
            compose.onNodeWithText(deleteBtnText).performClick()
            compose.waitUntil(10_000) {
                LanguagePackRuntime.activeSnapshot.value.pack == null &&
                    LanguagePackRuntime.installedPacks.value.none { it.id == "ja-jp-xml" }
            }
            Thread.sleep(600)
            compose.waitForIdle()
            val revertedAfterUiDelete = compose.onAllNodesWithText(originalTitle).fetchSemanticsNodes().isNotEmpty() &&
                store.settingsFlow.value.activeLanguagePackId == null
            rec("detail-sheet-delete-active-ui", revertedAfterUiDelete,
                "active=${LanguagePackRuntime.activeSnapshot.value.pack?.id}, settings=${store.settingsFlow.value.activeLanguagePackId}")

            // Export English template ZIP via real SAF CreateDocument
            val exportTemplateLabel = compose.activity.resources.getString(R.string.language_pack_export_template_btn)
            LanguagePackAcceptanceActivity.lastCreatedDocumentUri = null
            compose.onNodeWithText(exportTemplateLabel).performScrollTo().performClick()
            val savedTemplate = confirmSafSaveDocument(output, "template")
            val templateUri = if (savedTemplate) {
                runCatching {
                    compose.waitUntil(15_000) { LanguagePackAcceptanceActivity.lastCreatedDocumentUri != null }
                }
                Thread.sleep(2500)
                LanguagePackAcceptanceActivity.lastCreatedDocumentUri
            } else null
            compose.waitForIdle()
            var templateValid = false
            var templateDetail = "saved=$savedTemplate, uri=$templateUri"
            if (templateUri != null) {
                val bytes = context.contentResolver.openInputStream(templateUri)?.use { it.readBytes() } ?: ByteArray(0)
                val parsed = LanguagePackCodec.parseZipPackage(ByteArrayInputStream(bytes), baseline).getOrNull()
                val totalBaselineKeys = baseline.android.values.sumOf { it.size }
                templateValid = parsed != null &&
                    parsed.validCount == totalBaselineKeys &&
                    parsed.webNamespaces.size == 5
                templateDetail = "uri=$templateUri, bytes=${bytes.size}, validCount=${parsed?.validCount}/$totalBaselineKeys, webNs=${parsed?.webNamespaces?.size}"
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, templateUri) }
            }
            rec("export-english-template-zip-ui", templateValid, templateDetail)
        } finally {
            createdUris.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
            runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
            LanguagePackRuntime.setActivePack(context, null)
        }
        check((0 until results.length()).all { results.getJSONObject(it).getBoolean("pass") }) {
            "XML/export UI checks failed: $results"
        }
    }

    @Test
    fun configMatrix() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val store = GlobalContext.get().get<SettingsStore>()
        val baseline = LanguagePackRuntime.getBaseline(context)
        val zipBytes = buildSyntheticZip(
            packId = "lpqa-matrix-ru",
            locale = "ru-RU",
            nativeName = "LPQA Matrix",
            version = 1,
            androidEntries = mapOf(
                "setting_page_preferences_language" to "LPQA-MATRIX Language",
                "language_pack_builtin_system_title" to "LPQA-MATRIX Builtin",
                "language_pack_import_btn" to "LPQA-MATRIX Import",
            ),
            baseline = baseline,
        )
        LanguagePackRuntime.installOrUpdate(
            context,
            LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zipBytes), baseline).getOrThrow(),
            activate = true,
        )
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = "lpqa-matrix-ru", languagePackFallbackBuiltin = "en") } }
        compose.runOnIdle { LanguagePackAcceptanceActivity.pageMode = "language" }
        compose.waitUntil(15_000) { LanguagePackAcceptanceActivity.visibleResources != null }

        // Preserve automatic/custom modes too. Refuse to mutate a mode we cannot restore.
        val origNight = Regex("""(?m)^Night mode: (yes|no|auto|custom_schedule|custom_bedtime)\s*$""")
            .find(runShell("cmd uimode night"))?.groupValues?.get(1)
            ?: error("Cannot read the original night mode; refusing to change device configuration")
        val origFontScale = runShell("settings get system font_scale").ifBlank { "1.0" }
        val origAccelRot = runShell("settings get system accelerometer_rotation").ifBlank { "1" }
        val origUserRot = runShell("settings get system user_rotation").ifBlank { "0" }

        val results = JSONArray()
        fun rec(name: String, pass: Boolean, detail: String) {
            results.put(JSONObject().put("case", name).put("pass", pass).put("detail", detail))
            writeSuiteResults("extended-config-matrix.json", results)
            android.util.Log.i("LPQA-MATRIX", "$name: $pass $detail")
        }

        data class MatrixCell(val tag: String, val dark: Boolean, val landscape: Boolean, val fontScale: Float)
        val cells = listOf(
            MatrixCell("light-port-1.0", dark = false, landscape = false, fontScale = 1.0f),
            MatrixCell("dark-port-1.3", dark = true, landscape = false, fontScale = 1.3f),
            MatrixCell("dark-land-1.5", dark = true, landscape = true, fontScale = 1.5f),
            MatrixCell("light-land-1.3", dark = false, landscape = true, fontScale = 1.3f),
        )

        try {
            runShell("settings put system accelerometer_rotation 0")
            for (cell in cells) {
                runShell("cmd uimode night ${if (cell.dark) "yes" else "no"}")
                runShell("settings put system font_scale ${cell.fontScale}")
                runShell("settings put system user_rotation ${if (cell.landscape) "1" else "0"}")
                val expectedNight = if (cell.dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                val expectedOrient = if (cell.landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                val settled = runCatching {
                    compose.waitUntil(15_000) {
                        val cfg = LanguagePackAcceptanceActivity.visibleResources?.configuration ?: return@waitUntil false
                        (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == expectedNight &&
                            cfg.orientation == expectedOrient &&
                            abs(cfg.fontScale - cell.fontScale) < 0.05f
                    }
                }.isSuccess
                Thread.sleep(800)
                compose.waitForIdle()
                val res = LanguagePackAcceptanceActivity.visibleResources
                val cfg = res?.configuration
                val actTitle = compose.activity.getString(R.string.setting_page_preferences_language)
                val derivedTitle = app.createConfigurationContext(Configuration(app.resources.configuration))
                    .getString(R.string.setting_page_preferences_language)
                val uiHasTitle = compose.onAllNodesWithText("LPQA-MATRIX Language").fetchSemanticsNodes().isNotEmpty()
                val uiHasImport = runCatching {
                    compose.onNodeWithText("LPQA-MATRIX Import").performScrollTo()
                    true
                }.getOrDefault(false)
                saveScreenshot(output, "matrix-${cell.tag}")
                val pass = settled &&
                    actTitle == "LPQA-MATRIX Language" &&
                    derivedTitle == "LPQA-MATRIX Language" &&
                    uiHasTitle &&
                    uiHasImport
                rec(
                    "matrix-${cell.tag}",
                    pass,
                    "settled=$settled, uiMode=${cfg?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK)}, " +
                        "orient=${cfg?.orientation}, fontScale=${cfg?.fontScale}, actTitle=$actTitle, derived=$derivedTitle, uiImport=$uiHasImport",
                )
            }
        } finally {
            runCatching { runShell("settings put system font_scale ${if (origFontScale == "null") "1.0" else origFontScale}") }
            val nightRestored = runCatching {
                val restored = runShell("cmd uimode night $origNight")
                check(restored.lineSequence().any { it.trim() == "Night mode: $origNight" }) {
                    "Failed to restore night mode $origNight: $restored"
                }
            }
            runCatching { runShell("settings put system user_rotation ${if (origUserRot == "null") "0" else origUserRot}") }
            runCatching { runShell("settings put system accelerometer_rotation ${if (origAccelRot == "null") "1" else origAccelRot}") }
            runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
            LanguagePackRuntime.setActivePack(context, null)
            LanguagePackRuntime.deletePack(context, "lpqa-matrix-ru")
            nightRestored.getOrThrow()
        }
        check((0 until results.length()).all { results.getJSONObject(it).getBoolean("pass") }) {
            "Config matrix failed: $results"
        }
    }

    @Test
    fun backupRestoreAndOAuthFlow() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val store = GlobalContext.get().get<SettingsStore>()
        val backupEngine = GlobalContext.get().get<BackupArchiveEngine>()
        val baseline = LanguagePackRuntime.getBaseline(context)

        val results = JSONArray()
        fun rec(name: String, pass: Boolean, detail: String) {
            results.put(JSONObject().put("case", name).put("pass", pass).put("detail", detail))
            writeSuiteResults("extended-backup-oauth.json", results)
            android.util.Log.i("LPQA-BK-OAUTH", "$name: $pass $detail")
        }

        // 1. Corrupted disk files resilience
        val langDir = File(context.filesDir, FileFolders.LANGUAGE_PACKS).apply { mkdirs() }
        File(langDir, "index.json").writeText("{corrupted-json-without-end")
        LanguagePackRuntime.reloadFromDisk(context)
        val survivedCorruptIndex = LanguagePackRuntime.installedPacks.value.isEmpty() &&
            LanguagePackRuntime.activeSnapshot.value.pack == null
        rec("corrupted-index-json-graceful-fallback", survivedCorruptIndex,
            "installed=${LanguagePackRuntime.installedPacks.value.size}, active=${LanguagePackRuntime.activeSnapshot.value.pack?.id}")

        // 2. Real OAuthLoopbackCallbackServer + real OS-started OAuthCallbackForegroundService
        val oauthPackId = "lpqa-oauth-pack"
        val oauthZip = buildSyntheticZip(
            packId = oauthPackId,
            locale = "ru-RU",
            nativeName = "LPQA OAuth",
            version = 1,
            androidEntries = mapOf(
                "setting_page_preferences_language" to "LPQA-BACKUP Language",
                "oauth_notification_channel_name" to "LPQA-OAUTH Channel",
                "oauth_notification_title" to "LPQA-OAUTH FGS Title",
                "oauth_notification_text" to "LPQA-OAUTH FGS Text",
                "oauth_callback_success_title" to "LPQA-OAUTH Success Title",
                "oauth_callback_success_message" to "LPQA-OAUTH Success Msg",
                "oauth_callback_success_hint" to "LPQA-OAUTH Success Hint",
                "oauth_callback_error_title" to "LPQA-OAUTH Error Title",
                "oauth_callback_invalid_title" to "LPQA-OAUTH Invalid Title",
                "oauth_callback_handled_title" to "LPQA-OAUTH Handled Title",
            ),
            webNamespaces = mapOf(
                "common" to JSONObject().put("loading", "LPQA-WEB Loading"),
                "page" to JSONObject().put("loginTitle", "LPQA-WEB Login"),
            ),
            baseline = baseline,
        )
        LanguagePackRuntime.installOrUpdate(
            context,
            LanguagePackCodec.parseZipPackage(ByteArrayInputStream(oauthZip), baseline).getOrThrow(),
            activate = true,
        )
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = oauthPackId, languagePackFallbackBuiltin = "zh-rTW") } }
        compose.waitUntil(8_000) {
            LanguagePackRuntime.activeSnapshot.value.pack?.id == oauthPackId &&
                LanguagePackRuntime.activeSnapshot.value.fallbackBuiltin == LanguagePackFallback.ZH_TW
        }

        val oauthServer = OAuthLoopbackCallbackServer()
        runBlocking(Dispatchers.IO) {
            val session = oauthServer.openSession(context, expectedState = "lpqa-state-ok")
            try {
                // Verify REAL OS-managed OAuthCallbackForegroundService created localized channel & posted foreground notification
                // (Android 12+ defers non-IMMEDIATE FGS notifications by 10s, so poll up to 13.5s)
                val nm = context.getSystemService(NotificationManager::class.java)
                val channelName = nm.getNotificationChannel("oauth_callback")?.name?.toString()
                var fgsTitle: String? = null
                var fgsText: String? = null
                val fgsDeadline = System.currentTimeMillis() + 13_500
                while (System.currentTimeMillis() < fgsDeadline) {
                    val found = nm.activeNotifications.firstOrNull { it.id == 24_001 }
                    if (found != null) {
                        fgsTitle = found.notification.extras.getString(Notification.EXTRA_TITLE)
                        fgsText = found.notification.extras.getString(Notification.EXTRA_TEXT)
                        break
                    }
                    Thread.sleep(300)
                }
                rec("real-oauth-fgs-notification",
                    channelName == "LPQA-OAUTH Channel" && fgsTitle == "LPQA-OAUTH FGS Title" && fgsText == "LPQA-OAUTH FGS Text",
                    "channel=$channelName, title=$fgsTitle, text=$fgsText")

                fun httpGet(url: String): Pair<Int, String> {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                    }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader()?.readText().orEmpty()
                    conn.disconnect()
                    return code to body
                }

                // Invalid state -> 400 + localized invalid HTML
                val (invalidCode, invalidBody) = httpGet("${session.redirectUri}?state=wrong")
                rec("real-oauth-callback-invalid-html",
                    invalidCode == 400 && invalidBody.contains("LPQA-OAUTH Invalid Title"),
                    "http=$invalidCode, containsTitle=${invalidBody.contains("LPQA-OAUTH Invalid Title")}")

                // Valid callback -> 200 + localized success HTML + OAuthCallback delivered
                val (okCode, okBody) = httpGet("${session.redirectUri}?code=lpqa-auth-42&state=lpqa-state-ok")
                val callbackResult = session.awaitCallback(5.seconds)
                rec("real-oauth-callback-success-html-and-result",
                    okCode == 200 &&
                        okBody.contains("LPQA-OAUTH Success Title") &&
                        okBody.contains("LPQA-OAUTH Success Msg") &&
                        okBody.contains("LPQA-OAUTH Success Hint") &&
                        callbackResult?.code == "lpqa-auth-42" &&
                        callbackResult.state == "lpqa-state-ok",
                    "http=$okCode, callback=$callbackResult")

                // Replay same state -> 409 + localized handled HTML
                val (replayCode, replayBody) = httpGet("${session.redirectUri}?code=lpqa-auth-42&state=lpqa-state-ok")
                rec("real-oauth-callback-replay-html",
                    replayCode == 409 && replayBody.contains("LPQA-OAUTH Handled Title"),
                    "http=$replayCode, containsHandled=${replayBody.contains("LPQA-OAUTH Handled Title")}")
            } finally {
                session.close()
            }

            // Error callback session -> 200 + localized error HTML
            val errSession = oauthServer.openSession(context, expectedState = "lpqa-state-err")
            try {
                val conn = (URL("${errSession.redirectUri}?error=access_denied&state=lpqa-state-err").openConnection() as HttpURLConnection)
                val code = conn.responseCode
                val body = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
                val errCb = errSession.awaitCallback(5.seconds)
                rec("real-oauth-callback-error-html",
                    code == 200 && body.contains("LPQA-OAUTH Error Title") && errCb?.error == "access_denied",
                    "http=$code, error=${errCb?.error}")
            } finally {
                errSession.close()
            }
        }

        // 3. Corrupted active pack JSON resilience (keep index valid, corrupt pack json)
        val backupPackFile = File(langDir, "pack_$oauthPackId.json")
        val savedPackJson = backupPackFile.readText()
        backupPackFile.writeText("{broken-pack-json")
        LanguagePackRuntime.reloadFromDisk(context)
        val fallbackOnCorruptPack = app.getString(R.string.setting_page_preferences_language) != "LPQA-BACKUP Language"
        rec("corrupted-pack-json-graceful-fallback", fallbackOnCorruptPack,
            "title=${app.getString(R.string.setting_page_preferences_language)}")
        backupPackFile.writeText(savedPackJson)
        LanguagePackRuntime.reloadFromDisk(context)

        // 4. Full Backup & Restore Loop (with scope exclusion + live reload + staged DB for cold-start)
        val rawBackupZip = runBlocking {
            backupEngine.prepareBackupFile(items = listOf(BackupItem.DATABASE, BackupItem.FILES))
        }
        // Copy outside cacheDir so createSafetyBackup()'s same-second cache filename never collides with this fixture
        val backupZip = File(output, "lpqa-backup-fixture.zip")
        rawBackupZip.copyTo(backupZip, overwrite = true)
        rawBackupZip.delete()
        try {
            val zipEntries = ZipFile(backupZip).use { zf ->
                zf.entries().asSequence().map { it.name }.toSet()
            }
            val hasLangPackEntries = "${FileFolders.LANGUAGE_PACKS}/index.json" in zipEntries &&
                "${FileFolders.LANGUAGE_PACKS}/pack_$oauthPackId.json" in zipEntries &&
                "${FileFolders.LANGUAGE_PACKS}/pack_$oauthPackId.web.json" in zipEntries
            rec("backup-archive-includes-language-packs", hasLangPackEntries,
                "entries=${zipEntries.filter { it.startsWith("${FileFolders.LANGUAGE_PACKS}/") }}")

            // Wipe language packs & reset settings
            LanguagePackRuntime.deletePack(context, oauthPackId)
            langDir.deleteRecursively()
            runBlocking { store.update { it.copy(activeLanguagePackId = null, languagePackFallbackBuiltin = "en") } }
            LanguagePackRuntime.setFallbackBuiltin(context, LanguagePackFallback.EN)
            LanguagePackRuntime.setActivePack(context, null)
            compose.waitUntil(8_000) { LanguagePackRuntime.installedPacks.value.isEmpty() }

            // Test scope exclusion: excluding PROFILE must NOT restore files/language-packs/
            runBlocking {
                backupEngine.restoreFromBackupFile(
                    backupFile = backupZip,
                    items = listOf(BackupItem.FILES),
                    scopeOverride = BackupScope(excludedFileGroups = setOf(BackupFileGroup.PROFILE)),
                )
            }
            val excludedSkippedFiles = !File(langDir, "pack_$oauthPackId.json").exists()
            rec("backup-restore-profile-exclusion-skips-packs", excludedSkippedFiles,
                "packFileExists=${File(langDir, "pack_$oauthPackId.json").exists()}")

            // Now run full restore (DATABASE + FILES) without exclusion
            runBlocking {
                backupEngine.restoreFromBackupFile(
                    backupFile = backupZip,
                    items = listOf(BackupItem.DATABASE, BackupItem.FILES),
                )
            }
            compose.waitUntil(10_000) {
                LanguagePackRuntime.installedPacks.value.any { it.id == oauthPackId } &&
                    LanguagePackRuntime.activeSnapshot.value.pack?.id == oauthPackId &&
                    LanguagePackRuntime.activeSnapshot.value.fallbackBuiltin == LanguagePackFallback.ZH_TW
            }
            val restoredTitle = app.getString(R.string.setting_page_preferences_language)
            val restoredWeb = LanguagePackRuntime.loadWebNamespaces(context, oauthPackId)
            rec("backup-restore-immediate-reload",
                restoredTitle == "LPQA-BACKUP Language" &&
                    LanguagePackRuntime.activeSnapshot.value.fallbackBuiltin == LanguagePackFallback.ZH_TW &&
                    restoredWeb?.containsKey("common") == true,
                "title=$restoredTitle, fallback=${LanguagePackRuntime.activeSnapshot.value.fallbackBuiltin}, webNs=${restoredWeb?.keys}")
        } finally {
            backupZip.delete()
        }
        check((0 until results.length()).all { results.getJSONObject(it).getBoolean("pass") }) {
            "Backup/OAuth checks failed: $results"
        }
    }

    @Test
    fun verifyBackupColdStart() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        compose.waitUntil(20_000) { LanguagePackAcceptanceActivity.visibleResources != null }
        Thread.sleep(1500)
        val store = GlobalContext.get().get<SettingsStore>()
        val snap = LanguagePackRuntime.activeSnapshot.value
        val title = app.getString(R.string.setting_page_preferences_language)
        val web = LanguagePackRuntime.loadWebNamespaces(context, "lpqa-oauth-pack")
        val pass = snap.pack?.id == "lpqa-oauth-pack" &&
            store.settingsFlow.value.activeLanguagePackId == "lpqa-oauth-pack" &&
            snap.fallbackBuiltin == LanguagePackFallback.ZH_TW &&
            title == "LPQA-BACKUP Language" &&
            web?.containsKey("common") == true
        val report = JSONObject()
            .put("case", "backup-restore-cold-start")
            .put("pass", pass)
            .put("runtimeActive", snap.pack?.id ?: JSONObject.NULL)
            .put("settingsActive", store.settingsFlow.value.activeLanguagePackId ?: JSONObject.NULL)
            .put("fallback", snap.fallbackBuiltin.code)
            .put("title", title)
            .put("webNamespaces", web?.keys?.toList()?.toString() ?: "null")
        File(output, "extended-backup-cold-start.json").writeText(report.toString(2))
        saveScreenshot(output, "backup-cold-start")
        // Clean up active selection after verification
        runBlocking { store.update { it.copy(activeLanguagePackId = null, languagePackFallbackBuiltin = "en") } }
        LanguagePackRuntime.setFallbackBuiltin(context, LanguagePackFallback.EN)
        LanguagePackRuntime.setActivePack(context, null)
        check(pass) { "Backup restore cold-start failed: $report" }
    }

    @Test
    fun holdWebServerForBrowser() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val store = GlobalContext.get().get<SettingsStore>()
        val baseline = LanguagePackRuntime.getBaseline(context)
        val stopFlag = File(output, "web-server-stop").apply { delete() }
        val readyFlag = File(output, "web-server-ready.json").apply { delete() }

        // Prefer the real Russian community pack if available in Downloads, else build a full web fixture
        val downloadRu = File("/sdcard/Download/ru-ru-community.rikkalang.zip")
        val preview = if (downloadRu.isFile && downloadRu.canRead()) {
            downloadRu.inputStream().use { LanguagePackCodec.parseZipPackage(it, baseline).getOrThrow() }
        } else {
            val bytes = buildSyntheticZip(
                packId = "ru-ru-webqa",
                locale = "ru-RU",
                nativeName = "Русский (WebQA)",
                version = 1,
                androidEntries = mapOf("setting_page_preferences_language" to "Язык"),
                webNamespaces = mapOf(
                    "common" to JSONObject().put("loading", "Загрузка...").put("cancel", "Отмена"),
                    "input" to JSONObject().put("placeholder", "Введите сообщение..."),
                    "markdown" to JSONObject().put("copy", "Копировать"),
                    "message" to JSONObject().put("assistant", "Ассистент"),
                    "page" to JSONObject()
                        .put("authTitle", "Требуется вход")
                        .put("authDescription", "Введите пароль доступа веб-сервера")
                        .put("authPasswordPlaceholder", "Пароль доступа")
                        .put("authSubmit", "Войти")
                        .put("newChat", "Новый чат"),
                ),
                baseline = baseline,
            )
            LanguagePackCodec.parseZipPackage(ByteArrayInputStream(bytes), baseline).getOrThrow()
        }

        val installed = LanguagePackRuntime.installOrUpdate(context, preview, activate = true)
        val password = "lpqa-web-password-2026"
        val port = 18080
        runBlocking {
            store.update {
                it.copy(
                    init = false,
                    activeLanguagePackId = installed.id,
                    webServerJwtEnabled = true,
                    webServerAccessPassword = password,
                    webServerLocalhostOnly = true,
                    webServerPort = port,
                )
            }
        }
        val webManager = GlobalContext.get().get<WebServerManager>()
        webManager.start(port = port, localhostOnly = true)
        try {
            compose.waitUntil(20_000) { webManager.state.value.isRunning || webManager.state.value.error != null }
            val state = webManager.state.value
            check(state.isRunning) { "WebServerManager failed to start: ${state.error}" }
            readyFlag.writeText(
                JSONObject()
                    .put("port", state.port)
                    .put("password", password)
                    .put("packId", installed.id)
                    .put("locale", installed.locale)
                    .put("nativeName", installed.nativeName)
                    .put("webNamespaceCount", installed.webNamespaceCount)
                    .toString(2),
            )
            val deadline = System.currentTimeMillis() + 180_000L
            while (System.currentTimeMillis() < deadline && !stopFlag.exists()) {
                Thread.sleep(500)
            }
        } finally {
            webManager.stop()
            readyFlag.delete()
            stopFlag.delete()
            runBlocking { store.update { it.copy(activeLanguagePackId = null) } }
            LanguagePackRuntime.setActivePack(context, null)
        }
    }
}

@RunWith(AndroidJUnit4::class)
class LanguagePackSafeModeAcceptanceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val app get() = context.applicationContext as RikkaHubApp
    private val output get() = File(context.filesDir, "language-pack-acceptance").apply { mkdirs() }

    @Test
    fun seedSafeModeBadPack() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(runBlocking { app.awaitBootReady(40_000) })
        val baseline = LanguagePackRuntime.getBaseline(context)
        val store = GlobalContext.get().get<SettingsStore>()
        val zipBytes = buildSyntheticZip(
            packId = "lpqa-bad-pack",
            locale = "ru-RU",
            nativeName = "LPQA Bad Pack",
            version = 1,
            androidEntries = mapOf(
                "setting_page_preferences_language" to "LPQA-BAD Language",
                "safe_mode_title" to "LPQA-BAD SafeMode",
                "safe_mode_reset_language_pack" to "LPQA-BAD Reset",
            ),
            baseline = baseline,
        )
        LanguagePackRuntime.installOrUpdate(
            context,
            LanguagePackCodec.parseZipPackage(ByteArrayInputStream(zipBytes), baseline).getOrThrow(),
            activate = true,
        )
        runBlocking { store.update { it.copy(init = false, activeLanguagePackId = "lpqa-bad-pack", languagePackFallbackBuiltin = "en") } }
        compose.waitUntil(8_000) {
            LanguagePackRuntime.activeSnapshot.value.pack?.id == "lpqa-bad-pack" &&
                store.settingsFlow.value.activeLanguagePackId == "lpqa-bad-pack"
        }
        // Write real CrashHandler marker so next cold start enters SafeModeActivity
        context.getSharedPreferences("crash_handler", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("crashed", true)
            .putString("stacktrace", "Thread: main\njava.lang.RuntimeException: LPQA simulated bad-pack crash")
            .commit()
        File(output, "safemode-seed.json").writeText(
            JSONObject()
                .put("active", LanguagePackRuntime.activeSnapshot.value.pack?.id)
                .put("crashedFlag", true)
                .toString(2),
        )
    }

    @Test
    fun verifySafeModeEscape() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(app.crashRecoveryPending) { "Expected crashRecoveryPending=true on SafeMode cold start" }
        val scenario = ActivityScenario.launch<RouteActivity>(
            Intent(context, RouteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val results = JSONArray()
        fun rec(name: String, pass: Boolean, detail: String) {
            results.put(JSONObject().put("case", name).put("pass", pass).put("detail", detail))
            File(output, "extended-safemode.json").writeText(results.toString(2))
            android.util.Log.i("LPQA-SAFE", "$name: $pass $detail")
        }
        try {
            // SafeModeActivity must render in built-in resources, NOT "LPQA-BAD SafeMode"
            val rawRes = context.createConfigurationContext(Configuration(context.resources.configuration)).resources
            // Use unwrapped base context resources for expected built-in labels
            val resetLabel = run {
                val baseCtx = app.baseContext
                baseCtx.resources.getString(R.string.safe_mode_reset_language_pack)
            }
            val resetDoneLabel = app.baseContext.resources.getString(R.string.safe_mode_reset_language_pack_done)
            val safeTitleLabel = app.baseContext.resources.getString(R.string.safe_mode_title)
            val enterAppLabel = app.baseContext.resources.getString(R.string.safe_mode_enter_app)

            compose.waitUntil(15_000) {
                runCatching { compose.onAllNodesWithText(resetLabel).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            saveScreenshot(output, "safemode-before-reset")
            val renderedBuiltin = compose.onAllNodesWithText(safeTitleLabel).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("LPQA-BAD SafeMode").fetchSemanticsNodes().isEmpty()
            rec("safemode-renders-builtin-not-bad-pack", renderedBuiltin,
                "expectedTitle=$safeTitleLabel, resetLabel=$resetLabel")

            // Click "Reset external language pack"
            compose.onNodeWithText(resetLabel).performScrollTo().performClick()
            compose.waitUntil(10_000) {
                runCatching { compose.onAllNodesWithText(resetDoneLabel).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            saveScreenshot(output, "safemode-after-reset")
            rec("safemode-reset-button-clears-pref-and-runtime",
                LanguagePackStore.readActivePackId(context) == null &&
                    LanguagePackRuntime.activeSnapshot.value.pack == null,
                "pref=${LanguagePackStore.readActivePackId(context)}, runtime=${LanguagePackRuntime.activeSnapshot.value.pack?.id}")

            // Click "Enter App" -> resumes normal startup, consumes safe mode reset, clears DataStore!
            compose.onNodeWithText(enterAppLabel).performScrollTo().performClick()
            val booted = runBlocking { app.awaitBootReady(40_000) }
            Thread.sleep(2000)
            val store = GlobalContext.get().get<SettingsStore>()
            val escapedCleanly = booted &&
                !app.crashRecoveryPending &&
                LanguagePackRuntime.activeSnapshot.value.pack == null &&
                store.settingsFlow.value.activeLanguagePackId == null &&
                app.getString(R.string.setting_page_preferences_language) != "LPQA-BAD Language"
            rec("safemode-enter-app-clears-datastore-without-race", escapedCleanly,
                "booted=$booted, runtime=${LanguagePackRuntime.activeSnapshot.value.pack?.id}, settings=${store.settingsFlow.value.activeLanguagePackId}")
        } finally {
            scenario.close()
        }
        check((0 until results.length()).all { results.getJSONObject(it).getBoolean("pass") }) {
            "SafeMode escape checks failed: $results"
        }
    }

    @Test
    fun verifyPostSafeModeColdStart() {
        check(context.packageName == ACCEPTANCE_PKG)
        check(!app.crashRecoveryPending) { "crashRecoveryPending should be false after SafeMode exit" }
        check(runBlocking { app.awaitBootReady(40_000) })
        Thread.sleep(1500)
        val store = GlobalContext.get().get<SettingsStore>()
        val title = app.getString(R.string.setting_page_preferences_language)
        val pass = LanguagePackRuntime.activeSnapshot.value.pack == null &&
            store.settingsFlow.value.activeLanguagePackId == null &&
            title != "LPQA-BAD Language"
        val report = JSONObject()
            .put("case", "safemode-post-cold-start")
            .put("pass", pass)
            .put("runtimeActive", LanguagePackRuntime.activeSnapshot.value.pack?.id ?: JSONObject.NULL)
            .put("settingsActive", store.settingsFlow.value.activeLanguagePackId ?: JSONObject.NULL)
            .put("title", title)
        File(output, "extended-safemode-cold-start.json").writeText(report.toString(2))
        LanguagePackRuntime.deletePack(context, "lpqa-bad-pack")
        check(pass) { "Post-SafeMode cold start failed: $report" }
    }
}
