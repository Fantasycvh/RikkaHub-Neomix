package app.androidrik.rikkahub.data.ai.tools.local

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.PhoneUseTargetMode
import app.androidrik.rikkahub.data.datastore.PhoneUseSpeed
import app.androidrik.rikkahub.phoneuse.PhoneController
import app.androidrik.rikkahub.phoneuse.PhoneElement
import app.androidrik.rikkahub.phoneuse.PhoneIntentExtraValue
import app.androidrik.rikkahub.phoneuse.PhoneKey
import app.androidrik.rikkahub.phoneuse.PhoneScreen
import app.androidrik.rikkahub.phoneuse.PhoneUseIntentPolicy
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.phoneuse.PhoneUseDisplayCloseReason
import app.androidrik.rikkahub.phoneuse.PhoneUseDisplayTarget
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplay
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplays
import app.androidrik.rikkahub.phoneuse.phoneUseHttpUrl

const val PHONE_USE_TOOL_NAME = "phone_use"

// 坐标统一用 0-1000 的网格：截图发给模型前会被缩放，像素坐标对不上
private const val GRID = 1000

// 悬浮窗收到通知后要过一帧才真正从屏幕上消失
private const val OVERLAY_HIDE_MS = 120L

// 操作之后等界面稳定再读屏幕，结果直接带回新界面，省掉模型再调一次 observe
private const val TAP_MS = 60L
private const val LONG_PRESS_MS = 700L
private const val SCREENSHOT_MAX_SIDE = 1568
private const val MAX_LISTED_APPS = 120
// 应用刚被拉起时系统还在绑定无障碍服务，稍等一下再判定服务没在运行
private const val SERVICE_CONNECT_WAIT_MS = 2000L

/**
 * 已知会阻止读屏/截图的**受限应用**（应用自身的保护配置，不是系统权限）。
 *
 * 失败时按应用名给出针对性说明（停止重试、让用户手动完成），而不是通用错误；新增应用
 * 只需把包名加进这个注册表。当前无已知实例（微信已按 2026-11-21 决议升级为整应用黑名单，
 * 见 [PHONE_USE_BLOCKED_APPS]），机制保留给后续同类应用。
 */
internal val PHONE_USE_RESTRICTED_APPS = setOf<String>()

private enum class RestrictionKind { READING, SCREENSHOT }

/**
 * 不允许 AI 操作的应用：支付、银行和强保护类。
 * 不能打开，从别的应用跳转进去后也不能读屏和操作，只能返回或回到桌面。
 */
internal val PHONE_USE_BLOCKED_APPS = setOf(
    "com.tencent.mm", // 微信（防截图/防读屏，且属强保护社交应用，2026-11-21 整应用禁操作）
    "com.eg.android.AlipayGphone", // 支付宝
    "com.unionpay", // 云闪付
    "com.paypal.android.p2pmobile", // PayPal
    "com.google.android.apps.walletnfcrel", // Google Wallet
    "com.google.android.apps.nbu.paisa.user", // Google Pay
    "com.icbc", // 工商银行
    "com.chinamworld.main", // 建设银行
    "com.android.bankabc", // 农业银行
    "com.chinamworld.bocmbci", // 中国银行
    "com.bankcomm.Bankcomm", // 交通银行
    "cmb.pb", // 招商银行
    "com.yitong.mbank.psbc", // 邮储银行
)

private val ACTIONS = listOf(
    "observe", "screenshot", "tap", "long_press", "swipe", "scroll", "type", "press", "open_app", "list_apps", "wait",
)

/** 悬浮窗和通知里显示当前在做哪个动作；参数还在流式输出时解析不出来，返回 null */
fun phoneUseActionOf(input: String): String? = runCatching {
    Json.parseToJsonElement(input).jsonObject["action"]?.jsonPrimitive?.contentOrNull
}.getOrNull()

/**
 * 这个调用要不要走本轮审批（S2）。
 *
 * - `observe`（dump）、`list_apps`、`list_recent`、`wait`：只读/无副作用
 * - `press HOME`：安全导航（AI 要离开本应用）
 * - `screenshot`：像素会发给模型服务商，按敏感读取处理
 * - 其余变更类全部需要
 *
 * 审批开关关闭时由装配点整体替换为 [app.androidrik.ai.core.TOOL_NO_APPROVAL]。
 */
