package app.androidrik.ai.util

import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Test

class FileEncoderTest {

    @Test
    fun `raw base64 image adds data URI prefix only when withPrefix is true`() {
        val raw = "iVBORw0KGgo="
        val part = UIMessagePart.Image(url = raw)

        val prefixed = part.encodeBase64(withPrefix = true).getOrThrow()
        assertEquals("data:image/png;base64,$raw", prefixed.base64)
        assertEquals("image/png", prefixed.mimeType)

        val unprefixed = part.encodeBase64(withPrefix = false).getOrThrow()
        assertEquals(raw, unprefixed.base64)
        assertEquals("image/png", unprefixed.mimeType)
    }
}
