package app.androidrik.rikkahub.data.ai.tools

import androidx.compose.ui.graphics.ImageBitmap
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.local.buildPhoneUseTool
import app.androidrik.rikkahub.data.ai.tools.local.describe
import app.androidrik.rikkahub.data.ai.tools.local.phoneUseActionNeedsApproval
import app.androidrik.rikkahub.data.ai.PhoneUseTurnBudget
import app.androidrik.rikkahub.data.datastore.PhoneUseTargetMode
import app.androidrik.rikkahub.data.datastore.PhoneUseSpeed
import app.androidrik.rikkahub.phoneuse.PhoneApp
import app.androidrik.rikkahub.phoneuse.PhoneController
import app.androidrik.rikkahub.phoneuse.PhoneElement
import app.androidrik.rikkahub.phoneuse.PhoneIntentRequest
import app.androidrik.rikkahub.phoneuse.PhoneIntentResult
import app.androidrik.rikkahub.phoneuse.PhoneKey
import app.androidrik.rikkahub.phoneuse.PhoneScreen
import app.androidrik.rikkahub.phoneuse.PhoneScreenshotResult
import app.androidrik.rikkahub.phoneuse.PhoneUseDisplayCloseReason
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplay
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplays
import app.androidrik.rikkahub.phoneuse.isAccessibilityServiceListed
import app.androidrik.rikkahub.phoneuse.shouldNotifyUser
import app.androidrik.rikkahub.ui.components.message.tools.PhoneUseToolUI
import app.androidrik.rikkahub.ui.components.message.tools.ToolUIContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneUseToolTest {
    private val manager = PhoneUseManager()
    private val controller = FakeController(manager)
    private var selfInForeground = false
    private var floatingWindowOn = true
    private var checkedInSystem = false
    private var targetMode = PhoneUseTargetMode.AUTO
    private var speed = PhoneUseSpeed.STANDARD
    private var intentEnabled = false
    private var redactionCredentials = emptySet<String>()
    private val savedScreenshots = mutableListOf<ByteArray>()
    private val tool: Tool = buildPhoneUseTool(
        ownPackageName = "app.androidrik.rikkahub",
        manager = manager,
        saveScreenshot = { bytes ->
            savedScreenshots += bytes
            "file:///screenshot.jpg"
        },
        isFloatingWindowOn = { floatingWindowOn },
        isCheckedInSystem = { checkedInSystem },
        isSelfInForeground = { selfInForeground },
        targetMode = { targetMode },
        speed = { speed },
        intentEnabled = { intentEnabled },
        redactionCredentials = { redactionCredentials },
    )

    private suspend fun call(build: JsonObjectBuilder.() -> Unit): String =
        tool.execute(buildJsonObject(build)).filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `cached tool reads the current pacing for every action`() = runTest {
        manager.attach(controller)
        speed = PhoneUseSpeed.FAST
        var started = testScheduler.currentTime
        call { put("action", "tap"); put("element", 0) }
        assertEquals(520L, testScheduler.currentTime - started)
        speed = PhoneUseSpeed.SLOW
        started = testScheduler.currentTime
        call { put("action", "tap"); put("element", 0) }
        assertEquals(1620L, testScheduler.currentTime - started)
        started = testScheduler.currentTime
        call { put("action", "open_app"); put("app", "Other") }
        assertEquals(2500L, testScheduler.currentTime - started)
    }

    private fun approval(action: String, vararg extra: Pair<String, String>): Boolean =
        phoneUseActionNeedsApproval(buildJsonObject {
            put("action", action)
            extra.forEach { (key, value) -> put(key, value) }
        })

    @Test
    fun `read only actions skip approval but screenshot and changes do not`() {
        assertFalse(approval("observe"))
        assertFalse(approval("list_apps"))
        assertFalse(approval("wait"))
        assertFalse(approval("press", "key" to "home"))
        // S2：截图按敏感读取处理
        assertTrue(approval("screenshot"))
        assertTrue(approval("tap"))
        assertTrue(approval("type", "text" to "hi"))
        assertTrue(approval("swipe"))
        assertTrue(approval("open_app", "app" to "Demo"))
        assertTrue(approval("open_url", "app" to "Demo", "url" to "https://example.com/"))
        assertTrue(approval("intent", "intent_action" to "android.intent.action.SET_ALARM"))
        assertTrue(approval("press", "key" to "back"))
        // 半截 JSON / 未知动作按最严格处理
        assertTrue(phoneUseActionNeedsApproval(Json.parseToJsonElement("{}")))
        assertTrue(approval("something_new"))
    }

    @Test
    fun `fails with guidance when the accessibility service is off`() = runTest {
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("not enabled"))
    }

    @Test
    fun `explains a service stopped by the system while still checked in settings`() = runTest {
        checkedInSystem = true
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("turn it off and on again"))
    }

    @Test
    fun `waits for a service that is still connecting`() = runTest {
        checkedInSystem = true
        launch {
            delay(500)
            manager.attach(controller)
        }
        assertTrue(call { put("action", "observe") }.isNotEmpty())
    }

    @Test
    fun `parses enabled accessibility services in both full and shorthand component formats`() {
        val pkg = "app.androidrik.rikkahub"
        val cls = "app.androidrik.rikkahub.phoneuse.PhoneUseAccessibilityService"
        assertFalse(isAccessibilityServiceListed(null, pkg, cls))
        assertFalse(isAccessibilityServiceListed("", pkg, cls))
        assertFalse(isAccessibilityServiceListed("com.other/.AccessibilityService", pkg, cls))
        assertTrue(isAccessibilityServiceListed("$pkg/$cls", pkg, cls))
        assertTrue(isAccessibilityServiceListed("com.other/.Svc:$pkg/.phoneuse.PhoneUseAccessibilityService", pkg, cls))
        assertFalse(isAccessibilityServiceListed("app.androidrik.rikkahub.debug/$cls", pkg, cls))
    }

    @Test
    fun `virtual display close notification policy stays silent on user or lock closes`() {
        assertTrue(PhoneUseDisplayCloseReason.SHIZUKU_DIED.shouldNotifyUser())
        assertTrue(PhoneUseDisplayCloseReason.SERVICE_DISCONNECTED.shouldNotifyUser())
        assertTrue(PhoneUseDisplayCloseReason.DISPLAY_REMOVED.shouldNotifyUser())
        assertFalse(PhoneUseDisplayCloseReason.USER_STOP.shouldNotifyUser())
        assertFalse(PhoneUseDisplayCloseReason.DEVICE_LOCKED.shouldNotifyUser())
        assertFalse(PhoneUseDisplayCloseReason.A11Y_DISCONNECTED.shouldNotifyUser())
        assertFalse(PhoneUseDisplayCloseReason.STARTUP_FAILED.shouldNotifyUser())
        assertFalse(PhoneUseDisplayCloseReason.APP_INITIATED.shouldNotifyUser())
    }

    @Test
    fun `refuses to run while the floating window is off`() = runTest {
        manager.attach(controller)
        floatingWindowOn = false
        val error = runCatching { call { put("action", "press"); put("key", "home") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("floating window"))
        assertTrue(controller.keys.isEmpty())
    }

    @Test
    fun `a turn pinned to a closed virtual display cannot fall back to the main screen`() = runTest {
        manager.attach(controller)
        val secondaryController = FakeController(manager, isVirtual = true)
        val display = FakeVirtualDisplay(secondaryController)
        val budget = PhoneUseTurnBudget()
        fun JsonObjectBuilder.tap() {
            put("action", "tap")
            put("element", 0)
        }

        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            selfInForeground = true
            withContext(budget.pinDisplay()) {
                call { put("action", "observe") }
                call { tap() }
            }
            assertEquals(listOf(false), secondaryController.actingDuringGesture)
            selfInForeground = false
            display.close()

            val result = runCatching { withContext(budget.pinDisplay()) { call { tap() } } }
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("display changed"))
            assertTrue(controller.gestures.isEmpty())

            budget.reset()
            withContext(budget.pinDisplay()) { call { tap() } }
            assertEquals(1, controller.gestures.size)
        } finally {
            display.close()
        }
    }

    @Test
    fun `list_recent lists display tasks and hides blocked apps`() = runTest {
        manager.attach(controller)
        val secondaryController = FakeController(manager, isVirtual = true)
        val display = FakeVirtualDisplay(secondaryController)

        assertTrue(runCatching {
            call { put("action", "list_recent") }
        }.exceptionOrNull()?.message.orEmpty().contains("only available on the Phone Use virtual display"))
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            withContext(PhoneUseTurnBudget().pinDisplay()) {
                secondaryController.recentApps = listOf(
                    PhoneApp("com.tencent.mm", "WeChat"),
                    PhoneApp("com.demo.notes", "Notes"),
                )
                val output = call { put("action", "list_recent") }
                assertTrue(output.contains("Notes (com.demo.notes)"))
                assertFalse(output.contains("WeChat"))
            }
        } finally {
            display.close()
        }
    }

    @Test
    fun `open_url validates links and opens an approved app only on the selected virtual display`() = runTest {
        manager.attach(controller)
        val display = FakeVirtualDisplay(FakeController(manager, isVirtual = true))

        suspend fun openLink(url: String, app: String = "Demo") = call {
            put("action", "open_url")
            put("url", url)
            put("app", app)
        }

        assertTrue(runCatching { openLink("https://example.com/") }.exceptionOrNull()?.message.orEmpty().contains("virtual display"))
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            withContext(PhoneUseTurnBudget().pinDisplay()) {
                listOf("intent://example.com", "file:///index.html", "https://user:pass@example.com/").forEach { invalidUrl ->
                    assertTrue(runCatching { openLink(invalidUrl) }.exceptionOrNull()?.message.orEmpty().contains("HTTP or HTTPS"))
                }
                assertTrue(runCatching { openLink("https://example.com/", "Alipay") }.exceptionOrNull()?.message.orEmpty().contains("blocked"))
                assertTrue(display.links.isEmpty())
                val output = openLink("https://example.com/?q=one&tab=two#section")
                assertTrue(output.contains("App: Demo (com.demo)"))
            }
            assertEquals(listOf("com.demo" to "https://example.com/?q=one&tab=two#section"), display.links)
            assertTrue(controller.opened.isEmpty())
        } finally {
            display.close()
        }
    }

    @Test
    fun `open_url reports when the requested browser does not appear on the virtual display`() = runTest {
        manager.attach(controller)
        val secondary = FakeController(manager, isVirtual = true)
        secondary.screen = secondary.screen.copy(packageName = "com.other", packages = setOf("com.other"))
        val display = FakeVirtualDisplay(secondary)
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            val result = runCatching {
                withContext(PhoneUseTurnBudget().pinDisplay()) {
                    call {
                        put("action", "open_url")
                        put("app", "Demo")
                        put("url", "https://example.com/")
                    }
                }
            }
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("did not appear on the virtual display"))
            assertEquals(listOf("com.demo" to "https://example.com/"), display.links)
            assertTrue(controller.opened.isEmpty())
        } finally {
            display.close()
        }
    }

    @Test
    fun `observe lists elements on the grid and masks passwords`() = runTest {
        manager.attach(controller)
        val output = call { put("action", "observe") }
        assertTrue(output.contains("App: Demo (com.demo)"))
        // 中心 (540,1200) 在 1080x2400 的屏幕上是网格的 (500,500)
        assertTrue(output.contains("[0] Button \"Send\" clickable @(500,500)"))
        assertTrue(output.contains("[1] EditText \"Message\" editable focused @(250,708)"))
        assertTrue(output.contains("[2] ImageView #btn_more clickable @(888,62)"))
        // 密码框只保留可输入/密码语义，不返回文字
        assertTrue(output.contains("[3] EditText #password password editable"))
        assertFalse(output.contains("hunter2"))
    }

    @Test
    fun `tap on element hits its center while overlays yield`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        val output = call {
            put("action", "tap")
            put("element", 0)
        }
        assertEquals(listOf(540f, 1200f, 540f, 1200f), controller.gestures.single())
        assertEquals(listOf(true), controller.actingDuringGesture)
        assertFalse(manager.acting.value)
        assertTrue(output.startsWith("tap done."))
    }

    @Test
    fun `tap by grid coordinates converts to pixels and accepts string numbers`() = runTest {
        manager.attach(controller)
        call {
            put("action", "tap")
            put("x", "250")
            put("y", 750)
        }
        assertEquals(listOf(270f, 1800f, 270f, 1800f), controller.gestures.single())
    }

    @Test
    fun `scroll down moves the finger up`() = runTest {
        manager.attach(controller)
        call {
            put("action", "scroll")
            put("direction", "down")
        }
        val (fromX, fromY, toX, toY) = controller.gestures.single()
        assertEquals(fromX, toX)
        assertTrue(fromY > toY)
    }

    @Test
    fun `stale element index is rejected`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        val error = runCatching {
            call {
                put("action", "tap")
                put("element", 9)
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("Observe the screen again"))
        assertTrue(controller.gestures.isEmpty())
    }

    @Test
    fun `refuses to operate while this app is in the foreground except leaving it`() = runTest {
        manager.attach(controller)
        selfInForeground = true
        val error = runCatching {
            call {
                put("action", "tap")
                put("x", 1)
                put("y", 1)
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("foreground"))
        assertTrue(controller.gestures.isEmpty())

        call { put("action", "press"); put("key", "home") }
        assertEquals(listOf(PhoneKey.HOME), controller.keys)

        call { put("action", "open_app"); put("app", "demo") }
        assertEquals(listOf("com.demo"), controller.opened)
    }

    @Test
    fun `blocked apps cannot be listed or opened`() = runTest {
        manager.attach(controller)
        assertFalse(call { put("action", "list_apps") }.contains("Alipay"))
        val error = runCatching {
            call {
                put("action", "open_app")
                put("app", "Alipay")
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("blocked"))
        assertTrue(controller.opened.isEmpty())
    }

    @Test
    fun `custom blocked packages are enforced`() = runTest {
        manager.attach(controller)
        val customTool = buildPhoneUseTool(
            ownPackageName = "app.androidrik.rikkahub",
            manager = manager,
            saveScreenshot = { "file:///screenshot.jpg" },
            isFloatingWindowOn = { floatingWindowOn },
            isSelfInForeground = { selfInForeground },
            userBlockedPackages = { setOf("com.other") },
        )
        val list = customTool.execute(buildJsonObject { put("action", "list_apps") })
            .filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        assertFalse(list.contains("Other"))
        val error = runCatching {
            customTool.execute(buildJsonObject {
                put("action", "open_app")
                put("app", "com.other")
            })
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("blocked"))
        assertTrue(controller.opened.isEmpty())
    }

    @Test
    fun `blocked app on screen stops reading and acting`() = runTest {
        manager.attach(controller)
        controller.screen = controller.screen.copy(packages = setOf("com.eg.android.AlipayGphone"))
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("com.eg.android.AlipayGphone"))
        assertTrue(error.message!!.contains("blocked"))
    }

    @Test
    fun `screenshot returns the saved image and grid instructions`() = runTest {
        manager.attach(controller)
        val parts = tool.execute(buildJsonObject { put("action", "screenshot") })
        val image = parts.filterIsInstance<UIMessagePart.Image>().single()
        assertEquals("file:///screenshot.jpg", image.url)
        assertTrue(savedScreenshots.single().isNotEmpty())
        val text = parts.filterIsInstance<UIMessagePart.Text>().single().text
        assertTrue(text.contains("1000 x 1000 grid"))
    }

    @Test
    fun `unchanged screen after an action is compressed to a one-liner`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        // FakeController 的 tap 不改界面：差分应命中“没变化”，而不是再回一份全量列表
        val output = call {
            put("action", "tap")
            put("element", 0)
        }
        assertTrue(output.contains("Screen unchanged"))
        assertFalse(output.contains("Elements as [index]"))
    }

    @Test
    fun `only changed labels are returned when the layout is stable`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        controller.screen = controller.screen.copy(
            elements = controller.screen.elements.map {
                if (it.index == 0) it.copy(label = "Send now") else it
            },
        )
        val output = call { put("action", "wait"); put("seconds", 0.5) }
        assertTrue(output.contains("Only these elements changed"))
        assertTrue(output.contains("\"Send now\""))
        assertFalse(output.contains("Elements as [index]"))
        // 未变化的元素不再重复
        assertFalse(output.contains("\"Message\""))
    }

    @Test
    fun `position changes fall back to the full element list`() = runTest {
        manager.attach(controller)
        val before = controller.screen
        val after = before.copy(
            elements = before.elements.map {
                if (it.index == 0) it.copy(top = it.top + 10) else it
            },
        )
        val output = describe(after, before)
        assertTrue(output.contains("Elements as [index]"))
    }

    @Test
    fun `added elements fall back to the full element list`() = runTest {
        manager.attach(controller)
        val before = controller.screen
        val after = before.copy(elements = before.elements + before.elements.first().copy(index = 4))
        val output = describe(after, before)
        assertTrue(output.contains("Elements as [index]"))
    }

    @Test
    fun `blocked WeChat on screen stops reading even with an empty element tree`() = runTest {
        manager.attach(controller)
        controller.screen = controller.screen.copy(
            packageName = "com.tencent.mm",
            appLabel = "WeChat",
            packages = setOf("com.tencent.mm"),
            elements = emptyList(),
        )
        // 黑名单优先于「空元素树 = 还在加载」的兜底：不给任何界面内容
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("com.tencent.mm"))
        assertTrue(error.message!!.contains("blocked"))
        assertFalse(error.message!!.contains("No elements found"))
    }

    @Test
    fun `empty element tree in an ordinary app still means loading`() = runTest {
        manager.attach(controller)
        controller.screen = controller.screen.copy(elements = emptyList())
        val output = call { put("action", "observe") }
        assertTrue(output.contains("No elements found"))
        assertFalse(output.contains("restricts"))
        assertFalse(output.contains("blocked"))
    }

    @Test
    fun `WeChat is built-in blocked - cannot be listed or opened`() = runTest {
        manager.attach(controller)
        assertFalse(call { put("action", "list_apps") }.contains("WeChat"))
        val error = runCatching {
            call {
                put("action", "open_app")
                put("app", "WeChat")
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("blocked"))
        assertEquals(emptyList<String>(), controller.opened)
    }

    @Test
    fun `ordinary screenshot failure keeps the original reason`() = runTest {
        manager.attach(controller)
        controller.screenshotException = IllegalStateException("Screenshot blocked by a secure window (FLAG_SECURE).")
        val error = runCatching { call { put("action", "screenshot") } }.exceptionOrNull()
        assertEquals("Screenshot blocked by a secure window (FLAG_SECURE).", error!!.message)
    }

    @Test
    fun `open_app prefers exact labels and shortest fuzzy match`() = runTest {
        manager.attach(controller)
        call { put("action", "open_app"); put("app", "Notes") }
        call { put("action", "open_app"); put("app", "note") }
        call { put("action", "open_app"); put("app", "WPS") }
        // 完整标签命中 ColorOS Notes；模糊档取最短标签而不是 WeNote；WPS 走包含匹配
        assertEquals(listOf("com.coloros.note", "com.coloros.note", "cn.wps.moffice_eng"), controller.opened)
    }

    // ---- 操作目标三态（design-phoneuse-target-mode.md） ----

    @Test
    fun `virtual target mode without a display fails instead of touching the device`() = runTest {
        manager.attach(controller)
        targetMode = PhoneUseTargetMode.VIRTUAL
        val budget = PhoneUseTurnBudget()
        val result = runCatching {
            withContext(budget.pinDisplay(PhoneUseTargetMode.VIRTUAL)) {
                call { put("action", "observe") }
            }
        }
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Virtual display mode"))
        assertTrue(controller.gestures.isEmpty())
    }

    @Test
    fun `device target mode ignores a running virtual display`() = runTest {
        manager.attach(controller)
        val secondaryController = FakeController(manager, isVirtual = true)
        val display = FakeVirtualDisplay(secondaryController)
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            val budget = PhoneUseTurnBudget()
            withContext(budget.pinDisplay(PhoneUseTargetMode.DEVICE)) {
                call { put("action", "tap"); put("element", 0) }
            }
            assertEquals(1, controller.gestures.size)
            assertTrue(secondaryController.gestures.isEmpty())
        } finally {
            display.close()
        }
    }

    @Test
    fun `pinned target is frozen for the turn and re-resolved after reset`() {
        val secondaryController = FakeController(manager, isVirtual = true)
        val display = FakeVirtualDisplay(secondaryController)
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            val budget = PhoneUseTurnBudget()
            val first = budget.pinDisplay(PhoneUseTargetMode.AUTO)
            assertTrue(first.display === display)
            assertFalse(first.requireVirtual)
            // 轮内改模式不漂移（审批续跑保持同一目标）
            assertTrue(budget.pinDisplay(PhoneUseTargetMode.DEVICE) === first)

            budget.reset()
            val afterReset = budget.pinDisplay(PhoneUseTargetMode.DEVICE)
            assertTrue(afterReset.display == null)
            assertFalse(afterReset.requireVirtual)

            val requireVirtual = PhoneUseTurnBudget().pinDisplay(PhoneUseTargetMode.VIRTUAL)
            assertTrue(requireVirtual.requireVirtual && requireVirtual.display === display)
        } finally {
            display.close()
        }
    }

    @Test
    fun `virtual-only actions are advertised only when the effective target is virtual`() {
        fun advertisedActions(): List<String> =
            (tool.parameters() as InputSchema.Obj).properties["action"]!!.jsonObject["enum"]!!
                .jsonArray.map { it.jsonPrimitive.content }

        targetMode = PhoneUseTargetMode.AUTO
        assertFalse(advertisedActions().contains("open_url"))

        val display = FakeVirtualDisplay(FakeController(manager, isVirtual = true))
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            assertTrue(advertisedActions().contains("open_url"))
            targetMode = PhoneUseTargetMode.VIRTUAL
            assertTrue(advertisedActions().contains("list_recent"))
            // DEVICE 模式下即使屏在跑也不暴露虚拟屏专属动作
            targetMode = PhoneUseTargetMode.DEVICE
            assertFalse(advertisedActions().contains("open_url"))
            assertFalse(advertisedActions().contains("list_recent"))
        } finally {
            display.close()
        }
    }

    // ---- #2410 intent 动作与截图像素级敏感遮蔽 ----

    @Test
    fun `intent action is hidden and rejected while disabled, and advertised when enabled on physical device`() = runTest {
        fun advertisedActions(): List<String> =
            (tool.parameters() as InputSchema.Obj).properties["action"]!!.jsonObject["enum"]!!
                .jsonArray.map { it.jsonPrimitive.content }

        manager.attach(controller)
        intentEnabled = false
        assertFalse(advertisedActions().contains("intent"))
        val disabledErr = runCatching {
            call {
                put("action", "intent")
                put("intent_action", "android.intent.action.SET_ALARM")
            }
        }.exceptionOrNull()
        assertTrue(disabledErr!!.message!!.contains("disabled"))

        intentEnabled = true
        assertTrue(advertisedActions().contains("intent"))

        controller.nextIntentResult = PhoneIntentResult(
            fired = true,
            resolvedActivity = "com.google.android.deskclock/.DeskClock",
        )
        val output = call {
            put("action", "intent")
            put("intent_action", "android.intent.action.SET_ALARM")
            put("extras", buildJsonObject {
                put("android.intent.extra.alarm.HOUR", 7)
                put("android.intent.extra.alarm.MINUTES", 30)
                put("android.intent.extra.alarm.SKIP_UI", true)
            })
        }
        assertTrue(output.contains("\"fired\":true"))
        assertTrue(output.contains("com.google.android.deskclock/.DeskClock"))
        assertEquals(1, controller.firedIntents.size)
        assertEquals("android.intent.action.SET_ALARM", controller.firedIntents.single().action)
    }

    @Test
    fun `intent returns fired=false without crashing when no handler exists, and rejects blocked targets`() = runTest {
        manager.attach(controller)
        intentEnabled = true

        controller.nextIntentResult = PhoneIntentResult(
            fired = false,
            resolvedActivity = null,
            reason = "No exported activity can handle android.intent.action.SHOW_TIMERS.",
        )
        val notFoundOut = call {
            put("action", "intent")
            put("intent_action", "android.intent.action.SHOW_TIMERS")
        }
        assertTrue(notFoundOut.contains("\"fired\":false"))
        assertTrue(notFoundOut.contains("fall back"))

        // Resolved target hits blocklist -> hard error
        controller.nextIntentResult = PhoneIntentResult(
            fired = false,
            blockedPackage = "com.eg.android.AlipayGphone",
            reason = "com.eg.android.AlipayGphone is blocked for safety.",
        )
        val blockedErr = runCatching {
            call {
                put("action", "intent")
                put("intent_action", "android.intent.action.VIEW")
                put("intent_data", "alipays://platformapi/startapp")
            }
        }.exceptionOrNull()
        assertTrue(blockedErr!!.message!!.contains("blocked"))
    }

    @Test
    fun `intent is rejected on virtual display`() = runTest {
        manager.attach(controller)
        intentEnabled = true
        val display = FakeVirtualDisplay(FakeController(manager, isVirtual = true))
        assertTrue(PhoneUseVirtualDisplays.attach(display))
        try {
            val err = runCatching {
                withContext(PhoneUseTurnBudget().pinDisplay()) {
                    call {
                        put("action", "intent")
                        put("intent_action", "android.intent.action.SET_ALARM")
                    }
                }
            }.exceptionOrNull()
            assertTrue(err!!.message!!.contains("physical device"))
        } finally {
            display.close()
        }
    }

    @Test
    fun `screenshot passes credentials, reports redacted regions, and omits image when unlocatable secret`() = runTest {
        manager.attach(controller)
        redactionCredentials = setOf("secret-api-key-123456")

        controller.nextScreenshotResult = PhoneScreenshotResult(
            bytes = byteArrayOf(9, 8, 7),
            redactedRegions = 2,
        )
        val redactedParts = tool.execute(buildJsonObject { put("action", "screenshot") })
        assertEquals(1, redactedParts.filterIsInstance<UIMessagePart.Image>().size)
        assertEquals(setOf("secret-api-key-123456"), controller.lastRedactionCredentials)
        val redactedText = redactedParts.filterIsInstance<UIMessagePart.Text>().single().text
        assertTrue(redactedText.contains("Redacted 2 sensitive region(s)"))

        savedScreenshots.clear()
        controller.nextScreenshotResult = PhoneScreenshotResult(
            bytes = null,
            omittedReason = "Detected a sensitive field label whose value region could not be located.",
        )
        val omittedParts = tool.execute(buildJsonObject { put("action", "screenshot") })
        assertTrue(omittedParts.filterIsInstance<UIMessagePart.Image>().isEmpty())
        assertTrue(savedScreenshots.isEmpty())
        val omittedText = omittedParts.filterIsInstance<UIMessagePart.Text>().single().text
        assertTrue(omittedText.contains("could not be located"))
    }

    @Test
    fun `observe forwards redaction credentials, intent handles foreground self cleanly, and ToolUI exposes intent summary`() = runTest {
        manager.attach(controller)
        redactionCredentials = setOf("registered-token-abcdef12")
        call { put("action", "observe") }
        assertEquals(setOf("registered-token-abcdef12"), controller.lastCaptureCredentials)

        // When target activity finishes immediately so Neomix stays in foreground without SKIP_UI
        intentEnabled = true
        selfInForeground = true
        controller.nextIntentResult = PhoneIntentResult(
            fired = true,
            resolvedActivity = "com.google.android.deskclock/.HandleSetAlarm",
        )
        val out = call {
            put("action", "intent")
            put("intent_action", "android.intent.action.SET_ALARM")
        }
        assertTrue(out.contains("\"fired\":true"))
        assertTrue(out.contains("Neomix remains in the foreground"))
        assertFalse(out.contains("No elements found"))

        // Approval visibility conservation: PhoneUseToolUI exposes target URI, package, and extras
        val args = buildJsonObject {
            put("action", "intent")
            put("intent_action", "android.intent.action.DIAL")
            put("intent_data", "tel:10086")
            put("intent_package", "com.android.dialer")
            put("extras", buildJsonObject { put("android.intent.extra.alarm.HOUR", 7) })
        }
        val uiCtx = ToolUIContext(
            tool = UIMessagePart.Tool(
                toolCallId = "call-1",
                toolName = "phone_use",
                input = args.toString(),
                output = emptyList(),
            ),
            arguments = args,
            content = null,
            loading = false,
        )
        assertTrue(PhoneUseToolUI.hasSummary(uiCtx))
        val summary = PhoneUseToolUI.intentSummaryText(uiCtx)!!
        assertTrue(summary.contains("package=com.android.dialer"))
        assertTrue(summary.contains("data=tel:10086"))
        assertTrue(summary.contains("HOUR=7"))
    }

    private class FakeVirtualDisplay(override val controller: FakeController) : PhoneUseVirtualDisplay {
        override val id = 23
        override val apps = controller.listApps()
        val links = mutableListOf<Pair<String, String>>()
        override fun openApp(packageName: String) = error("Unexpected openApp")
        override fun openUrl(packageName: String, url: String): Boolean {
            links += packageName to url
            return true
        }
        override fun back() = true
        override fun listRecent(): List<PhoneApp> = controller.listRecent()
        override val previewFrames = MutableStateFlow<ImageBitmap?>(null)
        override fun setPreviewActive(active: Boolean) {}
        override fun close(reason: PhoneUseDisplayCloseReason) = PhoneUseVirtualDisplays.detach(this)
    }

    private class FakeController(
        private val manager: PhoneUseManager,
        override val isVirtual: Boolean = false,
    ) : PhoneController {
        var screen = PhoneScreen(
            packageName = "com.demo",
            appLabel = "Demo",
            packages = setOf("com.demo"),
            width = 1080,
            height = 2400,
            keyboardVisible = false,
            elements = listOf(
                PhoneElement(
                    index = 0, className = "Button", label = "Send", resourceId = "btn_send",
                    left = 440, top = 1100, right = 640, bottom = 1300,
                    clickable = true, editable = false, scrollable = false, checked = null,
                    focused = false, password = false,
                ),
                PhoneElement(
                    index = 1, className = "EditText", label = "Message", resourceId = null,
                    left = 100, top = 1600, right = 440, bottom = 1800,
                    clickable = false, editable = true, scrollable = false, checked = null,
                    focused = true, password = false,
                ),
                PhoneElement(
                    index = 2, className = "ImageView", label = "", resourceId = "btn_more",
                    left = 940, top = 130, right = 980, bottom = 170,
                    clickable = true, editable = false, scrollable = false, checked = null,
                    focused = false, password = false,
                ),
                PhoneElement(
                    index = 3, className = "EditText", label = "", resourceId = "password",
                    left = 100, top = 1900, right = 440, bottom = 2000,
                    clickable = false, editable = true, scrollable = false, checked = null,
                    focused = false, password = true,
                ),
            ),
            truncated = false,
        )

        val gestures = mutableListOf<List<Float>>()
        val actingDuringGesture = mutableListOf<Boolean>()
        val keys = mutableListOf<PhoneKey>()
        val opened = mutableListOf<String>()
        val firedIntents = mutableListOf<PhoneIntentRequest>()
        var nextIntentResult = PhoneIntentResult(fired = true, resolvedActivity = "com.demo/.Main")
        var screenshotException: Exception? = null
        var nextScreenshotResult: PhoneScreenshotResult? = null
        var lastRedactionCredentials: Set<String> = emptySet()
        var lastCaptureCredentials: Set<String> = emptySet()

        override fun visiblePackages(): Set<String> = screen.packages

        override suspend fun captureScreen(): PhoneScreen = screen

        override suspend fun captureScreen(credentials: Set<String>): PhoneScreen {
            lastCaptureCredentials = credentials
            return screen
        }

        override suspend fun screenshot(maxSide: Int): ByteArray =
            screenshotException?.let { throw it } ?: byteArrayOf(1, 2, 3)

        override suspend fun captureRedactedScreenshot(
            maxSide: Int,
            credentials: Set<String>,
        ): PhoneScreenshotResult {
            lastRedactionCredentials = credentials
            screenshotException?.let { throw it }
            return nextScreenshotResult ?: PhoneScreenshotResult(bytes = byteArrayOf(1, 2, 3))
        }

        override suspend fun gesture(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long): Boolean {
            gestures += listOf(fromX, fromY, toX, toY)
            actingDuringGesture += manager.acting.value
            return true
        }

        override suspend fun setText(elementIndex: Int?, text: String): Boolean = true

        override suspend fun pressKey(key: PhoneKey): Boolean {
            keys += key
            return true
        }

        override fun listApps(): List<PhoneApp> = listOf(
            PhoneApp("com.demo", "Demo"),
            PhoneApp("com.other", "Other"),
            PhoneApp("com.eg.android.AlipayGphone", "Alipay"),
            PhoneApp("com.tencent.mm", "WeChat"),
            PhoneApp("com.coloros.note", "Notes"),
            PhoneApp("com.yocto.wenote", "WeNote"),
            PhoneApp("cn.wps.moffice_eng", "WPS Office"),
        )

        var recentApps: List<PhoneApp> = emptyList()
        override fun listRecent(): List<PhoneApp> = recentApps

        override fun openApp(packageName: String): Boolean {
            opened += packageName
            return true
        }

        override fun fireIntent(
            request: PhoneIntentRequest,
            ownPackageName: String,
            blockedPackages: Set<String>,
        ): PhoneIntentResult {
            firedIntents += request
            return nextIntentResult
        }
    }
}