internal fun phoneUseActionNeedsApproval(input: JsonElement): Boolean {
    val args = runCatching { input.jsonObject }.getOrNull() ?: return true
    return when (args.string("action")) {
        "observe", "list_apps", "list_recent", "wait" -> false
        "press" -> !args.string("key").equals("home", ignoreCase = true)
        // 参数还在流式输出时按最严格处理，避免半截 JSON 绕过审批
        null -> true
        else -> true
    }
}

/**
 * [saveScreenshot] 把 JPEG 存成聊天文件并返回地址；[isSelfInForeground] 判断本应用是否在前台，单测里替换。
 * [isCheckedInSystem] 是系统无障碍设置里有没有勾选，用来区分「没开」和「开了但被系统停掉」。
 */
internal fun buildPhoneUseTool(
    ownPackageName: String,
    manager: PhoneUseManager,
    saveScreenshot: (ByteArray) -> String,
    isFloatingWindowOn: () -> Boolean,
    isCheckedInSystem: () -> Boolean = { false },
    isSelfInForeground: suspend () -> Boolean = ::isAppInForeground,
    isDeviceLocked: () -> Boolean = { false },
    /** 用户附加黑名单（包名）；内置支付/银行表不可移除 */
    userBlockedPackages: () -> Set<String> = { emptySet() },
    /** 操作目标模式（仅用于请求面：DEVICE 时不暴露虚拟屏专属动作） */
    targetMode: () -> PhoneUseTargetMode = { PhoneUseTargetMode.AUTO },
    speed: () -> PhoneUseSpeed = { PhoneUseSpeed.STANDARD },
    /** 是否允许调用白名单公开 Intent（#2410，默认关闭） */
    intentEnabled: () -> Boolean = { false },
    /** 用于截图像素级脱敏的已知凭据集合（来自供应商与助手配置） */
    redactionCredentials: () -> Set<String> = { emptySet() },
): Tool {
    val session = PhoneUseSession(
        ownPackageName,
        manager,
        saveScreenshot,
        isFloatingWindowOn,
        isCheckedInSystem,
        isSelfInForeground,
        isDeviceLocked,
        userBlockedPackages,
        speed,
        intentEnabled,
        redactionCredentials,
    )
    return Tool(
        name = PHONE_USE_TOOL_NAME,
        description = """
            Operate the user's Android phone: read the screen, tap, swipe, type and open apps.
            Workflow: use open_app first, then observe to get the on-screen elements, then act.
            Every action that changes the screen returns the new element list, so you rarely need to call observe again.
            Prefer targeting elements by their index from the latest element list; indexes are only valid for that list.
            Coordinates are on a $GRID x $GRID grid: (0,0) is the top-left of the screen and ($GRID,$GRID) the bottom-right,
            in both the element list and screenshots.
            Use screenshot only when the element list is not enough (images, canvas, games, custom views).
            Sensitive regions in screenshots (passwords, verification codes, credentials) are automatically masked out;
            if a secret value cannot be reliably located, the screenshot is omitted for privacy.
            Neomix cannot be operated. If the control screen is empty or shows Neomix, use open_app.
            Payment and banking apps are blocked: you cannot open, read or operate them. If a task ends up in one,
            press back or home and tell the user to finish that step themselves.
            Stop and ask the user before irreversible steps such as paying, sending messages or deleting data,
            unless they already told you to do exactly that.
        """.trimIndent().replace("\n", " "),
        parameters = {
            // 只反映「有效目标」：DEVICE 模式下即使屏在跑也不暴露 open_url/list_recent
            val virtualDisplay = targetMode() != PhoneUseTargetMode.DEVICE &&
                PhoneUseVirtualDisplays.current.value != null
            val exposeIntent = !virtualDisplay && intentEnabled()
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            ACTIONS.forEach { add(it) }
                            if (exposeIntent) {
                                add("intent")
                            }
                            if (virtualDisplay) {
                                add("open_url")
                                add("list_recent")
                            }
                        })
                        put(
                            "description",
                            "observe: list on-screen elements. screenshot: capture the screen as an image. " +
                                "tap / long_press: on 'element' or at 'x','y'. " +
                                "swipe: drag from 'x','y' to 'to_x','to_y'. " +
                                "scroll: scroll the content in 'direction', optionally inside 'element'. " +
                                "type: replace the text of an input field ('element', or the focused field) with 'text'. " +
                                "press: press 'key'. open_app: launch an app by 'app' (name or package). " +
                                "list_apps: list installed apps. wait: wait 'seconds' for loading." +
                                (if (exposeIntent) {
                                    " intent: fire an allowlisted public Android Intent (e.g. SET_ALARM, SET_TIMER, VIEW, SEND, DIAL, safe settings) " +
                                        "with 'intent_action', optional 'intent_data', 'intent_package', 'intent_type', and 'extras'."
                                } else "") +
                                (if (virtualDisplay) {
                                    " open_url: open an HTTP(S) 'url' in the browser named by 'app' on the virtual display." +
                                        " list_recent: list apps with tasks on the virtual display, most recent first (use open_app to switch)."
                                } else "")
                        )
                    })
                    put("element", buildJsonObject {
                        put("type", "integer")
                        put("description", "Element index from the latest element list")
                    })
                    put("x", buildJsonObject { put("type", "number"); put("description", "0-$GRID") })
                    put("y", buildJsonObject { put("type", "number"); put("description", "0-$GRID") })
                    put("to_x", buildJsonObject { put("type", "number"); put("description", "0-$GRID, swipe end") })
                    put("to_y", buildJsonObject { put("type", "number"); put("description", "0-$GRID, swipe end") })
                    put("direction", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { listOf("up", "down", "left", "right").forEach { add(it) } })
                        put("description", "For scroll: 'down' reveals content further down the page")
                    })
                    put("text", buildJsonObject { put("type", "string"); put("description", "Text for type") })
                    put("submit", buildJsonObject {
                        put("type", "boolean")
                        put("description", "For type: press enter afterwards (search, send)")
                    })
                    put("key", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { PhoneKey.entries.forEach { add(it.name.lowercase()) } })
                    })
                    put("app", buildJsonObject {
                        put("type", "string")
                        put("description", if (virtualDisplay) "App name or package for open_app or open_url" else "App name or package name for open_app")
                    })
                    if (exposeIntent) {
                        put("intent_action", buildJsonObject {
                            put("type", "string")
                            put(
                                "description",
                                "Allowlisted Android Intent action (e.g. android.intent.action.SET_ALARM, " +
                                    "android.intent.action.SET_TIMER, android.intent.action.VIEW, " +
                                    "android.intent.action.SEND, android.intent.action.DIAL, android.settings.WIFI_SETTINGS)"
                            )
                        })
                        put("intent_data", buildJsonObject {
                            put("type", "string")
                            put("description", "Optional URI for intent (https/http/tel/mailto/geo/deep link; file/content/intent schemes blocked)")
                        })
                        put("intent_package", buildJsonObject {
                            put("type", "string")
                            put("description", "Optional target package name for intent (blocked apps and Neomix are rejected)")
                        })
                        put("intent_type", buildJsonObject {
                            put("type", "string")
                            put("description", "Optional MIME type for intent (e.g. text/plain for SEND)")
                        })
                        put("extras", buildJsonObject {
                            put("type", "object")
                            put("description", "Optional key-value extras map (booleans, numbers, strings, or primitive arrays)")
                        })
                    }
                    if (virtualDisplay) put("url", buildJsonObject {
                        put("type", "string")
                        put("description", "Full HTTP(S) URL for open_url")
                    })
                    put("seconds", buildJsonObject { put("type", "number"); put("description", "For wait, up to 10") })
                },
                required = listOf("action"),
            )
        },
        needsApproval = { input -> phoneUseActionNeedsApproval(input) },
        execute = { session.execute(it.jsonObject) },
    )
}

