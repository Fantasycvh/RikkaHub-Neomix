package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

internal fun ComposeTestRule.openGroupConfigTile(tag: String) {
    waitUntil(30_000) { onAllNodesWithTag("group_config_open").fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag("group_config_open").performClick()
    mainClock.advanceTimeBy(400)
    waitUntil(10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag(tag).performScrollTo().performClick()
    mainClock.advanceTimeBy(400)
    waitForIdle()
}
