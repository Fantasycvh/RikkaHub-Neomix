package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.semanticRole

internal object InvokedSkillTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = expandInvokedSkill(messages)
}

// Skill instructions and temporary access to their dependencies must come from the same turn.
private fun List<UIMessage>.skillSourceIndex() = indexOfLast { message ->
    message.semanticRole == MessageRole.USER &&
        (!message.isSynthetic || message.annotations.any { it is UIMessageAnnotation.ScheduledTrigger })
}

internal fun List<UIMessage>.invokedSkillsForTurn(): List<UIMessageAnnotation.InvokedSkill> =
    getOrNull(skillSourceIndex())?.invokedSkills().orEmpty()

private fun UIMessage.invokedSkills() =
    annotations.filterIsInstance<UIMessageAnnotation.InvokedSkill>().distinctBy { it.name }

internal fun expandInvokedSkill(messages: List<UIMessage>): List<UIMessage> {
    val index = messages.skillSourceIndex()
    val message = messages.getOrNull(index) ?: return messages
    val skills = message.invokedSkills()
    if (skills.isEmpty()) return messages
    val instructions = UIMessagePart.Text(formatInvokedSkillsPrompt(skills))
    return messages.toMutableList().apply {
        this[index] = message.copy(
            parts = listOf(instructions) + message.parts,
            annotations = message.annotations.filterNot { it is UIMessageAnnotation.InvokedSkill },
        )
    }
}

internal fun formatInvokedSkillsPrompt(skills: List<UIMessageAnnotation.InvokedSkill>): String {
    val distinct = skills.distinctBy { it.name }
    if (distinct.isEmpty()) return ""
    if (distinct.size == 1) {
        val skill = distinct.single()
        return "Use the following instructions for the user-selected skill ${skill.name} for this turn.\n\n${skill.instructions}"
    }
    val names = distinct.joinToString(", ") { it.name }
    val body = distinct.joinToString("\n\n") { skill ->
        "### Skill: ${skill.name}\n${skill.instructions}"
    }
    return "Use the following instructions for the user-selected skills ($names) for this turn.\n\n$body"
}
