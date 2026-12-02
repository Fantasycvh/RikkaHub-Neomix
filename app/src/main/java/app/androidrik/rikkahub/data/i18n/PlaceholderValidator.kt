package app.androidrik.rikkahub.data.i18n

/**
 * Validates `java.util.Formatter` placeholders between a source English string and a translated
 * candidate string.
 *
 * Rules:
 * - Supports implicit (`%s`, `%d`) and positional (`%1$s`, `%2$d`, `%1$.2f`) specifiers.
 * - Allows legal reordering of positional placeholders (e.g. `%1$s %2$d` -> `%2$d %1$s`).
 * - Ignores `%%` (literal percent) and `%n` (line separator).
 * - Rejects type mismatches, out-of-bounds indices, extra placeholders, or dangling unescaped `%`
 *   in formatted strings (where source has >= 1 placeholder) so runtime `String.format` never crashes.
 */
object PlaceholderValidator {
    enum class ArgFamily {
        STRING,
        INT,
        FLOAT,
        CHAR,
        BOOL,
        DATE_TIME,
    }

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Invalid(val reason: String) : ValidationResult
    }

    // Matches any '%' sequence so we can inspect both valid specifiers and malformed dangling '%'.
    private val FORMAT_SPECIFIER_REGEX = Regex(
        """%(?:(\d+)\$)?([-#+ 0,(<]*)(\d+)?(?:\.(\d+))?([tT][A-Za-z]|[a-zA-Z%])""",
    )

    internal fun extractSignature(text: String): Result<Map<Int, ArgFamily>> {
        val result = linkedMapOf<Int, ArgFamily>()
        var implicitIndex = 0
        var lastIndex = 0
        var pos = 0

        while (pos < text.length) {
            val percent = text.indexOf('%', pos)
            if (percent < 0) break

            val match = FORMAT_SPECIFIER_REGEX.matchAt(text, percent)
                ?: return Result.failure(IllegalArgumentException("Malformed '%' at offset $percent"))

            val conversion = match.groupValues[5]
            if (conversion == "%" || conversion == "n") {
                pos = match.range.last + 1
                continue
            }

            val explicitIndexStr = match.groupValues[1]
            val flags = match.groupValues[2]
            val argIndex = when {
                flags.contains('<') -> {
                    if (lastIndex <= 0) {
                        return Result.failure(IllegalArgumentException("Relative '<' flag with no previous argument"))
                    }
                    lastIndex
                }
                explicitIndexStr.isNotEmpty() -> {
                    val idx = explicitIndexStr.toIntOrNull()
                        ?: return Result.failure(IllegalArgumentException("Invalid argument index '$explicitIndexStr'"))
                    if (idx <= 0) {
                        return Result.failure(IllegalArgumentException("Argument index must be >= 1"))
                    }
                    idx
                }
                else -> {
                    implicitIndex += 1
                    implicitIndex
                }
            }
            lastIndex = argIndex

            val family = conversionToFamily(conversion)
                ?: return Result.failure(IllegalArgumentException("Unsupported format conversion '%$conversion'"))

            val prev = result[argIndex]
            if (prev != null && prev != family) {
                return Result.failure(
                    IllegalArgumentException("Conflicting conversion types for argument $argIndex: $prev vs $family"),
                )
            }
            result[argIndex] = family
            pos = match.range.last + 1
        }

        return Result.success(result)
    }

    fun validate(source: String, translation: String): ValidationResult {
        val sourceSig = extractVerifiedSignature(source)

        if (sourceSig.isEmpty()) {
            // Unformatted source: translation is called via getString(id) without String.format.
            // Only reject if translation unexpectedly introduces real format specifiers like %s / %1$d.
            val transSig = extractVerifiedSignature(translation)
            return if (transSig.isEmpty()) {
                ValidationResult.Valid
            } else {
                ValidationResult.Invalid("Unexpected format specifiers in non-formatted string: ${transSig.keys}")
            }
        }

        val transSig = extractSignature(translation).getOrElse { err ->
            return ValidationResult.Invalid(err.message ?: "Malformed format specifier")
        }

        val maxSourceIndex = sourceSig.keys.maxOrNull() ?: 0
        for ((index, family) in transSig) {
            if (index > maxSourceIndex) {
                return ValidationResult.Invalid("Placeholder index %$index\$ exceeds source arg count ($maxSourceIndex)")
            }
            val expectedFamily = sourceSig[index]
            if (expectedFamily != null && expectedFamily != family) {
                return ValidationResult.Invalid(
                    "Placeholder %$index\$ type mismatch: expected $expectedFamily, got $family",
                )
            }
        }

        // Dry-run real String.format with typed dummy args to catch invalid flag/precision combos
        // (e.g. "%.2d", "%+s", or platform formatter rejections).
        return try {
            String.format(java.util.Locale.ROOT, translation, *buildDummyArgs(sourceSig, maxSourceIndex))
            ValidationResult.Valid
        } catch (e: Exception) {
            ValidationResult.Invalid(e.message ?: "String.format dry-run failed")
        }
    }

    /**
     * Extracts format signature only if [text] is genuinely accepted by `String.format`.
     * Plain UI strings like `"10% off"` accidentally match `% o` in regex (space flag + octal),
     * which `java.util.Formatter` rejects — treating them as unformatted avoids false rejections.
     */
    private fun extractVerifiedSignature(text: String): Map<Int, ArgFamily> {
        val sig = extractSignature(text).getOrNull().orEmpty()
        if (sig.isEmpty()) return emptyMap()
        val maxIdx = sig.keys.maxOrNull() ?: return emptyMap()
        return runCatching {
            String.format(java.util.Locale.ROOT, text, *buildDummyArgs(sig, maxIdx))
            sig
        }.getOrDefault(emptyMap())
    }

    private fun buildDummyArgs(sig: Map<Int, ArgFamily>, maxIndex: Int): Array<Any> =
        Array(maxIndex) { i ->
            when (sig[i + 1]) {
                ArgFamily.INT -> 42
                ArgFamily.FLOAT -> 3.14
                ArgFamily.CHAR -> 'a'
                ArgFamily.BOOL -> true
                ArgFamily.DATE_TIME -> java.util.Date(0L)
                ArgFamily.STRING, null -> "sample"
            }
        }

    private fun conversionToFamily(conversion: String): ArgFamily? {
        if (conversion.length == 2 && (conversion[0] == 't' || conversion[0] == 'T')) {
            return ArgFamily.DATE_TIME
        }
        return when (conversion.singleOrNull()?.lowercaseChar()) {
            's', 'h' -> ArgFamily.STRING
            'd', 'o', 'x' -> ArgFamily.INT
            'f', 'e', 'g', 'a' -> ArgFamily.FLOAT
            'c' -> ArgFamily.CHAR
            'b' -> ArgFamily.BOOL
            else -> null
        }
    }
}
