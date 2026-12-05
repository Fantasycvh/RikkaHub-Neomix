package app.androidrik.rikkahub.phoneuse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import app.androidrik.common.i18n.withLocalizedResources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "PhoneUseService"
private const val MAX_ELEMENTS = 150
private const val MAX_LABEL_CHARS = 80

// 没有自己文字的可点击容器，用里面的前几段文字当名字
private const val MAX_LABEL_PARTS = 3
private const val SCREENSHOT_RETRY_DELAY_MS = 1000L
private const val JPEG_QUALITY = 80

/**
 * Phone Use 的执行端：用户在系统无障碍设置里开启后，把自己登记到 [PhoneUseManager]。
 * 不监听无障碍事件，只在工具调用时读取窗口、派发手势。
 *
 * 隐私边界：只读应用窗口，不读通知栏等系统窗口；密码框不返回文字。
 */
class PhoneUseAccessibilityService : AccessibilityService() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withLocalizedResources())
    }

    // 静态单例：服务可能早于 startKoin 绑定，不能走 Koin 解析
    private val manager: PhoneUseManager get() = PhoneUseManager.instance
    private val primaryController = DisplayController(this, null)

    override fun onServiceConnected() {
        Log.i(TAG, "onServiceConnected")
        manager.attach(primaryController)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        manager.detach(primaryController)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        manager.detach(primaryController)
        primaryController.dismissIndicator()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}

