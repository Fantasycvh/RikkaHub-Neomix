package app.androidrik.rikkahub.data.search

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.ai.tools.executeSearchImageToolCall
import app.androidrik.rikkahub.di.IMAGE_OKHTTP_QUALIFIER
import app.androidrik.rikkahub.ui.components.crop.ImageRegionPickerDialog
import app.androidrik.rikkahub.ui.components.search.ImageSearchSheet
import app.androidrik.rikkahub.ui.components.ui.ImagePreviewDialog
import app.androidrik.rikkahub.ui.components.ui.LocalChatImageSearch
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.ColorMode
import app.androidrik.rikkahub.ui.theme.RikkahubTheme
import app.androidrik.search.ImageSearchRegion
import app.androidrik.search.ImageSearchType
import app.androidrik.search.SearchCommonOptions
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchServiceOptions
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.UUID
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

private const val TAG = "DeepSeekImageSearchTest"

/**
 * DeepSeek 图片搜索真实设备端到端回归测试（在隔离包 `app.androidrik.rikkahub.nativeverification.debug` 运行）：
 *
 * 1. Real Android `MediaStore` (`content://`) + EXIF 90° 旋转竖屏图片解码、摆正、像素象限坐标对齐 & 无前缀 Base64 编码；
 * 2. `ImageRegionPickerDialog` 在 EXIF 旋转 `content://` 竖屏原图上的真实手势拖拽框选；
 * 3. Live DeepSeek Search API：以文搜图 (`text_to_image`) + `SearchImageCache` 落盘与双 URL 命中 + `image_to_image`（外链 URL + 框选、EXIF 旋转相册 `content://` Base64 + 框选 + 辅助文案）+ `cache.clear()`；
 * 4. Live `search_image` AI 工具端到端（`image_id = "latest"` 解析本地文件并验证 JSON 无本地路径泄露）；
 * 5. Live Compose UI 端到端：`ImagePreviewDialog` -> `ImageSearchSheet` -> `ImageRegionPickerDialog` 框选 -> 实时 API 搜图 -> 「带入对话」。
 *
 * 临时 API Key 仅通过 instrumentation `-e deepseekApiKey <key>` 注入，绝不落盘、绝不打印到日志。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalEncodingApi::class)
@RunWith(AndroidJUnit4::class)
class DeepSeekImageSearchDeviceAcceptanceTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<SketchTestHostActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private lateinit var tempRoot: File
    private lateinit var tempFilesDir: File
    private lateinit var tempCacheDir: File
    private lateinit var isolatedFilesContext: Context
    private lateinit var okHttpClient: OkHttpClient
    private val insertedMediaUris = mutableListOf<Uri>()

    @Before
    fun setUp() {
        check(
            context.packageName in setOf(
                "app.androidrik.rikkahub.nativeverification.debug",
                "app.androidrik.rikkahub.refactorverification.debug",
            ),
        ) {
            "Must run under -PnativeIsolatedTests=true isolated package, got ${context.packageName}"
        }
        val booted = runBlocking {
            (context.applicationContext as RikkaHubApp).awaitBootReady(30_000)
        }
        check(booted) { "RikkaHubApp boot timed out" }

        tempRoot = File(context.cacheDir, "deepseek-image-search-device-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        tempFilesDir = File(tempRoot, "files").apply { mkdirs() }
        tempCacheDir = File(tempRoot, "cache").apply { mkdirs() }
        isolatedFilesContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = tempFilesDir
            override fun getCacheDir(): File = tempCacheDir
        }
        okHttpClient = GlobalContext.get().get(IMAGE_OKHTTP_QUALIFIER)
    }

    @After
    fun tearDown() {
        insertedMediaUris.forEach { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
        insertedMediaUris.clear()
        runCatching { tempRoot.deleteRecursively() }
    }

    @Test
    fun mediaStoreContentUri_exifRotatedPortrait_encodesUprightWithoutDataPrefix() = runBlocking {
        val rawBitmap = createFourQuadrantLandscapeBitmap(width = 600, height = 400)
        val contentUri = insertJpegWithExifOrientation(
            rawBitmap = rawBitmap,
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
            filePrefix = "quadrant_exif90",
        )
        rawBitmap.recycle()

        val encoded = ImageSearchEncoder.encodeForSearch(context, contentUri.toString())
        assertTrue("Encoding content:// URI failed: ${encoded.exceptionOrNull()}", encoded.isSuccess)
        val base64 = encoded.getOrThrow()

        assertFalse("Base64 must not contain data: prefix", base64.startsWith("data:", ignoreCase = true))
        assertFalse("Base64 must not contain newlines or whitespace", base64.any { it.isWhitespace() })

        val decodedBytes = Base64.Default.decode(base64)
        assertTrue("Encoded JPEG must be <= 4 MiB, was ${decodedBytes.size}", decodedBytes.size <= 4 * 1024 * 1024)

        val exifAfter = ExifInterface(decodedBytes.inputStream())
        assertEquals("Re-encoded output must be upright (0 deg)", 0, exifAfter.rotationDegrees)

        val decodedBitmap = requireNotNull(
            BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size),
        ) { "Encoded output must decode as a valid image" }
        try {
            assertEquals("Upright portrait width expected", 400, decodedBitmap.width)
            assertEquals("Upright portrait height expected", 600, decodedBitmap.height)

            // Raw 600x400: TL=RED, TR=GREEN, BL=BLUE, BR=YELLOW
            // After 90 deg CW rotation -> 400x600: TL=BLUE, TR=RED, BL=YELLOW, BR=GREEN
            assertCloseColor("Upright Top-Left", Color.BLUE, decodedBitmap.getPixel(100, 150))
            assertCloseColor("Upright Top-Right", Color.RED, decodedBitmap.getPixel(300, 150))
            assertCloseColor("Upright Bottom-Left", Color.YELLOW, decodedBitmap.getPixel(100, 450))
            assertCloseColor("Upright Bottom-Right", Color.GREEN, decodedBitmap.getPixel(300, 450))
        } finally {
            decodedBitmap.recycle()
        }

        // Verify tiny image rejection (< 10 px) on real Android Bitmap/File path
        val tinyFile = File(tempRoot, "tiny_8x8.png")
        val tiny = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            tinyFile.outputStream().use { tiny.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            tiny.recycle()
        }
        val tinyResult = ImageSearchEncoder.encodeForSearch(context, tinyFile.absolutePath)
        assertTrue("Tiny 8x8 image must fail validation", tinyResult.isFailure)
        assertTrue(
            "Error message should mention 10px floor: ${tinyResult.exceptionOrNull()?.message}",
            tinyResult.exceptionOrNull()?.message.orEmpty().contains("10"),
        )
    }

    @Test
    fun imageRegionPickerDialog_exifRotatedPortrait_dragHandleReturnsAlignedSubRegion() {
        val rawBitmap = createFourQuadrantLandscapeBitmap(width = 600, height = 400)
        val contentUri = insertJpegWithExifOrientation(
            rawBitmap = rawBitmap,
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
            filePrefix = "picker_exif90",
        )
        rawBitmap.recycle()

        var confirmedRegion: ImageSearchRegion? = null
        var dismissed = false

        composeRule.setContent {
            RikkahubTheme(ColorMode.LIGHT) {
                val toaster = rememberToasterState()
                CompositionLocalProvider(LocalToaster provides toaster) {
                    ImageRegionPickerDialog(
                        image = contentUri,
                        onDismiss = { dismissed = true },
                        onConfirm = { confirmedRegion = it },
                    )
                }
            }
        }

        val okDesc = context.getString(android.R.string.ok)
        val resetDesc = context.getString(R.string.image_crop_reset)
        val pickerTitle = context.getString(R.string.image_region_picker_title)

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(isDialog() and hasAnyDescendant(hasText(pickerTitle)))
                .fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(isEnabled() and androidx.compose.ui.test.hasContentDescription(okDesc))
                    .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(resetDesc).assertIsNotEnabled()

        dragTopLeftHandleOnActiveRegionPicker(aspectRatio = 400f / 600f)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithContentDescription(resetDesc).assertIsEnabled()
                true
            }.getOrDefault(false)
        }

        composeRule.onNodeWithContentDescription(okDesc).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { confirmedRegion != null }

        val region = requireNotNull(confirmedRegion)
        Log.i(TAG, "ImageRegionPickerDialog confirmed region=$region")
        assertFalse("Picker should not invoke onDismiss when confirmed", dismissed)
        assertTrue("Expected xMin >= 0, got ${region.xMin}", region.xMin >= 0.0)
        assertTrue("Expected yMin >= 0, got ${region.yMin}", region.yMin >= 0.0)
        assertTrue("Expected xMax <= 1, got ${region.xMax}", region.xMax <= 1.0)
        assertTrue("Expected yMax <= 1, got ${region.yMax}", region.yMax <= 1.0)
        assertTrue("Expected xMin < xMax, got $region", region.xMin < region.xMax)
        assertTrue("Expected yMin < yMax, got $region", region.yMin < region.yMax)
        assertTrue(
            "Dragging TopLeft inward should narrow region away from (0,0), got $region",
            region.xMin > 0.08 && region.yMin > 0.08,
        )
    }

    @Test
    fun liveDeepSeekApi_textToImage_localCache_and_imageToImageUrlAndExifBase64WithRegion() = runBlocking {
        val apiKey = requireLiveApiKey()
        val cache = SearchImageCache(
            filesDir = tempFilesDir,
            cacheDir = tempCacheDir,
            okHttpClient = okHttpClient,
        )
        val executor = SearchImageExecutor(
            context = context,
            cache = cache,
            appScope = null, // synchronous caching during test verification
        )
        val options = SearchServiceOptions.DeepSeekOptions(
            apiKey = apiKey,
            cacheResultImages = true,
        )

        // 3a: text_to_image + local cache
        val textResult = executor.execute(
            options = options,
            commonOptions = SearchCommonOptions(resultSize = 5),
            request = ImageSearchExecutionRequest(
                type = ImageSearchType.TEXT_TO_IMAGE,
                query = "故宫太和殿",
            ),
        ).getOrThrow()

        Log.i(
            TAG,
            "text_to_image success: items=${textResult.items.size}, images=${textResult.images.size}, " +
                "firstHasThumb=${textResult.items.firstOrNull()?.image?.thumbnailUrl != null}, " +
                "firstHasOrigin=${textResult.items.firstOrNull()?.image?.originUrl != null}",
        )
        assertTrue("text_to_image items should not be empty", textResult.items.isNotEmpty())
        assertTrue("text_to_image images list should not be empty", textResult.images.isNotEmpty())
        val firstWithImage = textResult.items.firstOrNull {
            !it.image?.url.isNullOrBlank()
        } ?: error("Expected at least one text_to_image item with image.url")
        assertTrue("Result title should be non-blank", firstWithImage.title.isNotBlank())
        assertTrue("Result source url should start with http", firstWithImage.url.startsWith("http"))
        val liveTempUrl = requireNotNull(firstWithImage.image?.url)
        val liveThumbUrl = firstWithImage.image?.thumbnailUrl

        val statsAfterCache = cache.stats()
        Log.i(TAG, "cache stats after text_to_image: files=${statsAfterCache.fileCount}, bytes=${statsAfterCache.totalBytes}")
        assertTrue("cacheResultImages=true should persist files locally", statsAfterCache.fileCount > 0)
        val cachedFile = cache.resolveLocalFile(liveTempUrl)
            ?: textResult.items.firstNotNullOfOrNull { item ->
                item.image?.url?.let { cache.resolveLocalFile(it) }
            }
            ?: error("Expected at least one cached local image file")
        assertTrue("Cached file must be readable & non-empty", cachedFile.isFile && cachedFile.length() > 0L)

        val resolvedViaTwoUrls = resolveCachedSearchImage(
            context = isolatedFilesContext,
            primaryUrl = liveThumbUrl ?: "https://example.invalid/thumb-expired.jpg",
            fallbackUrl = liveTempUrl,
        )
        assertTrue(
            "2-URL lookup should hit cached local file:// even via thumbnail primary URL, got $resolvedViaTwoUrls",
            resolvedViaTwoUrls?.startsWith("file://") == true,
        )

        // Ensure real photo bitmap is decodable for step 3c before clearing cache
        val realPhotoBytes = cachedFile.readBytes()
        val uprightRealBitmap = requireNotNull(
            BitmapFactory.decodeByteArray(realPhotoBytes, 0, realPhotoBytes.size),
        ) { "Cached DeepSeek image file should decode on device" }

        // 3b: image_to_image using remote URL + region + auxiliary query
        val urlCandidates = listOfNotNull(
            liveTempUrl,
            firstWithImage.image?.originUrl?.takeIf { it.startsWith("http") },
            firstWithImage.image?.thumbnailUrl?.takeIf { it.startsWith("http") },
        ).distinct()
        var urlSearchSucceeded = false
        var lastUrlError: Throwable? = null
        for (candidateUrl in urlCandidates) {
            val urlRes = executor.execute(
                options = options.copy(cacheResultImages = false),
                commonOptions = SearchCommonOptions(resultSize = 4),
                request = ImageSearchExecutionRequest(
                    type = ImageSearchType.IMAGE_TO_IMAGE,
                    query = "建筑",
                    image = ImageSearchQueryImage.Url(candidateUrl),
                    region = ImageSearchRegion(0.1, 0.1, 0.9, 0.9),
                ),
            )
            if (urlRes.isSuccess && urlRes.getOrThrow().items.isNotEmpty()) {
                Log.i(TAG, "image_to_image via URL succeeded with candidate host=${Uri.parse(candidateUrl).host}, items=${urlRes.getOrThrow().items.size}")
                urlSearchSucceeded = true
                break
            }
            lastUrlError = urlRes.exceptionOrNull() ?: IllegalStateException("Empty items for URL candidate")
            Log.w(TAG, "image_to_image URL candidate failed: ${lastUrlError?.message}")
        }
        assertTrue("image_to_image via URL failed across $urlCandidates: ${lastUrlError?.message}", urlSearchSucceeded)

        // 3c: image_to_image using EXIF-90°-rotated MediaStore content:// real photo -> Base64 + region + query
        val counterRotated = rotateBitmap(uprightRealBitmap, -90f)
        uprightRealBitmap.recycle()
        val galleryUri = insertJpegWithExifOrientation(
            rawBitmap = counterRotated,
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
            filePrefix = "real_photo_exif90",
        )
        counterRotated.recycle()

        val base64Result = executor.execute(
            options = options.copy(cacheResultImages = false),
            commonOptions = SearchCommonOptions(resultSize = 5),
            request = ImageSearchExecutionRequest(
                type = ImageSearchType.IMAGE_TO_IMAGE,
                query = "故宫",
                image = ImageSearchQueryImage.LocalSource(galleryUri.toString()),
                region = ImageSearchRegion(0.05, 0.05, 0.95, 0.95),
            ),
        ).getOrThrow()
        Log.i(TAG, "image_to_image via EXIF content:// Base64 + region succeeded: items=${base64Result.items.size}")
        assertTrue("image_to_image Base64 + region should return items", base64Result.items.isNotEmpty())

        // 3d: cache.clear()
        cache.clear()
        assertEquals(0, cache.stats().fileCount)
        assertNull(cache.resolveLocalFile(liveTempUrl))
    }

    @Test
    fun liveDeepSeekApi_searchImageTool_resolvesLocalLatestWithoutLeakingPaths() = runBlocking {
        val apiKey = requireLiveApiKey()
        val cache = SearchImageCache(
            filesDir = tempFilesDir,
            cacheDir = tempCacheDir,
            okHttpClient = okHttpClient,
        )
        val executor = SearchImageExecutor(
            context = context,
            cache = cache,
            appScope = null,
        )
        val options = SearchServiceOptions.DeepSeekOptions(
            apiKey = apiKey,
            cacheResultImages = false,
        )
        val localPhoto = fetchRealSamplePhotoFile(executor, options, cache)

        val parts = executeSearchImageToolCall(
            args = buildJsonObject {
                put("mode", "image_to_image")
                put("image_id", "latest")
                put("query", "故宫")
                put("region", buildJsonObject {
                    put("x_min", 0.1)
                    put("y_min", 0.1)
                    put("x_max", 0.9)
                    put("y_max", 0.9)
                })
            },
            options = options,
            commonOptions = SearchCommonOptions(resultSize = 4),
            imageReferences = mapOf("img_1" to localPhoto.absolutePath),
            runImageSearch = { opts, common, req ->
                executor.execute(opts, common, req)
            },
        )

        assertEquals(1, parts.size)
        val rawJson = (parts.single() as UIMessagePart.Text).text
        assertFalse("Tool JSON must not leak tempRoot path", rawJson.contains(tempRoot.absolutePath))
        assertFalse("Tool JSON must not leak app filesDir path", rawJson.contains(context.filesDir.absolutePath))
        assertFalse("Tool JSON must not leak file:// URI", rawJson.contains("file://"))
        assertFalse("Tool JSON must not leak content:// URI", rawJson.contains("content://"))
        assertFalse("Tool JSON must not leak search_image_cache", rawJson.contains("search_image_cache"))

        val parsed = Json.parseToJsonElement(rawJson).jsonObject
        assertEquals("image_to_image", parsed["mode"]?.jsonPrimitive?.content)
        val items = parsed["items"]?.jsonArray.orEmpty()
        val images = parsed["images"]?.jsonArray.orEmpty()
        Log.i(TAG, "search_image tool payload items=${items.size}, images=${images.size}")
        assertTrue("Tool items should not be empty", items.isNotEmpty())
        assertTrue("Tool images should not be empty", images.isNotEmpty())
    }

    @Test
    fun liveDeepSeekUi_previewDialogToImageSearchSheet_regionPickAndInsertToChat() {
        val apiKey = requireLiveApiKey()
        val cache = SearchImageCache(
            filesDir = tempFilesDir,
            cacheDir = tempCacheDir,
            okHttpClient = okHttpClient,
        )
        val executor = SearchImageExecutor(
            context = context,
            cache = cache,
            appScope = null,
        )
        val options = SearchServiceOptions.DeepSeekOptions(
            apiKey = apiKey,
            cacheResultImages = false,
        )
        val localPhoto = runBlocking { fetchRealSamplePhotoFile(executor, options, cache) }
        val photoBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localPhoto.absolutePath, photoBounds)
        val photoRatio = photoBounds.outWidth.toFloat() / photoBounds.outHeight.toFloat()
        val photoUriString = Uri.fromFile(localPhoto).toString()

        var previewOpen by mutableStateOf(true)
        var sheetImageUrl by mutableStateOf<String?>(null)
        var insertedText by mutableStateOf<String?>(null)

        composeRule.setContent {
            RikkahubTheme(ColorMode.LIGHT) {
                val toaster = rememberToasterState()
                CompositionLocalProvider(
                    LocalToaster provides toaster,
                    LocalChatImageSearch provides { target -> sheetImageUrl = target },
                ) {
                    if (previewOpen) {
                        ImagePreviewDialog(
                            images = listOf(photoUriString),
                            onDismissRequest = { previewOpen = false },
                        )
                    }
                    sheetImageUrl?.let { target ->
                        ImageSearchSheet(
                            initialImageUrl = target,
                            deepSeekOptions = options,
                            commonOptions = SearchCommonOptions(resultSize = 4),
                            onInsertIntoChat = { insertedText = it },
                            onDismiss = { sheetImageUrl = null },
                            executor = executor,
                        )
                    }
                }
            }
        }

        val sheetTitle = context.getString(R.string.image_search_sheet_title)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasContentDescription(sheetTitle))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(sheetTitle).performClick()

        val selectRegionText = context.getString(R.string.image_search_select_region)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            !previewOpen &&
                composeRule.onAllNodesWithText(selectRegionText).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText(selectRegionText).performClick()

        val pickerTitle = context.getString(R.string.image_region_picker_title)
        val okDesc = context.getString(android.R.string.ok)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(isDialog() and hasAnyDescendant(hasText(pickerTitle)))
                .fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(isEnabled() and androidx.compose.ui.test.hasContentDescription(okDesc))
                    .fetchSemanticsNodes().isNotEmpty()
        }

        dragTopLeftHandleOnActiveRegionPicker(aspectRatio = photoRatio)
        composeRule.onNodeWithContentDescription(okDesc).performClick()

        val fullRegionText = context.getString(R.string.image_search_region_full)
        val activePrefix = context.getString(R.string.image_search_region_active, 99, 99)
            .substringBefore("（")
            .substringBefore("(")
            .trim()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(fullRegionText).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText(activePrefix, substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNode(hasSetTextAction()).performTextInput("故宫")
        val searchBtnText = context.getString(R.string.image_search_run)
        composeRule.onNodeWithText(searchBtnText).performScrollTo().performClick()

        val insertBtnText = context.getString(R.string.image_search_insert_to_chat)
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(insertBtnText).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onAllNodesWithText(insertBtnText).onFirst().performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { insertedText != null }

        val captured = requireNotNull(insertedText)
        Log.i(TAG, "ImageSearchSheet inserted length=${captured.length}")
        assertTrue("Inserted text must start with [搜图结果]: $captured", captured.startsWith("[搜图结果] "))
        assertTrue("Inserted text must include 来源：", captured.contains("来源："))
        assertTrue("Inserted text must include 图片：", captured.contains("图片："))
    }

    private fun requireLiveApiKey(): String {
        val key = InstrumentationRegistry.getArguments().getString("deepseekApiKey").orEmpty().trim()
        Assume.assumeTrue("Pass -e deepseekApiKey <key> to run live DeepSeek Search API tests", key.isNotBlank())
        return key
    }

    private suspend fun fetchRealSamplePhotoFile(
        executor: SearchImageExecutor,
        options: SearchServiceOptions.DeepSeekOptions,
        cache: SearchImageCache,
    ): File {
        val result = executor.execute(
            options = options.copy(cacheResultImages = false),
            commonOptions = SearchCommonOptions(resultSize = 5),
            request = ImageSearchExecutionRequest(
                type = ImageSearchType.TEXT_TO_IMAGE,
                query = "故宫太和殿",
            ),
        ).getOrThrow()
        val url = result.items.firstNotNullOfOrNull { item ->
            item.image?.url?.takeIf { it.startsWith("http") }
                ?: item.image?.thumbnailUrl?.takeIf { it.startsWith("http") }
        } ?: error("text_to_image returned no downloadable image URL")
        return cache.getOrDownloadTempFile(url).getOrThrow()
    }

    private fun dragTopLeftHandleOnActiveRegionPicker(aspectRatio: Float) {
        val cropperInteraction = composeRule.onNodeWithTag("image_region_picker_cropper")
        val cropBounds = cropperInteraction.fetchSemanticsNode().boundsInRoot
        val padPx = with(composeRule.density) { 24.dp.toPx() }
        val areaW = (cropBounds.width - padPx * 2f).coerceAtLeast(100f)
        val areaH = (cropBounds.height - padPx * 2f).coerceAtLeast(100f)
        val frameW = minOf(areaW, areaH * aspectRatio)
        val frameH = frameW / aspectRatio
        val localCenterX = cropBounds.width / 2f
        val localCenterY = cropBounds.height / 2f

        val startLocal = Offset(localCenterX - frameW / 2f, localCenterY - frameH / 2f)
        val endLocal = Offset(startLocal.x + frameW * 0.25f, startLocal.y + frameH * 0.25f)

        cropperInteraction.performTouchInput {
            down(startLocal)
            val steps = 12
            for (step in 1..steps) {
                val fraction = step / steps.toFloat()
                advanceEventTime(16)
                moveTo(
                    Offset(
                        x = lerp(startLocal.x, endLocal.x, fraction),
                        y = lerp(startLocal.y, endLocal.y, fraction),
                    ),
                )
            }
            advanceEventTime(32)
            up()
        }
    }

    private fun insertJpegWithExifOrientation(
        rawBitmap: Bitmap,
        orientation: Int,
        filePrefix: String,
    ): Uri {
        val tempJpeg = File(tempRoot, "$filePrefix-${UUID.randomUUID()}.jpg")
        tempJpeg.outputStream().use { out ->
            check(rawBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                "Failed to compress JPEG sample"
            }
        }
        val exif = ExifInterface(tempJpeg)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        exif.saveAttributes()

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${filePrefix}_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RikkaHubTest")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = requireNotNull(
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values),
        ) { "MediaStore insert failed" }
        try {
            resolver.openOutputStream(uri)?.use { dst ->
                tempJpeg.inputStream().use { src -> src.copyTo(dst) }
            } ?: error("Failed to open MediaStore output stream")
            val readyValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, readyValues, null, null)
            insertedMediaUris += uri
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        } finally {
            tempJpeg.delete()
        }
    }

    private fun createFourQuadrantLandscapeBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val halfW = width / 2f
        val halfH = height / 2f
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, halfW, halfH, paint)
        paint.color = Color.GREEN
        canvas.drawRect(halfW, 0f, width.toFloat(), halfH, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, halfH, halfW, height.toFloat(), paint)
        paint.color = Color.YELLOW
        canvas.drawRect(halfW, halfH, width.toFloat(), height.toFloat(), paint)
        return bitmap
    }

    private fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun assertCloseColor(label: String, expected: Int, actual: Int, tolerance: Int = 35) {
        val dr = abs(Color.red(expected) - Color.red(actual))
        val dg = abs(Color.green(expected) - Color.green(actual))
        val db = abs(Color.blue(expected) - Color.blue(actual))
        assertTrue(
            "$label expected rgb(${Color.red(expected)},${Color.green(expected)},${Color.blue(expected)}) " +
                "but got rgb(${Color.red(actual)},${Color.green(actual)},${Color.blue(actual)})",
            dr <= tolerance && dg <= tolerance && db <= tolerance,
        )
    }
}