private suspend fun isAppInForeground(): Boolean = withContext(Dispatchers.Main) {
    ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
}

private class PhoneUseSession(
    private val ownPackageName: String,
    private val manager: PhoneUseManager,
    private val saveScreenshot: (ByteArray) -> String,
    private val isFloatingWindowOn: () -> Boolean,
    private val isCheckedInSystem: () -> Boolean,
    private val isSelfInForeground: suspend () -> Boolean,
    private val isDeviceLocked: () -> Boolean,
    private val userBlockedPackages: () -> Set<String>,
    private val speed: () -> PhoneUseSpeed,
    private val intentEnabled: () -> Boolean,
    private val redactionCredentials: () -> Set<String>,
) {
    // 元素编号和坐标换算都以模型最后看到的那份为准；别的会话插进来操作后要丢弃
    private var lastScreen: PhoneScreen? = null
    private var lastEpoch: Long? = null

    // 模型手上那份元素列表对应的屏幕：与 lastScreen 分开——后者只用于编号换算，
    // 而差分压缩只在「模型确实见过全量列表」时才敢回“没变化”
    private var lastDescribedScreen: PhoneScreen? = null

    private suspend fun awaitController(): PhoneController {
        check(isCheckedInSystem()) {
            "Phone Use is not enabled. Ask the user to turn on \"Neomix Phone Use\" in the system accessibility settings."
        }
        return withTimeoutOrNull(SERVICE_CONNECT_WAIT_MS) { manager.controller.filterNotNull().first() } ?: error(
            "\"Neomix Phone Use\" is on in the system accessibility settings, but the system has stopped the service " +
                "(some phones do this when the app is swiped away from recent apps) and will not restart it by itself. " +
                "Ask the user to turn it off and on again in the accessibility settings. To keep it from happening again, " +
                "they can lock Neomix in recent apps and allow it to auto-start."
        )
    }

    suspend fun execute(params: JsonObject): List<UIMessagePart> {
        val displayTarget = currentCoroutineContext()[PhoneUseDisplayTarget]
        // 「虚拟屏」模式下无屏必须报错，禁止静默落到实体手机（design-phoneuse-target-mode.md §3.3）
        check(!(displayTarget?.requireVirtual == true && displayTarget.display == null)) {
            "Virtual display mode is selected but no Phone Use virtual display is running. " +
                "Ask the user to start it from the Phone Use settings, or to switch the target screen setting to this device."
        }
        return manager.withPhoneControl(displayTarget?.takeIf { it.display != null } ?: this) { epoch ->
            execute(params, epoch, displayTarget?.display, displayTarget)
        }
    }

    private suspend fun execute(
        params: JsonObject,
        epoch: Long,
        display: PhoneUseVirtualDisplay?,
        displayTarget: PhoneUseDisplayTarget? = null,
    ): List<UIMessagePart> {
        if (lastEpoch != epoch) {
            lastScreen = null
            lastDescribedScreen = null
            lastEpoch = epoch
        }
        // 开启工具时已经要求过，这里防的是之后又把悬浮窗或它的权限关掉
        check(isFloatingWindowOn().also { if (!it) display?.close(PhoneUseDisplayCloseReason.APP_INITIATED) }) {
            "The background floating window is turned off, so the user cannot watch or stop you. " +
                "Ask them to turn it on in Settings > Notifications (and grant the overlay permission) first."
        }
        check((!isDeviceLocked()).also { if (!it) display?.close(PhoneUseDisplayCloseReason.DEVICE_LOCKED) }) {
            "The phone is locked or the screen is off. Ask the user to unlock it and try again."
        }
        // 「实体手机」模式故意忽略运行中的虚拟屏：跳过屏变更守卫，其余模式照旧防飘移
        if (displayTarget?.mode != PhoneUseTargetMode.DEVICE) {
            PhoneUseVirtualDisplays.checkTarget(display)
        }
        val controller = display?.controller ?: manager.controller.value ?: awaitController()
        return when (val action = params.string("action") ?: error("action is required")) {
            "list_apps" -> {
                val blocked = blockedPackages()
                val apps = controller.listApps().filterNot { it.packageName in blocked }
                text(
                    buildString {
                        apps.take(MAX_LISTED_APPS).forEach { appendLine("${it.label} (${it.packageName})") }
                        if (apps.size > MAX_LISTED_APPS) {
                            append("… ${apps.size - MAX_LISTED_APPS} more apps; use open_app with a name instead.")
                        }
                    }.trimEnd()
                )
            }

            "list_recent" -> {
                if (!controller.isVirtual) {
                    error("list_recent is only available on the Phone Use virtual display.")
                }
                val blocked = blockedPackages()
                val recent = controller.listRecent().filterNot { it.packageName in blocked }
                text(
                    buildString {
                        if (recent.isEmpty()) {
                            append("No apps have tasks on the virtual display yet. Use list_apps or open_app.")
                        } else {
                            append("Apps with tasks on the virtual display, most recent first:")
                            recent.take(MAX_LISTED_APPS).forEach { appendLine("\n${it.label} (${it.packageName})") }
                            if (recent.size > MAX_LISTED_APPS) {
                                append("\n… ${recent.size - MAX_LISTED_APPS} more; use open_app with a name instead.")
                            }
                        }
                    }
                )
            }

            "open_app" -> {
                val app = resolveApp(controller, params.string("app") ?: error("app is required"))
                check(app.packageName != ownPackageName) { "This app itself cannot be operated." }
                check(app.packageName !in blockedPackages()) {
                    "${app.label} is blocked for safety. Tell the user to do this step themselves."
                }
                val launched = if (controller.isVirtual) {
                    withContext(Dispatchers.IO) { controller.openApp(app.packageName) }
                } else controller.openApp(app.packageName)
                check(launched) { "Failed to open ${app.label}" }
                delay(speed().openAppMillis)
                if (controller.isVirtual) {
                    check(app.packageName in controller.visiblePackages()) {
                        "${app.label} did not appear on the Phone Use virtual display."
                    }
                }
                text("Opened ${app.label}.\n" + describeCurrent(controller))
            }

            "open_url" -> {
                val virtual = display ?: error("Start a Phone Use virtual display and send a new message to use open_url.")
                val url = params.string("url")?.let(::phoneUseHttpUrl)
                    ?: error("url must be a full HTTP or HTTPS address without credentials.")
                val browser = params.string("app")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: error("app is required for open_url. Specify a browser name or package.")
                val app = resolveApp(controller, browser)
                check(app.packageName != ownPackageName && app.packageName !in blockedPackages()) {
                    "${app.label} is blocked in Phone Use. Choose another browser."
                }
                lastScreen = null
                lastDescribedScreen = null
                check(withContext(Dispatchers.IO) { virtual.openUrl(app.packageName, url) }) {
                    "${app.label} did not accept the link. Choose a browser that handles this URL."
                }
                delay(speed().openAppMillis)
                val screen = withTimeoutOrNull(4_000) {
                    var current = capture(controller)
                    while (current.packageName != app.packageName && current.packages.blocked() == null) {
                        delay(250)
                        current = capture(controller)
                    }
                    current
                } ?: error("${app.label} did not appear on the virtual display. Try another browser.")
                text("Requested a page in ${app.label}. Verify the page from this virtual screen.\n" +
                    describeScreen(controller, screen, forceFull = true))
            }

            "wait" -> {
                delay(((params.number("seconds") ?: 2.0).coerceIn(0.5, 10.0) * 1000).toLong())
                text(describeCurrent(controller))
            }

            "press" -> {
                val key = params.string("key")?.let { name -> PhoneKey.entries.find { it.name.equals(name, true) } }
                    ?: error("key must be one of ${PhoneKey.entries.joinToString { it.name.lowercase() }}")
                when (key) {
                    // 回到桌面是离开本应用和被禁应用的办法
                    PhoneKey.HOME -> {}
                    // 返回也能离开被禁的应用，但本应用在前台时会落在本应用上
                    PhoneKey.BACK -> ensureNotSelf(controller)
                    else -> ensureOperable(controller)
                }
                act(controller, "press ${key.name.lowercase()}") { controller.pressKey(key) }
            }

            "observe" -> {
                ensureOperable(controller)
                // 显式读屏是模型重新拿到全量列表的入口，不做差分
                text(describeCurrent(controller, forceFull = true))
            }

            "screenshot" -> {
                ensureOperable(controller)
                val screen = capture(controller)
                val result = try {
                    hidingOverlays(controller) {
                        controller.captureRedactedScreenshot(SCREENSHOT_MAX_SIDE, redactionCredentials())
                    }
                } catch (e: Exception) {
                    // 受限应用的防截图会以 FLAG_SECURE/空窗口形式失败：给针对性说明，别让模型反复试
                    screen.restrictedMessage(RestrictionKind.SCREENSHOT)?.let { throw IllegalStateException(it) }
                    throw e
                }
                val bytes = result.bytes
                if (bytes == null) {
                    val reason = result.omittedReason
                        ?: "Screenshot omitted for privacy because a sensitive field value could not be reliably located."
                    text("$reason Use observe or ask the user to complete this step themselves.")
                } else {
                    val redactionNote = if (result.redactedRegions > 0) {
                        " Redacted ${result.redactedRegions} sensitive region(s) (password/verification code/credential) in this screenshot."
                    } else {
                        ""
                    }
                    listOf(
                        UIMessagePart.Image(url = saveScreenshot(bytes)),
                        UIMessagePart.Text(
                            "Screenshot of ${screen.appName()}. Locate points on a $GRID x $GRID grid: " +
                                "x = horizontal position / image width * $GRID, y = vertical position / image height * $GRID." +
                                redactionNote +
                                if (screen.truncated) " Some elements were omitted from the element list." else ""
                        ),
                    )
                }
            }

            "intent" -> {
                check(!controller.isVirtual) {
                    "intent is only available on the physical device, not on the Phone Use virtual display."
                }
                check(intentEnabled()) {
                    "Phone Use intent action is disabled. Ask the user to enable \"Allow public intents\" in Assistant > Local tools > Phone Use settings."
                }
                val blocked = blockedPackages()
                val request = PhoneUseIntentPolicy.validateAndParse(params, ownPackageName, blocked)
                val result = hidingOverlays(controller) {
                    controller.fireIntent(request, ownPackageName, blocked)
                }
                if (result.blockedPackage != null) {
                    error(
                        result.reason
                            ?: "${result.blockedPackage} is blocked for safety. Tell the user to do this step themselves."
                    )
                }
                val metaJson = buildJsonObject {
                    put("fired", result.fired)
                    if (result.resolvedActivity != null) {
                        put("resolvedActivity", result.resolvedActivity)
                    } else {
                        put("resolvedActivity", JsonPrimitive(null as String?))
                    }
                    result.reason?.let { put("reason", it) }
                }.toString()
                if (!result.fired) {
                    text("$metaJson\nIntent was not handled; fall back to open_app and UI interaction if needed.")
                } else {
                    lastScreen = null
                    lastDescribedScreen = null
                    val skipUi = (request.extras["android.intent.extra.alarm.SKIP_UI"] as? PhoneIntentExtraValue.BoolValue)?.value == true
                    delay(if (skipUi) speed().settleMillis else speed().openAppMillis)
                    if (isSelfInForeground()) {
                        if (skipUi) {
                            text(metaJson)
                        } else {
                            text("$metaJson\nIntent dispatched; Neomix remains in the foreground.")
                        }
                    } else {
                        text("$metaJson\n" + describeCurrent(controller, forceFull = true))
                    }
                }
            }

            "tap", "long_press" -> {
                ensureOperable(controller)
                val (x, y) = targetPoint(controller, params)
                val duration = if (action == "tap") TAP_MS else LONG_PRESS_MS
                act(controller, action) { controller.gesture(x, y, x, y, duration) }
            }

            "swipe" -> {
                ensureOperable(controller)
                val screen = lastScreen ?: capture(controller)
                val (fromX, fromY) = targetPoint(controller, params)
                val toX = screen.gridToX(params.number("to_x") ?: error("to_x is required"))
                val toY = screen.gridToY(params.number("to_y") ?: error("to_y is required"))
                act(controller, action) { controller.gesture(fromX, fromY, toX, toY, speed().swipeMillis) }
            }

            "scroll" -> {
                ensureOperable(controller)
                val screen = lastScreen ?: capture(controller)
                val area = params.int("element")?.let { screen.element(it) }
                val left = area?.left ?: 0
                val top = area?.top ?: 0
                val width = area?.let { it.right - it.left } ?: screen.width
                val height = area?.let { it.bottom - it.top } ?: screen.height
                val centerX = left + width / 2f
                val centerY = top + height / 2f
                // 手指移动方向和内容滚动方向相反；只滑中间一段，避开屏幕边缘的系统手势
                val dx = width * 0.3f
                val dy = height * 0.3f
                val (fromX, fromY, toX, toY) = when (params.string("direction") ?: "down") {
                    "down" -> listOf(centerX, centerY + dy, centerX, centerY - dy)
                    "up" -> listOf(centerX, centerY - dy, centerX, centerY + dy)
                    "right" -> listOf(centerX + dx, centerY, centerX - dx, centerY)
                    "left" -> listOf(centerX - dx, centerY, centerX + dx, centerY)
                    else -> error("direction must be one of up, down, left, right")
                }
                act(controller, action) { controller.gesture(fromX, fromY, toX, toY, speed().swipeMillis) }
            }

            "type" -> {
                ensureOperable(controller)
                val input = params.string("text") ?: error("text is required")
                val element = params.int("element")?.also { (lastScreen ?: capture(controller)).element(it) }
                act(controller, action) {
                    controller.setText(element, input) &&
                        (params.boolean("submit") != true || controller.pressKey(PhoneKey.ENTER))
                }
            }

            else -> error("unknown action: $action, must be one of $ACTIONS")
        }
    }

    /** 执行一个会改变界面的动作，返回执行后的新界面 */
    private suspend fun act(
        controller: PhoneController,
        name: String,
        block: suspend () -> Boolean,
    ): List<UIMessagePart> {
        val done = hidingOverlays(controller, block)
        if (!done) {
            return text("$name failed: the system rejected it. Observe the screen and try another way.")
        }
        delay(speed().settleMillis)
        return text("$name done.\n" + describeCurrent(controller))
    }

    private suspend fun <T> hidingOverlays(controller: PhoneController, block: suspend () -> T): T {
        if (controller.isVirtual) return block()
        manager.beginActing()
        try {
            delay(OVERLAY_HIDE_MS)
            return block()
        } finally {
            manager.endActing()
        }
    }

    private suspend fun capture(controller: PhoneController): PhoneScreen =
        controller.captureScreen(redactionCredentials()).also { lastScreen = it }

    // 本应用在前台时不操作：模型不能替用户点自己的工具审批，也不该改动应用设置
    private suspend fun ensureNotSelf(controller: PhoneController) {
        check(controller.isVirtual || !isSelfInForeground()) {
            "This app is in the foreground and cannot be operated. Use open_app or press home first."
        }
    }

    // 每次操作前都看一眼屏幕上有谁：被禁的应用可能是从别的应用跳转进来的（比如购物应用拉起支付）。
    // 只看应用窗口，通知栏等内容默认不读（见设计稿隐私边界）。
    private suspend fun ensureOperable(controller: PhoneController) {
        ensureNotSelf(controller)
        controller.visiblePackages().blocked()?.let { error(blockedMessage(it)) }
    }

    /**
     * 读取并描述当前界面；到了被禁的应用里不把界面内容交给模型。
     *
     * [forceFull] 为真时忽略差分（`observe`）：模型显式读屏就应该拿到完整列表。
     */
    private suspend fun describeCurrent(controller: PhoneController, forceFull: Boolean = false): String =
        describeScreen(controller, capture(controller), forceFull)

    private fun describeScreen(controller: PhoneController, screen: PhoneScreen, forceFull: Boolean): String {
        screen.packages.blocked()?.let { return blockedMessage(it) }
        // 受限应用可能返回空元素树：这不是“还在加载”，重试没有意义
        if (screen.elements.isEmpty()) {
            screen.restrictedMessage(RestrictionKind.READING)?.let { return it }
        }
        val text = describe(screen, previous = lastDescribedScreen.takeUnless { forceFull })
        // 差分文本同样让模型对新列表建立完整认知：作为下一份基线
        lastDescribedScreen = screen
        return if (controller.isVirtual) "Virtual display.\n${text}" else text
    }

    private fun blockedPackages(): Set<String> = PHONE_USE_BLOCKED_APPS + userBlockedPackages()

    private fun Set<String>.blocked(): String? = firstOrNull { it in blockedPackages() }

    private fun blockedMessage(packageName: String) =
        "$packageName is now on screen and is blocked for safety: you cannot read or operate anything " +
            "while it is visible. Press back or home, and tell the user to finish this step themselves."

    private suspend fun targetPoint(controller: PhoneController, params: JsonObject): Pair<Float, Float> {
        val screen = lastScreen ?: capture(controller)
        params.int("element")?.let { index ->
            val element = screen.element(index)
            return (element.left + element.right) / 2f to (element.top + element.bottom) / 2f
        }
        val x = params.number("x") ?: error("element or x,y is required")
        val y = params.number("y") ?: error("element or x,y is required")
        return screen.gridToX(x) to screen.gridToY(y)
    }

    private fun resolveApp(controller: PhoneController, query: String) = controller.listApps().let { apps ->
        // 包名 > 完整标签 > 前缀 > 包含；模糊档取最短标签，避免 "note" 命中更长的无关应用
        apps.find { it.packageName == query }
            ?: apps.find { it.label.equals(query, ignoreCase = true) }
            ?: apps.filter { it.label.startsWith(query, ignoreCase = true) }.minByOrNull { it.label.length }
            ?: apps.filter { it.label.contains(query, ignoreCase = true) }.minByOrNull { it.label.length }
            ?: error("App not found: $query. Use list_apps to see installed apps.")
    }
}