private class DisplayController(
    private val service: PhoneUseAccessibilityService,
    private val virtual: PhoneUseVirtualDisplay?,
) : PhoneController, PhoneUseDisplayControllerFactory {
    override val isVirtual: Boolean get() = virtual != null
    private val displayId: Int get() = virtual?.id ?: Display.DEFAULT_DISPLAY
    private val indicator by lazy { GestureIndicator(service) }

    fun dismissIndicator() = indicator.dismiss()

    // 元素编号只指向这个显示屏的最近一次快照。
    @Volatile
    private var nodes: List<AccessibilityNodeInfo> = emptyList()

    override fun forDisplay(display: PhoneUseVirtualDisplay): PhoneController = DisplayController(service, display)

    private fun requireVirtualDisplay(): Display {
        PhoneUseVirtualDisplays.checkTarget(checkNotNull(virtual))
        val display = service.getSystemService(DisplayManager::class.java).getDisplay(displayId)
        check(display != null && display.isValid && displayId != Display.DEFAULT_DISPLAY) {
            "The Phone Use virtual display is no longer available."
        }
        return display
    }

    private fun targetWindows(): List<AccessibilityWindowInfo> {
        if (!isVirtual) return service.windows
        requireVirtualDisplay()
        service.clearCache()
        val windows = service.windowsOnAllDisplays[displayId].orEmpty()
        check(windows.none { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName == service.packageName }) {
            "Neomix is on the Phone Use display. Switch apps with open_app."
        }
        return windows
    }

    private fun applicationWindows(): List<AccessibilityWindowInfo> = targetWindows().filter { window ->
        window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
            (!isVirtual || window.root?.packageName?.toString()?.let { it != "com.android.systemui" } == true)
    }

    // ---- 读取屏幕 ----

    override fun visiblePackages(): Set<String> = targetRoots().packages()

    private fun List<AccessibilityNodeInfo>.packages(): Set<String> =
        mapNotNullTo(mutableSetOf()) { it.packageName?.toString() }

    override suspend fun captureScreen(): PhoneScreen = captureScreen(emptySet())

    override suspend fun captureScreen(credentials: Set<String>): PhoneScreen = withContext(Dispatchers.Default) {
        val size = screenSize()
        val screenBounds = Rect(0, 0, size.x, size.y)
        val roots = targetRoots()
        val elements = mutableListOf<PhoneElement>()
        val collected = mutableListOf<AccessibilityNodeInfo>()
        var truncated = false

        fun visit(node: AccessibilityNodeInfo, absorbed: Boolean, inheritedHint: String?) {
            if (elements.size >= MAX_ELEMENTS) {
                truncated = true
                return
            }
            val effectiveHint = node.hintText?.toString()?.takeIf { it.isNotBlank() } ?: inheritedHint
            // TextInputLayout 常把“密码/验证码”写在容器 text 或 hintText 上，向下传给内部无 hint 的 EditText
            val childInheritedHint = effectiveHint
                ?: if (!node.isEditable) node.text?.toString()?.takeIf { it.isNotBlank() } else null
            var childrenAbsorbed = absorbed
            if (node.isVisibleToUser) {
                val bounds = Rect().also(node::getBoundsInScreen)
                val passwordLike = node.isPassword || PhoneUseScreenshotRedactor.isPasswordInputType(node.inputType)
                val interactive = node.isClickable || node.isLongClickable || node.isEditable ||
                    node.isScrollable || node.isCheckable
                var label = node.ownLabel(effectiveHint, passwordLike, credentials)
                if (label.isEmpty() && node.isClickable) {
                    label = node.descendantLabels(childInheritedHint, credentials).joinToString(" ")
                    // 文字已经算进这个容器了，子节点里的纯文字不再单独列一遍
                    childrenAbsorbed = label.isNotEmpty()
                }
                val listed = interactive || (label.isNotEmpty() && !absorbed)
                if (listed && bounds.intersect(screenBounds)) {
                    elements += PhoneElement(
                        index = elements.size,
                        className = node.className?.toString()?.substringAfterLast('.') ?: "View",
                        label = label.clean(),
                        // 形如 com.example:id/btn_send，只留名字
                        resourceId = node.viewIdResourceName?.substringAfterLast('/')?.takeIf { it.isNotBlank() },
                        left = bounds.left,
                        top = bounds.top,
                        right = bounds.right,
                        bottom = bounds.bottom,
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable,
                        checked = if (node.isCheckable) node.isChecked else null,
                        focused = node.isEditable && node.isFocused,
                        password = passwordLike,
                    )
                    collected += node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { visit(it, childrenAbsorbed, childInheritedHint) }
            }
        }
        roots.forEach { visit(it, absorbed = false, inheritedHint = null) }
        nodes = collected

        val topPackage = roots.firstOrNull()?.packageName?.toString()
        PhoneScreen(
            packageName = topPackage,
            appLabel = topPackage?.let { name -> virtual?.apps?.firstOrNull { it.packageName == name }?.label ?: appLabel(name) },
            packages = roots.packages(),
            width = size.x,
            height = size.y,
            keyboardVisible = targetWindows().any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD },
            elements = elements,
            truncated = truncated,
        )
    }

    /**
     * 要读取的窗口根节点，最上层的在前。
     *
     * **只读应用窗口**：通知栏等系统窗口里可能有验证码、消息预览，默认不进模型上下文。
     * 状态栏、导航栏、输入法的按键也不列出来；本应用自己的窗口（悬浮窗）跳过。
     */
    private fun targetRoots(): List<AccessibilityNodeInfo> {
        val roots = applicationWindows().mapNotNull { it.root }
        // 个别系统拿不到窗口列表，退回当前活动窗口
        return (if (isVirtual) roots else roots.ifEmpty { listOfNotNull(service.rootInActiveWindow) })
            .filter { it.packageName != service.packageName }
    }

    private fun AccessibilityNodeInfo.ownLabel(
        effectiveHint: String?,
        passwordLike: Boolean,
        credentials: Set<String>,
    ): String {
        // 密码框（含点开小眼睛后的 VISIBLE_PASSWORD）一律不交给模型
        if (passwordLike) return ""
        val raw = text?.toString()?.takeIf { it.isNotBlank() }
            ?: contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: hintText?.toString()?.takeIf { it.isNotBlank() }
            ?: ""
        if (raw.isEmpty()) return ""
        return PhoneUseScreenshotRedactor.sanitizeElementLabel(
            rawLabel = raw,
            isPassword = false,
            editable = isEditable,
            hintText = effectiveHint,
            contentDescription = contentDescription?.toString(),
            resourceId = viewIdResourceName,
            credentials = credentials,
        )
    }

    private fun AccessibilityNodeInfo.descendantLabels(
        inheritedHint: String?,
        credentials: Set<String>,
    ): List<String> {
        val labels = mutableListOf<String>()
        fun collect(node: AccessibilityNodeInfo, parentHint: String?) {
            for (i in 0 until node.childCount) {
                if (labels.size >= MAX_LABEL_PARTS) return
                val child = node.getChild(i) ?: continue
                // 可点击的子节点自己会单独列出
                if (child.isClickable) continue
                val hint = child.hintText?.toString()?.takeIf { it.isNotBlank() } ?: parentHint
                val nextParentHint = hint
                    ?: if (!child.isEditable) child.text?.toString()?.takeIf { it.isNotBlank() } else null
                val passwordLike = child.isPassword || PhoneUseScreenshotRedactor.isPasswordInputType(child.inputType)
                child.ownLabel(hint, passwordLike, credentials).takeIf { it.isNotEmpty() }?.let(labels::add)
                collect(child, nextParentHint)
            }
        }
        collect(this, inheritedHint)
        return labels
    }

    private fun String.clean() = replace('\n', ' ').trim().let {
        if (it.length > MAX_LABEL_CHARS) it.take(MAX_LABEL_CHARS) + "…" else it
    }

    private fun screenSize(): Point {
        if (isVirtual) {
            val display = requireVirtualDisplay()
            return Point().also { display.getRealSize(it) }
        }
        val windowManager = service.getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            return Point(bounds.width(), bounds.height())
        }
        @Suppress("DEPRECATION")
        return Point().also { windowManager.defaultDisplay.getRealSize(it) }
    }

    private fun appLabel(packageName: String): String? = runCatching {
        service.packageManager.getApplicationLabel(service.packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()

    // ---- 截图 ----

    private data class CapturedBitmap(
        val bitmap: Bitmap,
        val windowOrigin: PixelRect,
    )

    @RequiresApi(Build.VERSION_CODES.R)
    override suspend fun screenshot(maxSide: Int): ByteArray {
        val result = captureRedactedScreenshot(maxSide, emptySet())
        return result.bytes ?: throw IllegalStateException(
            result.omittedReason ?: "Screenshot omitted for privacy.",
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override suspend fun captureRedactedScreenshot(
        maxSide: Int,
        credentials: Set<String>,
    ): PhoneScreenshotResult {
        // 在截图前先采一次节点树，与截图后节点树取并集，关闭截图期间 Toast 消失/页面滚动的 TOCTOU 窗口
        val preCaptureNodes = withContext(Dispatchers.Default) {
            runCatching { collectSensitiveNodes() }.getOrDefault(emptyList())
        }
        val captured = try {
            takeScreenshot()
        } catch (e: ScreenshotIntervalException) {
            // 系统限制了两次截图的最小间隔
            delay(SCREENSHOT_RETRY_DELAY_MS)
            takeScreenshot()
        }
        return withContext(Dispatchers.Default) {
            var currentBitmap: Bitmap? = captured.bitmap
            try {
                val postCaptureNodes = collectSensitiveNodes()
                val rawBitmap = checkNotNull(currentBitmap)
                val prePlan = PhoneUseScreenshotRedactor.planRedactions(
                    nodes = preCaptureNodes,
                    windowOrigin = captured.windowOrigin,
                    bitmapWidth = rawBitmap.width,
                    bitmapHeight = rawBitmap.height,
                    credentials = credentials,
                )
                val postPlan = PhoneUseScreenshotRedactor.planRedactions(
                    nodes = postCaptureNodes,
                    windowOrigin = captured.windowOrigin,
                    bitmapWidth = rawBitmap.width,
                    bitmapHeight = rawBitmap.height,
                    credentials = credentials,
                )
                val plan = PhoneUseScreenshotRedactor.mergePlans(prePlan, postPlan)
                if (plan.omitImage) {
                    return@withContext PhoneScreenshotResult(
                        bytes = null,
                        redactedRegions = 0,
                        omittedReason = plan.omitReason,
                    )
                }

                // 在缩放前直接销毁原图像素，避免双线性缩放把敏感像素泄漏到边缘
                val workingBitmap = if (plan.maskRects.isNotEmpty()) {
                    val mutable = if (rawBitmap.isMutable) {
                        rawBitmap
                    } else {
                        val copy = rawBitmap.copy(Bitmap.Config.ARGB_8888, true)
                            ?: error("Failed to allocate mutable bitmap for screenshot redaction.")
                        rawBitmap.recycle()
                        currentBitmap = copy
                        copy
                    }
                    val canvas = Canvas(mutable)
                    val maskPaint = Paint().apply {
                        color = Color.rgb(64, 64, 64)
                        style = Paint.Style.FILL
                    }
                    for (rect in plan.maskRects) {
                        canvas.drawRect(
                            rect.left.toFloat(),
                            rect.top.toFloat(),
                            rect.right.toFloat(),
                            rect.bottom.toFloat(),
                            maskPaint,
                        )
                    }
                    mutable
                } else {
                    rawBitmap
                }

                val ratio = maxSide.toFloat() / maxOf(workingBitmap.width, workingBitmap.height)
                val scaled = if (ratio < 1f) {
                    val next = workingBitmap.scale(
                        (workingBitmap.width * ratio).toInt().coerceAtLeast(1),
                        (workingBitmap.height * ratio).toInt().coerceAtLeast(1),
                    )
                    if (next !== workingBitmap) {
                        workingBitmap.recycle()
                        currentBitmap = next
                    }
                    next
                } else {
                    workingBitmap
                }
                val bytes = ByteArrayOutputStream().also {
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
                }.toByteArray()
                PhoneScreenshotResult(
                    bytes = bytes,
                    redactedRegions = plan.maskRects.size,
                    omittedReason = null,
                )
            } finally {
                currentBitmap?.takeIf { !it.isRecycled }?.recycle()
            }
        }
    }

    /**
     * 遍历当前应用窗口的完整无障碍节点树（不受 MAX_ELEMENTS=150 截断限制），
     * 用于在截图发送前定位所有密码框、验证码与已知密钥的屏幕坐标。
     */
    private fun collectSensitiveNodes(): List<SensitiveNodeSnapshot> {
        val roots = targetRoots()
        if (roots.isEmpty()) return emptyList()
        val result = mutableListOf<SensitiveNodeSnapshot>()
        val maxNodes = 2_000
        fun visit(node: AccessibilityNodeInfo, inheritedHint: String?) {
            if (result.size >= maxNodes) return
            val effectiveHint = node.hintText?.toString()?.takeIf { it.isNotBlank() } ?: inheritedHint
            val childInheritedHint = effectiveHint
                ?: if (!node.isEditable) node.text?.toString()?.takeIf { it.isNotBlank() } else null
            if (node.isVisibleToUser) {
                val rect = Rect().also(node::getBoundsInScreen)
                val pixelRect = PixelRect(rect.left, rect.top, rect.right, rect.bottom)
                if (!pixelRect.isEmpty) {
                    val passwordLike = node.isPassword || PhoneUseScreenshotRedactor.isPasswordInputType(node.inputType)
                    val hasInfo = passwordLike ||
                        node.isEditable ||
                        !node.text.isNullOrBlank() ||
                        !node.contentDescription.isNullOrBlank() ||
                        !effectiveHint.isNullOrBlank() ||
                        !node.viewIdResourceName.isNullOrBlank()
                    if (hasInfo) {
                        result += SensitiveNodeSnapshot(
                            bounds = pixelRect,
                            text = node.text?.toString(),
                            contentDescription = node.contentDescription?.toString(),
                            hintText = effectiveHint,
                            resourceId = node.viewIdResourceName,
                            isPassword = passwordLike,
                            editable = node.isEditable,
                            clickable = node.isClickable,
                        )
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { visit(it, childInheritedHint) }
            }
        }
        roots.forEach { visit(it, inheritedHint = null) }
        return result
    }

    private class ScreenshotIntervalException : IllegalStateException("Screenshot requested too frequently.")

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun takeScreenshot(): CapturedBitmap {
        val size = screenSize()
        val fullOrigin = PixelRect(0, 0, size.x, size.y)
        // Android 14+ 只截最上层应用窗口：通知栏、系统弹窗不进图
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val window = applicationWindows().firstOrNull()
                ?: error("No app window to capture.")
            val windowBounds = Rect().also(window::getBoundsInScreen)
            val bitmap = awaitScreenshot { callback ->
                service.takeScreenshotOfWindow(window.id, service.mainExecutor, callback)
            }
            if (!isVirtual) {
                val origin = if (windowBounds.width() > 0 && windowBounds.height() > 0) {
                    PixelRect(windowBounds.left, windowBounds.top, windowBounds.right, windowBounds.bottom)
                } else {
                    fullOrigin
                }
                return CapturedBitmap(bitmap, origin)
            }
            return withContext(Dispatchers.Default) {
                if (bitmap.width == size.x && bitmap.height == size.y) {
                    return@withContext CapturedBitmap(bitmap, fullOrigin)
                }
                // ColorOS can launch an activity in a floating window on the secondary display.
                // Keep screenshot coordinates in the same space as accessibility bounds and taps.
                val fullFrame = Bitmap.createBitmap(size.x, size.y, Bitmap.Config.ARGB_8888)
                Canvas(fullFrame).drawBitmap(bitmap, null, windowBounds, null)
                bitmap.recycle()
                CapturedBitmap(fullFrame, fullOrigin)
            }
        }
        // Android 11–13 只能整屏；通知栏展开时系统窗口会一起进图，直接拒绝
        check(targetWindows().none { it.type == AccessibilityWindowInfo.TYPE_SYSTEM && it.isFocused }) {
            "A system window (such as the notification shade) is open. Close it before taking a screenshot."
        }
        val bitmap = awaitScreenshot { callback ->
            service.takeScreenshot(displayId, service.mainExecutor, callback)
        }
        return CapturedBitmap(bitmap, fullOrigin)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun awaitScreenshot(
        capture: (AccessibilityService.TakeScreenshotCallback) -> Unit,
    ): Bitmap = suspendCancellableCoroutine { continuation ->
        capture(object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                // 硬件位图不能缩放和压缩，转成普通位图；包裹位图必须显式 recycle——
                // 底层 gralloc 分配（整屏 ARGB_8888 约 14MB）只能等 GC 兜底，
                // 而连续截图时 Java 堆几乎无压力，触发不了 GC，native 堆会堆积成 OOM
                val bitmap = screenshot.hardwareBuffer.use { buffer ->
                    val wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                    val copy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                    wrapped?.recycle()
                    copy
                }
                if (bitmap != null) {
                    if (continuation.isActive) {
                        continuation.resume(bitmap)
                    } else {
                        bitmap.recycle()
                    }
                } else {
                    continuation.resumeWithException(IllegalStateException("Screenshot failed."))
                }
            }

            override fun onFailure(errorCode: Int) {
                continuation.resumeWithException(screenshotError(errorCode))
            }
        })
    }

    private fun screenshotError(errorCode: Int): IllegalStateException = when (errorCode) {
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> ScreenshotIntervalException()
        AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
            IllegalStateException("Screenshot blocked by a secure window (FLAG_SECURE).")
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY ->
            IllegalStateException("Screenshot failed: invalid display.")
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW ->
            IllegalStateException("Screenshot failed: the app window went away.")
        AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
            IllegalStateException("Screenshot failed: no accessibility access.")
        else -> IllegalStateException("Screenshot failed (code $errorCode).")
    }

    // ---- 操作 ----

    override suspend fun gesture(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long): Boolean {
        // 坐标不能为负；点击也补一段到原地的线，保证路径不为空
        val path = Path().apply {
            moveTo(fromX.coerceAtLeast(0f), fromY.coerceAtLeast(0f))
            lineTo(toX.coerceAtLeast(0f), toY.coerceAtLeast(0f))
        }
        if (isVirtual) check(targetRoots().isNotEmpty()) { "No app window on the Phone Use display." }
        val gesture = GestureDescription.Builder()
            .apply { if (isVirtual) setDisplayId(displayId) }
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        // 效果和手势同时开始；覆盖层不接收触摸，不会挡住手势
        if (!isVirtual) withContext(Dispatchers.Main) { indicator.show(fromX, fromY, toX, toY, durationMs) }
        return suspendCancellableCoroutine { continuation ->
            val dispatched = service.dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                },
                null,
            )
            if (!dispatched && continuation.isActive) continuation.resume(false)
        }
    }

    override suspend fun setText(elementIndex: Int?, text: String): Boolean = withContext(Dispatchers.Default) {
        if (isVirtual) targetWindows()
        val target = if (elementIndex != null) nodes.getOrNull(elementIndex) else focusedInput()
        // 模型可能选中了输入框外面的容器
        val input = target?.let { if (it.isEditable) it else it.firstEditableDescendant() }
            ?: return@withContext false
        // 拿到输入焦点，之后按回车才会落在这个输入框上
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        input.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
    }

    private fun focusedInput(): AccessibilityNodeInfo? =
        targetRoots().firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }

    private fun AccessibilityNodeInfo.firstEditableDescendant(): AccessibilityNodeInfo? {
        for (i in 0 until childCount) {
            val child = getChild(i) ?: continue
            if (child.isEditable) return child
            child.firstEditableDescendant()?.let { return it }
        }
        return null
    }

    override suspend fun pressKey(key: PhoneKey): Boolean {
        if (isVirtual && key != PhoneKey.ENTER) {
            // HOME/RECENTS/NOTIFICATIONS 是全局键，input -d 只会作用于主屏（会把用户真机拉回桌面）：
            // 这里必须拒绝，不能用 keyevent 实现。
            check(key == PhoneKey.BACK) {
                "Use open_app to switch apps on the Phone Use virtual display; list_recent shows recently used apps."
            }
            targetWindows()
            return withContext(Dispatchers.IO) { checkNotNull(virtual).back() }
        }
        return when (key) {
            PhoneKey.BACK -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            PhoneKey.HOME -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            PhoneKey.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            PhoneKey.NOTIFICATIONS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            PhoneKey.ENTER -> withContext(Dispatchers.Default) {
                check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "Enter needs Android 11 or later. Tap the search or send button on screen instead."
                }
                focusedInput()?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) == true
            }
        }
    }

    // ---- 应用 ----

    override fun listApps(): List<PhoneApp> {
        virtual?.let { return it.apps }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return service.packageManager.queryIntentActivities(launcher, 0)
            .map { PhoneApp(it.activityInfo.packageName, it.loadLabel(service.packageManager).toString()) }
            .filter { it.packageName != service.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    override fun listRecent(): List<PhoneApp> {
        requireVirtualDisplay()
        return checkNotNull(virtual).listRecent()
    }

    // 开启了无障碍服务的应用可以从后台启动 Activity
    override fun openApp(packageName: String): Boolean {
        virtual?.let {
            requireVirtualDisplay()
            return it.openApp(packageName)
        }
        val intent = service.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    override fun fireIntent(
        request: PhoneIntentRequest,
        ownPackageName: String,
        blockedPackages: Set<String>,
    ): PhoneIntentResult {
        if (isVirtual) {
            return PhoneIntentResult(
                fired = false,
                reason = "intent is only available on the physical device, not on the Phone Use virtual display.",
            )
        }
        val intent = buildAndroidIntent(request)
        val pm = service.packageManager
        val defaultTarget = resolveActivityInfo(pm, intent)?.toResolvedTarget()
        val candidates = queryActivityInfos(pm, intent).map { it.toResolvedTarget() }

        when (
            val verdict = PhoneUseIntentPolicy.validateResolvedTargets(
                request = request,
                defaultTarget = defaultTarget,
                candidateTargets = candidates,
                ownPackageName = ownPackageName,
                blockedPackages = blockedPackages,
            )
        ) {
            is IntentTargetVerdict.Blocked -> {
                val reason = if (verdict.isSelf) {
                    "This app itself cannot be targeted by intent."
                } else {
                    "${verdict.packageName} is blocked for safety. Tell the user to do this step themselves."
                }
                return PhoneIntentResult(
                    fired = false,
                    blockedPackage = verdict.packageName,
                    reason = reason,
                )
            }
            is IntentTargetVerdict.NotFound -> {
                return PhoneIntentResult(
                    fired = false,
                    resolvedActivity = null,
                    reason = verdict.reason,
                )
            }
            is IntentTargetVerdict.Allowed -> {
                return try {
                    service.startActivity(intent)
                    PhoneIntentResult(
                        fired = true,
                        resolvedActivity = verdict.resolvedActivity,
                    )
                } catch (e: ActivityNotFoundException) {
                    PhoneIntentResult(
                        fired = false,
                        resolvedActivity = null,
                        reason = "No activity found to handle ${request.action}.",
                    )
                } catch (e: SecurityException) {
                    PhoneIntentResult(
                        fired = false,
                        resolvedActivity = null,
                        reason = "System denied launching ${request.action} (missing permission or non-exported component).",
                    )
                }
            }
        }
    }

    private fun buildAndroidIntent(request: PhoneIntentRequest): Intent = Intent(request.action).apply {
        val uri = request.dataUri?.let(Uri::parse)
        when {
            uri != null && request.mimeType != null -> setDataAndType(uri, request.mimeType)
            uri != null -> data = uri
            request.mimeType != null -> type = request.mimeType
        }
        request.packageName?.let { setPackage(it) }
        request.extras.forEach { (key, value) ->
            when (value) {
                is PhoneIntentExtraValue.BoolValue -> putExtra(key, value.value)
                is PhoneIntentExtraValue.IntValue -> putExtra(key, value.value)
                is PhoneIntentExtraValue.LongValue -> putExtra(key, value.value)
                is PhoneIntentExtraValue.DoubleValue -> putExtra(key, value.value)
                is PhoneIntentExtraValue.StringValue -> putExtra(key, value.value)
                is PhoneIntentExtraValue.IntListValue -> putIntegerArrayListExtra(key, ArrayList(value.values))
                is PhoneIntentExtraValue.StringListValue -> putExtra(key, value.values.toTypedArray())
            }
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Suppress("DEPRECATION")
    private fun resolveActivityInfo(pm: PackageManager, intent: Intent): ResolveInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

    @Suppress("DEPRECATION")
    private fun queryActivityInfos(pm: PackageManager, intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        } else {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

    private fun ResolveInfo.toResolvedTarget(): ResolvedIntentTarget = ResolvedIntentTarget(
        packageName = activityInfo.packageName,
        className = activityInfo.name,
        exported = activityInfo.exported,
    )
}
