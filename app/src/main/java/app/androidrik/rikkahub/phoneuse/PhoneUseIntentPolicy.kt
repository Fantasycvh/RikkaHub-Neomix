package app.androidrik.rikkahub.phoneuse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI

/**
 * Typed extra payload passed to Android [android.content.Intent.putExtra].
 * Kept Android-free so policy parsing and validation are 100% JVM-tested.
 */
sealed interface PhoneIntentExtraValue {
    data class BoolValue(val value: Boolean) : PhoneIntentExtraValue
    data class IntValue(val value: Int) : PhoneIntentExtraValue
    data class LongValue(val value: Long) : PhoneIntentExtraValue
    data class DoubleValue(val value: Double) : PhoneIntentExtraValue
    data class StringValue(val value: String) : PhoneIntentExtraValue
    data class IntListValue(val values: List<Int>) : PhoneIntentExtraValue
    data class StringListValue(val values: List<String>) : PhoneIntentExtraValue
}

data class PhoneIntentRequest(
    val action: String,
    val dataUri: String? = null,
    val packageName: String? = null,
    val mimeType: String? = null,
    val extras: Map<String, PhoneIntentExtraValue> = emptyMap(),
)

data class PhoneIntentResult(
    val fired: Boolean,
    val resolvedActivity: String? = null,
    val blockedPackage: String? = null,
    val reason: String? = null,
)

data class ResolvedIntentTarget(
    val packageName: String,
    val className: String,
    val exported: Boolean,
)

sealed interface IntentTargetVerdict {
    data class Allowed(val resolvedActivity: String?) : IntentTargetVerdict
    data class Blocked(val packageName: String, val isSelf: Boolean) : IntentTargetVerdict
    data class NotFound(val reason: String) : IntentTargetVerdict
}

/**
 * Security policy for Phone Use `intent` action (#2410).
 *
 * Enforces four hard boundaries:
 * 1. Strict public action allowlist (rejects package install/delete, direct CALL, accessibility/admin settings).
 * 2. Safe URI scheme validation (rejects `content://`, `file://`, `intent://`, `android-app://`, credentials).
 * 3. Safe extras validation (blocks nested intent / stream URI smuggling and oversized payloads).
 * 4. Post-resolution package guard: prevents deep links or implicit intents from bypassing the
 *    payment/banking/user blocklist or targeting this app itself, and never targets non-exported activities.
 */
internal object PhoneUseIntentPolicy {
    private const val MAX_EXTRAS = 32
    private const val MAX_EXTRA_KEY_LENGTH = 128
    private const val MAX_EXTRA_STRING_LENGTH = 4_096
    private const val MAX_EXTRA_ARRAY_SIZE = 32
    private const val MAX_URI_LENGTH = 2_048

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val SCHEME_REGEX = Regex("^[a-z][a-z0-9+.-]{0,31}$")
    private val MIME_TYPE_REGEX = Regex("^[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+$")

    /**
     * Publicly documented, low-privilege activity actions.
     * Deliberately excludes CALL / CALL_PRIVILEGED / INSTALL_PACKAGE / UNINSTALL_PACKAGE / DELETE /
     * ACCESSIBILITY_SETTINGS / DEVICE_ADMIN / SECURITY_SETTINGS.
     */
    val ALLOWED_ACTIONS: Set<String> = setOf(
        // Alarm / Timer (AlarmClock)
        "android.intent.action.SET_ALARM",
        "android.intent.action.SET_TIMER",
        "android.intent.action.SHOW_ALARMS",
        "android.intent.action.SHOW_TIMERS",
        // Standard public user actions
        "android.intent.action.VIEW",
        "android.intent.action.SEND",
        "android.intent.action.SENDTO",
        "android.intent.action.DIAL",
        "android.intent.action.INSERT",
        "android.intent.action.EDIT",
        "android.intent.action.WEB_SEARCH",
        "android.intent.action.SEARCH",
        // Common non-sensitive system settings screens
        "android.settings.SETTINGS",
        "android.settings.WIFI_SETTINGS",
        "android.settings.BLUETOOTH_SETTINGS",
        "android.settings.SOUND_SETTINGS",
        "android.settings.DISPLAY_SETTINGS",
        "android.settings.DATE_SETTINGS",
        "android.settings.LOCALE_SETTINGS",
        "android.settings.AIRPLANE_MODE_SETTINGS",
        "android.settings.DATA_ROAMING_SETTINGS",
        "android.settings.LOCATION_SOURCE_SETTINGS",
        "android.settings.BATTERY_SAVER_SETTINGS",
        "android.settings.INTERNAL_STORAGE_SETTINGS",
        "android.settings.APPLICATION_SETTINGS",
        "android.settings.NOTIFICATION_SETTINGS",
        "android.settings.APP_NOTIFICATION_SETTINGS",
        "android.settings.NIGHT_DISPLAY_SETTINGS",
        "android.settings.CAST_SETTINGS",
        "android.settings.NFC_SETTINGS",
    )