private fun text(text: String) = listOf(UIMessagePart.Text(text))

private fun PhoneScreen.element(index: Int): PhoneElement =
    elements.getOrNull(index) ?: error(
        restrictedMessage(RestrictionKind.READING)
            ?: "Element $index is not in the latest element list. Observe the screen again."
    )

/** 受限应用的针对性说明；不在注册表内的应用返回 null（走通用错误） */
private fun PhoneScreen.restrictedMessage(kind: RestrictionKind): String? {
    if (packages.none { it in PHONE_USE_RESTRICTED_APPS } && packageName !in PHONE_USE_RESTRICTED_APPS) {
        return null
    }
    val capability = when (kind) {
        RestrictionKind.READING -> "screen reading"
        RestrictionKind.SCREENSHOT -> "screenshots"
    }
    return "${appName()} restricts $capability on this device (the app's own protection). " +
        "Do not retry; press back or home, and ask the user to do this step themselves."
}

private fun PhoneScreen.gridToX(value: Double) = (value.coerceIn(0.0, GRID.toDouble()) / GRID * width).toFloat()

private fun PhoneScreen.gridToY(value: Double) = (value.coerceIn(0.0, GRID.toDouble()) / GRID * height).toFloat()

private fun PhoneScreen.appName() = when {
    packageName == null -> "unknown app"
    appLabel != null -> "$appLabel ($packageName)"
    else -> packageName
}

