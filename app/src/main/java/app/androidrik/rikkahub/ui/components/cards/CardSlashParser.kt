package app.androidrik.rikkahub.ui.components.cards

/** Rejected `triggerSlash` input; [message] is surfaced to the card as a readable error. */
internal class CardSlashException(message: String) : Exception(message)

internal data class CardSlashCommand(
    val name: String,
    /** Raw argument after the command name (may contain spaces). */
    val argument: String,
) {
    /** Variable name for `getvar` / `setvar` / `addvar`. */
    val variableName: String get() = argument.substringBefore(' ').trim()

    /** Value/expression for `setvar` / `addvar`. */
    val valueExpression: String get() = argument.substringAfter(' ', "").trim()
}

/**
 * Strict parser for the Tavern-compatible `triggerSlash` subset (package 4 §7.3).
 *
 * Only six commands are reachable, `|` chaining is capped, and variable names must match
 * `[A-Za-z0-9_.-]{1,128}` — everything else is rejected instead of being silently dropped.
 */
internal object CardSlashParser {
    const val MAX_COMMANDS = 5

    val SUPPORTED_COMMANDS = setOf("send", "setinput", "echo", "getvar", "setvar", "addvar")
    val VARIABLE_COMMANDS = setOf("getvar", "setvar", "addvar")

    private val variableName = Regex("[A-Za-z0-9_.-]{1,128}")

    fun isValidVariableName(name: String): Boolean = variableName.matches(name)

    fun parse(raw: String): List<CardSlashCommand> {
        val segments = raw.split('|')
        if (segments.size > MAX_COMMANDS) {
            throw CardSlashException("at most $MAX_COMMANDS commands may be chained")
        }
        if (segments.isEmpty() || raw.isBlank()) {
            throw CardSlashException("empty slash command")
        }
        return segments.map { segment ->
            val trimmed = segment.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith('/')) {
                throw CardSlashException("each command must start with '/'")
            }
            val body = trimmed.drop(1)
            val name = body.substringBefore(' ').lowercase()
            if (name !in SUPPORTED_COMMANDS) {
                throw CardSlashException("unsupported command: /$name")
            }
            val argument = body.substringAfter(' ', "").trim()
            when (name) {
                "send", "setinput" -> if (argument.isBlank()) {
                    throw CardSlashException("/$name requires text")
                }

                "echo" -> Unit

                "getvar" -> if (argument.isBlank() || argument.contains(' ') || !isValidVariableName(argument)) {
                    throw CardSlashException("/getvar requires a single valid variable name")
                }

                "setvar", "addvar" -> {
                    val varName = argument.substringBefore(' ').trim()
                    val value = argument.substringAfter(' ', "").trim()
                    if (!isValidVariableName(varName)) {
                        throw CardSlashException("invalid variable name: $varName")
                    }
                    if (value.isBlank()) {
                        throw CardSlashException("/$name requires a value")
                    }
                }
            }
            CardSlashCommand(name = name, argument = argument)
        }
    }
}
