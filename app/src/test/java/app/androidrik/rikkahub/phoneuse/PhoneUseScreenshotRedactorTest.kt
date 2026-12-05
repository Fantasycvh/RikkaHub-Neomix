package app.androidrik.rikkahub.phoneuse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneUseScreenshotRedactorTest {

    private val fullOrigin = PixelRect(0, 0, 1080, 2400)

    @Test
    fun `masks password inputs unconditionally`() {
        val nodes = listOf(
            SensitiveNodeSnapshot(
                bounds = PixelRect(100, 500, 980, 620),
                text = "hunter2",
                resourceId = "com.demo:id/input_field",
                isPassword = true,
                editable = true,
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(100, 700, 980, 820),
                text = "Sign in",
                clickable = true,
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
        )
        assertFalse(plan.omitImage)
        assertEquals(1, plan.maskRects.size)
        val rect = plan.maskRects.single()
        assertTrue(rect.left <= 100 && rect.top <= 500 && rect.right >= 980 && rect.bottom >= 620)
    }

    @Test
    fun `masks non-isPassword editable OTP and CVV fields by hint or resourceId`() {
        val nodes = listOf(
            SensitiveNodeSnapshot(
                bounds = PixelRect(100, 400, 500, 500),
                text = "482910",
                hintText = "请输入验证码",
                resourceId = "com.demo:id/et_verify_code",
                isPassword = false,
                editable = true,
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(100, 600, 400, 700),
                text = "831",
                resourceId = "com.demo:id/cardCvvInput",
                isPassword = false,
                editable = true,
            ),
            // Harmless input containing "hotpot" should NOT match "otp"
            SensitiveNodeSnapshot(
                bounds = PixelRect(100, 800, 500, 900),
                text = "spicy hotpot",
                hintText = "Favorite hotpot",
                resourceId = "com.demo:id/hotpot_note",
                isPassword = false,
                editable = true,
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
        )
        assertFalse(plan.omitImage)
        assertEquals(2, plan.maskRects.size)
    }

    @Test
    fun `masks inline verification code and adjacent same-row or next-line secret values`() {
        val nodes = listOf(
            // Inline code
            SensitiveNodeSnapshot(
                bounds = PixelRect(60, 200, 900, 280),
                text = "您的验证码为 482910，5分钟内有效",
            ),
            // Split label + value on same row
            SensitiveNodeSnapshot(
                bounds = PixelRect(60, 400, 240, 470),
                text = "动态码",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(280, 400, 520, 470),
                text = "913 604",
            ),
            // Split label + 4 digit cells directly below
            SensitiveNodeSnapshot(
                bounds = PixelRect(60, 600, 340, 660),
                text = "Verification Code",
            ),
            SensitiveNodeSnapshot(bounds = PixelRect(60, 700, 140, 780), text = "1"),
            SensitiveNodeSnapshot(bounds = PixelRect(160, 700, 240, 780), text = "2"),
            SensitiveNodeSnapshot(bounds = PixelRect(260, 700, 340, 780), text = "3"),
            SensitiveNodeSnapshot(bounds = PixelRect(360, 700, 440, 780), text = "4"),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(plan.omitImage)
        // 1 inline + 2 same-row (label+value) + 5 below (label+4 cells) = 8 rects
        assertEquals(8, plan.maskRects.size)
    }

    @Test
    fun `omits whole screenshot when a strong secret display label has no locatable value`() {
        val nodes = listOf(
            // E.g. canvas/image renders the actual digits so the a11y tree only exposes the label
            SensitiveNodeSnapshot(
                bounds = PixelRect(80, 300, 320, 370),
                text = "验证码：",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(80, 900, 900, 1020),
                text = "确认",
                clickable = true,
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
        )
        assertTrue(plan.omitImage)
        assertTrue(plan.maskRects.isEmpty())
        assertTrue(plan.omitReason!!.contains("omitted", ignoreCase = true))
    }

    @Test
    fun `harmless action buttons with password or code words do not trigger redaction or omission`() {
        val nodes = listOf(
            SensitiveNodeSnapshot(bounds = PixelRect(700, 400, 1000, 480), text = "获取验证码", clickable = true),
            SensitiveNodeSnapshot(bounds = PixelRect(60, 520, 320, 580), text = "忘记密码？", clickable = true),
            SensitiveNodeSnapshot(bounds = PixelRect(60, 620, 360, 680), text = "密码登录", clickable = true),
            SensitiveNodeSnapshot(bounds = PixelRect(60, 720, 420, 780), text = "Forgot password", clickable = true),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
        )
        assertFalse(plan.omitImage)
        assertTrue(plan.maskRects.isEmpty())
    }

    @Test
    fun `masks nodes matching Redactor registered credentials and high-confidence patterns`() {
        val registeredSecret = "my-super-secret-provider-key-998877"
        val nodes = listOf(
            SensitiveNodeSnapshot(
                bounds = PixelRect(40, 200, 1000, 300),
                text = "Key: $registeredSecret",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(40, 350, 1000, 450),
                text = "sk-proj-1234567890abcdefghijklmnop",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(40, 500, 1000, 600),
                text = "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQEFA",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(40, 650, 600, 730),
                text = "Normal status text",
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            credentials = setOf(registeredSecret),
        )
        assertFalse(plan.omitImage)
        assertEquals(3, plan.maskRects.size)
    }

    @Test
    fun `maps window-offset screen coordinates into scaled bitmap coordinates accurately`() {
        // Split-screen or floating window starting at (100, 200) of size 500x1000,
        // captured into a 250x500 bitmap (0.5x scale).
        val windowOrigin = PixelRect(100, 200, 600, 1200)
        val nodes = listOf(
            SensitiveNodeSnapshot(
                bounds = PixelRect(200, 400, 400, 500),
                isPassword = true,
                editable = true,
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = windowOrigin,
            bitmapWidth = 250,
            bitmapHeight = 500,
            paddingPx = 0,
        )
        assertFalse(plan.omitImage)
        assertEquals(listOf(PixelRect(50, 100, 150, 150)), plan.maskRects)
    }

    @Test
    fun `sanitizeElementLabel masks sensitive editable values and Redactor hits`() {
        assertEquals(
            "",
            PhoneUseScreenshotRedactor.sanitizeElementLabel(
                rawLabel = "482910",
                isPassword = false,
                editable = true,
                hintText = "请输入验证码",
                contentDescription = null,
                resourceId = "com.demo:id/otp_input",
            ),
        )
        // Hint itself is safe to expose when field is empty
        assertEquals(
            "请输入验证码",
            PhoneUseScreenshotRedactor.sanitizeElementLabel(
                rawLabel = "请输入验证码",
                isPassword = false,
                editable = true,
                hintText = "请输入验证码",
                contentDescription = null,
                resourceId = "com.demo:id/otp_input",
            ),
        )
        val redacted = PhoneUseScreenshotRedactor.sanitizeElementLabel(
            rawLabel = "Token sk-proj-1234567890abcdefghijklmnop",
            isPassword = false,
            editable = false,
            hintText = null,
            contentDescription = null,
            resourceId = null,
        )
        assertFalse(redacted.contains("sk-proj-"))
        assertTrue(redacted.contains("<redacted"))
    }
}
