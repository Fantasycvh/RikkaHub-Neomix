package app.androidrik.ai.ui

import app.androidrik.ai.core.MessageRole
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SharedMemoryProtocolTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val call = UIMessagePart.Tool("one", "memory_tool", """{"action":"search"}""")
    private val receipt = mapOf("abc12345" to listOf("member:grant:3", "member2:grant2:3"))

    @Test fun privateHistoryKeepsItsWireShapeAndReadsWithoutNewFields() {
        val original = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call))
        val encoded = json.encodeToString(original)
        assertFalse(encoded.contains("sharedMemoryUsed"))
        assertFalse(encoded.contains("sharedMemoryAccess"))
        assertEquals(original, json.decodeFromString<UIMessage>(encoded))
    }

    @Test fun toolSnapshotsKeepTheAppReceiptThroughMergeAndPersistence() {
        val result = call.copy(output = listOf(UIMessagePart.Text("read only")), sharedMemoryAccess = receipt)
        val providerEcho = result.copy(sharedMemoryAccess = emptyMap())
        assertEquals(receipt, result.merge(providerEcho).sharedMemoryAccess)
        assertEquals(receipt, call.merge(result).sharedMemoryAccess)
        val reply = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(result), sharedMemoryUsed = true)
        val restored = json.decodeFromString<UIMessage>(json.encodeToString(reply))
        assertTrue(restored.sharedMemoryUsed)
        assertEquals(receipt, restored.getTools().single().sharedMemoryAccess)
        assertEquals(reply, restored)
    }
}
