package app.androidrik.rikkahub.data.db.fts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageSearchSpeakerProjectionTest {

    @Test
    fun `extracts speaker for matched branch candidate and handles user or corrupt payloads safely`() {
        val nodeJson = """
            [
              {"id":"msg-1","role":"ASSISTANT","groupSpeakerId":"11111111-1111-1111-1111-111111111111","groupSpeakerName":"Alpha","parts":[]},
              {"id":"msg-2","role":"ASSISTANT","groupSpeakerId":"22222222-2222-2222-2222-222222222222","groupSpeakerName":"Beta","parts":[]},
              {"id":"msg-3","role":"USER","parts":[]}
            ]
        """.trimIndent()

        assertEquals(
            "22222222-2222-2222-2222-222222222222" to "Beta",
            extractGroupMessageSpeaker(nodeJson, "msg-2"),
        )
        assertEquals(null to null, extractGroupMessageSpeaker(nodeJson, "msg-3"))
        assertEquals(null to null, extractGroupMessageSpeaker(nodeJson, "missing"))
        assertEquals(null to null, extractGroupMessageSpeaker(null, "msg-1"))

        val corruptResult = extractGroupMessageSpeaker("{not-json", "msg-1")
        assertNull(corruptResult.first)
        assertNull(corruptResult.second)
    }
}
