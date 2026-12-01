package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupConversationIndexTest {
    private val owner = Uuid.random()
    private val second = Uuid.random()
    private val config = UpstreamConversationConfig(groupChat = GroupChatConfig(listOf(
        GroupChatMember(owner, "owner"), GroupChatMember(second, "second"),
    )))
    @Test fun portableConfigDerivesTheIndexedKindAndDetachesPrivateFolder() {
        val group = Conversation.ofId(Uuid.random(), owner).copy(upstreamConfig = config, folderId = Uuid.random())
        val entity = conversationToConversationEntity(group)
        assertEquals(GROUP_CONVERSATION_KIND, entity.conversationKind)
        assertEquals("", entity.folderId)
        assertEquals(group.id.toString(), entity.id)
        assertEquals(config, conversationEntityToConversation(entity, emptyList()).upstreamConfig)
    }
    @Test fun oldArchiveWithoutAnIndexFieldRestoresAsAGroup() {
        val group = Conversation.ofId(Uuid.random(), owner).copy(upstreamConfig = config)
        val restored = JsonInstant.decodeFromString<Conversation>(JsonInstant.encodeToString(group))
        assertEquals(GROUP_CONVERSATION_KIND, conversationToConversationEntity(restored).conversationKind)
        assertEquals(group.groupChat, restored.groupChat)
    }
    @Test fun lightweightGroupRowsRetainTheirRosterAndIdentity() {
        val id = Uuid.random()
        val summary = conversationSummaryToConversation(LightConversationEntity(id.toString(), owner.toString(), "group", false, 0, 0,
            upstreamConfig = JsonInstant.encodeToString(config)))
        assertEquals(config.groupChat, summary.groupChat)
        assertEquals(GROUP_CONVERSATION_KIND, conversationToConversationEntity(summary).conversationKind)
        assertEquals(id, summary.id)
    }
    @Test fun ordinaryAssistantSnapshotsRemainDirect() {
        val direct = Conversation.ofId(Uuid.random(), owner).copy(upstreamConfig = UpstreamConversationConfig())
        assertEquals(DIRECT_CONVERSATION_KIND, conversationToConversationEntity(direct).conversationKind)
        assertEquals(DIRECT_CONVERSATION_KIND, (null as UpstreamConversationConfig?).conversationKind())
    }
}
