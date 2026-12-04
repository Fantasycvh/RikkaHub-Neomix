package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.ReasoningPreset
import app.androidrik.ai.core.ReasoningOverride
import app.androidrik.ai.core.resolveReasoningOverride
import app.androidrik.ai.core.resolveReasoningPreset
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ModelType
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.ai.openai.resolveSubscriptionProviderLock
import kotlin.uuid.Uuid

/** In-memory turn plan: references and parameter values only, never a provider or credentials. */
data class GroupTurnParameters(
    val assistantId: Uuid,
    val modelId: Uuid?,
    val reasoningLevel: ReasoningLevel,
    val reasoningPresetId: String?,
    val reasoningPreset: ReasoningPreset?,
    val requiresReasoningCapability: Boolean,
    val problem: String? = null,
    val reasoningMapping: ReasoningOverride = ReasoningOverride(),
    val fallbackModelId: Uuid? = null,
    val fallbackReasoningMapping: ReasoningOverride = ReasoningOverride(),
    val fallbackReasoningPreset: ReasoningPreset? = null,
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxTokens: Int? = null,
    val allowedTools: Set<GroupToolCapability> = emptySet(),
    val groupMemoryEnabled: Boolean = false,
    val mcpGrants: Set<GroupMcpGrant> = emptySet(),
    val skillGrants: Set<GroupSkillGrant> = emptySet(),
    val workspaceEnabled: Boolean = false,
    val workspacePermissions: Set<GroupWorkspacePermission> = emptySet(),
    val linuxImageId: String? = null,
)

internal fun groupGenerationParameterProblem(temperature: Float?, topP: Float?, maxTokens: Int?): String? = when {
    temperature != null && (!temperature.isFinite() || temperature !in 0f..2f) -> "温度需要在 0–2 之间"
    topP != null && (!topP.isFinite() || topP !in 0f..1f) -> "top-p 需要在 0–1 之间"
    maxTokens != null && maxTokens <= 0 -> "输出上限需要是正整数"
    else -> null
}

data class ResolvedGroupMember(val assistant: Assistant, val model: Model, val parameters: GroupTurnParameters)

fun Conversation.groupProviderLock(settings: Settings, memberId: Uuid) = resolveSubscriptionProviderLock(
    settings.providers, currentMessages.filter { it.groupSpeakerId == memberId }.mapNotNull { it.modelId },
)

/** Preserve each speaker's subscription-history boundary across every entry point. */
fun Conversation.resolveGroupMember(settings: Settings, memberId: Uuid = requireNotNull(groupChat).selectedSpeakerId,
    snapshot: GroupTurnParameters? = null, speakerNameSnapshot: String? = null): ResolvedGroupMember {
    val resolved = requireNotNull(groupChat).resolveMember(settings, memberId, snapshot, speakerNameSnapshot)
    val lock = groupProviderLock(settings, memberId)
    require(lock == null || lock.allows(resolved.model, settings.providers)) {
        "该成员的历史包含订阅提供商专属内容，请选择同一提供商内的模型"
    }
    return resolved.copy(assistant = resolved.assistant.copy(groupChatContext =
        requireNotNull(resolved.assistant.groupChatContext).copy(providerLockId = lock?.providerId,
            conversationId = id, publicSources = if (resolved.assistant.groupChatContext!!.publicMemory.enabled &&
                GroupToolCapability.MEMORY_WRITE in resolved.assistant.groupChatContext!!.allowedTools) groupPublicSources() else emptyList(),
            publicMemory = requireNotNull(resolved.assistant.groupChatContext).publicMemory.let { it.copy(enabled = it.enabled && !memoryDisabled) },
            memoryBudgetTokens = settings.memoryInjectBudgetTokens.coerceIn(0, 2000))))
}

