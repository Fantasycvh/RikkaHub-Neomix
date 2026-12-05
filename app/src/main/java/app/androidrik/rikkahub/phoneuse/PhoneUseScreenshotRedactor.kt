package app.androidrik.rikkahub.phoneuse

import app.androidrik.rikkahub.data.ai.Redactor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Screen- or bitmap-space rectangle (Android-free for JVM unit testing). */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = right <= left || bottom <= top

    /** Vertical overlap ratio relative to the shorter box: 1.0 means same row. */
    fun rowOverlap(other: PixelRect): Double {
        val overlap = min(bottom, other.bottom) - max(top, other.top)
        if (overlap <= 0) return 0.0
        val shorter = min(height, other.height)
        return if (shorter <= 0) 0.0 else overlap.toDouble() / shorter
    }

    /** Horizontal overlap ratio relative to the narrower box. */
    fun columnOverlap(other: PixelRect): Double {
        val overlap = min(right, other.right) - max(left, other.left)
        if (overlap <= 0) return 0.0
        val narrower = min(width, other.width)
        return if (narrower <= 0) 0.0 else overlap.toDouble() / narrower
    }

    fun intersect(other: PixelRect): PixelRect? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) PixelRect(l, t, r, b) else null
    }

    fun containsRect(other: PixelRect): Boolean =
        !isEmpty && !other.isEmpty &&
            left <= other.left && top <= other.top &&
            right >= other.right && bottom >= other.bottom
}

/**
 * Snapshot of a visible accessibility node used for screenshot redaction.
 * Collected over the full window tree (not capped by MAX_ELEMENTS = 150) so sensitive fields
 * further down the hierarchy are never missed.
 */
data class SensitiveNodeSnapshot(
    val bounds: PixelRect,
    val text: String? = null,
    val contentDescription: String? = null,
    val hintText: String? = null,
    val resourceId: String? = null,
    val isPassword: Boolean = false,
    val editable: Boolean = false,
    val clickable: Boolean = false,
)

data class ScreenshotRedactionPlan(
    /** Bitmap-space rectangles to be irreversibly painted over before encoding. */
    val maskRects: List<PixelRect>,
    /** True when a secret label was detected whose value region cannot be located safely. */
    val omitImage: Boolean = false,
    val omitReason: String? = null,
)

/**
 * Pixel-level sensitive area locator for Phone Use screenshots (adapted from dsh-go `98ffd708f`
 * and integrated with Neomix's [Redactor] L1/L2/L3 credential pipeline).
 *
 * Four layers:
 * 1. Password inputs (`isPassword == true`) are unconditionally masked.
 * 2. Editable fields whose hint / description / resourceId matches password, OTP, PIN, CVV,
 *    private key, or secret keywords are unconditionally masked.
 * 3. Any visible node whose text or description hits [Redactor] (registered provider/assistant
 *    credentials, sk-/AIza/AKIA/ghp_/github_pat_/JWT, PEM private key blocks) is masked.
 * 4. Static secret labels (verification codes, OTP, passwords with values, recovery phrases):
 *    - Inline value in the same node -> mask the node.
 *    - Adjacent value node on the same row (right) or directly below -> mask label + value(s).
 *    - Strong secret display label whose value cannot be located in the accessibility tree
 *      (e.g. rendered on canvas/image) -> set `omitImage = true` so the screenshot is omitted
 *      rather than risking pixel leakage.
 */
internal object PhoneUseScreenshotRedactor {

    private const val DEFAULT_MASK_PADDING_PX = 4

