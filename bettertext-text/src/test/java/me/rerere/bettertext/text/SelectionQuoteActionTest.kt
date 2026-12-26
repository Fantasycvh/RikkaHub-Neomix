package me.rerere.bettertext.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionQuoteActionTest {
    @Test
    fun `requires active selection and quote handler`() {
        assertFalse(isSelectionQuoteAllowed(hasSelection = false, hasQuoteHandler = true, selectedGroup = "g1", canQuoteGroup = null))
        assertFalse(isSelectionQuoteAllowed(hasSelection = true, hasQuoteHandler = false, selectedGroup = "g1", canQuoteGroup = null))
        assertTrue(isSelectionQuoteAllowed(hasSelection = true, hasQuoteHandler = true, selectedGroup = "g1", canQuoteGroup = null))
    }

    @Test
    fun `forwards selected group to predicate`() {
        val seenGroups = mutableListOf<Any?>()
        val allowed = isSelectionQuoteAllowed(
            hasSelection = true,
            hasQuoteHandler = true,
            selectedGroup = "group-a",
            canQuoteGroup = { group ->
                seenGroups += group
                group == "group-a"
            },
        )
        val denied = isSelectionQuoteAllowed(
            hasSelection = true,
            hasQuoteHandler = true,
            selectedGroup = "group-b",
            canQuoteGroup = { group ->
                seenGroups += group
                group == "group-a"
            },
        )
        assertTrue(allowed)
        assertFalse(denied)
        assertEquals(listOf<Any?>("group-a", "group-b"), seenGroups)
    }
}
