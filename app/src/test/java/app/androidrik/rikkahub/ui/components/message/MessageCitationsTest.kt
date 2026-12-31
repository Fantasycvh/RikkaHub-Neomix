package app.androidrik.rikkahub.ui.components.message

import app.androidrik.ai.ui.UIMessageAnnotation.PartialFailure
import app.androidrik.ai.ui.UIMessageAnnotation.UrlCitation
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageCitationsTest {
    @Test
    fun filtersPlaceholderLinksAndKeepsReadableTitles() {
        val url = "https://example.com/path"
        val items = listOf(
            PartialFailure,
            UrlCitation("", ""),
            UrlCitation("bad", "false"),
            UrlCitation("C++ 100%", url),
            UrlCitation("C++%20guide", url),
            UrlCitation(" ", url),
        )
        assertEquals(
            listOf(UrlCitation("C++ 100%", url), UrlCitation("C++ guide", url), UrlCitation(url, url)),
            displayableCitations(items),
        )
    }
}