    /** Schemes that can leak private files, target app details, bypass allowlists, or run scripts. */
    val BLOCKED_SCHEMES: Set<String> = setOf(
        "content",
        "file",
        "intent",
        "android-app",
        "package",
        "javascript",
        "data",
        "blob",
        "about",
    )

    /** Extra keys that could smuggle nested Intents or content URIs. */
    val BLOCKED_EXTRA_KEYS: Set<String> = setOf(
        "android.intent.extra.INTENT",
        "android.intent.extra.INITIAL_INTENTS",
        "android.intent.extra.ALTERNATE_INTENTS",
        "android.intent.extra.STREAM",
        "android.intent.extra.CHOOSER_TARGETS",
        "android.intent.extra.REPLACEMENT_EXTRAS",
        "android.intent.extra.CHOSEN_COMPONENT_INTENT_SENDER",
    )

    /** Extra keys that identify a target package (e.g. for APP_NOTIFICATION_SETTINGS) and must obey blocklists. */
    private val PACKAGE_TARGET_EXTRA_KEYS: Set<String> = setOf(
        "android.provider.extra.APP_PACKAGE",
        "app_package",
        "android.intent.extra.PACKAGE_NAME",
    )

    private val COERCE_INT_EXTRA_KEYS: Set<String> = setOf(
        "android.intent.extra.alarm.HOUR",
        "android.intent.extra.alarm.MINUTES",
        "android.intent.extra.alarm.LENGTH",
    )

    private val COERCE_BOOL_EXTRA_KEYS: Set<String> = setOf(
        "android.intent.extra.alarm.SKIP_UI",
        "android.intent.extra.alarm.VIBRATE",
    )

    private val SAFE_WEB_SCHEMES: Set<String> = setOf("http", "https")

