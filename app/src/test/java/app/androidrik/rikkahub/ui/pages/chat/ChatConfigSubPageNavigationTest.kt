package app.androidrik.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatConfigSubPageNavigationTest {

    @Test
    fun `back on root dismisses sheet`() {
        assertEquals(
            ChatConfigBackAction.DISMISS_SHEET,
            resolveChatConfigBack(ChatConfigSubPage.Root, extensionInDetail = false),
        )
        assertEquals(
            ChatConfigBackAction.DISMISS_SHEET,
            resolveChatConfigBack(ChatConfigSubPage.Root, extensionInDetail = true),
        )
    }

    @Test
    fun `back on leaf subpages returns to root`() {
        val leafPages = listOf(
            ChatConfigSubPage.Search,
            ChatConfigSubPage.Mcp,
            ChatConfigSubPage.Workspace,
            ChatConfigSubPage.WorkspaceCwd,
            ChatConfigSubPage.SystemPrompt,
            ChatConfigSubPage.Goal,
        )
        leafPages.forEach { page ->
            assertEquals(
                "Expected RETURN_TO_ROOT for $page",
                ChatConfigBackAction.RETURN_TO_ROOT,
                resolveChatConfigBack(page, extensionInDetail = false),
            )
        }
    }

    @Test
    fun `back on extensions subpage steps out of detail before returning to root`() {
        assertEquals(
            ChatConfigBackAction.EXIT_EXTENSION_DETAIL,
            resolveChatConfigBack(ChatConfigSubPage.Extensions, extensionInDetail = true),
        )
        assertEquals(
            ChatConfigBackAction.RETURN_TO_ROOT,
            resolveChatConfigBack(ChatConfigSubPage.Extensions, extensionInDetail = false),
        )
    }
}