    // Verification code / OTP labels
    private val CODE_LABEL_REGEX = Regex(
        """验证码|校验码|动态码|安全码|短信码|verification\s*code|verify\s*code|auth(?:entication)?\s*code|security\s*code|(?<![\p{L}\p{N}_])(?:otp|one[-\s]?time(?:\s+(?:code|password|passcode))?)(?![\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE,
    )

    // Broader secret field labels (passwords, PIN, CVV, keys, seed phrases)
    private val SECRET_LABEL_REGEX = Regex(
        CODE_LABEL_REGEX.pattern +
            """|交易密码|支付密码|登录密码|锁屏密码|开机密码|密保|私钥|助记词|恢复码|密码|口令""" +
            """|(?<![\p{L}\p{N}_])(?:password|passcode|passphrase|pin\s*code|cvv|cvc|private\s*key|api\s*key|secret\s*key|access\s*key|access\s*token|recovery\s*phrase|seed\s*phrase)(?![\p{L}\p{N}_])""" +
            """|(?<![\p{L}\p{N}_])pin(?=\s*[:：=]|\s*(?:码|code|number|$))""",
        RegexOption.IGNORE_CASE,
    )

    // Strong labels that strongly imply a secret value is displayed when seen as non-action text
    private val STRONG_DISPLAY_SECRET_LABEL_REGEX = Regex(
        CODE_LABEL_REGEX.pattern +
            """|私钥|助记词|恢复码|交易密码|支付密码|(?<![\p{L}\p{N}_])(?:cvv|cvc|private\s*key|recovery\s*phrase|seed\s*phrase|secret\s*key|api\s*key|access\s*token)(?![\p{L}\p{N}_])""",
        RegexOption.IGNORE_CASE,
    )

    // Resource-id tokens (split on delimiters & camelCase) that identify sensitive inputs
    private val SECRET_ID_WORDS: Set<String> = setOf(
        "password", "passwd", "pwd", "passcode", "passphrase", "pin", "pincode",
        "otp", "onetime", "verifycode", "verificationcode", "authcode", "smscode",
        "securitycode", "cvv", "cvc", "secret", "secretkey", "apikey", "privatekey",
        "accesstoken", "token", "mnemonic", "seedphrase", "recoverycode",
    )

    // Verification code value: 4–8 digits (optionally separated by spaces/hyphens)
    private val CODE_VALUE_REGEX = Regex("""^(?:G-)?\p{Nd}(?:[\p{Zs}\t-]*\p{Nd}){3,7}$""", RegexOption.IGNORE_CASE)
    // Single-digit OTP cell (e.g. 6 separate boxes each holding "4")
    private val SINGLE_DIGIT_CELL_REGEX = Regex("""^\p{Nd}$""")
    // Code appearing AFTER the label in the same node, e.g. "验证码：482910", "您的验证码是【482910】", "Code: (G-123456)"
    private val INLINE_CODE_AFTER_LABEL_REGEX = Regex(
        """^[\s:：=【\[（("']*?(?:为|是|is)?[\s:：=【\[（("']*?(?:G-)?\p{Nd}(?:[\p{Zs}\t-]*\p{Nd}){3,7}(?![\p{Zs}\t-]*\p{Nd})""",
        RegexOption.IGNORE_CASE,
    )
    // Code appearing BEFORE the label in the same node, e.g. "482910 is your verification code", "【美团】482910（登录验证码）"
    private val INLINE_CODE_BEFORE_LABEL_REGEX = Regex(
        """(?<![\p{Nd}-])(?:G-)?\p{Nd}(?:[\p{Zs}\t-]*\p{Nd}){3,7}(?!\s*[年月日号秒分时元%])[\s】\]）)"'，,。.;；:：-]*(?:是|为|is)?[\s（(【\["']*[\p{L}\p{N}\s_-]{0,20}$""",
        RegexOption.IGNORE_CASE,
    )
    private val VALUE_PREFIX_REGEX = Regex("""^[\s:：=【\[（("']*?(?:为|是|is)?[\s:：=【\[（("']*""", RegexOption.IGNORE_CASE)
    private val COLON_SUFFIX_REGEX = Regex("""[:：=]\s*$""")
    private val PASSWORD_DOTS_REGEX = Regex("""[•●·∙⋅＊*]{2,}""")

    // Android android.text.InputType constants (kept Android-free for JVM unit tests)
    private const val INPUT_TYPE_MASK_CLASS = 0x0000000f
    private const val INPUT_TYPE_CLASS_TEXT = 0x00000001
    private const val INPUT_TYPE_CLASS_NUMBER = 0x00000002
    private const val INPUT_TYPE_MASK_VARIATION = 0x00000ff0
    private const val INPUT_TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    private const val INPUT_TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    private const val INPUT_TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    private const val INPUT_TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

    // Harmless action buttons / navigation items containing words like 密码 or 验证码
    private val NON_SECRET_ACTION_PHRASES: List<String> = listOf(
        "获取验证码", "发送验证码", "重新发送", "重发验证码", "收不到验证码", "语音验证码",
        "忘记密码", "找回密码", "修改密码", "重置密码", "设置密码", "更改密码", "记住密码",
        "密码登录", "密码登陆", "免密登录", "免密支付", "使用密码", "账号密码", "指纹密码",
        "面容密码", "手势密码", "密码管理", "密码保护", "安全与密码", "密码与安全", "隐私与安全",
        "显示密码", "隐藏密码", "查看密码", "请输入密码", "输入密码", "输入验证码", "请输入验证码",
        "get code", "send code", "resend code", "request code", "didn't receive",
        "forgot password", "reset password", "change password", "set password", "remember password",
        "sign in with password", "login with password", "use password", "password manager",
        "show password", "hide password", "enter password", "enter verification code", "enter otp",
        "enter pin", "enter code",
    )

    // Unlike navigation/actions, these labels explicitly describe the field below/next to them.
    // Keep generic adjacent editable fields masked even without password flags or sensitive metadata.
    private val EXPLICIT_INPUT_PROMPT_PHRASES: List<String> = listOf(
        "请输入密码", "输入密码", "请输入验证码", "输入验证码",
        "enter password", "enter verification code", "enter otp", "enter pin", "enter code",
    )

    private val ORDINARY_BUTTONS: Set<String> = setOf(
        "继续", "下一步", "上一步", "返回", "取消", "确定", "确认", "完成", "关闭", "登录", "登陆", "注册",
        "显示", "隐藏", "查看", "复制", "保存", "重试", "刷新", "应用", "跳过", "是", "否", "连接", "断开",
        "获取", "发送", "重发", "修改", "重置", "忘记", "必填", "选填", "可选",
        "continue", "next", "previous", "back", "cancel", "ok", "okay", "confirm", "done", "close",
        "login", "log in", "sign in", "register", "sign up", "show", "hide", "copy", "save", "retry",
        "refresh", "apply", "skip", "yes", "no", "connect", "disconnect", "get", "send", "resend",
        "required", "optional",
    )

    fun planRedactions(
        nodes: List<SensitiveNodeSnapshot>,
        windowOrigin: PixelRect,
        bitmapWidth: Int,
        bitmapHeight: Int,
        credentials: Set<String> = emptySet(),
        paddingPx: Int = DEFAULT_MASK_PADDING_PX,
    ): ScreenshotRedactionPlan {
        if (nodes.isEmpty() || windowOrigin.isEmpty || bitmapWidth <= 0 || bitmapHeight <= 0) {
            return ScreenshotRedactionPlan(emptyList())
        }

        val screenRects = mutableListOf<PixelRect>()
        val maskedNodeIndices = mutableSetOf<Int>()
        var omitImage = false

        // Layer 1 & 2 & 3: Direct sensitive nodes (password, sensitive editable inputs, Redactor hits)
        for ((index, node) in nodes.withIndex()) {
            if (node.bounds.isEmpty) continue
            val directHit = node.isPassword ||
                (node.editable && isSensitiveFieldMetadata(node.hintText, node.contentDescription, node.resourceId)) ||
                hasRedactorHit(node.text, credentials) ||
                hasRedactorHit(node.contentDescription, credentials)
            if (directHit) {
                screenRects += node.bounds
                maskedNodeIndices += index
            }
        }

        // Layer 4: Static secret labels + inline or adjacent values (dsh-go 98ffd708f).
        // IMPORTANT: Do NOT skip 4a/4b on harmless action phrases ("发送验证码", "请输入验证码", "重置密码"),
        // because real SMS/banners ("已向您发送验证码 482910") or OTP box headers ("请输入验证码" above 6 cells)
        // contain those exact substrings. Only use harmless-phrase suppression at 4c when no value exists.
        for ((index, node) in nodes.withIndex()) {
            if (index in maskedNodeIndices) continue
            val rawText = node.text?.trim().orEmpty().ifEmpty { node.contentDescription?.trim().orEmpty() }
            if (rawText.isEmpty()) continue

            val matches = SECRET_LABEL_REGEX.findAll(rawText).toList()
            if (matches.isEmpty()) continue

            val harmlessActionOrPrompt = isHarmlessActionOrPrompt(rawText)
            val isCodeLabel = matches.any { CODE_LABEL_REGEX.matches(it.value) }
            val hasColonHint = COLON_SUFFIX_REGEX.containsMatchIn(rawText)
            val isStrongDisplayLabel = isCodeLabel ||
                hasColonHint ||
                STRONG_DISPLAY_SECRET_LABEL_REGEX.containsMatchIn(rawText)

            // 4a. Check inline value in the same node (either after OR before any matched label)
            val inlineMatched = hasInlineSecret(rawText, matches)
            if (inlineMatched) {
                if (!node.bounds.isEmpty) {
                    screenRects += node.bounds
                    maskedNodeIndices += index
                } else {
                    omitImage = true
                }
                continue
            }

            // 4b. Search adjacent value nodes (nested input, same row right, or directly below)
            if (node.bounds.isEmpty) {
                if (isStrongDisplayLabel && !harmlessActionOrPrompt) omitImage = true
                continue
            }
            val adjacentValues = findAdjacentValueNodes(
                labelIndex = index,
                labelRect = node.bounds,
                expectCode = isCodeLabel,
                // Navigation/actions (e.g. "密码登录") may sit next to an ordinary phone/account
                // field. Explicit input prompts (e.g. "请输入密码") must keep masking their adjacent
                // editable field even when that field has no sensitive metadata or password type.
                requireSensitiveInputMetadata = harmlessActionOrPrompt &&
                    !isCodeLabel &&
                    !isExplicitInputPrompt(rawText),
                nodes = nodes,
                windowWidth = windowOrigin.width,
            )
            if (adjacentValues.isNotEmpty()) {
                if (!harmlessActionOrPrompt) {
                    screenRects += node.bounds
                    maskedNodeIndices += index
                }
                for (valueIdx in adjacentValues) {
                    val valueBounds = nodes[valueIdx].bounds
                    if (!valueBounds.isEmpty) {
                        screenRects += valueBounds
                        maskedNodeIndices += valueIdx
                    }
                }
            } else if (isStrongDisplayLabel && !harmlessActionOrPrompt) {
                // Strong secret display label whose value could not be located in the a11y tree
                // (even if the banner/card itself is clickable): omit the whole image rather than leaking.
                omitImage = true
            }
        }

        if (omitImage) {
            return ScreenshotRedactionPlan(
                maskRects = emptyList(),
                omitImage = true,
                omitReason = "Detected a sensitive field label (such as a verification code, password, or secret) " +
                    "whose value region could not be reliably located for pixel redaction; omitted the screenshot for safety.",
            )
        }

        val mapped = mapRectsToBitmap(
            screenRects = screenRects,
            windowOrigin = windowOrigin,
            bitmapWidth = bitmapWidth,
            bitmapHeight = bitmapHeight,
            paddingPx = paddingPx,
        )
        return ScreenshotRedactionPlan(maskRects = mapped, omitImage = false)
    }

    /** Detects an inline secret displayed after or before a secret label. */
    private fun hasInlineSecret(rawText: String, matches: List<MatchResult>): Boolean =
        matches.anyIndexed { pos, match ->
            val prevEnd = if (pos > 0) matches[pos - 1].range.last + 1 else 0
            val head = rawText.substring(prevEnd, match.range.first)
            val end = matches.getOrNull(pos + 1)?.range?.first ?: rawText.length
            val tail = rawText.substring(match.range.last + 1, end)
            val code = CODE_LABEL_REGEX.matches(match.value)
            if (code) {
                INLINE_CODE_AFTER_LABEL_REGEX.containsMatchIn(tail) ||
                    INLINE_CODE_BEFORE_LABEL_REGEX.containsMatchIn(head)
            } else {
                hasInlineSecretValue(tail)
            }
        }

    /**
     * Text-side label guard aligned with screenshot redaction so `observe` does not leak
     * registered credentials or values inside non-`isPassword` OTP/secret input fields.
     */
    fun sanitizeElementLabel(
        rawLabel: String,
        isPassword: Boolean,
        editable: Boolean,
        hintText: String?,
        contentDescription: String?,
        resourceId: String?,
        credentials: Set<String> = emptySet(),
    ): String {
        if (isPassword || rawLabel.isEmpty()) return ""
        // Match the screenshot-side Layer 4 rule: static SMS/banner text must not reach the
        // model merely because it is rendered in a non-editable accessibility node.
        if (hasInlineSecret(rawLabel, SECRET_LABEL_REGEX.findAll(rawLabel).toList())) return ""
        if (editable && isSensitiveFieldMetadata(hintText, contentDescription, resourceId)) {
            val trimmedHint = hintText?.trim().orEmpty()
            return if (trimmedHint.isNotEmpty() && rawLabel.trim() == trimmedHint) rawLabel else ""
        }
        val redacted = Redactor.redact(rawLabel, credentials)
        return if (redacted.counts.isEmpty()) rawLabel else redacted.text
    }

    /**
     * Detects password variations on `AccessibilityNodeInfo.inputType`, including
     * `TYPE_TEXT_VARIATION_VISIBLE_PASSWORD` when the user taps "show password" (where `isPassword` flips to false).
     */
    fun isPasswordInputType(inputType: Int): Boolean {
        val cls = inputType and INPUT_TYPE_MASK_CLASS
        val variation = inputType and INPUT_TYPE_MASK_VARIATION
        return when (cls) {
            INPUT_TYPE_CLASS_TEXT ->
                variation == INPUT_TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == INPUT_TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == INPUT_TYPE_TEXT_VARIATION_WEB_PASSWORD
            INPUT_TYPE_CLASS_NUMBER ->
                variation == INPUT_TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** Merges pre-capture and post-capture redaction plans to close the screenshot TOCTOU window. */
    fun mergePlans(first: ScreenshotRedactionPlan, second: ScreenshotRedactionPlan): ScreenshotRedactionPlan {
        if (first.omitImage) return first
        if (second.omitImage) return second
        if (second.maskRects.isEmpty()) return first
        if (first.maskRects.isEmpty()) return second
        return ScreenshotRedactionPlan(
            maskRects = deduplicate(first.maskRects + second.maskRects),
            omitImage = false,
        )
    }

    internal fun isSensitiveFieldMetadata(
        hintText: String?,
        contentDescription: String?,
        resourceId: String?,
    ): Boolean {
        for (value in listOf(hintText, contentDescription)) {
            val text = value?.trim().orEmpty()
            if (text.isNotEmpty() && SECRET_LABEL_REGEX.containsMatchIn(text)) return true
        }
        return idWords(resourceId).any { it in SECRET_ID_WORDS }
    }

    internal fun idWords(viewId: String?): List<String> {
        if (viewId.isNullOrBlank()) return emptyList()
        val tail = viewId.substringAfterLast(":id/").substringAfterLast('/')
        val words = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                words += current.toString().lowercase()
                current.setLength(0)
            }
        }
        for ((index, ch) in tail.withIndex()) {
            when {
                !ch.isLetterOrDigit() -> flush()
                ch.isUpperCase() && index > 0 && tail[index - 1].isLowerCase() -> {
                    flush()
                    current.append(ch)
                }
                else -> current.append(ch)
            }
        }
        flush()
        return words + words.zipWithNext { a, b -> a + b }
    }

    private fun hasRedactorHit(text: String?, credentials: Set<String>): Boolean {
        if (text.isNullOrBlank()) return false
        return Redactor.redact(text, credentials).counts.isNotEmpty()
    }

    private fun isHarmlessActionOrPrompt(text: String): Boolean {
        val normalized = text.trim().lowercase()
        if (normalized in ORDINARY_BUTTONS) return true
        return NON_SECRET_ACTION_PHRASES.any { phrase -> normalized.contains(phrase) }
    }

    private fun isExplicitInputPrompt(text: String): Boolean {
        val normalized = text.trim().lowercase()
        return EXPLICIT_INPUT_PROMPT_PHRASES.any { phrase -> normalized.contains(phrase) }
    }

    private fun hasInlineSecretValue(tail: String): Boolean {
        val prefixMatch = VALUE_PREFIX_REGEX.find(tail) ?: return false
        val prefix = prefixMatch.value
        val value = tail.removePrefix(prefix).trim()
        if (!isPlausibleSecretValue(value)) return false
        return prefix.isNotEmpty() || value.all { it.isDigit() } || PASSWORD_DOTS_REGEX.matches(value)
    }

    private fun isPlausibleSecretValue(raw: String): Boolean {
        val cleaned = VALUE_PREFIX_REGEX.replaceFirst(raw, "").trim()
        if (cleaned.isEmpty()) return false
        if (cleaned.first() in "(（[【{") return false
        val stripped = cleaned.trim { it.isWhitespace() || it in ">›»→←«‹" }.lowercase()
        if (stripped.isEmpty() || stripped in ORDINARY_BUTTONS) return false
        if (isHarmlessActionOrPrompt(stripped)) return false
        return true
    }

    private fun findAdjacentValueNodes(
        labelIndex: Int,
        labelRect: PixelRect,
        expectCode: Boolean,
        requireSensitiveInputMetadata: Boolean,
        nodes: List<SensitiveNodeSnapshot>,
        windowWidth: Int,
    ): List<Int> {
        val maxRightGap = max((windowWidth * 0.55f).toInt(), labelRect.height * 10)
        val maxBelowGap = max((labelRect.height * 3.5f).toInt(), 200)
        val maxSiblingHeight = max(labelRect.height * 4, 280)

        fun isCandidateText(node: SensitiveNodeSnapshot): Boolean {
            if (node.isPassword) return true
            if (node.editable) {
                return !requireSensitiveInputMetadata ||
                    isSensitiveFieldMetadata(node.hintText, node.contentDescription, node.resourceId)
            }
            // Reject enclosing layout containers or giant wrappers whose contentDescription
            // would otherwise score rowOverlap = 1.0 and black out unrelated screen regions.
            if (node.bounds.containsRect(labelRect) || node.bounds.height > maxSiblingHeight) {
                return false
            }
            val text = node.text?.trim().orEmpty().ifEmpty { node.contentDescription?.trim().orEmpty() }
            if (text.isEmpty()) return false
            if (SECRET_LABEL_REGEX.containsMatchIn(text)) return false
            return if (expectCode) {
                CODE_VALUE_REGEX.matches(text) || SINGLE_DIGIT_CELL_REGEX.matches(text)
            } else {
                isPlausibleSecretValue(text)
            }
        }

        // 0. Nested editable/password input inside a wrapper label (e.g. Material TextInputLayout)
        val nestedInputs = nodes.indices.filter { idx ->
            idx != labelIndex &&
                !nodes[idx].bounds.isEmpty &&
                (nodes[idx].isPassword ||
                    (nodes[idx].editable &&
                        (!requireSensitiveInputMetadata ||
                            isSensitiveFieldMetadata(
                                nodes[idx].hintText,
                                nodes[idx].contentDescription,
                                nodes[idx].resourceId,
                            )))) &&
                labelRect.containsRect(nodes[idx].bounds)
        }
        if (nestedInputs.isNotEmpty()) return nestedInputs

        // 1. Same-row right candidates
        val sameRow = mutableListOf<Int>()
        for ((idx, cand) in nodes.withIndex()) {
            if (idx == labelIndex || cand.bounds.isEmpty) continue
            if (!isCandidateText(cand)) continue
            if (labelRect.rowOverlap(cand.bounds) >= 0.35 &&
                cand.bounds.left >= labelRect.left &&
                cand.bounds.left - labelRect.right <= maxRightGap
            ) {
                sameRow += idx
            }
        }
        if (sameRow.isNotEmpty()) {
            val sorted = sameRow.sortedBy { nodes[it].bounds.left }
            return if (expectCode && sorted.all { SINGLE_DIGIT_CELL_REGEX.matches(nodes[it].text?.trim().orEmpty()) }) {
                sorted
            } else {
                listOf(sorted.first())
            }
        }

        // 2. Directly-below candidates
        val below = mutableListOf<Int>()
        for ((idx, cand) in nodes.withIndex()) {
            if (idx == labelIndex || cand.bounds.isEmpty) continue
            if (!isCandidateText(cand)) continue
            val verticalGap = cand.bounds.top - labelRect.bottom
            if (verticalGap in (-labelRect.height / 3)..maxBelowGap) {
                val aligned = labelRect.columnOverlap(cand.bounds) > 0.0 ||
                    kotlin.math.abs(cand.bounds.left - labelRect.left) <= max(labelRect.width, 160)
                if (aligned) below += idx
            }
        }
        if (below.isEmpty()) return emptyList()

        val sortedBelow = below.sortedBy { nodes[it].bounds.top }
        val anchorIdx = sortedBelow.first()
        val firstRowBox = nodes[anchorIdx].bounds
        if (!expectCode) return listOf(anchorIdx)

        // Collect all split OTP boxes across the full row below (e.g. a narrow "验证码" label
        // above 4–6 digit boxes spanning the entire screen width), expanding horizontally from
        // the anchored row so trailing digit cells are never missed.
        val rowCodeCells = nodes.indices.filter { idx ->
            idx != labelIndex &&
                !nodes[idx].bounds.isEmpty &&
                firstRowBox.rowOverlap(nodes[idx].bounds) >= 0.4 &&
                (nodes[idx].editable || SINGLE_DIGIT_CELL_REGEX.matches(nodes[idx].text?.trim().orEmpty()))
        }.sortedBy { nodes[it].bounds.left }

        if (rowCodeCells.size > 1 && anchorIdx in rowCodeCells) {
            val maxCellGap = max(firstRowBox.width * 2, 180)
            val anchorPos = rowCodeCells.indexOf(anchorIdx)
            var start = anchorPos
            while (start > 0) {
                val prev = nodes[rowCodeCells[start - 1]].bounds
                val curr = nodes[rowCodeCells[start]].bounds
                if (curr.left - prev.right <= maxCellGap) start-- else break
            }
            var end = anchorPos
            while (end < rowCodeCells.lastIndex) {
                val curr = nodes[rowCodeCells[end]].bounds
                val next = nodes[rowCodeCells[end + 1]].bounds
                if (next.left - curr.right <= maxCellGap) end++ else break
            }
            return rowCodeCells.subList(start, end + 1)
        }
        return listOf(anchorIdx)
    }

    internal fun mapRectsToBitmap(
        screenRects: List<PixelRect>,
        windowOrigin: PixelRect,
        bitmapWidth: Int,
        bitmapHeight: Int,
        paddingPx: Int = DEFAULT_MASK_PADDING_PX,
    ): List<PixelRect> {
        if (screenRects.isEmpty() || windowOrigin.isEmpty || bitmapWidth <= 0 || bitmapHeight <= 0) {
            return emptyList()
        }
        val sx = bitmapWidth.toDouble() / windowOrigin.width
        val sy = bitmapHeight.toDouble() / windowOrigin.height
        val pad = paddingPx.coerceAtLeast(0)

        val mapped = mutableListOf<PixelRect>()
        for (rect in screenRects) {
            val clipped = rect.intersect(windowOrigin) ?: continue
            val left = (floor((clipped.left - windowOrigin.left) * sx).toInt() - pad).coerceIn(0, bitmapWidth)
            val top = (floor((clipped.top - windowOrigin.top) * sy).toInt() - pad).coerceIn(0, bitmapHeight)
            val right = (ceil((clipped.right - windowOrigin.left) * sx).toInt() + pad).coerceIn(0, bitmapWidth)
            val bottom = (ceil((clipped.bottom - windowOrigin.top) * sy).toInt() + pad).coerceIn(0, bitmapHeight)
            val out = PixelRect(left, top, right, bottom)
            if (!out.isEmpty) mapped += out
        }
        return deduplicate(mapped)
    }

    private fun deduplicate(rects: List<PixelRect>): List<PixelRect> {
        if (rects.size <= 1) return rects
        val out = mutableListOf<PixelRect>()
        for (rect in rects) {
            val contained = out.any { existing ->
                existing.left <= rect.left &&
                    existing.top <= rect.top &&
                    existing.right >= rect.right &&
                    existing.bottom >= rect.bottom
            }
            if (!contained) {
                out.removeAll { existing ->
                    rect.left <= existing.left &&
                        rect.top <= existing.top &&
                        rect.right >= existing.right &&
                        rect.bottom >= existing.bottom
                }
                out += rect
            }
        }
        return out
    }

    private inline fun <T> List<T>.anyIndexed(predicate: (index: Int, T) -> Boolean): Boolean {
        for (i in indices) {
            if (predicate(i, this[i])) return true
        }
        return false
    }
}