    fun validateAndParse(
        params: JsonObject,
        ownPackageName: String,
        blockedPackages: Set<String>,
    ): PhoneIntentRequest {
        val action = (params["intent_action"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("intent_action is required.")
        require(action in ALLOWED_ACTIONS) {
            "intent_action '$action' is not allowed. Only allowlisted public actions are permitted."
        }

        val dataUri = (params["intent_data"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (dataUri != null) {
            validateUri(dataUri)
        }

        val packageName = (params["intent_package"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (packageName != null) {
            require(PACKAGE_NAME_REGEX.matches(packageName)) {
                "Invalid intent_package: '$packageName'."
            }
            check(packageName != ownPackageName) {
                "This app itself cannot be targeted by intent."
            }
            check(packageName !in blockedPackages) {
                "$packageName is blocked for safety. Tell the user to do this step themselves."
            }
        }

        val mimeType = (params["intent_type"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (mimeType != null) {
            require(MIME_TYPE_REGEX.matches(mimeType)) {
                "Invalid intent_type: '$mimeType'."
            }
        }

        val extrasElement = params["extras"]
        val extras = if (extrasElement == null || extrasElement is JsonPrimitive && extrasElement.contentOrNull == null) {
            emptyMap()
        } else {
            val obj = extrasElement as? JsonObject ?: error("extras must be a JSON object.")
            parseExtras(obj, ownPackageName, blockedPackages)
        }

        val resolvedMimeType = mimeType ?: if (action == "android.intent.action.SEND" && dataUri == null) {
            "text/plain"
        } else {
            null
        }

        return PhoneIntentRequest(
            action = action,
            dataUri = dataUri,
            packageName = packageName,
            mimeType = resolvedMimeType,
            extras = extras,
        )
    }

    internal fun validateUri(raw: String) {
        require(raw.length <= MAX_URI_LENGTH) { "intent_data exceeds max length ($MAX_URI_LENGTH)." }
        require(raw.none { it.isWhitespace() || it.isISOControl() }) {
            "intent_data must not contain whitespace or control characters."
        }
        val colon = raw.indexOf(':')
        require(colon > 0) { "intent_data must include a valid URI scheme." }
        val scheme = raw.substring(0, colon).lowercase()
        require(SCHEME_REGEX.matches(scheme)) { "Invalid URI scheme in intent_data: '$scheme'." }
        require(scheme !in BLOCKED_SCHEMES) {
            "URI scheme '$scheme' is blocked for safety in Phone Use intent."
        }
        if (scheme in SAFE_WEB_SCHEMES) {
            val parsed = runCatching { URI(raw) }.getOrNull()
                ?: error("intent_data is not a valid URL.")
            require(!parsed.host.isNullOrBlank()) { "HTTP(S) intent_data must include a host." }
            require(parsed.rawUserInfo == null) { "intent_data must not include embedded credentials." }
        } else if (raw.contains("://")) {
            val parsed = runCatching { URI(raw) }.getOrNull()
            require(parsed?.rawUserInfo == null) { "intent_data must not include embedded credentials." }
        }
    }

    private fun parseExtras(
        obj: JsonObject,
        ownPackageName: String,
        blockedPackages: Set<String>,
    ): Map<String, PhoneIntentExtraValue> {
        require(obj.size <= MAX_EXTRAS) { "Too many intent extras (max $MAX_EXTRAS)." }
        val result = LinkedHashMap<String, PhoneIntentExtraValue>(obj.size)
        for ((key, value) in obj) {
            require(key.isNotEmpty() && key.length <= MAX_EXTRA_KEY_LENGTH) {
                "Invalid extra key length: '$key'."
            }
            require(key !in BLOCKED_EXTRA_KEYS) {
                "Intent extra '$key' is blocked for safety."
            }
            val parsed = parseExtraValue(key, value)
            if (key in PACKAGE_TARGET_EXTRA_KEYS || key.lowercase() in PACKAGE_TARGET_EXTRA_KEYS) {
                val targetPkg = (parsed as? PhoneIntentExtraValue.StringValue)?.value?.trim()
                    ?: error("Extra '$key' must be a valid package name string.")
                require(PACKAGE_NAME_REGEX.matches(targetPkg)) {
                    "Invalid package name in extra '$key': '$targetPkg'."
                }
                check(targetPkg != ownPackageName) {
                    "This app itself cannot be targeted via extra '$key'."
                }
                check(targetPkg !in blockedPackages) {
                    "$targetPkg is blocked for safety. Tell the user to do this step themselves."
                }
            }
            result[key] = parsed
        }
        return result
    }

    private fun parseExtraValue(key: String, value: Any): PhoneIntentExtraValue = when (value) {
        is JsonPrimitive -> {
            if (value.isString) {
                val text = value.content
                require(text.length <= MAX_EXTRA_STRING_LENGTH) {
                    "Extra '$key' exceeds max string length ($MAX_EXTRA_STRING_LENGTH)."
                }
                // Models frequently stringify numeric/boolean AlarmClock extras ("7", "true");
                // Android Clock's getIntExtra / getBooleanExtra silently ignores String extras.
                when {
                    key in COERCE_INT_EXTRA_KEYS ->
                        text.trim().toIntOrNull()?.let { PhoneIntentExtraValue.IntValue(it) }
                            ?: error("Extra '$key' expects an integer, got '$text'.")
                    key in COERCE_BOOL_EXTRA_KEYS ->
                        text.trim().toBooleanStrictOrNull()?.let { PhoneIntentExtraValue.BoolValue(it) }
                            ?: error("Extra '$key' expects a boolean, got '$text'.")
                    else -> PhoneIntentExtraValue.StringValue(text)
                }
            } else {
                val bool = value.booleanOrNull
                val intVal = value.intOrNull
                val longVal = value.longOrNull
                val doubleVal = value.doubleOrNull
                when {
                    bool != null -> PhoneIntentExtraValue.BoolValue(bool)
                    intVal != null -> PhoneIntentExtraValue.IntValue(intVal)
                    longVal != null -> PhoneIntentExtraValue.LongValue(longVal)
                    doubleVal != null && doubleVal.isFinite() -> PhoneIntentExtraValue.DoubleValue(doubleVal)
                    else -> error("Unsupported primitive value for extra '$key'.")
                }
            }
        }
        is JsonArray -> {
            require(value.size <= MAX_EXTRA_ARRAY_SIZE) {
                "Extra array '$key' exceeds max size ($MAX_EXTRA_ARRAY_SIZE)."
            }
            if (value.isEmpty()) {
                PhoneIntentExtraValue.StringListValue(emptyList())
            } else {
                val primitives = value.map {
                    it as? JsonPrimitive ?: error("Extra array '$key' only supports primitive elements.")
                }
                if (primitives.all { !it.isString && it.intOrNull != null }) {
                    PhoneIntentExtraValue.IntListValue(primitives.map { it.intOrNull!! })
                } else if (primitives.all { it.isString }) {
                    val strings = primitives.map { it.content }
                    require(strings.all { it.length <= MAX_EXTRA_STRING_LENGTH }) {
                        "Extra array '$key' contains an oversized string."
                    }
                    PhoneIntentExtraValue.StringListValue(strings)
                } else {
                    error("Extra array '$key' must be homogeneous integers or strings.")
                }
            }
        }
        else -> error("Unsupported value type for extra '$key'; nested objects are not allowed.")
    }

    /**
     * Evaluates the resolved Android activity candidates before calling `startActivity`.
     *
     * Rules:
     * - Non-exported activities are ignored (never bypass component export restrictions).
     * - If the default resolved activity is this app or a blocked package, reject immediately.
     * - For non-HTTP(S) deep links, if ANY exported handler is this app or a blocked package, reject
     *   (prevents custom-scheme links like `alipays://` or `weixin://` from bypassing the blocklist).
     * - If ALL exported handlers belong to this app or blocked packages, reject.
     * - If no exported handlers remain, return [IntentTargetVerdict.NotFound] (`fired = false`).
     */
    fun validateResolvedTargets(
        request: PhoneIntentRequest,
        defaultTarget: ResolvedIntentTarget?,
        candidateTargets: List<ResolvedIntentTarget>,
        ownPackageName: String,
        blockedPackages: Set<String>,
    ): IntentTargetVerdict {
        val exportedCandidates = candidateTargets.filter { it.exported }
        val effectiveDefault = defaultTarget?.takeIf { it.exported }

        fun isForbidden(pkg: String): Boolean = pkg == ownPackageName || pkg in blockedPackages

        // 1. Direct default target check. A forbidden package stays forbidden even if its
        // activity is named like an Android/OEM ResolverActivity or ChooserActivity.
        if (effectiveDefault != null && isForbidden(effectiveDefault.packageName)) {
            return IntentTargetVerdict.Blocked(
                packageName = effectiveDefault.packageName,
                isSelf = effectiveDefault.packageName == ownPackageName,
            )
        }

        // 2. Non-web deep link check: reject if any exported handler is forbidden
        val scheme = request.dataUri?.substringBefore(':')?.lowercase()
        val isCustomDeepLink = scheme != null && scheme !in SAFE_WEB_SCHEMES
        if (isCustomDeepLink) {
            exportedCandidates.firstOrNull { isForbidden(it.packageName) }?.let { forbidden ->
                return IntentTargetVerdict.Blocked(
                    packageName = forbidden.packageName,
                    isSelf = forbidden.packageName == ownPackageName,
                )
            }
        }

        // 3. No exported handlers at all (never treat a bare system resolver stub as a valid target)
        if (exportedCandidates.isEmpty()) {
            return IntentTargetVerdict.NotFound("No exported activity can handle ${request.action}.")
        }

        // 4. All exported handlers are forbidden
        val allowedCandidates = exportedCandidates.filterNot { isForbidden(it.packageName) }
        if (allowedCandidates.isEmpty()) {
            val first = exportedCandidates.first()
            return IntentTargetVerdict.Blocked(
                packageName = first.packageName,
                isSelf = first.packageName == ownPackageName,
            )
        }

        val chosen = when {
            effectiveDefault != null && !isSystemResolver(effectiveDefault) ->
                "${effectiveDefault.packageName}/${effectiveDefault.className}"
            allowedCandidates.size == 1 ->
                "${allowedCandidates.single().packageName}/${allowedCandidates.single().className}"
            effectiveDefault != null ->
                "${effectiveDefault.packageName}/${effectiveDefault.className}"
            else ->
                "${allowedCandidates.first().packageName}/${allowedCandidates.first().className}"
        }
        return IntentTargetVerdict.Allowed(chosen)
    }

    internal fun isSystemResolver(target: ResolvedIntentTarget): Boolean {
        if (target.packageName == "android" || target.packageName == "com.android.intentresolver") {
            return true
        }
        val simpleClass = target.className.substringAfterLast('.')
        return simpleClass.endsWith("ResolverActivity") || simpleClass.endsWith("ChooserActivity")
    }

    /** Short display name for tool UI (e.g. `android.intent.action.SET_ALARM` -> `SET_ALARM`). */
    fun shortActionName(action: String): String =
        action.substringAfterLast('.').ifBlank { action }
}