/**
 * 把界面交给模型。给了 [previous]（模型已见过的上一份列表）时做差分压缩：
 *
 * - 完全一致（含坐标）→ 只回一行“没变化”，索引仍然有效；
 * - 只有文字/勾选等状态变化、布局与坐标都没动 → 只回变化的元素；
 * - 其余情况（换应用、键盘出现、增删元素、位置变化、列表截断状态变化）→ 回全量列表。
 *
 * 索引是列表位置而不是稳定 id：一旦增删/移动元素，旧编号就会指向别的控件，所以那种
 * 情况必须回全量，不能猜。
 */
internal fun describe(screen: PhoneScreen, previous: PhoneScreen? = null): String {
    if (previous != null) {
        unchangedText(screen, previous)?.let { return it }
        changedText(screen, previous)?.let { return it }
    }
    return buildString {
        appendLine("App: ${screen.appName()}")
        if (screen.keyboardVisible) appendLine("Keyboard: visible")
        if (screen.elements.isEmpty()) {
            append("No elements found. The screen may still be loading (wait), or needs a screenshot.")
            return@buildString
        }
        appendLine("Elements as [index] type \"label\" (or #resource-id when unlabeled) flags @(x,y):")
        screen.elements.forEach { appendElement(it, screen) }
        if (screen.truncated) append("More elements were omitted; scroll or take a screenshot to see the rest.")
    }.trimEnd()
}

