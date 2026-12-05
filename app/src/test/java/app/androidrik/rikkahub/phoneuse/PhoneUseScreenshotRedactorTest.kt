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

    @Test
    fun `harmless action substrings do not bypass real inline or adjacent secret values`() {
        // 1. SMS containing "发送验证码" + real code
        val smsPlan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = listOf(
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 120, 1040, 220),
                    text = "已向您发送验证码 482910，请勿泄露",
                ),
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 260, 1040, 360),
                    text = "重置密码成功，临时密码：Abcd1234",
                ),
            ),
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(smsPlan.omitImage)
        assertEquals(2, smsPlan.maskRects.size)

        // 2. Header "请输入验证码" above 6 non-editable single-digit boxes
        val otpBoxesPlan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = listOf(
                SensitiveNodeSnapshot(bounds = PixelRect(60, 300, 420, 370), text = "请输入验证码"),
                SensitiveNodeSnapshot(bounds = PixelRect(60, 420, 150, 520), text = "4"),
                SensitiveNodeSnapshot(bounds = PixelRect(180, 420, 270, 520), text = "8"),
                SensitiveNodeSnapshot(bounds = PixelRect(300, 420, 390, 520), text = "2"),
                SensitiveNodeSnapshot(bounds = PixelRect(420, 420, 510, 520), text = "9"),
                SensitiveNodeSnapshot(bounds = PixelRect(540, 420, 630, 520), text = "1"),
                SensitiveNodeSnapshot(bounds = PixelRect(660, 420, 750, 520), text = "0"),
            ),
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(otpBoxesPlan.omitImage)
        assertEquals(6, otpBoxesPlan.maskRects.size)
    }

    @Test
    fun `masks pre-label codes, bracketed codes, and omits clickable banners with unlocatable values`() {
        val inlineVariants = PhoneUseScreenshotRedactor.planRedactions(
            nodes = listOf(
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 100, 1000, 180),
                    text = "482910 is your GitHub authentication code",
                ),
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 220, 1000, 300),
                    text = "【美团】839201（登录验证码，5分钟内有效）",
                ),
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 340, 1000, 420),
                    text = "您的验证码是【918273】",
                ),
            ),
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(inlineVariants.omitImage)
        assertEquals(3, inlineVariants.maskRects.size)

        // Clickable card showing a secret label whose value is drawn on canvas -> must still omit
        val clickableSecret = PhoneUseScreenshotRedactor.planRedactions(
            nodes = listOf(
                SensitiveNodeSnapshot(
                    bounds = PixelRect(40, 200, 1000, 360),
                    text = "动态码：",
                    clickable = true,
                ),
            ),
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
        )
        assertTrue(clickableSecret.omitImage)
    }

    @Test
    fun `detects visible-password inputType variations, merges pre-post plans, and ignores giant wrapper containers`() {
        // TYPE_CLASS_TEXT (0x1) | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD (0x90)
        assertTrue(PhoneUseScreenshotRedactor.isPasswordInputType(0x01 or 0x90))
        // TYPE_CLASS_TEXT (0x1) | TYPE_TEXT_VARIATION_WEB_PASSWORD (0xe0)
        assertTrue(PhoneUseScreenshotRedactor.isPasswordInputType(0x01 or 0xe0))
        // TYPE_CLASS_NUMBER (0x2) | TYPE_NUMBER_VARIATION_PASSWORD (0x10)
        assertTrue(PhoneUseScreenshotRedactor.isPasswordInputType(0x02 or 0x10))
        // Ordinary text / number inputs
        assertFalse(PhoneUseScreenshotRedactor.isPasswordInputType(0x01))
        assertFalse(PhoneUseScreenshotRedactor.isPasswordInputType(0x02))

        val pre = ScreenshotRedactionPlan(maskRects = listOf(PixelRect(10, 10, 100, 50)))
        val post = ScreenshotRedactionPlan(maskRects = listOf(PixelRect(10, 200, 100, 250)))
        assertEquals(2, PhoneUseScreenshotRedactor.mergePlans(pre, post).maskRects.size)
        val omitted = ScreenshotRedactionPlan(maskRects = emptyList(), omitImage = true, omitReason = "secret")
        assertTrue(PhoneUseScreenshotRedactor.mergePlans(pre, omitted).omitImage)

        // Giant root wrapper should NOT be matched as same-row value, while nested EditText in TextInputLayout IS masked
        val nodes = listOf(
            SensitiveNodeSnapshot(
                bounds = PixelRect(0, 0, 1080, 2400),
                contentDescription = "Main screen container",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(60, 400, 1020, 560),
                text = "密码",
            ),
            SensitiveNodeSnapshot(
                bounds = PixelRect(80, 440, 1000, 540),
                text = "myPlainVisiblePass",
                editable = true,
            ),
        )
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = nodes,
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(plan.omitImage)
        // Wrapper TextInputLayout (60,400,1020,560) subsumes child EditText, and root (0,0,1080,2400) is NOT masked
        assertEquals(listOf(PixelRect(60, 400, 1020, 560)), plan.maskRects)
    }

    @Test
    fun `harmless password actions do not mask ordinary adjacent inputs`() {
        val plan = PhoneUseScreenshotRedactor.planRedactions(
            nodes = listOf(
                SensitiveNodeSnapshot(
                    bounds = PixelRect(60, 300, 360, 380),
                    text = "密码登录",
                    clickable = true,
                ),
                SensitiveNodeSnapshot(
                    bounds = PixelRect(60, 440, 1000, 580),
                    text = "13800138000",
                    hintText = "手机号",
                    resourceId = "com.demo:id/phone_input",
                    editable = true,
                ),
            ),
            windowOrigin = fullOrigin,
            bitmapWidth = 1080,
            bitmapHeight = 2400,
            paddingPx = 0,
        )
        assertFalse(plan.omitImage)
        assertTrue(plan.maskRects.isEmpty())
    }

    @Test
    fun `explicit password prompts mask adjacent inputs without sensitive metadata`() {
        for (prompt in listOf("请输入密码", "Enter password", "Enter PIN")) {
            val inputBounds = PixelRect(60, 440, 1000, 580)
            val plan = PhoneUseScreenshotRedactor.planRedactions(
                nodes = listOf(
                    SensitiveNodeSnapshot(
                        bounds = PixelRect(60, 300, 360, 380),
                        text = prompt,
                    ),
                    SensitiveNodeSnapshot(
                        bounds = inputBounds,
                        text = "plain-text-password",
                        isPassword = false,
                        editable = true,
                    ),
                ),
                windowOrigin = fullOrigin,
                bitmapWidth = 1080,
                bitmapHeight = 2400,
                paddingPx = 0,
            )
            assertFalse("Expected image for $prompt", plan.omitImage)
            assertEquals("Expected adjacent password input for $prompt", listOf(inputBounds), plan.maskRects)
        }
    }

    @Test
    fun `sanitizeElementLabel removes inline static verification and password values`() {
        val inlineSecrets = listOf(
            "您的验证码为 482910，5分钟内有效",
            "482910 is your GitHub authentication code",
            "重置密码成功，临时密码：Abcd1234",
        )
        for (rawLabel in inlineSecrets) {
            assertEquals(
                "",
                PhoneUseScreenshotRedactor.sanitizeElementLabel(
                    rawLabel = rawLabel,
                    isPassword = false,
                    editable = false,
                    hintText = null,
                    contentDescription = null,
                    resourceId = null,
                ),
            )
        }
        assertEquals(
            "获取验证码",
            PhoneUseScreenshotRedactor.sanitizeElementLabel(
                rawLabel = "获取验证码",
                isPassword = false,
                editable = false,
                hintText = null,
                contentDescription = null,
                resourceId = null,
            ),
        )
    }
}
