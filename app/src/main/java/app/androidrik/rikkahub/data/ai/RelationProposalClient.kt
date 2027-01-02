package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.service.backgroundTextGenerationParams
import kotlin.uuid.Uuid

internal data class ProposalTarget(val assistantId: Uuid, val model: Model, val provider: ProviderSetting) {
    val label get() = "${provider.name} · ${model.modelId}"
    override fun toString() = label
}

internal fun Settings.proposalTarget(storeId: String): ProposalTarget? {
    val id = Uuid.parseOrNull(storeId) ?: return null
    val owner = getAssistantById(id) ?: return null
    if (pureRequestEnabled || !owner.enabled || owner.pureRequest || !owner.enableMemory || owner.useGlobalMemory ||
        owner.memoryMode != MemoryMode.ENTRIES || owner.memoryId() != storeId) return null
    val model = findModelById(owner.chatModelId ?: chatModelId) ?: return null
    if (!model.enabled || model.type != ModelType.CHAT || model.modelId.isBlank()) return null
    if (model.findProvider(providers, checkOverwrite = false)?.enabled != true) return null
    val provider = model.findProvider(providers)?.takeIf { it.enabled } ?: return null
    return ProposalTarget(id, model, provider)
}

internal fun interface RelationProposalClient {
    suspend fun generate(target: ProposalTarget, system: String, payload: String): String
}

/** Standalone, non-tool request: no conversation, assistant prompt, recall or write tools. */
internal class ModelProposalClient(
    private val providers: ProviderManager,
    private val usage: UsageRecorder,
) : RelationProposalClient {
    override suspend fun generate(target: ProposalTarget, system: String, payload: String): String {
        val provider = usage.wrap(providers.getProviderByType(target.provider),
            UsageTag(UsageSource.MEMORY, target.assistantId))
        val reply = provider.generateText(
            providerSetting = target.provider,
            messages = listOf(UIMessage.system(system), UIMessage.user(payload)),
            // Built-in search and custom request bodies can add tools or replace the reviewed payload.
            params = backgroundTextGenerationParams(target.model.copy(tools = emptySet(), customBodies = emptyList())),
        ).message
        check(!reply.finishIncomplete && !isContentFilterTruncation(reply.finishReason) &&
            !isOutputLimitTruncation(reply.finishReason))
        return reply.toText()
    }
}
