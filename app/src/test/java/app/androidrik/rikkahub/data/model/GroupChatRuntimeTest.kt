package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.ReasoningOverride
import app.androidrik.ai.core.ReasoningPreset
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.OAuthCredential
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.service.MessageQueue
import app.androidrik.rikkahub.ui.pages.chat.effectiveAssistant
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupChatRuntimeTest {
    @Test fun linuxImageSelectionIsFrozenAndNeverFallsBackToANewerSelection() {
        val first = group.copy(linuxImageId = "a".repeat(64))
        val captured = first.captureParameters(settings, alice.id)
        val changed = first.copy(linuxImageId = "b".repeat(64))
        assertEquals("a".repeat(64), changed.resolveMember(settings, alice.id, captured).assistant.groupChatContext?.linuxImageId)
        val noImage = group.captureParameters(settings, alice.id)
        assertNull(changed.resolveMember(settings, alice.id, noImage).assistant.groupChatContext?.linuxImageId)
    }
    private val preset = ReasoningPreset(id = "focus", name = "Focus", level = ReasoningLevel.HIGH, effort = "custom-focus", budgetTokens = 4321)
    private val first = Model(modelId = "one", abilities = listOf(ModelAbility.REASONING),
        reasoningOverride = ReasoningOverride(effort = "legacy", budgetTokens = 2345, presets = listOf(preset)))
    private val second = Model(modelId = "two", abilities = listOf(ModelAbility.REASONING))
    private val fallback = Model(modelId = "fallback", abilities = listOf(ModelAbility.REASONING))
    private val provider = ProviderSetting.OpenAI(name = "Test", apiKey = "never-copy-provider-credentials", models = listOf(first, second, fallback))
    private val alice = Assistant(name = "Alice", chatModelId = first.id, reasoningLevel = ReasoningLevel.LOW)
    private val bob = Assistant(name = "Bob", chatModelId = second.id)
    private val settings = Settings(providers = listOf(provider), assistants = listOf(alice, bob), assistantId = bob.id, chatModelId = second.id)
    private val group = GroupChatConfig(listOf(GroupChatMember(alice.id, alice.name), GroupChatMember(bob.id, bob.name)))

    private fun withOverrides(overrides: GroupMemberOverrides) = group.copy(members = group.members.map {
        if (it.assistantId == alice.id) it.copy(overrides = overrides) else it
    })

    @Test fun generationParametersInheritOverrideAndOmitIndependently() {
        val configured = settings.copy(assistants = listOf(alice.copy(temperature = 0.8f, topP = 0.9f, maxTokens = 512), bob))
        val inherited = group.resolveMember(configured).assistant
        assertEquals(0.8f, inherited.temperature)
        assertEquals(0.9f, inherited.topP)
        assertEquals(512, inherited.maxTokens)
        val edited = withOverrides(GroupMemberOverrides(temperature = GroupFloatOverride(0f),
            topP = GroupFloatOverride(), maxTokens = GroupTokenLimitOverride(1024)))
        val resolved = edited.resolveMember(configured).assistant
        assertEquals(0f, resolved.temperature)
        assertNull(resolved.topP)
        assertEquals(1024, resolved.maxTokens)
        assertEquals(512, group.resolveMember(configured).assistant.maxTokens)
        assertEquals(0.8f, configured.assistants.first().temperature)
        val reset = withOverrides(GroupMemberOverrides()).resolveMember(configured).assistant
        assertEquals(inherited, reset)
    }

    @Test fun explicitProviderDefaultsSurviveSerializationAndArchiveRemapping() {
        val edited = withOverrides(GroupMemberOverrides(temperature = GroupFloatOverride(),
            topP = GroupFloatOverride(1f), maxTokens = GroupTokenLimitOverride()))
        val stored = JsonInstant.decodeFromString<GroupChatConfig>(JsonInstant.encodeToString(edited))
        assertEquals(edited, stored)
        assertNotNull(stored.members.first().overrides.temperature)
        val configured = settings.copy(assistants = listOf(alice.copy(temperature = 1.2f, maxTokens = 999), bob))
        assertNull(stored.resolveMember(configured).assistant.temperature)
        assertNull(stored.resolveMember(configured).assistant.maxTokens)
        val c = Conversation.ofId(Uuid.random(), alice.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = stored))
        assertEquals(stored, ConversationSerializer.parse(ConversationSerializer.toJson(c)).remapForImport(bob.id).groupChat)
    }

    @Test fun queueFreezesInheritedAndExplicitGenerationValuesIncludingNull() {
        val inheritedSettings = settings.copy(assistants = listOf(alice.copy(temperature = 0.4f, topP = 0.7f, maxTokens = 512), bob))
        val edited = withOverrides(GroupMemberOverrides(topP = GroupFloatOverride()))
        val snapshot = edited.captureParameters(inheritedSettings, alice.id)
        val changed = settings.copy(assistants = listOf(alice.copy(temperature = 1.8f, topP = 1f, maxTokens = 4096), bob))
        val queued = group.resolveMember(changed, alice.id, snapshot).assistant
        assertEquals(0.4f, queued.temperature)
        assertNull(queued.topP)
        assertEquals(512, queued.maxTokens)
        // Regenerate/continue without a snapshot deliberately use the current controls.
        assertEquals(4096, group.resolveMember(changed).assistant.maxTokens)
    }

    @Test fun customPlanCapturesOnlySelectedRecipientsInSpecifiedOrder() {
        val configured = group.copy(replyMode = GroupReplyMode.CUSTOM, replyOrder = listOf(bob.id, alice.id))
        val plan = configured.capturePlan(settings)
        assertEquals(listOf(bob.id, alice.id), plan.map { it.assistantId })
        assertEquals(listOf(second.id, first.id), plan.map { it.modelId })
        val onlyBob = configured.copy(replyOrder = listOf(bob.id))
        assertEquals(listOf(bob.id), onlyBob.capturePlan(settings.copy(assistants = listOf(bob))).map { it.assistantId })
        assertNull(onlyBob.capturePlan(settings.copy(assistants = listOf(bob))).single().problem)
    }

    @Test fun invalidGenerationValuesCannotReachDispatch() {
        listOf(-0.1f, 2.1f, Float.NaN, Float.POSITIVE_INFINITY).forEach {
            val edited = withOverrides(GroupMemberOverrides(temperature = GroupFloatOverride(it)))
            assertNotNull(edited.captureParameters(settings, alice.id).problem)
            assertThrows(IllegalArgumentException::class.java) { edited.resolveMember(settings) }
        }
        listOf(-0.1f, 1.1f, Float.NEGATIVE_INFINITY).forEach {
            assertThrows(IllegalArgumentException::class.java) {
                withOverrides(GroupMemberOverrides(topP = GroupFloatOverride(it))).resolveMember(settings)
            }
        }
        listOf(0, -1).forEach {
            assertThrows(IllegalArgumentException::class.java) {
                withOverrides(GroupMemberOverrides(maxTokens = GroupTokenLimitOverride(it))).resolveMember(settings)
            }
        }
        val valid = group.captureParameters(settings, alice.id)
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(settings, alice.id, valid.copy(maxTokens = -1)) }
    }

    @Test fun oldMembersInheritAssistantAndThenGlobalDefault() {
        val old = JsonInstant.decodeFromString<GroupChatConfig>("""{"members":[{"assistantId":"${alice.id}","name":"Alice"},{"assistantId":"${bob.id}","name":"Bob"}]}""")
        assertEquals(GroupMemberOverrides(), old.members.first().overrides)
        assertEquals(first.id, old.resolveMember(settings).model.id)
        assertEquals(ReasoningLevel.LOW, old.resolveMember(settings).assistant.reasoningLevel)
        val noModel = settings.copy(assistants = listOf(alice.copy(chatModelId = null), bob))
        assertEquals(second.id, old.resolveMember(noModel).model.id)
    }

    @Test fun earlyQueueDefersUntilRealSettingsInsteadOfFreezingDummyReferenceFailures() {
        val early = group.capturePlan(Settings.dummy())
        assertTrue(early.isEmpty())
        val ready = early.ifEmpty { group.capturePlan(settings) }
        assertEquals(first.id, group.resolveMember(settings, alice.id, ready.single()).model.id)
    }

    @Test fun overrideInOneGroupDoesNotChangePrivateAssistantOrAnotherGroup() {
        val edited = withOverrides(GroupMemberOverrides(GroupModelOverride(second.id), GroupReasoningOverride(ReasoningLevel.HIGH)))
        val resolved = edited.resolveMember(settings)
        assertEquals(second.id, resolved.model.id)
        assertEquals(ReasoningLevel.HIGH, resolved.assistant.reasoningLevel)
        assertEquals(first.id, settings.assistants.first().chatModelId)
        assertEquals(ReasoningLevel.LOW, settings.assistants.first().reasoningLevel)
        assertEquals(first.id, group.resolveMember(settings).model.id)
        val conversation = Conversation.ofId(Uuid.random(), alice.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = edited))
        assertEquals(conversation.resolveGroupMember(settings).assistant, conversation.effectiveAssistant(settings))
        assertEquals(alice, Conversation.ofId(Uuid.random(), alice.id).effectiveAssistant(settings))
        assertFalse(resolved.assistant.enableMemory)
        assertTrue(resolved.model.tools.isEmpty())
    }

    @Test fun explicitGlobalDefaultIsDifferentFromInheritingAssistant() {
        val global = withOverrides(GroupMemberOverrides(model = GroupModelOverride()))
        assertEquals(second.id, global.resolveMember(settings).model.id)
        val changed = settings.copy(assistants = listOf(alice.copy(chatModelId = fallback.id), bob))
        assertEquals(second.id, global.resolveMember(changed).model.id)
        assertEquals(fallback.id, group.resolveMember(changed).model.id)
        assertEquals(fallback.id, global.resolveMember(changed.copy(chatModelId = fallback.id)).model.id)
    }

    @Test fun modelAndReasoningInheritIndependentlyAndCanBeRestored() {
        val onlyModel = withOverrides(GroupMemberOverrides(model = GroupModelOverride(second.id)))
        assertEquals(ReasoningLevel.LOW, onlyModel.resolveMember(settings).assistant.reasoningLevel)
        val onlyReasoning = withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.OFF)))
        assertEquals(first.id, onlyReasoning.resolveMember(settings).model.id)
        assertEquals(ReasoningLevel.OFF, onlyReasoning.resolveMember(settings).assistant.reasoningLevel)
        assertEquals(first.id, withOverrides(GroupMemberOverrides()).resolveMember(settings).model.id)
    }

    @Test fun allThreeModelSelectionStatesSurvivePortableJson() {
        val choices = listOf<GroupModelOverride?>(null, GroupModelOverride(), GroupModelOverride(second.id))
        choices.forEach { model ->
            val before = withOverrides(GroupMemberOverrides(model, GroupReasoningOverride(ReasoningLevel.AUTO)))
            val restored = JsonInstant.decodeFromString<GroupChatConfig>(JsonInstant.encodeToString(before))
            assertEquals(before, restored)
            assertEquals(model, restored.members.first().overrides.model)
        }
    }

    @Test fun missingExplicitModelNeverUsesSameNameOrGlobalFallback() {
        val missing = withOverrides(GroupMemberOverrides(model = GroupModelOverride(Uuid.random())))
        assertNotNull(missing.captureParameters(settings, alice.id).problem)
        assertThrows(IllegalArgumentException::class.java) { missing.resolveMember(settings) }
        val conversation = Conversation.ofId(Uuid.random(), alice.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = missing))
        assertNotEquals(second.id, conversation.effectiveAssistant(settings).chatModelId)
    }

    @Test fun missingMemberNeverBecomesCurrentAssistant() {
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(settings.copy(assistants = listOf(bob))) }
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(settings, Uuid.random()) }
    }

    @Test fun missingPresetIsAnErrorInsteadOfImplicitLevelFallback() {
        val edited = withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH, "missing")))
        assertThrows(IllegalArgumentException::class.java) { edited.resolveMember(settings) }
    }

    @Test fun explicitThinkingRequiresModelCapabilityButLegacyInheritanceIsCompatible() {
        val plain = settings.copy(providers = listOf(provider.copy(models = listOf(first.copy(abilities = emptyList()), second))))
        assertEquals(ReasoningLevel.LOW, group.resolveMember(plain).assistant.reasoningLevel)
        assertThrows(IllegalArgumentException::class.java) {
            withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH))).resolveMember(plain)
        }
    }

    @Test fun queuedModelAndReasoningDoNotFollowLaterGlobalOrGroupEdits() {
        val initial = withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH)))
        val snapshot = initial.captureParameters(settings, alice.id)
        val changedSettings = settings.copy(assistants = listOf(alice.copy(chatModelId = second.id, reasoningLevel = ReasoningLevel.OFF), bob), chatModelId = fallback.id)
        val changedGroup = withOverrides(GroupMemberOverrides(model = GroupModelOverride(fallback.id)))
        val queued = changedGroup.resolveMember(changedSettings, alice.id, snapshot)
        assertEquals(first.id, queued.model.id)
        assertEquals(ReasoningLevel.HIGH, queued.assistant.reasoningLevel)
        assertEquals(fallback.id, changedGroup.resolveMember(changedSettings).model.id)
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(settings, bob.id, snapshot) }
    }

    @Test fun queuedPresetAndLegacyMappingsAreValuesButDeletedReferencesStillFail() {
        val edited = withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH, preset.id)))
        val snapshot = edited.captureParameters(settings, alice.id)
        assertEquals(2345, snapshot.reasoningMapping.budgetTokens)
        val changed = settings.copy(providers = listOf(provider.copy(models = listOf(first.copy(reasoningOverride = ReasoningOverride(
            effort = "changed", presets = listOf(preset.copy(budgetTokens = 9999)))), second))))
        assertEquals(4321, edited.resolveMember(changed, alice.id, snapshot).parameters.reasoningPreset!!.budgetTokens)
        val deleted = settings.copy(providers = listOf(provider.copy(models = listOf(first.copy(reasoningOverride = null), second))))
        assertThrows(IllegalArgumentException::class.java) { edited.resolveMember(deleted, alice.id, snapshot) }
    }

    @Test fun queuedDeletedModelAndDeletedFallbackFailWithoutRebinding() {
        val configured = settings.copy(fallbackChatModelId = fallback.id)
        val snapshot = group.captureParameters(configured, alice.id)
        assertEquals(fallback.id, snapshot.fallbackModelId)
        val changed = configured.copy(providers = listOf(provider.copy(models = listOf(second, fallback))))
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(changed, alice.id, snapshot) }
        val noFallback = configured.copy(providers = listOf(provider.copy(models = listOf(first, second))))
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(noFallback, alice.id, snapshot) }
    }

    @Test fun queuedThinkingCapabilityRemovalDoesNotSilentlyDropInheritedReasoning() {
        val snapshot = group.captureParameters(settings, alice.id)
        val changed = settings.copy(providers = listOf(provider.copy(models = listOf(first.copy(abilities = emptyList()), second))))
        assertThrows(IllegalArgumentException::class.java) { group.resolveMember(changed, alice.id, snapshot) }
    }

    @Test fun queueEditsKeepFrozenPlanAndDoNotCaptureProviderCredentials() {
        val plan = group.copy(replyMode = GroupReplyMode.IN_ORDER).capturePlan(settings)
        val queue = MessageQueue()
        queue.enqueue(listOf(UIMessagePart.Text("first")), groupSpeakers = plan.map { it.assistantId }, groupParameters = plan)
        val id = queue.state.value.messages.single().id
        queue.beginEdit(id)
        queue.finishEdit(id, listOf(UIMessagePart.Text("edited")))
        assertEquals(plan, queue.takeNext()!!.groupParameters)
        assertFalse(plan.toString().contains(provider.apiKey))
    }

    @Test fun archiveRemapsConversationIdentityButKeepsExternalMemberAndModelReferences() {
        val configured = withOverrides(GroupMemberOverrides(GroupModelOverride(first.id), GroupReasoningOverride(ReasoningLevel.HIGH, preset.id)))
        val conversation = Conversation.ofId(Uuid.random(), alice.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = configured))
        val imported = ConversationSerializer.parse(ConversationSerializer.toJson(conversation)).remapForImport(bob.id)
        assertNotEquals(conversation.id, imported.id)
        assertEquals(configured, imported.groupChat)
        assertEquals(first.id, imported.groupChat!!.members.first().overrides.model!!.modelId)
        assertEquals(preset, imported.groupChat!!.resolveMember(settings).parameters.reasoningPreset)
    }

    @Test fun publicGroupInstructionDoesNotDiscloseParameterSnapshotsOrProviderData() {
        val configured = withOverrides(GroupMemberOverrides(reasoning = GroupReasoningOverride(ReasoningLevel.HIGH, preset.id)))
        val context = configured.resolveMember(settings).assistant.groupChatContext!!
        assertFalse(context.instruction().contains(preset.effort!!))
        assertFalse(context.instruction().contains(provider.apiKey))
        assertFalse(context.instruction().contains(first.id.toString()))
    }

    @Test fun subscriptionHistoryLocksOnlyTheMemberWhoProducedIt() {
        val subscriptionModel = first.copy(id = Uuid.random(), modelId = "subscription-model")
        val subscription = ProviderSetting.ChatGPT(models = listOf(subscriptionModel), credential = OAuthCredential(accessToken = "fixture-only"))
        val configured = settings.copy(providers = listOf(provider, subscription))
        val old = UIMessage(role = MessageRole.ASSISTANT, modelId = subscriptionModel.id, groupSpeakerId = alice.id,
            parts = listOf(UIMessagePart.Text("public previous reply")))
        val conversation = Conversation.ofId(Uuid.random(), alice.id).copy(
            upstreamConfig = UpstreamConversationConfig(groupChat = group), messageNodes = listOf(MessageNode(messages = listOf(old))))
        assertThrows(IllegalArgumentException::class.java) { conversation.resolveGroupMember(configured, alice.id) }
        assertEquals(second.id, conversation.resolveGroupMember(configured, bob.id).model.id)
        val sameProvider = withOverrides(GroupMemberOverrides(model = GroupModelOverride(subscriptionModel.id)))
        val allowed = conversation.copy(upstreamConfig = UpstreamConversationConfig(groupChat = sameProvider)).resolveGroupMember(configured)
        assertEquals(subscription.id, allowed.assistant.groupChatContext!!.providerLockId)
    }

    @Test fun queuedParametersAreStillSubjectToCurrentOwnHistoryProviderBoundary() {
        val snapshot = group.captureParameters(settings, alice.id)
        val subscriptionModel = first.copy(id = Uuid.random(), modelId = "subscription-model")
        val subscription = ProviderSetting.ChatGPT(models = listOf(subscriptionModel), credential = OAuthCredential(accessToken = "fixture-only"))
        val configured = settings.copy(providers = listOf(provider, subscription))
        val old = UIMessage(role = MessageRole.ASSISTANT, modelId = subscriptionModel.id, groupSpeakerId = alice.id,
            parts = listOf(UIMessagePart.Text("public previous reply")))
        val conversation = Conversation.ofId(Uuid.random(), alice.id).copy(
            upstreamConfig = UpstreamConversationConfig(groupChat = group), messageNodes = listOf(MessageNode(messages = listOf(old))))
        assertThrows(IllegalArgumentException::class.java) { conversation.resolveGroupMember(configured, alice.id, snapshot) }
    }
}