fun GroupChatConfig.captureParameters(settings: Settings, speakerId: Uuid): GroupTurnParameters {
    val member = members.firstOrNull { it.assistantId == speakerId }
    val assistant = settings.getAssistantById(speakerId)
    val modelId = member?.overrides?.model?.let { it.modelId ?: settings.chatModelId }
        ?: assistant?.chatModelId ?: settings.chatModelId
    val model = settings.findModelById(modelId)
    val reasoning = member?.overrides?.reasoning
    val level = reasoning?.level ?: assistant?.reasoningLevel ?: ReasoningLevel.AUTO
    val presetId = if (reasoning != null) reasoning.presetId else assistant?.reasoningPresetId
    val preset = model?.let { resolveReasoningPreset(it, it.findProvider(settings.providers), presetId) }
    val overrides = member?.overrides
    val temperature = if (overrides?.temperature != null) overrides.temperature.value else assistant?.temperature
    val topP = if (overrides?.topP != null) overrides.topP.value else assistant?.topP
    val maxTokens = if (overrides?.maxTokens != null) overrides.maxTokens.value else assistant?.maxTokens
    val problem = when {
        member == null -> "发言者已不在群中，请调整成员"
        assistant == null -> "群成员已删除，请调整成员"
        model == null -> "群成员的模型已删除或未配置，请调整本群参数"
        model.type != ModelType.CHAT -> "群成员需要聊天模型，请调整本群参数"
        model.findProvider(settings.providers) == null -> "群成员的模型提供商已删除"
        presetId != null && preset == null -> "群成员的思考预设已删除或不适用于此模型，请调整本群参数"
        reasoning != null && level !in listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF) && ModelAbility.REASONING !in model.abilities ->
            "群成员的模型不支持思考参数，请恢复沿用或选择支持思考的模型"
        else -> groupGenerationParameterProblem(temperature, topP, maxTokens)
    }
    val fallback = assistant?.fallbackChatModelId?.let { settings.findModelById(it) }
        ?: settings.findModelById(settings.fallbackChatModelId)
    fun mapping(target: Model?) = target?.let { resolveReasoningOverride(it, it.findProvider(settings.providers)) }
        ?.copy(presets = emptyList()) ?: ReasoningOverride()
    return GroupTurnParameters(speakerId, modelId, preset?.level ?: level, presetId, preset,
        reasoning != null || model?.abilities?.contains(ModelAbility.REASONING) == true, problem,
        mapping(model), fallback?.id, mapping(fallback), fallback?.let { resolveReasoningPreset(it, it.findProvider(settings.providers), presetId) },
        temperature, topP, maxTokens, toolsFor(speakerId).toSet(), memory.enabled, mcpFor(speakerId).toSet(), skillsFor(speakerId).toSet(),
        workspaceEnabled, workspaceFor(speakerId).toSet(), linuxImageId)
}

fun GroupChatConfig.capturePlan(settings: Settings): List<GroupTurnParameters> =
    if (settings.init) emptyList() else replyPlan().map { captureParameters(settings, it) }

/** Shared by generation, preview and UI/budget. Missing explicit references never fall back. */
fun GroupChatConfig.resolveMember(
    settings: Settings,
    speakerId: Uuid = selectedSpeakerId,
    snapshot: GroupTurnParameters? = null,
    speakerNameSnapshot: String? = null,
): ResolvedGroupMember {
    val context = contextFor(speakerId, settings.assistants).let {
        if (speakerNameSnapshot == null) it else it.copy(speaker = it.speaker.copy(name = speakerNameSnapshot))
    }
    val parameters = snapshot ?: captureParameters(settings, speakerId)
    require(parameters.assistantId == speakerId) { "群聊参数与发言者不匹配" }
    require(parameters.problem == null) { parameters.problem.orEmpty() }
    require(groupGenerationParameterProblem(parameters.temperature, parameters.topP, parameters.maxTokens) == null) {
        groupGenerationParameterProblem(parameters.temperature, parameters.topP, parameters.maxTokens).orEmpty()
    }
    val model = requireNotNull(settings.findModelById(parameters.modelId)) { "群成员的模型已删除，请调整本群参数" }
    require(model.type == ModelType.CHAT) { "群成员需要聊天模型" }
    val provider = requireNotNull(model.findProvider(settings.providers)) { "群成员的模型提供商已删除" }
    require(parameters.fallbackModelId == null || settings.findModelById(parameters.fallbackModelId)?.type == ModelType.CHAT) {
        "本轮备用模型已删除或不再是聊天模型，请重新发起轮次"
    }
    require(parameters.reasoningPresetId == null || resolveReasoningPreset(model, provider, parameters.reasoningPresetId) != null) {
        "群成员的思考预设已删除，请调整本群参数"
    }
    require(!parameters.requiresReasoningCapability || parameters.reasoningLevel in listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF) || ModelAbility.REASONING in model.abilities) {
        "群成员的模型不支持思考参数，请调整本群参数"
    }
    val assistant = requireNotNull(settings.getAssistantById(speakerId)).copy(
        chatModelId = model.id,
        reasoningLevel = parameters.reasoningLevel,
        reasoningPresetId = parameters.reasoningPresetId,
        temperature = parameters.temperature,
        topP = parameters.topP,
        maxTokens = parameters.maxTokens,
    ).forGroupChat(context.copy(parameters = parameters,
        publicMemory = memory.copy(enabled = memory.enabled && parameters.groupMemoryEnabled),
        allowedTools = parameters.allowedTools.intersect(toolsFor(speakerId)),
        mcpGrants = parameters.mcpGrants.intersect(mcpFor(speakerId)),
        skillGrants = parameters.skillGrants.intersect(skillsFor(speakerId)),
        workspaceEnabled = workspaceEnabled && parameters.workspaceEnabled,
        workspacePermissions = parameters.workspacePermissions.intersect(workspaceFor(speakerId)),
        linuxImageId = parameters.linuxImageId,
        mcpLabels = availableGroupMcpTools(settings.mcpServers, parameters.mcpGrants.intersect(mcpFor(speakerId))).associate { (server, tool) ->
            server.groupGrant(tool).functionName() to "MCP · ${server.commonOptions.name} · ${tool.name}"
        }))
    return ResolvedGroupMember(assistant, model.copy(tools = emptySet()), parameters)
}
