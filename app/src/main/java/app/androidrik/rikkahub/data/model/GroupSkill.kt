package app.androidrik.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

const val GROUP_SKILL_MAX_GRANTS = 16

@Serializable
data class GroupSkillGrant(val name: String, val fingerprint: String) {
    init {
        require(name.isNotBlank() && name.length <= 128 && name.none { it == '/' || it == '\\' })
        require(fingerprint.matches(Regex("[a-f0-9]{64}")))
    }
}

fun GroupChatConfig.skillsFor(id: Uuid): Set<GroupSkillGrant> =
    skillGrants.intersect(members.firstOrNull { it.assistantId == id }?.skillGrants.orEmpty())
