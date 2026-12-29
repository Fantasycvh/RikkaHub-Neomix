package app.androidrik.rikkahub.ui.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatUtilTest {
    @Test
    fun `documents and text mime types are allowed without reading the file`() {
        val notRead = { error("should not read the content") }

        assertTrue(isAllowedFileType("application/pdf", notRead))
        assertTrue(isAllowedFileType("text/x-kotlin", notRead))
    }

    @Test
    fun `other files including agc and eml are allowed when content is text`() {
        assertTrue(isAllowedFileType("application/octet-stream") { true })
    }

    @Test
    fun `still rejects unknown binary file content`() {
        assertFalse(isAllowedFileType("application/octet-stream") { false })
        assertFalse(isAllowedFileType("application/zip") { false })
    }
}