private fun unchangedText(screen: PhoneScreen, previous: PhoneScreen): String? {
    if (screen != previous) return null
    return "Screen unchanged: still ${screen.appName()} with the same ${screen.elements.size} elements " +
        "at the same positions. The element list you already have still applies." +
        if (screen.truncated) " More elements were omitted; scroll or take a screenshot to see the rest." else ""
}

private fun changedText(screen: PhoneScreen, previous: PhoneScreen): String? {
    // 编号 = 位置：布局层面的任何变化都可能让旧编号失效，直接退回全量
    if (screen.packageName != previous.packageName ||
        screen.packages != previous.packages ||
        screen.width != previous.width ||
        screen.height != previous.height ||
        screen.keyboardVisible != previous.keyboardVisible ||
        screen.truncated != previous.truncated ||
        screen.elements.size != previous.elements.size
    ) {
        return null
    }
    val changed = mutableListOf<PhoneElement>()
    screen.elements.forEachIndexed { index, element ->
        val old = previous.elements[index]
        if (element == old) return@forEachIndexed
        if (element.className != old.className ||
            element.resourceId != old.resourceId ||
            element.left != old.left ||
            element.top != old.top ||
            element.right != old.right ||
            element.bottom != old.bottom
        ) {
            return null
        }
        changed += element
    }
    if (changed.isEmpty()) return null
    return buildString {
        appendLine("Screen: ${screen.appName()} (same layout, ${screen.elements.size} elements)")
        appendLine("Only these elements changed; indexes, positions and the rest of the list are unchanged:")
        changed.forEach { appendElement(it, screen) }
        if (screen.truncated) append("More elements were omitted; scroll or take a screenshot to see the rest.")
    }.trimEnd()
}

private fun StringBuilder.appendElement(element: PhoneElement, screen: PhoneScreen) {
    append("[${element.index}] ${element.className}")
    if (element.label.isNotEmpty()) {
        append(" \"${element.label}\"")
    } else {
        // 没有文字的图标按钮只剩资源 ID 能说明用途；有文字时不带，省些篇幅
        element.resourceId?.let { append(" #$it") }
    }
    if (element.password) append(" password")
    if (element.clickable) append(" clickable")
    if (element.editable) append(" editable")
    if (element.scrollable) append(" scrollable")
    element.checked?.let { append(if (it) " checked" else " unchecked") }
    if (element.focused) append(" focused")
    val x = (element.left + element.right) / 2 * GRID / screen.width.coerceAtLeast(1)
    val y = (element.top + element.bottom) / 2 * GRID / screen.height.coerceAtLeast(1)
    appendLine(" @($x,$y)")
}

// 模型有时把数字写成字符串，按内容解析
private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(key: String) = string(key)?.toDoubleOrNull()

private fun JsonObject.int(key: String) = number(key)?.toInt()

private fun JsonObject.boolean(key: String) = string(key)?.toBooleanStrictOrNull()
