package app.androidrik.rikkahub.data.datastore

import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.toTemplate
import kotlin.uuid.Uuid

/** 保存群聊模板（同名称替换并置于末尾）；只保留成员、发言模式与安全参数覆盖。 */
suspend fun SettingsStore.saveGroupTemplate(name: String, config: GroupChatConfig) {
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "模板名称不能为空" }
    awaitLoaded()
    update { settings ->
        val template = config.toTemplate(cleanName, settings.assistants)
        val retained = settings.groupTemplates.filterNot { it.name.equals(cleanName, ignoreCase = true) }
        settings.copy(groupTemplates = retained + template)
    }
}

/** 重命名群聊模板（禁止空名称或与其他模板重名）。 */
suspend fun SettingsStore.renameGroupTemplate(templateId: Uuid, newName: String) {
    val cleanName = newName.trim()
    require(cleanName.isNotEmpty()) { "模板名称不能为空" }
    awaitLoaded()
    update { settings ->
        require(settings.groupTemplates.any { it.id == templateId }) { "群聊模板不存在" }
        require(settings.groupTemplates.none { it.id != templateId && it.name.equals(cleanName, ignoreCase = true) }) {
            "模板名称已存在"
        }
        settings.copy(
            groupTemplates = settings.groupTemplates.map { template ->
                if (template.id == templateId) template.copy(name = cleanName) else template
            }
        )
    }
}

/** 删除群聊模板。 */
suspend fun SettingsStore.deleteGroupTemplate(templateId: Uuid) {
    awaitLoaded()
    update { settings ->
        settings.copy(groupTemplates = settings.groupTemplates.filterNot { it.id == templateId })
    }
}
